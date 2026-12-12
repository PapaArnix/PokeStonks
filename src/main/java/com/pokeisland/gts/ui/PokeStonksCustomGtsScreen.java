package com.pokeisland.gts.ui;

import com.pokeisland.gts.client.GtsConfig;
import com.pokeisland.gts.data.GtsListing;
import com.pokeisland.gts.data.NormalizedKey;
import com.pokeisland.gts.data.PriceHistoryRepository;
import com.pokeisland.gts.data.PriceHistoryRepository.PricePoint;
import com.pokeisland.gts.data.PriceHistoryRepository.PriceStats;
import com.pokeisland.gts.hud.PokeStonksGtsAlertManager;
import com.pokeisland.gts.hud.PokeStonksGtsAlertManager.GtsFlipOpportunity;
import com.pokeisland.gts.hud.PokeStonksGtsAlertManager.GtsPriceAlert;
import com.pokeisland.gts.hud.PokeStonksGtsAlertManager.GtsTransaction;
import com.pokeisland.gts.hud.PokeStonksGtsAlertManager.TopProfitItem;
import com.pokeisland.gts.hud.PokeStonksPlayerTracker;
import com.pokeisland.gts.ui.PokeStonksInGameHud.HudCanvasBridge;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.render.RenderLayer;
import net.minecraft.client.render.VertexConsumer;
import net.minecraft.client.resource.language.I18n;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.registry.Registries;
import net.minecraft.text.Text;
import net.minecraft.util.Identifier;
import org.joml.Matrix4f;
import org.lwjgl.glfw.GLFW;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

import static com.pokeisland.gts.ui.PokeStonksInGameHud.*;

/**
 * Interface GTS 100 % refaite dans l'esprit PokéStonks :
 * - Onglets : Marché, ★ Achat-Revente (30j), Alertes & Bilan, Mes Ventes & Expirées
 * - Recherche, filtres (Tout / Pokémon / Objets), tris (Moins cher, Plus cher, Rentabilité 30j, Nom)
 * - Courbe 30j haute lisibilité intégrée à droite + estimation Revente + Achat en 1 clic
 */
public class PokeStonksCustomGtsScreen extends Screen {

    private record FullOffer(
            GtsListing listing,
            String seller,
            String timeLeft,
            boolean isPokemon,
            ItemStack icon,
            GtsFlipOpportunity flip,
            boolean alertMatch,
            String tooltipRaw
    ) {}

    private record MyOffer(String id, String name, double price, int qty, ItemStack icon, boolean expired) {}

    private static final String[] SORT_LABELS = {"Moins cher", "Plus cher", "Rentabilité 30j", "Nom"};
    private static final String[] TYPE_LABELS = {"Tout", "Pokémon", "Objets"};
    private static final String[] SPECIAL_LABELS = {"Tout", "✦ Shiny", "★ Flips 30j", "★ Alertes", "★ Favoris"};
    private static final String[] QTY_LABELS = {"Tout", "Unité (x1)", "En lot (x2+)"};

    private final PriceHistoryRepository repository;
    private int activeTab = 0; // 0=Marché, 1=Achat-Revente, 2=Alertes & Bilan, 3=Mes Ventes, 4=Vendre
    private int typeFilter = 0; // 0=Tout, 1=Pokémon, 2=Objets
    private int specialFilter = 0; // 0=Tout, 1=Shiny, 2=Flips, 3=Alertes
    private int qtyFilter = 0; // 0=Tout, 1=x1, 2=x2+
    private int sortMode = 0; // 0=Moins cher, 1=Plus cher, 2=Rentabilité 30j, 3=Nom

    private String searchDraft = "";
    private String minPriceDraft = "";
    private String maxPriceDraft = "";
    private int leftActiveField = 0; // 0=search, 1=minPrice, 2=maxPrice, -1=none
    private int listScroll = 0;
    private int alertScroll = 0;
    private int txScroll = 0;

    private String alertQueryDraft = "";
    private String alertPriceDraft = "";
    private boolean alertUnitMode = true;
    private int alertActiveField = 0;

    // Onglet Vendre
    private int sellPartySlot = 0; // 0..5
    private int sellInvSlot = -1; // 0..35
    private boolean sellModeItem = false;
    private String sellPriceDraft = "";
    private String sellQtyDraft = "1";
    private int sellActiveField = 0; // 0=prix, 1=quantité
    private int sellInvScroll = 0;

    private String selectedUid = null;
    private boolean confirmBuy = false;
    private long lastDataVersion = -1L;
    private int autoScanRemaining = 0;
    private int autoScanTicks = 0;
    private int searchDebounceTicks = 0;
    private String lastSentServerSearch = "";
    private FullOffer hoveredRowOffer = null;
    private List<Text> hoveredChartTooltipLines = null;

    private final List<FullOffer> marketOffers = new ArrayList<>();
    private final List<MyOffer> myActiveSales = new ArrayList<>();
    private final List<MyOffer> myExpiredSales = new ArrayList<>();
    private final Map<String, ItemStack> iconCache = new HashMap<>();

    // Réflexion MenuDataStore
    private static boolean mdsInit = false;
    private static Object mdsInstance;
    private static Method mdsVersionM;
    private static Method mdsFindM;
    private static Method optIsPresentM;
    private static Method optGetM;

    public PokeStonksCustomGtsScreen(PriceHistoryRepository repository) {
        super(Text.literal("PokéStonks - GTS"));
        this.repository = repository;
        ensureMdsReflection();
        refreshFromDataStore(true);
    }

    /**
     * Marque un NativeMenuScreen GTS comme déjà fermé pour éviter qu'il envoie
     * /gts gui fermer lorsqu'on bascule vers PokeStonksCustomGtsScreen.
     */
    public static void suppressNativeCloseAction(Screen nativeScreen) {
        if (nativeScreen == null) return;
        try {
            Field closedF = nativeScreen.getClass().getDeclaredField("closed");
            closedF.setAccessible(true);
            closedF.setBoolean(nativeScreen, true);
        } catch (Throwable ignored) {
        }
    }

    @Override
    public void tick() {
        super.tick();
        if (searchDebounceTicks > 0) {
            searchDebounceTicks--;
            if (searchDebounceTicks == 0) {
                triggerServerSearch(false);
            }
        }
        if (autoScanRemaining > 0) {
            autoScanTicks++;
            if (autoScanTicks >= 18) {
                autoScanTicks = 0;
                autoScanRemaining--;
                sendCmd("gts gui plus");
            }
        }
        refreshFromDataStore(false);
    }

    @Override
    public void renderBackground(DrawContext context, int mouseX, int mouseY, float delta) {
        context.fill(0, 0, this.width, this.height, 0x88030A18);
    }

    @Override
    public void render(DrawContext context, int mouseX, int mouseY, float delta) {
        hoveredRowOffer = null;
        hoveredChartTooltipLines = null;
        refreshFromDataStore(false);
        this.renderBackground(context, mouseX, mouseY, delta);

        int winW = Math.min(this.width - 14, 720);
        int winH = Math.min(this.height - 14, 420);
        int wx = (this.width - winW) / 2;
        int wy = (this.height - winH) / 2;

        HudCanvasBridge bridge = getCanvasBridge();
        Object uiCanvas = bridge.isValid() ? bridge.createCanvas(context) : null;
        PokeStonksTheme theme = PokeStonksTheme.current();

        drawGtsWindowPanel(context, bridge, uiCanvas, wx, wy, winW, winH, 9.0f);

        // =====================================================================
        // Barre supérieure + Onglets + Solde + GTS Classique + Fermer
        // =====================================================================
        drawGtsPill(context, bridge, uiCanvas, wx + 6, wy + 6, winW - 12, 20, 5.0f, COLOR_PILL_DARK, theme.accent);
        drawScaledText(context, this.textRenderer, "✦ GTS POKÉSTONKS", wx + 12, wy + 12, 0.78f, theme.accent, true);

        String[] tabNames = {"Marché", "★ Achat-Revente", "Alertes & Bilan", "Mes Ventes", "+ Vendre"};
        int tx = wx + 104;
        for (int t = 0; t < tabNames.length; t++) {
            int tw = t == 1 ? 76 : (t == 2 ? 70 : (t == 3 ? 56 : (t == 4 ? 52 : 44)));
            boolean act = activeTab == t;
            int bCol = act ? (t == 1 || t == 4 ? COLOR_GREEN : theme.accent) : COLOR_PILL_BORDER;
            drawGtsPill(context, bridge, uiCanvas, tx, wy + 8, tw, 15, 4.0f,
                    act ? 0xFF1A4272 : COLOR_PILL_BG, bCol);
            int lw = Math.round(this.textRenderer.getWidth(tabNames[t]) * 0.62f);
            drawScaledText(context, this.textRenderer, tabNames[t], tx + Math.max(3, (tw - lw) / 2), wy + 12.5f, 0.62f,
                    act ? bCol : COLOR_SUBTEXT, true);
            tx += tw + 4;
        }

        // Bouton GTS Classique + Fermer
        int clsW = 60;
        int clsX = wx + winW - 24 - clsW - 4;
        drawMiniBtn(context, bridge, uiCanvas, clsX, wy + 8, clsW, 15, "GTS Classique", mouseX, mouseY, COLOR_SUBTEXT);

        int closeX = wx + winW - 22;
        int closeY = wy + 8;
        boolean hovClose = mouseX >= closeX && mouseX < closeX + 14 && mouseY >= closeY && mouseY < closeY + 15;
        context.fill(closeX, closeY, closeX + 14, closeY + 15, hovClose ? 0xFF8C232E : 0xFF631820);
        drawRectBorder(context, closeX, closeY, 14, 15, COLOR_RED_URGENT);
        drawScaledText(context, this.textRenderer, "✕", closeX + 4, closeY + 4.5f, 0.72f, COLOR_WHITE, true);

        int bodyY = wy + 30;
        int footerY = wy + winH - 15;
        int bodyH = footerY - bodyY - 3;

        if (activeTab == 0 || activeTab == 1) {
            renderMarketOrFlips(context, bridge, uiCanvas, theme, wx, bodyY, winW, bodyH, mouseX, mouseY);
        } else if (activeTab == 2) {
            renderAlertsAndProfit(context, bridge, uiCanvas, theme, wx, bodyY, winW, bodyH, mouseX, mouseY);
        } else if (activeTab == 3) {
            renderMySalesTab(context, bridge, uiCanvas, theme, wx, bodyY, winW, bodyH, mouseX, mouseY);
        } else {
            renderSellTab(context, bridge, uiCanvas, theme, wx, bodyY, winW, bodyH, mouseX, mouseY);
        }

        // Pied de page : Solde + info rapide
        String solde = getMdsVar("gts_solde");
        String soldeTxt = (!solde.isEmpty() && !"0".equals(solde)) ? ("Solde: " + solde + " $") : "";
        int flipCount = PokeStonksGtsAlertManager.getFlipOpportunities().size();
        String foot = (!soldeTxt.isEmpty() ? soldeTxt + "  ·  " : "")
                + marketOffers.size() + " offres chargées  ·  "
                + flipCount + " flips rentables (30j)";
        drawScaledText(context, this.textRenderer, foot, wx + 10, footerY + 2, 0.62f, COLOR_SUBTEXT, true);

        if ((activeTab == 0 || activeTab == 1) && hoveredChartTooltipLines != null && !hoveredChartTooltipLines.isEmpty()) {
            context.drawTooltip(this.textRenderer, hoveredChartTooltipLines, mouseX, mouseY);
        } else if ((activeTab == 0 || activeTab == 1) && hoveredRowOffer != null && !hoveredRowOffer.tooltipRaw().isEmpty()) {
            List<Text> tipLines = buildTooltipLines(hoveredRowOffer);
            if (!tipLines.isEmpty()) {
                context.drawTooltip(this.textRenderer, tipLines, mouseX, mouseY);
            }
        }
    }

