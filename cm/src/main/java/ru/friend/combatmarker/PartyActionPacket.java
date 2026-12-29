package ru.friend.combatmarker;

import net.minecraft.client.Minecraft;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

import java.util.UUID;
import java.util.function.Supplier;

public class PartyActionPacket {
    public enum Action { REQUEST_SYNC, INVITE, ACCEPT, DECLINE, LEAVE_OR_KICK, OPEN_UI }

    private final Action action;
    private final UUID targetUuid;

    public PartyActionPacket(Action action, UUID targetUuid) {
        this.action = action;
        this.targetUuid = targetUuid;
    }

    public static void encode(PartyActionPacket msg, FriendlyByteBuf buf) {
        buf.writeEnum(msg.action);
        buf.writeUUID(msg.targetUuid);
    }

    public static PartyActionPacket decode(FriendlyByteBuf buf) {
        return new PartyActionPacket(buf.readEnum(Action.class), buf.readUUID());
    }

    public static void handle(PartyActionPacket msg, Supplier<NetworkEvent.Context> ctx) {
        ctx.get().enqueueWork(() -> {
            ServerPlayer sender = ctx.get().getSender();
            if (sender != null) {
                switch (msg.action) {
                    case REQUEST_SYNC -> PartyManager.syncForPlayer(sender);
                    case INVITE -> PartyManager.invite(sender, msg.targetUuid);
                    case ACCEPT -> PartyManager.acceptInvite(sender);
                    case DECLINE -> PartyManager.declineInvite(sender);
                    case LEAVE_OR_KICK -> PartyManager.leaveOrKick(sender, msg.targetUuid);
                    default -> {}
                }
            } else if (msg.action == Action.OPEN_UI) {
                DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> {
                    Minecraft.getInstance().setScreen(new PartyScreen());
                });
            }
        });
        ctx.get().setPacketHandled(true);
    }
}
