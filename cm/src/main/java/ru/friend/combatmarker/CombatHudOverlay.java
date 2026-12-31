package ru.friend.combatmarker;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.PlayerFaceRenderer;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraftforge.client.gui.overlay.ForgeGui;
import net.minecraftforge.client.gui.overlay.IGuiOverlay;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Random;

public class CombatHudOverlay implements IGuiOverlay {
    public static int clientTicksLeft = 0;
    public static long lastSyncTime = 0;

    private static float slideAnim = 0.0f;
    private static long lastFrameTime = System.currentTimeMillis();
    private static int prevTicks = 0;
    private static float hitShake = 0.0f;
    private static final Random RAND = new Random();
    private static final List<Spark> SPARKS = new ArrayList<>();

    private static class Spark {
        float x, y, vx, vy, life, maxLife;
        int color;

        Spark(float x, float y, float vx, float vy, float life, int color) {
            this.x = x; this.y = y; this.vx = vx; this.vy = vy;
            this.life = life; this.maxLife = life; this.color = color;
        }
    }

        // Виджет закреплённого рецепта крафта из JEI в правом верхнем углу экрана
    private static void renderPinnedRecipeHud(GuiGraphics g, Minecraft mc, int screenWidth) {
        RecipeAndNoteManager.PinnedRecipe rec = RecipeAndNoteManager.getHudPinnedRecipe();
        if (rec == null || mc.player == null) return;

        net.minecraft.world.item.Item outItem = net.minecraftforge.registries.ForgeRegistries.ITEMS.getValue(rec.resultItemId);
        if (outItem == null || outItem == net.minecraft.world.item.Items.AIR) return;

        ClientConfig.Theme theme = ClientConfig.getTheme();
        int boxW = 148;
        int rows = rec.requiredCounts.size();
        int boxH = 26 + rows * 16;
        int x = screenWidth - boxW - 8;
        int y = 8;

        g.fill(x - 1, y - 1, x + boxW + 1, y + boxH + 1, (0xEE << 24) | theme.primary);
        g.fill(x, y, x + boxW, y + boxH, 0xCC0D1018);

        net.minecraft.world.item.ItemStack outStack = new net.minecraft.world.item.ItemStack(outItem, rec.resultCount);
        g.renderItem(outStack, x + 4, y + 3);
        String title = outStack.getHoverName().getString();
        if (title.length() > 16) title = title.substring(0, 16) + "..";
        g.drawString(mc.font, title, x + 23, y + 7, 0xFFFFFFFF, true);

        int ry = y + 23;
        for (java.util.Map.Entry<net.minecraft.resources.ResourceLocation, Integer> e : rec.requiredCounts.entrySet()) {
            net.minecraft.world.item.Item ingItem = net.minecraftforge.registries.ForgeRegistries.ITEMS.getValue(e.getKey());
            if (ingItem == null) continue;
            net.minecraft.world.item.ItemStack ingStack = new net.minecraft.world.item.ItemStack(ingItem);
            g.renderItem(ingStack, x + 5, ry - 2);

            int have = RecipeAndNoteManager.countItemInInventory(mc.player, e.getKey());
            int need = e.getValue();
            boolean enough = have >= need;

            String ingName = ingStack.getHoverName().getString();
            if (ingName.length() > 11) ingName = ingName.substring(0, 11) + "..";
            g.drawString(mc.font, ingName, x + 23, ry + 2, 0xFFE2E8F0, false);

            String cnt = have + "/" + need + (enough ? " ✔" : "");
            g.drawString(mc.font, cnt, x + boxW - 5 - mc.font.width(cnt), ry + 2, enough ? 0xFF06D6A0 : 0xFFFFD166, true);
            ry += 16;
        }
    }

