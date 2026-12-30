package ru.friend.combatmarker;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.material.MapColor;
import net.minecraft.world.phys.AABB;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;

public class WorldMapRenderer {
    // Кэш отрисованных чанков по измерениям: dim -> (chunkKey -> int[256] ARGB)
    private static final Map<String, Map<Long, int[]>> EXPLORED_CHUNKS = new HashMap<>();
    private static String lastSavedDim = "";
    private static int dirtyCounter = 0;

    private static final Path FOG_DIR = Paths.get("config", "combatmarker_map");

    public static void clearCache() {
        // Очищаем только оперативный кэш перерисовки, но сохраняем открытую область
        EXPLORED_CHUNKS.clear();
        lastSavedDim = "";
    }

    // Вызывается каждый тик клиента: открывает чанки в радиусе 100 блоков вокруг игрока
    public static void tickExploreAroundPlayer(Player player, ClientLevel level) {
        if (player == null || level == null) return;
        String dim = level.dimension().location().getPath();
        if (!dim.equals(lastSavedDim)) {
            loadDimension(dim);
            lastSavedDim = dim;
        }

        Map<Long, int[]> dimMap = EXPLORED_CHUNKS.computeIfAbsent(dim, k -> new HashMap<>());
        int pChunkX = ((int) Math.floor(player.getX())) >> 4;
        int pChunkZ = ((int) Math.floor(player.getZ())) >> 4;
        int chunkRad = 7; // 7 чанков = ~112 блоков (покрывает круг 100м)

        boolean addedNew = false;
        for (int dx = -chunkRad; dx <= chunkRad; dx++) {
            for (int dz = -chunkRad; dz <= chunkRad; dz++) {
                double distBlocks = Math.hypot(dx * 16.0, dz * 16.0);
                if (distBlocks > 104.0) continue; // строго радиус 100 блоков

                int cx = pChunkX + dx;
                int cz = pChunkZ + dz;
                long key = (((long) cx) << 32) | (cz & 0xFFFFFFFFL);
                if (!dimMap.containsKey(key) && level.hasChunk(cx, cz)) {
                    int[] baked = bakeChunk(level, cx, cz);
                    if (baked != null) {
                        dimMap.put(key, baked);
                        addedNew = true;
                    }
                }
            }
        }

        if (addedNew) {
            dirtyCounter++;
            if (dirtyCounter >= 12) {
                dirtyCounter = 0;
                saveDimension(dim);
            }
        }
    }

