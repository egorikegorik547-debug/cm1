package ru.friend.combatmarker;

import com.mojang.brigadier.CommandDispatcher;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraftforge.network.PacketDistributor;
import net.minecraftforge.registries.ForgeRegistries;

import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

public class PartyManager {
    public static class Party {
        public UUID leader;
        public final List<UUID> members = new ArrayList<>();
        public final List<SyncPartyPacket.SharedWaypointEntry> sharedWaypoints = new CopyOnWriteArrayList<>();
        public final List<String> sharedRoute = new CopyOnWriteArrayList<>();

        public Party(UUID leader) {
            this.leader = leader;
            this.members.add(leader);
        }
    }

    public static class ServerGrave {
        public final String graveId;
        public final UUID ownerUuid;
        public final String ownerName;
        public final double x, y, z;
        public final String dimension;
        public final String worldUid;

        public ServerGrave(String graveId, UUID ownerUuid, String ownerName, double x, double y, double z, String dimension, String worldUid) {
            this.graveId = graveId;
            this.ownerUuid = ownerUuid;
            this.ownerName = ownerName;
            this.x = x;
            this.y = y;
            this.z = z;
            this.dimension = dimension;
            this.worldUid = worldUid;
        }
    }

    public static class PlayerStats {
        public float damageDealt = 0f;
        public float damageTaken = 0f;
        public int deaths = 0;
    }

    private static final Map<UUID, Party> PLAYER_PARTY = new ConcurrentHashMap<>();
    private static final Map<UUID, UUID> PENDING_INVITES = new ConcurrentHashMap<>();
    private static final List<ServerGrave> ACTIVE_GRAVES = new CopyOnWriteArrayList<>();
    private static final List<String> COMBAT_LOGS = new CopyOnWriteArrayList<>();
    private static final Map<UUID, PlayerStats> STATS_MAP = new ConcurrentHashMap<>();
    private static final ResourceLocation GRAVESTONE_ID = new ResourceLocation("gravestone", "gravestone");
    private static final DateTimeFormatter TIME_FMT = DateTimeFormatter.ofPattern("HH:mm:ss");

    public static boolean areInSameParty(UUID a, UUID b) {
        Party pA = PLAYER_PARTY.get(a);
        return pA != null && pA == PLAYER_PARTY.get(b);
    }

    public static void addCombatLog(String text) {
        String line = "[" + LocalTime.now().format(TIME_FMT) + "] " + text;
        COMBAT_LOGS.add(0, line);
        while (COMBAT_LOGS.size() > 35) {
            COMBAT_LOGS.remove(COMBAT_LOGS.size() - 1);
        }
    }

    public static void recordCombatDamage(ServerPlayer player, String targetName, float amount, boolean dealt) {
        PlayerStats st = STATS_MAP.computeIfAbsent(player.getUUID(), k -> new PlayerStats());
        if (dealt) st.damageDealt += amount;
        else st.damageTaken += amount;
    }

    public static void recordDeathStat(ServerPlayer player, String killer) {
        PlayerStats st = STATS_MAP.computeIfAbsent(player.getUUID(), k -> new PlayerStats());
        st.deaths++;
        addCombatLog("💀 " + player.getName().getString() + " погиб от " + killer);
    }

    public static void addSharedWaypoint(ServerPlayer actor, String id, String name, double x, double y, double z, String dim, int color, String typeName) {
        Party party = PLAYER_PARTY.get(actor.getUUID());
        if (party == null) return;
        party.sharedWaypoints.add(new SyncPartyPacket.SharedWaypointEntry(id, name, actor.getName().getString(), x, y, z, dim, color, typeName));
        broadcastParty(actor.getServer(), party, "📍 " + actor.getName().getString() + " поставил общую метку: " + name, ChatFormatting.AQUA);
        syncAllPlayers(actor.getServer());
    }

    public static void removeSharedWaypoint(ServerPlayer actor, String id) {
        Party party = PLAYER_PARTY.get(actor.getUUID());
        if (party == null) return;
        party.sharedWaypoints.removeIf(w -> w.id().equals(id));
        party.sharedRoute.remove(id);
        syncAllPlayers(actor.getServer());
    }

