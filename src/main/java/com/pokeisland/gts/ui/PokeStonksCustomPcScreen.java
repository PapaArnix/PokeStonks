package com.pokeisland.gts.ui;

import com.pokeisland.gts.client.GtsConfig;
import com.pokeisland.gts.client.GtsTrackerClient;
import com.pokeisland.gts.data.NormalizedKey;
import com.pokeisland.gts.data.PriceHistoryRepository;
import com.pokeisland.gts.data.PriceHistoryRepository.PriceStats;
import com.pokeisland.gts.hud.PokeStonksGtsAlertManager;
import com.pokeisland.gts.ui.PokeStonksInGameHud.HudCanvasBridge;
import com.pokeisland.gts.ui.PokeStonksPcSortOverlay.BoxRule;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.ClickableWidget;
import net.minecraft.item.ItemStack;
import net.minecraft.text.Text;
import org.lwjgl.glfw.GLFW;

import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

import static com.pokeisland.gts.ui.PokeStonksInGameHud.*;
import static com.pokeisland.gts.ui.PokeStonksPcSortOverlay.*;

/**
 * Interface PC 100% refaite PokéStonks remplaçant le PC de base Cobblemon :
 * - Grille 6x5 avec badges/bordures animées (Shiny, Légendaire, Skin, Fusion)
 * - Règles de tri par boîte (Libre, ✦ Shiny, ★ Légendaires, ◈ Skins, ❖ Fusions, 🔒 Bloquée)
 * - Tri ultra-rapide (5 ops/tick), recherche multi-boîtes, équipe (6 slots), déplacement/échange/relâcher
 */
public class PokeStonksCustomPcScreen extends Screen {

    private record PcSearchHit(Object mon, String name, int level, boolean shiny, int box, int slot) {}

    private final Object pc;
    private final Object party;

    private int currentBox = 0;
    private String searchQuery = "";
    private boolean searchFocused = false;
    private final List<PcSearchHit> searchHits = new ArrayList<>();
    private int searchScroll = 0;

    // Sélection pour déplacement / échange / relâcher
    private boolean selIsParty = false;
    private int selBox = -1;
    private int selSlot = -1;
    private UUID selUuid = null;
    private boolean confirmRelease = false;

    private final Map<UUID, ItemStack> iconCache = new HashMap<>();
    private final Map<UUID, ClickableWidget> modelWidgetCache = new HashMap<>();

    // Réflexion Cobblemon PC / Party / Packets
    private static boolean reflInit = false;
    private static Method pcGetBoxesM;
    private static Method pcGetM;
    private static Method partyGetM;
    private static Method pokemonItemFromM;
    private static Constructor<?> pcPosCtor;
    private static Constructor<?> partyPosCtor;
    private static Constructor<?> movePcPktCtor;
    private static Method movePcPktSendM;
    private static Constructor<?> swapPcPktCtor;
    private static Method swapPcPktSendM;
    private static Constructor<?> movePcToPartyCtor;
    private static Method movePcToPartySendM;
    private static Constructor<?> movePartyToPcCtor;
    private static Method movePartyToPcSendM;
    private static Constructor<?> releasePcPktCtor;
    private static Method releasePcPktSendM;
    private static Constructor<?> unlinkPktCtor;
    private static Method unlinkPktSendM;
    private static Method pokeAsRenderableM;
    private static Constructor<?> modelWidgetCtor;

    public PokeStonksCustomPcScreen(Object pc, Object party) {
        super(Text.literal("PokéStonks - PC"));
        this.pc = pc;
        this.party = party;
        ensureReflection();
    }

    @Override
    public void renderBackground(DrawContext context, int mouseX, int mouseY, float delta) {
        context.fill(0, 0, this.width, this.height, 0x88030A18);
    }

