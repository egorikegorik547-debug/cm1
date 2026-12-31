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

    // GPU-текстура большой карты (N)
    private static DynamicTexture mapTexture = null;
    private static ResourceLocation mapTextureLoc = null;
    private static int texW = 0;
    private static int texH = 0;
    private static double lastCamX = Double.NaN;
    private static double lastCamZ = Double.NaN;
    private static double lastZoom = Double.NaN;
    private static int lastChunkCount = -1;

    // Отдельная GPU-текстура для компактного Мини-Радара в углу экрана (104x104)
    private static DynamicTexture miniTexture = null;
    private static ResourceLocation miniTextureLoc = null;
    private static final int MINI_SIZE = 104;
    private static int lastMiniPx = Integer.MIN_VALUE;
    private static int lastMiniPz = Integer.MIN_VALUE;
    private static int lastMiniChunks = -1;

    private static final Path FOG_DIR = Paths.get("config", "combatmarker_map");

    public static void clearCache() {
        EXPLORED_CHUNKS.clear();
        lastLoadedDim = "";
        textureDirty = true;
        lastMiniPx = Integer.MIN_VALUE;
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

    // Компактный стильный GPU Мини-Радар в левом верхнем углу экрана
    public static void renderMinimapHud(GuiGraphics g, Minecraft mc) {
        if (!ClientConfig.showMinimapHud || mc.player == null || mc.level == null) return;
        if (mc.screen instanceof PartyScreen) return; // не перекрываем открытое меню

        Player player = mc.player;
        ClientLevel level = mc.level;
        String dim = level.dimension().location().getPath();
        String storageKey = getStorageKey(dim);
        if (!storageKey.equals(lastLoadedDim)) {
            loadDimension(storageKey);
            lastLoadedDim = storageKey;
        }
        Map<Long, int[]> dimMap = EXPLORED_CHUNKS.getOrDefault(storageKey, Collections.emptyMap());

        if (miniTexture == null) {
            miniTexture = new DynamicTexture(MINI_SIZE, MINI_SIZE, false);
            miniTextureLoc = mc.getTextureManager().register("combatmarker_minimap", miniTexture);
        }

        int px = (int) Math.floor(player.getX());
        int pz = (int) Math.floor(player.getZ());

        // Перестраиваем текстуру мини-радара только когда игрок сдвинулся на целый блок или открылся новый чанк
        if (px != lastMiniPx || pz != lastMiniPz || dimMap.size() != lastMiniChunks) {
            NativeImage img = miniTexture.getPixels();
            if (img != null) {
                int half = MINI_SIZE / 2;
                final int fogAbgr = 0xFF0E0806;
                for (int sy = 0; sy < MINI_SIZE; sy++) {
                    int wz = pz + (sy - half);
                    int cz = wz >> 4;
                    int lz = wz & 15;
                    long czPart = cz & 0xFFFFFFFFL;

                    int cachedCx = Integer.MIN_VALUE;
                    int[] cachedChunk = null;

                    for (int sx = 0; sx < MINI_SIZE; sx++) {
                        int wx = px + (sx - half);
                        int cx = wx >> 4;
                        if (cx != cachedCx) {
                            cachedCx = cx;
                            cachedChunk = dimMap.get((((long) cx) << 32) | czPart);
                        }
                        if (cachedChunk == null) {
                            img.setPixelRGBA(sx, sy, fogAbgr);
                        } else {
                            int argb = cachedChunk[(lz << 4) | (wx & 15)];
                            int r = (argb >> 16) & 0xFF;
                            int gr = (argb >> 8) & 0xFF;
                            int b = argb & 0xFF;
                            img.setPixelRGBA(sx, sy, 0xFF000000 | (b << 16) | (gr << 8) | r);
                        }
                    }
                }
                miniTexture.upload();
            }
            lastMiniPx = px;
            lastMiniPz = pz;
            lastMiniChunks = dimMap.size();
        }

        ClientConfig.Theme theme = ClientConfig.getTheme();
        int boxX = 8;
        int boxY = 8;
        int brd = (0xEE << 24) | theme.primary;
        int corner = (0xFF << 24) | theme.secondary;

        // Рамка и угловые тактические засечки мини-радара
        g.fill(boxX - 1, boxY - 1, boxX + MINI_SIZE + 1, boxY + MINI_SIZE + 1, brd);
        g.fill(boxX - 2, boxY - 2, boxX + 10, boxY, corner);
        g.fill(boxX - 2, boxY - 2, boxX, boxY + 10, corner);
        g.fill(boxX + MINI_SIZE - 10, boxY + MINI_SIZE, boxX + MINI_SIZE + 2, boxY + MINI_SIZE + 2, corner);
        g.fill(boxX + MINI_SIZE, boxY + MINI_SIZE - 10, boxX + MINI_SIZE + 2, boxY + MINI_SIZE + 2, corner);

        if (miniTextureLoc != null) {
            g.blit(miniTextureLoc, boxX, boxY, 0, 0, MINI_SIZE, MINI_SIZE, MINI_SIZE, MINI_SIZE);
        }

        int cx = boxX + MINI_SIZE / 2;
        int cy = boxY + MINI_SIZE / 2;

        g.enableScissor(boxX, boxY, boxX + MINI_SIZE, boxY + MINI_SIZE);

        // Мобы в радиусе 50 метров на мини-радаре
        AABB scanBox = player.getBoundingBox().inflate(50.0);
        List<Entity> entities = level.getEntities(player, scanBox, e -> e instanceof LivingEntity && !(e instanceof Player) && e.isAlive());
        for (Entity ent : entities) {
            double dx = ent.getX() - player.getX();
            double dz = ent.getZ() - player.getZ();
            if (dx * dx + dz * dz > 2500.0) continue;
            int mx = cx + (int) dx;
            int my = cy + (int) dz;
            int dotCol = (ent instanceof NeutralMob n && !n.isAngry()) ? 0xFFFFD166 : ((ent instanceof Enemy || (ent instanceof NeutralMob n2 && n2.isAngry())) ? 0xFFFF2A2A : 0xFF06D6A0);
            g.fill(mx - 1, my - 1, mx + 2, my + 2, dotCol);
        }

        // Метки и могилы в радиусе мини-радара
        for (WaypointManager.Waypoint wp : WaypointManager.WAYPOINTS) {
            if (!wp.dimension.equals(dim)) continue;
            int wx = cx + (int) (wp.x - player.getX());
            int wy = cy + (int) (wp.z - player.getZ());
            if (wx >= boxX && wx <= boxX + MINI_SIZE && wy >= boxY && wy <= boxY + MINI_SIZE) {
                g.fill(wx - 2, wy - 2, wx + 3, wy + 3, 0xFF000000);
                g.fill(wx - 1, wy - 1, wx + 2, wy + 2, (0xFF << 24) | (wp.color & 0xFFFFFF));
            }
        }

        // Активные 3D-пинги на мини-радаре
        for (PingManager.TacticalPing ping : PingManager.ACTIVE_PINGS) {
            if (!ping.dimension.equals(dim)) continue;
            int pingX = cx + (int) (ping.x - player.getX());
            int pingY = cy + (int) (ping.z - player.getZ());
            if (pingX >= boxX && pingX <= boxX + MINI_SIZE && pingY >= boxY && pingY <= boxY + MINI_SIZE) {
                g.fill(pingX - 2, pingY - 2, pingX + 3, pingY + 3, (0xFF << 24) | (ping.color & 0xFFFFFF));
            }
        }

        // Союзники из отряда на мини-радаре
        for (SyncPartyPacket.PlayerEntry m : PartyScreen.cachedData.members) {
            if (!dim.equals(m.dimension()) || m.uuid().equals(player.getUUID())) continue;
            int sx = cx + (int) (m.x() - player.getX());
            int sy = cy + (int) (m.z() - player.getZ());
            if (sx >= boxX && sx <= boxX + MINI_SIZE && sy >= boxY && sy <= boxY + MINI_SIZE) {
                g.fill(sx - 2, sy - 2, sx + 3, sy + 3, 0xFF06D6A0);
            }
        }

        // Стрелка направления взгляда игрока в центре мини-радара
        double yawRad = Math.toRadians(player.getYRot() + 90.0);
        int tipX = cx + (int) Math.round(Math.cos(yawRad) * 6.0);
        int tipY = cy + (int) Math.round(Math.sin(yawRad) * 6.0);
        g.fill(cx - 2, cy - 2, cx + 3, cy + 3, 0xFFFFFFFF);
        g.fill(tipX - 1, tipY - 1, tipX + 2, tipY + 2, 0xFF4CC9F0);

        g.disableScissor();

        // Координаты и буква Севера под мини-радаром
        g.fill(boxX, boxY + MINI_SIZE - 10, boxX + MINI_SIZE, boxY + MINI_SIZE, 0xAA090C14);
        String coords = (int) player.getX() + ", " + (int) player.getY() + ", " + (int) player.getZ();
        g.drawCenteredString(mc.font, coords, cx, boxY + MINI_SIZE - 9, 0xFFE2E8F0);
        g.drawCenteredString(mc.font, "N", cx, boxY + 2, 0xFFFF595E);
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

        // Активные 3D-пинги на большой карте
        for (PingManager.TacticalPing ping : PingManager.ACTIVE_PINGS) {
            if (!ping.dimension.equals(dim)) continue;
            int px = mapCx + (int) ((ping.x - camX) * zoom);
            int py = mapCy + (int) ((ping.z - camZ) * zoom);
            if (px >= mapX && px <= mapX + mapW && py >= mapY && py <= mapY + mapH) {
                int col = (0xFF << 24) | (ping.color & 0xFFFFFF);
                g.fill(px - 4, py - 4, px + 5, py + 5, 0xFF000000);
                g.fill(px - 3, py - 3, px + 4, py + 4, col);
                g.drawCenteredString(mc.font, ping.label, px, py + 6, col);
            }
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
