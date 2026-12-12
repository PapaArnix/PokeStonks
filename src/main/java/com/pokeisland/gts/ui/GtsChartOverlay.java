package com.pokeisland.gts.ui;

import com.pokeisland.gts.data.GtsListing;
import com.pokeisland.gts.data.PriceHistoryRepository.PricePoint;
import com.pokeisland.gts.data.PriceHistoryRepository.PriceStats;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.render.RenderLayer;
import net.minecraft.client.render.VertexConsumer;
import net.minecraft.client.util.math.MatrixStack;
import org.joml.Matrix4f;

import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

/**
 * Panneau graphique natif qui s'affiche à la place de la colonne des filtres
 * (gts_panneau_filtres : x=23, y=78, w=176, h=384 dans la fenêtre GTS 880x500)
 * uniquement lorsqu'une offre est survolée dans la grille centrale du GTS.
 *
 * Utilise le moteur de rendu vectoriel natif de PokeIsland-HUD (UiCanvas + StylePainter + police Fredoka)
 * lorsqu'il est disponible pour s'intégrer au pixel près au nouveau design GTS (coins arrondis,
 * dégradés #6AB3F2->#4A9ADF / #2E84E0->#1F72C9, capsules #0D4A90 à bordure #3D83C2),
 * avec fallback automatique sur DrawContext / TextRenderer.
 */
public class GtsChartOverlay {

    // Palette officielle PokeIsland GTS (extraite de assets/pokeisland_hud/styles/gts.json)
    private static final int COLOR_OUTER_TOP = 0xFF6AB3F2;
    private static final int COLOR_OUTER_BOTTOM = 0xFF4A9ADF;
    private static final int COLOR_INNER_TOP = 0xFF2E84E0;
    private static final int COLOR_INNER_BOTTOM = 0xFF1F72C9;

    // Charte graphique de la zone de courbe & capsules
    private static final int COLOR_CARD_BG_FALLBACK = 0xFA173F73;
    private static final int COLOR_CARD_BORDER_FALLBACK = 0xFF4B91E2;
    private static final int COLOR_CHART_BG = 0xFF0A3E7A;
    private static final int COLOR_CHART_BG_BOTTOM = 0xFF083263;
    private static final int COLOR_CHART_BORDER = 0xFF3D83C2;
    private static final int COLOR_PILL_BG = 0xFF0D4A90;
    private static final int COLOR_PILL_BORDER = 0xFF3D83C2;

    private static final int COLOR_CURVE_GOLD = 0xFFFFD11A;
    private static final int COLOR_POINT_WHITE = 0xFFFFFFFF;
    private static final int COLOR_AVG_DASHED = 0x88FFFFFF;

    // Couleurs d'écart par rapport à la moyenne 30j
    private static final int COLOR_GOOD_DEAL = 0xFF4ADE80; // Vert (#4ADE80) si <= moyenne
    private static final int COLOR_OVERPRICED = 0xFFF87171; // Rouge (#F87171) si > moyenne
    private static final int COLOR_TEXT_PRIMARY = 0xFFFFFFFF;
    private static final int COLOR_TEXT_MUTED = 0xFF9FD2FF;

    private static final DecimalFormat PRICE_FORMAT;

    // Cache de réflexion vers UiCanvas & StylePainter de PokeIsland-HUD pour les panneaux arrondis et polices Fredoka
    private static volatile HudCanvasBridge CANVAS_BRIDGE;

    static {
        DecimalFormatSymbols symbols = new DecimalFormatSymbols(Locale.FRANCE);
        symbols.setGroupingSeparator(' ');
        symbols.setDecimalSeparator(',');
        PRICE_FORMAT = new DecimalFormat("#,##0.##", symbols);
    }

