package ru.friend.combatmarker;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.*;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.joml.Matrix4f;
import org.joml.Vector3f;

import java.util.List;

@Mod.EventBusSubscriber(modid = CombatMarkerMod.MODID, value = Dist.CLIENT)
public class World3DRenderer {
    private static long lastTrailParticleTime = 0;

    // 1. Живая дорожка из светящихся частиц на земле к следующей точке маршрута / могиле
    public static void tickNavigationTrail(Player player) {
        if (!ClientConfig.showNavTrail || player == null || player.level() == null) return;
        long now = System.currentTimeMillis();
        if (now - lastTrailParticleTime < 180L) return; // плавное обновление 5 раз в секунду, без лагов
        lastTrailParticleTime = now;

        String dim = player.level().dimension().location().getPath();
        List<WaypointManager.Waypoint> route = WaypointManager.getActiveRoute(dim);
        if (route.isEmpty()) return;

        WaypointManager.Waypoint target = route.get(0);
        double dx = target.x - player.getX();
        double dz = target.z - player.getZ();
        double horizDist = Math.hypot(dx, dz);
        if (horizDist < 3.5) return;

        double dirX = dx / horizDist;
        double dirZ = dz / horizDist;

        // Цвет частиц: золотой если ведёт к могиле, иначе цвет активной темы
        int hex = target.isDeath ? 0xFFB703 : ClientConfig.getTheme().secondary;
        float r = ((hex >> 16) & 0xFF) / 255.0f;
        float g = ((hex >> 8) & 0xFF) / 255.0f;
        float b = (hex & 0xFF) / 255.0f;
        DustParticleOptions dust = new DustParticleOptions(new Vector3f(r, g, b), 1.15f);

        double dy = target.y - player.getY();
        int maxSteps = (int) Math.min(14, horizDist);
        for (int i = 2; i <= maxSteps; i += 2) {
            double px = player.getX() + dirX * i;
            double pz = player.getZ() + dirZ * i;
            // Плавный наклон частиц вверх или вниз, если цель в шахте или на горе
            double heightHint = Math.max(-1.2, Math.min(2.2, (dy / Math.max(8.0, horizDist)) * i));
            double py = player.getY() + 0.35 + heightHint;
            player.level().addParticle(dust, px, py, pz, 0.0, 0.02, 0.0);
        }
    }

