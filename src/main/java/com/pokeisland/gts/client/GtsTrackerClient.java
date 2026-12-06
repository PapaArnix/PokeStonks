package com.pokeisland.gts.client;

import com.pokeisland.gts.data.GtsListing;
import com.pokeisland.gts.data.PriceHistoryRepository;
import com.pokeisland.gts.data.PriceHistoryRepository.PriceStats;
import com.pokeisland.gts.inspector.GtsScreenInspector;
import com.pokeisland.gts.ui.GtsChartOverlay;
import com.pokeisland.gts.ui.GtsLoreTooltipAppender;
import com.pokeisland.gts.ui.PokeStonksInGameHud;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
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

            // Hook de rendu déclenché après le dessin complet de l'écran GTS
            ScreenEvents.afterRender(screen).register((renderedScreen, drawContext, mouseX, mouseY, tickDelta) -> {
                // 1. Extraction passive des offres actuellement affichées dans la grille centrale
                List<GtsListing> visibleListings = inspector.extractVisibleListings(renderedScreen);
                if (visibleListings.isEmpty()) {
                    return;
                }

                // 2. Enregistrement passif et asynchrone des prix unitaires (sans doublon par écran)
                repository.recordVisibleListings(visibleListings);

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