    /**
     * Dessine le panneau à gauche de l'écran par-dessus la colonne des filtres (z-index +300).
     */
    public void render(DrawContext context, Screen screen, GtsListing hoveredListing, PriceStats stats, int[] panelBounds) {
        if (hoveredListing == null || screen == null) {
            return;
        }

        TextRenderer textRenderer = MinecraftClient.getInstance().textRenderer;

        int panelX;
        int panelY;
        int panelW;
        int panelH;

        if (panelBounds != null && panelBounds.length == 4) {
            panelX = panelBounds[0];
            panelY = panelBounds[1];
            panelW = panelBounds[2];
            panelH = panelBounds[3];
        } else {
            int sw = screen.width;
            int sh = screen.height;
            panelX = (int) Math.round(sw * 0.032);
            int panelX2 = (int) Math.round(sw * 0.220);
            panelY = (int) Math.round(sh * 0.145);
            int panelY2 = (int) Math.round(sh * 0.930);
            panelW = Math.max(90, panelX2 - panelX);
            panelH = Math.max(130, panelY2 - panelY);
        }

        // Facteur d'échelle par rapport aux dimensions de référence (176 x 384) de gts_panneau_filtres
        float s = Math.max(0.5f, panelW / 176.0f);

        MatrixStack matrices = context.getMatrices();
        matrices.push();
        // Élévation à z-index +300 pour recouvrir intégralement les filtres (qui sont dessinés à z=0..200)
        matrices.translate(0.0f, 0.0f, 300.0f);

        HudCanvasBridge bridge = getCanvasBridge();
        Object uiCanvas = (bridge != null && bridge.isValid()) ? bridge.createCanvas(context) : null;

        // =====================================================================
        // 1. FOND DU PANNEAU (Style PokéStonks assorti au thème actif, haute lisibilité)
        // =====================================================================
        PokeStonksTheme theme = PokeStonksTheme.current();
        if (uiCanvas != null) {
            bridge.drawPanel(uiCanvas, panelX, panelY, panelW, panelH, 12f * s, theme.accent, theme.accentBottom);
            float inset = Math.max(1.5f, 2f * s);
            bridge.drawPanel(uiCanvas, panelX + inset, panelY + inset, panelW - inset * 2, panelH - inset * 2,
                    10f * s, 0xF2081529, 0xF2040D1A);
        } else {
            context.fill(panelX, panelY, panelX + panelW, panelY + panelH, 0xF2081529);
            drawBorder(context, panelX, panelY, panelW, panelH, theme.accent);
        }

        int pad = Math.max(6, Math.round(11 * s));
        int innerX = panelX + pad;
        int innerW = Math.max(60, panelW - (pad * 2));
        int cursorY = panelY + Math.max(6, Math.round(10 * s));

        // =====================================================================
        // 2. EN-TÊTE : "✦ POKÉSTONKS · COURBE 30J"
        // =====================================================================
        PokeStonksInGameHud.drawScaledText(context, textRenderer, "✦ POKÉSTONKS · 30J",
                innerX, cursorY, Math.max(0.68f, 0.78f * s), theme.accent, true);
        cursorY += Math.max(11, Math.round(14 * s));

        // =====================================================================
        // 3. ZONE DU GRAPHIQUE (Courbe 30j haute lisibilité)
        // =====================================================================
        int chartH = Math.max(64, Math.round(134 * s));
        int chartX = innerX;
        int chartY = cursorY;
        int chartW = innerW;

        if (uiCanvas != null) {
            bridge.drawPanel(uiCanvas, chartX, chartY, chartW, chartH, 9f * s, 0xEE05101F, 0xEE030A14);
            bridge.drawBorder(uiCanvas, chartX, chartY, chartW, chartH, 9f * s, Math.max(1.2f, 1.8f * s), theme.pillBorder);
            bridge.flush(uiCanvas);
        } else {
            context.fill(chartX, chartY, chartX + chartW, chartY + chartH, 0xEE05101F);
            drawBorder(context, chartX, chartY, chartW, chartH, theme.pillBorder);
        }

        renderChartContents(context, textRenderer, chartX, chartY, chartW, chartH, stats);

        cursorY = chartY + chartH + Math.max(6, Math.round(12 * s));

        // =====================================================================
        // 4. NOM DE L'ITEM / POKÉMON SURVOLÉ & QUANTITÉ
        // =====================================================================
        if (uiCanvas != null && bridge.paintStyle(uiCanvas, "gts_detail_nom", innerX, cursorY, innerW, Math.round(20 * s), hoveredListing.getDisplayName())) {
            cursorY += Math.round(22 * s);
        } else {
            String trimmedName = textRenderer.trimToWidth(hoveredListing.getDisplayName(), innerW);
            int nameW = textRenderer.getWidth(trimmedName);
            context.drawTextWithShadow(textRenderer, trimmedName, innerX + Math.max(0, (innerW - nameW) / 2), cursorY, COLOR_TEXT_PRIMARY);
            cursorY += 13;
        }

        String subInfo = hoveredListing.getKey().isPokemon()
                ? "Pokémon  ·  Prix à l'unité"
                : ("Objet  ·  Lot x" + hoveredListing.getQuantity());
        if (uiCanvas != null && bridge.paintStyle(uiCanvas, "gts_detail_info", innerX, cursorY, innerW, Math.round(10 * s), subInfo)) {
            cursorY += Math.round(16 * s);
        } else {
            String trimmedSub = textRenderer.trimToWidth(subInfo, innerW);
            int subW = textRenderer.getWidth(trimmedSub);
            context.drawTextWithShadow(textRenderer, trimmedSub, innerX + Math.max(0, (innerW - subW) / 2), cursorY, COLOR_TEXT_MUTED);
            cursorY += 13;
        }

        // =====================================================================
        // 5. PRIX UNITAIRE DE L'ANNONCE + % D'ÉCART PAR RAPPORT À LA MOYENNE 30J
        // =====================================================================
        double unitPrice = hoveredListing.getUnitPrice();
        double avg30d = (stats != null && stats.hasData()) ? stats.average30d() : unitPrice;
        double diffPct = (avg30d > 0.0001) ? ((unitPrice - avg30d) / avg30d) * 100.0 : 0.0;

        // Vert (#4ADE80) si <= moyenne, Rouge (#F87171) si > moyenne
        boolean isGoodOrEqual = unitPrice <= avg30d + 0.0001;
        int diffColor = isGoodOrEqual ? COLOR_GOOD_DEAL : COLOR_OVERPRICED;
        String sign = diffPct > 0 ? "+" : "";
        String pctText = String.format(Locale.ROOT, "%s%.1f%%", sign, diffPct);

        int priceBoxH = Math.max(24, Math.round(32 * s));
        if (uiCanvas != null) {
            bridge.drawPanel(uiCanvas, innerX, cursorY, innerW, priceBoxH, 12f * s, COLOR_CHART_BG, COLOR_CHART_BG);
            bridge.drawBorder(uiCanvas, innerX, cursorY, innerW, priceBoxH, 12f * s, Math.max(1.2f, 2f * s), diffColor);
            bridge.flush(uiCanvas);
        } else {
            context.fill(innerX, cursorY, innerX + innerW, cursorY + priceBoxH, COLOR_CHART_BG);
            drawBorder(context, innerX, cursorY, innerW, priceBoxH, diffColor);
        }

        String unitPriceText = formatPrice(unitPrice) + "/u";
        int textY = cursorY + (priceBoxH - 8) / 2;
        context.drawTextWithShadow(textRenderer, textRenderer.trimToWidth(unitPriceText, innerW - 42), innerX + 6, textY, COLOR_CURVE_GOLD);
        int pctW = textRenderer.getWidth(pctText);
        context.drawTextWithShadow(textRenderer, pctText, innerX + innerW - pctW - 6, textY, diffColor);

        cursorY += priceBoxH + Math.max(6, Math.round(10 * s));

        // =====================================================================
        // 6. RÉCAPITULATIF ALIGNÉ : MOYENNE 30J, MIN 30J, MAX 30J
        // =====================================================================
        double min30d = (stats != null && stats.hasData()) ? stats.min30d() : unitPrice;
        double max30d = (stats != null && stats.hasData()) ? stats.max30d() : unitPrice;

        int pillH = Math.max(18, Math.round(24 * s));
        int pillGap = Math.max(3, Math.round(5 * s));

        drawStatPill(context, textRenderer, bridge, uiCanvas, innerX, cursorY, innerW, pillH, s, "Moy. 30j", formatPrice(avg30d), COLOR_TEXT_PRIMARY);
        cursorY += pillH + pillGap;

        drawStatPill(context, textRenderer, bridge, uiCanvas, innerX, cursorY, innerW, pillH, s, "Min 30j", formatPrice(min30d), COLOR_GOOD_DEAL);
        cursorY += pillH + pillGap;

        drawStatPill(context, textRenderer, bridge, uiCanvas, innerX, cursorY, innerW, pillH, s, "Max 30j", formatPrice(max30d), COLOR_OVERPRICED);
        cursorY += pillH + pillGap;

        if (stats != null && stats.hasData() && unitPrice > 0.0001 && cursorY + pillH <= panelY + panelH - 4) {
            double profitTotal = (avg30d - unitPrice) * hoveredListing.getQuantity();
            double roiPct = ((avg30d - unitPrice) / unitPrice) * 100.0;
            String flipSign = profitTotal >= 0 ? "+" : "";
            String flipTxt = flipSign + formatPrice(profitTotal) + " (" + flipSign + Math.round(roiPct) + "%)";
            drawStatPill(context, textRenderer, bridge, uiCanvas, innerX, cursorY, innerW, pillH, s,
                    "Revente", flipTxt, profitTotal >= 0 ? COLOR_GOOD_DEAL : COLOR_OVERPRICED);
        }

        if (uiCanvas != null) {
            bridge.flush(uiCanvas);
        }

        matrices.pop();
    }

