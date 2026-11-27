package com.pokeisland.gts.map;

import com.mojang.blaze3d.systems.RenderSystem;
import com.pokeisland.gts.client.GtsConfig;
import com.pokeisland.gts.map.MapColorSampler.MapViewMode;
import com.pokeisland.gts.map.MapEntityRadar.EntityKind;
import com.pokeisland.gts.map.MapEntityRadar.RadarEntity;
import com.pokeisland.gts.map.MapRaidCrystalTracker.RaidCrystalMarker;
import com.pokeisland.gts.map.WorldMapStore.RegionTile;
import com.pokeisland.gts.ui.PokeStonksInGameHud;
import com.pokeisland.gts.ui.PokeStonksInGameHud.HudCanvasBridge;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.PlayerSkinDrawer;
import net.minecraft.client.render.BufferBuilder;
import net.minecraft.client.render.BufferRenderer;
import net.minecraft.client.render.BuiltBuffer;
import net.minecraft.client.render.GameRenderer;
import net.minecraft.client.render.Tessellator;
import net.minecraft.client.render.VertexFormat;
import net.minecraft.client.render.VertexFormats;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.RotationAxis;
import org.joml.Matrix4f;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static com.pokeisland.gts.ui.PokeStonksInGameHud.*;

/**
 * Rendu de la Minimap HUD au style GTS PokeIsland (carrée ou ronde, Nord fixe ou rotative),
 * avec radar d'entités Cobblemon, flèches directionnelles de Waypoints hors cadre, coordonnées et biome.
 */
public final class PokeStonksMinimapRenderer {

    public static final int PANEL_W = 118;
    public static final int PANEL_H = 138;
    private static final int VIEW_X = 4;
    private static final int VIEW_Y = 4;
    private static final int VIEW_SIZE = 110;

    private static final float[] CIRCLE_COS_64 = new float[65];
    private static final float[] CIRCLE_SIN_64 = new float[65];
    private static final float[] CIRCLE_COS_48 = new float[49];
    private static final float[] CIRCLE_SIN_48 = new float[49];
    private static final float[] CIRCLE_COS_24 = new float[25];
    private static final float[] CIRCLE_SIN_24 = new float[25];

    private static final float[] CLIP_X_A = new float[64];
    private static final float[] CLIP_Y_A = new float[64];
    private static final float[] CLIP_X_B = new float[64];
    private static final float[] CLIP_Y_B = new float[64];

    private static final List<RadarEntity> VIS_ENTITIES = new ArrayList<>(64);
    private static float[] VIS_EX = new float[128];
    private static float[] VIS_EY = new float[128];

    static {
        initTrigTable(CIRCLE_COS_64, CIRCLE_SIN_64, 64);
        initTrigTable(CIRCLE_COS_48, CIRCLE_SIN_48, 48);
        initTrigTable(CIRCLE_COS_24, CIRCLE_SIN_24, 24);
    }

    private static void initTrigTable(float[] cosArr, float[] sinArr, int segs) {
        for (int i = 0; i <= segs; i++) {
            double ang = (Math.PI * 2.0 * i) / segs;
            cosArr[i] = (float) Math.cos(ang);
            sinArr[i] = (float) Math.sin(ang);
        }
    }

    private static float[] getCosTable(int segs) {
        if (segs == 64) return CIRCLE_COS_64;
        if (segs == 48) return CIRCLE_COS_48;
        if (segs == 24) return CIRCLE_COS_24;
        return null;
    }

    private static float[] getSinTable(int segs) {
        if (segs == 64) return CIRCLE_SIN_64;
        if (segs == 48) return CIRCLE_SIN_48;
        if (segs == 24) return CIRCLE_SIN_24;
        return null;
    }

    private PokeStonksMinimapRenderer() {}