    private void renderMarketOrFlips(DrawContext context, HudCanvasBridge bridge, Object uiCanvas, PokeStonksTheme theme,
                                     int wx, int bodyY, int winW, int bodyH, int mouseX, int mouseY) {
        // 1. Colonne Gauche : Recherche + Filtres + Tri
        int leftW = 114;
        int leftX = wx + 6;
        drawGtsPill(context, bridge, uiCanvas, leftX, bodyY, leftW, bodyH, 6.0f, COLOR_PILL_BG, COLOR_PILL_BORDER);

        int bx = leftX + 5;
        int bw = leftW - 10;
        int searchInputW = bw - 16;
        drawGtsPill(context, bridge, uiCanvas, bx, bodyY + 6, searchInputW, 15, 4.0f, COLOR_PILL_DARK,
                leftActiveField == 0 ? theme.accent : COLOR_PILL_BORDER);
        String qVis = searchDraft.isEmpty() && leftActiveField != 0 ? "Rechercher..." : searchDraft;
        if (leftActiveField == 0 && (System.currentTimeMillis() / 500L) % 2L == 0L) qVis += "_";
        drawScaledText(context, this.textRenderer, truncate(this.textRenderer, qVis, searchInputW - 8),
                bx + 4, bodyY + 10, 0.62f, searchDraft.isEmpty() && leftActiveField != 0 ? COLOR_MUTED : COLOR_WHITE, true);
        drawMiniBtn(context, bridge, uiCanvas, bx + bw - 14, bodyY + 6, 14, 15, "🔍", mouseX, mouseY, theme.accent);

        drawBtn(context, bridge, uiCanvas, bx, bodyY + 24, bw, 14, "Type: " + TYPE_LABELS[typeFilter], mouseX, mouseY, false);
        drawBtn(context, bridge, uiCanvas, bx, bodyY + 40, bw, 14, "Spécial: " + SPECIAL_LABELS[specialFilter], mouseX, mouseY, false);
        drawBtn(context, bridge, uiCanvas, bx, bodyY + 56, bw, 14, "Lot: " + QTY_LABELS[qtyFilter], mouseX, mouseY, false);

        // Prix Min / Max ($)
        int halfW = (bw - 4) / 2;
        drawGtsPill(context, bridge, uiCanvas, bx, bodyY + 72, halfW, 14, 3.5f, COLOR_PILL_DARK,
                leftActiveField == 1 ? theme.accent : COLOR_PILL_BORDER);
        String minTxt = minPriceDraft.isEmpty() && leftActiveField != 1 ? "Min $" : minPriceDraft;
        if (leftActiveField == 1 && (System.currentTimeMillis() / 500L) % 2L == 0L) minTxt += "_";
        drawScaledText(context, this.textRenderer, truncate(this.textRenderer, minTxt, halfW - 6),
                bx + 3, bodyY + 76, 0.58f, minPriceDraft.isEmpty() && leftActiveField != 1 ? COLOR_MUTED : COLOR_WHITE, true);

        drawGtsPill(context, bridge, uiCanvas, bx + halfW + 4, bodyY + 72, halfW, 14, 3.5f, COLOR_PILL_DARK,
                leftActiveField == 2 ? theme.accent : COLOR_PILL_BORDER);
        String maxTxt = maxPriceDraft.isEmpty() && leftActiveField != 2 ? "Max $" : maxPriceDraft;
        if (leftActiveField == 2 && (System.currentTimeMillis() / 500L) % 2L == 0L) maxTxt += "_";
        drawScaledText(context, this.textRenderer, truncate(this.textRenderer, maxTxt, halfW - 6),
                bx + halfW + 7, bodyY + 76, 0.58f, maxPriceDraft.isEmpty() && leftActiveField != 2 ? COLOR_MUTED : COLOR_WHITE, true);

        drawBtn(context, bridge, uiCanvas, bx, bodyY + 89, bw, 14, "Tri: " + SORT_LABELS[sortMode], mouseX, mouseY, false);
        drawBtn(context, bridge, uiCanvas, bx, bodyY + 105, halfW, 14, "⟳ +1p", mouseX, mouseY, false);
        drawBtn(context, bridge, uiCanvas, bx + halfW + 4, bodyY + 105, halfW, 14,
                autoScanRemaining > 0 ? ("Scan " + (6 - autoScanRemaining) + "/5") : "⟳ Scan 5p",
                mouseX, mouseY, autoScanRemaining > 0);
        drawBtn(context, bridge, uiCanvas, bx, bodyY + 121, bw, 14, "✕ Effacer filtres", mouseX, mouseY, false);

        // Résumé rapide en bas à gauche
        int netY = bodyY + bodyH - 42;
        drawGtsPill(context, bridge, uiCanvas, bx, netY, bw, 36, 4.5f, COLOR_PILL_DARK, COLOR_GOLD);
        double net = PokeStonksGtsAlertManager.getNetProfit();
        drawScaledText(context, this.textRenderer, "Bilan GTS Net:", bx + 5, netY + 5, 0.60f, COLOR_SUBTEXT, true);
        drawScaledText(context, this.textRenderer, (net >= 0 ? "+" : "") + PokeStonksGtsAlertManager.formatMoney(net),
                bx + 5, netY + 15, 0.72f, net >= 0 ? COLOR_GREEN : COLOR_RED_URGENT, true);
        drawScaledText(context, this.textRenderer, "Alertes: " + PokeStonksGtsAlertManager.getAlerts().size(),
                bx + 5, netY + 25, 0.58f, COLOR_GOLD, true);

        // 2. Colonne Centrale : Liste des offres
        int midX = leftX + leftW + 5;
        int rightW = Math.max(152, Math.round(winW * 0.27f));
        int midW = winW - 12 - leftW - rightW - 10;
        drawGtsPill(context, bridge, uiCanvas, midX, bodyY, midW, bodyH, 6.0f, COLOR_PILL_BG, COLOR_PILL_BORDER);

        List<FullOffer> filtered = getFilteredOffers();
        int rowH = 26;
        int maxRows = Math.max(1, (bodyH - 10) / (rowH + 2));
        if (listScroll > Math.max(0, filtered.size() - maxRows)) {
            listScroll = Math.max(0, filtered.size() - maxRows);
        }

        if (filtered.isEmpty()) {
            String msg;
            if (!searchDraft.isBlank()) {
                msg = "Aucune offre pour \"" + searchDraft.trim() + "\" (essaie ex: \"raid\" ou \"raid shard\").";
            } else if (activeTab == 1) {
                msg = "Aucun flip >= +15% trouvé ici. Clique 'Scan 5p'.";
            } else {
                msg = marketOffers.isEmpty() ? "Chargement des offres du GTS..." : "Aucune offre ne correspond.";
            }
            drawScaledText(context, this.textRenderer, truncate(this.textRenderer, msg, midW - 16), midX + 8, bodyY + 12, 0.64f, COLOR_MUTED, true);
        } else {
            int ry = bodyY + 5;
            int rx = midX + 5;
            int rw = midW - 10;
            for (int i = listScroll; i < Math.min(filtered.size(), listScroll + maxRows); i++) {
                FullOffer o = filtered.get(i);
                GtsListing l = o.listing();
                boolean sel = l.getListingUid().equals(selectedUid);
                boolean hov = mouseX >= rx && mouseX < rx + rw && mouseY >= ry && mouseY < ry + rowH;
                if (hov) hoveredRowOffer = o;
                int border = sel ? COLOR_WHITE : (o.alertMatch() ? COLOR_GREEN
                        : (o.flip() != null ? (o.flip().roiPct() >= 40.0 ? COLOR_GREEN : COLOR_GOLD) : COLOR_PILL_BORDER));
                drawGtsPill(context, bridge, uiCanvas, rx, ry, rw, rowH, 4.5f,
                        sel ? 0xFF1A4272 : (hov ? 0xFF153763 : COLOR_PILL_DARK), border);

                // Icône item/Pokémon
                if (o.icon() != null && !o.icon().isEmpty()) {
                    context.drawItem(o.icon(), rx + 3, ry + 5);
                }

                // Nom + Quantité + Vendeur
                String title = l.getDisplayName() + (l.getQuantity() > 1 ? " x" + l.getQuantity() : "");
                String priceStr = PokeStonksGtsAlertManager.formatMoney(l.getTotalPrice());
                int pw = Math.round(this.textRenderer.getWidth(priceStr) * 0.68f);
                drawScaledText(context, this.textRenderer, truncate(this.textRenderer, title, rw - 30 - pw),
                        rx + 22, ry + 4, 0.68f, COLOR_WHITE, true);
                drawScaledText(context, this.textRenderer, priceStr,
                        rx + rw - 5 - pw, ry + 4, 0.68f, COLOR_GOLD, true);

                // Ligne 2 : Vendeur + Badge Flip/Alerte
                String sub = (o.seller().isEmpty() ? "" : o.seller() + " · ") + o.timeLeft();
                String badge = o.alertMatch() ? "★ ALERTE"
                        : (o.flip() != null ? ("+" + Math.round(o.flip().roiPct()) + "% (+" + PokeStonksGtsAlertManager.formatMoney(o.flip().totalProfit()) + ")") : "");
                int bgw = badge.isEmpty() ? 0 : Math.round(this.textRenderer.getWidth(badge) * 0.60f);
                drawScaledText(context, this.textRenderer, truncate(this.textRenderer, sub, rw - 30 - bgw),
                        rx + 22, ry + 15, 0.58f, COLOR_SUBTEXT, true);
                if (!badge.isEmpty()) {
                    drawScaledText(context, this.textRenderer, badge,
                            rx + rw - 5 - bgw, ry + 15, 0.60f,
                            (o.alertMatch() || (o.flip() != null && o.flip().roiPct() >= 40.0)) ? COLOR_GREEN : COLOR_GOLD, true);
                }
                ry += rowH + 2;
            }
        }

        // 3. Colonne Droite : Courbe 30j + Stats + Acheter + Créer Alerte
        int rightX = midX + midW + 5;
        drawGtsPill(context, bridge, uiCanvas, rightX, bodyY, rightW, bodyH, 6.0f, COLOR_PILL_BG, theme.accent);

        FullOffer selected = findSelectedOffer(filtered);
        if (selected == null) {
            drawScaledText(context, this.textRenderer, "Clique sur une offre", rightX + 12, bodyY + 14, 0.66f, COLOR_MUTED, true);
            drawScaledText(context, this.textRenderer, "pour voir sa courbe 30j", rightX + 12, bodyY + 24, 0.66f, COLOR_MUTED, true);
            drawScaledText(context, this.textRenderer, "et l'acheter en 1 clic.", rightX + 12, bodyY + 34, 0.66f, COLOR_MUTED, true);
            return;
        }

        GtsListing l = selected.listing();
        PriceStats stats = repository != null ? repository.getStats30Days(l.getKey()) : PriceStats.EMPTY;

        // Zone graphe 30j haute lisibilité
        int cx = rightX + 6;
        int cy = bodyY + 6;
        int cw = rightW - 12;
        int ch = Math.max(88, Math.round(bodyH * 0.36f));
        drawGtsPill(context, bridge, uiCanvas, cx, cy, cw, ch, 5.0f, 0xEE05101F, theme.pillBorder);
        renderMiniChart(context, cx, cy, cw, ch, stats, mouseX, mouseY);

        int iy = cy + ch + 5;
        boolean isFav = isFavoriteKey(l.getKey().getValue());
        drawScaledText(context, this.textRenderer, truncate(this.textRenderer, l.getDisplayName(), cw - 18),
                cx, iy, 0.70f, COLOR_WHITE, true);
        drawMiniBtn(context, bridge, uiCanvas, cx + cw - 14, iy - 2, 14, 12,
                isFav ? "★" : "☆", mouseX, mouseY, isFav ? COLOR_GOLD : COLOR_SUBTEXT);
        drawScaledText(context, this.textRenderer,
                PokeStonksGtsAlertManager.formatMoney(l.getUnitPrice()) + "/u · x" + l.getQuantity(),
                cx, iy + 10, 0.62f, COLOR_GOLD, true);

        double avg = (stats != null && stats.hasData()) ? stats.average30d() : l.getUnitPrice();
        double min = (stats != null && stats.hasData()) ? stats.min30d() : l.getUnitPrice();
        double max = (stats != null && stats.hasData()) ? stats.max30d() : l.getUnitPrice();
        drawScaledText(context, this.textRenderer, "Moy 30j: " + PokeStonksGtsAlertManager.formatMoney(avg), cx, iy + 22, 0.60f, COLOR_WHITE, true);
        drawScaledText(context, this.textRenderer, "Min: " + PokeStonksGtsAlertManager.formatMoney(min) + " · Max: " + PokeStonksGtsAlertManager.formatMoney(max),
                cx, iy + 31, 0.54f, COLOR_SUBTEXT, true);

        int cmpY = iy + 42;
        if (stats != null && stats.hasData() && l.getUnitPrice() > 0) {
            double profit = (avg - l.getUnitPrice()) * l.getQuantity();
            double roi = ((avg - l.getUnitPrice()) / l.getUnitPrice()) * 100.0;
            String sign = profit >= 0 ? "+" : "";
            drawScaledText(context, this.textRenderer,
                    "Revente: " + sign + PokeStonksGtsAlertManager.formatMoney(profit) + " (" + sign + Math.round(roi) + "%)",
                    cx, iy + 41, 0.58f, profit >= 0 ? COLOR_GREEN : COLOR_RED_URGENT, true);
            cmpY = iy + 52;
        }

        // Comparateur en direct des moins chers pour cet item/Pokémon
        int buyY = bodyY + bodyH - 38;
        List<FullOffer> cheapest = findCheapestSameOffers(l.getKey(), 3);
        if (!cheapest.isEmpty() && cmpY + 20 < buyY) {
            drawScaledText(context, this.textRenderer, "Moins chers en ligne:", cx, cmpY, 0.54f, COLOR_GOLD, true);
            int cyRow = cmpY + 9;
            for (int k = 0; k < cheapest.size() && cyRow + 9 < buyY; k++) {
                FullOffer co = cheapest.get(k);
                boolean isCur = co.listing().getListingUid().equals(l.getListingUid());
                String line = (isCur ? "▶ " : "#" + (k + 1) + " ")
                        + PokeStonksGtsAlertManager.formatMoney(co.listing().getUnitPrice()) + "/u"
                        + (co.seller().isEmpty() ? "" : " · " + co.seller());
                drawScaledText(context, this.textRenderer, truncate(this.textRenderer, line, cw),
                        cx, cyRow, 0.52f, isCur ? COLOR_GREEN : COLOR_SUBTEXT, true);
                cyRow += 9;
            }
        }

        // Boutons Acheter, Alerte & MP Vendeur
        drawBtn(context, bridge, uiCanvas, cx, buyY, cw, 16,
                confirmBuy ? "⚠ Confirmer Achat !" : ("✓ Acheter " + PokeStonksGtsAlertManager.formatMoney(l.getTotalPrice())),
                mouseX, mouseY, true);
        int alertBtnW = cw - 52;
        drawBtn(context, bridge, uiCanvas, cx, buyY + 19, alertBtnW, 14,
                "+ Alerte Prix", mouseX, mouseY, false);
        drawMiniBtn(context, bridge, uiCanvas, cx + alertBtnW + 4, buyY + 19, 48, 14,
                "✉ MP", mouseX, mouseY, selected.seller().isEmpty() ? COLOR_MUTED : theme.accent);
    }