    @Override
    public void render(DrawContext context, int mouseX, int mouseY, float delta) {
        this.renderBackground(context, mouseX, mouseY, delta);

        int winW = Math.min(this.width - 14, 466);
        int winH = Math.min(this.height - 14, 282);
        int wx = (this.width - winW) / 2;
        int wy = (this.height - winH) / 2;

        HudCanvasBridge bridge = getCanvasBridge();
        Object uiCanvas = bridge.isValid() ? bridge.createCanvas(context) : null;
        PokeStonksTheme theme = PokeStonksTheme.current();

        drawGtsWindowPanel(context, bridge, uiCanvas, wx, wy, winW, winH, 9.0f);

        int boxCount = Math.max(1, getBoxCount());
        if (currentBox >= boxCount) currentBox = boxCount - 1;
        if (currentBox < 0) currentBox = 0;
        BoxRule curRule = getBoxRule(currentBox);

        // =====================================================================
        // Barre de titre
        // =====================================================================
        drawGtsPill(context, bridge, uiCanvas, wx + 6, wy + 6, winW - 12, 18, 5.0f, COLOR_PILL_DARK, theme.accent);
        drawScaledText(context, this.textRenderer, "✦ PC POKÉSTONKS", wx + 12, wy + 11, 0.78f, theme.accent, true);

        // Sélecteur < Boîte #X / N >
        int navX = wx + 116;
        drawMiniBtn(context, bridge, uiCanvas, navX, wy + 8, 16, 14, "◀", mouseX, mouseY, COLOR_GOLD);
        String boxLbl = "Boîte #" + (currentBox + 1) + "/" + boxCount;
        drawScaledText(context, this.textRenderer, boxLbl, navX + 20, wy + 11, 0.72f, COLOR_WHITE, true);
        drawMiniBtn(context, bridge, uiCanvas, navX + 76, wy + 8, 16, 14, "▶", mouseX, mouseY, COLOR_GOLD);

        // Règle de boîte cliquable dans le header
        int ruleX = navX + 98;
        int ruleW = 82;
        drawGtsPill(context, bridge, uiCanvas, ruleX, wy + 8, ruleW, 14, 4.0f, COLOR_PILL_BG, curRule.color);
        int rlw = Math.round(this.textRenderer.getWidth(curRule.label) * 0.60f);
        drawScaledText(context, this.textRenderer, truncate(this.textRenderer, curRule.label, ruleW - 6),
                ruleX + Math.max(4, (ruleW - rlw) / 2), wy + 12, 0.60f, curRule.color, true);

        // Bouton PC Classique
        int clsW = 60;
        int clsX = wx + winW - 24 - clsW - 5;
        drawMiniBtn(context, bridge, uiCanvas, clsX, wy + 8, clsW, 14, "PC Classique", mouseX, mouseY, COLOR_SUBTEXT);

        // Bouton Team Builder IA
        int teamW = 58;
        int teamX = clsX - teamW - 4;
        drawMiniBtn(context, bridge, uiCanvas, teamX, wy + 8, teamW, 14, "✦ Team IA", mouseX, mouseY, COLOR_GREEN);

        // Bouton Fermer
        int closeX = wx + winW - 22;
        int closeY = wy + 8;
        boolean hovClose = mouseX >= closeX && mouseX < closeX + 14 && mouseY >= closeY && mouseY < closeY + 14;
        context.fill(closeX, closeY, closeX + 14, closeY + 14, hovClose ? 0xFF8C232E : 0xFF631820);
        drawRectBorder(context, closeX, closeY, 14, 14, COLOR_RED_URGENT);
        drawScaledText(context, this.textRenderer, "✕", closeX + 4, closeY + 4, 0.75f, COLOR_WHITE, true);

        int bodyY = wy + 28;
        int footerY = wy + winH - 16;
        int bodyH = footerY - bodyY - 3;

        // =====================================================================
        // Colonne Gauche : Tri rapide + Recherche + Fiche Pokémon
        // =====================================================================
        int leftW = 132;
        int leftX = wx + 6;
        drawGtsPill(context, bridge, uiCanvas, leftX, bodyY, leftW, bodyH, 6.0f, COLOR_PILL_BG, COLOR_PILL_BORDER);

        drawBtn(context, bridge, uiCanvas, leftX + 5, bodyY + 5, leftW - 10, 14,
                "Critère: " + getCriterion().label, mouseX, mouseY, false);
        drawBtn(context, bridge, uiCanvas, leftX + 5, bodyY + 21, leftW - 10, 14,
                isAscending() ? "Sens: ▲ Croissant" : "Sens: ▼ Décroissant", mouseX, mouseY, false);
        drawBtn(context, bridge, uiCanvas, leftX + 5, bodyY + 37, leftW - 10, 14,
                isEntirePc() ? "Portée: Tout le PC" : "Portée: Boîte actuelle", mouseX, mouseY, false);

        boolean sorting = isSorting();
        String sortLbl = sorting ? "✕ Annuler (" + getCompletedSteps() + ")" : "⇅ Lancer le tri";
        drawBtn(context, bridge, uiCanvas, leftX + 5, bodyY + 54, leftW - 10, 16, sortLbl, mouseX, mouseY, !sorting);

        if (sorting && getTotalSteps() > 0) {
            float prog = Math.min(1.0f, (float) getCompletedSteps() / Math.max(1, getTotalSteps()));
            drawProgressBar(context, leftX + 5, bodyY + 73, leftW - 10, 4, prog, COLOR_GREEN);
        } else if (!getStatusMsg().isEmpty() && (System.currentTimeMillis() - getStatusAt()) < 5000L) {
            drawScaledText(context, this.textRenderer, truncate(this.textRenderer, getStatusMsg(), leftW - 10),
                    leftX + 5, bodyY + 72, 0.64f, getStatusColor(), true);
        }

        // Barre de recherche
        int sbX = leftX + 5;
        int sbY = bodyY + 83;
        int sbW = leftW - 10;
        drawGtsPill(context, bridge, uiCanvas, sbX, sbY, sbW, 15, 4.0f, COLOR_PILL_DARK,
                searchFocused ? theme.accent : COLOR_PILL_BORDER);
        String qVis = searchQuery.isEmpty() && !searchFocused ? "🔍 Nom, #num, shiny..." : searchQuery;
        if (searchFocused && (System.currentTimeMillis() / 500L) % 2L == 0L) qVis += "_";
        drawScaledText(context, this.textRenderer, truncate(this.textRenderer, qVis, sbW - 14),
                sbX + 4, sbY + 4.5f, 0.66f, searchQuery.isEmpty() && !searchFocused ? COLOR_MUTED : COLOR_WHITE, true);
        if (!searchQuery.isEmpty()) {
            drawScaledText(context, this.textRenderer, "✕", sbX + sbW - 9, sbY + 4.5f, 0.68f, COLOR_RED_URGENT, true);
        }

        // Résultats recherche ou Fiche Pokémon sélectionné/survolé
        Object hoveredMon = null;
        int infoTop = sbY + 18;
        if (!searchQuery.isBlank()) {
            int maxRes = Math.min(6, Math.max(0, searchHits.size() - searchScroll));
            if (searchHits.isEmpty()) {
                drawScaledText(context, this.textRenderer, "Aucun résultat.", sbX + 2, infoTop + 4, 0.66f, COLOR_MUTED, true);
            } else {
                for (int i = 0; i < maxRes; i++) {
                    PcSearchHit hit = searchHits.get(searchScroll + i);
                    int ry = infoTop + i * 15;
                    boolean hov = mouseX >= sbX && mouseX < sbX + sbW && mouseY >= ry && mouseY < ry + 14;
                    drawGtsPill(context, bridge, uiCanvas, sbX, ry, sbW, 14, 3.5f,
                            hov ? 0xFF1760B8 : COLOR_PILL_DARK, theme.pillBorder);
                    String tag = "B" + (hit.box() + 1) + "·" + (hit.slot() + 1);
                    int tw = Math.round(this.textRenderer.getWidth(tag) * 0.60f);
                    drawScaledText(context, this.textRenderer, tag, sbX + sbW - 3 - tw, ry + 4, 0.60f, theme.accent, true);
                    String lbl = "#" + readDex(hit.mon()) + " " + (hit.shiny() ? "✦ " : "") + hit.name() + " " + hit.level();
                    drawScaledText(context, this.textRenderer, truncate(this.textRenderer, lbl, sbW - tw - 7),
                            sbX + 3, ry + 4, 0.64f, hit.shiny() ? COLOR_GOLD : COLOR_WHITE, true);
                }
            }
        }

        // =====================================================================
        // Grille Centrale 6x5 (30 slots)
        // =====================================================================
        int gridX = leftX + leftW + 6;
        int gridW = winW - 12 - leftW - 6 - 84 - 6;
        int gridPanelW = gridW;
        drawGtsPill(context, bridge, uiCanvas, gridX, bodyY, gridPanelW, bodyH, 6.0f, COLOR_PILL_BG, curRule.color);

        int cols = 6;
        int rows = 5;
        int gap = 4;
        int slotSize = Math.min((gridPanelW - 12 - (cols - 1) * gap) / cols, (bodyH - 12 - (rows - 1) * gap) / rows);
        int gridStartX = gridX + (gridPanelW - (cols * slotSize + (cols - 1) * gap)) / 2;
        int gridStartY = bodyY + (bodyH - (rows * slotSize + (rows - 1) * gap)) / 2;

        long now = System.currentTimeMillis();
        float pulse = 0.65f + 0.35f * (float) Math.sin((now % 1100L) / 1100.0 * Math.PI * 2.0);
        String normQ = normalize(searchQuery);

        for (int s = 0; s < 30; s++) {
            int c = s % cols;
            int r = s / cols;
            int sx = gridStartX + c * (slotSize + gap);
            int sy = gridStartY + r * (slotSize + gap);

            Object mon = getPcPokemon(currentBox, s);
            UUID uid = mon != null ? readUuid(mon) : null;
            boolean isSelected = !selIsParty && selBox == currentBox && selSlot == s && selUuid != null;
            boolean hov = mouseX >= sx && mouseX < sx + slotSize && mouseY >= sy && mouseY < sy + slotSize;
            if (hov && mon != null) hoveredMon = mon;

            boolean matchesSearch = normQ.isEmpty() || (mon != null && matchesQuery(mon, normQ));
            int slotBg = isSelected ? 0xFF1D4F8C : (hov ? 0xFF153763 : COLOR_PILL_DARK);
            int slotBorder = isSelected ? COLOR_GREEN : (hov ? theme.accent : COLOR_PILL_BORDER);

            context.fill(sx, sy, sx + slotSize, sy + slotSize, slotBg);
            drawRectBorder(context, sx, sy, slotSize, slotSize, slotBorder);

            if (mon != null) {
                drawSpecialHighlight(context, sx, sy, slotSize, slotSize, mon, pulse, matchesSearch);
                float iconScale = 1.45f;
                int iconPx = Math.round(16 * iconScale);
                drawPokemonIcon(context, mon, uid,
                        sx + (slotSize - iconPx) / 2.0f,
                        sy + (slotSize - iconPx) / 2.0f - 1.5f,
                        iconScale);

                // Niveau à gauche + Numéro Pokédex à droite
                String lvl = "N." + readLevel(mon);
                drawScaledText(context, this.textRenderer, lvl, sx + 2, sy + slotSize - 7, 0.52f,
                        matchesSearch ? COLOR_WHITE : COLOR_MUTED, true);
                String dexStr = "#" + readDex(mon);
                int dw = Math.round(this.textRenderer.getWidth(dexStr) * 0.48f);
                drawScaledText(context, this.textRenderer, dexStr, sx + slotSize - 2 - dw, sy + slotSize - 7, 0.48f,
                        matchesSearch ? COLOR_SUBTEXT : COLOR_MUTED, true);
            }
        }

        // =====================================================================
        // Colonne Droite : Équipe (6 slots)
        // =====================================================================
        int partyX = gridX + gridPanelW + 6;
        int partyW = 84;
        drawGtsPill(context, bridge, uiCanvas, partyX, bodyY, partyW, bodyH, 6.0f, COLOR_PILL_BG, COLOR_PILL_BORDER);
        drawScaledText(context, this.textRenderer, "ÉQUIPE", partyX + 24, bodyY + 5, 0.70f, COLOR_GOLD, true);

        int pSlotH = Math.min(34, (bodyH - 22) / 6 - 2);
        int py = bodyY + 16;
        for (int p = 0; p < 6; p++) {
            int pSlotY = py + p * (pSlotH + 2);
            int pSlotW = partyW - 10;
            int pSlotX = partyX + 5;

            Object mon = getPartyPokemon(p);
            UUID uid = mon != null ? readUuid(mon) : null;
            boolean isSelected = selIsParty && selSlot == p && selUuid != null;
            boolean hov = mouseX >= pSlotX && mouseX < pSlotX + pSlotW && mouseY >= pSlotY && mouseY < pSlotY + pSlotH;
            if (hov && mon != null) hoveredMon = mon;

            context.fill(pSlotX, pSlotY, pSlotX + pSlotW, pSlotY + pSlotH,
                    isSelected ? 0xFF1D4F8C : (hov ? 0xFF153763 : COLOR_PILL_DARK));
            drawRectBorder(context, pSlotX, pSlotY, pSlotW, pSlotH,
                    isSelected ? COLOR_GREEN : (hov ? theme.accent : COLOR_PILL_BORDER));

            if (mon != null) {
                drawSpecialHighlight(context, pSlotX, pSlotY, pSlotW, pSlotH, mon, pulse, true);
                drawPokemonIcon(context, mon, uid, pSlotX + 1.5f, pSlotY + (pSlotH - 19) / 2.0f, 1.18f);
                drawScaledText(context, this.textRenderer, truncate(this.textRenderer, readName(mon), pSlotW - 22),
                        pSlotX + 20, pSlotY + 5, 0.62f, readShiny(mon) ? COLOR_GOLD : COLOR_WHITE, true);
                drawScaledText(context, this.textRenderer, "Nv." + readLevel(mon) + " · #" + readDex(mon),
                        pSlotX + 20, pSlotY + 14, 0.54f, COLOR_SUBTEXT, true);
            } else {
                drawScaledText(context, this.textRenderer, "Vide", pSlotX + 26, pSlotY + (pSlotH - 6) / 2.0f, 0.60f, COLOR_MUTED, true);
            }
        }

        // Fiche détaillée dans la colonne gauche (en bas quand recherche vide)
        if (searchQuery.isBlank()) {
            Object focusMon = hoveredMon != null ? hoveredMon
                    : (selUuid != null ? (selIsParty ? getPartyPokemon(selSlot) : getPcPokemon(selBox, selSlot)) : null);
            if (focusMon != null) {
                int fy = sbY + 18;
                int fh = bodyY + bodyH - 4 - fy;
                drawGtsPill(context, bridge, uiCanvas, sbX, fy, sbW, fh, 5.0f, COLOR_PILL_DARK, theme.accent);

                // Cadre 3D du Pokémon (38x38) à gauche + Infos principales à droite
                int box3d = 38;
                int bx3 = sbX + 4;
                int by3 = fy + 4;
                context.fill(bx3, by3, bx3 + box3d, by3 + box3d, 0xCC051122);
                drawRectBorder(context, bx3, by3, box3d, box3d, theme.pillBorder);
                drawPokemon3dOrLarge(context, focusMon, readUuid(focusMon), bx3, by3, box3d, mouseX, mouseY, delta);

                int tx = bx3 + box3d + 4;
                int tw = sbW - box3d - 11;
                drawScaledText(context, this.textRenderer, truncate(this.textRenderer, readName(focusMon), tw),
                        tx, fy + 5, 0.70f, readShiny(focusMon) ? COLOR_GOLD : COLOR_WHITE, true);
                drawScaledText(context, this.textRenderer,
                        "#" + readDex(focusMon) + " · Nv." + readLevel(focusMon) + " · " + readPrimaryType(focusMon),
                        tx, fy + 14, 0.56f, COLOR_SUBTEXT, true);
                String natAb = readNatureLabel(focusMon);
                String ab = readAbilityLabel(focusMon);
                if (!ab.isEmpty()) natAb = natAb.isEmpty() ? ab : (natAb + " · " + ab);
                drawScaledText(context, this.textRenderer, truncate(this.textRenderer, natAb, tw),
                        tx, fy + 22, 0.54f, COLOR_WHITE, true);

                String badges = buildBadgeLine(focusMon);
                if (!badges.isEmpty()) {
                    drawScaledText(context, this.textRenderer, truncate(this.textRenderer, badges, tw),
                            tx, fy + 31, 0.55f, COLOR_GOLD, true);
                }

                // Tableau complet IVs / EVs (6 stats en 2 colonnes)
                int[] ivs = readAllIvs(focusMon);
                int[] evs = readAllEvs(focusMon);
                int ivSum = 0;
                int evSum = 0;
                for (int k = 0; k < 6; k++) {
                    ivSum += ivs[k];
                    evSum += evs[k];
                }
                int ivPct = Math.round(ivSum * 100.0f / 186.0f);
                int statY = by3 + box3d + 4;
                drawScaledText(context, this.textRenderer,
                        "IV " + ivPct + "% (" + ivSum + ") · EV " + evSum + "/510",
                        sbX + 5, statY, 0.57f, COLOR_GREEN, true);

                String[] statNames = {"PV", "Atq", "Déf", "AtqS", "DéfS", "Vit"};
                int col2X = sbX + sbW / 2 + 2;
                for (int r = 0; r < 3; r++) {
                    int ry = statY + 9 + r * 8;
                    int idxL = r * 2;
                    int idxR = r * 2 + 1;
                    drawScaledText(context, this.textRenderer,
                            statNames[idxL] + " " + ivs[idxL] + "/" + evs[idxL],
                            sbX + 5, ry, 0.54f, ivs[idxL] >= 31 ? COLOR_GOLD : COLOR_WHITE, true);
                    drawScaledText(context, this.textRenderer,
                            statNames[idxR] + " " + ivs[idxR] + "/" + evs[idxR],
                            col2X, ry, 0.54f, ivs[idxR] >= 31 ? COLOR_GOLD : COLOR_WHITE, true);
                }

                // Prix de vente GTS (30j)
                int priceY = statY + 35;
                drawGtsPriceSummary(context, focusMon, sbX + 5, priceY, sbW - 10);

                // Bouton Relâcher si un Pokémon du PC est sélectionné
                if (!selIsParty && selUuid != null && fh >= 112) {
                    int relY = fy + fh - 16;
                    drawBtn(context, bridge, uiCanvas, sbX + 4, relY, sbW - 8, 13,
                            confirmRelease ? "⚠ Confirmer Relâcher" : "Relâcher Pokémon", mouseX, mouseY, false);
                }
            } else {
                drawScaledText(context, this.textRenderer, "Survole ou clique un Pokémon",
                        sbX + 2, sbY + 24, 0.62f, COLOR_MUTED, true);
                drawScaledText(context, this.textRenderer, "pour voir ses stats 3D & prix GTS.",
                        sbX + 2, sbY + 33, 0.62f, COLOR_MUTED, true);
            }
        }

        // Légende inférieure
        drawScaledText(context, this.textRenderer, "✦ Shiny", wx + 10, footerY + 2, 0.64f, COLOR_GOLD, true);
        drawScaledText(context, this.textRenderer, "★ Légendaire", wx + 56, footerY + 2, 0.64f, 0xFFE879F9, true);
        drawScaledText(context, this.textRenderer, "◈ Skin", wx + 122, footerY + 2, 0.64f, 0xFF38BDF8, true);
        drawScaledText(context, this.textRenderer, "❖ Fusion", wx + 162, footerY + 2, 0.64f, 0xFFFB923C, true);
        drawScaledText(context, this.textRenderer, "· Clic: Déplacer/Échanger · Molette: Boîte",
                wx + 212, footerY + 2, 0.62f, COLOR_SUBTEXT, true);
    }

