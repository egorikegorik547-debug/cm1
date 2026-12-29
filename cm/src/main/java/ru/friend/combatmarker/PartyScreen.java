package ru.friend.combatmarker;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.PlayerFaceRenderer;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;
import java.util.UUID;

public class PartyScreen extends Screen {
    public static SyncPartyPacket cachedData = new SyncPartyPacket(false, false, "", Collections.emptyList(), Collections.emptyList(), Collections.emptyList());
    public static boolean needsRebuild = false;

    private int activeTab = 0; // 0 = ОТРЯД, 1 = МЕТКИ И МОГИЛЫ, 2 = НАСТРОЙКИ
    private final int panelW = 380;
    private final int panelH = 294;
    private long openTime = 0;
    private EditBox waypointNameBox;
    private final List<BgParticle> particles = new ArrayList<>();

    private static class BgParticle {
        float x, y, speedY, size;
        int alpha;
        BgParticle(Random r, int w, int h) {
            x = r.nextFloat() * w;
            y = r.nextFloat() * h;
            speedY = 8f + r.nextFloat() * 18f;
            size = r.nextBoolean() ? 2f : 1f;
            alpha = 35 + r.nextInt(70);
        }
    }

    public PartyScreen() {
        super(Component.literal("Combat Marker"));
    }

    private static class StyledButton extends Button {
        private final int accentColor;
        private float hoverAnim = 0f;

        public StyledButton(int x, int y, int w, int h, Component text, int accentColor, OnPress onPress) {
            super(x, y, w, h, text, onPress, DEFAULT_NARRATION);
            this.accentColor = accentColor;
        }

        @Override
        public void renderWidget(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
            float target = this.isHoveredOrFocused() ? 1.0f : 0.0f;
            hoverAnim += (target - hoverAnim) * 0.25f;

            int r = (accentColor >> 16) & 0xFF;
            int gr = (accentColor >> 8) & 0xFF;
            int b = accentColor & 0xFF;

            int bgAlpha = (int) (60 + hoverAnim * 150);
            int bgColor = (bgAlpha << 24) | (r << 16) | (gr << 8) | b;
            int borderAlpha = (int) (150 + hoverAnim * 105);
            int borderColor = (borderAlpha << 24) | (r << 16) | (gr << 8) | b;

            g.fill(getX(), getY(), getX() + width, getY() + height, bgColor);
            g.fill(getX(), getY(), getX() + width, getY() + 1, borderColor);
            g.fill(getX(), getY() + height - 1, getX() + width, getY() + height, borderColor);
            g.fill(getX(), getY(), getX() + 1, getY() + height, borderColor);
            g.fill(getX() + width - 1, getY(), getX() + width, getY() + height, borderColor);

            if (hoverAnim > 0.05f) {
                int barW = (int) (width * hoverAnim);
                int bx = getX() + (width - barW) / 2;
                g.fill(bx, getY() + height - 2, bx + barW, getY() + height, 0xFFFFFFFF);
            }

            Minecraft mc = Minecraft.getInstance();
            g.drawCenteredString(mc.font, getMessage(), getX() + width / 2, getY() + (height - 8) / 2, 0xFFFFFFFF);
        }
    }

    @Override
    protected void init() {
        super.init();
        if (this.openTime == 0) {
            this.openTime = System.currentTimeMillis();
            Random r = new Random();
            particles.clear();
            for (int i = 0; i < 40; i++) {
                particles.add(new BgParticle(r, panelW, panelH));
            }
        }
        if (Minecraft.getInstance().player != null) {
            CombatMarkerMod.CHANNEL.sendToServer(new PartyActionPacket(
                    PartyActionPacket.Action.REQUEST_SYNC, Minecraft.getInstance().player.getUUID()));
        }
        rebuildButtons();
    }

