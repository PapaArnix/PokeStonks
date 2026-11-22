package com.pokeisland.gts.map;

import com.mojang.blaze3d.systems.RenderSystem;
import com.pokeisland.gts.client.GtsConfig;
import net.fabricmc.fabric.api.client.rendering.v1.WorldRenderContext;
import net.fabricmc.fabric.api.client.rendering.v1.WorldRenderEvents;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.render.BufferBuilder;
import net.minecraft.client.render.BufferRenderer;
import net.minecraft.client.render.BuiltBuffer;
import net.minecraft.client.render.GameRenderer;
import net.minecraft.client.render.Tessellator;
import net.minecraft.client.render.VertexFormat;
import net.minecraft.client.render.VertexFormats;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.util.math.Vec3d;
import org.joml.Matrix4f;
import org.joml.Vector4f;

import java.util.List;

/**
 * Rendu des balises lumineuses 3D dans le monde (WorldRenderEvents.AFTER_TRANSLUCENT)
 * et projection 2D des étiquettes de distance sur le HUD.
 */
public final class WaypointWorldRenderer {

    private static final Matrix4f LAST_VIEW_PROJ = new Matrix4f();
    private static Vec3d lastCamPos = Vec3d.ZERO;
    private static boolean hasValidCameraMatrix = false;

    private WaypointWorldRenderer() {}

    public static void register() {
        WorldRenderEvents.AFTER_TRANSLUCENT.register(WaypointWorldRenderer::onAfterTranslucent);
    }

    private static void onAfterTranslucent(WorldRenderContext context) {
        MinecraftClient client = MinecraftClient.getInstance();
        if (client == null || client.player == null || client.world == null || client.options.hudHidden) {
            hasValidCameraMatrix = false;
            return;
        }

        Vec3d cam = context.camera().getPos();
        lastCamPos = cam;
        LAST_VIEW_PROJ.set(context.projectionMatrix()).mul(context.positionMatrix());
        hasValidCameraMatrix = true;

        GtsConfig cfg = GtsConfig.get();
        cfg.ensureLayoutsInitialized();
        if (!cfg.map.showWaypoints || !cfg.map.showWaypointBeacons) {
            return;
        }

        List<Waypoint> waypoints = WaypointManager.getForCurrentDimension();
        if (waypoints.isEmpty()) {
            return;
        }

        MatrixStack matrices = context.matrixStack();
        if (matrices == null) {
            return;
        }

        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        RenderSystem.disableCull();
        RenderSystem.depthMask(false);
        RenderSystem.setShader(GameRenderer::getPositionColorProgram);

        BufferBuilder buf = Tessellator.getInstance().begin(VertexFormat.DrawMode.QUADS, VertexFormats.POSITION_COLOR);
        boolean anyBeacon = false;

        float bottomY = (float) (-64.0 - cam.y);
        float topY = (float) (320.0 - cam.y);

        Matrix4f mat = matrices.peek().getPositionMatrix();

        for (Waypoint wp : waypoints) {
            if (!wp.enabled || !wp.showBeacon) continue;

            double dx = (wp.x + 0.5) - cam.x;
            double dz = (wp.z + 0.5) - cam.z;
            double dist = Math.sqrt(dx * dx + dz * dz);
            if (dist < 4.0) continue;

            // Ramène visuellement les waypoints très lointains à 240 blocs max pour qu'ils restent visibles avant le far-plane
            double scaleDist = dist > 240.0 ? (240.0 / dist) : 1.0;
            float rx = (float) (dx * scaleDist);
            float rz = (float) (dz * scaleDist);
            float halfW = (float) Math.max(0.28, Math.min(1.6, dist * 0.0045)) * (float) scaleDist;

            int r = (wp.color >> 16) & 0xFF;
            int g = (wp.color >> 8) & 0xFF;
            int b = wp.color & 0xFF;
            int alpha = dist < 12.0 ? (int) (95 * ((dist - 4.0) / 8.0)) : 95;
            if (alpha <= 4) continue;

            anyBeacon = true;

            // Face Sud (+Z)
            addBeaconQuad(buf, mat, rx - halfW, bottomY, rz + halfW, rx + halfW, topY, rz + halfW, r, g, b, alpha);
            // Face Nord (-Z)
            addBeaconQuad(buf, mat, rx + halfW, bottomY, rz - halfW, rx - halfW, topY, rz - halfW, r, g, b, alpha);
            // Face Est (+X)
            addBeaconQuad(buf, mat, rx + halfW, bottomY, rz + halfW, rx + halfW, topY, rz - halfW, r, g, b, alpha);
            // Face Ouest (-X)
            addBeaconQuad(buf, mat, rx - halfW, bottomY, rz - halfW, rx - halfW, topY, rz + halfW, r, g, b, alpha);

            // Cœur intérieur plus lumineux
            float innerW = halfW * 0.45f;
            int innerA = Math.min(200, alpha + 75);
            addBeaconQuad(buf, mat, rx - innerW, bottomY, rz + innerW, rx + innerW, topY, rz + innerW, r, g, b, innerA);
            addBeaconQuad(buf, mat, rx + innerW, bottomY, rz - innerW, rx - innerW, topY, rz - innerW, r, g, b, innerA);
        }

        BuiltBuffer built = buf.endNullable();
        if (built != null) {
            if (anyBeacon) {
                BufferRenderer.drawWithGlobalProgram(built);
            } else {
                built.close();
            }
        }

        RenderSystem.depthMask(true);
        RenderSystem.enableCull();
        RenderSystem.disableBlend();
    }