    public static void renderTerrainAndMobs(GuiGraphics g, Minecraft mc, int mapX, int mapY, int mapW, int mapH,
                                            double camX, double camZ, double zoom, int mouseX, int mouseY) {
        ClientLevel level = mc.level;
        Player player = mc.player;
        if (level == null || player == null) return;

        // Обновляем область вокруг игрока прямо сейчас, если меню открыто
        tickExploreAroundPlayer(player, level);

        String dim = level.dimension().location().getPath();
        Map<Long, int[]> dimMap = EXPLORED_CHUNKS.getOrDefault(dim, Collections.emptyMap());

        int mapCx = mapX + mapW / 2;
        int mapCy = mapY + mapH / 2;

        // Фон неисследованной территории (Туман войны)
        g.fill(mapX, mapY, mapX + mapW, mapY + mapH, 0xFF06080E);

        int minBlockX = (int) Math.floor(camX - (mapW / 2.0) / zoom) - 1;
        int maxBlockX = (int) Math.ceil(camX + (mapW / 2.0) / zoom) + 1;
        int minBlockZ = (int) Math.floor(camZ - (mapH / 2.0) / zoom) - 1;
        int maxBlockZ = (int) Math.ceil(camZ + (mapH / 2.0) / zoom) + 1;

        int minChunkX = minBlockX >> 4;
        int maxChunkX = maxBlockX >> 4;
        int minChunkZ = minBlockZ >> 4;
        int maxChunkZ = maxBlockZ >> 4;

        int step = zoom < 0.25 ? 2 : 1;

        for (int cx = minChunkX; cx <= maxChunkX; cx++) {
            for (int cz = minChunkZ; cz <= maxChunkZ; cz++) {
                long key = (((long) cx) << 32) | (cz & 0xFFFFFFFFL);
                int[] colors = dimMap.get(key);

                int baseWorldX = cx << 4;
                int baseWorldZ = cz << 4;

                if (colors == null) {
                    // Неисследованный чанк — лёгкая сетка тумана войны
                    int sx0 = mapCx + (int) Math.floor((baseWorldX - camX) * zoom);
                    int sy0 = mapCy + (int) Math.floor((baseWorldZ - camZ) * zoom);
                    if (zoom >= 0.4) {
                        g.fill(sx0, sy0, sx0 + 1, sy0 + 1, 0x223A86FF);
                    }
                    continue;
                }

                for (int lx = 0; lx < 16; lx += step) {
                    int wx = baseWorldX + lx;
                    if (wx < minBlockX || wx > maxBlockX) continue;
                    int sx0 = mapCx + (int) Math.floor((wx - camX) * zoom);
                    int sx1 = mapCx + (int) Math.ceil((wx + step - camX) * zoom);
                    if (sx1 <= sx0) sx1 = sx0 + 1;

                    for (int lz = 0; lz < 16; lz += step) {
                        int wz = baseWorldZ + lz;
                        if (wz < minBlockZ || wz > maxBlockZ) continue;
                        int col = colors[(lz << 4) | lx];
                        if (col == 0) continue;

                        int sy0 = mapCy + (int) Math.floor((wz - camZ) * zoom);
                        int sy1 = mapCy + (int) Math.ceil((wz + step - camZ) * zoom);
                        if (sy1 <= sy0) sy1 = sy0 + 1;

                        g.fill(sx0, sy0, sx1, sy1, col);
                    }
                }
            }
        }

        // Граница радиуса разведки (100м) и радара мобов (50м)
        int playerSx = mapCx + (int) ((player.getX() - camX) * zoom);
        int playerSy = mapCy + (int) ((player.getZ() - camZ) * zoom);
        int exploreRadPx = (int) (100.0 * zoom);
        if (exploreRadPx >= 10 && exploreRadPx <= 1600) {
            drawCircleOutline(g, playerSx, playerSy, exploreRadPx, 0x444CC9F0);
        }
        int mobRadPx = (int) (50.0 * zoom);
        if (mobRadPx >= 8 && mobRadPx <= 1200) {
            drawCircleOutline(g, playerSx, playerSy, mobRadPx, 0x55FF595E);
        }

        // Отрисовка мобов в радиусе 50 метров от игрока
        AABB scanBox = player.getBoundingBox().inflate(50.0);
        List<Entity> entities = level.getEntities(player, scanBox, e -> e instanceof LivingEntity && !(e instanceof Player) && e.isAlive());

        String hoveredMobName = null;
        int hoveredMobX = 0, hoveredMobY = 0;

        for (Entity ent : entities) {
            double dx = ent.getX() - player.getX();
            double dz = ent.getZ() - player.getZ();
            if (dx * dx + dz * dz > 2500.0) continue;

            int mx = mapCx + (int) ((ent.getX() - camX) * zoom);
            int my = mapCy + (int) ((ent.getZ() - camZ) * zoom);
            if (mx < mapX || mx > mapX + mapW || my < mapY || my > mapY + mapH) continue;

            boolean isHostile = ent instanceof Enemy;
            int dotCol = isHostile ? 0xFFFF2A2A : 0xFF06D6A0;

            g.fill(mx - 2, my - 2, mx + 3, my + 3, 0xFF000000);
            g.fill(mx - 1, my - 1, mx + 2, my + 2, dotCol);

            if (Math.abs(mouseX - mx) <= 4 && Math.abs(mouseY - my) <= 4) {
                hoveredMobName = ent.getDisplayName().getString() + " (" + (int) Math.hypot(dx, dz) + "м)";
                hoveredMobX = mx;
                hoveredMobY = my;
            }
        }

        if (hoveredMobName != null) {
            g.drawCenteredString(mc.font, hoveredMobName, hoveredMobX, hoveredMobY - 12, 0xFFFFD166);
        }
    }