    private void rebuildButtons() {
        this.clearWidgets();
        ClientConfig.Theme theme = ClientConfig.getTheme();
        int left = (this.width - panelW) / 2;
        int top = (this.height - panelH) / 2;
        UUID selfId = Minecraft.getInstance().player != null ? Minecraft.getInstance().player.getUUID() : UUID.randomUUID();

        this.addRenderableWidget(new StyledButton(left + panelW - 28, top + 8, 20, 20,
                Component.literal("✕"), 0xEF476F, b -> this.onClose()));

        this.addRenderableWidget(new StyledButton(left + 114, top + 8, 66, 20,
                Component.literal("⚔ ОТРЯД"), activeTab == 0 ? theme.primary : 0x334155, b -> {
            activeTab = 0;
            rebuildButtons();
        }));
        this.addRenderableWidget(new StyledButton(left + 184, top + 8, 76, 20,
                Component.literal("📍 МЕТКИ"), activeTab == 1 ? theme.positive : 0x334155, b -> {
            activeTab = 1;
            rebuildButtons();
        }));
        this.addRenderableWidget(new StyledButton(left + 264, top + 8, 82, 20,
                Component.literal("⚙ НАСТР."), activeTab == 2 ? theme.secondary : 0x334155, b -> {
            activeTab = 2;
            rebuildButtons();
        }));

        if (activeTab == 0) {
            buildPartyTab(left, top, selfId, theme);
        } else if (activeTab == 1) {
            buildWaypointsTab(left, top, theme);
        } else {
            buildSettingsTab(left, top, theme);
        }
    }

    private void buildPartyTab(int left, int top, UUID selfId, ClientConfig.Theme theme) {
        int curY = top + 44;

        if (cachedData.inviterName != null && !cachedData.inviterName.isEmpty()) {
            this.addRenderableWidget(new StyledButton(left + panelW - 148, curY + 4, 68, 18,
                    Component.literal("✔ Принять"), theme.positive, b -> {
                CombatMarkerMod.CHANNEL.sendToServer(new PartyActionPacket(PartyActionPacket.Action.ACCEPT, selfId));
            }));
            this.addRenderableWidget(new StyledButton(left + panelW - 74, curY + 4, 60, 18,
                    Component.literal("Откл."), 0xEF476F, b -> {
                CombatMarkerMod.CHANNEL.sendToServer(new PartyActionPacket(PartyActionPacket.Action.DECLINE, selfId));
            }));
            curY += 34;
        }

        if (cachedData.inParty) {
            curY += 18;
            for (SyncPartyPacket.PlayerEntry member : cachedData.members) {
                if (cachedData.isLeader && !member.uuid().equals(selfId)) {
                    this.addRenderableWidget(new StyledButton(left + panelW - 58, curY + 2, 44, 18,
                            Component.literal("Кик"), 0xEF476F, b -> {
                        CombatMarkerMod.CHANNEL.sendToServer(new PartyActionPacket(PartyActionPacket.Action.LEAVE_OR_KICK, member.uuid()));
                    }));
                }
                curY += 28;
            }
            this.addRenderableWidget(new StyledButton(left + (panelW - 140) / 2, top + panelH - 30, 140, 22,
                    Component.literal("Покинуть отряд"), 0xEF476F, b -> {
                CombatMarkerMod.CHANNEL.sendToServer(new PartyActionPacket(PartyActionPacket.Action.LEAVE_OR_KICK, selfId));
            }));
            curY += 10;
        }

        if (!cachedData.inParty || cachedData.isLeader) {
            curY += 18;
            for (SyncPartyPacket.PlayerEntry avail : cachedData.availablePlayers) {
                if (curY + 24 > top + panelH - 36) break;
                this.addRenderableWidget(new StyledButton(left + panelW - 102, curY, 88, 18,
                        Component.literal("+ Пригласить"), theme.secondary, b -> {
                    CombatMarkerMod.CHANNEL.sendToServer(new PartyActionPacket(PartyActionPacket.Action.INVITE, avail.uuid()));
                }));
                curY += 24;
            }
        }
    }

