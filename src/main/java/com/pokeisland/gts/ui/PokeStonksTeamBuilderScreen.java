package com.pokeisland.gts.ui;

import com.pokeisland.gts.hud.PokeStonksTeamBuilderEngine;
import com.pokeisland.gts.hud.PokeStonksTeamBuilderEngine.CandidateMon;
import com.pokeisland.gts.hud.PokeStonksTeamBuilderEngine.RecommendedSlot;
import com.pokeisland.gts.hud.PokeStonksTeamBuilderEngine.TeamBuildResult;
import com.pokeisland.gts.hud.PokeStonksTeamBuilderEngine.TeamMode;
import com.pokeisland.gts.hud.PokeStonksTeamBuilderEngine.TypeBalanceEntry;
import com.pokeisland.gts.ui.PokeStonksInGameHud.HudCanvasBridge;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.text.Text;
import org.lwjgl.glfw.GLFW;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

import static com.pokeisland.gts.ui.PokeStonksInGameHud.*;

/**
 * Interface graphique "Team Builder IA PokéStonks" (100 % gratuite & locale).
 * Génère la meilleure équipe de 6 Pokémon (depuis l'Équipe + PC du joueur ou le pool Méta),
 * avec score de synergie, couverture des 18 types et fiche de build complète (Nature, EVs, Objet, Moveset).
 */
public class PokeStonksTeamBuilderScreen extends Screen {

    private final Screen parent;
    private final Object explicitPc;
    private final Object explicitParty;

    private boolean usePlayerPool = true;
    private TeamMode mode = TeamMode.BALANCED;
    private String anchorSearch = "";
    private boolean anchorSearchFocused = false;
    private CandidateMon selectedAnchor = null;
    private int anchorScroll = 0;

    private List<CandidateMon> playerMons = List.of();
    private List<CandidateMon> metaMons = List.of();
    private TeamBuildResult currentResult;
    private int selectedSlotIdx = 0;

    public PokeStonksTeamBuilderScreen(Screen parent) {
        this(parent, null, null);
    }

    public PokeStonksTeamBuilderScreen(Screen parent, Object explicitPc, Object explicitParty) {
        super(Text.literal("PokéStonks - Team Builder IA"));
        this.parent = parent;
        this.explicitPc = explicitPc;
        this.explicitParty = explicitParty;
        reloadPools();
        regenerateTeam();
    }

    private void reloadPools() {
        this.playerMons = new ArrayList<>(PokeStonksTeamBuilderEngine.collectPlayerMons(explicitPc, explicitParty));
        this.playerMons.sort(Comparator.comparingInt(CandidateMon::ivPercent).reversed()
                .thenComparingInt(CandidateMon::bst).reversed());
        this.metaMons = PokeStonksTeamBuilderEngine.getMetaPoolCandidates();
        if (this.playerMons.isEmpty()) {
            this.usePlayerPool = false;
        }
    }

    private List<CandidateMon> activePool() {
        return usePlayerPool && !playerMons.isEmpty() ? playerMons : metaMons;
    }

    private void regenerateTeam() {
        this.currentResult = PokeStonksTeamBuilderEngine.buildOptimalTeam(activePool(), mode, selectedAnchor);
        if (this.selectedSlotIdx >= this.currentResult.slots().size()) {
            this.selectedSlotIdx = 0;
        }
    }

    @Override
    public void renderBackground(DrawContext context, int mouseX, int mouseY, float delta) {
        context.fill(0, 0, this.width, this.height, 0x88030A18);
    }