    public static void drawMinimapModule(
            DrawContext context,
            TextRenderer tr,
            HudCanvasBridge canvasBridge,
            Object uiCanvas,
            float screenX,
            float screenY,
            float hudScale,
            boolean preview
    ) {
        MinecraftClient client = MinecraftClient.getInstance();
        GtsConfig cfg = GtsConfig.get();
        cfg.ensureLayoutsInitialized();
        GtsConfig.MapSettings mapCfg = cfg.map;

        boolean circle = mapCfg.minimapCircle;
        float centerPxX = VIEW_X + VIEW_SIZE / 2.0f;
        float centerPxY = VIEW_Y + VIEW_SIZE / 2.0f;
        float circleRadius = VIEW_SIZE * 0.485f;

        if (!circle) {
            drawGtsWindowPanel(context, canvasBridge, uiCanvas, 0, 0, PANEL_W, PANEL_H, 9.0f);
            drawGtsPill(context, canvasBridge, uiCanvas, VIEW_X - 1, VIEW_Y - 1, VIEW_SIZE + 2, VIEW_SIZE + 2, 5.5f, COLOR_PILL_DARK, COLOR_PILL_BORDER);
        } else {
            context.draw();
            drawFilledCircle(context, centerPxX, centerPxY, circleRadius + 4.0f, 0xCC041022, 64);
            drawFilledCircle(context, centerPxX, centerPxY, circleRadius + 3.0f, 0xFF103F7D, 64);
            drawFilledCircle(context, centerPxX, centerPxY, circleRadius, COLOR_PILL_DARK, 64);
        }

        double playerX = 0.0;
        double playerY = 64.0;
        double playerZ = 0.0;
        float playerYaw = 0.0f;
        ClientWorld world = client != null ? client.world : null;

        if (client != null && client.player != null) {
            playerX = client.player.getX();
            playerY = client.player.getY();
            playerZ = client.player.getZ();
            playerYaw = client.player.getYaw();
        }

        float zoom = GtsConfig.clamp(mapCfg.minimapZoom, 0.5f, 4.0f);

        // En mode rotatif : quand le joueur regarde au Nord (yaw = 180 / -180), rotation = 0
        float mapRotationDeg = mapCfg.minimapRotateWithPlayer ? (180.0f - playerYaw) : 0.0f;
        double mapRotRad = Math.toRadians(mapRotationDeg);

        int clipX1 = Math.round(screenX + VIEW_X * hudScale);
        int clipY1 = Math.round(screenY + VIEW_Y * hudScale);
        int clipX2 = Math.round(screenX + (VIEW_X + VIEW_SIZE) * hudScale);
        int clipY2 = Math.round(screenY + (VIEW_Y + VIEW_SIZE) * hudScale);

        context.draw();
        context.enableScissor(clipX1, clipY1, clipX2, clipY2);

        // 1. Fond terrain (Surface / Nuit / Grottes / Biomes)
        if (world != null) {
            MapViewMode mode = WorldMapStore.getEffectiveMinimapMode(client);

            context.getMatrices().push();
            context.getMatrices().translate(centerPxX, centerPxY, 0.0f);
            if (mapRotationDeg != 0.0f) {
                context.getMatrices().multiply(RotationAxis.POSITIVE_Z.rotationDegrees(mapRotationDeg));
            }
            context.getMatrices().translate(-centerPxX, -centerPxY, 0.0f);

            renderMapTiles(context, client, mode, playerX, playerZ, centerPxX, centerPxY, VIEW_SIZE, VIEW_SIZE, zoom, circle, circleRadius);

            if (mapCfg.showChunkGrid) {
                renderChunkGrid(context, playerX, playerZ, centerPxX, centerPxY, VIEW_SIZE, zoom, circle, circleRadius);
            }

            context.getMatrices().pop();
        }

        // 2. Anneau doré circulaire GTS (en mode rond)
        if (circle) {
            context.draw();
            drawCircleRing(context, centerPxX, centerPxY, circleRadius - 1.2f, circleRadius + 1.0f, COLOR_GOLD, 64);
        }

        // 3. Entités radar (Pokémon / Joueurs / Mobs) en 3 passes groupées
        if (world != null && client != null && client.player != null) {
            List<RadarEntity> entities = MapEntityRadar.getEntities(client, mapCfg);
            float maxDotR = circle ? (circleRadius - 7.0f) : (VIEW_SIZE / 2.0f - 6.0f);
            float pulse = 0.65f + 0.35f * (float) Math.sin((System.currentTimeMillis() % 1200L) / 1200.0 * Math.PI * 2.0);
            int haloAlpha = 145 + Math.round(90.0f * pulse);
            int shinyHaloAlpha = 155 + Math.round(85.0f * pulse);
            double cosRot = Math.cos(mapRotRad);
            double sinRot = Math.sin(mapRotRad);

            VIS_ENTITIES.clear();
            int visCount = 0;
            boolean anyPokemonBackdrop = false;

            for (RadarEntity ent : entities) {
                double dx = (ent.x() - playerX) * zoom;
                double dz = (ent.z() - playerZ) * zoom;

                double rx = dx * cosRot - dz * sinRot;
                double ry = dx * sinRot + dz * cosRot;

                if (circle) {
                    if (rx * rx + ry * ry > maxDotR * maxDotR) continue;
                } else {
                    if (Math.abs(rx) > maxDotR || Math.abs(ry) > maxDotR) continue;
                }

                if (visCount >= VIS_EX.length) {
                    int newLen = VIS_EX.length * 2;
                    VIS_EX = Arrays.copyOf(VIS_EX, newLen);
                    VIS_EY = Arrays.copyOf(VIS_EY, newLen);
                }
                VIS_EX[visCount] = (float) (centerPxX + rx);
                VIS_EY[visCount] = (float) (centerPxY + ry);
                VIS_ENTITIES.add(ent);
                if (isPokemonWithIcon(ent)) {
                    anyPokemonBackdrop = true;
                }
                visCount++;
            }

            // Passe 1 : tous les halos et fonds circulaires des Pokémon en un seul draw call
            if (anyPokemonBackdrop) {
                context.draw();
                RenderSystem.enableBlend();
                RenderSystem.defaultBlendFunc();
                RenderSystem.disableCull();
                RenderSystem.setShader(GameRenderer::getPositionColorProgram);
                Matrix4f mat = context.getMatrices().peek().getPositionMatrix();
                BufferBuilder bgBuf = Tessellator.getInstance().begin(VertexFormat.DrawMode.TRIANGLES, VertexFormats.POSITION_COLOR);

                for (int i = 0; i < visCount; i++) {
                    RadarEntity ent = VIS_ENTITIES.get(i);
                    if (!isPokemonWithIcon(ent)) continue;
                    float ex = VIS_EX[i];
                    float ey = VIS_EY[i];
                    if (ent.kind() == EntityKind.POKEMON_SHINY || ent.kind() == EntityKind.POKEMON_SHINY_LEGENDARY) {
                        appendFilledCircle(bgBuf, mat, ex, ey, 9.5f, (shinyHaloAlpha << 24) | 0xFFE74B, 24);
                        appendFilledCircle(bgBuf, mat, ex, ey, 7.6f, 0xCC1F1604, 24);
                        appendCircleRingAsTriangles(bgBuf, mat, ex, ey, 7.2f, 8.6f, 0xFFFFE74B, 24);
                        if (ent.kind() == EntityKind.POKEMON_SHINY_LEGENDARY) {
                            appendCircleRingAsTriangles(bgBuf, mat, ex, ey, 8.6f, 9.6f, 0xFFC084FC, 24);
                        }
                    } else if (ent.kind() == EntityKind.POKEMON_LEGENDARY) {
                        appendFilledCircle(bgBuf, mat, ex, ey, 8.8f, (haloAlpha << 24) | 0xC084FC, 24);
                        appendFilledCircle(bgBuf, mat, ex, ey, 7.2f, 0xCC18082C, 24);
                        appendCircleRingAsTriangles(bgBuf, mat, ex, ey, 7.0f, 8.2f, 0xFFC084FC, 24);
                    } else if (ent.wishlisted()) {
                        appendFilledCircle(bgBuf, mat, ex, ey, 8.2f, (haloAlpha << 24) | 0xF472B6, 24);
                        appendFilledCircle(bgBuf, mat, ex, ey, 6.9f, 0xCC330A22, 24);
                        appendCircleRingAsTriangles(bgBuf, mat, ex, ey, 6.5f, 7.6f, 0xFFF472B6, 24);
                    } else if (ent.huntTarget()) {
                        appendFilledCircle(bgBuf, mat, ex, ey, 6.8f, 0xBB2C1204, 24);
                        appendCircleRingAsTriangles(bgBuf, mat, ex, ey, 6.3f, 7.2f, 0xFFFB923C, 24);
                    } else if (mapCfg.highlightUncaughtPokedex && ent.uncaught()) {
                        appendFilledCircle(bgBuf, mat, ex, ey, 6.8f, 0xBB062B38, 24);
                        appendCircleRingAsTriangles(bgBuf, mat, ex, ey, 6.3f, 7.2f, 0xFF22D3EE, 24);
                    } else if (mapCfg.highlightLivingDex && ent.livingDexMissing()) {
                        appendFilledCircle(bgBuf, mat, ex, ey, 6.8f, 0xBB052E16, 24);
                        appendCircleRingAsTriangles(bgBuf, mat, ex, ey, 6.3f, 7.2f, 0xFF22C55E, 24);
                    } else {
                        appendFilledCircle(bgBuf, mat, ex, ey, 6.2f, 0x99061326, 24);
                        appendCircleRingAsTriangles(bgBuf, mat, ex, ey, 5.7f, 6.5f, 0xAA64748B, 24);
                    }
                }
                BuiltBuffer builtBg = bgBuf.endNullable();
                if (builtBg != null) {
                    BufferRenderer.drawWithGlobalProgram(builtBg);
                }
                RenderSystem.enableCull();
            }

            // Passe 2 : sprites Pokémon, têtes des joueurs et points de mobs
            for (int i = 0; i < visCount; i++) {
                RadarEntity ent = VIS_ENTITIES.get(i);
                float ex = VIS_EX[i];
                float ey = VIS_EY[i];
                if (isPokemonWithIcon(ent)) {
                    float scale;
                    if (ent.kind() == EntityKind.POKEMON_SHINY || ent.kind() == EntityKind.POKEMON_SHINY_LEGENDARY) {
                        scale = 1.05f;
                    } else if (ent.kind() == EntityKind.POKEMON_LEGENDARY) {
                        scale = 1.0f;
                    } else if (ent.wishlisted()) {
                        scale = 0.98f;
                    } else {
                        scale = 0.85f;
                    }
                    float off = 8.0f * scale;
                    context.getMatrices().push();
                    context.getMatrices().translate(ex - off, ey - off, 0.0f);
                    context.getMatrices().scale(scale, scale, 1.0f);
                    context.drawItem(ent.pokemonIcon(), 0, 0);
                    context.getMatrices().pop();
                } else if (ent.kind() == EntityKind.PLAYER) {
                    drawPlayerHeadMarker(context, ent.skinTexture(), ex, ey, 10, 0xFF38BDF8, false, 0.0f);
                } else {
                    int ix = Math.round(ex);
                    int iy = Math.round(ey);
                    int r = (ent.kind() == EntityKind.POKEMON_SHINY || ent.kind() == EntityKind.POKEMON_SHINY_LEGENDARY || ent.kind() == EntityKind.POKEMON_LEGENDARY) ? 3 : 1;
                    context.fill(ix - r - 1, iy - r - 1, ix + r + 1, iy + r + 1, 0xCC061326);
                    context.fill(ix - r, iy - r, ix + r, iy + r, ent.color());
                }
            }
            context.draw();

            // Passe 3 : badges ✦ / ★ / ! / + sur les Pokémon
            for (int i = 0; i < visCount; i++) {
                RadarEntity ent = VIS_ENTITIES.get(i);
                if (!isPokemonWithIcon(ent)) continue;
                float ex = VIS_EX[i];
                float ey = VIS_EY[i];
                if (ent.kind() == EntityKind.POKEMON_SHINY || ent.kind() == EntityKind.POKEMON_SHINY_LEGENDARY) {
                    drawScaledText(context, tr, "✦", ex + 4.5f, ey - 8.5f, 0.65f, 0xFFFFE74B, true);
                } else if (ent.kind() == EntityKind.POKEMON_LEGENDARY) {
                    drawScaledText(context, tr, "★", ex + 4.2f, ey - 8.0f, 0.60f, 0xFFC084FC, true);
                } else if (ent.wishlisted()) {
                    drawScaledText(context, tr, "♥", ex + 4.0f, ey - 8.0f, 0.65f, 0xFFF472B6, true);
                } else if (ent.huntTarget()) {
                    drawScaledText(context, tr, "!", ex + 4.2f, ey - 8.0f, 0.65f, 0xFFFB923C, true);
                } else if (mapCfg.highlightUncaughtPokedex && ent.uncaught()) {
                    drawScaledText(context, tr, "+", ex + 3.8f, ey - 7.8f, 0.65f, 0xFF22D3EE, true);
                } else if (mapCfg.highlightLivingDex && ent.livingDexMissing()) {
                    drawScaledText(context, tr, "+", ex + 3.8f, ey - 7.8f, 0.65f, 0xFF22C55E, true);
                }
            }
            VIS_ENTITIES.clear();
        }

        // 3b. Cristaux d'Antre de Raid (tous tiers + flèches T6/T7 hors cadre)
        if (world != null && client != null && client.player != null && mapCfg.showRaidCrystals) {
            List<RaidCrystalMarker> raids = MapRaidCrystalTracker.getRaidCrystals(client);
            float maxCrystalR = circle ? (circleRadius - 4.0f) : (VIEW_SIZE / 2.0f - 4.0f);
            double cosRot = Math.cos(mapRotRad);
            double sinRot = Math.sin(mapRotRad);
            for (RaidCrystalMarker rc : raids) {
                double dx = (rc.x() + 0.5 - playerX) * zoom;
                double dz = (rc.z() + 0.5 - playerZ) * zoom;

                double rx = dx * cosRot - dz * sinRot;
                double ry = dx * sinRot + dz * cosRot;

                boolean outOfRange = false;
                if (circle) {
                    double len = Math.sqrt(rx * rx + ry * ry);
                    if (len > maxCrystalR) {
                        rx = (rx / len) * maxCrystalR;
                        ry = (ry / len) * maxCrystalR;
                        outOfRange = true;
                    }
                } else {
                    double scaleX = Math.abs(rx) > maxCrystalR ? (maxCrystalR / Math.abs(rx)) : 1.0;
                    double scaleY = Math.abs(ry) > maxCrystalR ? (maxCrystalR / Math.abs(ry)) : 1.0;
                    double s = Math.min(scaleX, scaleY);
                    if (s < 1.0) {
                        rx *= s;
                        ry *= s;
                        outOfRange = true;
                    }
                }

                float cxPos = (float) (centerPxX + rx);
                float cyPos = (float) (centerPxY + ry);
                int borderCol = rc.active() ? rc.tierColor() : 0xFF94A3B8;

                if (outOfRange) {
                    if (rc.tier() >= 6 && rc.active() && !rc.atMaxClears()) {
                        float ang = (float) Math.atan2(ry, rx);
                        context.draw();
                        drawRotatedArrow(context, cxPos, cyPos, ang + (float) (Math.PI / 2.0), 4.2f, borderCol);
                    }
                    continue;
                }

                int fillCol = rc.active() ? rc.typeColor() : 0xFF475569;
                context.draw();
                drawCrystalDiamond(context, cxPos, cyPos, rc.tier() >= 5 ? 5.2f : 4.4f, fillCol, borderCol);

                int icx = Math.round(cxPos);
                int icy = Math.round(cyPos);
                int bw = Math.round(tr.getWidth(rc.tierLabel()) * 0.58f);
                context.fill(icx - bw / 2 - 1, icy + 4, icx + bw / 2 + 2, icy + 11, 0xDD061326);
                drawScaledText(context, tr, rc.tierLabel(), cxPos - bw / 2.0f, icy + 5.0f, 0.58f, borderCol, true);
            }
        }

        // 4. Waypoints (dans la minimap ou flèche collée au bord si hors champ)
        if (mapCfg.showWaypoints) {
            List<Waypoint> wps = WaypointManager.getForCurrentDimension();
            float maxR = circle ? (circleRadius - 4.0f) : (VIEW_SIZE / 2.0f - 5.0f);

            for (Waypoint wp : wps) {
                if (!wp.enabled) continue;
                double dx = (wp.x + 0.5 - playerX) * zoom;
                double dz = (wp.z + 0.5 - playerZ) * zoom;

                double rx = dx * Math.cos(mapRotRad) - dz * Math.sin(mapRotRad);
                double ry = dx * Math.sin(mapRotRad) + dz * Math.cos(mapRotRad);

                boolean clamped = false;
                if (circle) {
                    double len = Math.sqrt(rx * rx + ry * ry);
                    if (len > maxR) {
                        rx = (rx / len) * maxR;
                        ry = (ry / len) * maxR;
                        clamped = true;
                    }
                } else {
                    double scaleX = Math.abs(rx) > maxR ? (maxR / Math.abs(rx)) : 1.0;
                    double scaleY = Math.abs(ry) > maxR ? (maxR / Math.abs(ry)) : 1.0;
                    double s = Math.min(scaleX, scaleY);
                    if (s < 1.0) {
                        rx *= s;
                        ry *= s;
                        clamped = true;
                    }
                }

                float wx = (float) (centerPxX + rx);
                float wy = (float) (centerPxY + ry);
                int c = wp.argbColor();
                int iwx = Math.round(wx);
                int iwy = Math.round(wy);

                if (clamped) {
                    float ang = (float) Math.atan2(ry, rx);
                    drawRotatedArrow(context, wx, wy, ang + (float) (Math.PI / 2.0), 4.0f, c);
                } else {
                    context.fill(iwx - 3, iwy - 3, iwx + 3, iwy + 3, 0xDD061326);
                    context.fill(iwx - 2, iwy - 2, iwx + 2, iwy + 2, c);
                }
            }
        }

        // 5. Tête du skin du joueur + flèche directionnelle au centre
        float playerArrowAngleRad = mapCfg.minimapRotateWithPlayer
                ? 0.0f
                : (float) Math.toRadians(playerYaw - 180.0f);
        Identifier selfSkin = (client != null && client.player != null) ? client.player.getSkinTextures().texture() : null;
        drawPlayerHeadMarker(context, selfSkin, centerPxX, centerPxY, 10, 0xFFFFFFFF, true, playerArrowAngleRad);

        // 6. Points cardinaux (N en or, S/E/O discrets)
        drawCardinalMarkers(context, tr, centerPxX, centerPxY, circle ? (circleRadius - 6.0f) : (VIEW_SIZE / 2.0f - 6.0f), mapRotRad);

        context.draw();
        context.disableScissor();

        // 7. Bandeau inférieur GTS : Coordonnées + Direction + Biome + Raccourci [J]
        int footerY = VIEW_Y + VIEW_SIZE + 2;
        int footerH = PANEL_H - footerY - 3;
        if (circle) {
            drawGtsWindowPanel(context, canvasBridge, uiCanvas, 2, footerY - 2, PANEL_W - 4, footerH + 4, 6.0f);
        }
        drawGtsPill(context, canvasBridge, uiCanvas, 4, footerY, PANEL_W - 8, footerH, 5.0f, COLOR_PILL_BG, COLOR_PILL_BORDER);

        String dir = formatCardinalDirection(playerYaw);
        String coordsStr = Math.round(playerX) + ", " + Math.round(playerY) + ", " + Math.round(playerZ);
        drawScaledText(context, tr, coordsStr, 8, footerY + 3, 0.72f, COLOR_WHITE, true);

        int dirW = Math.round(tr.getWidth(dir) * 0.72f);
        drawScaledText(context, tr, dir, PANEL_W - 8 - dirW, footerY + 3, 0.72f, COLOR_GOLD, true);

        String biomeName = preview && world == null
                ? "Plaines"
                : MapColorSampler.getBiomeDisplayName(world, (int) Math.floor(playerX), (int) Math.floor(playerY), (int) Math.floor(playerZ));
        String keyHint = "[J]";
        int khW = Math.round(tr.getWidth(keyHint) * 0.65f);
        drawScaledText(context, tr, truncate(tr, biomeName, PANEL_W - 20 - khW), 8, footerY + 11.5f, 0.65f, COLOR_SUBTEXT, true);
        drawScaledText(context, tr, keyHint, PANEL_W - 8 - khW, footerY + 11.5f, 0.65f, COLOR_GOLD, true);
    }