    private void drawSpecialHighlight(DrawContext context, int sx, int sy, int sw, int sh, Object mon, float pulse, boolean bright) {
        boolean fusion = readFusion(mon);
        boolean leg = readLegendary(mon);
        boolean shiny = readShiny(mon);
        boolean skin = !fusion && readSkin(mon);
        if (!fusion && !leg && !shiny && !skin) {
            if (!bright) {
                context.fill(sx + 1, sy + 1, sx + sw - 1, sy + sh - 1, 0x99020812);
            }
            return;
        }
        int color = fusion ? 0xFFFB923C : (leg ? 0xFFE879F9 : (shiny ? 0xFFFFE74B : 0xFF38BDF8));
        String badge = fusion ? "❖" : (leg ? "★" : (shiny ? "✦" : "◈"));
        int alphaFill = bright ? Math.round(45 * pulse) : 12;
        int alphaBorder = bright ? (175 + Math.round(80 * pulse)) : 80;
        context.fill(sx + 1, sy + 1, sx + sw - 1, sy + sh - 1, (alphaFill << 24) | (color & 0x00FFFFFF));
        drawRectBorder(context, sx, sy, sw, sh, (alphaBorder << 24) | (color & 0x00FFFFFF));
        drawScaledText(context, this.textRenderer, badge, sx + 2, sy + 1.5f, 0.62f, color, true);
    }

