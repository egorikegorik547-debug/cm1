package ru.friend.combatmarker;

import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.RespawnAnchorBlock;
import net.minecraft.world.level.block.state.BlockState;

import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;

public class SpawnPointManager {
    public static class SpawnPoint {
        public final String id;
        public String name;
        public final int bx, by, bz;
        public final String dimension;
        public final String worldUid;

        public SpawnPoint(String id, String name, int bx, int by, int bz, String dimension, String worldUid) {
            this.id = id;
            this.name = name;
            this.bx = bx;
            this.by = by;
            this.bz = bz;
            this.dimension = dimension;
            this.worldUid = worldUid;
        }
    }

    public static final List<SpawnPoint> SPAWNS = new ArrayList<>();
    public static boolean isChoosingRespawn = false;
    private static final Path SAVE_PATH = Paths.get("config", "combatmarker_spawns.txt");

    public static String getCurrentWorldUid() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.getSingleplayerServer() != null) {
            return "sp_" + mc.getSingleplayerServer().getWorldData().getLevelName();
        }
        if (mc.getCurrentServer() != null) {
            return "mp_" + mc.getCurrentServer().ip;
        }
        return "default";
    }

    public static List<SpawnPoint> getCurrentWorldSpawns() {
        String uid = getCurrentWorldUid();
        List<SpawnPoint> list = new ArrayList<>();
        for (SpawnPoint sp : SPAWNS) {
            if (sp.worldUid.equals(uid)) list.add(sp);
        }
        return list;
    }

    // Привязать точку спавна по связке клавиш Ctrl+B рядом с кроватью или якорем возрождения
    public static boolean tryBindNearBed(String customName) {
        Minecraft mc = Minecraft.getInstance();
        Player player = mc.player;
        Level level = mc.level;
        if (player == null || level == null) return false;

        BlockPos center = player.blockPosition();
        BlockPos foundBed = null;
        double bestDist = Double.MAX_VALUE;

        for (int dx = -5; dx <= 5; dx++) {
            for (int dy = -3; dy <= 3; dy++) {
                for (int dz = -5; dz <= 5; dz++) {
                    BlockPos pos = center.offset(dx, dy, dz);
                    BlockState st = level.getBlockState(pos);
                    if (st.getBlock() instanceof BedBlock || st.getBlock() instanceof RespawnAnchorBlock) {
                        double d = pos.distSqr(center);
                        if (d < bestDist) {
                            bestDist = d;
                            foundBed = pos;
                        }
                    }
                }
            }
        }

        if (foundBed == null) {
            player.displayClientMessage(
                    Component.literal("✖ Подойдите ближе к кровати (в радиусе 5 блоков), чтобы поставить спавн!")
                            .withStyle(ChatFormatting.RED),
                    true
            );
            return false;
        }

        String uid = getCurrentWorldUid();
        String dim = level.dimension().location().getPath();
        final BlockPos bedPos = foundBed;

        // Проверяем, нет ли уже привязки к этой же кровати
        for (SpawnPoint existing : SPAWNS) {
            if (existing.worldUid.equals(uid) && existing.dimension.equals(dim)
                    && Math.abs(existing.bx - bedPos.getX()) <= 1
                    && Math.abs(existing.by - bedPos.getY()) <= 1
                    && Math.abs(existing.bz - bedPos.getZ()) <= 1) {
                if (customName != null && !customName.trim().isEmpty()) {
                    existing.name = customName.trim();
                    save();
                }
                player.displayClientMessage(
                        Component.literal("✔ Точка спавна [" + existing.name + "] обновлена!")
                                .withStyle(ChatFormatting.GREEN),
                        true
                );
                return true;
            }
        }

        List<SpawnPoint> worldSpawns = getCurrentWorldSpawns();
        if (worldSpawns.size() >= 8) {
            player.displayClientMessage(
                    Component.literal("⚠ Максимум 8 точек спавна в одном мире! Удалите старую в меню карты.")
                            .withStyle(ChatFormatting.YELLOW),
                    true
            );
            return false;
        }

        String name = (customName == null || customName.trim().isEmpty())
                ? "Спавн #" + (worldSpawns.size() + 1)
                : customName.trim();

        SPAWNS.add(new SpawnPoint(UUID.randomUUID().toString(), name, bedPos.getX(), bedPos.getY(), bedPos.getZ(), dim, uid));
        save();

        player.displayClientMessage(
                Component.literal("🛏 Точка спавна [" + name + "] установлена на [" + bedPos.getX() + ", " + bedPos.getY() + ", " + bedPos.getZ() + "]!")
                        .withStyle(ChatFormatting.AQUA),
                true
        );
        return true;
    }

    public static void removeSpawn(String id) {
        SPAWNS.removeIf(s -> s.id.equals(id));
        save();
    }

    public static void save() {
        try {
            Files.createDirectories(SAVE_PATH.getParent());
            List<String> lines = new ArrayList<>();
            for (SpawnPoint s : SPAWNS) {
                String safeName = s.name.replace("|", "/");
                lines.add(String.join("|",
                        s.id, safeName,
                        String.valueOf(s.bx), String.valueOf(s.by), String.valueOf(s.bz),
                        s.dimension, s.worldUid
                ));
            }
            Files.write(SAVE_PATH, lines, StandardCharsets.UTF_8);
        } catch (Exception ignored) {}
    }

    public static void load() {
        SPAWNS.clear();
        if (!Files.exists(SAVE_PATH)) return;
        try {
            List<String> lines = Files.readAllLines(SAVE_PATH, StandardCharsets.UTF_8);
            for (String line : lines) {
                String[] p = line.split("\\|");
                if (p.length >= 7) {
                    SPAWNS.add(new SpawnPoint(
                            p[0], p[1],
                            Integer.parseInt(p[2]), Integer.parseInt(p[3]), Integer.parseInt(p[4]),
                            p[5], p[6]
                    ));
                }
            }
        } catch (Exception ignored) {}
    }
}