    private void buildWaypointsTab(int left, int top, ClientConfig.Theme theme) {
        int y = top + 44;

        waypointNameBox = new EditBox(this.font, left + 12, y, 210, 18, Component.literal("Название метки"));
        waypointNameBox.setMaxLength(24);
        waypointNameBox.setHint(Component.literal("Название (например: База, Данж)..."));
        this.addRenderableWidget(waypointNameBox);

        this.addRenderableWidget(new StyledButton(left + 228, y, panelW - 240, 18,
                Component.literal("+ Метка здесь"), theme.positive, b -> {
            String title = waypointNameBox != null ? waypointNameBox.getValue() : "";
            WaypointManager.addHere(title);
            rebuildButtons();
        }));
        y += 26;

        int rowY = y + 16;
        for (WaypointManager.Waypoint wp : WaypointManager.WAYPOINTS) {
            if (rowY + 24 > top + panelH - 36) break;

            int routeIdx = WaypointManager.ROUTE_IDS.indexOf(wp.id);
            boolean inRoute = routeIdx >= 0;
            String routeLabel = inRoute ? ("Маршрут #" + (routeIdx + 1)) : "+ В маршрут";
            int routeCol = inRoute ? 0xFFB703 : theme.secondary;

            this.addRenderableWidget(new StyledButton(left + panelW - 122, rowY, 86, 18,
                    Component.literal(routeLabel), routeCol, b -> {
                WaypointManager.toggleInRoute(wp.id);
                rebuildButtons();
            }));

            this.addRenderableWidget(new StyledButton(left + panelW - 32, rowY, 20, 18,
                    Component.literal("✕"), 0xEF476F, b -> {
                WaypointManager.removeWaypoint(wp.id);
                rebuildButtons();
            }));

            rowY += 24;
        }

        if (!WaypointManager.ROUTE_IDS.isEmpty()) {
            this.addRenderableWidget(new StyledButton(left + (panelW - 160) / 2, top + panelH - 28, 160, 20,
                    Component.literal("✖ Очистить маршрут (" + WaypointManager.ROUTE_IDS.size() + ")"), 0xEF476F, b -> {
                WaypointManager.clearRoute();
                rebuildButtons();
            }));
        }
    }

    private void buildSettingsTab(int left, int top, ClientConfig.Theme theme) {
        int col1X = left + 12;
        int col2X = left + 194;
        int btnW = 174;
        int y = top + 42;

        this.addRenderableWidget(new StyledButton(col1X, y, panelW - 24, 19,
                Component.literal("🎨 Тема интерфейса: " + theme.title), theme.primary, b -> {
            ClientConfig.cycleTheme();
            rebuildButtons();
        }));
        y += 23;

        addToggleBtn(col1X, y, btnW, "Виньетка углов в бою", ClientConfig.showVignette, () -> ClientConfig.showVignette = !ClientConfig.showVignette);
        addToggleBtn(col2X, y, btnW, "Искры при ударе", ClientConfig.showSparks, () -> ClientConfig.showSparks = !ClientConfig.showSparks);
        y += 21;

        addToggleBtn(col1X, y, btnW, "Тряска таймера боя", ClientConfig.showShake, () -> ClientConfig.showShake = !ClientConfig.showShake);
        addToggleBtn(col2X, y, btnW, "Текст «Выход = смерть»", ClientConfig.showWarningText, () -> ClientConfig.showWarningText = !ClientConfig.showWarningText);
        y += 21;

        addToggleBtn(col1X, y, btnW, "Список отряда на экране", ClientConfig.showPartyHud, () -> ClientConfig.showPartyHud = !ClientConfig.showPartyHud);
        addToggleBtn(col2X, y, btnW, "Радар-карта на экране", ClientConfig.showRadar, () -> ClientConfig.showRadar = !ClientConfig.showRadar);
        y += 21;

        addToggleBtn(col1X, y, btnW, "Координаты друзей", ClientConfig.showCoords, () -> ClientConfig.showCoords = !ClientConfig.showCoords);
        addToggleBtn(col2X, y, btnW, "Дистанция в метрах", ClientConfig.showDistance, () -> ClientConfig.showDistance = !ClientConfig.showDistance);
        y += 21;

        addToggleBtn(col1X, y, btnW, "Метки и могилы на радаре", ClientConfig.showWaypointsOnRadar, () -> ClientConfig.showWaypointsOnRadar = !ClientConfig.showWaypointsOnRadar);
        addToggleBtn(col2X, y, btnW, "Верхний компас маршрута", ClientConfig.showRouteCompass, () -> ClientConfig.showRouteCompass = !ClientConfig.showRouteCompass);
        y += 24;

        addAdjustRow(col1X, y, btnW, "Бой X: " + ClientConfig.combatOffsetX, () -> ClientConfig.combatOffsetX -= 10, () -> ClientConfig.combatOffsetX += 10);
        addAdjustRow(col2X, y, btnW, "Бой Y: " + ClientConfig.combatOffsetY, () -> ClientConfig.combatOffsetY = Math.max(2, ClientConfig.combatOffsetY - 5), () -> ClientConfig.combatOffsetY += 5);
        y += 21;

        addAdjustRow(col1X, y, btnW, "Отряд X: " + ClientConfig.partyHudX, () -> ClientConfig.partyHudX = Math.max(0, ClientConfig.partyHudX - 5), () -> ClientConfig.partyHudX += 5);
        addAdjustRow(col2X, y, btnW, "Отряд Y: " + ClientConfig.partyHudY, () -> ClientConfig.partyHudY = Math.max(10, ClientConfig.partyHudY - 5), () -> ClientConfig.partyHudY += 5);
        y += 21;

        addAdjustRow(col1X, y, btnW, "Радар X: " + ClientConfig.radarOffsetX, () -> ClientConfig.radarOffsetX = Math.max(0, ClientConfig.radarOffsetX - 5), () -> ClientConfig.radarOffsetX += 5);
        addAdjustRow(col2X, y, btnW, "Радар: " + ClientConfig.radarRange + "м", () -> ClientConfig.radarRange = Math.max(50, ClientConfig.radarRange - 25), () -> ClientConfig.radarRange = Math.min(500, ClientConfig.radarRange + 25));

        this.addRenderableWidget(new StyledButton(left + (panelW - 160) / 2, top + panelH - 27, 160, 19,
                Component.literal("↺ Сбросить настройки"), 0xEF476F, b -> {
            ClientConfig.resetDefaults();
            rebuildButtons();
        }));
    }