    // 2. Рендер 3D-лучей и табличек тактических пингов сквозь стены
    @SubscribeEvent
    public static void onRenderWorld(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_TRANSLUCENT_BLOCKS) return;
        PingManager.cleanupExpired();
        if (PingManager.ACTIVE_PINGS.isEmpty()) return;

        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null) return;
        String myDim = mc.level.dimension().location().getPath();

        Camera camera = event.getCamera();
        Vec3 camPos = camera.getPosition();
        PoseStack poseStack = event.getPoseStack();
        long now = System.currentTimeMillis();

        for (PingManager.TacticalPing ping : PingManager.ACTIVE_PINGS) {
            if (!ping.dimension.equals(myDim)) continue;

            double rx = ping.x - camPos.x;
            double ry = ping.y - camPos.y;
            double rz = ping.z - camPos.z;
            double dist = Math.sqrt(rx * rx + ry * ry + rz * rz);

            float alpha = Math.min(1.0f, (ping.expiresAt - now) / 1500.0f);
            if (alpha <= 0.05f) continue;

            int r = (ping.color >> 16) & 0xFF;
            int g = (ping.color >> 8) & 0xFF;
            int b = ping.color & 0xFF;

            // Вертикальный полупрозрачный 3D-луч сквозь стены
            poseStack.pushPose();
            poseStack.translate(rx, ry, rz);

            RenderSystem.enableBlend();
            RenderSystem.defaultBlendFunc();
            RenderSystem.disableDepthTest();
            RenderSystem.disableCull();
            RenderSystem.setShader(GameRenderer::getPositionColorShader);

            Tesselator tess = Tesselator.getInstance();
            BufferBuilder buf = tess.getBuilder();
            Matrix4f mat = poseStack.last().pose();

            float beamW = 0.08f + (float) (Math.sin(now / 140.0) * 0.02f);
            float beamH = 18.0f;
            int aTop = 0;
            int aBot = (int) (170 * alpha);

            buf.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_COLOR);
            // Передняя и задняя грань луча
            buf.vertex(mat, -beamW, 0, -beamW).color(r, g, b, aBot).endVertex();
            buf.vertex(mat, beamW, 0, -beamW).color(r, g, b, aBot).endVertex();
            buf.vertex(mat, beamW, beamH, -beamW).color(r, g, b, aTop).endVertex();
            buf.vertex(mat, -beamW, beamH, -beamW).color(r, g, b, aTop).endVertex();

            buf.vertex(mat, -beamW, 0, beamW).color(r, g, b, aBot).endVertex();
            buf.vertex(mat, beamW, 0, beamW).color(r, g, b, aBot).endVertex();
            buf.vertex(mat, beamW, beamH, beamW).color(r, g, b, aTop).endVertex();
            buf.vertex(mat, -beamW, beamH, beamW).color(r, g, b, aTop).endVertex();

            buf.vertex(mat, -beamW, 0, -beamW).color(r, g, b, aBot).endVertex();
            buf.vertex(mat, -beamW, 0, beamW).color(r, g, b, aBot).endVertex();
            buf.vertex(mat, -beamW, beamH, beamW).color(r, g, b, aTop).endVertex();
            buf.vertex(mat, -beamW, beamH, -beamW).color(r, g, b, aTop).endVertex();

            buf.vertex(mat, beamW, 0, -beamW).color(r, g, b, aBot).endVertex();
            buf.vertex(mat, beamW, 0, beamW).color(r, g, b, aBot).endVertex();
            buf.vertex(mat, beamW, beamH, beamW).color(r, g, b, aTop).endVertex();
            buf.vertex(mat, beamW, beamH, -beamW).color(r, g, b, aTop).endVertex();
            tess.end();

            // Плавающая 3D-карточка с названием и дистанцией (масштабируется по расстоянию, чтобы читалась за 100м)
            float scale = (float) Math.max(0.025, Math.min(0.18, dist * 0.0032));
            poseStack.translate(0, 1.35 + Math.sin(now / 180.0) * 0.12, 0);
            poseStack.mulPose(camera.rotation());
            poseStack.scale(-scale, -scale, scale);

            String title = ping.label + " [" + (int) dist + "м]";
            String sub = "от " + ping.senderName;
            Font font = mc.font;
            int w1 = font.width(title);
            int w2 = font.width(sub);
            int boxW = Math.max(w1, w2) + 10;

            Matrix4f textMat = poseStack.last().pose();
            int bgCol = ((int) (190 * alpha) << 24) | 0x0B0E16;
            int brdCol = ((int) (240 * alpha) << 24) | (ping.color & 0xFFFFFF);

            fillQuad(tess, buf, textMat, -boxW / 2f - 1, -11, boxW / 2f + 1, 11, brdCol);
            fillQuad(tess, buf, textMat, -boxW / 2f, -10, boxW / 2f, 10, bgCol);

            font.drawInBatch(title, -w1 / 2f, -8, ((int) (255 * alpha) << 24) | (ping.color & 0xFFFFFF),
                    false, textMat, mc.renderBuffers().bufferSource(), Font.DisplayMode.SEE_THROUGH, 0, 15728880);
            font.drawInBatch(sub, -w2 / 2f, 2, ((int) (210 * alpha) << 24) | 0xE2E8F0,
                    false, textMat, mc.renderBuffers().bufferSource(), Font.DisplayMode.SEE_THROUGH, 0, 15728880);
            mc.renderBuffers().bufferSource().endBatch();

            RenderSystem.enableDepthTest();
            RenderSystem.enableCull();
            RenderSystem.disableBlend();
            poseStack.popPose();
        }
    }

    private static void fillQuad(Tesselator tess, BufferBuilder buf, Matrix4f mat, float x0, float y0, float x1, float y1, int col) {
        int a = (col >> 24) & 0xFF;
        int r = (col >> 16) & 0xFF;
        int g = (col >> 8) & 0xFF;
        int b = col & 0xFF;
        RenderSystem.setShader(GameRenderer::getPositionColorShader);
        buf.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_COLOR);
        buf.vertex(mat, x0, y1, 0).color(r, g, b, a).endVertex();
        buf.vertex(mat, x1, y1, 0).color(r, g, b, a).endVertex();
        buf.vertex(mat, x1, y0, 0).color(r, g, b, a).endVertex();
        buf.vertex(mat, x0, y0, 0).color(r, g, b, a).endVertex();
        tess.end();
    }
}
