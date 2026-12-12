package com.pokeisland.gts.client;

import com.pokeisland.gts.data.GtsListing;
import com.pokeisland.gts.data.PriceHistoryRepository;
import com.pokeisland.gts.data.PriceHistoryRepository.PriceStats;
import com.pokeisland.gts.hud.PokeStonksGtsAlertManager;
import com.pokeisland.gts.inspector.GtsScreenInspector;
import com.pokeisland.gts.ui.GtsChartOverlay;
import com.pokeisland.gts.ui.GtsLoreTooltipAppender;
import com.pokeisland.gts.ui.PokeStonksGtsManagerScreen;
import com.pokeisland.gts.ui.PokeStonksInGameHud;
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

            int btnW = 96;
            int btnH = 16;
            int btnX = scaledWidth - btnW - 8;
            int btnY = 6;
            ScreenMouseEvents.allowMouseClick(screen).register((scr, mouseX, mouseY, button) -> {
                if (button == 0 && mouseX >= btnX && mouseX <= btnX + btnW && mouseY >= btnY && mouseY <= btnY + btnH) {
                    client.setScreen(new PokeStonksGtsManagerScreen(scr));
                    return false;
                }
                return true;
            });

            // Hook de rendu déclenché après le dessin complet de l'écran GTS
            ScreenEvents.afterRender(screen).register((renderedScreen, drawContext, mouseX, mouseY, tickDelta) -> {
                // Bouton rapide Alertes & Bilan GTS en haut à droite
                boolean hovBtn = mouseX >= btnX && mouseX <= btnX + btnW && mouseY >= btnY && mouseY <= btnY + btnH;
                var bridge = PokeStonksInGameHud.getCanvasBridge();
                Object uiCanvas = bridge.isValid() ? bridge.createCanvas(drawContext) : null;
                PokeStonksInGameHud.drawGtsWindowPanel(drawContext, bridge, uiCanvas, btnX, btnY, btnW, btnH, 5.0f);
                PokeStonksInGameHud.drawGtsPill(drawContext, bridge, uiCanvas, btnX + 2, btnY + 2, btnW - 4, btnH - 4, 4.0f,
                        hovBtn ? 0xFF1F4D36 : PokeStonksInGameHud.COLOR_PILL_DARK, PokeStonksInGameHud.COLOR_GOLD);
                MinecraftClient mc = MinecraftClient.getInstance();
                if (mc != null && mc.textRenderer != null) {
                    PokeStonksInGameHud.drawScaledText(drawContext, mc.textRenderer, "★ Alertes GTS",
                            btnX + 10, btnY + 5, 0.72f, PokeStonksInGameHud.COLOR_GOLD, true);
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