    /**
     * Dessine les tuiles de carte dans le rectangle [VIEW_X, VIEW_Y, viewW, viewH] autour de (centerWorldX, centerWorldZ).
     */
    public static void renderMapTiles(
            DrawContext context,
            MinecraftClient client,
            MapViewMode mode,
            double centerWorldX,
            double centerWorldZ,
            float screenCenterX,
            float screenCenterY,
            int viewW,
            int viewH,
            float zoom
    ) {
        renderMapTiles(context, client, mode, centerWorldX, centerWorldZ, screenCenterX, screenCenterY, viewW, viewH, zoom, false, 0.0f);
    }

    public static void renderMapTiles(
            DrawContext context,
            MinecraftClient client,
            MapViewMode mode,
            double centerWorldX,
            double centerWorldZ,
            float screenCenterX,
            float screenCenterY,
            int viewW,
            int viewH,
            float zoom,
            boolean clipCircle,
            float circleRadius
    ) {
        if (client == null) return;

        if (mode == MapViewMode.CAVE) {
            Identifier caveTex = WorldMapStore.getCaveTexture(client);
            if (caveTex == null) return;
            float ox = WorldMapStore.getCaveOriginX();
            float oz = WorldMapStore.getCaveOriginZ();
            float sx1 = screenCenterX + (float) ((ox - centerWorldX) * zoom);
            float sy1 = screenCenterY + (float) ((oz - centerWorldZ) * zoom);
            float sx2 = sx1 + WorldMapStore.CAVE_SIZE * zoom;
            float sy2 = sy1 + WorldMapStore.CAVE_SIZE * zoom;
            if (clipCircle) {
                drawTexturedQuadClippedToCircle(context, caveTex, sx1, sy1, sx2, sy2, screenCenterX, screenCenterY, circleRadius, 1f, 1f, 1f, 1f);
            } else {
                drawTexturedQuad(context, caveTex, sx1, sy1, sx2, sy2, 0f, 0f, 1f, 1f, 1f, 1f, 1f, 1f);
            }
            return;
        }

        // Pour la minimap rotative, étend légèrement le rayon visible (sqrt(2)) pour couvrir les coins
        float halfSpanWorld = ((Math.max(viewW, viewH) * 0.78f) / zoom);
        int minRx = Math.floorDiv((int) Math.floor(centerWorldX - halfSpanWorld), WorldMapStore.REGION_SIZE);
        int maxRx = Math.floorDiv((int) Math.floor(centerWorldX + halfSpanWorld), WorldMapStore.REGION_SIZE);
        int minRz = Math.floorDiv((int) Math.floor(centerWorldZ - halfSpanWorld), WorldMapStore.REGION_SIZE);
        int maxRz = Math.floorDiv((int) Math.floor(centerWorldZ + halfSpanWorld), WorldMapStore.REGION_SIZE);

        float rTint = mode == MapViewMode.NIGHT ? 0.52f : 1.0f;
        float gTint = mode == MapViewMode.NIGHT ? 0.58f : 1.0f;
        float bTint = mode == MapViewMode.NIGHT ? 0.85f : 1.0f;

        for (int rz = minRz; rz <= maxRz; rz++) {
            for (int rx = minRx; rx <= maxRx; rx++) {
                RegionTile tile = WorldMapStore.getOrLoadRegion(rx, rz, true);
                if (tile == null) continue;

                Identifier texId = (mode == MapViewMode.BIOME)
                        ? tile.getBiomeTexture(client)
                        : tile.getSurfaceTexture(client);
                if (texId == null) continue;

                double worldX = rx * (double) WorldMapStore.REGION_SIZE;
                double worldZ = rz * (double) WorldMapStore.REGION_SIZE;
                float sx1 = screenCenterX + (float) ((worldX - centerWorldX) * zoom);
                float sy1 = screenCenterY + (float) ((worldZ - centerWorldZ) * zoom);
                float sx2 = sx1 + WorldMapStore.REGION_SIZE * zoom;
                float sy2 = sy1 + WorldMapStore.REGION_SIZE * zoom;

                if (clipCircle) {
                    drawTexturedQuadClippedToCircle(context, texId, sx1, sy1, sx2, sy2, screenCenterX, screenCenterY, circleRadius, rTint, gTint, bTint, 1f);
                } else {
                    drawTexturedQuad(context, texId, sx1, sy1, sx2, sy2, 0f, 0f, 1f, 1f, rTint, gTint, bTint, 1f);
                }
            }
        }
    }