    private void drawPokemon3dOrLarge(DrawContext context, Object mon, UUID uid, int x, int y, int boxSize, int mouseX, int mouseY, float partialTicks) {
        if (modelWidgetCtor != null && pokeAsRenderableM != null && uid != null) {
            try {
                ClickableWidget widget = modelWidgetCache.get(uid);
                if (widget == null) {
                    Object renderable = pokeAsRenderableM.invoke(mon);
                    if (renderable != null) {
                        Object created = modelWidgetCtor.newInstance(
                                x + 1, y + 1, boxSize - 2, boxSize - 2,
                                renderable,
                                1.15f,
                                325.0f,
                                0.0d,
                                false,
                                false
                        );
                        if (created instanceof ClickableWidget cw) {
                            widget = cw;
                            modelWidgetCache.put(uid, widget);
                        }
                    }
                }
                if (widget != null) {
                    widget.setPosition(x + 1, y + 1);
                    widget.render(context, mouseX, mouseY, partialTicks);
                    return;
                }
            } catch (Throwable ignored) {
            }
        }
        float scale = 2.0f;
        int px = Math.round(16 * scale);
        drawPokemonIcon(context, mon, uid, x + (boxSize - px) / 2.0f, y + (boxSize - px) / 2.0f, scale);
    }

