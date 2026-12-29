package ru.friend.combatmarker;

import com.mojang.brigadier.CommandDispatcher;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.PacketDistributor;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

public class PartyManager {
    public static class Party {
        public UUID leader;
        public final List<UUID> members = new ArrayList<>();

        public Party(UUID leader) {
            this.leader = leader;
            this.members.add(leader);
        }
    }

    private static final Map<UUID, Party> PLAYER_PARTY = new ConcurrentHashMap<>();
    private static final Map<UUID, UUID> PENDING_INVITES = new ConcurrentHashMap<>();

    public static boolean areInSameParty(UUID a, UUID b) {
        Party pA = PLAYER_PARTY.get(a);
        return pA != null && pA == PLAYER_PARTY.get(b);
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
        syncAllInParty(player.getServer(), party);
        syncForPlayer(player);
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
            syncForPlayer(target);
        }

        if (party.members.size() <= 1) {
            for (UUID rem : new ArrayList<>(party.members)) {
                PLAYER_PARTY.remove(rem);
                ServerPlayer remPlayer = server.getPlayerList().getPlayer(rem);
                if (remPlayer != null) {
                    remPlayer.sendSystemMessage(Component.literal("Пати распущено.").withStyle(ChatFormatting.GRAY));
                    syncForPlayer(remPlayer);
                }
            }
            party.members.clear();
            return;
        }

        if (party.leader.equals(targetId)) {
            party.leader = party.members.get(0);
        }
        syncAllInParty(server, party);
    }

    public static void handleLogout(ServerPlayer player) {
        PENDING_INVITES.remove(player.getUUID());
        leaveOrKick(player, player.getUUID());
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
                    membersList.add(new SyncPartyPacket.PlayerEntry(id, p.getName().getString(), id.equals(party.leader)));
                }
            }
        }

        List<SyncPartyPacket.PlayerEntry> onlineList = new ArrayList<>();
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            if (!p.getUUID().equals(player.getUUID()) && !PLAYER_PARTY.containsKey(p.getUUID())) {
                onlineList.add(new SyncPartyPacket.PlayerEntry(p.getUUID(), p.getName().getString(), false));
            }
        }

        String inviterName = "";
        UUID inviterId = PENDING_INVITES.get(player.getUUID());
        if (inviterId != null) {
            ServerPlayer inv = server.getPlayerList().getPlayer(inviterId);
            if (inv != null) inviterName = inv.getName().getString();
        }

        CombatMarkerMod.CHANNEL.send(PacketDistributor.PLAYER.with(() -> player),
                new SyncPartyPacket(inParty, isLeader, inviterName, membersList, onlineList));
    }

    private static void syncAllInParty(MinecraftServer server, Party party) {
        for (UUID id : party.members) {
            ServerPlayer p = server.getPlayerList().getPlayer(id);
            if (p != null) syncForPlayer(p);
        }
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