    private void addToggleBtn(int x, int y, int w, String label, boolean state, Runnable toggleAction) {
        int col = state ? 0x06D6A0 : 0xEF476F;
        String txt = (state ? "✔ " : "✖ ") + label;
        this.addRenderableWidget(new StyledButton(x, y, w, 18, Component.literal(txt), col, b -> {
            toggleAction.run();
            ClientConfig.save();
            rebuildButtons();
        }));
    }

    private void addAdjustRow(int x, int y, int w, String label, Runnable minusAction, Runnable plusAction) {
        ClientConfig.Theme theme = ClientConfig.getTheme();
        int btnSize = 20;
        this.addRenderableWidget(new StyledButton(x, y, btnSize, 18, Component.literal("-"), 0xEF476F, b -> {
            minusAction.run();
            ClientConfig.save();
            rebuildButtons();
        }));
        this.addRenderableWidget(new StyledButton(x + btnSize + 2, y, w - btnSize * 2 - 4, 18, Component.literal(label), theme.primary, b -> {}));
        this.addRenderableWidget(new StyledButton(x + w - btnSize, y, btnSize, 18, Component.literal("+"), 0x06D6A0, b -> {
            plusAction.run();
            ClientConfig.save();
            rebuildButtons();
        }));
    }

    @Override
    public void tick() {
        super.tick();
        if (needsRebuild) {
            needsRebuild = false;
            rebuildButtons();
        }
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        Minecraft mc = Minecraft.getInstance();
        ClientConfig.Theme theme = ClientConfig.getTheme();
        long now = System.currentTimeMillis();
        float openProgress = Math.min(1.0f, (now - openTime) / 240.0f);
        float eased = 1.0f - (float) Math.pow(1.0f - openProgress, 3);

        int dimAlpha = (int) (165 * eased);
        g.fill(0, 0, this.width, this.height, (dimAlpha << 24) | 0x04060B);

        int left = (this.width - panelW) / 2;
        int baseTop = (this.height - panelH) / 2;
        int slideOffset = (int) ((1.0f - eased) * 22);
        int top = baseTop + slideOffset;

        for (int i = 5; i >= 1; i--) {
            int a = (int) ((15 - i * 2) * eased);
            g.fill(left - i * 2, top - i * 2, left + panelW + i * 2, top + panelH + i * 2, (a << 24) | theme.primary);
        }

        int borderColor = (0xFF << 24) | theme.primary;
        g.fill(left - 1, top - 1, left + panelW + 1, top + panelH + 1, borderColor);
        g.fill(left, top, left + panelW, top + panelH, 0xF20D1018);

        float pulsePos = (now % 2000L) / 2000f;
        int laserX = left + (int) ((panelW - 44) * pulsePos);
        g.fill(laserX, top - 1, laserX + 44, top, 0xFFFFFFFF);
        g.fill(left + panelW - 44 - (int) ((panelW - 44) * pulsePos), top + panelH,
               left + panelW - (int) ((panelW - 44) * pulsePos), top + panelH + 1, 0xFFFFFFFF);

        for (BgParticle p : particles) {
            p.y -= p.speedY * 0.016f;
            if (p.y < 36) p.y = panelH - 8;
            int px = left + (int) p.x;
            int py = top + (int) p.y;
            g.fill(px, py, px + (int) p.size, py + (int) p.size, (p.alpha << 24) | theme.secondary);
        }

        g.fill(left, top, left + panelW, top + 36, 0xFF151B29);
        g.fill(left, top + 35, left + panelW, top + 36, borderColor);
        g.drawString(this.font, "⚔ COMBAT MARKER", left + 10, top + 14, 0xFFFFFFFF, true);

        if (activeTab == 0) {
            renderPartyTabContent(g, mc, left, top, mouseX, mouseY, theme);
        } else if (activeTab == 1) {
            renderWaypointsTabContent(g, mc, left, top, mouseX, mouseY, theme);
        }

        g.pose().pushPose();
        g.pose().translate(0, slideOffset, 0);
        super.render(g, mouseX, mouseY - slideOffset, partialTick);
        g.pose().popPose();
    }

