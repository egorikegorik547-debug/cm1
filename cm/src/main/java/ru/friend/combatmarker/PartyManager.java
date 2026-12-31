package ru.friend.combatmarker;

import com.mojang.brigadier.CommandDispatcher;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraftforge.network.PacketDistributor;

import java.text.SimpleDateFormat;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

public class PartyManager {
    public static class Party {
        public UUID leader;
        public final Set<UUID> members = ConcurrentHashMap.newKeySet();
        public final List<SyncPartyPacket.SharedWaypointEntry> sharedWaypoints = Collections.synchronizedList(new ArrayList<>());
        public final List<String> sharedRoute = Collections.synchronizedList(new ArrayList<>());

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

    public static class CombatStats {
        public float damageDealt = 0f;
        public float damageTaken = 0f;
        public int deaths = 0;
    }

    private static final Map<UUID, Party> PLAYER_PARTY = new ConcurrentHashMap<>();
    private static final Map<UUID, UUID> PENDING_INVITES = new ConcurrentHashMap<>();
    private static final List<ServerGrave> ACTIVE_GRAVES = Collections.synchronizedList(new ArrayList<>());
    private static final Map<UUID, CombatStats> STATS = new ConcurrentHashMap<>();
    private static final Deque<String> COMBAT_LOGS = new ArrayDeque<>();
    private static final SimpleDateFormat TIME_FMT = new SimpleDateFormat("HH:mm:ss");

    public static void addCombatLog(String text) {
        synchronized (COMBAT_LOGS) {
            String entry = "[" + TIME_FMT.format(new Date()) + "] " + text;
            COMBAT_LOGS.addFirst(entry);
            while (COMBAT_LOGS.size() > 25) {
                COMBAT_LOGS.removeLast();
            }
        }
    }

    public static void recordCombatDamage(ServerPlayer player, String targetName, float amount, boolean isDealt) {
        CombatStats st = STATS.computeIfAbsent(player.getUUID(), k -> new CombatStats());
        if (isDealt) {
            st.damageDealt += amount;
        } else {
            st.damageTaken += amount;
        }
    }

    public static void recordDeathStat(ServerPlayer player, String killerName) {
        CombatStats st = STATS.computeIfAbsent(player.getUUID(), k -> new CombatStats());
        st.deaths++;
        addCombatLog("💀 " + player.getName().getString() + " погиб (" + killerName + ")");
    }