    public static void toggleSharedRoute(ServerPlayer actor, String id) {
        Party party = PLAYER_PARTY.get(actor.getUUID());
        if (party == null) return;
        if (party.sharedRoute.contains(id)) {
            party.sharedRoute.remove(id);
        } else {
            party.sharedRoute.add(id);
        }
        syncAllPlayers(actor.getServer());
    }

    public static void clearSharedRoute(ServerPlayer actor) {
        Party party = PLAYER_PARTY.get(actor.getUUID());
        if (party == null) return;
        party.sharedRoute.clear();
        syncAllPlayers(actor.getServer());
    }

    public static void recordGrave(ServerPlayer deadPlayer, double x, double y, double z, String dimension) {
        String id = deadPlayer.getUUID().toString().substring(0, 8) + "_" + (System.currentTimeMillis() % 100000);
        String wUid = deadPlayer.getServer() != null ? deadPlayer.getServer().getWorldData().getLevelName() : "default"; ACTIVE_GRAVES.add(new ServerGrave(id, deadPlayer.getUUID(), deadPlayer.getName().getString(), x, y, z, dimension, wUid));

        MinecraftServer server = deadPlayer.getServer();
        if (server != null) {
            Party party = PLAYER_PARTY.get(deadPlayer.getUUID());
            String msg = String.format("🪦 Могила %s появилась на [X:%d, Y:%d, Z:%d] (%s)",
                    deadPlayer.getName().getString(), (int) x, (int) y, (int) z, dimension);
            if (party != null) {
                broadcastParty(server, party, msg, ChatFormatting.GOLD);
            } else {
                deadPlayer.sendSystemMessage(Component.literal(msg).withStyle(ChatFormatting.GOLD));
            }
            syncAllPlayers(server);
        }
    }

        public static void removeGraveById(ServerPlayer actor, String graveId) {
        boolean removed = ACTIVE_GRAVES.removeIf(g -> g.graveId.equals(graveId));
        if (removed && actor.getServer() != null) {
            Party party = PLAYER_PARTY.get(actor.getUUID());
            if (party != null) {
                party.sharedRoute.remove("grave_" + graveId);
            }
            syncAllPlayers(actor.getServer());
        }
    }

    public static void removeGraveAt(MinecraftServer server, int bx, int by, int bz, String dimension) {
        boolean changed = ACTIVE_GRAVES.removeIf(g ->
                g.dimension.equals(dimension)
                && Math.abs(Math.floor(g.x) - bx) <= 1
                && Math.abs(Math.floor(g.y) - by) <= 1
                && Math.abs(Math.floor(g.z) - bz) <= 1
        );
        if (changed && server != null) {
            syncAllPlayers(server);
        }
    }

    private static void cleanupMissingGraves(MinecraftServer server) {
        if (ACTIVE_GRAVES.isEmpty()) return;
        ACTIVE_GRAVES.removeIf(g -> {
            ResourceKey<Level> key = ResourceKey.create(Registries.DIMENSION, new ResourceLocation(g.dimension.contains(":") ? g.dimension : "minecraft:" + g.dimension));
            ServerLevel level = server.getLevel(key);
            if (level == null) return false;
            BlockPos pos = BlockPos.containing(g.x, g.y, g.z);
            if (!level.isLoaded(pos)) return false;
            ResourceLocation blockId = ForgeRegistries.BLOCKS.getKey(level.getBlockState(pos).getBlock());
            return !GRAVESTONE_ID.equals(blockId);
        });
    }

    public static void tickSyncAll(MinecraftServer server) {
        if (server == null) return;
        cleanupMissingGraves(server);
        for (ServerPlayer sp : server.getPlayerList().getPlayers()) {
            syncForPlayer(sp);
        }
    }

    public static void syncAllPlayers(MinecraftServer server) {
        if (server == null) return;
        for (ServerPlayer sp : server.getPlayerList().getPlayers()) {
            syncForPlayer(sp);
        }
    }