    private static void renderChunkGrid(
            DrawContext context,
            double playerX,
            double playerZ,
            float cx,
            float cy,
            int viewSize,
            float zoom,
            boolean circle,
            float circleRadius
    ) {
        if (zoom < 0.75f) return;
        double halfWorld = (viewSize * 0.75) / zoom;
        int minChunkX = Math.floorDiv((int) Math.floor(playerX - halfWorld), 16);
        int maxChunkX = Math.floorDiv((int) Math.ceil(playerX + halfWorld), 16);
        int minChunkZ = Math.floorDiv((int) Math.floor(playerZ - halfWorld), 16);
        int maxChunkZ = Math.floorDiv((int) Math.ceil(playerZ + halfWorld), 16);

        float extent = viewSize;
        for (int chX = minChunkX; chX <= maxChunkX; chX++) {
            int lx = Math.round(cx + (float) (((chX * 16) - playerX) * zoom));
            if (circle) {
                float dx = lx - cx;
                if (Math.abs(dx) >= circleRadius) continue;
                float span = (float) Math.sqrt(circleRadius * circleRadius - dx * dx);
                context.fill(lx, Math.round(cy - span), lx + 1, Math.round(cy + span), 0x33FFFFFF);
            } else {
                context.fill(lx, Math.round(cy - extent), lx + 1, Math.round(cy + extent), 0x33FFFFFF);
            }
        }
        for (int chZ = minChunkZ; chZ <= maxChunkZ; chZ++) {
            int ly = Math.round(cy + (float) (((chZ * 16) - playerZ) * zoom));
            if (circle) {
                float dy = ly - cy;
                if (Math.abs(dy) >= circleRadius) continue;
                float span = (float) Math.sqrt(circleRadius * circleRadius - dy * dy);
                context.fill(Math.round(cx - span), ly, Math.round(cx + span), ly + 1, 0x33FFFFFF);
            } else {
                context.fill(Math.round(cx - extent), ly, Math.round(cx + extent), ly + 1, 0x33FFFFFF);
            }
        }
        context.draw();
    }