    /**
     * Dessine une capsule (pill) dans le style gts_detail_ligne de PokeIsland avec libellé à gauche et prix à droite.
     */
    private void drawStatPill(
            DrawContext context,
            TextRenderer textRenderer,
            HudCanvasBridge bridge,
            Object uiCanvas,
            int x,
            int y,
            int w,
            int h,
            float scale,
            String label,
            String value,
            int valueColor
    ) {
        if (uiCanvas != null) {
            bridge.drawPanel(uiCanvas, x, y, w, h, 10f * scale, COLOR_PILL_BG, COLOR_PILL_BG);
            bridge.drawBorder(uiCanvas, x, y, w, h, 10f * scale, Math.max(1.0f, 1.5f * scale), COLOR_PILL_BORDER);
            bridge.flush(uiCanvas);
        } else {
            context.fill(x, y, x + w, y + h, COLOR_PILL_BG);
            drawBorder(context, x, y, w, h, COLOR_PILL_BORDER);
        }

        int ty = y + (h - 8) / 2;
        context.drawTextWithShadow(textRenderer, label, x + 6, ty, COLOR_TEXT_MUTED);
        int valW = textRenderer.getWidth(value);
        int valX = Math.max(x + textRenderer.getWidth(label) + 8, x + w - valW - 6);
        context.drawTextWithShadow(textRenderer, value, valX, ty, valueColor);
    }

