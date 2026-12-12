package com.pokeisland.gts.client;

import com.pokeisland.gts.data.GtsListing;
import com.pokeisland.gts.data.PriceHistoryRepository;
import com.pokeisland.gts.data.PriceHistoryRepository.PriceStats;
import com.pokeisland.gts.hud.PokeStonksGtsAlertManager;
import com.pokeisland.gts.inspector.GtsScreenInspector;
import com.pokeisland.gts.ui.GtsChartOverlay;
import com.pokeisland.gts.ui.GtsLoreTooltipAppender;
import com.pokeisland.gts.ui.PokeStonksCustomGtsScreen;
import com.pokeisland.gts.ui.PokeStonksGtsManagerScreen;
import com.pokeisland.gts.ui.PokeStonksGtsThemePatcher;
import com.pokeisland.gts.ui.PokeStonksInGameHud;
import com.pokeisland.gts.ui.PokeStonksTheme;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.fabricmc.fabric.api.client.screen.v1.ScreenMouseEvents;
import net.minecraft.client.MinecraftClient;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.List;

/**
 * Point d'entrée client du mod PokeIsland GTS Chart Tracker (Fabric 1.21.1).
 *
 * - Écoute ScreenEvents.AFTER_INIT uniquement pour initialiser l'introspection de l'écran GTS,
 *   collecter passivement les prix affichés et brancher le rendu du panneau graphique.
 * - Aucune automatisation d'action (100% passif).
 */
public class GtsTrackerClient implements ClientModInitializer {