    private void drawGtsPriceSummary(DrawContext context, Object mon, int x, int y, int maxW) {
        PriceHistoryRepository repo = GtsTrackerClient.getRepository();
        if (repo == null) {
            drawScaledText(context, this.textRenderer, "GTS: Historique indisponible", x, y, 0.55f, COLOR_MUTED, true);
            return;
        }
        String species = readSpeciesKey(mon);
        boolean shiny = readShiny(mon);
        String ability = readAbilityRawName(mon);
        PriceStats stats = repo.getStats30Days(NormalizedKey.forPokemon(species, shiny, ability));
        if (stats == null || !stats.hasData()) {
            stats = repo.getStats30Days(NormalizedKey.forPokemon(species, shiny, "default"));
        }
        if (stats == null || !stats.hasData()) {
            drawScaledText(context, this.textRenderer, "GTS 30j: Aucune vente vue", x, y, 0.56f, COLOR_MUTED, true);
            return;
        }
        String moy = "GTS Moy: " + PokeStonksGtsAlertManager.formatMoney(stats.average30d());
        String minMax = "Min " + PokeStonksGtsAlertManager.formatMoney(stats.min30d())
                + " · Max " + PokeStonksGtsAlertManager.formatMoney(stats.max30d());
        drawScaledText(context, this.textRenderer, truncate(this.textRenderer, moy, maxW), x, y, 0.58f, COLOR_GOLD, true);
        drawScaledText(context, this.textRenderer, truncate(this.textRenderer, minMax, maxW), x, y + 8, 0.53f, COLOR_SUBTEXT, true);
    }

    private void drawPokemonIcon(DrawContext context, Object mon, UUID uid, float x, float y, float scale) {
        if (pokemonItemFromM == null || mon == null) return;
        ItemStack stack = uid != null ? iconCache.get(uid) : null;
        if (stack == null) {
            try {
                Object res = pokemonItemFromM.invoke(null, mon);
                if (res instanceof ItemStack st) {
                    stack = st;
                    if (uid != null) iconCache.put(uid, st);
                }
            } catch (Throwable ignored) {
                return;
            }
        }
        if (stack != null && !stack.isEmpty()) {
            context.getMatrices().push();
            context.getMatrices().translate(x, y, 0.0f);
            context.getMatrices().scale(scale, scale, 1.0f);
            context.drawItem(stack, 0, 0);
            context.getMatrices().pop();
        }
    }