    @Override
    public void render(DrawContext context, int mouseX, int mouseY, float delta) {
        this.renderBackground(context, mouseX, mouseY, delta);

        int winW = Math.min(this.width - 14, 720);
        int winH = Math.min(this.height - 14, 420);
        int wx = (this.width - winW) / 2;
        int wy = (this.height - winH) / 2;

        HudCanvasBridge bridge = getCanvasBridge();
        Object uiCanvas = bridge.isValid() ? bridge.createCanvas(context) : null;
        PokeStonksTheme theme = PokeStonksTheme.current();

        drawGtsWindowPanel(context, bridge, uiCanvas, wx, wy, winW, winH, 9.0f);

        // Barre supérieure
        drawGtsPill(context, bridge, uiCanvas, wx + 6, wy + 6, winW - 12, 20, 5.0f, COLOR_PILL_DARK, theme.accent);
        drawScaledText(context, this.textRenderer, "✦ TEAM BUILDER IA POKÉSTONKS", wx + 12, wy + 12, 0.78f, theme.accent, true);

        // Bouton Source (Mes Pokémon / Méta Idéal)
        int srcW = 148;
        int srcX = wx + winW - 24 - srcW - 6;
        String srcLbl = usePlayerPool && !playerMons.isEmpty()
                ? ("Source: Mes Pokémon (" + playerMons.size() + ")")
                : "Source: Méta PokéIsland";
        drawMiniBtn(context, bridge, uiCanvas, srcX, wy + 8, srcW, 15, srcLbl, mouseX, mouseY,
                usePlayerPool ? COLOR_GREEN : COLOR_GOLD);

        // Fermer
        int closeX = wx + winW - 22;
        int closeY = wy + 8;
        boolean hovClose = mouseX >= closeX && mouseX < closeX + 14 && mouseY >= closeY && mouseY < closeY + 15;
        context.fill(closeX, closeY, closeX + 14, closeY + 15, hovClose ? 0xFF8C232E : 0xFF631820);
        drawRectBorder(context, closeX, closeY, 14, 15, COLOR_RED_URGENT);
        drawScaledText(context, this.textRenderer, "✕", closeX + 4, closeY + 4.5f, 0.72f, COLOR_WHITE, true);

        int bodyY = wy + 30;
        int footerY = wy + winH - 15;
        int bodyH = footerY - bodyY - 3;

        // =====================================================================
        // 1. Colonne Gauche : Mode + Pilier + Bouton Générer
        // =====================================================================
        int leftW = 148;
        int leftX = wx + 6;
        drawGtsPill(context, bridge, uiCanvas, leftX, bodyY, leftW, bodyH, 6.0f, COLOR_PILL_BG, COLOR_PILL_BORDER);

        int bx = leftX + 6;
        int bw = leftW - 12;
        drawScaledText(context, this.textRenderer, "1. Objectif de l'équipe :", bx, bodyY + 6, 0.62f, COLOR_GOLD, true);

        TeamMode[] modes = TeamMode.values();
        int my = bodyY + 17;
        for (TeamMode m : modes) {
            boolean act = m == mode;
            boolean hov = mouseX >= bx && mouseX < bx + bw && mouseY >= my && mouseY < my + 16;
            drawGtsPill(context, bridge, uiCanvas, bx, my, bw, 16, 4.0f,
                    act ? 0xFF1A4272 : (hov ? 0xFF153763 : COLOR_PILL_DARK), act ? COLOR_GREEN : COLOR_PILL_BORDER);
            drawScaledText(context, this.textRenderer, truncate(this.textRenderer, m.label, bw - 8),
                    bx + 5, my + 5, 0.58f, act ? COLOR_GREEN : COLOR_WHITE, true);
            my += 18;
        }

        // Sélection d'un Pokémon pilier (optionnel)
        int ancY = my + 4;
        drawScaledText(context, this.textRenderer, "2. Pilier (optionnel) :", bx, ancY, 0.62f, COLOR_GOLD, true);
        drawGtsPill(context, bridge, uiCanvas, bx, ancY + 10, bw, 14, 3.5f, COLOR_PILL_DARK,
                anchorSearchFocused ? theme.accent : COLOR_PILL_BORDER);
        String qVis = anchorSearch.isEmpty() && !anchorSearchFocused ? "🔍 Filtrer un Pokémon..." : anchorSearch;
        if (anchorSearchFocused && (System.currentTimeMillis() / 500L) % 2L == 0L) qVis += "_";
        drawScaledText(context, this.textRenderer, truncate(this.textRenderer, qVis, bw - 8),
                bx + 4, ancY + 14, 0.56f, anchorSearch.isEmpty() && !anchorSearchFocused ? COLOR_MUTED : COLOR_WHITE, true);

        // Bouton Aucun pilier
        int clrY = ancY + 27;
        boolean noAnc = selectedAnchor == null;
        drawGtsPill(context, bridge, uiCanvas, bx, clrY, bw, 14, 3.5f,
                noAnc ? 0xFF1A4272 : COLOR_PILL_DARK, noAnc ? theme.accent : COLOR_PILL_BORDER);
        drawScaledText(context, this.textRenderer, "✦ Auto (6 meilleurs)", bx + 5, clrY + 4, 0.56f,
                noAnc ? theme.accent : COLOR_SUBTEXT, true);

        // Liste scrollable des candidats pilier
        int listY = clrY + 17;
        int genBtnY = bodyY + bodyH - 24;
        int listH = genBtnY - listY - 4;
        int maxAncRows = Math.max(1, listH / 15);
        List<CandidateMon> filteredPool = getFilteredAnchorPool();
        if (anchorScroll > Math.max(0, filteredPool.size() - maxAncRows)) {
            anchorScroll = Math.max(0, filteredPool.size() - maxAncRows);
        }
        int ry = listY;
        for (int i = anchorScroll; i < Math.min(filteredPool.size(), anchorScroll + maxAncRows); i++) {
            CandidateMon cm = filteredPool.get(i);
            boolean sel = selectedAnchor != null && selectedAnchor == cm;
            boolean hov = mouseX >= bx && mouseX < bx + bw && mouseY >= ry && mouseY < ry + 14;
            drawGtsPill(context, bridge, uiCanvas, bx, ry, bw, 14, 3.0f,
                    sel ? 0xFF1A4272 : (hov ? 0xFF153763 : COLOR_PILL_DARK), sel ? COLOR_GREEN : COLOR_PILL_BORDER);
            String tag = cm.fromPlayer() ? ("IV " + cm.ivPercent() + "%") : PokeStonksTeamBuilderEngine.getTypeFr(cm.type1());
            String lbl = cm.displayName() + " · " + tag;
            drawScaledText(context, this.textRenderer, truncate(this.textRenderer, lbl, bw - 8),
                    bx + 4, ry + 4, 0.54f, sel ? COLOR_GREEN : (cm.shiny() ? COLOR_GOLD : COLOR_WHITE), true);
            ry += 15;
        }

        // Bouton Générer
        drawBtn(context, bridge, uiCanvas, bx, genBtnY, bw, 18, "✦ Générer Équipe", mouseX, mouseY, true, theme);

        // =====================================================================
        // 2. Colonne Centrale : Synergie + 6 Cartes + Couverture des 18 types
        // =====================================================================
        int rightW = Math.max(178, Math.round(winW * 0.28f));
        int midX = leftX + leftW + 5;
        int midW = winW - 12 - leftW - rightW - 10;
        drawGtsPill(context, bridge, uiCanvas, midX, bodyY, midW, bodyH, 6.0f, COLOR_PILL_BG, COLOR_PILL_BORDER);

        if (currentResult != null) {
            int syn = currentResult.synergyScore();
            int synCol = syn >= 80 ? COLOR_GREEN : (syn >= 60 ? COLOR_GOLD : COLOR_RED_URGENT);
            drawGtsPill(context, bridge, uiCanvas, midX + 6, bodyY + 6, midW - 12, 34, 4.5f, COLOR_PILL_DARK, synCol);
            drawScaledText(context, this.textRenderer, "Synergie IA : " + syn + " / 100", midX + 12, bodyY + 11, 0.72f, synCol, true);
            List<String> ins = currentResult.insights();
            if (!ins.isEmpty()) {
                drawScaledText(context, this.textRenderer, truncate(this.textRenderer, ins.get(0), midW - 24),
                        midX + 12, bodyY + 21, 0.54f, COLOR_WHITE, true);
            }
            if (ins.size() > 1) {
                drawScaledText(context, this.textRenderer, truncate(this.textRenderer, ins.get(1), midW - 24),
                        midX + 12, bodyY + 30, 0.54f, COLOR_SUBTEXT, true);
            }

            // Grille 2x3 des 6 Pokémon
            int gridY = bodyY + 45;
            int covH = 68;
            int gridH = bodyH - 45 - covH - 10;
            int cardW = (midW - 18) / 2;
            int cardH = Math.max(44, (gridH - 8) / 3);
            List<RecommendedSlot> slots = currentResult.slots();
            for (int i = 0; i < slots.size(); i++) {
                int col = i % 2;
                int row = i / 2;
                int cx = midX + 6 + col * (cardW + 6);
                int cy = gridY + row * (cardH + 4);
                RecommendedSlot sl = slots.get(i);
                CandidateMon m = sl.mon();
                boolean sel = i == selectedSlotIdx;
                boolean hov = mouseX >= cx && mouseX < cx + cardW && mouseY >= cy && mouseY < cy + cardH;
                drawGtsPill(context, bridge, uiCanvas, cx, cy, cardW, cardH, 4.5f,
                        sel ? 0xFF1A4272 : (hov ? 0xFF153763 : COLOR_PILL_DARK),
                        sel ? COLOR_WHITE : (m.shiny() ? COLOR_GOLD : COLOR_PILL_BORDER));

                if (m.icon() != null && !m.icon().isEmpty()) {
                    context.drawItem(m.icon(), cx + 4, cy + 5);
                }
                drawScaledText(context, this.textRenderer, truncate(this.textRenderer, "#" + (i + 1) + " " + m.displayName(), cardW - 28),
                        cx + 23, cy + 5, 0.66f, m.shiny() ? COLOR_GOLD : COLOR_WHITE, true);
                drawScaledText(context, this.textRenderer, truncate(this.textRenderer, sl.role(), cardW - 28),
                        cx + 23, cy + 15, 0.54f, COLOR_GREEN, true);

                String tStr = PokeStonksTeamBuilderEngine.getTypeFr(m.type1())
                        + (m.type2().isEmpty() ? "" : " / " + PokeStonksTeamBuilderEngine.getTypeFr(m.type2()));
                drawScaledText(context, this.textRenderer, truncate(this.textRenderer, tStr, cardW - 12),
                        cx + 6, cy + cardH - 18, 0.52f, PokeStonksTeamBuilderEngine.getTypeColor(m.type1()), true);
                String srcInfo = m.fromPlayer() ? (m.sourceLabel() + " · IV " + m.ivPercent() + "%") : "Méta IA · BST " + m.bst();
                drawScaledText(context, this.textRenderer, truncate(this.textRenderer, srcInfo, cardW - 12),
                        cx + 6, cy + cardH - 9, 0.50f, COLOR_SUBTEXT, true);
            }

            // Couverture défensive des 18 types
            int covY = bodyY + bodyH - covH - 4;
            drawGtsPill(context, bridge, uiCanvas, midX + 6, covY, midW - 12, covH, 4.5f, COLOR_PILL_DARK, COLOR_PILL_BORDER);
            drawScaledText(context, this.textRenderer, "Couverture défensive (Résistances / Faiblesses) :",
                    midX + 10, covY + 4, 0.56f, COLOR_GOLD, true);
            List<TypeBalanceEntry> bal = currentResult.typeBalance();
            int cols = 6;
            int cellW = (midW - 22) / cols;
            int cellH = 16;
            for (int i = 0; i < bal.size(); i++) {
                TypeBalanceEntry e = bal.get(i);
                int c = i % cols;
                int r = i / cols;
                int tx = midX + 10 + c * cellW;
                int ty = covY + 14 + r * (cellH + 1);
                int resTotal = e.resistCount() + e.immuneCount();
                int bgCol = (e.weakCount() >= 3 && resTotal == 0) ? 0xAA6A1B24
                        : (resTotal > e.weakCount() ? 0xAA16482D : 0xAA102542);
                context.fill(tx, ty, tx + cellW - 2, ty + cellH, bgCol);
                drawScaledText(context, this.textRenderer, truncate(this.textRenderer, e.typeFr(), cellW - 6),
                        tx + 2, ty + 2, 0.46f, e.color(), true);
                String statTxt = "+" + resTotal + " / -" + e.weakCount();
                drawScaledText(context, this.textRenderer, statTxt,
                        tx + 2, ty + 9, 0.46f,
                        (e.weakCount() >= 3 && resTotal == 0) ? COLOR_RED_URGENT : (resTotal >= e.weakCount() ? COLOR_GREEN : COLOR_SUBTEXT),
                        true);
            }
        }

        // =====================================================================
        // 3. Colonne Droite : Fiche Build Optimal du Pokémon sélectionné
        // =====================================================================
        int rightX = midX + midW + 5;
        drawGtsPill(context, bridge, uiCanvas, rightX, bodyY, rightW, bodyH, 6.0f, COLOR_PILL_BG, theme.accent);

        if (currentResult != null && !currentResult.slots().isEmpty() && selectedSlotIdx < currentResult.slots().size()) {
            RecommendedSlot sel = currentResult.slots().get(selectedSlotIdx);
            CandidateMon m = sel.mon();
            int rx = rightX + 8;
            int rw = rightW - 16;

            if (m.icon() != null && !m.icon().isEmpty()) {
                context.drawItem(m.icon(), rx, bodyY + 8);
            }
            drawScaledText(context, this.textRenderer, truncate(this.textRenderer, m.displayName(), rw - 24),
                    rx + 22, bodyY + 8, 0.74f, m.shiny() ? COLOR_GOLD : COLOR_WHITE, true);
            drawScaledText(context, this.textRenderer, sel.role(), rx + 22, bodyY + 19, 0.58f, COLOR_GREEN, true);

            String statsLine = "PV " + m.hp() + " · Atk " + m.atk() + " · Def " + m.def()
                    + " · SpA " + m.spa() + " · SpD " + m.spd() + " · Vit " + m.spe();
            drawScaledText(context, this.textRenderer, truncate(this.textRenderer, statsLine, rw),
                    rx, bodyY + 32, 0.50f, COLOR_SUBTEXT, true);

            int fy = bodyY + 44;
            fy = drawSpecBox(context, bridge, uiCanvas, rx, fy, rw, "Nature conseillée", sel.nature(), COLOR_GOLD);
            fy = drawSpecBox(context, bridge, uiCanvas, rx, fy, rw, "Répartition EVs", sel.evSpread(), COLOR_GREEN);
            fy = drawSpecBox(context, bridge, uiCanvas, rx, fy, rw, "Objet tenu", sel.heldItem(), theme.accent);
            fy = drawSpecBox(context, bridge, uiCanvas, rx, fy, rw, "Talent conseillé", sel.ability(), COLOR_WHITE);

            drawScaledText(context, this.textRenderer, "Moveset recommandé :", rx, fy + 2, 0.60f, COLOR_GOLD, true);
            int mvy = fy + 13;
            for (String mv : sel.moves()) {
                drawGtsPill(context, bridge, uiCanvas, rx, mvy, rw, 15, 3.5f, COLOR_PILL_DARK, COLOR_PILL_BORDER);
                drawScaledText(context, this.textRenderer, truncate(this.textRenderer, "• " + mv, rw - 8),
                        rx + 5, mvy + 4.5f, 0.58f, COLOR_WHITE, true);
                mvy += 17;
            }

            // Bouton Chercher ce Pokémon au GTS
            int gtsBtnY = bodyY + bodyH - 24;
            drawBtn(context, bridge, uiCanvas, rx, gtsBtnY, rw, 18,
                    "★ Ouvrir GTS (" + truncate(this.textRenderer, m.displayName(), 60) + ")",
                    mouseX, mouseY, false, theme);
        }

        // Pied de page
        String foot = "Team Builder IA 100 % local & gratuit · Clique sur un Pokémon pour voir sa config optimale";
        drawScaledText(context, this.textRenderer, foot, wx + 10, footerY + 2, 0.60f, COLOR_SUBTEXT, true);
    }

