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
    public enum Action {
        REQUEST_SYNC, INVITE, ACCEPT, DECLINE, LEAVE_OR_KICK, OPEN_UI,
        ADD_SHARED_WP, REMOVE_SHARED_WP, TOGGLE_SHARED_ROUTE, CLEAR_SHARED_ROUTE
    }

    private final Action action;
    private final UUID targetUuid;
    private final String strA;
    private final String strB;
    private final double x, y, z;
    private final int color;

    public PartyActionPacket(Action action, UUID targetUuid) {
        this(action, targetUuid, "", "", 0, 0, 0, 0);
    }

    public PartyActionPacket(Action action, UUID targetUuid, String strA, String strB, double x, double y, double z, int color) {
        this.action = action;
        this.targetUuid = targetUuid;
        this.strA = strA != null ? strA : "";
        this.strB = strB != null ? strB : "";
        this.x = x;
        this.y = y;
        this.z = z;
        this.color = color;
    }

    public static PartyActionPacket addWaypoint(String id, String name, double x, double y, double z, String dim, int color) {
        return new PartyActionPacket(Action.ADD_SHARED_WP, new UUID(0, 0), id + "|" + name, dim, x, y, z, color);
    }

    public static PartyActionPacket removeWaypoint(String id) {
        return new PartyActionPacket(Action.REMOVE_SHARED_WP, new UUID(0, 0), id, "", 0, 0, 0, 0);
    }

    public static PartyActionPacket toggleRoute(String id) {
        return new PartyActionPacket(Action.TOGGLE_SHARED_ROUTE, new UUID(0, 0), id, "", 0, 0, 0, 0);
    }

    public static PartyActionPacket clearRoute() {
        return new PartyActionPacket(Action.CLEAR_SHARED_ROUTE, new UUID(0, 0), "", "", 0, 0, 0, 0);
    }

    public static void encode(PartyActionPacket msg, FriendlyByteBuf buf) {
        buf.writeEnum(msg.action);
        buf.writeUUID(msg.targetUuid);
        buf.writeUtf(msg.strA);
        buf.writeUtf(msg.strB);
        buf.writeDouble(msg.x);
        buf.writeDouble(msg.y);
        buf.writeDouble(msg.z);
        buf.writeInt(msg.color);
    }

    public static PartyActionPacket decode(FriendlyByteBuf buf) {
        return new PartyActionPacket(
                buf.readEnum(Action.class),
                buf.readUUID(),
                buf.readUtf(),
                buf.readUtf(),
                buf.readDouble(),
                buf.readDouble(),
                buf.readDouble(),
                buf.readInt()
        );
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
                    case ADD_SHARED_WP -> {
                        String[] p = msg.strA.split("\\|", 2);
                        String wpId = p[0];
                        String wpName = p.length > 1 ? p[1] : "Метка";
                        PartyManager.addSharedWaypoint(sender, wpId, wpName, msg.x, msg.y, msg.z, msg.strB, msg.color);
                    }
                    case REMOVE_SHARED_WP -> PartyManager.removeSharedWaypoint(sender, msg.strA);
                    case TOGGLE_SHARED_ROUTE -> PartyManager.toggleSharedRoute(sender, msg.strA);
                    case CLEAR_SHARED_ROUTE -> PartyManager.clearSharedRoute(sender);
                    default -> {}
                }
            } else if (msg.action == Action.OPEN_UI) {
                DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> {
                    Minecraft.getInstance().setScreen(new PartyScreen(0));
                });
            }
        });
        ctx.get().setPacketHandled(true);
    }
}