    public static void drawTexturedQuad(
            DrawContext context,
            Identifier texId,
            float x1, float y1,
            float x2, float y2,
            float u1, float v1,
            float u2, float v2,
            float r, float g, float b, float a
    ) {
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        RenderSystem.setShaderTexture(0, texId);
        RenderSystem.setShader(GameRenderer::getPositionTexProgram);
        RenderSystem.setShaderColor(r, g, b, a);

        Matrix4f mat = context.getMatrices().peek().getPositionMatrix();
        BufferBuilder buf = Tessellator.getInstance().begin(VertexFormat.DrawMode.QUADS, VertexFormats.POSITION_TEXTURE);
        buf.vertex(mat, x1, y2, 0.0f).texture(u1, v2);
        buf.vertex(mat, x2, y2, 0.0f).texture(u2, v2);
        buf.vertex(mat, x2, y1, 0.0f).texture(u2, v1);
        buf.vertex(mat, x1, y1, 0.0f).texture(u1, v1);

        BuiltBuffer built = buf.endNullable();
        if (built != null) {
            BufferRenderer.drawWithGlobalProgram(built);
        }
        RenderSystem.setShaderColor(1.0f, 1.0f, 1.0f, 1.0f);
    }

    private static boolean isPokemonWithIcon(RadarEntity ent) {
        EntityKind k = ent.kind();
        return (k == EntityKind.POKEMON_NORMAL
                || k == EntityKind.POKEMON_SHINY
                || k == EntityKind.POKEMON_LEGENDARY
                || k == EntityKind.POKEMON_SHINY_LEGENDARY)
                && ent.pokemonIcon() != null && !ent.pokemonIcon().isEmpty();
    }

