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
            double x,
            double y,
            double z,
            String dimension
    ) {}

    public record GraveEntry(
            String graveId,
            String ownerName,
            double x,
            double y,
            double z,
            String dimension
    ) {}

    public final boolean inParty;
    public final boolean isLeader;
    public final String inviterName;
    public final List<PlayerEntry> members;
    public final List<PlayerEntry> availablePlayers;
    public final List<GraveEntry> graves;

    public SyncPartyPacket(boolean inParty, boolean isLeader, String inviterName,
                           List<PlayerEntry> members, List<PlayerEntry> availablePlayers,
                           List<GraveEntry> graves) {
        this.inParty = inParty;
        this.isLeader = isLeader;
        this.inviterName = inviterName;
        this.members = members;
        this.availablePlayers = availablePlayers;
        this.graves = graves;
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
    }

    private static void writePlayerList(FriendlyByteBuf buf, List<PlayerEntry> list) {
        buf.writeInt(list.size());
        for (PlayerEntry e : list) {
            buf.writeUUID(e.uuid);
            buf.writeUtf(e.name);
            buf.writeBoolean(e.isLeader);
            buf.writeFloat(e.health);
            buf.writeFloat(e.maxHealth);
            buf.writeDouble(e.x);
            buf.writeDouble(e.y);
            buf.writeDouble(e.z);
            buf.writeUtf(e.dimension);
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
            graves.add(new GraveEntry(
                    buf.readUtf(),
                    buf.readUtf(),
                    buf.readDouble(),
                    buf.readDouble(),
                    buf.readDouble(),
                    buf.readUtf()
            ));
        }
        return new SyncPartyPacket(inParty, isLeader, inviterName, members, avail, graves);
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
                    buf.readDouble(),
                    buf.readDouble(),
                    buf.readDouble(),
                    buf.readUtf()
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
                    || PartyScreen.cachedData.graves.size() != msg.graves.size();

            PartyScreen.cachedData = msg;
            String selfName = Minecraft.getInstance().player != null ? Minecraft.getInstance().player.getName().getString() : "";
            WaypointManager.syncPartyGraves(msg.graves, selfName);

            if (structureChanged) {
                PartyScreen.needsRebuild = true;
            }
        });
        ctx.get().setPacketHandled(true);
    }
}
