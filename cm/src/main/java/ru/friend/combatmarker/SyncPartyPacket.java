package ru.friend.combatmarker;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.network.NetworkEvent;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Supplier;

public class SyncPartyPacket {
    public record PlayerEntry(UUID uuid, String name, boolean isLeader) {}

    public final boolean inParty;
    public final boolean isLeader;
    public final String inviterName;
    public final List<PlayerEntry> members;
    public final List<PlayerEntry> availablePlayers;

    public SyncPartyPacket(boolean inParty, boolean isLeader, String inviterName,
                           List<PlayerEntry> members, List<PlayerEntry> availablePlayers) {
        this.inParty = inParty;
        this.isLeader = isLeader;
        this.inviterName = inviterName;
        this.members = members;
        this.availablePlayers = availablePlayers;
    }

    public static void encode(SyncPartyPacket msg, FriendlyByteBuf buf) {
        buf.writeBoolean(msg.inParty);
        buf.writeBoolean(msg.isLeader);
        buf.writeUtf(msg.inviterName);
        buf.writeInt(msg.members.size());
        for (PlayerEntry e : msg.members) {
            buf.writeUUID(e.uuid);
            buf.writeUtf(e.name);
            buf.writeBoolean(e.isLeader);
        }
        buf.writeInt(msg.availablePlayers.size());
        for (PlayerEntry e : msg.availablePlayers) {
            buf.writeUUID(e.uuid);
            buf.writeUtf(e.name);
            buf.writeBoolean(e.isLeader);
        }
    }

    public static SyncPartyPacket decode(FriendlyByteBuf buf) {
        boolean inParty = buf.readBoolean();
        boolean isLeader = buf.readBoolean();
        String inviterName = buf.readUtf();
        int mSize = buf.readInt();
        List<PlayerEntry> members = new ArrayList<>();
        for (int i = 0; i < mSize; i++) {
            members.add(new PlayerEntry(buf.readUUID(), buf.readUtf(), buf.readBoolean()));
        }
        int aSize = buf.readInt();
        List<PlayerEntry> avail = new ArrayList<>();
        for (int i = 0; i < aSize; i++) {
            avail.add(new PlayerEntry(buf.readUUID(), buf.readUtf(), buf.readBoolean()));
        }
        return new SyncPartyPacket(inParty, isLeader, inviterName, members, avail);
    }

    public static void handle(SyncPartyPacket msg, Supplier<NetworkEvent.Context> ctx) {
        ctx.get().enqueueWork(() -> {
            PartyScreen.cachedData = msg;
            PartyScreen.needsRebuild = true;
        });
        ctx.get().setPacketHandled(true);
    }
}