    public static void appendFilledCircle(BufferBuilder buf, Matrix4f mat, float cx, float cy, float radius, int argbColor, int segments) {
        int a = (argbColor >>> 24) & 0xFF;
        int r = (argbColor >> 16) & 0xFF;
        int g = (argbColor >> 8) & 0xFF;
        int b = argbColor & 0xFF;

        float[] cosTbl = getCosTable(segments);
        float[] sinTbl = getSinTable(segments);
        for (int i = 0; i < segments; i++) {
            float c1 = cosTbl != null ? cosTbl[i] : (float) Math.cos((Math.PI * 2.0 * i) / segments);
            float s1 = sinTbl != null ? sinTbl[i] : (float) Math.sin((Math.PI * 2.0 * i) / segments);
            float c2 = cosTbl != null ? cosTbl[i + 1] : (float) Math.cos((Math.PI * 2.0 * (i + 1)) / segments);
            float s2 = sinTbl != null ? sinTbl[i + 1] : (float) Math.sin((Math.PI * 2.0 * (i + 1)) / segments);
            buf.vertex(mat, cx, cy, 0.0f).color(r, g, b, a);
            buf.vertex(mat, cx + c1 * radius, cy + s1 * radius, 0.0f).color(r, g, b, a);
            buf.vertex(mat, cx + c2 * radius, cy + s2 * radius, 0.0f).color(r, g, b, a);
        }
    }

    public static void appendCircleRingAsTriangles(BufferBuilder buf, Matrix4f mat, float cx, float cy, float innerRadius, float outerRadius, int argbColor, int segments) {
        int a = (argbColor >>> 24) & 0xFF;
        int r = (argbColor >> 16) & 0xFF;
        int g = (argbColor >> 8) & 0xFF;
        int b = argbColor & 0xFF;

        float[] cosTbl = getCosTable(segments);
        float[] sinTbl = getSinTable(segments);
        for (int i = 0; i < segments; i++) {
            float c1 = cosTbl != null ? cosTbl[i] : (float) Math.cos((Math.PI * 2.0 * i) / segments);
            float s1 = sinTbl != null ? sinTbl[i] : (float) Math.sin((Math.PI * 2.0 * i) / segments);
            float c2 = cosTbl != null ? cosTbl[i + 1] : (float) Math.cos((Math.PI * 2.0 * (i + 1)) / segments);
            float s2 = sinTbl != null ? sinTbl[i + 1] : (float) Math.sin((Math.PI * 2.0 * (i + 1)) / segments);

            float ix1 = cx + c1 * innerRadius;
            float iy1 = cy + s1 * innerRadius;
            float ox1 = cx + c1 * outerRadius;
            float oy1 = cy + s1 * outerRadius;
            float ix2 = cx + c2 * innerRadius;
            float iy2 = cy + s2 * innerRadius;
            float ox2 = cx + c2 * outerRadius;
            float oy2 = cy + s2 * outerRadius;

            buf.vertex(mat, ix1, iy1, 0.0f).color(r, g, b, a);
            buf.vertex(mat, ox1, oy1, 0.0f).color(r, g, b, a);
            buf.vertex(mat, ix2, iy2, 0.0f).color(r, g, b, a);

            buf.vertex(mat, ix2, iy2, 0.0f).color(r, g, b, a);
            buf.vertex(mat, ox1, oy1, 0.0f).color(r, g, b, a);
            buf.vertex(mat, ox2, oy2, 0.0f).color(r, g, b, a);
        }
    }

    public static void drawFilledCircle(DrawContext context, float cx, float cy, float radius, int argbColor, int segments) {
        if (radius <= 0.1f || segments < 6) return;
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        RenderSystem.disableCull();
        RenderSystem.setShader(GameRenderer::getPositionColorProgram);
        Matrix4f mat = context.getMatrices().peek().getPositionMatrix();

        BufferBuilder buf = Tessellator.getInstance().begin(VertexFormat.DrawMode.TRIANGLES, VertexFormats.POSITION_COLOR);
        appendFilledCircle(buf, mat, cx, cy, radius, argbColor, segments);
        BuiltBuffer built = buf.endNullable();
        if (built != null) {
            BufferRenderer.drawWithGlobalProgram(built);
        }
        RenderSystem.enableCull();
    }

    public static void drawCircleRing(DrawContext context, float cx, float cy, float innerRadius, float outerRadius, int argbColor, int segments) {
        if (outerRadius <= innerRadius || segments < 6) return;
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        RenderSystem.disableCull();
        RenderSystem.setShader(GameRenderer::getPositionColorProgram);
        Matrix4f mat = context.getMatrices().peek().getPositionMatrix();

        int a = (argbColor >>> 24) & 0xFF;
        int r = (argbColor >> 16) & 0xFF;
        int g = (argbColor >> 8) & 0xFF;
        int b = argbColor & 0xFF;

        float[] cosTbl = getCosTable(segments);
        float[] sinTbl = getSinTable(segments);
        BufferBuilder buf = Tessellator.getInstance().begin(VertexFormat.DrawMode.TRIANGLE_STRIP, VertexFormats.POSITION_COLOR);
        for (int i = 0; i <= segments; i++) {
            float cos = cosTbl != null ? cosTbl[i] : (float) Math.cos((Math.PI * 2.0 * i) / segments);
            float sin = sinTbl != null ? sinTbl[i] : (float) Math.sin((Math.PI * 2.0 * i) / segments);
            buf.vertex(mat, cx + cos * innerRadius, cy + sin * innerRadius, 0.0f).color(r, g, b, a);
            buf.vertex(mat, cx + cos * outerRadius, cy + sin * outerRadius, 0.0f).color(r, g, b, a);
        }
        BuiltBuffer built = buf.endNullable();
        if (built != null) {
            BufferRenderer.drawWithGlobalProgram(built);
        }
        RenderSystem.enableCull();
    }

