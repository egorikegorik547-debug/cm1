package ru.friend.combatmarker;

import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.ProjectileUtil;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.EnderChestBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.*;

import java.util.Iterator;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;

public class PingManager {
    public static class TacticalPing {
        public final String id;
        public final String senderName;
        public final String label;
        public final double x, y, z;
        public final String dimension;
        public final int color;
        public final long expiresAt;

        public TacticalPing(String id, String senderName, String label, double x, double y, double z, String dimension, int color, long durationMs) {
            this.id = id;
            this.senderName = senderName;
            this.label = label;
            this.x = x;
            this.y = y;
            this.z = z;
            this.dimension = dimension;
            this.color = color;
            this.expiresAt = System.currentTimeMillis() + durationMs;
        }
    }

    public static final List<TacticalPing> ACTIVE_PINGS = new CopyOnWriteArrayList<>();

    public static void createPingFromLook() {
        Minecraft mc = Minecraft.getInstance();
        Player player = mc.player;
        if (player == null || mc.level == null) return;

        double maxRange = 120.0;
        Vec3 eyePos = player.getEyePosition(1.0f);
        Vec3 lookVec = player.getViewVector(1.0f);
        Vec3 endVec = eyePos.add(lookVec.scale(maxRange));

        // 1. Проверяем, смотрит ли игрок на сущность (моба или игрока)
        AABB searchBox = player.getBoundingBox().expandTowards(lookVec.scale(maxRange)).inflate(1.2);
        EntityHitResult entityHit = ProjectileUtil.getEntityHitResult(
                player, eyePos, endVec, searchBox,
                e -> !e.isSpectator() && e.isPickable() && e instanceof LivingEntity,
                maxRange * maxRange
        );

        // 2. Проверяем попадание взгляда в блок
        BlockHitResult blockHit = mc.level.clip(new ClipContext(
                eyePos, endVec, ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, player
        ));

        double entDistSq = entityHit != null ? eyePos.distanceToSqr(entityHit.getLocation()) : Double.MAX_VALUE;
        double blkDistSq = blockHit.getType() != HitResult.Type.MISS ? eyePos.distanceToSqr(blockHit.getLocation()) : Double.MAX_VALUE;

        String label;
        double px, py, pz;
        int color;

        if (entityHit != null && entDistSq <= blkDistSq) {
            Entity target = entityHit.getEntity();
            px = target.getX();
            py = target.getY() + target.getBbHeight() + 0.3;
            pz = target.getZ();
            boolean isEnemy = target instanceof Enemy;
            label = (isEnemy ? "⚔ " : "👁 ") + target.getDisplayName().getString();
            color = isEnemy ? 0xFF2A2A : 0xFFD166;
        } else if (blockHit.getType() != HitResult.Type.MISS) {
            BlockPos pos = blockHit.getBlockPos();
            BlockState state = mc.level.getBlockState(pos);
            Block block = state.getBlock();
            px = pos.getX() + 0.5;
            py = pos.getY() + 1.05;
            pz = pos.getZ() + 0.5;

            String blockName = block.getName().getString();
            String regName = block.getDescriptionId().toLowerCase();
            if (block instanceof ChestBlock || block instanceof EnderChestBlock || regName.contains("diamond") || regName.contains("ancient_debris") || regName.contains("gold") || regName.contains("emerald")) {
                label = "💎 " + blockName;
                color = 0xFFD166;
            } else if (regName.contains("spawner") || regName.contains("lava") || regName.contains("tnt")) {
                label = "⚠ " + blockName;
                color = 0xFF3B3B;
            } else {
                label = "📍 " + blockName;
                color = 0x4CC9F0;
            }
        } else {
            return;
        }

        String dim = mc.level.dimension().location().getPath();
        String sender = player.getName().getString();
        String pingId = UUID.randomUUID().toString();

        addOrReplacePing(pingId, sender, label, px, py, pz, dim, color);

        // Отправляем пинг всему отряду по сети
        CombatMarkerMod.CHANNEL.sendToServer(PartyActionPacket.sendPing(pingId, label, px, py, pz, dim, color));
    }

    public static void addOrReplacePing(String id, String senderName, String label, double x, double y, double z, String dim, int color) {
        ACTIVE_PINGS.removeIf(p -> p.senderName.equals(senderName));
        ACTIVE_PINGS.add(new TacticalPing(id, senderName, label, x, y, z, dim, color, 12000L));

        Minecraft mc = Minecraft.getInstance();
        if (mc.level != null && mc.player != null) {
            mc.level.playLocalSound(x, y, z, SoundEvents.EXPERIENCE_ORB_PICKUP, SoundSource.PLAYERS, 0.85f, 1.5f, false);
        }
    }

    public static void cleanupExpired() {
        long now = System.currentTimeMillis();
        ACTIVE_PINGS.removeIf(p -> now > p.expiresAt);
    }
}