    public static void recordGrave(ServerPlayer deadPlayer, double x, double y, double z, String dimension) {
        ACTIVE_GRAVES.removeIf(g -> g.ownerUuid.equals(deadPlayer.getUUID()));
        String id = UUID.randomUUID().toString();
        String wUid = deadPlayer.getServer() != null ? deadPlayer.getServer().getWorldData().getLevelName() : "default";
        ACTIVE_GRAVES.add(new ServerGrave(id, deadPlayer.getUUID(), deadPlayer.getName().getString(), x, y, z, dimension, wUid));
        if (deadPlayer.getServer() != null) {
            syncAllPlayers(deadPlayer.getServer());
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
        boolean removed = ACTIVE_GRAVES.removeIf(g ->
                g.dimension.equals(dimension)
                        && Math.abs(g.x - (bx + 0.5)) <= 2.5
                        && Math.abs(g.y - (by + 0.5)) <= 2.5
                        && Math.abs(g.z - (bz + 0.5)) <= 2.5
        );
        if (removed && server != null) {
            syncAllPlayers(server);
        }
    }

    public static void addSharedWaypoint(ServerPlayer actor, String id, String name, double x, double y, double z, String dim, int color, String typeName) {
        Party party = PLAYER_PARTY.get(actor.getUUID());
        if (party == null) return;
        party.sharedWaypoints.removeIf(w -> w.id().equals(id));
        party.sharedWaypoints.add(new SyncPartyPacket.SharedWaypointEntry(id, name, actor.getName().getString(), x, y, z, dim, color, typeName));
        if (actor.getServer() != null) syncAllPlayers(actor.getServer());
    }

    public static void removeSharedWaypoint(ServerPlayer actor, String id) {
        Party party = PLAYER_PARTY.get(actor.getUUID());
        if (party == null) return;
        party.sharedWaypoints.removeIf(w -> w.id().equals(id));
        party.sharedRoute.remove(id);
        if (actor.getServer() != null) syncAllPlayers(actor.getServer());
    }

    public static void toggleSharedRoute(ServerPlayer actor, String id) {
        Party party = PLAYER_PARTY.get(actor.getUUID());
        if (party == null) return;
        if (party.sharedRoute.contains(id)) {
            party.sharedRoute.remove(id);
        } else {
            party.sharedRoute.add(id);
        }
        if (actor.getServer() != null) syncAllPlayers(actor.getServer());
    }

    public static void clearSharedRoute(ServerPlayer actor) {
        Party party = PLAYER_PARTY.get(actor.getUUID());
        if (party == null) return;
        party.sharedRoute.clear();
        if (actor.getServer() != null) syncAllPlayers(actor.getServer());
    }

    public static void registerCommands(CommandDispatcher<CommandSourceStack> dispatcher) {
        dispatcher.register(Commands.literal("party")
                .executes(ctx -> {
                    ServerPlayer p = ctx.getSource().getPlayerOrException();
                    syncForPlayer(p);
                    CombatMarkerMod.CHANNEL.send(PacketDistributor.PLAYER.with(() -> p),
                            new PartyActionPacket(PartyActionPacket.Action.OPEN_UI, p.getUUID()));
                    return 1;
                })
                .then(Commands.literal("invite")
                        .then(Commands.argument("target", EntityArgument.player())
                                .executes(ctx -> {
                                    ServerPlayer sender = ctx.getSource().getPlayerOrException();
                                    ServerPlayer target = EntityArgument.getPlayer(ctx, "target");
                                    invite(sender, target.getUUID());
                                    return 1;
                                })))
                .then(Commands.literal("accept")
                        .executes(ctx -> {
                            acceptInvite(ctx.getSource().getPlayerOrException());
                            return 1;
                        }))
                .then(Commands.literal("decline")
                        .executes(ctx -> {
                            declineInvite(ctx.getSource().getPlayerOrException());
                            return 1;
                        }))
                .then(Commands.literal("leave")
                        .executes(ctx -> {
                            ServerPlayer p = ctx.getSource().getPlayerOrException();
                            leaveOrKick(p, p.getUUID());
                            return 1;
                        }))
        );
    }

    public static boolean areInSameParty(UUID a, UUID b) {
        Party pa = PLAYER_PARTY.get(a);
        return pa != null && pa.members.contains(b);
    }

    public static void invite(ServerPlayer sender, UUID targetId) {
        MinecraftServer server = sender.getServer();
        if (server == null) return;
        ServerPlayer target = server.getPlayerList().getPlayer(targetId);
        if (target == null || target.getUUID().equals(sender.getUUID())) return;

        Party party = PLAYER_PARTY.get(sender.getUUID());
        if (party == null) {
            party = new Party(sender.getUUID());
            PLAYER_PARTY.put(sender.getUUID(), party);
        } else if (!party.leader.equals(sender.getUUID())) {
            sender.sendSystemMessage(Component.literal("✖ Приглашать в отряд может только лидер!").withStyle(ChatFormatting.RED));
            return;
        }

        if (PLAYER_PARTY.containsKey(target.getUUID())) {
            sender.sendSystemMessage(Component.literal("✖ Игрок " + target.getName().getString() + " уже состоит в отряде.").withStyle(ChatFormatting.YELLOW));
            return;
        }

        PENDING_INVITES.put(target.getUUID(), sender.getUUID());
        sender.sendSystemMessage(Component.literal("✔ Приглашение отправлено игроку " + target.getName().getString()).withStyle(ChatFormatting.GREEN));

        Component inviteMsg = Component.literal("⚔ Игрок " + sender.getName().getString() + " зовёт вас в отряд! ")
                .withStyle(ChatFormatting.AQUA)
                .append(Component.literal("[ПРИНЯТЬ]")
                        .withStyle(style -> style.withColor(ChatFormatting.GREEN).withBold(true)
                                .withClickEvent(new ClickEvent(ClickEvent.Action.RUN_COMMAND, "/party accept"))
                                .withHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT, Component.literal("Вступить в отряд (или нажми P)")))));
        target.sendSystemMessage(inviteMsg);
        syncAllPlayers(server);
    }

