package ru.friend.combatmarker;

import net.minecraft.client.Minecraft;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.network.NetworkEvent;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Supplier;

public class SyncPartyPacket {
    public record PlayerEntry(
            UUID uuid,
            String name,
            boolean isLeader,
            float health,
            float maxHealth,
            int armor,
            int food,
            int totems,
            boolean inCombat,
            double x,
            double y,
            double z,
            String dimension,
            float damageDealt,
            float damageTaken,
            int deaths
    ) {}

    public record GraveEntry(
            String graveId,
            String ownerName,
            double x,
            double y,
            double z,
            String dimension
    ) {}

    public record SharedWaypointEntry(
            String id,
            String name,
            String author,
            double x,
            double y,
            double z,
            String dimension,
            int color,
            String typeName
    ) {}

    public final boolean inParty;
    public final boolean isLeader;
    public final String inviterName;
    public final List<PlayerEntry> members;
    public final List<PlayerEntry> availablePlayers;
    public final List<GraveEntry> graves;
    public final List<SharedWaypointEntry> sharedWaypoints;
    public final List<String> sharedRoute;
    public final List<String> combatLogs;

    public SyncPartyPacket(boolean inParty, boolean isLeader, String inviterName,
                           List<PlayerEntry> members, List<PlayerEntry> availablePlayers,
                           List<GraveEntry> graves, List<SharedWaypointEntry> sharedWaypoints,
                           List<String> sharedRoute, List<String> combatLogs) {
        this.inParty = inParty;
        this.isLeader = isLeader;
        this.inviterName = inviterName;
        this.members = members;
        this.availablePlayers = availablePlayers;
        this.graves = graves;
        this.sharedWaypoints = sharedWaypoints;
        this.sharedRoute = sharedRoute;
        this.combatLogs = combatLogs;
    }

    public static void encode(SyncPartyPacket msg, FriendlyByteBuf buf) {
        buf.writeBoolean(msg.inParty);
        buf.writeBoolean(msg.isLeader);
        buf.writeUtf(msg.inviterName);
        writePlayerList(buf, msg.members);
        writePlayerList(buf, msg.availablePlayers);

        buf.writeInt(msg.graves.size());
        for (GraveEntry g : msg.graves) {
            buf.writeUtf(g.graveId);
            buf.writeUtf(g.ownerName);
            buf.writeDouble(g.x);
            buf.writeDouble(g.y);
            buf.writeDouble(g.z);
            buf.writeUtf(g.dimension);
        }

        buf.writeInt(msg.sharedWaypoints.size());
        for (SharedWaypointEntry w : msg.sharedWaypoints) {
            buf.writeUtf(w.id);
            buf.writeUtf(w.name);
            buf.writeUtf(w.author);
            buf.writeDouble(w.x);
            buf.writeDouble(w.y);
            buf.writeDouble(w.z);
            buf.writeUtf(w.dimension);
            buf.writeInt(w.color);
            buf.writeUtf(w.typeName != null ? w.typeName : "NORMAL");
        }

        buf.writeInt(msg.sharedRoute.size());
        for (String r : msg.sharedRoute) buf.writeUtf(r);

        buf.writeInt(msg.combatLogs.size());
        for (String l : msg.combatLogs) buf.writeUtf(l);
    }

    private static void writePlayerList(FriendlyByteBuf buf, List<PlayerEntry> list) {
        buf.writeInt(list.size());
        for (PlayerEntry e : list) {
            buf.writeUUID(e.uuid);
            buf.writeUtf(e.name);
            buf.writeBoolean(e.isLeader);
            buf.writeFloat(e.health);
            buf.writeFloat(e.maxHealth);
            buf.writeInt(e.armor);
            buf.writeInt(e.food);
            buf.writeInt(e.totems);
            buf.writeBoolean(e.inCombat);
            buf.writeDouble(e.x);
            buf.writeDouble(e.y);
            buf.writeDouble(e.z);
            buf.writeUtf(e.dimension);
            buf.writeFloat(e.damageDealt);
            buf.writeFloat(e.damageTaken);
            buf.writeInt(e.deaths);
        }
    }

    public static SyncPartyPacket decode(FriendlyByteBuf buf) {
        boolean inParty = buf.readBoolean();
        boolean isLeader = buf.readBoolean();
        String inviterName = buf.readUtf();
        List<PlayerEntry> members = readPlayerList(buf);
        List<PlayerEntry> avail = readPlayerList(buf);

        int gSize = buf.readInt();
        List<GraveEntry> graves = new ArrayList<>();
        for (int i = 0; i < gSize; i++) {
            graves.add(new GraveEntry(buf.readUtf(), buf.readUtf(), buf.readDouble(), buf.readDouble(), buf.readDouble(), buf.readUtf()));
        }

        int wSize = buf.readInt();
        List<SharedWaypointEntry> wps = new ArrayList<>();
        for (int i = 0; i < wSize; i++) {
            wps.add(new SharedWaypointEntry(buf.readUtf(), buf.readUtf(), buf.readUtf(), buf.readDouble(), buf.readDouble(), buf.readDouble(), buf.readUtf(), buf.readInt(), buf.readUtf()));
        }

        int rSize = buf.readInt();
        List<String> route = new ArrayList<>();
        for (int i = 0; i < rSize; i++) route.add(buf.readUtf());

        int lSize = buf.readInt();
        List<String> logs = new ArrayList<>();
        for (int i = 0; i < lSize; i++) logs.add(buf.readUtf());

        return new SyncPartyPacket(inParty, isLeader, inviterName, members, avail, graves, wps, route, logs);
    }

    private static List<PlayerEntry> readPlayerList(FriendlyByteBuf buf) {
        int size = buf.readInt();
        List<PlayerEntry> list = new ArrayList<>();
        for (int i = 0; i < size; i++) {
            list.add(new PlayerEntry(
                    buf.readUUID(),
                    buf.readUtf(),
                    buf.readBoolean(),
                    buf.readFloat(),
                    buf.readFloat(),
                    buf.readInt(),
                    buf.readInt(),
                    buf.readInt(),
                    buf.readBoolean(),
                    buf.readDouble(),
                    buf.readDouble(),
                    buf.readDouble(),
                    buf.readUtf(),
                    buf.readFloat(),
                    buf.readFloat(),
                    buf.readInt()
            ));
        }
        return list;
    }

    public static void handle(SyncPartyPacket msg, Supplier<NetworkEvent.Context> ctx) {
        ctx.get().enqueueWork(() -> {
            boolean structureChanged = PartyScreen.cachedData.inParty != msg.inParty
                    || PartyScreen.cachedData.isLeader != msg.isLeader
                    || !PartyScreen.cachedData.inviterName.equals(msg.inviterName)
                    || PartyScreen.cachedData.members.size() != msg.members.size()
                    || PartyScreen.cachedData.availablePlayers.size() != msg.availablePlayers.size()
                    || PartyScreen.cachedData.graves.size() != msg.graves.size()
                    || PartyScreen.cachedData.sharedWaypoints.size() != msg.sharedWaypoints.size()
                    || !PartyScreen.cachedData.sharedRoute.equals(msg.sharedRoute);

            PartyScreen.cachedData = msg;
            String selfName = Minecraft.getInstance().player != null ? Minecraft.getInstance().player.getName().getString() : "";
            WaypointManager.syncFromServer(msg.graves, msg.sharedWaypoints, msg.sharedRoute, selfName);

            if (structureChanged) {
                PartyScreen.needsRebuild = true;
            }
        });
        ctx.get().setPacketHandled(true);
    }
}

