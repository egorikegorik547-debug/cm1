package ru.friend.combatmarker;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

public class SyncCombatPacket {
    private final int ticksLeft;

    public SyncCombatPacket(int ticksLeft) {
        this.ticksLeft = ticksLeft;
    }

    public static void encode(SyncCombatPacket msg, FriendlyByteBuf buf) {
        buf.writeInt(msg.ticksLeft);
    }

    public static SyncCombatPacket decode(FriendlyByteBuf buf) {
        return new SyncCombatPacket(buf.readInt());
    }

    public static void handle(SyncCombatPacket msg, Supplier<NetworkEvent.Context> ctx) {
        ctx.get().enqueueWork(() -> {
            CombatHudOverlay.clientTicksLeft = msg.ticksLeft;
            CombatHudOverlay.lastSyncTime = System.currentTimeMillis();
        });
        ctx.get().setPacketHandled(true);
    }
}