    public static void acceptInvite(ServerPlayer player) {
        MinecraftServer server = player.getServer();
        if (server == null) return;
        UUID inviterId = PENDING_INVITES.remove(player.getUUID());
        if (inviterId == null) return;

        Party party = PLAYER_PARTY.get(inviterId);
        if (party == null) {
            ServerPlayer inviter = server.getPlayerList().getPlayer(inviterId);
            if (inviter == null) return;
            party = new Party(inviterId);
            PLAYER_PARTY.put(inviterId, party);
        }

        party.members.add(player.getUUID());
        PLAYER_PARTY.put(player.getUUID(), party);
        broadcastToParty(server, party, "✔ " + player.getName().getString() + " вступил в отряд!", ChatFormatting.GREEN);
        syncAllPlayers(server);
    }

    public static void declineInvite(ServerPlayer player) {
        MinecraftServer server = player.getServer();
        UUID inviterId = PENDING_INVITES.remove(player.getUUID());
        if (inviterId != null && server != null) {
            ServerPlayer inviter = server.getPlayerList().getPlayer(inviterId);
            if (inviter != null) {
                inviter.sendSystemMessage(Component.literal("✖ " + player.getName().getString() + " отклонил приглашение.").withStyle(ChatFormatting.YELLOW));
            }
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
        String targetName = target != null ? target.getName().getString() : "Игрок";
        if (target != null) {
            target.sendSystemMessage(Component.literal(isSelf ? "Вы покинули отряд." : "Вас исключили из отряда.").withStyle(ChatFormatting.YELLOW));
        }

        if (party.members.size() <= 1) {
            for (UUID lastId : party.members) {
                PLAYER_PARTY.remove(lastId);
                ServerPlayer lastP = server.getPlayerList().getPlayer(lastId);
                if (lastP != null) {
                    lastP.sendSystemMessage(Component.literal("Отряд распущен.").withStyle(ChatFormatting.GRAY));
                }
            }
            party.members.clear();
        } else {
            if (party.leader.equals(targetId)) {
                party.leader = party.members.iterator().next();
            }
            broadcastToParty(server, party, "✖ " + targetName + (isSelf ? " вышел из отряда." : " исключён из отряда."), ChatFormatting.YELLOW);
        }
        syncAllPlayers(server);
    }

    public static void handleLogout(ServerPlayer player) {
        PENDING_INVITES.remove(player.getUUID());
        if (PLAYER_PARTY.containsKey(player.getUUID())) {
            leaveOrKick(player, player.getUUID());
        }
    }

    private static void broadcastToParty(MinecraftServer server, Party party, String msg, ChatFormatting color) {
        Component c = Component.literal(msg).withStyle(color);
        for (UUID id : party.members) {
            ServerPlayer p = server.getPlayerList().getPlayer(id);
            if (p != null) p.sendSystemMessage(c);
        }
    }

    private static int countTotems(ServerPlayer p) {
        int count = 0;
        if (p.getOffhandItem().is(Items.TOTEM_OF_UNDYING)) count += p.getOffhandItem().getCount();
        for (ItemStack st : p.getInventory().items) {
            if (st.is(Items.TOTEM_OF_UNDYING)) count += st.getCount();
        }
        return count;
    }

    private static SyncPartyPacket.PlayerEntry buildEntry(ServerPlayer p, boolean isLeader) {
        CombatStats st = STATS.computeIfAbsent(p.getUUID(), k -> new CombatStats());
        return new SyncPartyPacket.PlayerEntry(
                p.getUUID(),
                p.getName().getString(),
                isLeader,
                CombatHandler.isInCombat(p.getUUID()),
                p.getHealth(),
                p.getMaxHealth(),
                p.getArmorValue(),
                p.getFoodData().getFoodLevel(),
                countTotems(p),
                p.getX(),
                p.getY(),
                p.getZ(),
                p.level().dimension().location().getPath(),
                st.damageDealt,
                st.damageTaken,
                st.deaths
        );
    }

    public static void tickSyncAll(MinecraftServer server) {
        if (server == null || server.getPlayerList().getPlayers().isEmpty()) return;
        syncAllPlayers(server);
    }

    public static void syncAllPlayers(MinecraftServer server) {
        if (server == null) return;
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            syncForPlayer(p);
        }
    }