    private static String buildBadgeLine(Object mon) {
        StringBuilder sb = new StringBuilder();
        if (readFusion(mon)) sb.append("❖ Fusion ");
        if (readLegendary(mon)) sb.append("★ Légendaire ");
        if (readShiny(mon)) sb.append("✦ Shiny ");
        if (readSkin(mon)) sb.append("◈ Skin");
        return sb.toString().trim();
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (button != 0) {
            selUuid = null;
            confirmRelease = false;
            return true;
        }

        int winW = Math.min(this.width - 14, 466);
        int winH = Math.min(this.height - 14, 282);
        int wx = (this.width - winW) / 2;
        int wy = (this.height - winH) / 2;

        // Fermer
        int closeX = wx + winW - 22;
        int closeY = wy + 8;
        if (mouseX >= closeX && mouseX < closeX + 14 && mouseY >= closeY && mouseY < closeY + 14) {
            this.close();
            return true;
        }

        // PC Classique
        int clsW = 60;
        int clsX = wx + winW - 24 - clsW - 5;
        if (mouseX >= clsX && mouseX < clsX + clsW && mouseY >= wy + 8 && mouseY < wy + 22) {
            GtsConfig.get().customPcHud = false;
            GtsConfig.save();
            this.close();
            if (this.client != null && this.client.player != null) {
                this.client.player.sendMessage(Text.literal("§e[PokéStonks] PC Classique réactivé (réouvrez votre PC)."), false);
            }
            return true;
        }

        // Team Builder IA
        int teamW = 58;
        int teamX = clsX - teamW - 4;
        if (mouseX >= teamX && mouseX < teamX + teamW && mouseY >= wy + 8 && mouseY < wy + 22) {
            if (this.client != null) {
                this.client.setScreen(new PokeStonksTeamBuilderScreen(this, this.pc, this.party));
            }
            return true;
        }

        // Navigation boîtes < >
        int boxCount = Math.max(1, getBoxCount());
        int navX = wx + 116;
        if (mouseY >= wy + 8 && mouseY < wy + 22) {
            if (mouseX >= navX && mouseX < navX + 16) {
                currentBox = (currentBox - 1 + boxCount) % boxCount;
                return true;
            }
            if (mouseX >= navX + 76 && mouseX < navX + 92) {
                currentBox = (currentBox + 1) % boxCount;
                return true;
            }
            int ruleX = navX + 98;
            if (mouseX >= ruleX && mouseX < ruleX + 82 && !isSorting()) {
                cycleBoxRule(currentBox);
                return true;
            }
        }

        int bodyY = wy + 28;
        int footerY = wy + winH - 16;
        int bodyH = footerY - bodyY - 3;
        int leftW = 132;
        int leftX = wx + 6;

        // Boutons colonne gauche
        if (mouseX >= leftX + 5 && mouseX < leftX + leftW - 5) {
            if (mouseY >= bodyY + 5 && mouseY < bodyY + 19 && !isSorting()) {
                nextCriterion();
                return true;
            }
            if (mouseY >= bodyY + 21 && mouseY < bodyY + 35 && !isSorting()) {
                toggleAscending();
                return true;
            }
            if (mouseY >= bodyY + 37 && mouseY < bodyY + 51 && !isSorting()) {
                toggleEntirePc();
                return true;
            }
            if (mouseY >= bodyY + 54 && mouseY < bodyY + 70) {
                if (isSorting()) {
                    cancelActiveSort("Tri annulé.", PokeStonksTheme.current().accent);
                } else {
                    startSortForBox(this.pc, currentBox);
                }
                return true;
            }
        }

        // Recherche
        int sbX = leftX + 5;
        int sbY = bodyY + 83;
        int sbW = leftW - 10;
        if (mouseX >= sbX && mouseX < sbX + sbW && mouseY >= sbY && mouseY < sbY + 15) {
            if (!searchQuery.isEmpty() && mouseX >= sbX + sbW - 13) {
                searchQuery = "";
                refreshSearchHits();
            }
            searchFocused = true;
            return true;
        }
        searchFocused = false;

        // Clic sur résultats de recherche
        int infoTop = sbY + 18;
        if (!searchQuery.isBlank() && !searchHits.isEmpty()) {
            int maxRes = Math.min(6, Math.max(0, searchHits.size() - searchScroll));
            for (int i = 0; i < maxRes; i++) {
                int ry = infoTop + i * 15;
                if (mouseX >= sbX && mouseX < sbX + sbW && mouseY >= ry && mouseY < ry + 14) {
                    currentBox = searchHits.get(searchScroll + i).box();
                    return true;
                }
            }
        }

        // Bouton Relâcher
        if (searchQuery.isBlank() && !selIsParty && selUuid != null) {
            int fy = sbY + 18;
            int fh = bodyY + bodyH - 4 - fy;
            if (fh >= 112) {
                int relY = fy + fh - 16;
                if (mouseX >= sbX + 4 && mouseX < sbX + sbW - 4 && mouseY >= relY && mouseY < relY + 13) {
                    if (!confirmRelease) {
                        confirmRelease = true;
                    } else {
                        sendReleasePacket(selUuid, selBox, selSlot);
                        selUuid = null;
                        confirmRelease = false;
                    }
                    return true;
                }
            }
        }
        confirmRelease = false;

        // Grille 6x5
        int gridX = leftX + leftW + 6;
        int gridW = winW - 12 - leftW - 6 - 84 - 6;
        int cols = 6;
        int rows = 5;
        int gap = 4;
        int slotSize = Math.min((gridW - 12 - (cols - 1) * gap) / cols, (bodyH - 12 - (rows - 1) * gap) / rows);
        int gridStartX = gridX + (gridW - (cols * slotSize + (cols - 1) * gap)) / 2;
        int gridStartY = bodyY + (bodyH - (rows * slotSize + (rows - 1) * gap)) / 2;

        for (int s = 0; s < 30; s++) {
            int c = s % cols;
            int r = s / cols;
            int sx = gridStartX + c * (slotSize + gap);
            int sy = gridStartY + r * (slotSize + gap);
            if (mouseX >= sx && mouseX < sx + slotSize && mouseY >= sy && mouseY < sy + slotSize) {
                handleSlotClick(false, currentBox, s);
                return true;
            }
        }

        // Équipe (6 slots)
        int partyX = gridX + gridW + 6;
        int partyW = 84;
        int pSlotH = Math.min(34, (bodyH - 22) / 6 - 2);
        int py = bodyY + 16;
        for (int p = 0; p < 6; p++) {
            int pSlotY = py + p * (pSlotH + 2);
            int pSlotW = partyW - 10;
            int pSlotX = partyX + 5;
            if (mouseX >= pSlotX && mouseX < pSlotX + pSlotW && mouseY >= pSlotY && mouseY < pSlotY + pSlotH) {
                handleSlotClick(true, 0, p);
                return true;
            }
        }

        return super.mouseClicked(mouseX, mouseY, button);
    }