    private void renderAlertsAndProfit(DrawContext context, HudCanvasBridge bridge, Object uiCanvas, PokeStonksTheme theme,
                                       int wx, int bodyY, int winW, int bodyH, int mouseX, int mouseY) {
        int leftW = 176;
        int leftX = wx + 6;
        int rightX = leftX + leftW + 6;
        int rightW = winW - 18 - leftW;

        // Colonne Gauche : Alertes Prix
        drawGtsPill(context, bridge, uiCanvas, leftX, bodyY, leftW, bodyH, 6.0f, COLOR_PILL_BG, COLOR_PILL_BORDER);
        drawScaledText(context, this.textRenderer, "Alertes Prix (Sniper)", leftX + 6, bodyY + 6, 0.72f, COLOR_GOLD, true);

        int qx = leftX + 6;
        int qw = leftW - 12;
        drawGtsPill(context, bridge, uiCanvas, qx, bodyY + 18, qw, 15, 4.0f, COLOR_PILL_DARK,
                alertActiveField == 0 ? theme.accent : COLOR_PILL_BORDER);
        String qTxt = alertQueryDraft.isEmpty() ? "Mot-clé (ex: Master Ball)" : alertQueryDraft;
        if (alertActiveField == 0 && (System.currentTimeMillis() / 500L) % 2L == 0L) qTxt += "_";
        drawScaledText(context, this.textRenderer, truncate(this.textRenderer, qTxt, qw - 8),
                qx + 4, bodyY + 22, 0.64f, alertQueryDraft.isEmpty() ? COLOR_MUTED : COLOR_WHITE, true);

        int pw = qw - 46;
        drawGtsPill(context, bridge, uiCanvas, qx, bodyY + 36, pw, 15, 4.0f, COLOR_PILL_DARK,
                alertActiveField == 1 ? theme.accent : COLOR_PILL_BORDER);
        String pTxt = alertPriceDraft.isEmpty() ? "Prix max ($)" : alertPriceDraft + " $";
        if (alertActiveField == 1 && (System.currentTimeMillis() / 500L) % 2L == 0L) pTxt += "_";
        drawScaledText(context, this.textRenderer, truncate(this.textRenderer, pTxt, pw - 8),
                qx + 4, bodyY + 40, 0.64f, alertPriceDraft.isEmpty() ? COLOR_MUTED : COLOR_WHITE, true);

        drawGtsPill(context, bridge, uiCanvas, qx + pw + 4, bodyY + 36, 42, 15, 4.0f, COLOR_PILL_DARK, COLOR_GOLD);
        drawScaledText(context, this.textRenderer, alertUnitMode ? "Unité" : "Lot", qx + pw + 12, bodyY + 40, 0.62f, COLOR_GOLD, true);

        drawBtn(context, bridge, uiCanvas, qx, bodyY + 54, qw, 15, "+ Ajouter l'alerte", mouseX, mouseY, false);

        List<GtsPriceAlert> alerts = PokeStonksGtsAlertManager.getAlerts();
        int listY = bodyY + 73;
        int rowH = 20;
        int maxRows = Math.max(1, (bodyY + bodyH - 6 - listY) / (rowH + 2));
        int ry = listY;
        for (int i = alertScroll; i < Math.min(alerts.size(), alertScroll + maxRows); i++) {
            GtsPriceAlert a = alerts.get(i);
            drawGtsPill(context, bridge, uiCanvas, qx, ry, qw, rowH, 4.0f, COLOR_PILL_DARK,
                    a.enabled ? COLOR_GREEN : COLOR_PILL_BORDER);
            drawScaledText(context, this.textRenderer, truncate(this.textRenderer, a.query, qw - 46),
                    qx + 4, ry + 3, 0.66f, a.enabled ? COLOR_WHITE : COLOR_MUTED, true);
            drawScaledText(context, this.textRenderer, "≤ " + PokeStonksGtsAlertManager.formatMoney(a.maxPrice) + (a.unitPriceMode ? "/u" : " lot"),
                    qx + 4, ry + 11, 0.58f, a.enabled ? COLOR_GOLD : COLOR_MUTED, true);
            drawGtsPill(context, bridge, uiCanvas, qx + qw - 36, ry + 3, 20, 14, 3.0f,
                    a.enabled ? 0xFF165031 : 0xFF3A1A1E, a.enabled ? COLOR_GREEN : COLOR_RED_URGENT);
            drawScaledText(context, this.textRenderer, a.enabled ? "ON" : "OFF", qx + qw - 33, ry + 7, 0.56f, COLOR_WHITE, true);
            drawGtsPill(context, bridge, uiCanvas, qx + qw - 14, ry + 3, 12, 14, 3.0f, 0xFF5A1820, COLOR_RED_URGENT);
            drawScaledText(context, this.textRenderer, "✕", qx + qw - 11, ry + 7, 0.58f, COLOR_WHITE, true);
            ry += rowH + 2;
        }

        // Colonne Droite : Bilan + Historique Achats/Ventes
        drawGtsPill(context, bridge, uiCanvas, rightX, bodyY, rightW, bodyH, 6.0f, COLOR_PILL_BG, COLOR_PILL_BORDER);
        double earned = PokeStonksGtsAlertManager.getTotalEarned();
        double spent = PokeStonksGtsAlertManager.getTotalSpent();
        double net = earned - spent;

        int sumY = bodyY + 6;
        drawGtsPill(context, bridge, uiCanvas, rightX + 6, sumY, rightW - 12, 24, 4.5f, COLOR_PILL_DARK, COLOR_GOLD);
        drawScaledText(context, this.textRenderer, "Gagné: +" + PokeStonksGtsAlertManager.formatMoney(earned),
                rightX + 12, sumY + 4, 0.66f, COLOR_GREEN, true);
        drawScaledText(context, this.textRenderer, "Dépensé: -" + PokeStonksGtsAlertManager.formatMoney(spent),
                rightX + 12, sumY + 14, 0.66f, COLOR_RED_URGENT, true);
        String netStr = "Net: " + (net >= 0 ? "+" : "") + PokeStonksGtsAlertManager.formatMoney(net);
        int nw = Math.round(this.textRenderer.getWidth(netStr) * 0.70f);
        drawScaledText(context, this.textRenderer, netStr, rightX + rightW - 14 - nw, sumY + 9, 0.70f,
                net >= 0 ? COLOR_GREEN : COLOR_RED_URGENT, true);

        List<TopProfitItem> topItems = PokeStonksGtsAlertManager.getTopProfitableItems(3);
        int topY = sumY + 28;
        if (!topItems.isEmpty()) {
            drawScaledText(context, this.textRenderer, "★ Top Rentabilité", rightX + 8, topY, 0.62f, COLOR_GOLD, true);
            int tyTop = topY + 10;
            for (int k = 0; k < topItems.size(); k++) {
                TopProfitItem item = topItems.get(k);
                String amtStr = (item.netAmount() >= 0 ? "+" : "") + PokeStonksGtsAlertManager.formatMoney(item.netAmount()) + " (" + item.count() + "x)";
                int awTop = Math.round(this.textRenderer.getWidth(amtStr) * 0.58f);
                drawScaledText(context, this.textRenderer,
                        truncate(this.textRenderer, "#" + (k + 1) + " " + item.label(), rightW - 24 - awTop),
                        rightX + 10, tyTop, 0.58f, COLOR_WHITE, true);
                drawScaledText(context, this.textRenderer, amtStr,
                        rightX + rightW - 10 - awTop, tyTop, 0.58f,
                        item.netAmount() >= 0 ? COLOR_GREEN : COLOR_RED_URGENT, true);
                tyTop += 10;
            }
        }

        int txHeaderY = topItems.isEmpty() ? (sumY + 29) : (topY + 13 + topItems.size() * 10);
        drawScaledText(context, this.textRenderer, "Historique Achats / Ventes", rightX + 8, txHeaderY, 0.68f, COLOR_GOLD, true);
        drawGtsPill(context, bridge, uiCanvas, rightX + rightW - 42, txHeaderY - 2, 36, 12, 3.0f, 0xFF4A1820, COLOR_RED_URGENT);
        drawScaledText(context, this.textRenderer, "Vider", rightX + rightW - 34, txHeaderY + 1, 0.58f, COLOR_WHITE, true);

        List<GtsTransaction> txs = PokeStonksGtsAlertManager.getTransactions();
        int ty = txHeaderY + 13;
        int maxTx = Math.max(1, (bodyY + bodyH - 6 - ty) / 17);
        for (int i = txScroll; i < Math.min(txs.size(), txScroll + maxTx); i++) {
            GtsTransaction txItem = txs.get(i);
            drawGtsPill(context, bridge, uiCanvas, rightX + 6, ty, rightW - 12, 15, 3.5f,
                    COLOR_PILL_DARK, txItem.sale() ? COLOR_GREEN : COLOR_RED_URGENT);
            String amt = (txItem.sale() ? "+" : "-") + PokeStonksGtsAlertManager.formatMoney(txItem.amount());
            int aw = Math.round(this.textRenderer.getWidth(amt) * 0.62f);
            String left = "[" + txItem.timeLabel() + "] " + txItem.label();
            drawScaledText(context, this.textRenderer, truncate(this.textRenderer, left, rightW - 28 - aw),
                    rightX + 10, ty + 4.5f, 0.62f, COLOR_WHITE, true);
            drawScaledText(context, this.textRenderer, amt, rightX + rightW - 12 - aw, ty + 4.5f, 0.62f,
                    txItem.sale() ? COLOR_GREEN : COLOR_RED_URGENT, true);
            ty += 17;
        }
    }