    /**
     * Dessine l'intérieur de la zone du graphique :
     * - Ligne de moyenne horizontale pointillée blanche semi-transparente (0x88FFFFFF)
     * - Courbe jaune doré (0xFFFFD11A) via VertexConsumer (RenderLayer.getDebugLineStrip(2.0))
     * - Points blancs sur chaque relevé
     */
    private void renderChartContents(
            DrawContext context,
            TextRenderer textRenderer,
            int chartX,
            int chartY,
            int chartW,
            int chartH,
            PriceStats stats
    ) {
        if (stats == null || !stats.hasData()) {
            String noData = "1er relevé enregistré";
            int tw = textRenderer.getWidth(noData);
            context.drawTextWithShadow(
                    textRenderer,
                    noData,
                    chartX + Math.max(2, (chartW - tw) / 2),
                    chartY + (chartH - 8) / 2,
                    COLOR_TEXT_MUTED
            );
            return;
        }

        List<PricePoint> points = stats.points();
        int marginLeft = 6;
        int marginRight = 6;
        int marginTop = 12;
        int marginBottom = 12;
        int plotX = chartX + marginLeft;
        int plotY = chartY + marginTop;
        int plotW = Math.max(10, chartW - marginLeft - marginRight);
        int plotH = Math.max(10, chartH - marginTop - marginBottom);

        double minVal = stats.min30d();
        double maxVal = stats.max30d();
        double range = maxVal - minVal;
        if (range < 0.0001) {
            range = Math.max(1.0, maxVal * 0.20);
            minVal = Math.max(0.0, maxVal - range / 2.0);
        }

        // Grille horizontale légère (25%, 50%, 75%)
        for (int g = 1; g <= 3; g++) {
            int gy = plotY + Math.round(plotH * (g / 4.0f));
            context.fill(plotX, gy, plotX + plotW, gy + 1, 0x22FFFFFF);
        }

        // Labels Min / Max directement sur le graphe
        PokeStonksInGameHud.drawScaledText(context, textRenderer, "Max " + formatCompactPrice(maxVal),
                chartX + 4, chartY + 3, 0.56f, COLOR_OVERPRICED, true);
        String minLbl = "Min " + formatCompactPrice(minVal);
        int mlw = Math.round(textRenderer.getWidth(minLbl) * 0.56f);
        PokeStonksInGameHud.drawScaledText(context, textRenderer, minLbl,
                chartX + chartW - 4 - mlw, chartY + chartH - 8, 0.56f, COLOR_GOOD_DEAL, true);
        PokeStonksInGameHud.drawScaledText(context, textRenderer, points.size() + " relevés",
                chartX + 4, chartY + chartH - 8, 0.56f, COLOR_TEXT_MUTED, true);

        // 1. Ligne de moyenne : Trait horizontal pointillé or semi-transparent
        double avgNorm = (stats.average30d() - minVal) / range;
        avgNorm = Math.max(0.0, Math.min(1.0, avgNorm));
        int avgY = plotY + plotH - (int) Math.round(avgNorm * plotH);
        drawDashedHorizontalLine(context, plotX, plotX + plotW, avgY, 4, 2, 0xAAFFE74B);

        int rawCount = points.size();
        int bucketCount = Math.min(12, rawCount);
        double[] bVals = new double[bucketCount];
        for (int b = 0; b < bucketCount; b++) {
            int start = (int) Math.floor((double) b * rawCount / bucketCount);
            int end = Math.max(start + 1, (int) Math.floor((double) (b + 1) * rawCount / bucketCount));
            double sum = 0.0;
            for (int j = start; j < end; j++) {
                sum += points.get(j).unitPrice;
            }
            bVals[b] = sum / (end - start);
        }

        double bMin = bVals[0];
        double bMax = bVals[0];
        for (double v : bVals) {
            if (v < bMin) bMin = v;
            if (v > bMax) bMax = v;
        }
        double bRange = bMax - bMin;
        if (bRange < 0.0001) {
            bRange = Math.max(1.0, bMax * 0.20);
            bMin = Math.max(0.0, bMax - bRange / 2.0);
        }

        float[] px = new float[bucketCount];
        float[] py = new float[bucketCount];
        for (int i = 0; i < bucketCount; i++) {
            float xRatio = (bucketCount == 1) ? 0.5f : (float) i / (float) (bucketCount - 1);
            double yRatio = Math.max(0.0, Math.min(1.0, (bVals[i] - bMin) / bRange));
            px[i] = plotX + xRatio * plotW;
            py[i] = plotY + plotH - (float) (yRatio * plotH);
        }

        // Courbe arrondie (Spline Catmull-Rom) + aire dorée translucide sous la courbe
        if (bucketCount >= 2) {
            int stepsPerSeg = 12;
            int totalPts = (bucketCount - 1) * stepsPerSeg + 1;
            float[] sx = new float[totalPts];
            float[] sy = new float[totalPts];
            int k = 0;
            for (int i = 0; i < bucketCount - 1; i++) {
                float x0 = px[Math.max(0, i - 1)], y0 = py[Math.max(0, i - 1)];
                float x1 = px[i], y1 = py[i];
                float x2 = px[i + 1], y2 = py[i + 1];
                float x3 = px[Math.min(bucketCount - 1, i + 2)], y3 = py[Math.min(bucketCount - 1, i + 2)];
                for (int s = 0; s < stepsPerSeg; s++) {
                    float t = (float) s / stepsPerSeg;
                    sx[k] = catmullRom(x0, x1, x2, x3, t);
                    sy[k] = Math.max(plotY, Math.min(plotY + plotH, catmullRom(y0, y1, y2, y3, t)));
                    k++;
                }
            }
            sx[k] = px[bucketCount - 1];
            sy[k] = py[bucketCount - 1];

            int baseBottom = plotY + plotH;
            for (int x = plotX; x <= plotX + plotW; x++) {
                float t = (float) (x - plotX) / Math.max(1, plotW);
                int idx = Math.min(totalPts - 1, Math.max(0, Math.round(t * (totalPts - 1))));
                int topY = Math.max(plotY, Math.min(baseBottom, Math.round(sy[idx])));
                if (topY < baseBottom) {
                    context.fill(x, topY, x + 1, baseBottom, 0x26FFD11A);
                }
            }

            Matrix4f matrix = context.getMatrices().peek().getPositionMatrix();
            VertexConsumer lineConsumer = context.getVertexConsumers().getBuffer(RenderLayer.getDebugLineStrip(2.6));

            int a = (COLOR_CURVE_GOLD >>> 24) & 0xFF;
            int r = (COLOR_CURVE_GOLD >>> 16) & 0xFF;
            int g = (COLOR_CURVE_GOLD >>> 8) & 0xFF;
            int b = COLOR_CURVE_GOLD & 0xFF;

            for (int i = 0; i < totalPts; i++) {
                lineConsumer.vertex(matrix, sx[i], sy[i], 0.0f).color(r, g, b, a);
            }
            context.draw();
        }

        // 3. Points colorés selon l'écart à la moyenne (vert <= moy, rouge > moy)
        for (int i = 0; i < bucketCount; i++) {
            int cx = Math.round(px[i]);
            int cy = Math.round(py[i]);
            int ptColor = bVals[i] <= stats.average30d() ? COLOR_GOOD_DEAL : COLOR_OVERPRICED;
            context.fill(cx - 1, cy - 1, cx + 2, cy + 2, ptColor);
        }
    }

