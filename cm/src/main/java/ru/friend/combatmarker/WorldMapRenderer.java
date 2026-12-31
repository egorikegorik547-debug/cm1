package ru.friend.combatmarker;

import com.mojang.blaze3d.platform.NativeImage;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.NeutralMob;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.material.MapColor;
import net.minecraft.world.phys.AABB;

import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;

public class WorldMapRenderer {
    private static final Map<String, Map<Long, int[]>> EXPLORED_CHUNKS = new ConcurrentHashMap<>();
    private static String lastLoadedDim = "";
    private static boolean hasUnsavedChanges = false;
    private static long lastSaveTimestamp = 0;
    private static boolean isSavingNow = false;
    private static boolean textureDirty = true;

    private static DynamicTexture mapTexture = null;
    private static ResourceLocation mapTextureLoc = null;
    private static int texW = 0;
    private static int texH = 0;
    private static double lastCamX = Double.NaN;
    private static double lastCamZ = Double.NaN;
    private static double lastZoom = Double.NaN;
    private static int lastChunkCount = -1;

    private static final Path FOG_DIR = Paths.get("config", "combatmarker_map");

    public static void clearCache() {
        EXPLORED_CHUNKS.clear();
        lastLoadedDim = "";
        textureDirty = true;
    }

    private static String getStorageKey(String dim) {
        return SpawnPointManager.getCurrentWorldUid().replaceAll("[^a-zA-Z0-9_.-]", "_") + "_" + dim.replace(":", "_");
    }

    public static void tickExploreAroundPlayer(Player player, ClientLevel level) {
        if (player == null || level == null) return;
        String dim = level.dimension().location().getPath();
        String storageKey = getStorageKey(dim);
        if (!storageKey.equals(lastLoadedDim)) {
            loadDimension(storageKey);
            lastLoadedDim = storageKey;
            textureDirty = true;
        }

        Map<Long, int[]> dimMap = EXPLORED_CHUNKS.computeIfAbsent(storageKey, k -> new ConcurrentHashMap<>());
        int pChunkX = ((int) Math.floor(player.getX())) >> 4;
        int pChunkZ = ((int) Math.floor(player.getZ())) >> 4;
        int chunkRad = 7;

        int bakedBudget = 2;
        for (int dx = -chunkRad; dx <= chunkRad && bakedBudget > 0; dx++) {
            for (int dz = -chunkRad; dz <= chunkRad && bakedBudget > 0; dz++) {
                if (dx * dx + dz * dz > 42) continue;

                int cx = pChunkX + dx;
                int cz = pChunkZ + dz;
                long key = (((long) cx) << 32) | (cz & 0xFFFFFFFFL);
                if (!dimMap.containsKey(key) && level.hasChunk(cx, cz)) {
                    int[] baked = bakeChunk(level, cx, cz);
                    if (baked != null) {
                        dimMap.put(key, baked);
                        hasUnsavedChanges = true;
                        textureDirty = true;
                        bakedBudget--;
                    }
                }
            }
        }

        long now = System.currentTimeMillis();
        if (hasUnsavedChanges && !isSavingNow && (now - lastSaveTimestamp > 15000L)) {
            hasUnsavedChanges = false;
            lastSaveTimestamp = now;
            saveDimensionAsync(storageKey, new HashMap<>(dimMap));
        }
    }

    private static void ensureTextureSize(Minecraft mc, int w, int h) {
        if (mapTexture == null || texW != w || texH != h) {
            if (mapTexture != null) {
                mapTexture.close();
            }
            texW = Math.max(16, w);
            texH = Math.max(16, h);
            mapTexture = new DynamicTexture(texW, texH, false);
            mapTextureLoc = mc.getTextureManager().register("combatmarker_gpu_map", mapTexture);
            textureDirty = true;
        }
    }

    private static void rebuildGpuTexture(Map<Long, int[]> dimMap, int w, int h, double camX, double camZ, double zoom) {
        NativeImage img = mapTexture.getPixels();
        if (img == null) return;

        int halfW = w / 2;
        int halfH = h / 2;
        double invZoom = 1.0 / zoom;
        final int fogAbgr = 0xFF0E0806;

        int[] wxLookup = new int[w];
        for (int px = 0; px < w; px++) {
            wxLookup[px] = (int) Math.floor(camX + (px - halfW) * invZoom);
        }

        for (int py = 0; py < h; py++) {
            int wz = (int) Math.floor(camZ + (py - halfH) * invZoom);
            int cz = wz >> 4;
            int lz = wz & 15;
            long czPart = cz & 0xFFFFFFFFL;

            int cachedCx = Integer.MIN_VALUE;
            int[] cachedChunk = null;

            for (int px = 0; px < w; px++) {
                int wx = wxLookup[px];
                int cx = wx >> 4;
                if (cx != cachedCx) {
                    cachedCx = cx;
                    long key = (((long) cx) << 32) | czPart;
                    cachedChunk = dimMap.get(key);
                }

                if (cachedChunk == null) {
                    img.setPixelRGBA(px, py, fogAbgr);
                } else {
                    int argb = cachedChunk[(lz << 4) | (wx & 15)];
                    int r = (argb >> 16) & 0xFF;
                    int g = (argb >> 8) & 0xFF;
                    int b = argb & 0xFF;
                    int abgr = 0xFF000000 | (b << 16) | (g << 8) | r;
                    img.setPixelRGBA(px, py, abgr);
                }
            }
        }

        mapTexture.upload();
        lastCamX = camX;
        lastCamZ = camZ;
        lastZoom = zoom;
        lastChunkCount = dimMap.size();
        textureDirty = false;
    }