    public static void invite(ServerPlayer inviter, UUID targetId) {
        MinecraftServer server = inviter.getServer();
        if (server == null) return;
        ServerPlayer target = server.getPlayerList().getPlayer(targetId);
        if (target == null || target.getUUID().equals(inviter.getUUID())) return;

        if (PLAYER_PARTY.containsKey(targetId)) {
            inviter.sendSystemMessage(Component.literal("Игрок уже состоит в пати!").withStyle(ChatFormatting.YELLOW));
            return;
        }

        Party party = PLAYER_PARTY.computeIfAbsent(inviter.getUUID(), Party::new);
        if (!party.leader.equals(inviter.getUUID())) {
            inviter.sendSystemMessage(Component.literal("Приглашать может только лидер пати!").withStyle(ChatFormatting.RED));
            return;
        }

        PENDING_INVITES.put(targetId, inviter.getUUID());
        inviter.sendSystemMessage(Component.literal("✉ Приглашение отправлено игроку " + target.getName().getString())
                .withStyle(ChatFormatting.AQUA));
        target.sendSystemMessage(Component.literal("✉ Игрок " + inviter.getName().getString() + " пригласил вас в пати! Нажмите [P], чтобы принять.")
                .withStyle(ChatFormatting.GOLD));
        syncForPlayer(target);
        syncForPlayer(inviter);
    }

    public static void acceptInvite(ServerPlayer player) {
        UUID inviterId = PENDING_INVITES.remove(player.getUUID());
        if (inviterId == null || player.getServer() == null) return;

        Party party = PLAYER_PARTY.get(inviterId);
        if (party == null) {
            ServerPlayer inviter = player.getServer().getPlayerList().getPlayer(inviterId);
            if (inviter == null) return;
            party = new Party(inviterId);
            PLAYER_PARTY.put(inviterId, party);
        }

        if (!party.members.contains(player.getUUID())) {
            party.members.add(player.getUUID());
        }
        PLAYER_PARTY.put(player.getUUID(), party);

        broadcastParty(player.getServer(), party, "✔ " + player.getName().getString() + " присоединился к пати!", ChatFormatting.GREEN);
        syncAllPlayers(player.getServer());
    }

    public static void declineInvite(ServerPlayer player) {
        if (PENDING_INVITES.remove(player.getUUID()) != null) {
            player.sendSystemMessage(Component.literal("Приглашение отклонено.").withStyle(ChatFormatting.GRAY));
            syncForPlayer(player);
        }
    }

    public static void leaveOrKick(ServerPlayer actor, UUID targetId) {
        MinecraftServer server = actor.getServer();
        if (server == null) return;
        Party party = PLAYER_PARTY.get(actor.getUUID());
        if (party == null) return;

        boolean isSelf = actor.getUUID().equals(targetId);
        if (!isSelf && !party.leader.equals(actor.getUUID())) return;

        party.members.remove(targetId);
        PLAYER_PARTY.remove(targetId);

        ServerPlayer target = server.getPlayerList().getPlayer(targetId);
        if (target != null) {
            target.sendSystemMessage(Component.literal(isSelf ? "Вы покинули пати." : "Вас исключили из пати.")
                    .withStyle(ChatFormatting.YELLOW));
        }

        if (party.members.size() <= 1) {
            for (UUID rem : new ArrayList<>(party.members)) {
                PLAYER_PARTY.remove(rem);
                ServerPlayer remPlayer = server.getPlayerList().getPlayer(rem);
                if (remPlayer != null) {
                    remPlayer.sendSystemMessage(Component.literal("Пати распущено.").withStyle(ChatFormatting.GRAY));
                }
            }
            party.members.clear();
            syncAllPlayers(server);
            return;
        }

        if (party.leader.equals(targetId)) {
            party.leader = party.members.get(0);
        }
        syncAllPlayers(server);
    }

    public static void handleLogout(ServerPlayer player) {
        PENDING_INVITES.remove(player.getUUID());
        leaveOrKick(player, player.getUUID());
    }

    private static int countTotems(ServerPlayer p) {
        int count = 0;
        for (int i = 0; i < p.getInventory().getContainerSize(); i++) {
            ItemStack st = p.getInventory().getItem(i);
            if (st.is(Items.TOTEM_OF_UNDYING)) {
                count += st.getCount();
            }
        }
        return count;
    }