    private static float catmullRom(float p0, float p1, float p2, float p3, float t) {
        float t2 = t * t;
        float t3 = t2 * t;
        return 0.5f * ((2.0f * p1)
                + (-p0 + p2) * t
                + (2.0f * p0 - 5.0f * p1 + 4.0f * p2 - p3) * t2
                + (-p0 + 3.0f * p1 - 3.0f * p2 + p3) * t3);
    }

    private static String formatCompactPrice(double val) {
        if (val >= 1_000_000) return String.format(Locale.ROOT, "%.1fM", val / 1_000_000.0);
        if (val >= 1_000) return String.format(Locale.ROOT, "%.0fk", val / 1_000.0);
        return String.format(Locale.ROOT, "%.0f", val);
    }

    private void drawDashedHorizontalLine(DrawContext context, int x1, int x2, int y, int dashLen, int gapLen, int color) {
        int step = Math.max(2, dashLen + gapLen);
        for (int x = x1; x < x2; x += step) {
            int endX = Math.min(x2, x + dashLen);
            context.fill(x, y, endX, y + 1, color);
        }
    }

    private void drawBorder(DrawContext context, int x, int y, int width, int height, int color) {
        context.fill(x, y, x + width, y + 1, color);
        context.fill(x, y + height - 1, x + width, y + height, color);
        context.fill(x, y + 1, x + 1, y + height - 1, color);
        context.fill(x + width - 1, y + 1, x + width, y + height - 1, color);
    }