    private void renderPartyTabContent(GuiGraphics g, Minecraft mc, int left, int top, int mouseX, int mouseY, ClientConfig.Theme theme) {
        int curY = top + 44;

        if (cachedData.inviterName != null && !cachedData.inviterName.isEmpty()) {
            double invPulse = (Math.sin(System.currentTimeMillis() / 160.0) + 1.0) / 2.0;
            int invAlpha = (int) (80 + invPulse * 70);
            g.fill(left + 12, curY, left + panelW - 12, curY + 26, (invAlpha << 24) | 0xFFB703);
            g.fill(left + 12, curY, left + 15, curY + 26, 0xFFFFD166);
            g.drawString(this.font, "✉ Инвайт от: " + cachedData.inviterName, left + 20, curY + 9, 0xFFFFE599, true);
            curY += 34;
        }

        if (cachedData.inParty) {
            g.drawString(this.font, "СОСТАВ ОТРЯДА (ХП И КООРДИНАТЫ В РЕАЛЬНОМ ВРЕМЕНИ)", left + 14, curY + 2, (0xFF << 24) | theme.positive, true);
            curY += 18;
            for (SyncPartyPacket.PlayerEntry member : cachedData.members) {
                boolean hovered = mouseX >= left + 12 && mouseX <= left + panelW - 12 && mouseY >= curY - 2 && mouseY <= curY + 24;
                g.fill(left + 12, curY - 2, left + panelW - 12, curY + 24, hovered ? 0x8824304A : 0x551A2236);
                g.fill(left + 12, curY - 2, left + 14, curY + 24, member.isLeader() ? 0xFFFFD166 : ((0xFF << 24) | theme.positive));

                if (mc.getConnection() != null) {
                    PlayerInfo info = mc.getConnection().getPlayerInfo(member.uuid());
                    if (info != null) {
                        PlayerFaceRenderer.draw(g, info.getSkinLocation(), left + 18, curY + 4, 14);
                    }
                }

                String prefix = member.isLeader() ? "★ " : "";
                int nameColor = member.isLeader() ? 0xFFFFD166 : 0xFFF1FAEE;
                String hpInfo = String.format("  [%.0f/%.0f❤]", member.health(), member.maxHealth());
                g.drawString(this.font, prefix + member.name() + hpInfo, left + 37, curY + 2, nameColor, true);

                String locInfo = String.format("X: %d  Y: %d  Z: %d  (%s)",
                        (int) member.x(), (int) member.y(), (int) member.z(), member.dimension());
                g.drawString(this.font, locInfo, left + 37, curY + 13, (0xCC << 24) | theme.secondary, false);

                curY += 28;
            }
            curY += 10;
        }

        if (!cachedData.inParty || cachedData.isLeader) {
            g.drawString(this.font, "ИГРОКИ В ЛОББИ (СЕРВЕР)", left + 14, curY + 2, (0xFF << 24) | theme.secondary, true);
            curY += 18;
            if (cachedData.availablePlayers.isEmpty()) {
                g.fill(left + 12, curY - 2, left + panelW - 12, curY + 20, 0x441A2236);
                g.drawString(this.font, "Нет свободных игроков в лобби...", left + 20, curY + 5, 0xFF778DA9, false);
            } else {
                for (SyncPartyPacket.PlayerEntry avail : cachedData.availablePlayers) {
                    if (curY + 24 > top + panelH - 36) break;
                    boolean hovered = mouseX >= left + 12 && mouseX <= left + panelW - 12 && mouseY >= curY - 2 && mouseY <= curY + 20;
                    g.fill(left + 12, curY - 2, left + panelW - 12, curY + 20, hovered ? 0x8824304A : 0x441A2236);
                    g.fill(left + 12, curY - 2, left + 14, curY + 20, (0xFF << 24) | theme.secondary);

                    if (mc.getConnection() != null) {
                        PlayerInfo info = mc.getConnection().getPlayerInfo(avail.uuid());
                        if (info != null) {
                            PlayerFaceRenderer.draw(g, info.getSkinLocation(), left + 18, curY + 2, 14);
                        }
                    }

                    String infoStr = String.format("%s [%.0f❤]", avail.name(), avail.health());
                    g.drawString(this.font, infoStr, left + 37, curY + 5, 0xFFFFFFFF, true);
                    curY += 24;
                }
            }
        }
    }