    private static void addBeaconQuad(
            BufferBuilder buf,
            Matrix4f mat,
            float x1, float y1, float z1,
            float x2, float y2, float z2,
            int r, int g, int b, int a
    ) {
        buf.vertex(mat, x1, y1, z1).color(r, g, b, a);
        buf.vertex(mat, x2, y1, z2).color(r, g, b, a);
        buf.vertex(mat, x2, y2, z2).color(r, g, b, a);
        buf.vertex(mat, x1, y2, z1).color(r, g, b, a);
    }

    /**
     * Projette les étiquettes de Waypoints (<icône> Nom · XXXm) sur l'écran en jeu.
     */
    public static void renderHudWaypointLabels(DrawContext context, TextRenderer tr, int screenW, int screenH) {
        if (!hasValidCameraMatrix) return;

        MinecraftClient client = MinecraftClient.getInstance();
        if (client == null || client.player == null || client.world == null || client.currentScreen != null) {
            return;
        }

        GtsConfig cfg = GtsConfig.get();
        cfg.ensureLayoutsInitialized();
        if (!cfg.map.showWaypoints || !cfg.map.showWaypointBeacons) {
            return;
        }

        List<Waypoint> waypoints = WaypointManager.getForCurrentDimension();
        if (waypoints.isEmpty()) return;

        Vector4f clip = new Vector4f();
        for (Waypoint wp : waypoints) {
            if (!wp.enabled || !wp.showBeacon) continue;

            double dx = (wp.x + 0.5) - lastCamPos.x;
            double dy = (wp.y + 1.8) - lastCamPos.y;
            double dz = (wp.z + 0.5) - lastCamPos.z;
            double dist = Math.sqrt(dx * dx + dy * dy + dz * dz);
            if (dist < 4.0) continue;

            clip.set((float) dx, (float) dy, (float) dz, 1.0f);
            clip.mul(LAST_VIEW_PROJ);
            if (clip.w <= 0.001f) continue;

            float ndcX = clip.x / clip.w;
            float ndcY = clip.y / clip.w;
            if (Math.abs(ndcX) > 1.05f || Math.abs(ndcY) > 1.05f) continue;

            float sx = (ndcX * 0.5f + 0.5f) * screenW;
            float sy = (0.5f - ndcY * 0.5f) * screenH;

            int distInt = (int) Math.round(dist);
            String label = wp.getIconEnum().symbol + " " + wp.name + " · " + distInt + "m";
            int tw = tr.getWidth(label);

            float scale = 0.78f;
            int boxW = Math.round(tw * scale) + 8;
            int boxH = 12;
            int bx = Math.round(sx - boxW / 2.0f);
            int by = Math.round(sy - boxH / 2.0f);

            int wpColor = wp.argbColor();
            context.fill(bx, by, bx + boxW, by + boxH, 0xBB082852);
            context.fill(bx, by, bx + boxW, by + 1, wpColor);
            context.fill(bx, by + boxH - 1, bx + boxW, by + boxH, wpColor);
            context.fill(bx, by, bx + 1, by + boxH, wpColor);
            context.fill(bx + boxW - 1, by, bx + boxW, by + boxH, wpColor);

            context.getMatrices().push();
            context.getMatrices().translate(bx + 4, by + 2.5f, 0.0f);
            context.getMatrices().scale(scale, scale, 1.0f);
            context.drawText(tr, label, 0, 0, wpColor, true);
            context.getMatrices().pop();
        }
    }
}