    public static void drawTexturedQuadClippedToCircle(
            DrawContext context,
            Identifier texId,
            float x1, float y1,
            float x2, float y2,
            float cx, float cy,
            float radius,
            float r, float g, float b, float a
    ) {
        if (x2 <= x1 || y2 <= y1 || radius <= 0.5f) return;
        if (x2 < cx - radius || x1 > cx + radius || y2 < cy - radius || y1 > cy + radius) return;

        final int segs = 48;
        int count = segs;
        for (int i = 0; i < segs; i++) {
            CLIP_X_A[i] = cx + CIRCLE_COS_48[i] * radius;
            CLIP_Y_A[i] = cy + CIRCLE_SIN_48[i] * radius;
        }

        count = clipHalfPlaneArray(CLIP_X_A, CLIP_Y_A, count, CLIP_X_B, CLIP_Y_B, 0, x1);
        count = clipHalfPlaneArray(CLIP_X_B, CLIP_Y_B, count, CLIP_X_A, CLIP_Y_A, 1, x2);
        count = clipHalfPlaneArray(CLIP_X_A, CLIP_Y_A, count, CLIP_X_B, CLIP_Y_B, 2, y1);
        count = clipHalfPlaneArray(CLIP_X_B, CLIP_Y_B, count, CLIP_X_A, CLIP_Y_A, 3, y2);
        if (count < 3) return;

        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        RenderSystem.disableCull();
        RenderSystem.setShaderTexture(0, texId);
        RenderSystem.setShader(GameRenderer::getPositionTexProgram);
        RenderSystem.setShaderColor(r, g, b, a);

        Matrix4f mat = context.getMatrices().peek().getPositionMatrix();
        BufferBuilder buf = Tessellator.getInstance().begin(VertexFormat.DrawMode.TRIANGLES, VertexFormats.POSITION_TEXTURE);

        float invW = 1.0f / (x2 - x1);
        float invH = 1.0f / (y2 - y1);
        float x0 = CLIP_X_A[0];
        float y0 = CLIP_Y_A[0];
        float u0 = (x0 - x1) * invW;
        float v0 = (y0 - y1) * invH;

        for (int i = 1; i < count - 1; i++) {
            float px1 = CLIP_X_A[i];
            float py1 = CLIP_Y_A[i];
            float px2 = CLIP_X_A[i + 1];
            float py2 = CLIP_Y_A[i + 1];
            buf.vertex(mat, x0, y0, 0.0f).texture(u0, v0);
            buf.vertex(mat, px1, py1, 0.0f).texture((px1 - x1) * invW, (py1 - y1) * invH);
            buf.vertex(mat, px2, py2, 0.0f).texture((px2 - x1) * invW, (py2 - y1) * invH);
        }

        BuiltBuffer built = buf.endNullable();
        if (built != null) {
            BufferRenderer.drawWithGlobalProgram(built);
        }
        RenderSystem.setShaderColor(1.0f, 1.0f, 1.0f, 1.0f);
        RenderSystem.enableCull();
    }

    private static int clipHalfPlaneArray(
            float[] inX, float[] inY, int inCount,
            float[] outX, float[] outY,
            int side, float bound
    ) {
        if (inCount <= 0) return 0;
        int outCount = 0;
        for (int i = 0; i < inCount; i++) {
            int next = (i + 1 == inCount) ? 0 : (i + 1);
            float ax = inX[i];
            float ay = inY[i];
            float bx = inX[next];
            float by = inY[next];
            boolean aIn = isInside(ax, ay, side, bound);
            boolean bIn = isInside(bx, by, side, bound);

            if (aIn && bIn) {
                if (outCount < outX.length) {
                    outX[outCount] = bx;
                    outY[outCount] = by;
                    outCount++;
                }
            } else if (aIn) {
                if (outCount < outX.length) {
                    writeIntersection(ax, ay, bx, by, side, bound, outX, outY, outCount);
                    outCount++;
                }
            } else if (bIn) {
                if (outCount < outX.length) {
                    writeIntersection(ax, ay, bx, by, side, bound, outX, outY, outCount);
                    outCount++;
                }
                if (outCount < outX.length) {
                    outX[outCount] = bx;
                    outY[outCount] = by;
                    outCount++;
                }
            }
        }
        return outCount;
    }

    private static boolean isInside(float x, float y, int side, float bound) {
        return switch (side) {
            case 0 -> x >= bound;
            case 1 -> x <= bound;
            case 2 -> y >= bound;
            default -> y <= bound;
        };
    }

    private static void writeIntersection(
            float ax, float ay, float bx, float by,
            int side, float bound,
            float[] outX, float[] outY, int outIdx
    ) {
        if (side == 0 || side == 1) {
            float dx = bx - ax;
            float t = Math.abs(dx) < 1e-6f ? 0.0f : (bound - ax) / dx;
            outX[outIdx] = bound;
            outY[outIdx] = ay + t * (by - ay);
        } else {
            float dy = by - ay;
            float t = Math.abs(dy) < 1e-6f ? 0.0f : (bound - ay) / dy;
            outX[outIdx] = ax + t * (bx - ax);
            outY[outIdx] = bound;
        }
    }