    private int drawSpecBox(DrawContext context, HudCanvasBridge bridge, Object uiCanvas,
                            int x, int y, int w, String label, String val, int valColor) {
        drawGtsPill(context, bridge, uiCanvas, x, y, w, 24, 4.0f, COLOR_PILL_DARK, COLOR_PILL_BORDER);
        drawScaledText(context, this.textRenderer, label, x + 5, y + 3, 0.52f, COLOR_SUBTEXT, true);
        drawScaledText(context, this.textRenderer, truncate(this.textRenderer, val, w - 10),
                x + 5, y + 12, 0.60f, valColor, true);
        return y + 27;
    }

    private List<CandidateMon> getFilteredAnchorPool() {
        String normQ = normalize(anchorSearch);
        List<CandidateMon> out = new ArrayList<>();
        for (CandidateMon cm : activePool()) {
            if (normQ.isEmpty()
                    || normalize(cm.displayName()).contains(normQ)
                    || normalize(cm.speciesId()).contains(normQ)
                    || normalize(PokeStonksTeamBuilderEngine.getTypeFr(cm.type1())).contains(normQ)) {
                out.add(cm);
            }
        }
        return out;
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
        int closeY = wy + 8;
        if (mouseX >= closeX && mouseX < closeX + 14 && mouseY >= closeY && mouseY < closeY + 15) {
            this.close();
            return true;
        }

        // Toggle Source
        int srcW = 148;
        int srcX = wx + winW - 24 - srcW - 6;
        if (mouseX >= srcX && mouseX < srcX + srcW && mouseY >= wy + 8 && mouseY < wy + 23) {
            if (!playerMons.isEmpty()) {
                usePlayerPool = !usePlayerPool;
                selectedAnchor = null;
                anchorScroll = 0;
                regenerateTeam();
            }
            return true;
        }

        int bodyY = wy + 30;
        int footerY = wy + winH - 15;
        int bodyH = footerY - bodyY - 3;

        int leftW = 148;
        int leftX = wx + 6;
        int bx = leftX + 6;
        int bw = leftW - 12;

        // Modes
        TeamMode[] modes = TeamMode.values();
        int my = bodyY + 17;
        for (TeamMode m : modes) {
            if (mouseX >= bx && mouseX < bx + bw && mouseY >= my && mouseY < my + 16) {
                mode = m;
                regenerateTeam();
                return true;
            }
            my += 18;
        }

        int ancY = my + 4;
        if (mouseX >= bx && mouseX < bx + bw && mouseY >= ancY + 10 && mouseY < ancY + 24) {
            anchorSearchFocused = true;
            return true;
        }
        anchorSearchFocused = false;

        int clrY = ancY + 27;
        if (mouseX >= bx && mouseX < bx + bw && mouseY >= clrY && mouseY < clrY + 14) {
            selectedAnchor = null;
            regenerateTeam();
            return true;
        }

        int listY = clrY + 17;
        int genBtnY = bodyY + bodyH - 24;
        int listH = genBtnY - listY - 4;
        int maxAncRows = Math.max(1, listH / 15);
        List<CandidateMon> filteredPool = getFilteredAnchorPool();
        int ry = listY;
        for (int i = anchorScroll; i < Math.min(filteredPool.size(), anchorScroll + maxAncRows); i++) {
            if (mouseX >= bx && mouseX < bx + bw && mouseY >= ry && mouseY < ry + 14) {
                selectedAnchor = filteredPool.get(i);
                regenerateTeam();
                return true;
            }
            ry += 15;
        }

        if (mouseX >= bx && mouseX < bx + bw && mouseY >= genBtnY && mouseY < genBtnY + 18) {
            regenerateTeam();
            return true;
        }

        // Colonne centrale : sélection carte
        int rightW = Math.max(178, Math.round(winW * 0.28f));
        int midX = leftX + leftW + 5;
        int midW = winW - 12 - leftW - rightW - 10;
        if (currentResult != null) {
            int gridY = bodyY + 45;
            int covH = 68;
            int gridH = bodyH - 45 - covH - 10;
            int cardW = (midW - 18) / 2;
            int cardH = Math.max(44, (gridH - 8) / 3);
            List<RecommendedSlot> slots = currentResult.slots();
            for (int i = 0; i < slots.size(); i++) {
                int col = i % 2;
                int row = i / 2;
                int cx = midX + 6 + col * (cardW + 6);
                int cy = gridY + row * (cardH + 4);
                if (mouseX >= cx && mouseX < cx + cardW && mouseY >= cy && mouseY < cy + cardH) {
                    selectedSlotIdx = i;
                    return true;
                }
            }
        }

        // Colonne droite : bouton GTS
        int rightX = midX + midW + 5;
        int rx = rightX + 8;
        int rw = rightW - 16;
        int gtsBtnY = bodyY + bodyH - 24;
        if (mouseX >= rx && mouseX < rx + rw && mouseY >= gtsBtnY && mouseY < gtsBtnY + 18) {
            if (this.client != null && this.client.player != null && this.client.player.networkHandler != null) {
                this.client.setScreen(null);
                this.client.player.networkHandler.sendChatCommand("gts");
            }
            return true;
        }

        return super.mouseClicked(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double horizontalAmount, double verticalAmount) {
        int dir = verticalAmount > 0 ? -1 : 1;
        anchorScroll = Math.max(0, anchorScroll + dir);
        return true;
    }

    @Override
    public boolean charTyped(char chr, int modifiers) {
        if (anchorSearchFocused && chr >= 32 && chr != 127 && anchorSearch.length() < 28) {
            anchorSearch += chr;
            anchorScroll = 0;
            return true;
        }
        return super.charTyped(chr, modifiers);
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (keyCode == GLFW.GLFW_KEY_ESCAPE) {
            this.close();
            return true;
        }
        if (anchorSearchFocused && keyCode == GLFW.GLFW_KEY_BACKSPACE && !anchorSearch.isEmpty()) {
            anchorSearch = anchorSearch.substring(0, anchorSearch.length() - 1);
            anchorScroll = 0;
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    @Override
    public void close() {
        if (this.client != null) {
            this.client.setScreen(parent);
        }
    }

    private void drawBtn(DrawContext context, HudCanvasBridge bridge, Object uiCanvas,
                         int x, int y, int w, int h, String lbl, int mx, int my, boolean primary, PokeStonksTheme theme) {
        boolean hov = mx >= x && mx < x + w && my >= y && my < y + h;
        int bg = primary ? (hov ? 0xFFFFE566 : theme.accent) : (hov ? 0xFF1760B8 : COLOR_PILL_DARK);
        int border = primary ? COLOR_WHITE : COLOR_PILL_BORDER;
        int fg = primary ? theme.accentTextDark : COLOR_WHITE;
        drawGtsPill(context, bridge, uiCanvas, x, y, w, h, 4.0f, bg, border);
        int lw = Math.round(this.textRenderer.getWidth(lbl) * 0.62f);
        drawScaledText(context, this.textRenderer, truncate(this.textRenderer, lbl, w - 6),
                x + Math.max(3, (w - lw) / 2.0f), y + (h - 5) / 2.0f, 0.62f, fg, !primary);
    }

    private void drawMiniBtn(DrawContext context, HudCanvasBridge bridge, Object uiCanvas,
                             int x, int y, int w, int h, String lbl, int mx, int my, int color) {
        boolean hov = mx >= x && mx < x + w && my >= y && my < y + h;
        drawGtsPill(context, bridge, uiCanvas, x, y, w, h, 4.0f, hov ? 0xFF1760B8 : COLOR_PILL_BG, color);
        int lw = Math.round(this.textRenderer.getWidth(lbl) * 0.56f);
        drawScaledText(context, this.textRenderer, truncate(this.textRenderer, lbl, w - 4),
                x + Math.max(2, (w - lw) / 2.0f), y + 4.5f, 0.56f, color, true);
    }

    private static String normalize(String s) {
        if (s == null) return "";
        return Normalizer.normalize(s, Normalizer.Form.NFD)
                .replaceAll("\\p{M}+", "")
                .toLowerCase(Locale.ROOT)
                .trim();
    }
}