    public static final String MOD_ID = "gts-chart-tracker";
    public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);
    private static PriceHistoryRepository SHARED_REPO;

    public static PriceHistoryRepository getRepository() {
        return SHARED_REPO;
    }

    private PriceHistoryRepository repository;
    private GtsScreenInspector inspector;
    private GtsChartOverlay overlay;

    @Override
    public void onInitializeClient() {
        GtsConfig.load();

        this.repository = new PriceHistoryRepository();
        this.repository.load();
        SHARED_REPO = this.repository;

        this.inspector = new GtsScreenInspector();
        this.overlay = new GtsChartOverlay();

        // Affichage des prix GTS (Moyenne 30j, Min 30j, Max 30j + estimation du lot) dans le Lore des items (inventaire, coffres, onglet Vendre du GTS)
        GtsLoreTooltipAppender.register(this.repository);

        // HUD en jeu (Timer des Légendaires & Liste des Quêtes à effectuer) au style GTS PokeIsland
        PokeStonksInGameHud.register();

        // Hook Fabric sur l'initialisation de n'importe quel Screen
        ScreenEvents.AFTER_INIT.register((client, screen, scaledWidth, scaledHeight) -> {
            if (!inspector.isGtsScreen(screen)) {
                return;
            }

            // Réinitialise la session de déduplication pour ce rafraîchissement d'écran GTS
            repository.onScreenSessionReset();
            inspector.onScreenInit(screen);

            if (GtsConfig.get().customGtsGui
                    && "fr.pokeisland.hud.screen.NativeMenuScreen".equals(screen.getClass().getName())) {
                PokeStonksCustomGtsScreen.suppressNativeCloseAction(screen);
                client.setScreen(new PokeStonksCustomGtsScreen(repository));
                return;
            }

            PokeStonksGtsThemePatcher.applyTheme(PokeStonksTheme.current());

            int[] winB = inspector.getWindowBounds(screen);
            int btnW = 136;
            int btnH = 14;
            int hdrY = Math.max(2, winB[1] - 20);
            int btnX = winB[0] + winB[2] - btnW - 4;
            int btnY = hdrY + 2;
            ScreenMouseEvents.allowMouseClick(screen).register((scr, mouseX, mouseY, button) -> {
                if (button == 0 && mouseX >= btnX && mouseX <= btnX + btnW && mouseY >= btnY && mouseY <= btnY + btnH) {
                    GtsConfig.get().customGtsGui = true;
                    GtsConfig.save();
                    PokeStonksCustomGtsScreen.suppressNativeCloseAction(scr);
                    client.setScreen(new PokeStonksCustomGtsScreen(repository));
                    return false;
                }
                return true;
            });

            // Hook de rendu déclenché après le dessin complet de l'écran GTS
            ScreenEvents.afterRender(screen).register((renderedScreen, drawContext, mouseX, mouseY, tickDelta) -> {
                var bridge = PokeStonksInGameHud.getCanvasBridge();
                Object uiCanvas = bridge.isValid() ? bridge.createCanvas(drawContext) : null;
                PokeStonksTheme theme = PokeStonksTheme.current();
                int[] wb = inspector.getWindowBounds(renderedScreen);
                int fx = wb[0], fy = wb[1], fw = wb[2], fh = wb[3];

                // Cadre thématique PokéStonks autour du GTS
                PokeStonksInGameHud.drawRectBorder(drawContext, fx - 2, fy - 2, fw + 4, fh + 4, theme.accent);
                PokeStonksInGameHud.drawRectBorder(drawContext, fx - 3, fy - 3, fw + 6, fh + 6, theme.pillBorder);

                // Bandeau supérieur PokéStonks intégré au GTS
                int topY = Math.max(2, fy - 20);
                PokeStonksInGameHud.drawGtsWindowPanel(drawContext, bridge, uiCanvas, fx, topY, fw, 18, 6.0f);
                PokeStonksInGameHud.drawGtsPill(drawContext, bridge, uiCanvas, fx + 3, topY + 2, fw - btnW - 10, 14, 4.0f,
                        PokeStonksInGameHud.COLOR_PILL_DARK, theme.accent);

                MinecraftClient mc = MinecraftClient.getInstance();
                if (mc != null && mc.textRenderer != null) {
                    PokeStonksInGameHud.drawScaledText(drawContext, mc.textRenderer, "✦ GTS POKÉSTONKS",
                            fx + 9, topY + 5.5f, 0.72f, theme.accent, true);

                    int flipCount = PokeStonksGtsAlertManager.getFlipOpportunities().size();
                    int alertCount = PokeStonksGtsAlertManager.getAlerts().size();
                    double netProfit = PokeStonksGtsAlertManager.getNetProfit();
                    String statsLine = "Flips 30j: " + flipCount + "  ·  Alertes: " + alertCount
                            + "  ·  Bilan: " + (netProfit >= 0 ? "+" : "") + PokeStonksGtsAlertManager.formatMoney(netProfit);
                    PokeStonksInGameHud.drawScaledText(drawContext, mc.textRenderer, statsLine,
                            fx + 108, topY + 6.0f, 0.64f,
                            flipCount > 0 ? PokeStonksInGameHud.COLOR_GREEN : PokeStonksInGameHud.COLOR_SUBTEXT, true);
                }

                // Bouton intégré ★ Alertes & Achat-Revente
                int bX = fx + fw - btnW - 4;
                int bY = topY + 2;
                boolean hovBtn = mouseX >= bX && mouseX <= bX + btnW && mouseY >= bY && mouseY <= bY + btnH;
                PokeStonksInGameHud.drawGtsPill(drawContext, bridge, uiCanvas, bX, bY, btnW, btnH, 4.0f,
                        hovBtn ? 0xFF1F4D36 : PokeStonksInGameHud.COLOR_PILL_DARK, PokeStonksInGameHud.COLOR_GOLD);
                if (mc != null && mc.textRenderer != null) {
                    PokeStonksInGameHud.drawScaledText(drawContext, mc.textRenderer, "✦ Ouvrir GTS PokéStonks",
                            bX + 10, bY + 4.0f, 0.64f, PokeStonksInGameHud.COLOR_GOLD, true);
                }

                // Bandeau inférieur : meilleur Flip détecté en direct
                int botY = Math.min(renderedScreen.height - 15, fy + fh + 3);
                PokeStonksInGameHud.drawGtsWindowPanel(drawContext, bridge, uiCanvas, fx, botY, fw, 14, 5.0f);
                if (mc != null && mc.textRenderer != null) {
                    var flips = PokeStonksGtsAlertManager.getFlipOpportunities();
                    String botTxt = flips.isEmpty()
                            ? "✦ Parcourez le GTS pour scanner les opportunités d'achat-revente (comparaison 30 jours) · Survolez une carte pour la courbe détaillée"
                            : ("★ Top Achat-Revente : " + flips.get(0).displayName()
                            + " · Achat " + PokeStonksGtsAlertManager.formatMoney(flips.get(0).buyUnitPrice())
                            + "/u → Moy 30j " + PokeStonksGtsAlertManager.formatMoney(flips.get(0).avg30dPrice())
                            + "/u  (+" + PokeStonksGtsAlertManager.formatMoney(flips.get(0).totalProfit())
                            + " / +" + Math.round(flips.get(0).roiPct()) + "%)");
                    PokeStonksInGameHud.drawScaledText(drawContext, mc.textRenderer,
                            PokeStonksInGameHud.truncate(mc.textRenderer, botTxt, fw - 16),
                            fx + 8, botY + 4.0f, 0.62f,
                            flips.isEmpty() ? PokeStonksInGameHud.COLOR_SUBTEXT : PokeStonksInGameHud.COLOR_GREEN, true);
                }

                // 1. Extraction passive des offres actuellement affichées dans la grille centrale
                List<GtsListing> visibleListings = inspector.extractVisibleListings(renderedScreen);
                if (visibleListings.isEmpty()) {
                    return;
                }

                // 2. Enregistrement passif et asynchrone des prix unitaires (sans doublon par écran)
                repository.recordVisibleListings(visibleListings);

                // 2b. Scan des alertes de prix GTS & opportunités Achat-Revente (Flips 30j)
                PokeStonksGtsAlertManager.checkListings(visibleListings);
                PokeStonksGtsAlertManager.scanFlipOpportunities(visibleListings, repository);
                if (inspector.isMarketTabActive(renderedScreen)) {
                    for (GtsListing l : visibleListings) {
                        if (l.getWidth() <= 0 || l.getHeight() <= 0) continue;
                        if (PokeStonksGtsAlertManager.isDealMatch(l) != null) {
                            drawContext.fill(l.getX(), l.getY(), l.getX() + l.getWidth(), l.getY() + 2, 0xFF39FF88);
                            drawContext.fill(l.getX(), l.getY() + l.getHeight() - 2, l.getX() + l.getWidth(), l.getY() + l.getHeight(), 0xFF39FF88);
                            drawContext.fill(l.getX(), l.getY(), l.getX() + 2, l.getY() + l.getHeight(), 0xFF39FF88);
                            drawContext.fill(l.getX() + l.getWidth() - 2, l.getY(), l.getX() + l.getWidth(), l.getY() + l.getHeight(), 0xFF39FF88);
                        } else {
                            var flip = PokeStonksGtsAlertManager.getFlipForListing(l, repository);
                            if (flip != null && mc != null && mc.textRenderer != null) {
                                int col = flip.roiPct() >= 40.0 ? 0xFF39FF88 : 0xFFFFD700;
                                drawContext.fill(l.getX(), l.getY(), l.getX() + l.getWidth(), l.getY() + 1, col);
                                drawContext.fill(l.getX(), l.getY() + l.getHeight() - 1, l.getX() + l.getWidth(), l.getY() + l.getHeight(), col);
                                drawContext.fill(l.getX(), l.getY(), l.getX() + 1, l.getY() + l.getHeight(), col);
                                drawContext.fill(l.getX() + l.getWidth() - 1, l.getY(), l.getX() + l.getWidth(), l.getY() + l.getHeight(), col);
                                String badge = "+" + Math.round(flip.roiPct()) + "%";
                                int bw = Math.round(mc.textRenderer.getWidth(badge) * 0.62f) + 6;
                                int bx = l.getX() + l.getWidth() - bw - 2;
                                int by = l.getY() + 2;
                                drawContext.fill(bx, by, bx + bw, by + 10, 0xCC061936);
                                PokeStonksInGameHud.drawScaledText(drawContext, mc.textRenderer, badge, bx + 3, by + 2, 0.62f, col, true);
                            }
                        }
                    }
                }

                // 3. Détection du survol d'une carte dans la grille centrale
                GtsListing hovered = inspector.findHoveredListing(renderedScreen, visibleListings, mouseX, mouseY);
                if (hovered != null) {
                    PriceStats stats = repository.getStats30Days(hovered.getKey());
                    int[] panelBounds = inspector.getLeftFilterPanelBounds(renderedScreen);
                    // 4. Dessin du panneau graphique par-dessus la colonne des filtres à gauche (z-index +300)
                    overlay.render(drawContext, renderedScreen, hovered, stats, panelBounds);
                }
            });
        });

        LOGGER.info("[GTS-Tracker] Mod client initialisé (debugMode={}).", GtsConfig.get().debugMode);
    }
}