    private void renderWaypointsTabContent(GuiGraphics g, Minecraft mc, int left, int top, int mouseX, int mouseY, ClientConfig.Theme theme) {
        int y = top + 70;
        g.drawString(this.font, "МЕТКИ И МОГИЛЫ ОТРЯДА (Быстрая метка: [M])", left + 12, y, (0xFF << 24) | theme.secondary, true);
        int rowY = y + 16;

        if (WaypointManager.WAYPOINTS.isEmpty()) {
            g.fill(left + 12, rowY, left + panelW - 12, rowY + 24, 0x441A2236);
            g.drawString(this.font, "Меток и активных могил нет. Нажмите [M], чтобы поставить метку.", left + 18, rowY + 8, 0xFF778DA9, false);
            return;
        }

        for (WaypointManager.Waypoint wp : WaypointManager.WAYPOINTS) {
            if (rowY + 24 > top + panelH - 36) break;
            boolean hovered = mouseX >= left + 12 && mouseX <= left + panelW - 12 && mouseY >= rowY - 2 && mouseY <= rowY + 20;
            g.fill(left + 12, rowY - 2, left + panelW - 12, rowY + 20, hovered ? 0x8824304A : 0x551A2236);

            int stripe = (0xFF << 24) | (wp.color & 0xFFFFFF);
            g.fill(left + 12, rowY - 2, left + 15, rowY + 20, stripe);

            String distStr = "";
            if (mc.player != null && mc.player.level().dimension().location().getPath().equals(wp.dimension)) {
                double d = Math.hypot(wp.x - mc.player.getX(), wp.z - mc.player.getZ());
                distStr = String.format(" [%dм]", (int) d);
            }

            g.drawString(this.font, wp.name + distStr, left + 20, rowY + 1, wp.isDeath ? 0xFFFFB703 : 0xFFFFFFFF, true);
            String coords = String.format("X:%d Y:%d Z:%d (%s)", (int) wp.x, (int) wp.y, (int) wp.z, wp.dimension);
            g.drawString(this.font, coords, left + 20, rowY + 11, 0xFF94A3B8, false);

            rowY += 24;
        }
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