    private void renderMySalesTab(DrawContext context, HudCanvasBridge bridge, Object uiCanvas, PokeStonksTheme theme,
                                  int wx, int bodyY, int winW, int bodyH, int mouseX, int mouseY) {
        int colW = (winW - 18) / 2;
        int leftX = wx + 6;
        int rightX = leftX + colW + 6;

        drawGtsPill(context, bridge, uiCanvas, leftX, bodyY, colW, bodyH, 6.0f, COLOR_PILL_BG, COLOR_PILL_BORDER);
        drawScaledText(context, this.textRenderer, "Mes ventes en cours (" + myActiveSales.size() + ")",
                leftX + 8, bodyY + 6, 0.70f, COLOR_GOLD, true);
        drawBtn(context, bridge, uiCanvas, leftX + colW - 86, bodyY + 4, 80, 14, "+ Vendre (GTS)", mouseX, mouseY, true);

        int sy = bodyY + 24;
        for (int i = 0; i < Math.min(8, myActiveSales.size()); i++) {
            MyOffer m = myActiveSales.get(i);
            drawGtsPill(context, bridge, uiCanvas, leftX + 6, sy, colW - 12, 22, 4.0f, COLOR_PILL_DARK, COLOR_PILL_BORDER);
            drawScaledText(context, this.textRenderer, truncate(this.textRenderer, m.name() + " · " + PokeStonksGtsAlertManager.formatMoney(m.price()), colW - 64),
                    leftX + 10, sy + 7, 0.64f, COLOR_WHITE, true);
            drawGtsPill(context, bridge, uiCanvas, leftX + colW - 50, sy + 4, 40, 14, 3.0f, 0xFF5A1820, COLOR_RED_URGENT);
            drawScaledText(context, this.textRenderer, "Retirer", leftX + colW - 44, sy + 8, 0.58f, COLOR_WHITE, true);
            sy += 24;
        }

        drawGtsPill(context, bridge, uiCanvas, rightX, bodyY, colW, bodyH, 6.0f, COLOR_PILL_BG, COLOR_PILL_BORDER);
        drawScaledText(context, this.textRenderer, "Offres expirées (" + myExpiredSales.size() + ")",
                rightX + 8, bodyY + 6, 0.70f, COLOR_GOLD, true);
        drawBtn(context, bridge, uiCanvas, rightX + colW - 86, bodyY + 4, 80, 14, "Tout récupérer", mouseX, mouseY, false);

        int ey = bodyY + 24;
        for (int i = 0; i < Math.min(8, myExpiredSales.size()); i++) {
            MyOffer m = myExpiredSales.get(i);
            drawGtsPill(context, bridge, uiCanvas, rightX + 6, ey, colW - 12, 22, 4.0f, COLOR_PILL_DARK, COLOR_GOLD);
            drawScaledText(context, this.textRenderer, truncate(this.textRenderer, m.name(), colW - 68),
                    rightX + 10, ey + 7, 0.64f, COLOR_WHITE, true);
            drawGtsPill(context, bridge, uiCanvas, rightX + colW - 56, ey + 4, 46, 14, 3.0f, 0xFF165031, COLOR_GREEN);
            drawScaledText(context, this.textRenderer, "Récupérer", rightX + colW - 52, ey + 8, 0.56f, COLOR_WHITE, true);
            ey += 24;
        }
    }

    private void renderSellTab(DrawContext context, HudCanvasBridge bridge, Object uiCanvas, PokeStonksTheme theme,
                               int wx, int bodyY, int winW, int bodyH, int mouseX, int mouseY) {
        int leftW = Math.round((winW - 18) * 0.54f);
        int leftX = wx + 6;
        int rightX = leftX + leftW + 6;
        int rightW = winW - 18 - leftW;

        // Colonne Gauche : Sélection Pokémon (6 slots) + Objets de l'inventaire
        drawGtsPill(context, bridge, uiCanvas, leftX, bodyY, leftW, bodyH, 6.0f, COLOR_PILL_BG, COLOR_PILL_BORDER);
        drawScaledText(context, this.textRenderer, "1. Choisir un Pokémon de l'équipe :", leftX + 8, bodyY + 6, 0.68f, COLOR_GOLD, true);

        var partyMembers = com.pokeisland.gts.hud.PokeStonksPartyTracker.getSnapshot(false).members();
        int pSlotW = (leftW - 16 - 10) / 3;
        int pSlotH = 26;
        for (int i = 0; i < 6; i++) {
            int col = i % 3;
            int row = i / 3;
            int sx = leftX + 8 + col * (pSlotW + 5);
            int sy = bodyY + 18 + row * (pSlotH + 4);
            boolean sel = !sellModeItem && sellPartySlot == i;
            drawGtsPill(context, bridge, uiCanvas, sx, sy, pSlotW, pSlotH, 4.0f,
                    sel ? 0xFF1A4272 : COLOR_PILL_DARK, sel ? COLOR_GREEN : COLOR_PILL_BORDER);
            if (i < partyMembers.size()) {
                var pm = partyMembers.get(i);
                if (pm.icon() != null && !pm.icon().isEmpty()) {
                    context.drawItem(pm.icon(), sx + 2, sy + 5);
                }
                drawScaledText(context, this.textRenderer, truncate(this.textRenderer, pm.name(), pSlotW - 22),
                        sx + 20, sy + 4, 0.60f, pm.shiny() ? COLOR_GOLD : COLOR_WHITE, true);
                drawScaledText(context, this.textRenderer, "Nv." + pm.level(), sx + 20, sy + 14, 0.56f, COLOR_SUBTEXT, true);
            } else {
                drawScaledText(context, this.textRenderer, "Vide", sx + 12, sy + 9, 0.58f, COLOR_MUTED, true);
            }
        }

        int invTitleY = bodyY + 80;
        drawScaledText(context, this.textRenderer, "Ou choisir un Objet de l'inventaire :", leftX + 8, invTitleY, 0.68f, COLOR_GOLD, true);
        List<Integer> nonEmptySlots = getNonEmptyInvSlots();
        int iSlotSize = 24;
        int iGap = 4;
        int cols = Math.max(4, (leftW - 16) / (iSlotSize + iGap));
        int invY = invTitleY + 12;
        int maxInvRows = Math.max(1, (bodyY + bodyH - 8 - invY) / (iSlotSize + iGap));
        int startIdx = sellInvScroll * cols;
        for (int idx = 0; idx < maxInvRows * cols; idx++) {
            int listIdx = startIdx + idx;
            if (listIdx >= nonEmptySlots.size()) break;
            int slot = nonEmptySlots.get(listIdx);
            ItemStack st = this.client.player.getInventory().main.get(slot);
            int c = idx % cols;
            int r = idx / cols;
            int sx = leftX + 8 + c * (iSlotSize + iGap);
            int sy = invY + r * (iSlotSize + iGap);
            boolean sel = sellModeItem && sellInvSlot == slot;
            drawGtsPill(context, bridge, uiCanvas, sx, sy, iSlotSize, iSlotSize, 4.0f,
                    sel ? 0xFF1A4272 : COLOR_PILL_DARK, sel ? COLOR_GREEN : COLOR_PILL_BORDER);
            context.drawItem(st, sx + 4, sy + 4);
            if (st.getCount() > 1) {
                String cnt = String.valueOf(st.getCount());
                int cw = Math.round(this.textRenderer.getWidth(cnt) * 0.55f);
                drawScaledText(context, this.textRenderer, cnt, sx + iSlotSize - 2 - cw, sy + iSlotSize - 7, 0.55f, COLOR_GOLD, true);
            }
        }

        // Colonne Droite : Prix, Quantité, Estimation 30j & Mise en vente
        drawGtsPill(context, bridge, uiCanvas, rightX, bodyY, rightW, bodyH, 6.0f, COLOR_PILL_BG, theme.accent);
        drawScaledText(context, this.textRenderer, "2. Paramètres de vente", rightX + 8, bodyY + 8, 0.72f, theme.accent, true);

        int px = rightX + 8;
        int pw = rightW - 16;
        String selName = "Aucune sélection";
        PriceStats estStats = PriceStats.EMPTY;
        int maxQty = 1;
        if (sellModeItem && sellInvSlot >= 0 && this.client != null && this.client.player != null) {
            ItemStack st = this.client.player.getInventory().main.get(sellInvSlot);
            if (!st.isEmpty()) {
                selName = st.getName().getString() + " (x" + st.getCount() + ")";
                maxQty = st.getCount();
                if (repository != null) {
                    estStats = repository.getStats30Days(NormalizedKey.forItem(Registries.ITEM.getId(st.getItem()).toString()));
                }
            }
        } else if (!sellModeItem && sellPartySlot >= 0 && sellPartySlot < partyMembers.size()) {
            var pm = partyMembers.get(sellPartySlot);
            selName = pm.name() + " Nv." + pm.level() + (pm.shiny() ? " ★" : "");
            if (repository != null) {
                estStats = repository.getStats30Days(NormalizedKey.forPokemon(pm.name(), pm.shiny(), "default"));
            }
        }

        drawGtsPill(context, bridge, uiCanvas, px, bodyY + 22, pw, 22, 4.5f, COLOR_PILL_DARK, COLOR_GOLD);
        drawScaledText(context, this.textRenderer, truncate(this.textRenderer, selName, pw - 10),
                px + 5, bodyY + 29, 0.68f, COLOR_WHITE, true);

        // Estimation cours 30j
        int estY = bodyY + 50;
        if (estStats != null && estStats.hasData()) {
            drawScaledText(context, this.textRenderer, "Cours 30j: Moy " + PokeStonksGtsAlertManager.formatMoney(estStats.average30d()) + "/u",
                    px, estY, 0.62f, COLOR_GREEN, true);
            drawScaledText(context, this.textRenderer, "Min " + PokeStonksGtsAlertManager.formatMoney(estStats.min30d())
                    + " · Max " + PokeStonksGtsAlertManager.formatMoney(estStats.max30d()), px, estY + 9, 0.56f, COLOR_SUBTEXT, true);
        } else {
            drawScaledText(context, this.textRenderer, "Cours 30j: Aucune vente observée", px, estY, 0.60f, COLOR_MUTED, true);
        }

        // Champ Prix Total
        int priceY = bodyY + 74;
        drawScaledText(context, this.textRenderer, "Prix de vente total ($) :", px, priceY, 0.64f, COLOR_SUBTEXT, true);
        drawGtsPill(context, bridge, uiCanvas, px, priceY + 10, pw, 17, 4.0f, COLOR_PILL_DARK,
                sellActiveField == 0 ? theme.accent : COLOR_PILL_BORDER);
        String spTxt = sellPriceDraft.isEmpty() ? "Ex: 50000" : sellPriceDraft + " $";
        if (sellActiveField == 0 && (System.currentTimeMillis() / 500L) % 2L == 0L) spTxt += "_";
        drawScaledText(context, this.textRenderer, spTxt, px + 5, priceY + 15, 0.68f, sellPriceDraft.isEmpty() ? COLOR_MUTED : COLOR_WHITE, true);

        // Champ Quantité (si objet)
        int qtyY = priceY + 34;
        if (sellModeItem) {
            drawScaledText(context, this.textRenderer, "Quantité (max " + maxQty + ") :", px, qtyY, 0.64f, COLOR_SUBTEXT, true);
            drawGtsPill(context, bridge, uiCanvas, px, qtyY + 10, pw, 17, 4.0f, COLOR_PILL_DARK,
                    sellActiveField == 1 ? theme.accent : COLOR_PILL_BORDER);
            String sqTxt = sellQtyDraft;
            if (sellActiveField == 1 && (System.currentTimeMillis() / 500L) % 2L == 0L) sqTxt += "_";
            drawScaledText(context, this.textRenderer, sqTxt, px + 5, qtyY + 15, 0.68f, COLOR_WHITE, true);
        }

        // Auto-tarification (Moy 30j -5% / Aligner moins cher)
        int sellBtnY = bodyY + bodyH - 24;
        int autoY = sellBtnY - 19;
        int autoBtnW = (pw - 4) / 2;
        NormalizedKey sellKey = resolveSelectedSellKey();
        double avg30 = (repository != null && sellKey != null) ? repository.getStats30Days(sellKey).average30d() : 0.0;
        double minLive = findCheapestMarketUnitPrice(sellKey);
        drawBtn(context, bridge, uiCanvas, px, autoY, autoBtnW, 15,
                avg30 > 0 ? ("Moy -5%: " + PokeStonksGtsAlertManager.formatMoney(avg30 * 0.95)) : "Moy -5%: --",
                mouseX, mouseY, avg30 > 0);
        drawBtn(context, bridge, uiCanvas, px + autoBtnW + 4, autoY, autoBtnW, 15,
                minLive > 0 ? ("Aligner: " + PokeStonksGtsAlertManager.formatMoney(Math.max(1, minLive - 1))) : "Aligner: --",
                mouseX, mouseY, minLive > 0);

        // Bouton Mettre en vente
        double sellPrice = parseDoubleSafe(sellPriceDraft);
        boolean canSell = sellPrice > 0 && (!sellModeItem ? sellPartySlot < partyMembers.size() : sellInvSlot >= 0);
        drawBtn(context, bridge, uiCanvas, px, sellBtnY, pw, 18,
                sellModeItem ? "✓ Mettre l'objet en vente" : "✓ Mettre le Pokémon en vente",
                mouseX, mouseY, canSell);
    }

