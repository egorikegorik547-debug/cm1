package ru.friend.combatmarker;

import net.minecraft.client.Minecraft;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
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
            boolean inCombat,
            float health,
            float maxHealth,
            int armor,
            int food,
            int totems,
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
        this.inviterName = inviterName != null ? inviterName : "";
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

        buf.writeInt(msg.members.size());
        for (PlayerEntry e : msg.members) writePlayerEntry(buf, e);

        buf.writeInt(msg.availablePlayers.size());
        for (PlayerEntry e : msg.availablePlayers) writePlayerEntry(buf, e);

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
        for (String log : msg.combatLogs) buf.writeUtf(log);
    }

    private static void writePlayerEntry(FriendlyByteBuf buf, PlayerEntry e) {
        buf.writeUUID(e.uuid);
        buf.writeUtf(e.name);
        buf.writeBoolean(e.isLeader);
        buf.writeBoolean(e.inCombat);
        buf.writeFloat(e.health);
        buf.writeFloat(e.maxHealth);
        buf.writeInt(e.armor);
        buf.writeInt(e.food);
        buf.writeInt(e.totems);
        buf.writeDouble(e.x);
        buf.writeDouble(e.y);
        buf.writeDouble(e.z);
        buf.writeUtf(e.dimension);
        buf.writeFloat(e.damageDealt);
        buf.writeFloat(e.damageTaken);
        buf.writeInt(e.deaths);
    }

    public static SyncPartyPacket decode(FriendlyByteBuf buf) {
        boolean inParty = buf.readBoolean();
        boolean isLeader = buf.readBoolean();
        String inviter = buf.readUtf();

        int mCount = buf.readInt();
        List<PlayerEntry> members = new ArrayList<>(mCount);
        for (int i = 0; i < mCount; i++) members.add(readPlayerEntry(buf));

        int aCount = buf.readInt();
        List<PlayerEntry> avail = new ArrayList<>(aCount);
        for (int i = 0; i < aCount; i++) avail.add(readPlayerEntry(buf));

        int gCount = buf.readInt();
        List<GraveEntry> graves = new ArrayList<>(gCount);
        for (int i = 0; i < gCount; i++) {
            graves.add(new GraveEntry(buf.readUtf(), buf.readUtf(), buf.readDouble(), buf.readDouble(), buf.readDouble(), buf.readUtf()));
        }

        int wCount = buf.readInt();
        List<SharedWaypointEntry> wps = new ArrayList<>(wCount);
        for (int i = 0; i < wCount; i++) {
            wps.add(new SharedWaypointEntry(buf.readUtf(), buf.readUtf(), buf.readUtf(),
                    buf.readDouble(), buf.readDouble(), buf.readDouble(), buf.readUtf(), buf.readInt(), buf.readUtf()));
        }

        int rCount = buf.readInt();
        List<String> route = new ArrayList<>(rCount);
        for (int i = 0; i < rCount; i++) route.add(buf.readUtf());

        int lCount = buf.readInt();
        List<String> logs = new ArrayList<>(lCount);
        for (int i = 0; i < lCount; i++) logs.add(buf.readUtf());

        return new SyncPartyPacket(inParty, isLeader, inviter, members, avail, graves, wps, route, logs);
    }

    private static PlayerEntry readPlayerEntry(FriendlyByteBuf buf) {
        return new PlayerEntry(
                buf.readUUID(), buf.readUtf(), buf.readBoolean(), buf.readBoolean(),
                buf.readFloat(), buf.readFloat(), buf.readInt(), buf.readInt(), buf.readInt(),
                buf.readDouble(), buf.readDouble(), buf.readDouble(), buf.readUtf(),
                buf.readFloat(), buf.readFloat(), buf.readInt()
        );
    }

    public static void handle(SyncPartyPacket msg, Supplier<NetworkEvent.Context> ctx) {
        ctx.get().enqueueWork(() -> {
            DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> {
                PartyScreen.cachedData = msg;
                PartyScreen.needsRebuild = true;
                String selfName = Minecraft.getInstance().player != null
                        ? Minecraft.getInstance().player.getName().getString()
                        : "";
                WaypointManager.syncFromServer(msg.graves, msg.sharedWaypoints, msg.sharedRoute, selfName);
            });
        });
        ctx.get().setPacketHandled(true);
    }
}