    private void handleSlotClick(boolean isParty, int box, int slot) {
        Object clickedMon = isParty ? getPartyPokemon(slot) : getPcPokemon(box, slot);
        UUID clickedUuid = clickedMon != null ? readUuid(clickedMon) : null;

        if (selUuid == null) {
            if (clickedUuid != null) {
                selIsParty = isParty;
                selBox = box;
                selSlot = slot;
                selUuid = clickedUuid;
            }
            return;
        }

        if (selIsParty == isParty && selBox == box && selSlot == slot) {
            selUuid = null;
            return;
        }

        // Effectuer le déplacement / échange
        try {
            if (!selIsParty && !isParty) {
                Object p1 = pcPosCtor.newInstance(selBox, selSlot);
                Object p2 = pcPosCtor.newInstance(box, slot);
                if (clickedUuid == null) {
                    movePcPktSendM.invoke(movePcPktCtor.newInstance(selUuid, p1, p2));
                } else {
                    swapPcPktSendM.invoke(swapPcPktCtor.newInstance(selUuid, p1, clickedUuid, p2));
                }
            } else if (!selIsParty && isParty && clickedUuid == null) {
                Object pcP = pcPosCtor.newInstance(selBox, selSlot);
                Object paP = partyPosCtor.newInstance(slot);
                movePcToPartySendM.invoke(movePcToPartyCtor.newInstance(selUuid, pcP, paP));
            } else if (selIsParty && !isParty && clickedUuid == null) {
                Object paP = partyPosCtor.newInstance(selSlot);
                Object pcP = pcPosCtor.newInstance(box, slot);
                movePartyToPcSendM.invoke(movePartyToPcCtor.newInstance(selUuid, paP, pcP));
            }
        } catch (Throwable ignored) {
        }
        selUuid = null;
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double horizontalAmount, double verticalAmount) {
        if (verticalAmount == 0) return false;
        int boxCount = Math.max(1, getBoxCount());
        currentBox = (currentBox + (verticalAmount > 0 ? -1 : 1) + boxCount) % boxCount;
        return true;
    }

