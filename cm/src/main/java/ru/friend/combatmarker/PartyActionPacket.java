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
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;
import net.minecraftforge.network.PacketDistributor;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;

public class PartyActionPacket {
    public enum Action {
        REQUEST_SYNC, INVITE, ACCEPT, DECLINE, LEAVE_OR_KICK, OPEN_UI,
        ADD_SHARED_WP, REMOVE_SHARED_WP, TOGGLE_SHARED_ROUTE, CLEAR_SHARED_ROUTE,
        RESPAWN_AT_BED, REMOVE_GRAVE, TACTICAL_PING
    }

    public record PendingBedRespawn(String name, String dim, int bx, int by, int bz) {}
    public static final Map<UUID, PendingBedRespawn> PENDING_RESPAWNS = new ConcurrentHashMap<>();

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

    public static PartyActionPacket sendPing(String pingId, String label, double x, double y, double z, String dim, int color) {
        return new PartyActionPacket(Action.TACTICAL_PING, new UUID(0, 0), pingId + "|" + label, dim, x, y, z, color);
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
                    case RESPAWN_AT_BED -> {
                        PENDING_RESPAWNS.put(sender.getUUID(), new PendingBedRespawn(
                                msg.strA, msg.strB, (int) Math.floor(msg.x), (int) Math.floor(msg.y), (int) Math.floor(msg.z)
                        ));
                    }
                    case TACTICAL_PING -> {
                        // Пересылаем 3D-пинг всем союзникам в отряде
                        if (sender.getServer() != null) {
                            String[] parts = msg.strA.split("\\|", 2);
                            String pingId = parts[0];
                            String label = parts.length > 1 ? parts[1] : "Пинг";
                            PartyActionPacket broadcast = new PartyActionPacket(
                                    Action.TACTICAL_PING, sender.getUUID(),
                                    pingId + "|" + sender.getName().getString() + "|" + label,
                                    msg.strB, msg.x, msg.y, msg.z, msg.color
                            );
                            for (ServerPlayer other : sender.getServer().getPlayerList().getPlayers()) {
                                if (!other.getUUID().equals(sender.getUUID()) && PartyManager.areInSameParty(sender.getUUID(), other.getUUID())) {
                                    CombatMarkerMod.CHANNEL.send(PacketDistributor.PLAYER.with(() -> other), broadcast);
                                }
                            }
                        }
                    }
                    default -> {}
                }
            } else {
                DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> {
                    if (msg.action == Action.OPEN_UI) {
                        Minecraft.getInstance().setScreen(new PartyScreen(0));
                    } else if (msg.action == Action.TACTICAL_PING) {
                        String[] parts = msg.strA.split("\\|", 3);
                        if (parts.length >= 3) {
                            PingManager.addOrReplacePing(parts[0], parts[1], parts[2], msg.x, msg.y, msg.z, msg.strB, msg.color);
                        }
                    }
                });
            }
        });
        ctx.get().setPacketHandled(true);
    }

    public static void applyPendingBedTeleport(ServerPlayer player) {
        PendingBedRespawn pending = PENDING_RESPAWNS.remove(player.getUUID());
        if (pending == null || player.getServer() == null) return;

        ResourceLocation dimLoc = new ResourceLocation(pending.dim.contains(":") ? pending.dim : "minecraft:" + pending.dim);
        ResourceKey<Level> targetKey = ResourceKey.create(Registries.DIMENSION, dimLoc);
        ServerLevel targetLevel = player.getServer().getLevel(targetKey);
        if (targetLevel == null) targetLevel = player.serverLevel();

        BlockPos bedPos = new BlockPos(pending.bx, pending.by, pending.bz);
        BlockState st = targetLevel.getBlockState(bedPos);
        boolean validBed = st.getBlock() instanceof BedBlock || st.getBlock() instanceof RespawnAnchorBlock;

        if (validBed) {
            Vec3 dest = findSafeBedSpot(targetLevel, bedPos);
            player.teleportTo(targetLevel, dest.x, dest.y, dest.z, player.getYRot(), player.getXRot());
            player.fallDistance = 0f;
            player.sendSystemMessage(Component.literal("🛏 Вы возродились на точке [" + pending.name + "]!")
                    .withStyle(ChatFormatting.GREEN));
        } else {
            player.sendSystemMessage(Component.literal("⚠ Кровать [" + pending.name + "] была разрушена! Вы возродились на базовом спавне.")
                    .withStyle(ChatFormatting.YELLOW));
        }
        PartyManager.syncAllPlayers(player.getServer());
    }

    private static Vec3 findSafeBedSpot(ServerLevel level, BlockPos bedPos) {
        int[][] offsets = {
            {0, 1, 0}, {1, 0, 0}, {-1, 0, 0}, {0, 0, 1}, {0, 0, -1},
            {1, 0, 1}, {-1, 0, 1}, {1, 0, -1}, {-1, 0, -1},
            {1, 1, 0}, {-1, 1, 0}, {0, 1, 1}, {0, 1, -1}, {0, 2, 0}
        };
        for (int[] off : offsets) {
            BlockPos feet = bedPos.offset(off[0], off[1], off[2]);
            BlockPos head = feet.above();
            if (!level.getBlockState(feet).blocksMotion() && !level.getBlockState(head).blocksMotion()) {
                return new Vec3(feet.getX() + 0.5, feet.getY() + 0.1, feet.getZ() + 0.5);
            }
        }
        return new Vec3(bedPos.getX() + 0.5, bedPos.getY() + 1.2, bedPos.getZ() + 0.5);
    }
}
