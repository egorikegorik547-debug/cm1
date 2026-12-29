package ru.friend.combatmarker;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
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
    public static SyncPartyPacket cachedData = new SyncPartyPacket(false, false, "", Collections.emptyList(), Collections.emptyList());
    public static boolean needsRebuild = false;

    private final int panelW = 330;
    private final int panelH = 256;
    private long openTime = 0;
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
        super(Component.literal("Combat Marker — Пати"));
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
            for (int i = 0; i < 35; i++) {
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
        int left = (this.width - panelW) / 2;
        int top = (this.height - panelH) / 2;
        UUID selfId = Minecraft.getInstance().player != null ? Minecraft.getInstance().player.getUUID() : UUID.randomUUID();

        this.addRenderableWidget(new StyledButton(left + panelW - 28, top + 8, 20, 20,
                Component.literal("✕"), 0xEF476F, b -> this.onClose()));

        int curY = top + 44;

        if (cachedData.inviterName != null && !cachedData.inviterName.isEmpty()) {
            this.addRenderableWidget(new StyledButton(left + panelW - 148, curY + 4, 68, 18,
                    Component.literal("✔ Принять"), 0x06D6A0, b -> {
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
                    this.addRenderableWidget(new StyledButton(left + panelW - 58, curY, 44, 18,
                            Component.literal("Кик"), 0xEF476F, b -> {
                        CombatMarkerMod.CHANNEL.sendToServer(new PartyActionPacket(PartyActionPacket.Action.LEAVE_OR_KICK, member.uuid()));
                    }));
                }
                curY += 24;
            }
            this.addRenderableWidget(new StyledButton(left + (panelW - 134) / 2, top + panelH - 30, 134, 22,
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
                        Component.literal("+ Пригласить"), 0x00B4D8, b -> {
                    CombatMarkerMod.CHANNEL.sendToServer(new PartyActionPacket(PartyActionPacket.Action.INVITE, avail.uuid()));
                }));
                curY += 24;
            }
        }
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
            g.fill(left - i * 2, top - i * 2, left + panelW + i * 2, top + panelH + i * 2, (a << 24) | 0x3A86FF);
        }

        double wave = (Math.sin(now / 450.0) + 1.0) / 2.0;
        int borderR = (int) (25 + wave * 55);
        int borderG = (int) (150 + (1.0 - wave) * 95);
        int borderColor = (0xFF << 24) | (borderR << 16) | (borderG << 8) | 0xFF;

        g.fill(left - 1, top - 1, left + panelW + 1, top + panelH + 1, borderColor);
        g.fill(left, top, left + panelW, top + panelH, 0xF20D1018);

        float pulsePos = (now % 2000L) / 2000f;
        int laserX = left + (int) ((panelW - 40) * pulsePos);
        g.fill(laserX, top - 1, laserX + 40, top, 0xFFFFFFFF);
        g.fill(left + panelW - 40 - (int) ((panelW - 40) * pulsePos), top + panelH,
               left + panelW - (int) ((panelW - 40) * pulsePos), top + panelH + 1, 0xFFFFFFFF);

        for (BgParticle p : particles) {
            p.y -= p.speedY * 0.016f;
            if (p.y < 36) p.y = panelH - 8;
            int px = left + (int) p.x;
            int py = top + (int) p.y;
            g.fill(px, py, px + (int) p.size, py + (int) p.size, (p.alpha << 24) | 0x4CC9F0);
        }

        g.fill(left, top, left + panelW, top + 36, 0xFF151B29);
        g.fill(left, top + 35, left + panelW, top + 36, borderColor);
        g.drawString(this.font, "⚔ COMBAT MARKER", left + 14, top + 10, 0xFFFFFFFF, true);
        g.drawString(this.font, "СИСТЕМА ОТРЯДОВ • ЗАЩИТА ОТ ОГНЯ ПО СВОИМ", left + 14, top + 22, 0xFF4CC9F0, false);

        int curY = top + 44;

        if (cachedData.inviterName != null && !cachedData.inviterName.isEmpty()) {
            double invPulse = (Math.sin(now / 160.0) + 1.0) / 2.0;
            int invAlpha = (int) (80 + invPulse * 70);
            g.fill(left + 12, curY, left + panelW - 12, curY + 26, (invAlpha << 24) | 0xFFB703);
            g.fill(left + 12, curY, left + 15, curY + 26, 0xFFFFD166);
            g.drawString(this.font, "✉ Инвайт от: " + cachedData.inviterName, left + 20, curY + 9, 0xFFFFE599, true);
            curY += 34;
        }

        if (cachedData.inParty) {
            g.drawString(this.font, "ВАШ ОТРЯД", left + 14, curY + 2, 0xFF06D6A0, true);
            curY += 18;
            for (SyncPartyPacket.PlayerEntry member : cachedData.members) {
                boolean hovered = mouseX >= left + 12 && mouseX <= left + panelW - 12 && mouseY >= curY - 2 && mouseY <= curY + 20;
                g.fill(left + 12, curY - 2, left + panelW - 12, curY + 20, hovered ? 0x8824304A : 0x551A2236);
                g.fill(left + 12, curY - 2, left + 14, curY + 20, member.isLeader() ? 0xFFFFD166 : 0xFF06D6A0);

                if (mc.getConnection() != null) {
                    PlayerInfo info = mc.getConnection().getPlayerInfo(member.uuid());
                    if (info != null) {
                        PlayerFaceRenderer.draw(g, info.getSkinLocation(), left + 18, curY + 2, 14);
                    }
                }

                String prefix = member.isLeader() ? "★ " : "";
                int nameColor = member.isLeader() ? 0xFFFFD166 : 0xFFF1FAEE;
                g.drawString(this.font, prefix + member.name(), left + 37, curY + 5, nameColor, true);
                curY += 24;
            }
            curY += 10;
        }

        if (!cachedData.inParty || cachedData.isLeader) {
            g.drawString(this.font, "ИГРОКИ ОНЛАЙН", left + 14, curY + 2, 0xFF90E0EF, true);
            curY += 18;
            if (cachedData.availablePlayers.isEmpty()) {
                g.fill(left + 12, curY - 2, left + panelW - 12, curY + 20, 0x441A2236);
                g.drawString(this.font, "Нет свободных игроков на сервере...", left + 20, curY + 5, 0xFF778DA9, false);
            } else {
                for (SyncPartyPacket.PlayerEntry avail : cachedData.availablePlayers) {
                    if (curY + 24 > top + panelH - 36) break;
                    boolean hovered = mouseX >= left + 12 && mouseX <= left + panelW - 12 && mouseY >= curY - 2 && mouseY <= curY + 20;
                    g.fill(left + 12, curY - 2, left + panelW - 12, curY + 20, hovered ? 0x8824304A : 0x441A2236);
                    g.fill(left + 12, curY - 2, left + 14, curY + 20, 0xFF00B4D8);

                    if (mc.getConnection() != null) {
                        PlayerInfo info = mc.getConnection().getPlayerInfo(avail.uuid());
                        if (info != null) {
                            PlayerFaceRenderer.draw(g, info.getSkinLocation(), left + 18, curY + 2, 14);
                        }
                    }

                    g.drawString(this.font, avail.name(), left + 37, curY + 5, 0xFFFFFFFF, true);
                    curY += 24;
                }
            }
        }

        g.pose().pushPose();
        g.pose().translate(0, slideOffset, 0);
        super.render(g, mouseX, mouseY - slideOffset, partialTick);
        g.pose().popPose();
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