    private static String formatPrice(double value) {
        return PRICE_FORMAT.format(value) + " $";
    }

    private static HudCanvasBridge getCanvasBridge() {
        if (CANVAS_BRIDGE == null) {
            synchronized (GtsChartOverlay.class) {
                if (CANVAS_BRIDGE == null) {
                    CANVAS_BRIDGE = new HudCanvasBridge();
                }
            }
        }
        return CANVAS_BRIDGE;
    }

    // =========================================================================
    // Pont de réflexion mis en cache vers UiCanvas / StyleLibrary / StylePainter
    // =========================================================================

    private static class HudCanvasBridge {
        private final boolean valid;
        private final Constructor<?> canvasConstructor;
        private final Method panelMethod;
        private final Method borderMethod;
        private final Method flushMethod;
        private final Method styleGetMethod;
        private final Method stylePaintMethod;

        HudCanvasBridge() {
            Constructor<?> cCtor = null;
            Method panelM = null;
            Method borderM = null;
            Method flushM = null;
            Method sGetM = null;
            Method sPaintM = null;
            boolean ok = false;

            try {
                Class<?> canvasClass = Class.forName("fr.pokeisland.hud.draw.UiCanvas");
                cCtor = canvasClass.getConstructor(DrawContext.class, double.class);
                panelM = canvasClass.getMethod("panel", float.class, float.class, float.class, float.class, float.class, int.class, int.class, float.class);
                borderM = canvasClass.getMethod("border", float.class, float.class, float.class, float.class, float.class, float.class, int.class);
                flushM = canvasClass.getMethod("flush");

                Class<?> styleLibClass = Class.forName("fr.pokeisland.hud.draw.StyleLibrary");
                sGetM = styleLibClass.getMethod("get", String.class);

                Class<?> styleClass = Class.forName("fr.pokeisland.hud.draw.Style");
                Class<?> stylePainterClass = Class.forName("fr.pokeisland.hud.draw.StylePainter");
                sPaintM = stylePainterClass.getMethod(
                        "paint",
                        canvasClass,
                        styleClass,
                        float.class,
                        float.class,
                        float.class,
                        float.class,
                        String.class,
                        String.class
                );
                ok = true;
            } catch (Exception ignored) {
            }

            this.canvasConstructor = cCtor;
            this.panelMethod = panelM;
            this.borderMethod = borderM;
            this.flushMethod = flushM;
            this.styleGetMethod = sGetM;
            this.stylePaintMethod = sPaintM;
            this.valid = ok;
        }