    public static void drawPlayerHeadMarker(
            DrawContext context,
            Identifier skinTex,
            float cx,
            float cy,
            int size,
            int borderArgb,
            boolean drawDirectionArrow,
            float arrowAngleRad
    ) {
        int hx = Math.round(cx - size / 2.0f);
        int hy = Math.round(cy - size / 2.0f);
        context.fill(hx - 2, hy - 2, hx + size + 2, hy + size + 2, 0xDD061326);
        drawRectBorder(context, hx - 1, hy - 1, size + 2, size + 2, borderArgb);
        if (skinTex != null) {
            PlayerSkinDrawer.draw(context, skinTex, hx, hy, size);
        } else {
            context.fill(hx, hy, hx + size, hy + size, borderArgb);
        }
        if (drawDirectionArrow) {
            context.draw();
            float dist = size * 0.65f + 3.0f;
            float tipX = cx + (float) Math.sin(arrowAngleRad) * dist;
            float tipY = cy - (float) Math.cos(arrowAngleRad) * dist;
            drawRotatedArrow(context, tipX, tipY, arrowAngleRad, 3.6f, borderArgb);
        }
    }

    /**
     * Dessine une flèche directionnelle pointant vers le haut puis tournée de angleRad.
     */
    public static void drawRotatedArrow(
            DrawContext context,
            float cx,
            float cy,
            float angleRad,
            float size,
            int argbColor
    ) {
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        RenderSystem.disableCull();
        RenderSystem.setShader(GameRenderer::getPositionColorProgram);

        float cos = (float) Math.cos(angleRad);
        float sin = (float) Math.sin(angleRad);

        // Pointe avant (0, -size), aile droite, encoche arrière, aile gauche
        float[] px = {0.0f, size * 0.72f, 0.0f, -size * 0.72f};
        float[] py = {-size, size * 0.75f, size * 0.28f, size * 0.75f};

        Matrix4f mat = context.getMatrices().peek().getPositionMatrix();

        // Contour sombre léger
        BufferBuilder outline = Tessellator.getInstance().begin(VertexFormat.DrawMode.QUADS, VertexFormats.POSITION_COLOR);
        float os = 1.25f;
        for (int i = 0; i < 4; i++) {
            float rx = (px[i] * os) * cos - (py[i] * os) * sin;
            float ry = (px[i] * os) * sin + (py[i] * os) * cos;
            outline.vertex(mat, cx + rx, cy + ry, 0.0f).color(10, 22, 42, 220);
        }
        BuiltBuffer ob = outline.endNullable();
        if (ob != null) BufferRenderer.drawWithGlobalProgram(ob);

        // Corps coloré
        int a = (argbColor >>> 24) & 0xFF;
        int r = (argbColor >> 16) & 0xFF;
        int g = (argbColor >> 8) & 0xFF;
        int b = argbColor & 0xFF;

        BufferBuilder fill = Tessellator.getInstance().begin(VertexFormat.DrawMode.QUADS, VertexFormats.POSITION_COLOR);
        for (int i = 0; i < 4; i++) {
            float rx = px[i] * cos - py[i] * sin;
            float ry = px[i] * sin + py[i] * cos;
            fill.vertex(mat, cx + rx, cy + ry, 0.0f).color(r, g, b, a);
        }
        BuiltBuffer fb = fill.endNullable();
        if (fb != null) BufferRenderer.drawWithGlobalProgram(fb);
        RenderSystem.enableCull();
    }

    /**
     * Dessine un cristal en losange (ombre foncée, bordure couleur Tier, cœur couleur Type + reflet).
     */
    public static void drawCrystalDiamond(
            DrawContext context,
            float cx,
            float cy,
            float radius,
            int fillArgb,
            int borderArgb
    ) {
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        RenderSystem.disableCull();
        RenderSystem.setShader(GameRenderer::getPositionColorProgram);
        Matrix4f mat = context.getMatrices().peek().getPositionMatrix();

        drawDiamondQuad(mat, cx, cy, radius + 1.3f, 0xE6061326);
        drawDiamondQuad(mat, cx, cy, radius + 0.5f, borderArgb);
        drawDiamondQuad(mat, cx, cy, radius * 0.68f, fillArgb);
        drawDiamondQuad(mat, cx - radius * 0.14f, cy - radius * 0.18f, radius * 0.24f, 0xEEFFFFFF);
        RenderSystem.enableCull();
    }

    private static void drawDiamondQuad(Matrix4f mat, float cx, float cy, float r, int argb) {
        int a = (argb >>> 24) & 0xFF;
        int cr = (argb >> 16) & 0xFF;
        int cg = (argb >> 8) & 0xFF;
        int cb = argb & 0xFF;

        BufferBuilder buf = Tessellator.getInstance().begin(VertexFormat.DrawMode.QUADS, VertexFormats.POSITION_COLOR);
        buf.vertex(mat, cx, cy - r, 0.0f).color(cr, cg, cb, a);
        buf.vertex(mat, cx - r, cy, 0.0f).color(cr, cg, cb, a);
        buf.vertex(mat, cx, cy + r, 0.0f).color(cr, cg, cb, a);
        buf.vertex(mat, cx + r, cy, 0.0f).color(cr, cg, cb, a);
        BuiltBuffer built = buf.endNullable();
        if (built != null) {
            BufferRenderer.drawWithGlobalProgram(built);
        }
    }

    private static void drawCardinalMarkers(
            DrawContext context,
            TextRenderer tr,
            float cx,
            float cy,
            float r,
            double mapRotRad
    ) {
        String[] dirs = {"N", "E", "S", "O"};
        double[] baseAngles = {-Math.PI / 2.0, 0.0, Math.PI / 2.0, Math.PI};
        for (int i = 0; i < 4; i++) {
            double ang = baseAngles[i] + mapRotRad;
            float tx = cx + (float) (Math.cos(ang) * r) - 2.0f;
            float ty = cy + (float) (Math.sin(ang) * r) - 2.5f;
            int col = (i == 0) ? COLOR_GOLD : COLOR_SUBTEXT;
            drawScaledText(context, tr, dirs[i], tx, ty, 0.65f, col, true);
        }
    }

    public static String formatCardinalDirection(float yawDeg) {
        float norm = ((yawDeg % 360.0f) + 360.0f) % 360.0f;
        // En Minecraft : 0 = Sud, 90 = Ouest, 180 = Nord, 270 = Est
        if (norm >= 337.5f || norm < 22.5f) return "S";
        if (norm < 67.5f) return "SO";
        if (norm < 112.5f) return "O";
        if (norm < 157.5f) return "NO";
        if (norm < 202.5f) return "N";
        if (norm < 247.5f) return "NE";
        if (norm < 292.5f) return "E";
        return "SE";
    }
}