    @Override
    public boolean charTyped(char chr, int modifiers) {
        if (searchFocused && chr >= 32 && chr != 127 && searchQuery.length() < 28) {
            searchQuery += chr;
            refreshSearchHits();
            return true;
        }
        return super.charTyped(chr, modifiers);
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (searchFocused) {
            if (keyCode == GLFW.GLFW_KEY_ESCAPE || keyCode == GLFW.GLFW_KEY_ENTER || keyCode == GLFW.GLFW_KEY_KP_ENTER) {
                searchFocused = false;
                return true;
            }
            if (keyCode == GLFW.GLFW_KEY_BACKSPACE && !searchQuery.isEmpty()) {
                searchQuery = searchQuery.substring(0, searchQuery.length() - 1);
                refreshSearchHits();
                return true;
            }
            return true;
        }
        if (keyCode == GLFW.GLFW_KEY_ESCAPE) {
            this.close();
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    @Override
    public void close() {
        try {
            if (unlinkPktCtor != null && unlinkPktSendM != null) {
                unlinkPktSendM.invoke(unlinkPktCtor.newInstance());
            }
        } catch (Throwable ignored) {
        }
        if (this.client != null) {
            this.client.setScreen(null);
        }
    }

    private void refreshSearchHits() {
        searchHits.clear();
        searchScroll = 0;
        if (searchQuery.isBlank() || pc == null || pcGetBoxesM == null) return;
        String normQ = normalize(searchQuery);
        try {
            if (!(pcGetBoxesM.invoke(pc) instanceof List<?> boxes)) return;
            for (int b = 0; b < boxes.size(); b++) {
                if (!(boxes.get(b) instanceof Iterable<?> it)) continue;
                int s = 0;
                for (Object mon : it) {
                    if (mon != null && matchesQuery(mon, normQ)) {
                        searchHits.add(new PcSearchHit(mon, readName(mon), readLevel(mon), readShiny(mon), b, s));
                    }
                    s++;
                }
            }
        } catch (Throwable ignored) {
        }
    }

    private boolean matchesQuery(Object mon, String normQ) {
        if (normalize(readName(mon)).contains(normQ)) return true;
        if (normalize(readPrimaryType(mon)).contains(normQ)) return true;
        String numQ = normQ.startsWith("#") ? normQ.substring(1).trim() : normQ;
        if (!numQ.isEmpty() && numQ.chars().allMatch(Character::isDigit)) {
            int dex = readDex(mon);
            String dexStr = String.valueOf(dex);
            String padded = String.format(Locale.ROOT, "%04d", dex);
            if (dexStr.equals(numQ) || dexStr.startsWith(numQ) || padded.contains(numQ)) {
                return true;
            }
        }
        if (normQ.contains("shiny") && readShiny(mon)) return true;
        if ((normQ.contains("leg") || normQ.contains("myth")) && readLegendary(mon)) return true;
        if (normQ.contains("skin") && readSkin(mon)) return true;
        if (normQ.contains("fusion") && readFusion(mon)) return true;
        return false;
    }

    private int getBoxCount() {
        try {
            if (pc != null && pcGetBoxesM != null && pcGetBoxesM.invoke(pc) instanceof List<?> boxes) {
                return boxes.size();
            }
        } catch (Throwable ignored) {
        }
        return 30;
    }

    private Object getPcPokemon(int box, int slot) {
        try {
            if (pc != null && pcGetM != null && pcPosCtor != null) {
                return pcGetM.invoke(pc, pcPosCtor.newInstance(box, slot));
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    private Object getPartyPokemon(int slot) {
        try {
            if (party != null && partyGetM != null) {
                return partyGetM.invoke(party, slot);
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    private void sendReleasePacket(UUID uuid, int box, int slot) {
        try {
            if (releasePcPktCtor != null && releasePcPktSendM != null && pcPosCtor != null) {
                releasePcPktSendM.invoke(releasePcPktCtor.newInstance(uuid, pcPosCtor.newInstance(box, slot)));
            }
        } catch (Throwable ignored) {
        }
    }

    private void drawBtn(DrawContext context, HudCanvasBridge bridge, Object uiCanvas,
                         int x, int y, int w, int h, String lbl, int mx, int my, boolean primary) {
        PokeStonksTheme theme = PokeStonksTheme.current();
        boolean hov = mx >= x && mx < x + w && my >= y && my < y + h;
        int bg = primary ? (hov ? 0xFFFFF078 : theme.accent) : (hov ? 0xFF1760B8 : COLOR_PILL_DARK);
        int border = primary ? theme.accentBottom : (hov ? theme.accent : COLOR_PILL_BORDER);
        int fg = primary ? theme.accentTextDark : COLOR_WHITE;
        drawGtsPill(context, bridge, uiCanvas, x, y, w, h, 4.0f, bg, border);
        int lw = Math.round(this.textRenderer.getWidth(lbl) * 0.68f);
        drawScaledText(context, this.textRenderer, truncate(this.textRenderer, lbl, w - 6),
                x + Math.max(3, (w - lw) / 2.0f), y + (h - 5) / 2.0f, 0.68f, fg, !primary);
    }

    private void drawMiniBtn(DrawContext context, HudCanvasBridge bridge, Object uiCanvas,
                             int x, int y, int w, int h, String lbl, int mx, int my, int color) {
        boolean hov = mx >= x && mx < x + w && my >= y && my < y + h;
        drawGtsPill(context, bridge, uiCanvas, x, y, w, h, 4.0f, hov ? 0xFF1760B8 : COLOR_PILL_BG, color);
        int lw = Math.round(this.textRenderer.getWidth(lbl) * 0.62f);
        drawScaledText(context, this.textRenderer, lbl, x + Math.max(2, (w - lw) / 2.0f), y + 4, 0.62f, color, true);
    }

    private static String normalize(String s) {
        if (s == null) return "";
        return Normalizer.normalize(s, Normalizer.Form.NFD)
                .replaceAll("\\p{M}+", "")
                .toLowerCase(Locale.ROOT)
                .trim();
    }

    private static void ensureReflection() {
        if (reflInit) return;
        reflInit = true;
        try {
            Class<?> clientPcClass = Class.forName("com.cobblemon.mod.common.client.storage.ClientPC");
            Class<?> clientPartyClass = Class.forName("com.cobblemon.mod.common.client.storage.ClientParty");
            Class<?> pcPosClass = Class.forName("com.cobblemon.mod.common.api.storage.pc.PCPosition");
            Class<?> partyPosClass = Class.forName("com.cobblemon.mod.common.api.storage.party.PartyPosition");
            Class<?> pokeClass = Class.forName("com.cobblemon.mod.common.pokemon.Pokemon");
            Class<?> pokeItemClass = Class.forName("com.cobblemon.mod.common.item.PokemonItem");

            pcGetBoxesM = clientPcClass.getMethod("getBoxes");
            pcGetM = clientPcClass.getMethod("get", pcPosClass);
            partyGetM = clientPartyClass.getMethod("get", int.class);
            pokemonItemFromM = pokeItemClass.getMethod("from", pokeClass);

            pcPosCtor = pcPosClass.getConstructor(int.class, int.class);
            partyPosCtor = partyPosClass.getConstructor(int.class);

            Class<?> movePcCls = Class.forName("com.cobblemon.mod.common.net.messages.server.storage.pc.MovePCPokemonPacket");
            movePcPktCtor = movePcCls.getConstructor(UUID.class, pcPosClass, pcPosClass);
            movePcPktSendM = movePcCls.getMethod("sendToServer");

            Class<?> swapPcCls = Class.forName("com.cobblemon.mod.common.net.messages.server.storage.pc.SwapPCPokemonPacket");
            swapPcPktCtor = swapPcCls.getConstructor(UUID.class, pcPosClass, UUID.class, pcPosClass);
            swapPcPktSendM = swapPcCls.getMethod("sendToServer");

            Class<?> moveToPartyCls = Class.forName("com.cobblemon.mod.common.net.messages.server.storage.pc.MovePCPokemonToPartyPacket");
            movePcToPartyCtor = moveToPartyCls.getConstructor(UUID.class, pcPosClass, partyPosClass);
            movePcToPartySendM = moveToPartyCls.getMethod("sendToServer");

            Class<?> moveToPcCls = Class.forName("com.cobblemon.mod.common.net.messages.server.storage.pc.MovePartyPokemonToPCPacket");
            movePartyToPcCtor = moveToPcCls.getConstructor(UUID.class, partyPosClass, pcPosClass);
            movePartyToPcSendM = moveToPcCls.getMethod("sendToServer");

            Class<?> releaseCls = Class.forName("com.cobblemon.mod.common.net.messages.server.storage.pc.ReleasePCPokemonPacket");
            releasePcPktCtor = releaseCls.getConstructor(UUID.class, pcPosClass);
            releasePcPktSendM = releaseCls.getMethod("sendToServer");

            Class<?> unlinkCls = Class.forName("com.cobblemon.mod.common.net.messages.server.storage.pc.UnlinkPlayerFromPCPacket");
            unlinkPktCtor = unlinkCls.getConstructor();
            unlinkPktSendM = unlinkCls.getMethod("sendToServer");

            pokeAsRenderableM = pokeClass.getMethod("asRenderablePokemon");
            Class<?> renderableCls = Class.forName("com.cobblemon.mod.common.pokemon.RenderablePokemon");
            Class<?> modelWidgetCls = Class.forName("com.cobblemon.mod.common.client.gui.summary.widgets.ModelWidget");
            modelWidgetCtor = modelWidgetCls.getConstructor(
                    int.class, int.class, int.class, int.class,
                    renderableCls, float.class, float.class, double.class, boolean.class, boolean.class);
        } catch (Throwable ignored) {
        }
    }
}
