package ru.friend.combatmarker;

import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.RespawnAnchorBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

import java.util.UUID;
import java.util.function.Supplier;

public class PartyActionPacket {
    public enum Action {
        REQUEST_SYNC, INVITE, ACCEPT, DECLINE, LEAVE_OR_KICK, OPEN_UI,
        ADD_SHARED_WP, REMOVE_SHARED_WP, TOGGLE_SHARED_ROUTE, CLEAR_SHARED_ROUTE,
        RESPAWN_AT_BED, REMOVE_GRAVE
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

    public static PartyActionPacket addWaypoint(String id, String name, double x, double y, double z, String dim, int color, String typeName) {
        return new PartyActionPacket(Action.ADD_SHARED_WP, new UUID(0, 0), id + "|" + typeName + "|" + name, dim, x, y, z, color);
    }

    public static PartyActionPacket removeWaypoint(String id) {
        return new PartyActionPacket(Action.REMOVE_SHARED_WP, new UUID(0, 0), id, "", 0, 0, 0, 0);
    }

    public static PartyActionPacket removeGrave(String graveId) {
        return new PartyActionPacket(Action.REMOVE_GRAVE, new UUID(0, 0), graveId, "", 0, 0, 0, 0);
    }

    public static PartyActionPacket toggleRoute(String id) {
        return new PartyActionPacket(Action.TOGGLE_SHARED_ROUTE, new UUID(0, 0), id, "", 0, 0, 0, 0);
    }

    public static PartyActionPacket clearRoute() {
        return new PartyActionPacket(Action.CLEAR_SHARED_ROUTE, new UUID(0, 0), "", "", 0, 0, 0, 0);
    }

    public static PartyActionPacket respawnAtBed(String spawnName, String dim, int bx, int by, int bz) {
        return new PartyActionPacket(Action.RESPAWN_AT_BED, new UUID(0, 0), spawnName, dim, bx, by, bz, 0);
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
                        String[] p = msg.strA.split("\\|", 3);
                        String wpId = p[0];
                        String wpType = p.length > 1 ? p[1] : "NORMAL";
                        String wpName = p.length > 2 ? p[2] : "Метка";
                        PartyManager.addSharedWaypoint(sender, wpId, wpName, msg.x, msg.y, msg.z, msg.strB, msg.color, wpType);
                    }
                    case REMOVE_SHARED_WP -> PartyManager.removeSharedWaypoint(sender, msg.strA);
                    case REMOVE_GRAVE -> PartyManager.removeGraveById(sender, msg.strA);
                    case TOGGLE_SHARED_ROUTE -> PartyManager.toggleSharedRoute(sender, msg.strA);
                    case CLEAR_SHARED_ROUTE -> PartyManager.clearSharedRoute(sender);
                    case RESPAWN_AT_BED -> handleRespawnAtBed(sender, msg);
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

    private static void handleRespawnAtBed(ServerPlayer sender, PartyActionPacket msg) {
        if (sender.getServer() == null) return;
        ResourceLocation dimLoc = new ResourceLocation(msg.strB.contains(":") ? msg.strB : "minecraft:" + msg.strB);
        ResourceKey<Level> targetKey = ResourceKey.create(Registries.DIMENSION, dimLoc);
        ServerLevel targetLevel = sender.getServer().getLevel(targetKey);
        if (targetLevel == null) targetLevel = sender.serverLevel();

        BlockPos bedPos = new BlockPos((int) msg.x, (int) msg.y, (int) msg.z);
        BlockState st = targetLevel.getBlockState(bedPos);
        boolean validBed = st.getBlock() instanceof BedBlock || st.getBlock() instanceof RespawnAnchorBlock;

        ServerPlayer fresh = sender.getServer().getPlayerList().respawn(sender, false);
        if (validBed) {
            fresh.teleportTo(targetLevel, bedPos.getX() + 0.5, bedPos.getY() + 0.65, bedPos.getZ() + 0.5, fresh.getYRot(), fresh.getXRot());
            fresh.sendSystemMessage(Component.literal("🛏 Вы возродились на точке [" + msg.strA + "]!")
                    .withStyle(ChatFormatting.GREEN));
        } else {
            fresh.sendSystemMessage(Component.literal("⚠ Кровать [" + msg.strA + "] была разрушена! Вы возродились на базовом спавне.")
                    .withStyle(ChatFormatting.YELLOW));
        }
        PartyManager.syncAllPlayers(sender.getServer());
    }
}