    private List<Integer> getNonEmptyInvSlots() {
        List<Integer> out = new ArrayList<>();
        if (this.client == null || this.client.player == null) return out;
        var main = this.client.player.getInventory().main;
        for (int i = 0; i < main.size(); i++) {
            if (!main.get(i).isEmpty()) out.add(i);
        }
        return out;
    }

    private void renderMiniChart(DrawContext context, int chartX, int chartY, int chartW, int chartH, PriceStats stats,
                                 int mouseX, int mouseY) {
        if (stats == null || !stats.hasData()) {
            drawScaledText(context, this.textRenderer, "1er relevé enregistré", chartX + 16, chartY + chartH / 2 - 4, 0.62f, COLOR_MUTED, true);
            return;
        }
        List<PricePoint> points = stats.points();
        int px0 = chartX + 5;
        int py0 = chartY + 11;
        int pw = Math.max(10, chartW - 10);
        int ph = Math.max(10, chartH - 22);

        double minV = stats.min30d();
        double maxV = stats.max30d();
        double range = maxV - minV;
        if (range < 0.0001) {
            range = Math.max(1.0, maxV * 0.2);
            minV = Math.max(0.0, maxV - range / 2.0);
        }

        // Grille horizontale légère (25%, 50%, 75%)
        for (int g = 1; g <= 3; g++) {
            int gy = py0 + Math.round(ph * (g / 4.0f));
            context.fill(px0, gy, px0 + pw, gy + 1, 0x22FFFFFF);
        }

        drawScaledText(context, this.textRenderer, "Max " + PokeStonksGtsAlertManager.formatMoney(maxV), chartX + 4, chartY + 2, 0.55f, COLOR_RED_URGENT, true);
        String minLbl = "Min " + PokeStonksGtsAlertManager.formatMoney(minV);
        int mlw = Math.round(this.textRenderer.getWidth(minLbl) * 0.55f);
        drawScaledText(context, this.textRenderer, minLbl, chartX + chartW - 4 - mlw, chartY + chartH - 8, 0.55f, COLOR_GREEN, true);
        drawScaledText(context, this.textRenderer, points.size() + " relevés", chartX + 4, chartY + chartH - 8, 0.55f, COLOR_SUBTEXT, true);

        double avgNorm = Math.max(0.0, Math.min(1.0, (stats.average30d() - minV) / range));
        int avgY = py0 + ph - (int) Math.round(avgNorm * ph);
        for (int x = px0; x < px0 + pw; x += 5) {
            context.fill(x, avgY, Math.min(px0 + pw, x + 3), avgY + 1, 0xAAFFE74B);
        }

        // Regroupe les points bruts en <= 12 paliers moyennés pour obtenir une vraie courbe lisse et arrondie
        int rawCount = points.size();
        int bucketCount = Math.min(12, rawCount);
        double[] bVals = new double[bucketCount];
        double[] bLocMin = new double[bucketCount];
        double[] bLocMax = new double[bucketCount];
        int[] bCounts = new int[bucketCount];
        for (int b = 0; b < bucketCount; b++) {
            int start = (int) Math.floor((double) b * rawCount / bucketCount);
            int end = Math.max(start + 1, (int) Math.floor((double) (b + 1) * rawCount / bucketCount));
            double sum = 0.0;
            double locMin = Double.MAX_VALUE;
            double locMax = -Double.MAX_VALUE;
            for (int j = start; j < end; j++) {
                double p = points.get(j).unitPrice;
                sum += p;
                if (p < locMin) locMin = p;
                if (p > locMax) locMax = p;
            }
            int cnt = end - start;
            bVals[b] = sum / cnt;
            bLocMin[b] = locMin;
            bLocMax[b] = locMax;
            bCounts[b] = cnt;
        }

        double bMin = bVals[0];
        double bMax = bVals[0];
        for (double v : bVals) {
            if (v < bMin) bMin = v;
            if (v > bMax) bMax = v;
        }
        double bRange = bMax - bMin;
        if (bRange < 0.0001) {
            bRange = Math.max(1.0, bMax * 0.2);
            bMin = Math.max(0.0, bMax - bRange / 2.0);
        }

        float[] px = new float[bucketCount];
        float[] py = new float[bucketCount];
        for (int i = 0; i < bucketCount; i++) {
            float xr = (bucketCount == 1) ? 0.5f : (float) i / (float) (bucketCount - 1);
            double yr = Math.max(0.0, Math.min(1.0, (bVals[i] - bMin) / bRange));
            px[i] = px0 + xr * pw;
            py[i] = py0 + ph - (float) (yr * ph);
        }

        // Courbe arrondie (Spline Catmull-Rom) + aire dégradée pour une lecture fluide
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
                    sy[k] = Math.max(py0, Math.min(py0 + ph, catmullRom(y0, y1, y2, y3, t)));
                    k++;
                }
            }
            sx[k] = px[bucketCount - 1];
            sy[k] = py[bucketCount - 1];

            int baseBottom = py0 + ph;
            for (int x = px0; x <= px0 + pw; x++) {
                float t = (float) (x - px0) / Math.max(1, pw);
                int idx = Math.min(totalPts - 1, Math.max(0, Math.round(t * (totalPts - 1))));
                int topY = Math.max(py0, Math.min(baseBottom, Math.round(sy[idx])));
                if (topY < baseBottom) {
                    context.fill(x, topY, x + 1, baseBottom, 0x26FFD11A);
                }
            }

            Matrix4f mat = context.getMatrices().peek().getPositionMatrix();
            VertexConsumer vc = context.getVertexConsumers().getBuffer(RenderLayer.getDebugLineStrip(2.6));
            for (int i = 0; i < totalPts; i++) {
                vc.vertex(mat, sx[i], sy[i], 0.0f).color(255, 209, 26, 255);
            }
            context.draw();
        }
        int hoveredIdx = -1;
        if (bucketCount > 0 && mouseX >= chartX && mouseX < chartX + chartW && mouseY >= chartY && mouseY < chartY + chartH) {
            float bestDist = Float.MAX_VALUE;
            for (int i = 0; i < bucketCount; i++) {
                float d = Math.abs(mouseX - px[i]);
                if (d < bestDist) {
                    bestDist = d;
                    hoveredIdx = i;
                }
            }
        }

        if (hoveredIdx >= 0) {
            int hcx = Math.round(px[hoveredIdx]);
            context.fill(hcx, py0, hcx + 1, py0 + ph, 0x66FFFFFF);
        }

        for (int i = 0; i < bucketCount; i++) {
            int cx = Math.round(px[i]);
            int cy = Math.round(py[i]);
            int dotCol = bVals[i] <= stats.average30d() ? COLOR_GREEN : COLOR_RED_URGENT;
            if (i == hoveredIdx) {
                context.fill(cx - 3, cy - 3, cx + 4, cy + 4, COLOR_WHITE);
                context.fill(cx - 2, cy - 2, cx + 3, cy + 3, dotCol);
            } else {
                context.fill(cx - 1, cy - 1, cx + 2, cy + 2, dotCol);
            }
        }

        if (hoveredIdx >= 0) {
            double val = bVals[hoveredIdx];
            double avg30 = stats.average30d();
            List<Text> tip = new ArrayList<>();
            tip.add(Text.literal("§6Point #" + (hoveredIdx + 1) + "/" + bucketCount + " §7(" + bCounts[hoveredIdx] + " relevé" + (bCounts[hoveredIdx] > 1 ? "s" : "") + ")"));
            tip.add(Text.literal("§fPrix moy. : §e" + PokeStonksGtsAlertManager.formatMoney(val) + "/u"));
            if (bCounts[hoveredIdx] > 1) {
                tip.add(Text.literal("§7Min: §a" + PokeStonksGtsAlertManager.formatMoney(bLocMin[hoveredIdx])
                        + " §7· Max: §c" + PokeStonksGtsAlertManager.formatMoney(bLocMax[hoveredIdx])));
            }
            if (avg30 > 0) {
                double diffPct = ((val - avg30) / avg30) * 100.0;
                String diffCol = diffPct <= 0 ? "§a" : "§c";
                String sign = diffPct > 0 ? "+" : "";
                tip.add(Text.literal(diffCol + sign + Math.round(diffPct) + "% §7vs moy. 30j (" + PokeStonksGtsAlertManager.formatMoney(avg30) + ")"));
            }
            hoveredChartTooltipLines = tip;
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

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (button != 0) return super.mouseClicked(mouseX, mouseY, button);

        int winW = Math.min(this.width - 14, 720);
        int winH = Math.min(this.height - 14, 420);
        int wx = (this.width - winW) / 2;
        int wy = (this.height - winH) / 2;

        // Fermer
        int closeX = wx + winW - 22;
        if (mouseX >= closeX && mouseX < closeX + 14 && mouseY >= wy + 8 && mouseY < wy + 23) {
            this.close();
            return true;
        }

        // GTS Classique
        int clsW = 60;
        int clsX = wx + winW - 24 - clsW - 4;
        if (mouseX >= clsX && mouseX < clsX + clsW && mouseY >= wy + 8 && mouseY < wy + 23) {
            GtsConfig.get().customGtsGui = false;
            GtsConfig.save();
            this.close();
            sendCmd("gts");
            return true;
        }

        // Onglets
        int[] tabWidths = {44, 76, 70, 56, 52};
        int tx = wx + 104;
        if (mouseY >= wy + 8 && mouseY < wy + 23) {
            for (int t = 0; t < tabWidths.length; t++) {
                if (mouseX >= tx && mouseX < tx + tabWidths[t]) {
                    activeTab = t;
                    if (t == 3) {
                        sendCmd("gts gui onglet ventes");
                    } else if (t == 4) {
                        sendCmd("gts gui onglet vendre");
                    }
                    return true;
                }
                tx += tabWidths[t] + 4;
            }
        }

        int bodyY = wy + 30;
        int footerY = wy + winH - 15;
        int bodyH = footerY - bodyY - 3;

        if (activeTab == 0 || activeTab == 1) {
            int leftW = 114;
            int leftX = wx + 6;
            int bx = leftX + 5;
            int bw = leftW - 10;
            if (mouseX >= bx && mouseX < bx + bw) {
                if (mouseY >= bodyY + 6 && mouseY < bodyY + 21) {
                    if (mouseX >= bx + bw - 14) {
                        searchDebounceTicks = 0;
                        triggerServerSearch(true);
                    } else {
                        leftActiveField = 0;
                    }
                    return true;
                }
                if (mouseY >= bodyY + 24 && mouseY < bodyY + 38) {
                    typeFilter = (typeFilter + 1) % TYPE_LABELS.length;
                    listScroll = 0;
                    return true;
                }
                if (mouseY >= bodyY + 40 && mouseY < bodyY + 54) {
                    specialFilter = (specialFilter + 1) % SPECIAL_LABELS.length;
                    listScroll = 0;
                    return true;
                }
                if (mouseY >= bodyY + 56 && mouseY < bodyY + 70) {
                    qtyFilter = (qtyFilter + 1) % QTY_LABELS.length;
                    listScroll = 0;
                    return true;
                }
                int halfW = (bw - 4) / 2;
                if (mouseY >= bodyY + 72 && mouseY < bodyY + 86) {
                    leftActiveField = (mouseX < bx + halfW + 2) ? 1 : 2;
                    return true;
                }
                if (mouseY >= bodyY + 89 && mouseY < bodyY + 103) {
                    sortMode = (sortMode + 1) % SORT_LABELS.length;
                    listScroll = 0;
                    return true;
                }
                if (mouseY >= bodyY + 105 && mouseY < bodyY + 119) {
                    if (mouseX < bx + halfW + 2) {
                        sendCmd("gts gui plus");
                    } else {
                        if (autoScanRemaining > 0) {
                            autoScanRemaining = 0;
                            autoScanTicks = 0;
                        } else {
                            autoScanRemaining = 5;
                            autoScanTicks = 18;
                        }
                    }
                    return true;
                }
                if (mouseY >= bodyY + 121 && mouseY < bodyY + 135) {
                    searchDraft = "";
                    minPriceDraft = "";
                    maxPriceDraft = "";
                    searchDebounceTicks = 0;
                    lastSentServerSearch = "";
                    typeFilter = 0;
                    specialFilter = 0;
                    qtyFilter = 0;
                    sortMode = 0;
                    listScroll = 0;
                    sendCmd("gts gui effacer");
                    return true;
                }
            }
            leftActiveField = -1;

            int midX = leftX + leftW + 5;
            int rightW = Math.max(152, Math.round(winW * 0.27f));
            int midW = winW - 12 - leftW - rightW - 10;
            List<FullOffer> filtered = getFilteredOffers();
            int rowH = 26;
            int maxRows = Math.max(1, (bodyH - 10) / (rowH + 2));
            int ry = bodyY + 5;
            int rx = midX + 5;
            int rw = midW - 10;
            if (mouseX >= rx && mouseX < rx + rw) {
                for (int i = listScroll; i < Math.min(filtered.size(), listScroll + maxRows); i++) {
                    if (mouseY >= ry && mouseY < ry + rowH) {
                        selectedUid = filtered.get(i).listing().getListingUid();
                        confirmBuy = false;
                        return true;
                    }
                    ry += rowH + 2;
                }
            }

            // Colonne droite : Favori, Acheter, Alerte, MP Vendeur
            int rightX = midX + midW + 5;
            FullOffer sel = findSelectedOffer(filtered);
            if (sel != null) {
                int cx = rightX + 6;
                int cw = rightW - 12;
                int ch = Math.max(88, Math.round(bodyH * 0.36f));
                int iy = bodyY + 6 + ch + 5;
                if (mouseX >= cx + cw - 14 && mouseX < cx + cw && mouseY >= iy - 2 && mouseY < iy + 10) {
                    toggleFavoriteKey(sel.listing().getKey().getValue());
                    return true;
                }
                int buyY = bodyY + bodyH - 38;
                if (mouseX >= cx && mouseX < cx + cw) {
                    if (mouseY >= buyY && mouseY < buyY + 16) {
                        if (!confirmBuy) {
                            confirmBuy = true;
                        } else {
                            sendCmd("gts gui acheter " + sel.listing().getListingUid());
                            confirmBuy = false;
                        }
                        return true;
                    }
                    int alertBtnW = cw - 52;
                    if (mouseY >= buyY + 19 && mouseY < buyY + 33) {
                        if (mouseX < cx + alertBtnW) {
                            PokeStonksGtsAlertManager.addAlert(sel.listing().getDisplayName(), sel.listing().getUnitPrice(), true);
                            activeTab = 2;
                            return true;
                        }
                        if (mouseX >= cx + alertBtnW + 4 && !sel.seller().isEmpty() && this.client != null) {
                            this.client.setScreen(new PokeStonksPmScreen(this, sel.seller()));
                            return true;
                        }
                    }
                }
            }
            confirmBuy = false;
        } else if (activeTab == 2) {
            int leftW = 176;
            int leftX = wx + 6;
            int qx = leftX + 6;
            int qw = leftW - 12;
            int pw = qw - 46;
            if (mouseX >= qx && mouseX < qx + qw && mouseY >= bodyY + 18 && mouseY < bodyY + 33) {
                alertActiveField = 0;
                return true;
            }
            if (mouseX >= qx && mouseX < qx + pw && mouseY >= bodyY + 36 && mouseY < bodyY + 51) {
                alertActiveField = 1;
                return true;
            }
            if (mouseX >= qx + pw + 4 && mouseX < qx + qw && mouseY >= bodyY + 36 && mouseY < bodyY + 51) {
                alertUnitMode = !alertUnitMode;
                return true;
            }
            if (mouseX >= qx && mouseX < qx + qw && mouseY >= bodyY + 54 && mouseY < bodyY + 69) {
                double maxP = parseDoubleSafe(alertPriceDraft);
                if (!alertQueryDraft.isBlank() && maxP > 0) {
                    PokeStonksGtsAlertManager.addAlert(alertQueryDraft.trim(), maxP, alertUnitMode);
                    alertQueryDraft = "";
                    alertPriceDraft = "";
                }
                return true;
            }
            List<GtsPriceAlert> alerts = PokeStonksGtsAlertManager.getAlerts();
            int ry = bodyY + 73;
            int maxRows = Math.max(1, (bodyY + bodyH - 6 - ry) / 22);
            for (int i = alertScroll; i < Math.min(alerts.size(), alertScroll + maxRows); i++) {
                GtsPriceAlert a = alerts.get(i);
                if (mouseY >= ry + 3 && mouseY < ry + 17) {
                    if (mouseX >= qx + qw - 36 && mouseX < qx + qw - 16) {
                        PokeStonksGtsAlertManager.toggleAlert(a.id);
                        return true;
                    }
                    if (mouseX >= qx + qw - 14 && mouseX < qx + qw - 2) {
                        PokeStonksGtsAlertManager.removeAlert(a.id);
                        return true;
                    }
                }
                ry += 22;
            }
            int rightX = leftX + leftW + 6;
            int rightW = winW - 18 - leftW;
            List<TopProfitItem> topItems = PokeStonksGtsAlertManager.getTopProfitableItems(3);
            int topY = bodyY + 6 + 28;
            int txHeaderY = topItems.isEmpty() ? (bodyY + 35) : (topY + 13 + topItems.size() * 10);
            if (mouseX >= rightX + rightW - 42 && mouseX < rightX + rightW - 6 && mouseY >= txHeaderY - 2 && mouseY < txHeaderY + 10) {
                PokeStonksGtsAlertManager.clearTransactions();
                txScroll = 0;
                return true;
            }
        } else if (activeTab == 3) {
            int colW = (winW - 18) / 2;
            int leftX = wx + 6;
            int rightX = leftX + colW + 6;
            if (mouseX >= leftX + colW - 86 && mouseX < leftX + colW - 6 && mouseY >= bodyY + 4 && mouseY < bodyY + 18) {
                GtsConfig.get().customGtsGui = false;
                GtsConfig.save();
                this.close();
                sendCmd("gts gui onglet vendre");
                return true;
            }
            if (mouseX >= rightX + colW - 86 && mouseX < rightX + colW - 6 && mouseY >= bodyY + 4 && mouseY < bodyY + 18) {
                sendCmd("gts gui recuperer tout");
                return true;
            }
            int sy = bodyY + 24;
            for (int i = 0; i < Math.min(8, myActiveSales.size()); i++) {
                if (mouseX >= leftX + colW - 50 && mouseX < leftX + colW - 10 && mouseY >= sy + 4 && mouseY < sy + 18) {
                    sendCmd("gts gui retirer " + myActiveSales.get(i).id());
                    return true;
                }
                sy += 24;
            }
            int ey = bodyY + 24;
            for (int i = 0; i < Math.min(8, myExpiredSales.size()); i++) {
                if (mouseX >= rightX + colW - 56 && mouseX < rightX + colW - 10 && mouseY >= ey + 4 && mouseY < ey + 18) {
                    sendCmd("gts gui recuperer " + myExpiredSales.get(i).id());
                    return true;
                }
                ey += 24;
            }
        } else if (activeTab == 4) {
            int leftW = Math.round((winW - 18) * 0.54f);
            int leftX = wx + 6;
            int rightX = leftX + leftW + 6;
            int rightW = winW - 18 - leftW;

            int pSlotW = (leftW - 16 - 10) / 3;
            int pSlotH = 26;
            for (int i = 0; i < 6; i++) {
                int col = i % 3;
                int row = i / 3;
                int sx = leftX + 8 + col * (pSlotW + 5);
                int sy = bodyY + 18 + row * (pSlotH + 4);
                if (mouseX >= sx && mouseX < sx + pSlotW && mouseY >= sy && mouseY < sy + pSlotH) {
                    sellModeItem = false;
                    sellPartySlot = i;
                    sellActiveField = 0;
                    return true;
                }
            }

            List<Integer> nonEmptySlots = getNonEmptyInvSlots();
            int iSlotSize = 24;
            int iGap = 4;
            int cols = Math.max(4, (leftW - 16) / (iSlotSize + iGap));
            int invY = bodyY + 92;
            int maxInvRows = Math.max(1, (bodyY + bodyH - 8 - invY) / (iSlotSize + iGap));
            int startIdx = sellInvScroll * cols;
            for (int idx = 0; idx < maxInvRows * cols; idx++) {
                int listIdx = startIdx + idx;
                if (listIdx >= nonEmptySlots.size()) break;
                int c = idx % cols;
                int r = idx / cols;
                int sx = leftX + 8 + c * (iSlotSize + iGap);
                int sy = invY + r * (iSlotSize + iGap);
                if (mouseX >= sx && mouseX < sx + iSlotSize && mouseY >= sy && mouseY < sy + iSlotSize) {
                    sellModeItem = true;
                    sellInvSlot = nonEmptySlots.get(listIdx);
                    sellQtyDraft = String.valueOf(this.client.player.getInventory().main.get(sellInvSlot).getCount());
                    sellActiveField = 0;
                    return true;
                }
            }

            int px = rightX + 8;
            int pw = rightW - 16;
            int priceY = bodyY + 74;
            if (mouseX >= px && mouseX < px + pw && mouseY >= priceY + 10 && mouseY < priceY + 27) {
                sellActiveField = 0;
                return true;
            }
            int qtyY = priceY + 34;
            if (sellModeItem && mouseX >= px && mouseX < px + pw && mouseY >= qtyY + 10 && mouseY < qtyY + 27) {
                sellActiveField = 1;
                return true;
            }
            int sellBtnY = bodyY + bodyH - 24;
            int autoY = sellBtnY - 19;
            int autoBtnW = (pw - 4) / 2;
            if (mouseY >= autoY && mouseY < autoY + 15 && mouseX >= px && mouseX < px + pw) {
                NormalizedKey sellKey = resolveSelectedSellKey();
                int qty = sellModeItem ? Math.max(1, (int) parseDoubleSafe(sellQtyDraft)) : 1;
                if (mouseX < px + autoBtnW + 2) {
                    double avg30 = (repository != null && sellKey != null) ? repository.getStats30Days(sellKey).average30d() : 0.0;
                    if (avg30 > 0) {
                        sellPriceDraft = String.valueOf(Math.max(1L, Math.round(avg30 * 0.95 * qty)));
                    }
                } else {
                    double minLive = findCheapestMarketUnitPrice(sellKey);
                    if (minLive > 0) {
                        sellPriceDraft = String.valueOf(Math.max(1L, Math.round(Math.max(1.0, minLive - 1.0) * qty)));
                    }
                }
                return true;
            }
            if (mouseX >= px && mouseX < px + pw && mouseY >= sellBtnY && mouseY < sellBtnY + 18) {
                long priceVal = Math.round(parseDoubleSafe(sellPriceDraft));
                if (priceVal > 0) {
                    if (sellModeItem && sellInvSlot >= 0) {
                        int maxQ = this.client.player.getInventory().main.get(sellInvSlot).getCount();
                        int qty = Math.max(1, Math.min(maxQ, (int) parseDoubleSafe(sellQtyDraft)));
                        sendCmd("gts gui vendre objet " + sellInvSlot + " " + priceVal + " " + qty);
                        sellPriceDraft = "";
                    } else if (!sellModeItem) {
                        sendCmd("gts gui vendre pokemon " + (sellPartySlot + 1) + " " + priceVal);
                        sellPriceDraft = "";
                    }
                }
                return true;
            }
        }

        return super.mouseClicked(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double horizontalAmount, double verticalAmount) {
        int dir = verticalAmount > 0 ? -1 : 1;
        if (activeTab == 0 || activeTab == 1) {
            listScroll = Math.max(0, listScroll + dir);
        } else if (activeTab == 2) {
            txScroll = Math.max(0, txScroll + dir);
        } else if (activeTab == 4) {
            sellInvScroll = Math.max(0, sellInvScroll + dir);
        }
        return true;
    }

    @Override
    public boolean charTyped(char chr, int modifiers) {
        if (chr >= 32 && chr != 127) {
            if (activeTab == 0 || activeTab == 1) {
                if (leftActiveField == 0 && searchDraft.length() < 32) {
                    searchDraft += chr;
                    listScroll = 0;
                    searchDebounceTicks = 12;
                    return true;
                }
                if (leftActiveField == 1 && Character.isDigit(chr) && minPriceDraft.length() < 12) {
                    minPriceDraft += chr;
                    listScroll = 0;
                    return true;
                }
                if (leftActiveField == 2 && Character.isDigit(chr) && maxPriceDraft.length() < 12) {
                    maxPriceDraft += chr;
                    listScroll = 0;
                    return true;
                }
            }
            if (activeTab == 2) {
                if (alertActiveField == 0 && alertQueryDraft.length() < 32) {
                    alertQueryDraft += chr;
                    return true;
                }
                if (alertActiveField == 1 && alertPriceDraft.length() < 12 && (Character.isDigit(chr) || chr == '.' || chr == ',')) {
                    alertPriceDraft += chr;
                    return true;
                }
            }
            if (activeTab == 4 && Character.isDigit(chr)) {
                if (sellActiveField == 0 && sellPriceDraft.length() < 12) {
                    sellPriceDraft += chr;
                    return true;
                }
                if (sellActiveField == 1 && sellQtyDraft.length() < 3) {
                    sellQtyDraft = sellQtyDraft.equals("0") ? String.valueOf(chr) : (sellQtyDraft + chr);
                    return true;
                }
            }
        }
        return super.charTyped(chr, modifiers);
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (keyCode == GLFW.GLFW_KEY_ESCAPE) {
            this.close();
            return true;
        }
        if (keyCode == GLFW.GLFW_KEY_BACKSPACE) {
            if (activeTab == 0 || activeTab == 1) {
                if (leftActiveField == 0 && !searchDraft.isEmpty()) {
                    searchDraft = searchDraft.substring(0, searchDraft.length() - 1);
                    listScroll = 0;
                    searchDebounceTicks = 12;
                    return true;
                }
                if (leftActiveField == 1 && !minPriceDraft.isEmpty()) {
                    minPriceDraft = minPriceDraft.substring(0, minPriceDraft.length() - 1);
                    listScroll = 0;
                    return true;
                }
                if (leftActiveField == 2 && !maxPriceDraft.isEmpty()) {
                    maxPriceDraft = maxPriceDraft.substring(0, maxPriceDraft.length() - 1);
                    listScroll = 0;
                    return true;
                }
            }
            if (activeTab == 2) {
                if (alertActiveField == 0 && !alertQueryDraft.isEmpty()) {
                    alertQueryDraft = alertQueryDraft.substring(0, alertQueryDraft.length() - 1);
                } else if (alertActiveField == 1 && !alertPriceDraft.isEmpty()) {
                    alertPriceDraft = alertPriceDraft.substring(0, alertPriceDraft.length() - 1);
                }
                return true;
            }
            if (activeTab == 4) {
                if (sellActiveField == 0 && !sellPriceDraft.isEmpty()) {
                    sellPriceDraft = sellPriceDraft.substring(0, sellPriceDraft.length() - 1);
                } else if (sellActiveField == 1 && !sellQtyDraft.isEmpty()) {
                    sellQtyDraft = sellQtyDraft.substring(0, sellQtyDraft.length() - 1);
                }
                return true;
            }
        }
        if ((keyCode == GLFW.GLFW_KEY_ENTER || keyCode == GLFW.GLFW_KEY_KP_ENTER) && (activeTab == 0 || activeTab == 1) && leftActiveField == 0) {
            searchDebounceTicks = 0;
            triggerServerSearch(true);
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    @Override
    public void close() {
        sendCmd("gts gui fermer");
        if (this.client != null) {
            this.client.setScreen(null);
        }
    }

    private void sendCmd(String cmd) {
        if (this.client != null && this.client.player != null && this.client.player.networkHandler != null) {
            this.client.player.networkHandler.sendChatCommand(cmd);
        }
    }

    private void refreshFromDataStore(boolean force) {
        if (mdsInstance == null || mdsVersionM == null) return;
        try {
            long ver = ((Number) mdsVersionM.invoke(mdsInstance)).longValue();
            if (!force && ver == lastDataVersion) return;
            lastDataVersion = ver;

            marketOffers.clear();
            int count = Math.min(500, Math.max(0, (int) parseDoubleSafe(getMdsVar("gts_nombre"))));
            List<GtsListing> rawListings = new ArrayList<>(count);
            for (int i = 1; i <= count; i++) {
                String p = "gts_" + i + "_";
                String id = getMdsVar(p + "id");
                String type = getMdsVar(p + "type");
                double price = parseDoubleSafe(getMdsVar(p + "prix"));
                if (price <= 0) continue;

                boolean isPoke = "pokemon".equalsIgnoreCase(type);
                int qty = isPoke ? 1 : Math.max(1, (int) parseDoubleSafe(getMdsVar(p + "quantite")));
                String name = resolveName(p);
                NormalizedKey key = resolveKey(p, isPoke, name);
                String uid = (!id.isEmpty() && !"0".equals(id)) ? id : (key.getValue() + "#" + i);
                GtsListing gl = new GtsListing(uid, key, name, price, qty, 0, 0, 0, 0);
                rawListings.add(gl);

                ItemStack icon = resolveIcon(p, isPoke);
                GtsFlipOpportunity flip = PokeStonksGtsAlertManager.getFlipForListing(gl, repository);
                boolean alertMatch = PokeStonksGtsAlertManager.isDealMatch(gl) != null;
                marketOffers.add(new FullOffer(gl, getMdsVar(p + "vendeur"), getMdsVar(p + "temps"), isPoke, icon, flip, alertMatch, getMdsVar(p + "infobulle")));
            }

            if (repository != null && !rawListings.isEmpty()) {
                repository.recordVisibleListings(rawListings);
                PokeStonksGtsAlertManager.checkListings(rawListings);
                PokeStonksGtsAlertManager.scanFlipOpportunities(rawListings, repository);
            }

            myActiveSales.clear();
            int myCount = Math.min(50, Math.max(0, (int) parseDoubleSafe(getMdsVar("gts_mes_nombre"))));
            for (int i = 1; i <= myCount; i++) {
                String p = "gts_mes_" + i + "_";
                String id = getMdsVar(p + "id");
                if (!id.isEmpty() && !"0".equals(id)) {
                    myActiveSales.add(new MyOffer(id, resolveName(p), parseDoubleSafe(getMdsVar(p + "prix")),
                            Math.max(1, (int) parseDoubleSafe(getMdsVar(p + "quantite"))), ItemStack.EMPTY, false));
                }
            }

            myExpiredSales.clear();
            int expCount = Math.min(50, Math.max(0, (int) parseDoubleSafe(getMdsVar("gts_exp_nombre"))));
            for (int i = 1; i <= expCount; i++) {
                String p = "gts_exp_" + i + "_";
                String id = getMdsVar(p + "id");
                if (!id.isEmpty() && !"0".equals(id)) {
                    myExpiredSales.add(new MyOffer(id, resolveName(p), parseDoubleSafe(getMdsVar(p + "prix")),
                            Math.max(1, (int) parseDoubleSafe(getMdsVar(p + "quantite"))), ItemStack.EMPTY, true));
                }
            }
        } catch (Throwable ignored) {
        }
    }

    private List<FullOffer> getFilteredOffers() {
        String normQ = normalize(searchDraft);
        double minP = parseDoubleSafe(minPriceDraft);
        double maxP = parseDoubleSafe(maxPriceDraft);
        List<FullOffer> out = new ArrayList<>();
        for (FullOffer o : marketOffers) {
            if (activeTab == 1 && o.flip() == null) continue;
            if (typeFilter == 1 && !o.isPokemon()) continue;
            if (typeFilter == 2 && o.isPokemon()) continue;
            if (specialFilter == 1 && (!o.isPokemon() || !o.listing().getKey().getValue().contains("shiny=true"))) continue;
            if (specialFilter == 2 && o.flip() == null) continue;
            if (specialFilter == 3 && !o.alertMatch()) continue;
            if (specialFilter == 4 && !isFavoriteKey(o.listing().getKey().getValue())) continue;
            if (qtyFilter == 1 && o.listing().getQuantity() != 1) continue;
            if (qtyFilter == 2 && o.listing().getQuantity() <= 1) continue;
            if (minP > 0 && o.listing().getTotalPrice() < minP) continue;
            if (maxP > 0 && o.listing().getTotalPrice() > maxP) continue;
            if (!normQ.isEmpty() && !matchesSearchQuery(o, normQ)) {
                continue;
            }
            out.add(o);
        }
        int effSort = (activeTab == 1 && sortMode == 0) ? 2 : sortMode;
        if (effSort == 0) {
            out.sort(Comparator.comparingDouble(o -> o.listing().getUnitPrice()));
        } else if (effSort == 1) {
            out.sort(Comparator.comparingDouble((FullOffer o) -> o.listing().getUnitPrice()).reversed());
        } else if (effSort == 2) {
            out.sort(Comparator.comparingDouble((FullOffer o) -> o.flip() != null ? o.flip().totalProfit() : -1.0).reversed());
        } else {
            out.sort(Comparator.comparing(o -> o.listing().getDisplayName(), String.CASE_INSENSITIVE_ORDER));
        }
        return out;
    }

    private FullOffer findSelectedOffer(List<FullOffer> filtered) {
        if (selectedUid != null) {
            for (FullOffer o : filtered) {
                if (selectedUid.equals(o.listing().getListingUid())) return o;
            }
        }
        return filtered.isEmpty() ? null : filtered.get(0);
    }

    private String resolveName(String prefix) {
        String cle = getMdsVar(prefix + "nom_cle");
        String raw = getMdsVar(prefix + "nom");
        if (!cle.isEmpty() && !"0".equals(cle)) {
            String tr = I18n.translate(cle);
            if (!tr.equals(cle)) return tr;
        }
        if (!raw.isEmpty() && !"0".equals(raw)) {
            return raw.replaceAll("(?i)[§&][0-9A-FK-OR]", "").trim();
        }
        return !cle.isEmpty() && !"0".equals(cle) ? cle : "Offre GTS";
    }

    private NormalizedKey resolveKey(String prefix, boolean isPoke, String displayName) {
        if (isPoke) {
            String app = getMdsVar(prefix + "apparence");
            boolean shiny = "true".equalsIgnoreCase(getMdsVar(prefix + "shiny"));
            String sp = displayName;
            if (!app.isEmpty()) {
                String[] parts = app.split(":", 4);
                if (parts.length > 0 && !parts[0].isBlank()) sp = parts[0];
                if (parts.length > 2) shiny = shiny || Boolean.parseBoolean(parts[2]);
            }
            return NormalizedKey.forPokemon(sp, shiny, "default");
        }
        String obj = getMdsVar(prefix + "objet");
        return NormalizedKey.forItem(!obj.isEmpty() && !"0".equals(obj) ? obj : displayName);
    }

    private ItemStack resolveIcon(String prefix, boolean isPoke) {
        String key = isPoke ? getMdsVar(prefix + "apparence") : getMdsVar(prefix + "objet");
        if (key.isEmpty() || "0".equals(key)) return new ItemStack(Items.CHEST);
        ItemStack cached = iconCache.get(key);
        if (cached != null) return cached;
        ItemStack res = ItemStack.EMPTY;
        if (isPoke) {
            String sp = key.split(":", 2)[0];
            res = PokeStonksPlayerTracker.resolveSpeciesIcon(sp);
        } else {
            Identifier id = Identifier.tryParse(key.contains(":") ? key : ("minecraft:" + key));
            if (id != null) {
                Item item = Registries.ITEM.get(id);
                if (item != Items.AIR) res = new ItemStack(item);
            }
        }
        if (res.isEmpty()) res = new ItemStack(Items.PAPER);
        iconCache.put(key, res);
        return res;
    }

    private void drawBtn(DrawContext context, HudCanvasBridge bridge, Object uiCanvas,
                         int x, int y, int w, int h, String lbl, int mx, int my, boolean primary) {
        PokeStonksTheme theme = PokeStonksTheme.current();
        boolean hov = mx >= x && mx < x + w && my >= y && my < y + h;
        int bg = primary ? (hov ? 0xFFFFF078 : theme.accent) : (hov ? 0xFF1760B8 : COLOR_PILL_DARK);
        int border = primary ? theme.accentBottom : (hov ? theme.accent : COLOR_PILL_BORDER);
        int fg = primary ? theme.accentTextDark : COLOR_WHITE;
        drawGtsPill(context, bridge, uiCanvas, x, y, w, h, 4.0f, bg, border);
        int lw = Math.round(this.textRenderer.getWidth(lbl) * 0.64f);
        drawScaledText(context, this.textRenderer, truncate(this.textRenderer, lbl, w - 6),
                x + Math.max(3, (w - lw) / 2.0f), y + (h - 5) / 2.0f, 0.64f, fg, !primary);
    }

    private void drawMiniBtn(DrawContext context, HudCanvasBridge bridge, Object uiCanvas,
                             int x, int y, int w, int h, String lbl, int mx, int my, int color) {
        boolean hov = mx >= x && mx < x + w && my >= y && my < y + h;
        drawGtsPill(context, bridge, uiCanvas, x, y, w, h, 4.0f, hov ? 0xFF1760B8 : COLOR_PILL_BG, color);
        int lw = Math.round(this.textRenderer.getWidth(lbl) * 0.58f);
        drawScaledText(context, this.textRenderer, lbl, x + Math.max(2, (w - lw) / 2.0f), y + 4.5f, 0.58f, color, true);
    }

    private List<Text> buildTooltipLines(FullOffer offer) {
        List<Text> out = new ArrayList<>();
        String raw = offer.tooltipRaw();
        if (raw == null || raw.isBlank() || "0".equals(raw)) return out;
        String[] parts = raw.contains("\n") ? raw.split("\\r?\\n") : raw.split("\\s*\\|\\s*");
        for (String part : parts) {
            String trimmed = part.trim();
            if (!trimmed.isEmpty()) {
                out.add(Text.literal(trimmed));
                if (out.size() >= 12) break;
            }
        }
        return out;
    }

    private static boolean isFavoriteKey(String keyVal) {
        if (keyVal == null || keyVal.isEmpty()) return false;
        GtsConfig cfg = GtsConfig.get();
        return cfg != null && cfg.gtsFavorites != null && cfg.gtsFavorites.contains(keyVal);
    }

    private static void toggleFavoriteKey(String keyVal) {
        if (keyVal == null || keyVal.isEmpty()) return;
        GtsConfig cfg = GtsConfig.get();
        if (cfg == null) return;
        cfg.ensureLayoutsInitialized();
        if (!cfg.gtsFavorites.remove(keyVal)) {
            cfg.gtsFavorites.add(keyVal);
        }
        GtsConfig.save();
    }

    private List<FullOffer> findCheapestSameOffers(NormalizedKey key, int limit) {
        if (key == null) return List.of();
        List<FullOffer> matches = new ArrayList<>();
        String target = key.getValue();
        for (FullOffer o : marketOffers) {
            if (target.equals(o.listing().getKey().getValue())) {
                matches.add(o);
            }
        }
        matches.sort(Comparator.comparingDouble(o -> o.listing().getUnitPrice()));
        return matches.size() > limit ? matches.subList(0, limit) : matches;
    }

    private NormalizedKey resolveSelectedSellKey() {
        if (sellModeItem) {
            if (this.client != null && this.client.player != null && sellInvSlot >= 0) {
                ItemStack st = this.client.player.getInventory().main.get(sellInvSlot);
                if (!st.isEmpty()) {
                    return NormalizedKey.forItem(Registries.ITEM.getId(st.getItem()).toString());
                }
            }
            return null;
        }
        var partyMembers = com.pokeisland.gts.hud.PokeStonksPartyTracker.getSnapshot(false).members();
        if (sellPartySlot >= 0 && sellPartySlot < partyMembers.size()) {
            var pm = partyMembers.get(sellPartySlot);
            return NormalizedKey.forPokemon(pm.name(), pm.shiny(), "default");
        }
        return null;
    }

    private double findCheapestMarketUnitPrice(NormalizedKey key) {
        if (key == null) return 0.0;
        double min = Double.MAX_VALUE;
        String target = key.getValue();
        for (FullOffer o : marketOffers) {
            if (target.equals(o.listing().getKey().getValue())) {
                min = Math.min(min, o.listing().getUnitPrice());
            }
        }
        return min == Double.MAX_VALUE ? 0.0 : min;
    }

    private void triggerServerSearch(boolean force) {
        String q = searchDraft.trim();
        if (!force && q.equals(lastSentServerSearch)) {
            return;
        }
        if (q.isEmpty()) {
            if (!lastSentServerSearch.isEmpty() || force) {
                lastSentServerSearch = "";
                sendCmd("gts gui effacer");
            }
            return;
        }
        if (force || q.length() >= 3) {
            lastSentServerSearch = q;
            sendCmd("gts gui recherche " + q);
        }
    }

    private static boolean matchesSearchQuery(FullOffer o, String normQ) {
        if (normQ.isEmpty()) return true;
        String hayNorm = normalize(o.listing().getDisplayName()) + " "
                + normalize(o.listing().getKey().getValue()) + " "
                + normalize(o.seller()) + " "
                + normalize(o.tooltipRaw());
        if (hayNorm.contains(normQ)) return true;

        String[] tokens = normQ.split("\\s+");
        if (tokens.length > 1) {
            boolean allMatch = true;
            for (String tok : tokens) {
                if (!tok.isEmpty() && !hayNorm.contains(tok)) {
                    allMatch = false;
                    break;
                }
            }
            if (allMatch) return true;
        }

        String compactQ = compactAlnum(normQ);
        if (!compactQ.isEmpty()) {
            String hayCompact = compactAlnum(hayNorm);
            if (hayCompact.contains(compactQ)) return true;
            if (compactQ.endsWith("s") && compactQ.length() > 3) {
                String singular = compactQ.substring(0, compactQ.length() - 1);
                if (hayCompact.contains(singular)) return true;
            }
        }
        return false;
    }

    private static String compactAlnum(String s) {
        if (s == null || s.isEmpty()) return "";
        StringBuilder sb = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (Character.isLetterOrDigit(c)) {
                sb.append(c);
            }
        }
        return sb.toString();
    }

    private static String getMdsVar(String name) {
        if (mdsInstance == null || mdsFindM == null) return "";
        try {
            Object opt = mdsFindM.invoke(mdsInstance, name);
            if (opt != null && Boolean.TRUE.equals(optIsPresentM.invoke(opt))) {
                Object val = optGetM.invoke(opt);
                return val != null ? val.toString() : "";
            }
        } catch (Throwable ignored) {
        }
        return "";
    }

    private static double parseDoubleSafe(String s) {
        if (s == null || s.isBlank()) return 0.0;
        try {
            return Double.parseDouble(s.trim().replace(',', '.'));
        } catch (NumberFormatException ignored) {
            return 0.0;
        }
    }

    private static String normalize(String s) {
        if (s == null) return "";
        return Normalizer.normalize(s, Normalizer.Form.NFD)
                .replaceAll("\\p{M}+", "")
                .toLowerCase(Locale.ROOT)
                .trim();
    }

    private static void ensureMdsReflection() {
        if (mdsInit) return;
        mdsInit = true;
        try {
            Class<?> mdsCls = Class.forName("fr.pokeisland.client.menu.MenuDataStore");
            mdsInstance = mdsCls.getMethod("getInstance").invoke(null);
            mdsVersionM = mdsCls.getMethod("version");
            mdsFindM = mdsCls.getMethod("find", String.class);
            optIsPresentM = Optional.class.getMethod("isPresent");
            optGetM = Optional.class.getMethod("get");
        } catch (Throwable ignored) {
        }
    }
}