    public static void renderTerrainAndMobs(GuiGraphics g, Minecraft mc, int mapX, int mapY, int mapW, int mapH,
                                            double camX, double camZ, double zoom, int mouseX, int mouseY) {
        ClientLevel level = mc.level;
        Player player = mc.player;
        if (level == null || player == null) return;

        String dim = level.dimension().location().getPath();
        String storageKey = getStorageKey(dim);
        if (!storageKey.equals(lastLoadedDim)) {
            loadDimension(storageKey);
            lastLoadedDim = storageKey;
            textureDirty = true;
        }
        Map<Long, int[]> dimMap = EXPLORED_CHUNKS.getOrDefault(storageKey, Collections.emptyMap());

        int minChunkX = ((int) Math.floor(camX - (mapW / 2.0) / zoom)) >> 4;
        int maxChunkX = ((int) Math.ceil(camX + (mapW / 2.0) / zoom)) >> 4;
        int minChunkZ = ((int) Math.floor(camZ - (mapH / 2.0) / zoom)) >> 4;
        int maxChunkZ = ((int) Math.ceil(camZ + (mapH / 2.0) / zoom)) >> 4;

        int bakeBudget = 3;
        for (int cx = minChunkX; cx <= maxChunkX && bakeBudget > 0; cx++) {
            for (int cz = minChunkZ; cz <= maxChunkZ && bakeBudget > 0; cz++) {
                long key = (((long) cx) << 32) | (cz & 0xFFFFFFFFL);
                if (!dimMap.containsKey(key) && level.hasChunk(cx, cz)) {
                    double cCenterX = (cx << 4) + 8.0;
                    double cCenterZ = (cz << 4) + 8.0;
                    if (Math.hypot(cCenterX - player.getX(), cCenterZ - player.getZ()) <= 104.0) {
                        int[] baked = bakeChunk(level, cx, cz);
                        if (baked != null) {
                            dimMap.put(key, baked);
                            hasUnsavedChanges = true;
                            textureDirty = true;
                            bakeBudget--;
                        }
                    }
                }
            }
        }

        ensureTextureSize(mc, mapW, mapH);
        if (textureDirty || camX != lastCamX || camZ != lastCamZ || zoom != lastZoom || dimMap.size() != lastChunkCount) {
            rebuildGpuTexture(dimMap, texW, texH, camX, camZ, zoom);
        }

        if (mapTextureLoc != null) {
            g.blit(mapTextureLoc, mapX, mapY, 0, 0, mapW, mapH, texW, texH);
        }

        int mapCx = mapX + mapW / 2;
        int mapCy = mapY + mapH / 2;

        int playerSx = mapCx + (int) ((player.getX() - camX) * zoom);
        int playerSy = mapCy + (int) ((player.getZ() - camZ) * zoom);
        int exploreRadPx = (int) (100.0 * zoom);
        if (exploreRadPx >= 10 && exploreRadPx <= 1400) {
            drawCircleOutline(g, playerSx, playerSy, exploreRadPx, 0x334CC9F0);
        }
        int mobRadPx = (int) (50.0 * zoom);
        if (mobRadPx >= 8 && mobRadPx <= 1000) {
            drawCircleOutline(g, playerSx, playerSy, mobRadPx, 0x44FF595E);
        }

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

            int dotCol;
            String typeTag;
            if (ent instanceof NeutralMob neutral) {
                if (neutral.isAngry()) {
                    dotCol = 0xFFFF2A2A;
                    typeTag = " [Агр. нейтр.]";
                } else {
                    dotCol = 0xFFFFD166;
                    typeTag = " [Нейтр.]";
                }
            } else if (ent instanceof Enemy) {
                dotCol = 0xFFFF2A2A;
                typeTag = " [Враг]";
            } else {
                dotCol = 0xFF06D6A0;
                typeTag = " [Мирный]";
            }

            g.fill(mx - 2, my - 2, mx + 3, my + 3, 0xFF000000);
            g.fill(mx - 1, my - 1, mx + 2, my + 2, dotCol);

            if (Math.abs(mouseX - mx) <= 4 && Math.abs(mouseY - my) <= 4) {
                hoveredMobName = ent.getDisplayName().getString() + typeTag + " (" + (int) Math.hypot(dx, dz) + "м)";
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
                    topY = 110;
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
                    if (topY > prevY) shade = 1.15f;
                    else if (topY < prevY) shade = 0.83f;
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

    private static void saveDimensionAsync(String storageKey, Map<Long, int[]> snapshot) {
        if (snapshot.isEmpty()) return;
        isSavingNow = true;
        CompletableFuture.runAsync(() -> {
            try {
                Files.createDirectories(FOG_DIR);
                Path file = FOG_DIR.resolve(storageKey + ".dat");
                try (DataOutputStream dos = new DataOutputStream(new BufferedOutputStream(Files.newOutputStream(file)))) {
                    dos.writeInt(snapshot.size());
                    for (Map.Entry<Long, int[]> e : snapshot.entrySet()) {
                        dos.writeLong(e.getKey());
                        for (int px : e.getValue()) dos.writeInt(px);
                    }
                }
            } catch (Exception ignored) {
            } finally {
                isSavingNow = false;
            }
        });
    }

    private static void loadDimension(String storageKey) {
        Path file = FOG_DIR.resolve(storageKey + ".dat");
        if (!Files.exists(file)) return;
        Map<Long, int[]> dimMap = EXPLORED_CHUNKS.computeIfAbsent(storageKey, k -> new ConcurrentHashMap<>());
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
        int steps = Math.min(90, Math.max(32, r));
        for (int i = 0; i < steps; i++) {
            double ang = (2.0 * Math.PI * i) / steps;
            int px = cx + (int) Math.round(Math.cos(ang) * r);
            int py = cy + (int) Math.round(Math.sin(ang) * r);
            g.fill(px, py, px + 1, py + 1, color);
        }
    }
}