    private static int[] bakeChunk(ClientLevel level, int chunkX, int chunkZ) {
        LevelChunk chunk = level.getChunk(chunkX, chunkZ);
        int[] pixels = new int[256];
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        boolean hasCeiling = level.dimensionType().hasCeiling();
        int minBuildY = level.getMinBuildHeight();

        for (int lz = 0; lz < 16; lz++) {
            int prevY = -999;
            for (int lx = 0; lx < 16; lx++) {
                int wx = (chunkX << 4) + lx;
                int wz = (chunkZ << 4) + lz;

                int topY;
                if (hasCeiling) {
                    topY = 120;
                    while (topY > minBuildY + 1) {
                        pos.set(wx, topY, wz);
                        if (chunk.getBlockState(pos).isAir()) break;
                        topY--;
                    }
                    while (topY > minBuildY) {
                        pos.set(wx, topY, wz);
                        BlockState st = chunk.getBlockState(pos);
                        if (!st.isAir() && st.getMapColor(level, pos) != MapColor.NONE) break;
                        topY--;
                    }
                } else {
                    topY = chunk.getHeight(Heightmap.Types.WORLD_SURFACE, lx, lz);
                    while (topY > minBuildY) {
                        pos.set(wx, topY, wz);
                        BlockState st = chunk.getBlockState(pos);
                        if (!st.isAir() && st.getMapColor(level, pos) != MapColor.NONE) break;
                        topY--;
                    }
                }

                pos.set(wx, topY, wz);
                BlockState state = chunk.getBlockState(pos);
                MapColor mapColor = state.getMapColor(level, pos);
                if (mapColor == MapColor.NONE) {
                    pixels[(lz << 4) | lx] = 0xFF101522;
                    continue;
                }

                int rgb = mapColor.col;
                int r = (rgb >> 16) & 0xFF;
                int gr = (rgb >> 8) & 0xFF;
                int b = rgb & 0xFF;

                float shade = 1.0f;
                if (prevY != -999) {
                    if (topY > prevY) shade = 1.16f;
                    else if (topY < prevY) shade = 0.82f;
                }
                prevY = topY;

                r = Math.min(255, Math.max(0, (int) (r * shade)));
                gr = Math.min(255, Math.max(0, (int) (gr * shade)));
                b = Math.min(255, Math.max(0, (int) (b * shade)));

                pixels[(lz << 4) | lx] = (0xFF << 24) | (r << 16) | (gr << 8) | b;
            }
        }
        return pixels;
    }

    private static void saveDimension(String dim) {
        Map<Long, int[]> dimMap = EXPLORED_CHUNKS.get(dim);
        if (dimMap == null || dimMap.isEmpty()) return;
        try {
            Files.createDirectories(FOG_DIR);
            Path file = FOG_DIR.resolve(dim.replace(":", "_") + ".dat");
            try (DataOutputStream dos = new DataOutputStream(new BufferedOutputStream(Files.newOutputStream(file)))) {
                dos.writeInt(dimMap.size());
                for (Map.Entry<Long, int[]> e : dimMap.entrySet()) {
                    dos.writeLong(e.getKey());
                    for (int px : e.getValue()) dos.writeInt(px);
                }
            }
        } catch (Exception ignored) {}
    }

    private static void loadDimension(String dim) {
        Path file = FOG_DIR.resolve(dim.replace(":", "_") + ".dat");
        if (!Files.exists(file)) return;
        Map<Long, int[]> dimMap = EXPLORED_CHUNKS.computeIfAbsent(dim, k -> new HashMap<>());
        try (DataInputStream dis = new DataInputStream(new BufferedInputStream(Files.newInputStream(file)))) {
            int count = dis.readInt();
            for (int i = 0; i < count; i++) {
                long key = dis.readLong();
                int[] px = new int[256];
                for (int j = 0; j < 256; j++) px[j] = dis.readInt();
                dimMap.put(key, px);
            }
        } catch (Exception ignored) {}
    }

    private static void drawCircleOutline(GuiGraphics g, int cx, int cy, int r, int color) {
        int steps = Math.max(36, r * 2);
        for (int i = 0; i < steps; i++) {
            double ang = (2.0 * Math.PI * i) / steps;
            int px = cx + (int) Math.round(Math.cos(ang) * r);
            int py = cy + (int) Math.round(Math.sin(ang) * r);
            g.fill(px, py, px + 1, py + 1, color);
        }
    }
}