        boolean isValid() {
            return valid;
        }

        Object createCanvas(DrawContext context) {
            try {
                double scale = MinecraftClient.getInstance().getWindow().getScaleFactor();
                return canvasConstructor.newInstance(context, scale);
            } catch (Exception e) {
                return null;
            }
        }

        void drawPanel(Object canvas, float x, float y, float w, float h, float radius, int topColor, int bottomColor) {
            try {
                panelMethod.invoke(canvas, x, y, w, h, radius, topColor, bottomColor, 0.0f);
            } catch (Exception ignored) {
            }
        }

        void drawBorder(Object canvas, float x, float y, float w, float h, float radius, float thickness, int color) {
            try {
                borderMethod.invoke(canvas, x, y, w, h, radius, thickness, color);
            } catch (Exception ignored) {
            }
        }

        boolean paintStyle(Object canvas, String styleName, float x, float y, float w, float h, String label) {
            try {
                Object optObj = styleGetMethod.invoke(null, styleName);
                if (optObj instanceof Optional<?> opt && opt.isPresent()) {
                    stylePaintMethod.invoke(null, canvas, opt.get(), x, y, w, h, label, "");
                    flushMethod.invoke(canvas);
                    return true;
                }
            } catch (Exception ignored) {
            }
            return false;
        }

        void flush(Object canvas) {
            try {
                flushMethod.invoke(canvas);
            } catch (Exception ignored) {
            }
        }
    }
}