    public static void syncForPlayer(ServerPlayer player) {
        MinecraftServer server = player.getServer();
        if (server == null) return;

        Party party = PLAYER_PARTY.get(player.getUUID());
        boolean inParty = party != null;
        boolean isLeader = inParty && party.leader.equals(player.getUUID());

        String inviterName = "";
        UUID inviterId = PENDING_INVITES.get(player.getUUID());
        if (inviterId != null) {
            ServerPlayer inv = server.getPlayerList().getPlayer(inviterId);
            if (inv != null) inviterName = inv.getName().getString();
            else PENDING_INVITES.remove(player.getUUID());
        }

        List<SyncPartyPacket.PlayerEntry> membersList = new ArrayList<>();
        List<SyncPartyPacket.PlayerEntry> availableList = new ArrayList<>();

        if (inParty) {
            for (UUID mId : party.members) {
                ServerPlayer mp = server.getPlayerList().getPlayer(mId);
                if (mp != null) membersList.add(buildEntry(mp, party.leader.equals(mId)));
            }
        }

        for (ServerPlayer other : server.getPlayerList().getPlayers()) {
            if (!other.getUUID().equals(player.getUUID()) && !PLAYER_PARTY.containsKey(other.getUUID())) {
                availableList.add(buildEntry(other, false));
            }
        }

        String curWUid = server.getWorldData().getLevelName();
        List<SyncPartyPacket.GraveEntry> visibleGraves = new ArrayList<>();
        synchronized (ACTIVE_GRAVES) {
            for (ServerGrave g : ACTIVE_GRAVES) {
                if (!curWUid.equals(g.worldUid)) continue;
                boolean isOwn = g.ownerUuid.equals(player.getUUID());
                boolean isMate = inParty && party.members.contains(g.ownerUuid);
                if (isOwn || isMate) {
                    visibleGraves.add(new SyncPartyPacket.GraveEntry(g.graveId, g.ownerName, g.x, g.y, g.z, g.dimension));
                }
            }
        }

        List<SyncPartyPacket.SharedWaypointEntry> sharedWps = inParty
                ? new ArrayList<>(party.sharedWaypoints)
                : Collections.emptyList();
        List<String> sharedRoute = inParty
                ? new ArrayList<>(party.sharedRoute)
                : Collections.emptyList();

        List<String> logsCopy;
        synchronized (COMBAT_LOGS) {
            logsCopy = new ArrayList<>(COMBAT_LOGS);
        }

        CombatMarkerMod.CHANNEL.send(
                PacketDistributor.PLAYER.with(() -> player),
                new SyncPartyPacket(inParty, isLeader, inviterName, membersList, availableList, visibleGraves, sharedWps, sharedRoute, logsCopy)
        );
    }
}