    private static SyncPartyPacket.PlayerEntry buildEntry(ServerPlayer p, boolean isLeader) {
        String dim = p.level().dimension().location().getPath();
        PlayerStats st = STATS_MAP.computeIfAbsent(p.getUUID(), k -> new PlayerStats());
        return new SyncPartyPacket.PlayerEntry(
                p.getUUID(),
                p.getName().getString(),
                isLeader,
                p.getHealth(),
                p.getMaxHealth(),
                p.getArmorValue(),
                p.getFoodData().getFoodLevel(),
                countTotems(p),
                CombatHandler.isInCombat(p.getUUID()),
                p.getX(),
                p.getY(),
                p.getZ(),
                dim,
                st.damageDealt,
                st.damageTaken,
                st.deaths
        );
    }

    public static void syncForPlayer(ServerPlayer player) {
        MinecraftServer server = player.getServer();
        if (server == null) return;

        Party party = PLAYER_PARTY.get(player.getUUID());
        boolean inParty = party != null;
        boolean isLeader = inParty && party.leader.equals(player.getUUID());

        List<SyncPartyPacket.PlayerEntry> membersList = new ArrayList<>();
        if (party != null) {
            for (UUID id : party.members) {
                ServerPlayer p = server.getPlayerList().getPlayer(id);
                if (p != null) {
                    membersList.add(buildEntry(p, id.equals(party.leader)));
                }
            }
        }

        List<SyncPartyPacket.PlayerEntry> onlineList = new ArrayList<>();
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            if (!p.getUUID().equals(player.getUUID()) && !PLAYER_PARTY.containsKey(p.getUUID())) {
                onlineList.add(buildEntry(p, false));
            }
        }

        List<SyncPartyPacket.GraveEntry> visibleGraves = new ArrayList<>();
        for (ServerGrave g : ACTIVE_GRAVES) {
            String curWUid = server.getWorldData().getLevelName(); if (!curWUid.equals(g.worldUid)) continue; boolean isOwn = g.ownerUuid.equals(player.getUUID());
            boolean isMate = party != null && party.members.contains(g.ownerUuid);
            if (isOwn || isMate) {
                visibleGraves.add(new SyncPartyPacket.GraveEntry(g.graveId, g.ownerName, g.x, g.y, g.z, g.dimension));
            }
        }

        List<SyncPartyPacket.SharedWaypointEntry> sharedWps = party != null ? new ArrayList<>(party.sharedWaypoints) : Collections.emptyList();
        List<String> sharedRoute = party != null ? new ArrayList<>(party.sharedRoute) : Collections.emptyList();
        List<String> logsCopy = new ArrayList<>(COMBAT_LOGS);

        String inviterName = "";
        UUID inviterId = PENDING_INVITES.get(player.getUUID());
        if (inviterId != null) {
            ServerPlayer inv = server.getPlayerList().getPlayer(inviterId);
            if (inv != null) inviterName = inv.getName().getString();
        }

        CombatMarkerMod.CHANNEL.send(PacketDistributor.PLAYER.with(() -> player),
                new SyncPartyPacket(inParty, isLeader, inviterName, membersList, onlineList, visibleGraves, sharedWps, sharedRoute, logsCopy));
    }

    private static void broadcastParty(MinecraftServer server, Party party, String msg, ChatFormatting color) {
        for (UUID id : party.members) {
            ServerPlayer p = server.getPlayerList().getPlayer(id);
            if (p != null) p.sendSystemMessage(Component.literal(msg).withStyle(color));
        }
    }

    public static void registerCommands(CommandDispatcher<CommandSourceStack> dispatcher) {
        dispatcher.register(Commands.literal("party")
                .executes(ctx -> {
                    ServerPlayer player = ctx.getSource().getPlayerOrException();
                    syncForPlayer(player);
                    CombatMarkerMod.CHANNEL.send(PacketDistributor.PLAYER.with(() -> player),
                            new PartyActionPacket(PartyActionPacket.Action.OPEN_UI, player.getUUID()));
                    return 1;
                }));
    }
}


