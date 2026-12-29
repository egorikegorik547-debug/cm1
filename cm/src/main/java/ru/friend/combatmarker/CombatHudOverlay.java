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

    @Override
    public void render(ForgeGui gui, GuiGraphics g, float partialTick, int screenWidth, int screenHeight) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) return;

        long now = System.currentTimeMillis();
        float dt = Math.min(0.1f, (now - lastFrameTime) / 1000f);
        lastFrameTime = now;

        if (ClientConfig.showPartyHud) {
            renderPartyMiniHud(g, mc);
        }

        if (ClientConfig.showRadar) {
            renderTacticalRadar(g, mc, now, screenWidth);
        }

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

    private static void renderPartyMiniHud(GuiGraphics g, Minecraft mc) {
        if (!PartyScreen.cachedData.inParty || PartyScreen.cachedData.members.isEmpty() || mc.player == null) return;

        ClientConfig.Theme theme = ClientConfig.getTheme();
        int startX = ClientConfig.partyHudX;
        int startY = ClientConfig.partyHudY;

        g.drawString(mc.font, "⚔ ОТРЯД [P]", startX, startY - 11, (0xEE << 24) | theme.secondary, true);

        String myDim = mc.player.level().dimension().location().getPath();
        int cardH = ClientConfig.showCoords ? 30 : 21;
        int cardW = 148;

        int idx = 0;
        for (SyncPartyPacket.PlayerEntry member : PartyScreen.cachedData.members) {
            int rowY = startY + idx * (cardH + 4);

            g.fill(startX, rowY, startX + cardW, rowY + cardH, 0xB80E121B);
            int stripeCol = member.isLeader() ? 0xFFFFD166 : ((0xFF << 24) | theme.positive);
            g.fill(startX, rowY, startX + 2, rowY + cardH, stripeCol);

            if (mc.getConnection() != null) {
                PlayerInfo info = mc.getConnection().getPlayerInfo(member.uuid());
                if (info != null) {
                    PlayerFaceRenderer.draw(g, info.getSkinLocation(), startX + 5, rowY + 3, 14);
                }
            }

            String name = (member.isLeader() ? "★ " : "") + member.name();
            g.drawString(mc.font, name, startX + 23, rowY + 3, 0xFFFFFFFF, true);

            String hpText = String.format("%.0f❤", member.health());
            int hpTextCol = member.health() <= 6.0f ? 0xFFFF595E : 0xFF90BE6D;
            g.drawString(mc.font, hpText, startX + cardW - 4 - mc.font.width(hpText), rowY + 3, hpTextCol, true);

            float hpRatio = member.maxHealth() > 0 ? Math.max(0f, Math.min(1f, member.health() / member.maxHealth())) : 1f;
            int hpBarW = cardW - 27;
            g.fill(startX + 23, rowY + 14, startX + 23 + hpBarW, rowY + 17, 0x44FFFFFF);
            int hpCol = hpRatio > 0.5f ? ((0xFF << 24) | theme.positive) : (hpRatio > 0.25f ? 0xFFFFD166 : 0xFFEF476F);
            g.fill(startX + 23, rowY + 14, startX + 23 + (int) (hpBarW * hpRatio), rowY + 17, hpCol);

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
                g.drawString(mc.font, coordsStr, startX + 6, rowY + 20, 0xFFA8DADC, false);
            }

            idx++;
        }
    }

    private static void renderTacticalRadar(GuiGraphics g, Minecraft mc, long now, int screenWidth) {
        if (mc.player == null) return;
        String myDim = mc.player.level().dimension().location().getPath();

        boolean hasTeam = PartyScreen.cachedData.inParty && PartyScreen.cachedData.members.size() > 1;
        boolean hasWps = ClientConfig.showWaypointsOnRadar && WaypointManager.WAYPOINTS.stream().anyMatch(w -> w.dimension.equals(myDim));
        if (!hasTeam && !hasWps) return;

        ClientConfig.Theme theme = ClientConfig.getTheme();
        int size = 106;
        int rx = screenWidth - size - ClientConfig.radarOffsetX;
        int ry = ClientConfig.radarOffsetY;
        int cx = rx + size / 2;
        int cy = ry + size / 2;

        int borderCol = (0xEE << 24) | theme.primary;
        int subCol = (0x44 << 24) | theme.secondary;

        g.fill(rx - 1, ry - 1, rx + size + 1, ry + size + 1, borderCol);
        g.fill(rx, ry, rx + size, ry + size, 0xD40B0E16);

        g.fill(cx, ry + 2, cx + 1, ry + size - 2, subCol);
        g.fill(rx + 2, cy, rx + size - 2, cy + 1, subCol);

        double scanAngle = (now % 3200L) / 3200.0 * Math.PI * 2.0;
        for (int step = 2; step < size / 2 - 2; step += 2) {
            int lx = cx + (int) (Math.cos(scanAngle) * step);
            int ly = cy + (int) (Math.sin(scanAngle) * step);
            g.fill(lx, ly, lx + 2, ly + 2, (0x55 << 24) | theme.secondary);
        }

        double yawRad = Math.toRadians(mc.player.getYRot());
        double cosYaw = Math.cos(yawRad);
        double sinYaw = Math.sin(yawRad);
        double maxRange = Math.max(30.0, ClientConfig.radarRange);
        double halfSize = (size / 2.0) - 9.0;

        if (ClientConfig.showWaypointsOnRadar) {
            List<WaypointManager.Waypoint> route = WaypointManager.getActiveRoute(myDim);
            int prevPx = cx;
            int prevPy = cy;
            for (int i = 0; i < route.size(); i++) {
                WaypointManager.Waypoint wp = route.get(i);
                int[] pt = projectPoint(wp.x - mc.player.getX(), wp.z - mc.player.getZ(), cosYaw, sinYaw, maxRange, halfSize, cx, cy);
                int lineCol = (i == 0) ? 0xFFFFD166 : ((0xCC << 24) | theme.secondary);
                drawLine(g, prevPx, prevPy, pt[0], pt[1], lineCol);
                prevPx = pt[0];
                prevPy = pt[1];
            }

            for (WaypointManager.Waypoint wp : WaypointManager.WAYPOINTS) {
                if (!wp.dimension.equals(myDim)) continue;
                int[] pt = projectPoint(wp.x - mc.player.getX(), wp.z - mc.player.getZ(), cosYaw, sinYaw, maxRange, halfSize, cx, cy);
                int px = pt[0];
                int py = pt[1];

                if (wp.isDeath) {
                    double pulse = (Math.sin(now / 150.0) + 1.0) / 2.0;
                    int baseRgb = wp.color & 0xFFFFFF;
                    int gCol = ((int) (180 + pulse * 75) << 24) | baseRgb;
                    g.fill(px - 3, py - 4, px + 4, py + 3, 0xFF000000);
                    g.fill(px - 2, py - 3, px + 3, py + 2, gCol);
                    g.fill(px - 4, py + 2, px + 5, py + 4, gCol);
                } else {
                    int wCol = (0xFF << 24) | (wp.color & 0xFFFFFF);
                    g.fill(px - 3, py - 3, px + 4, py + 4, 0xFF000000);
                    g.fill(px - 2, py - 2, px + 3, py + 3, wCol);
                }

                double dist = Math.hypot(wp.x - mc.player.getX(), wp.z - mc.player.getZ());
                String shortName = wp.isDeath ? (wp.name.replace("🪦 ", "") + " " + (int) dist + "м") : wp.name;
                g.pose().pushPose();
                g.pose().scale(0.68f, 0.68f, 1.0f);
                int tx = (int) ((px - mc.font.width(shortName) * 0.34f) / 0.68f);
                int ty = (int) ((py + 5) / 0.68f);
                g.drawString(mc.font, shortName, tx, ty, wp.isDeath ? 0xFFFFB703 : 0xFFE2E8F0, true);
                g.pose().popPose();
            }
        }

        if (PartyScreen.cachedData.inParty) {
            for (SyncPartyPacket.PlayerEntry member : PartyScreen.cachedData.members) {
                if (member.uuid().equals(mc.player.getUUID())) continue;
                if (!myDim.equals(member.dimension())) continue;

                double dx = member.x() - mc.player.getX();
                double dz = member.z() - mc.player.getZ();
                int[] pt = projectPoint(dx, dz, cosYaw, sinYaw, maxRange, halfSize, cx, cy);
                int px = pt[0];
                int py = pt[1];

                boolean drewFace = false;
                if (mc.getConnection() != null) {
                    PlayerInfo info = mc.getConnection().getPlayerInfo(member.uuid());
                    if (info != null) {
                        PlayerFaceRenderer.draw(g, info.getSkinLocation(), px - 5, py - 5, 10);
                        drewFace = true;
                    }
                }
                if (!drewFace) {
                    g.fill(px - 3, py - 3, px + 3, py + 3, (0xFF << 24) | theme.positive);
                }

                double dist = Math.hypot(dx, dz);
                String tag = member.name() + " " + (int) dist + "м";
                g.pose().pushPose();
                g.pose().scale(0.75f, 0.75f, 1.0f);
                int tx = (int) ((px - mc.font.width(tag) * 0.375f) / 0.75f);
                int ty = (int) ((py + 7) / 0.75f);
                g.drawString(mc.font, tag, tx, ty, 0xFFF1FAEE, true);
                g.pose().popPose();
            }
        }

        g.fill(cx - 2, cy - 2, cx + 3, cy + 3, 0xFFFFFFFF);
        g.fill(cx, cy - 4, cx + 1, cy - 2, 0xFFFFD166);

        g.drawCenteredString(mc.font, "РАДАР (" + ClientConfig.radarRange + "м)", cx, ry + size + 3, (0xCC << 24) | theme.secondary);
    }

    private static int[] projectPoint(double dx, double dz, double cosYaw, double sinYaw, double maxRange, double halfSize, int cx, int cy) {
        double right = -dx * cosYaw - dz * sinYaw;
        double forward = -dx * sinYaw + dz * cosYaw;

        double dist = Math.hypot(right, forward);
        if (dist > maxRange && dist > 0.001) {
            double k = maxRange / dist;
            right *= k;
            forward *= k;
        }
        int px = cx + (int) ((right / maxRange) * halfSize);
        int py = cy - (int) ((forward / maxRange) * halfSize);
        return new int[]{ px, py };
    }

    private static void drawLine(GuiGraphics g, int x0, int y0, int x1, int y1, int color) {
        int steps = Math.max(Math.abs(x1 - x0), Math.abs(y1 - y0));
        if (steps == 0) return;
        for (int i = 0; i <= steps; i += 2) {
            int px = x0 + (x1 - x0) * i / steps;
            int py = y0 + (y1 - y0) * i / steps;
            g.fill(px, py, px + 2, py + 2, color);
        }
    }
}
