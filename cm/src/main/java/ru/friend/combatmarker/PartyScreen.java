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
    public static SyncPartyPacket cachedData = new SyncPartyPacket(
            false, false, "",
            Collections.emptyList(), Collections.emptyList(),
            Collections.emptyList(), Collections.emptyList(),
            Collections.emptyList(), Collections.emptyList()
    );
    public static boolean needsRebuild = false;

    private int activeTab; // 0 = ОТРЯД, 1 = КАРТА И МЕТКИ, 2 = ЛОГИ БОЯ, 3 = НАСТРОЙКИ
    private int panelW = 420;
    private int panelH = 310;
    private long openTime = 0;
    private EditBox waypointNameBox;
    private EditBox noteInputBox;
    private final List<BgParticle> particles = new ArrayList<>();

    // Состояние тактической карты
    private double mapCamX = 0;
    private double mapCamZ = 0;
    private boolean mapCentered = false;
    private double mapZoom = 0.65; // пикселей на 1 блок
    private boolean isDraggingMap = false;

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

    public PartyScreen(int initialTab) {
        super(Component.literal("Combat Marker"));
        this.activeTab = initialTab;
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
        Minecraft mc = Minecraft.getInstance();
        if (mc.player != null && !mapCentered) {
            mapCamX = mc.player.getX();
            mapCamZ = mc.player.getZ();
            mapCentered = true;
        }
        if (this.openTime == 0) {
            this.openTime = System.currentTimeMillis();
            Random r = new Random();
            particles.clear();
            for (int i = 0; i < 40; i++) {
                particles.add(new BgParticle(r, panelW, panelH));
            }
        }
        if (mc.player != null) {
            CombatMarkerMod.CHANNEL.sendToServer(new PartyActionPacket(
                    PartyActionPacket.Action.REQUEST_SYNC, mc.player.getUUID()));
        }
        rebuildButtons();
    }

    private void updatePanelSize() {
        if (activeTab == 1) {
            panelW = Math.min(this.width - 24, 560);
            panelH = Math.min(this.height - 24, 340);
        } else {
            panelW = 420;
            panelH = 310;
        }
    }

    private void rebuildButtons() {
        this.clearWidgets();
        updatePanelSize();
        ClientConfig.Theme theme = ClientConfig.getTheme();
        int left = (this.width - panelW) / 2;
        int top = (this.height - panelH) / 2;
        UUID selfId = Minecraft.getInstance().player != null ? Minecraft.getInstance().player.getUUID() : UUID.randomUUID();

        // Закрыть
        this.addRenderableWidget(new StyledButton(left + panelW - 26, top + 8, 18, 20,
                Component.literal("✕"), 0xEF476F, b -> this.onClose()));

        // 4 вкладки в шапке
        int tabX = left + 98;
        this.addRenderableWidget(new StyledButton(tabX, top + 8, 56, 20,
                Component.literal("⚔ ОТРЯД"), activeTab == 0 ? theme.primary : 0x334155, b -> {
            activeTab = 0;
            rebuildButtons();
        }));
        this.addRenderableWidget(new StyledButton(tabX + 58, top + 8, 58, 20,
                Component.literal("🗺 КАРТА"), activeTab == 1 ? theme.positive : 0x334155, b -> {
            activeTab = 1;
            rebuildButtons();
        }));
        this.addRenderableWidget(new StyledButton(tabX + 118, top + 8, 62, 20,
                Component.literal("📋 КРАФТЫ"), activeTab == 4 ? 0x00BBF9 : 0x334155, b -> {
            activeTab = 4;
            rebuildButtons();
        }));
        this.addRenderableWidget(new StyledButton(tabX + 182, top + 8, 54, 20,
                Component.literal("📜 ЛОГИ"), activeTab == 2 ? 0xFFB703 : 0x334155, b -> {
            activeTab = 2;
            rebuildButtons();
        }));
        this.addRenderableWidget(new StyledButton(tabX + 238, top + 8, 54, 20,
                Component.literal("⚙ НАСТР"), activeTab == 3 ? theme.secondary : 0x334155, b -> {
            activeTab = 3;
            rebuildButtons();
        }));

        if (activeTab == 0) {
            buildPartyTab(left, top, selfId, theme);
        } else if (activeTab == 1) {
            buildMapTab(left, top, theme);
        } else if (activeTab == 3) {
            buildSettingsTab(left, top, theme);
        } else if (activeTab == 4) {
            buildCraftsAndNotesTab(left, top, theme);
        }
    }

        private void buildCraftsAndNotesTab(int left, int top, ClientConfig.Theme theme) {
        int col1X = left + 12;
        int col2X = left + 224;
        int y = top + 56;

        // Левая колонка: управление закреплёнными рецептами из JEI
        int ry = y;
        for (RecipeAndNoteManager.PinnedRecipe rec : RecipeAndNoteManager.PINNED_RECIPES) {
            if (ry + 58 > top + panelH - 12) break;
            boolean isHud = rec.id.equals(RecipeAndNoteManager.hudPinnedRecipeId);
            this.addRenderableWidget(new StyledButton(col1X + 110, ry + 6, 62, 18,
                    Component.literal(isHud ? "📌 На HUD" : "На экран"), isHud ? theme.positive : theme.secondary, b -> {
                RecipeAndNoteManager.toggleHudPin(rec.id);
                rebuildButtons();
            }));
            this.addRenderableWidget(new StyledButton(col1X + 176, ry + 6, 20, 18,
                    Component.literal("✕"), 0xEF476F, b -> {
                RecipeAndNoteManager.removeRecipe(rec.id);
                rebuildButtons();
            }));
            ry += 62;
        }

        // Правая колонка: заметки
        noteInputBox = new EditBox(this.font, col2X, y, 134, 18, Component.literal("Заметка"));
        noteInputBox.setMaxLength(48);
        noteInputBox.setHint(Component.literal("Новая заметка..."));
        this.addRenderableWidget(noteInputBox);

        this.addRenderableWidget(new StyledButton(col2X + 138, y, 46, 18,
                Component.literal("+ Идея"), theme.positive, b -> {
            if (noteInputBox != null) {
                RecipeAndNoteManager.addNote(noteInputBox.getValue());
                rebuildButtons();
            }
        }));

        int ny = y + 24;
        for (int i = 0; i < RecipeAndNoteManager.NOTES.size(); i++) {
            if (ny + 20 > top + panelH - 12) break;
            final int idx = i;
            this.addRenderableWidget(new StyledButton(col2X + 166, ny, 18, 16,
                    Component.literal("✕"), 0xEF476F, b -> {
                RecipeAndNoteManager.removeNote(idx);
                rebuildButtons();
            }));
            ny += 20;
        }
    }

    private void renderCraftsAndNotesContent(GuiGraphics g, Minecraft mc, int left, int top, ClientConfig.Theme theme) {
        int col1X = left + 12;
        int col2X = left + 224;
        g.drawString(this.font, "ЗАКРЕПЛЁННЫЕ РЕЦЕПТЫ (Ctrl+K в JEI)", col1X, top + 42, (0xFF << 24) | theme.primary, true);
        g.drawString(this.font, "МОИ ЗАМЕТКИ", col2X, top + 42, (0xFF << 24) | theme.secondary, true);

        int ry = top + 56;
        if (RecipeAndNoteManager.PINNED_RECIPES.isEmpty()) {
            g.fill(col1X, ry, col1X + 200, ry + 36, 0x441A2236);
            g.drawString(this.font, "Откройте JEI или инвентарь,", col1X + 6, ry + 7, 0xFF94A3B8, false);
            g.drawString(this.font, "наведите на предмет и жмите Ctrl+K", col1X + 6, ry + 19, 0xFF4CC9F0, false);
        } else {
            for (RecipeAndNoteManager.PinnedRecipe rec : RecipeAndNoteManager.PINNED_RECIPES) {
                if (ry + 58 > top + panelH - 12) break;
                g.fill(col1X, ry, col1X + 200, ry + 56, 0x661A2236);

                // Сетка 3x3 крафта
                for (int slot = 0; slot < 9; slot++) {
                    int gx = col1X + 4 + (slot % 3) * 17;
                    int gy = ry + 3 + (slot / 3) * 17;
                    g.fill(gx, gy, gx + 16, gy + 16, 0x880B0E16);
                    net.minecraft.resources.ResourceLocation ingId = rec.grid9.get(slot);
                    if (ingId != null) {
                        net.minecraft.world.item.Item it = net.minecraftforge.registries.ForgeRegistries.ITEMS.getValue(ingId);
                        if (it != null) g.renderItem(new net.minecraft.world.item.ItemStack(it), gx, gy);
                    }
                }

                // Итоговый предмет
                net.minecraft.world.item.Item outIt = net.minecraftforge.registries.ForgeRegistries.ITEMS.getValue(rec.resultItemId);
                if (outIt != null) {
                    net.minecraft.world.item.ItemStack outSt = new net.minecraft.world.item.ItemStack(outIt, rec.resultCount);
                    g.renderItem(outSt, col1X + 64, ry + 7);
                    String nm = outSt.getHoverName().getString();
                    if (nm.length() > 14) nm = nm.substring(0, 14) + "..";
                    g.drawString(this.font, nm, col1X + 62, ry + 32, 0xFFFFFFFF, true);
                }
                ry += 62;
            }
        }

        // Отрисовка списка заметок справа
        int ny = top + 80;
        for (int i = 0; i < RecipeAndNoteManager.NOTES.size(); i++) {
            if (ny + 20 > top + panelH - 12) break;
            g.fill(col2X, ny, col2X + 164, ny + 16, 0x551A2236);
            String txt = RecipeAndNoteManager.NOTES.get(i);
            if (txt.length() > 24) txt = txt.substring(0, 24) + "..";
            g.drawString(this.font, "• " + txt, col2X + 4, ny + 4, 0xFFF1FAEE, false);
            ny += 20;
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
                    this.addRenderableWidget(new StyledButton(left + panelW - 58, curY + 4, 44, 18,
                            Component.literal("Кик"), 0xEF476F, b -> {
                        CombatMarkerMod.CHANNEL.sendToServer(new PartyActionPacket(PartyActionPacket.Action.LEAVE_OR_KICK, member.uuid()));
                    }));
                }
                curY += 30;
            }
            this.addRenderableWidget(new StyledButton(left + (panelW - 140) / 2, top + panelH - 28, 140, 20,
                    Component.literal("Покинуть отряд"), 0xEF476F, b -> {
                CombatMarkerMod.CHANNEL.sendToServer(new PartyActionPacket(PartyActionPacket.Action.LEAVE_OR_KICK, selfId));
            }));
            curY += 8;
        }

        if (!cachedData.inParty || cachedData.isLeader) {
            curY += 18;
            for (SyncPartyPacket.PlayerEntry avail : cachedData.availablePlayers) {
                if (curY + 24 > top + panelH - 34) break;
                this.addRenderableWidget(new StyledButton(left + panelW - 102, curY, 88, 18,
                        Component.literal("+ Пригласить"), theme.secondary, b -> {
                    CombatMarkerMod.CHANNEL.sendToServer(new PartyActionPacket(PartyActionPacket.Action.INVITE, avail.uuid()));
                }));
                curY += 24;
            }
        }
    }

    private void buildMapTab(int left, int top, ClientConfig.Theme theme) {
        int y = top + 42;
        int sideW = 186;
        int listX = left + panelW - sideW - 10;

        // Поле ввода названия метки + кнопка "+ Здесь"
        waypointNameBox = new EditBox(this.font, left + 10, y, 160, 18, Component.literal("Название"));
        waypointNameBox.setMaxLength(22);
        waypointNameBox.setHint(Component.literal("Имя метки (ПКМ по карте)..."));
        this.addRenderableWidget(waypointNameBox);

        this.addRenderableWidget(new StyledButton(left + 174, y, 76, 18,
                Component.literal("+ Здесь"), theme.positive, b -> {
            String title = waypointNameBox != null ? waypointNameBox.getValue() : "";
            WaypointManager.addHere(title);
            rebuildButtons();
        }));

        // Центрировать карту на себе
        this.addRenderableWidget(new StyledButton(left + 254, y, 66, 18,
                Component.literal("◎ Центр"), theme.secondary, b -> {
            if (Minecraft.getInstance().player != null) {
                mapCamX = Minecraft.getInstance().player.getX();
                mapCamZ = Minecraft.getInstance().player.getZ();
            }
        }));

        // Боковая панель меток и маршрута справа от карты
        int rowY = y + 36;
        for (WaypointManager.Waypoint wp : WaypointManager.WAYPOINTS) {
            if (rowY + 24 > top + panelH - 32) break;

            int routeIdx = WaypointManager.ROUTE_IDS.indexOf(wp.id);
            boolean inRoute = routeIdx >= 0;
            String rTxt = inRoute ? ("#" + (routeIdx + 1)) : "+Путь";
            int rCol = inRoute ? 0xFFB703 : theme.secondary;

            this.addRenderableWidget(new StyledButton(listX + sideW - 60, rowY, 38, 18,
                    Component.literal(rTxt), rCol, b -> {
                WaypointManager.toggleInRoute(wp.id);
                rebuildButtons();
            }));

            this.addRenderableWidget(new StyledButton(listX + sideW - 20, rowY, 18, 18,
                    Component.literal("✕"), 0xEF476F, b -> {
                WaypointManager.removeWaypoint(wp.id);
                rebuildButtons();
            }));

            rowY += 24;
        }

        if (!WaypointManager.ROUTE_IDS.isEmpty()) {
            this.addRenderableWidget(new StyledButton(listX + 10, top + panelH - 26, sideW - 20, 18,
                    Component.literal("✖ Сброс пути (" + WaypointManager.ROUTE_IDS.size() + ")"), 0xEF476F, b -> {
                WaypointManager.clearRoute();
                rebuildButtons();
            }));
        }
    }

    private void buildSettingsTab(int left, int top, ClientConfig.Theme theme) {
        int col1X = left + 14;
        int col2X = left + 214;
        int btnW = 192;
        int y = top + 44;

        this.addRenderableWidget(new StyledButton(col1X, y, panelW - 28, 20,
                Component.literal("🎨 Визуальная тема: " + theme.title), theme.primary, b -> {
            ClientConfig.cycleTheme();
            rebuildButtons();
        }));
        y += 25;

        addToggleBtn(col1X, y, btnW, "Виньетка углов в бою", ClientConfig.showVignette, () -> ClientConfig.showVignette = !ClientConfig.showVignette);
        addToggleBtn(col2X, y, btnW, "Искры при ударе", ClientConfig.showSparks, () -> ClientConfig.showSparks = !ClientConfig.showSparks);
        y += 22;

        addToggleBtn(col1X, y, btnW, "Тряска таймера боя", ClientConfig.showShake, () -> ClientConfig.showShake = !ClientConfig.showShake);
        addToggleBtn(col2X, y, btnW, "Текст «Выход = смерть»", ClientConfig.showWarningText, () -> ClientConfig.showWarningText = !ClientConfig.showWarningText);
        y += 22;

        addToggleBtn(col1X, y, btnW, "Список отряда на экране", ClientConfig.showPartyHud, () -> ClientConfig.showPartyHud = !ClientConfig.showPartyHud);
        addToggleBtn(col2X, y, btnW, "Верхний компас маршрута", ClientConfig.showRouteCompass, () -> ClientConfig.showRouteCompass = !ClientConfig.showRouteCompass);
        y += 22;

        addToggleBtn(col1X, y, btnW, "Координаты союзников", ClientConfig.showCoords, () -> ClientConfig.showCoords = !ClientConfig.showCoords);
        addToggleBtn(col2X, y, btnW, "Дистанция в метрах", ClientConfig.showDistance, () -> ClientConfig.showDistance = !ClientConfig.showDistance);
        y += 22;

        addToggleBtn(col1X, y, btnW, "Броня и голод отряда", ClientConfig.showArmorAndFood, () -> ClientConfig.showArmorAndFood = !ClientConfig.showArmorAndFood);
        addToggleBtn(col2X, y, btnW, "Тотемы бессмертия", ClientConfig.showTotems, () -> ClientConfig.showTotems = !ClientConfig.showTotems);
        y += 26;

        addAdjustRow(col1X, y, btnW, "Бой X: " + ClientConfig.combatOffsetX, () -> ClientConfig.combatOffsetX -= 10, () -> ClientConfig.combatOffsetX += 10);
        addAdjustRow(col2X, y, btnW, "Бой Y: " + ClientConfig.combatOffsetY, () -> ClientConfig.combatOffsetY = Math.max(2, ClientConfig.combatOffsetY - 5), () -> ClientConfig.combatOffsetY += 5);
        y += 22;

        addAdjustRow(col1X, y, btnW, "Отряд X: " + ClientConfig.partyHudX, () -> ClientConfig.partyHudX = Math.max(0, ClientConfig.partyHudX - 5), () -> ClientConfig.partyHudX += 5);
        addAdjustRow(col2X, y, btnW, "Отряд Y: " + ClientConfig.partyHudY, () -> ClientConfig.partyHudY = Math.max(10, ClientConfig.partyHudY - 5), () -> ClientConfig.partyHudY += 5);

        this.addRenderableWidget(new StyledButton(left + (panelW - 170) / 2, top + panelH - 28, 170, 20,
                Component.literal("↺ Сбросить все настройки"), 0xEF476F, b -> {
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

    // Управление тактической картой мышкой (ЛКМ - перетаскивание, ПКМ - поставить метку, Колёсико - зум)
    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (activeTab == 1) {
            int[] mapBox = getMapBounds();
            if (mouseX >= mapBox[0] && mouseX <= mapBox[0] + mapBox[2] && mouseY >= mapBox[1] && mouseY <= mapBox[1] + mapBox[3]) {
                if (button == 0) {
                    isDraggingMap = true;
                    return true;
                } else if (button == 1) {
                    // ПКМ по карте ставит общую метку в эту точку мира
                    int mapCx = mapBox[0] + mapBox[2] / 2;
                    int mapCy = mapBox[1] + mapBox[3] / 2;
                    double worldX = mapCamX + (mouseX - mapCx) / mapZoom;
                    double worldZ = mapCamZ + (mouseY - mapCy) / mapZoom;
                    Minecraft mc = Minecraft.getInstance();
                    if (mc.player != null) {
                        String dim = mc.player.level().dimension().location().getPath();
                        String title = waypointNameBox != null ? waypointNameBox.getValue() : "";
                        WaypointManager.addAtCoords(title, worldX, mc.player.getY(), worldZ, dim);
                        rebuildButtons();
                    }
                    return true;
                }
            }
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseReleased(double mouseX, double mouseY, int button) {
        if (button == 0) isDraggingMap = false;
        return super.mouseReleased(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseDragged(double mouseX, double mouseY, int button, double dragX, double dragY) {
        if (activeTab == 1 && isDraggingMap && button == 0) {
            mapCamX -= dragX / mapZoom;
            mapCamZ -= dragY / mapZoom;
            return true;
        }
        return super.mouseDragged(mouseX, mouseY, button, dragX, dragY);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double delta) {
        if (activeTab == 1) {
            int[] mapBox = getMapBounds();
            if (mouseX >= mapBox[0] && mouseX <= mapBox[0] + mapBox[2] && mouseY >= mapBox[1] && mouseY <= mapBox[1] + mapBox[3]) {
                if (delta > 0) mapZoom = Math.min(4.0, mapZoom * 1.25);
                else mapZoom = Math.max(0.08, mapZoom / 1.25);
                return true;
            }
        }
        return super.mouseScrolled(mouseX, mouseY, delta);
    }

    private int[] getMapBounds() {
        int left = (this.width - panelW) / 2;
        int top = (this.height - panelH) / 2;
        int sideW = 186;
        int mapX = left + 10;
        int mapY = top + 66;
        int mapW = panelW - sideW - 26;
        int mapH = panelH - 76;
        return new int[]{ mapX, mapY, mapW, mapH };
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
        float openProgress = Math.min(1.0f, (now - openTime) / 220.0f);
        float eased = 1.0f - (float) Math.pow(1.0f - openProgress, 3);

        int dimAlpha = (int) (175 * eased);
        g.fill(0, 0, this.width, this.height, (dimAlpha << 24) | 0x04060B);

        int left = (this.width - panelW) / 2;
        int baseTop = (this.height - panelH) / 2;
        int slideOffset = (int) ((1.0f - eased) * 18);
        int top = baseTop + slideOffset;

        for (int i = 5; i >= 1; i--) {
            int a = (int) ((15 - i * 2) * eased);
            g.fill(left - i * 2, top - i * 2, left + panelW + i * 2, top + panelH + i * 2, (a << 24) | theme.primary);
        }

        int borderColor = (0xFF << 24) | theme.primary;
        g.fill(left - 1, top - 1, left + panelW + 1, top + panelH + 1, borderColor);
        g.fill(left, top, left + panelW, top + panelH, 0xF40D1018);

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
            renderTacticalMapContent(g, mc, left, top, mouseX, mouseY, theme, now);
        } else if (activeTab == 2) {
            renderLogsAndStatsContent(g, left, top, theme);
        } else if (activeTab == 4) {
            renderCraftsAndNotesContent(g, mc, left, top, theme);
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
            g.drawString(this.font, "СОСТАВ ОТРЯДА (ХП, БРОНЯ, ГОЛОД, ТОТЕМЫ, КООРДИНАТЫ)", left + 14, curY + 2, (0xFF << 24) | theme.positive, true);
            curY += 18;
            for (SyncPartyPacket.PlayerEntry member : cachedData.members) {
                boolean hovered = mouseX >= left + 12 && mouseX <= left + panelW - 12 && mouseY >= curY - 2 && mouseY <= curY + 26;
                g.fill(left + 12, curY - 2, left + panelW - 12, curY + 26, hovered ? 0x8824304A : 0x551A2236);
                g.fill(left + 12, curY - 2, left + 14, curY + 26, member.inCombat() ? 0xFFFF2A2A : (member.isLeader() ? 0xFFFFD166 : ((0xFF << 24) | theme.positive)));

                if (mc.getConnection() != null) {
                    PlayerInfo info = mc.getConnection().getPlayerInfo(member.uuid());
                    if (info != null) {
                        PlayerFaceRenderer.draw(g, info.getSkinLocation(), left + 18, curY + 5, 14);
                    }
                }

                String prefix = (member.inCombat() ? "⚔ " : "") + (member.isLeader() ? "★ " : "");
                int nameColor = member.inCombat() ? 0xFFFF758F : (member.isLeader() ? 0xFFFFD166 : 0xFFF1FAEE);
                String statsLine = String.format(" [%.0f❤ 🛡%d 🍗%d 🗿%d]", member.health(), member.armor(), member.food(), member.totems());
                g.drawString(this.font, prefix + member.name() + statsLine, left + 37, curY + 2, nameColor, true);

                String locInfo = String.format("X: %d  Y: %d  Z: %d  (%s)",
                        (int) member.x(), (int) member.y(), (int) member.z(), member.dimension());
                g.drawString(this.font, locInfo, left + 37, curY + 14, (0xCC << 24) | theme.secondary, false);

                curY += 30;
            }
            curY += 8;
        }

        if (!cachedData.inParty || cachedData.isLeader) {
            g.drawString(this.font, "ИГРОКИ В ЛОББИ (СЕРВЕР)", left + 14, curY + 2, (0xFF << 24) | theme.secondary, true);
            curY += 18;
            if (cachedData.availablePlayers.isEmpty()) {
                g.fill(left + 12, curY - 2, left + panelW - 12, curY + 20, 0x441A2236);
                g.drawString(this.font, "Нет свободных игроков в лобби...", left + 20, curY + 5, 0xFF778DA9, false);
            } else {
                for (SyncPartyPacket.PlayerEntry avail : cachedData.availablePlayers) {
                    if (curY + 24 > top + panelH - 34) break;
                    boolean hovered = mouseX >= left + 12 && mouseX <= left + panelW - 12 && mouseY >= curY - 2 && mouseY <= curY + 20;
                    g.fill(left + 12, curY - 2, left + panelW - 12, curY + 20, hovered ? 0x8824304A : 0x441A2236);
                    g.fill(left + 12, curY - 2, left + 14, curY + 20, (0xFF << 24) | theme.secondary);

                    if (mc.getConnection() != null) {
                        PlayerInfo info = mc.getConnection().getPlayerInfo(avail.uuid());
                        if (info != null) {
                            PlayerFaceRenderer.draw(g, info.getSkinLocation(), left + 18, curY + 2, 14);
                        }
                    }

                    String infoStr = String.format("%s [%.0f❤ 🛡%d]", avail.name(), avail.health(), avail.armor());
                    g.drawString(this.font, infoStr, left + 37, curY + 5, 0xFFFFFFFF, true);
                    curY += 24;
                }
            }
        }
    }

    // Полноценная интерактивная тактическая карта мира
    private void renderTacticalMapContent(GuiGraphics g, Minecraft mc, int left, int top, int mouseX, int mouseY, ClientConfig.Theme theme, long now) {
        if (mc.player == null) return;
        String myDim = mc.player.level().dimension().location().getPath();

        int[] mb = getMapBounds();
        int mapX = mb[0], mapY = mb[1], mapW = mb[2], mapH = mb[3];
        int mapCx = mapX + mapW / 2;
        int mapCy = mapY + mapH / 2;

        // Рамка и фон карты
        g.fill(mapX - 1, mapY - 1, mapX + mapW + 1, mapY + mapH + 1, (0xFF << 24) | theme.primary);
        g.fill(mapX, mapY, mapX + mapW, mapY + mapH, 0xFF090C14);

        g.enableScissor(mapX, mapY, mapX + mapW, mapY + mapH);

        // Сетка координат (каждые 64 блока / 4 чанка)
        double gridStep = 64.0 * mapZoom;
        if (gridStep >= 12) {
            double startWorldX = Math.floor((mapCamX - (mapW / 2.0) / mapZoom) / 64.0) * 64.0;
            double endWorldX = mapCamX + (mapW / 2.0) / mapZoom;
            for (double wx = startWorldX; wx <= endWorldX; wx += 64.0) {
                int sx = mapCx + (int) ((wx - mapCamX) * mapZoom);
                g.fill(sx, mapY, sx + 1, mapY + mapH, 0x224CC9F0);
            }
            double startWorldZ = Math.floor((mapCamZ - (mapH / 2.0) / mapZoom) / 64.0) * 64.0;
            double endWorldZ = mapCamZ + (mapH / 2.0) / mapZoom;
            for (double wz = startWorldZ; wz <= endWorldZ; wz += 64.0) {
                int sy = mapCy + (int) ((wz - mapCamZ) * mapZoom);
                g.fill(mapX, sy, mapX + mapW, sy + 1, 0x224CC9F0);
            }
        }

        // Линии общего маршрута отряда
        List<WaypointManager.Waypoint> route = WaypointManager.getActiveRoute(myDim);
        int prevSx = mapCx + (int) ((mc.player.getX() - mapCamX) * mapZoom);
        int prevSy = mapCy + (int) ((mc.player.getZ() - mapCamZ) * mapZoom);
        for (int i = 0; i < route.size(); i++) {
            WaypointManager.Waypoint wp = route.get(i);
            int sx = mapCx + (int) ((wp.x - mapCamX) * mapZoom);
            int sy = mapCy + (int) ((wp.z - mapCamZ) * mapZoom);
            int lineCol = (i == 0) ? 0xFFFFD166 : ((0xDD << 24) | theme.secondary);
            drawMapLine(g, prevSx, prevSy, sx, sy, lineCol);
            prevSx = sx;
            prevSy = sy;
        }

        // Отрисовка всех меток и могил на карте
        for (WaypointManager.Waypoint wp : WaypointManager.WAYPOINTS) {
            if (!wp.dimension.equals(myDim)) continue;
            int sx = mapCx + (int) ((wp.x - mapCamX) * mapZoom);
            int sy = mapCy + (int) ((wp.z - mapCamZ) * mapZoom);

            if (wp.isDeath) {
                double pulse = (Math.sin(now / 150.0) + 1.0) / 2.0;
                int gCol = ((int) (180 + pulse * 75) << 24) | (wp.color & 0xFFFFFF);
                g.fill(sx - 4, sy - 5, sx + 5, sy + 4, 0xFF000000);
                g.fill(sx - 3, sy - 4, sx + 4, sy + 3, gCol);
                g.fill(sx - 5, sy + 3, sx + 6, sy + 5, gCol);
            } else {
                int wCol = (0xFF << 24) | (wp.color & 0xFFFFFF);
                g.fill(sx - 4, sy - 4, sx + 5, sy + 5, 0xFF000000);
                g.fill(sx - 3, sy - 3, sx + 4, sy + 4, wCol);
            }

            double dist = Math.hypot(wp.x - mc.player.getX(), wp.z - mc.player.getZ());
            String lbl = wp.name + " [" + (int) dist + "м]";
            g.drawCenteredString(this.font, lbl, sx, sy + 6, wp.isDeath ? 0xFFFFB703 : 0xFFFFFFFF);
        }

        // Отрисовка всех игроков отряда (и самого себя) на карте
        for (SyncPartyPacket.PlayerEntry member : cachedData.members) {
            if (!myDim.equals(member.dimension())) continue;
            int sx = mapCx + (int) ((member.x() - mapCamX) * mapZoom);
            int sy = mapCy + (int) ((member.z() - mapCamZ) * mapZoom);

            g.fill(sx - 7, sy - 7, sx + 7, sy + 7, member.inCombat() ? 0xFFFF2A2A : ((0xFF << 24) | theme.positive));
            if (mc.getConnection() != null) {
                PlayerInfo info = mc.getConnection().getPlayerInfo(member.uuid());
                if (info != null) {
                    PlayerFaceRenderer.draw(g, info.getSkinLocation(), sx - 6, sy - 6, 12);
                }
            }
            g.drawCenteredString(this.font, member.name(), sx, sy + 8, 0xFFFFFFFF);
        }

        // Если игрок не в пати, рисуем его самого на карте
        if (!cachedData.inParty) {
            int sx = mapCx + (int) ((mc.player.getX() - mapCamX) * mapZoom);
            int sy = mapCy + (int) ((mc.player.getZ() - mapCamZ) * mapZoom);
            g.fill(sx - 5, sy - 5, sx + 5, sy + 5, 0xFFFFFFFF);
            g.drawCenteredString(this.font, mc.player.getName().getString(), sx, sy + 7, 0xFF4CC9F0);
        }

        g.disableScissor();

        // Подсказка и координаты под курсором мыши на карте
        String hint = "ЛКМ: двигать • Колёсико: зум • ПКМ: поставить метку";
        if (mouseX >= mapX && mouseX <= mapX + mapW && mouseY >= mapY && mouseY <= mapY + mapH) {
            int hoverX = (int) (mapCamX + (mouseX - mapCx) / mapZoom);
            int hoverZ = (int) (mapCamZ + (mouseY - mapCy) / mapZoom);
            hint = String.format("Курсор: X:%d Z:%d | Зум: %.2fx | ПКМ: метка", hoverX, hoverZ, mapZoom);
        }
        g.drawString(this.font, hint, mapX + 4, mapY + mapH - 11, 0xCC94A3B8, true);

        // Правая колонка: список меток и могил
        int sideW = 186;
        int listX = left + panelW - sideW - 10;
        g.drawString(this.font, "МЕТКИ И МОГИЛЫ ОТРЯДА", listX, top + 64, (0xFF << 24) | theme.secondary, true);

        int rowY = top + 78;
        for (WaypointManager.Waypoint wp : WaypointManager.WAYPOINTS) {
            if (rowY + 24 > top + panelH - 32) break;
            g.fill(listX, rowY - 2, listX + sideW, rowY + 20, 0x661A2236);
            g.fill(listX, rowY - 2, listX + 2, rowY + 20, (0xFF << 24) | (wp.color & 0xFFFFFF));

            String shortTitle = wp.name.length() > 14 ? wp.name.substring(0, 14) + ".." : wp.name;
            g.drawString(this.font, shortTitle, listX + 6, rowY + 1, wp.isDeath ? 0xFFFFB703 : 0xFFFFFFFF, true);
            String xz = String.format("%d, %d", (int) wp.x, (int) wp.z);
            g.drawString(this.font, xz, listX + 6, rowY + 11, 0xFF94A3B8, false);
            rowY += 24;
        }
    }

    // Вкладка статистики и логов боя
    private void renderLogsAndStatsContent(GuiGraphics g, int left, int top, ClientConfig.Theme theme) {
        int y = top + 44;
        g.drawString(this.font, "БОЕВАЯ СТАТИСТИКА ИГРОКОВ", left + 14, y, (0xFF << 24) | theme.positive, true);
        y += 14;

        List<SyncPartyPacket.PlayerEntry> all = new ArrayList<>(cachedData.members);
        if (all.isEmpty()) all.addAll(cachedData.availablePlayers);

        if (all.isEmpty()) {
            g.drawString(this.font, "Статистика появится после первых стычек...", left + 14, y + 4, 0xFF778DA9, false);
            y += 22;
        } else {
            for (SyncPartyPacket.PlayerEntry p : all) {
                if (y > top + 135) break;
                g.fill(left + 12, y, left + panelW - 12, y + 18, 0x551A2236);
                String st = String.format("%s — Нанесено: %.0f ⚔ | Получено: %.0f 🛡 | Смертей: %d 💀",
                        p.name(), p.damageDealt(), p.damageTaken(), p.deaths());
                g.drawString(this.font, st, left + 18, y + 5, 0xFFF1FAEE, true);
                y += 21;
            }
        }

        y += 6;
        g.drawString(this.font, "ЖУРНАЛ БОЕВЫХ СОБЫТИЙ (ПОСЛЕДНИЕ СТЫЧКИ)", left + 14, y, (0xFF << 24) | theme.secondary, true);
        y += 14;

        if (cachedData.combatLogs.isEmpty()) {
            g.fill(left + 12, y, left + panelW - 12, y + 24, 0x441A2236);
            g.drawString(this.font, "Журнал боя пуст. Сразитесь с врагом или игроком!", left + 18, y + 8, 0xFF778DA9, false);
        } else {
            for (String logLine : cachedData.combatLogs) {
                if (y + 14 > top + panelH - 12) break;
                int col = logLine.contains("ЛИВНУЛ") || logLine.contains("погиб") ? 0xFFFF758F : 0xFFE2E8F0;
                g.drawString(this.font, logLine, left + 14, y, col, false);
                y += 13;
            }
        }
    }

    private static void drawMapLine(GuiGraphics g, int x0, int y0, int x1, int y1, int color) {
        int steps = Math.max(Math.abs(x1 - x0), Math.abs(y1 - y0));
        if (steps == 0) return;
        int inc = Math.max(1, steps / 250);
        for (int i = 0; i <= steps; i += inc) {
            int px = x0 + (x1 - x0) * i / steps;
            int py = y0 + (y1 - y0) * i / steps;
            g.fill(px, py, px + 2, py + 2, color);
        }
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}