    @Override
    public void render(ForgeGui gui, GuiGraphics g, float partialTick, int screenWidth, int screenHeight) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) return;

        long now = System.currentTimeMillis();
        float dt = Math.min(0.1f, (now - lastFrameTime) / 1000f);
        lastFrameTime = now;

                if (ClientConfig.showPartyHud) {
            renderPartyMiniHud(g, mc, now);
        }

        renderPinnedRecipeHud(g, mc, screenWidth);
        WorldMapRenderer.renderMinimapHud(g, mc);

        if (ClientConfig.showRouteCompass && clientTicksLeft <= 0) {
            renderRouteCompass(g, mc, screenWidth);
        }

        if (clientTicksLeft > prevTicks + 5) {
            hitShake = 1.0f;
            if (ClientConfig.showSparks) {
                int cx = screenWidth / 2 + ClientConfig.combatOffsetX;
                for (int i = 0; i < 24; i++) {
                    float angle = (float) (RAND.nextDouble() * Math.PI * 2);
                    float speed = 35f + RAND.nextFloat() * 95f;
                    int col = RAND.nextBoolean() ? 0xFF3B3B : 0xFFBE0B;
                    SPARKS.add(new Spark(
                            cx + (RAND.nextFloat() - 0.5f) * 160f,
                            ClientConfig.combatOffsetY + 18f,
                            (float) Math.cos(angle) * speed,
                            (float) Math.sin(angle) * speed - 15f,
                            0.45f + RAND.nextFloat() * 0.45f,
                            col
                    ));
                }
            }
        }
        prevTicks = clientTicksLeft;
        if (hitShake > 0f) hitShake = Math.max(0f, hitShake - dt * 4.5f);

        long elapsedMs = now - lastSyncTime;
        float smoothTicks = clientTicksLeft > 0 ? Math.max(0f, clientTicksLeft - (elapsedMs / 50f)) : 0f;
        if (smoothTicks <= 0f) clientTicksLeft = 0;

        float targetSlide = smoothTicks > 0f ? 1.0f : 0.0f;
        slideAnim += (targetSlide - slideAnim) * Math.min(1.0f, dt * 10.0f);

        if (slideAnim < 0.01f && smoothTicks <= 0f && SPARKS.isEmpty()) return;

        float eased = 1.0f - (float) Math.pow(1.0f - slideAnim, 3);
        float progress = Math.min(1f, smoothTicks / (float) CombatHandler.COMBAT_DURATION_TICKS);
        float seconds = smoothTicks / 20f;

        if (ClientConfig.showVignette && eased > 0.05f) {
            double beatFreq = seconds < 3.5f ? 75.0 : 180.0;
            double beat = (Math.sin(now / beatFreq) + 1.0) / 2.0;
            int vigMaxAlpha = (int) ((28 + beat * 32 + hitShake * 55) * eased);
            int vigSize = 36;
            for (int i = 0; i < vigSize; i += 3) {
                int a = (int) (vigMaxAlpha * (1.0f - (float) i / vigSize));
                if (a <= 1) continue;
                int c = (a << 24) | 0xD90429;
                g.fill(0, i, screenWidth, i + 3, c);
                g.fill(0, screenHeight - i - 3, screenWidth, screenHeight - i, c);
                g.fill(i, 0, i + 3, screenHeight, c);
                g.fill(screenWidth - i - 3, 0, screenWidth - i, screenHeight, c);
            }
        }

        int shakeX = (ClientConfig.showShake && hitShake > 0f) ? (int) ((RAND.nextFloat() - 0.5f) * 8f * hitShake) : 0;
        int shakeY = (ClientConfig.showShake && hitShake > 0f) ? (int) ((RAND.nextFloat() - 0.5f) * 5f * hitShake) : 0;

        int boxWidth = 224;
        int boxHeight = ClientConfig.showWarningText ? 36 : 28;
        int x = (screenWidth - boxWidth) / 2 + ClientConfig.combatOffsetX + shakeX;
        int targetY = ClientConfig.combatOffsetY;
        int y = (int) (-boxHeight - 16 + (targetY + boxHeight + 16) * eased) + shakeY;

        double pulse = (Math.sin(now / 85.0) + 1.0) / 2.0;
        int r = Math.min(255, (seconds < 3.5f ? (int) (195 + pulse * 60) : 239) + (int) (hitShake * 80));
        int gr = Math.min(255, 35 + (int) (hitShake * 180));
        int b = Math.min(255, 60 + (int) (hitShake * 180));
        int accentColor = (0xFF << 24) | (r << 16) | (gr << 8) | b;

        for (int i = 4; i >= 1; i--) {
            int glowAlpha = (int) ((20 - i * 4) * eased);
            g.fill(x - i * 2, y - i * 2, x + boxWidth + i * 2, y + boxHeight + i * 2,
                    (glowAlpha << 24) | (r << 16) | (gr << 8) | b);
        }

        g.fill(x - 1, y - 1, x + boxWidth + 1, y + boxHeight + 1, accentColor);
        g.fill(x, y, x + boxWidth, y + boxHeight, 0xEC0D1017);
        g.fill(x - 6, y + 6, x - 1, y + boxHeight - 6, accentColor);
        g.fill(x + boxWidth + 1, y + 6, x + boxWidth + 6, y + boxHeight - 6, accentColor);

        float topScan = (now % 1400L) / 1400f;
        int scanX = x + (int) ((boxWidth - 28) * topScan);
        g.fill(scanX, y - 1, scanX + 28, y, 0xFFFFFFFF);

        int segments = 15;
        int gap = 2;
        int barX = x + 8;
        int barY = y + 18;
        int totalBarW = boxWidth - 16;
        int segW = (totalBarW - gap * (segments - 1)) / segments;

        float activeSegments = progress * segments;
        float wavePos = (now % 1200L) / 1200f * segments;

        for (int i = 0; i < segments; i++) {
            int sx = barX + i * (segW + gap);
            g.fill(sx, barY, sx + segW, barY + 5, 0x33FFFFFF);

            float fillRatio = Math.max(0f, Math.min(1f, activeSegments - i));
            if (fillRatio > 0f) {
                int filledW = Math.max(1, (int) (segW * fillRatio));
                float t = (float) i / (float) segments;
                float distToWave = Math.abs(i - wavePos);
                float waveBoost = Math.max(0f, 1.0f - distToWave / 2.5f);

                int sr = 255;
                int sg = Math.min(255, (int) (45 + t * 145 + waveBoost * 95));
                int sb = Math.min(255, (int) (60 + waveBoost * 160));
                int segCol = (0xFF << 24) | (sr << 16) | (sg << 8) | sb;
                g.fill(sx, barY, sx + filledW, barY + 5, segCol);
            }
        }

        String icon = ((now / 320L) % 2 == 0) ? "⚔" : "🔥";
        g.drawString(mc.font, icon + " COMBAT MARKER", x + 8, y + 6, 0xFFF8FAFC, true);

        String timerStr = String.format("%.1fс", seconds);
        int timerCol = seconds < 3.5f ? 0xFFFF595E : 0xFFFFCA3A;
        g.drawString(mc.font, timerStr, x + boxWidth - 8 - mc.font.width(timerStr), y + 6, timerCol, true);

        if (ClientConfig.showWarningText) {
            g.drawCenteredString(mc.font, "⚠ ВЫХОД ИЗ ИГРЫ = СМЕРТЬ", x + boxWidth / 2, y + 26, 0xAAFF99AC);
        }

        Iterator<Spark> it = SPARKS.iterator();
        while (it.hasNext()) {
            Spark sp = it.next();
            sp.life -= dt;
            if (sp.life <= 0f) {
                it.remove();
                continue;
            }
            sp.x += sp.vx * dt;
            sp.y += sp.vy * dt;
            sp.vy += 90f * dt;
            int alpha = (int) ((sp.life / sp.maxLife) * 255);
            int col = (alpha << 24) | (sp.color & 0xFFFFFF);
            g.fill((int) sp.x, (int) sp.y, (int) sp.x + 2, (int) sp.y + 2, col);
        }
    }

    private static void renderRouteCompass(GuiGraphics g, Minecraft mc, int screenWidth) {
        if (mc.player == null) return;
        String dim = mc.player.level().dimension().location().getPath();
        List<WaypointManager.Waypoint> route = WaypointManager.getActiveRoute(dim);
        if (route.isEmpty()) return;

        WaypointManager.Waypoint next = route.get(0);
        double dx = next.x - mc.player.getX();
        double dz = next.z - mc.player.getZ();
        double dist = Math.hypot(dx, dz);

        double worldAngle = Math.toDegrees(Math.atan2(-dx, dz));
        double relAngle = ((worldAngle - mc.player.getYRot()) % 360.0 + 540.0) % 360.0 - 180.0;
        String arrow = getDirectionArrow(relAngle);

        ClientConfig.Theme theme = ClientConfig.getTheme();
        String text = String.format("%s МАРШРУТ (%d): %s — %dм", arrow, route.size(), next.name, (int) dist);
        int w = Math.max(170, mc.font.width(text) + 20);
        int x = (screenWidth - w) / 2;
        int y = 8;

        g.fill(x - 1, y - 1, x + w + 1, y + 17, (0xEE << 24) | theme.primary);
        g.fill(x, y, x + w, y + 16, 0xCC0D1018);
        g.drawCenteredString(mc.font, text, screenWidth / 2, y + 4, 0xFFFFFFFF);
    }

    private static String getDirectionArrow(double relAngle) {
        if (relAngle >= -22.5 && relAngle < 22.5) return "↑";
        if (relAngle >= 22.5 && relAngle < 67.5) return "↗";
        if (relAngle >= 67.5 && relAngle < 112.5) return "→";
        if (relAngle >= 112.5 && relAngle < 157.5) return "↘";
        if (relAngle >= -67.5 && relAngle < -22.5) return "↖";
        if (relAngle >= -112.5 && relAngle < -67.5) return "←";
        if (relAngle >= -157.5 && relAngle < -112.5) return "↙";
        return "↓";
    }

    // Расширенный виджет отряда: ХП, Броня, Голод, Тотемы, Боевой статус и Координаты
    private static void renderPartyMiniHud(GuiGraphics g, Minecraft mc, long now) {
        if (!PartyScreen.cachedData.inParty || PartyScreen.cachedData.members.isEmpty() || mc.player == null) return;

        ClientConfig.Theme theme = ClientConfig.getTheme();
        int startX = ClientConfig.partyHudX;
        int startY = (ClientConfig.showMinimapHud && ClientConfig.partyHudX < 118 && ClientConfig.partyHudY < 118) ? 118 : ClientConfig.partyHudY;

        g.drawString(mc.font, "⚔ ОТРЯД [P] • КАРТА [N]", startX, startY - 11, (0xEE << 24) | theme.secondary, true);

        String myDim = mc.player.level().dimension().location().getPath();
        boolean showStatsLine = ClientConfig.showArmorAndFood || ClientConfig.showTotems;
        int cardH = 21 + (showStatsLine ? 10 : 0) + (ClientConfig.showCoords ? 10 : 0);
        int cardW = 160;

        int idx = 0;
        for (SyncPartyPacket.PlayerEntry member : PartyScreen.cachedData.members) {
            int rowY = startY + idx * (cardH + 4);

            g.fill(startX, rowY, startX + cardW, rowY + cardH, 0xC40E121B);
            int stripeCol = member.inCombat() ? 0xFFFF2A2A : (member.isLeader() ? 0xFFFFD166 : ((0xFF << 24) | theme.positive));
            g.fill(startX, rowY, startX + 2, rowY + cardH, stripeCol);

            if (mc.getConnection() != null) {
                PlayerInfo info = mc.getConnection().getPlayerInfo(member.uuid());
                if (info != null) {
                    PlayerFaceRenderer.draw(g, info.getSkinLocation(), startX + 5, rowY + 3, 14);
                }
            }

            String combatTag = (member.inCombat() && ((now / 250L) % 2 == 0)) ? "⚔ " : "";
            String name = combatTag + (member.isLeader() ? "★ " : "") + member.name();
            g.drawString(mc.font, name, startX + 23, rowY + 3, member.inCombat() ? 0xFFFF758F : 0xFFFFFFFF, true);

            String hpText = String.format("%.0f❤", member.health());
            int hpTextCol = member.health() <= 6.0f ? 0xFFFF595E : 0xFF90BE6D;
            g.drawString(mc.font, hpText, startX + cardW - 4 - mc.font.width(hpText), rowY + 3, hpTextCol, true);

            float hpRatio = member.maxHealth() > 0 ? Math.max(0f, Math.min(1f, member.health() / member.maxHealth())) : 1f;
            int hpBarW = cardW - 27;
            g.fill(startX + 23, rowY + 14, startX + 23 + hpBarW, rowY + 17, 0x44FFFFFF);
            int hpCol = hpRatio > 0.5f ? ((0xFF << 24) | theme.positive) : (hpRatio > 0.25f ? 0xFFFFD166 : 0xFFEF476F);
            g.fill(startX + 23, rowY + 14, startX + 23 + (int) (hpBarW * hpRatio), rowY + 17, hpCol);

            int nextY = rowY + 20;
            if (showStatsLine) {
                StringBuilder sb = new StringBuilder();
                if (ClientConfig.showArmorAndFood) {
                    sb.append("🛡").append(member.armor()).append("  🍗").append(member.food());
                }
                if (ClientConfig.showTotems) {
                    if (sb.length() > 0) sb.append("  ");
                    sb.append("🗿").append(member.totems());
                }
                g.drawString(mc.font, sb.toString(), startX + 6, nextY, 0xFFFFD166, false);
                nextY += 10;
            }

            if (ClientConfig.showCoords) {
                String coordsStr;
                if (!myDim.equals(member.dimension())) {
                    coordsStr = "Мир: " + member.dimension();
                } else if (member.uuid().equals(mc.player.getUUID())) {
                    coordsStr = String.format("X:%d Y:%d Z:%d", (int) member.x(), (int) member.y(), (int) member.z());
                } else {
                    double dist = Math.hypot(member.x() - mc.player.getX(), member.z() - mc.player.getZ());
                    String distPart = ClientConfig.showDistance ? String.format(" [%dм]", (int) dist) : "";
                    coordsStr = String.format("%d, %d, %d%s", (int) member.x(), (int) member.y(), (int) member.z(), distPart);
                }
                g.drawString(mc.font, coordsStr, startX + 6, nextY, 0xFFA8DADC, false);
            }

            idx++;
        }
    }
}


