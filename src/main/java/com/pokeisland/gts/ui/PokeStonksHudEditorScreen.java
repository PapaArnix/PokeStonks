package com.pokeisland.gts.ui;

import com.pokeisland.gts.client.GtsConfig;
import com.pokeisland.gts.client.GtsConfig.HudLayout;
import com.pokeisland.gts.client.PokeStonksHudProfileManager;
import com.pokeisland.gts.client.PokeStonksHudProfileManager.HudProfile;
import com.pokeisland.gts.ui.PokeStonksInGameHud.HudCanvasBridge;
import com.pokeisland.gts.ui.PokeStonksInGameHud.HudType;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.text.Text;
import org.lwjgl.glfw.GLFW;

import java.util.List;

import static com.pokeisland.gts.ui.PokeStonksInGameHud.*;

/**
 * Écran interactif d'édition et de configuration des HUDs PokéStonks (style GTS PokeIsland).
 *
 * Accessible en jeu via :
 * - La commande /pokestonks (ou /pokehud)
 * - La touche O (configurable dans les Contrôles Minecraft -> PokéStonks)
 * - Le bouton "⚙ Éditer les HUDs PokéStonks" affiché en bas à gauche quand le chat (T) est ouvert.
 *
 * Fonctionnalités :
 * - Glisser-déposer (Clic gauche) n'importe quel HUD pour le placer où l'on veut
 * - Clic droit sur un HUD (ou clic sur son bouton ON/OFF) pour l'activer / le désactiver
 * - Molette de la souris sur un HUD (ou boutons - / + du panneau central) pour changer sa taille (50% à 175%)
 * - Panneau central GTS rétractable listant tous les HUDs + l'option "Prix GTS dans le Lore des items"
 */
public class PokeStonksHudEditorScreen extends Screen {

    private final Screen parent;

    // État de glisser-déposer d'un module HUD
    private HudType draggingHud = null;
    private float dragOffsetX = 0.0f;
    private float dragOffsetY = 0.0f;
    private boolean snappedCenterX = false;
    private boolean snappedCenterY = false;

    private enum EditorTab {
        NORMAL, COMBAT, PROFILES
    }

    // État du panneau de contrôle central (déplaçable et rétractable)
    private int panelX = -1;
    private int panelY = -1;
    private boolean panelCollapsed = false;
    private EditorTab activeTab = EditorTab.NORMAL;
    private boolean draggingControlPanel = false;
    private int panelDragOffsetX = 0;
    private int panelDragOffsetY = 0;
    private int ctrlScroll = 0;

    // État de l'onglet Profils
    private String selectedProfileName = null;
    private String profileInputText = "";
    private boolean profileInputFocused = false;
    private String profileStatusMsg = "";
    private int profileStatusColor = COLOR_GREEN;
    private long profileStatusAt = 0L;

    private static final int CTRL_W = 264;
    private static final int CTRL_HEADER_H = 24;
    private static final int ROW_H = 13;
    private static final int ROW_GAP = 1;
    private static final int PROFILE_ROW_H = 15;
    private static final int PROFILE_ROW_GAP = 2;

    public PokeStonksHudEditorScreen(Screen parent) {
        super(Text.literal("PokéStonks - Éditeur de HUDs"));
        this.parent = parent;
        this.selectedProfileName = PokeStonksHudProfileManager.getActiveProfileName();
    }

    private boolean isCombatMode() {
        return activeTab == EditorTab.COMBAT;
    }

    private int getRowCountForMode() {
        if (activeTab == EditorTab.PROFILES) {
            return PokeStonksHudProfileManager.getProfiles().size();
        }
        boolean combat = isCombatMode();
        int count = 0;
        for (HudType t : HudType.values()) {
            if (t.combatOnly == combat) count++;
        }
        return combat ? (count + 2) : (count + 3);
    }

    private int getExpandedPanelHeight() {
        if (activeTab == EditorTab.PROFILES) {
            int rows = Math.max(3, getRowCountForMode());
            return 115 + rows * (PROFILE_ROW_H + PROFILE_ROW_GAP) + 26;
        }
        return 52 + getRowCountForMode() * (ROW_H + ROW_GAP) + 25;
    }

    private int getVisiblePanelHeight() {
        if (panelCollapsed) {
            return CTRL_HEADER_H;
        }
        return Math.min(getExpandedPanelHeight(), Math.max(170, this.height - 12));
    }

    private int getMaxScroll(int visPanelH) {
        if (activeTab == EditorTab.PROFILES) {
            int listTop = 115;
            int listBottom = visPanelH - 24;
            int visibleRowsH = Math.max(PROFILE_ROW_H, listBottom - listTop);
            int totalRowsH = getRowCountForMode() * (PROFILE_ROW_H + PROFILE_ROW_GAP);
            return Math.max(0, totalRowsH - visibleRowsH);
        }
        int listTop = 50;
        int listBottom = visPanelH - 24;
        int visibleRowsH = Math.max(ROW_H, listBottom - listTop);
        int totalRowsH = getRowCountForMode() * (ROW_H + ROW_GAP);
        return Math.max(0, totalRowsH - visibleRowsH);
    }

    @Override
    protected void init() {
        super.init();
        int curH = getVisiblePanelHeight();
        if (panelX < 0 || panelY < 0) {
            panelX = (this.width - CTRL_W) / 2;
            panelY = Math.max(6, (this.height - curH) / 2 + 10);
        } else {
            panelX = Math.max(4, Math.min(this.width - CTRL_W - 4, panelX));
            panelY = Math.max(4, Math.min(this.height - curH - 4, panelY));
        }
        ctrlScroll = Math.max(0, Math.min(getMaxScroll(curH), ctrlScroll));
    }

    @Override
    public void renderBackground(DrawContext context, int mouseX, int mouseY, float delta) {
        // Fond assombri léger pour bien voir l'emplacement exact en jeu
        context.fill(0, 0, this.width, this.height, 0x55041022);
    }

    @Override
    public void render(DrawContext context, int mouseX, int mouseY, float delta) {
        this.renderBackground(context, mouseX, mouseY, delta);

        // Lignes guides dorées lors de l'aimantation au centre de l'écran
        if (draggingHud != null && snappedCenterX) {
            context.fill(this.width / 2, 0, this.width / 2 + 1, this.height, 0xAAFFE74B);
        }
        if (draggingHud != null && snappedCenterY) {
            context.fill(0, this.height / 2, this.width, this.height / 2 + 1, 0xAAFFE74B);
        }

        HudType hoveredHud = findHoveredHud(mouseX, mouseY);

        // 1. Rendu des modules HUD du mode actif (Normal ou Combat) en mode aperçu (preview = true)
        boolean combatPreview = isCombatMode();
        for (HudType type : HudType.values()) {
            if (type.combatOnly != combatPreview) {
                continue;
            }
            HudLayout layout = PokeStonksInGameHud.getLayout(type);
            if (!layout.enabled) {
                continue;
            }
            PokeStonksInGameHud.renderSingleHud(context, this.textRenderer, type, this.width, this.height, true, 1.0f);

            float[] bounds = PokeStonksInGameHud.computeScreenBounds(type, this.textRenderer, this.width, this.height, true);
            int bx = Math.round(bounds[0]);
            int by = Math.round(bounds[1]);
            int bw = Math.round(bounds[2]);
            int bh = Math.round(bounds[3]);

            boolean isSelectedOrHovered = (type == draggingHud) || (type == hoveredHud && !isInsideControlPanel(mouseX, mouseY));
            int frameColor = isSelectedOrHovered
                    ? COLOR_GOLD
                    : (layout.enabled ? 0xAA4ADE80 : 0xAAFF6464);

            // Cadre de sélection autour du HUD
            PokeStonksInGameHud.drawRectBorder(context, bx - 1, by - 1, bw + 2, bh + 2, frameColor);

            // Bandeau d'étiquette et bouton [ON]/[OFF] au-dessus (ou en haut) du HUD
            int tagY = (by >= 15) ? (by - 13) : (by + 2);
            int tagH = 12;
            context.fill(bx, tagY, bx + bw, tagY + tagH, 0xDF082B59);
            PokeStonksInGameHud.drawRectBorder(context, bx, tagY, bw, tagH, frameColor);

            String pctStr = Math.round(layout.scale * 100f) + "%";
            String tagLabel = type.displayName + " · " + pctStr;
            PokeStonksInGameHud.drawScaledText(context, this.textRenderer,
                    PokeStonksInGameHud.truncate(this.textRenderer, tagLabel, bw - 34),
                    bx + 4, tagY + 2.5f, 0.72f, isSelectedOrHovered ? COLOR_GOLD : COLOR_WHITE, true);

            // Mini bouton ON/OFF directement sur le HUD
            int toggleW = 24;
            int toggleX = bx + bw - toggleW - 2;
            int toggleY = tagY + 1;
            int toggleH = tagH - 2;
            int toggleBg = layout.enabled ? 0xFF155E38 : 0xFF6E1C24;
            int toggleBorder = layout.enabled ? COLOR_GREEN : COLOR_RED_URGENT;
            context.fill(toggleX, toggleY, toggleX + toggleW, toggleY + toggleH, toggleBg);
            PokeStonksInGameHud.drawRectBorder(context, toggleX, toggleY, toggleW, toggleH, toggleBorder);

            String onOff = layout.enabled ? "ON" : "OFF";
            int onOffW = Math.round(this.textRenderer.getWidth(onOff) * 0.68f);
            PokeStonksInGameHud.drawScaledText(context, this.textRenderer, onOff,
                    toggleX + (toggleW - onOffW) / 2.0f, toggleY + 1.5f, 0.68f, toggleBorder, true);
        }

        // 2. Rendu du panneau de contrôle central GTS
        renderControlPanel(context, mouseX, mouseY);
    }

    private void renderControlPanel(DrawContext context, int mouseX, int mouseY) {
        int curH = getVisiblePanelHeight();
        int maxScroll = panelCollapsed ? 0 : getMaxScroll(curH);
        ctrlScroll = Math.max(0, Math.min(maxScroll, ctrlScroll));

        HudCanvasBridge canvasBridge = PokeStonksInGameHud.getCanvasBridge();
        Object uiCanvas = canvasBridge.isValid() ? canvasBridge.createCanvas(context) : null;

        PokeStonksInGameHud.drawGtsWindowPanel(context, canvasBridge, uiCanvas, panelX, panelY, CTRL_W, curH, 10.0f);

        // Barre de titre (déplaçable)
        PokeStonksInGameHud.drawGtsPill(context, canvasBridge, uiCanvas,
                panelX + 4, panelY + 4, CTRL_W - 8, 16, 5.5f, COLOR_PILL_DARK, COLOR_GOLD);
        context.drawText(this.textRenderer, "⚙ POKÉSTONKS · ÉDITEUR HUD", panelX + 9, panelY + 8, COLOR_GOLD, true);

        // Bouton Réduire/Agrandir [-] / [+] en haut à droite
        int colBtnX = panelX + CTRL_W - 22;
        int colBtnY = panelY + 6;
        String colSym = panelCollapsed ? "+" : "−";
        context.fill(colBtnX, colBtnY, colBtnX + 14, colBtnY + 12, COLOR_PILL_BG);
        PokeStonksInGameHud.drawRectBorder(context, colBtnX, colBtnY, 14, 12, COLOR_PILL_BORDER);
        context.drawText(this.textRenderer, colSym, colBtnX + 4, colBtnY + 2, COLOR_WHITE, true);

        if (panelCollapsed) {
            return;
        }

        // Barre de switch Normal / Combat / Profils
        int tabY = panelY + 23;
        int tabW = (CTRL_W - 20) / 3;
        drawMiniButton(context, panelX + 6, tabY, tabW, 14, "Normal", mouseX, mouseY, activeTab == EditorTab.NORMAL);
        drawMiniButton(context, panelX + 6 + tabW + 4, tabY, tabW, 14, "⚔ Combat", mouseX, mouseY, activeTab == EditorTab.COMBAT);
        drawMiniButton(context, panelX + 6 + (tabW + 4) * 2, tabY, tabW, 14, "📁 Profils", mouseX, mouseY, activeTab == EditorTab.PROFILES);

        if (activeTab == EditorTab.PROFILES) {
            renderProfilesTab(context, canvasBridge, uiCanvas, curH, mouseX, mouseY);
            int btnY = panelY + curH - 22;
            int resetW = 104;
            int saveW = CTRL_W - 12 - resetW - 6;
            drawMiniButton(context, panelX + 6, btnY, resetW, 17, "Réinitialiser", mouseX, mouseY, false);
            drawMiniButton(context, panelX + 6 + resetW + 6, btnY, saveW, 17, "✓ Enregistrer", mouseX, mouseY, true);
            return;
        }

        // Sous-titre d'aide
        String hint = "Glisser: déplacer · Clic droit: ON/OFF · Molette: taille";
        int hintW = Math.round(this.textRenderer.getWidth(hint) * 0.70f);
        PokeStonksInGameHud.drawScaledText(context, this.textRenderer, hint,
                panelX + (CTRL_W - hintW) / 2.0f, panelY + 40, 0.70f, COLOR_SUBTEXT, true);

        int listTop = panelY + 50;
        int listBottom = panelY + curH - 24;
        int rowY = listTop - ctrlScroll;

        context.draw();
        context.enableScissor(panelX + 4, listTop, panelX + CTRL_W - 4, listBottom);

        // Lignes des modules HUD du mode actif
        boolean combat = isCombatMode();
        for (HudType type : HudType.values()) {
            if (type.combatOnly != combat) {
                continue;
            }
            if (rowY + ROW_H >= listTop && rowY <= listBottom) {
                HudLayout layout = PokeStonksInGameHud.getLayout(type);
                PokeStonksInGameHud.drawGtsPill(context, canvasBridge, uiCanvas,
                        panelX + 6, rowY, CTRL_W - 12, ROW_H, 4.5f, COLOR_PILL_BG,
                        layout.enabled ? COLOR_PILL_BORDER : 0x88FF6464);

                PokeStonksInGameHud.drawScaledText(context, this.textRenderer, type.displayName,
                        panelX + 12, rowY + 3.0f, 0.88f, layout.enabled ? COLOR_WHITE : COLOR_MUTED, true);

                // Boutons [-] [100%] [+] pour la taille
                int minusX = panelX + 128;
                int plusX = panelX + 172;
                drawMiniButton(context, minusX, rowY + 1, 14, ROW_H - 2, "−", mouseX, mouseY, false);

                String scaleTxt = Math.round(layout.scale * 100f) + "%";
                int stW = Math.round(this.textRenderer.getWidth(scaleTxt) * 0.75f);
                PokeStonksInGameHud.drawScaledText(context, this.textRenderer, scaleTxt,
                        minusX + 15 + (28 - stW) / 2.0f, rowY + 3.5f, 0.75f, COLOR_GOLD, true);

                drawMiniButton(context, plusX, rowY + 1, 14, ROW_H - 2, "+", mouseX, mouseY, false);

                // Bouton Interrupteur [ACTIF] / [OFF]
                int togX = panelX + CTRL_W - 58;
                int togW = 48;
                drawTogglePill(context, togX, rowY + 1, togW, ROW_H - 2, layout.enabled, mouseX, mouseY);
            }
            rowY += ROW_H + ROW_GAP;
        }

        GtsConfig cfg = GtsConfig.get();
        if (!combat) {
            // Ligne bonus : Sens du Sélecteur d'équipe (Vertical / Horizontal)
            if (rowY + ROW_H >= listTop && rowY <= listBottom) {
                PokeStonksInGameHud.drawGtsPill(context, canvasBridge, uiCanvas,
                        panelX + 6, rowY, CTRL_W - 12, ROW_H, 4.5f, COLOR_PILL_BG, COLOR_GOLD);
                PokeStonksInGameHud.drawScaledText(context, this.textRenderer, "Sens Sélecteur Équipe",
                        panelX + 12, rowY + 3.0f, 0.88f, COLOR_WHITE, true);
                String oriTxt = cfg.partySelectorHorizontal ? "HORIZ." : "VERT.";
                drawMiniButton(context, panelX + CTRL_W - 58, rowY + 1, 48, ROW_H - 2, oriTxt, mouseX, mouseY, false);
            }
            rowY += ROW_H + ROW_GAP;

            // Ligne bonus : Prix GTS dans le Lore des items
            if (rowY + ROW_H >= listTop && rowY <= listBottom) {
                PokeStonksInGameHud.drawGtsPill(context, canvasBridge, uiCanvas,
                        panelX + 6, rowY, CTRL_W - 12, ROW_H, 4.5f, COLOR_PILL_BG,
                        cfg.showPriceInItemLore ? COLOR_PILL_BORDER : 0x88FF6464);
                PokeStonksInGameHud.drawScaledText(context, this.textRenderer, "Prix GTS dans le Lore",
                        panelX + 12, rowY + 3.0f, 0.88f, cfg.showPriceInItemLore ? COLOR_WHITE : COLOR_MUTED, true);
                drawTogglePill(context, panelX + CTRL_W - 58, rowY + 1, 48, ROW_H - 2, cfg.showPriceInItemLore, mouseX, mouseY);
            }
            rowY += ROW_H + ROW_GAP;

            // Ligne bonus : Thème visuel global (5 thèmes)
            if (rowY + ROW_H >= listTop && rowY <= listBottom) {
                PokeStonksTheme curTheme = PokeStonksTheme.current();
                PokeStonksInGameHud.drawGtsPill(context, canvasBridge, uiCanvas,
                        panelX + 6, rowY, CTRL_W - 12, ROW_H, 4.5f, COLOR_PILL_BG, curTheme.accent);
                PokeStonksInGameHud.drawScaledText(context, this.textRenderer, "Thème Visuel",
                        panelX + 12, rowY + 3.0f, 0.88f, COLOR_WHITE, true);
                drawMiniButton(context, panelX + CTRL_W - 88, rowY + 1, 78, ROW_H - 2, curTheme.displayName, mouseX, mouseY, false);
            }
        } else {
            if (rowY + ROW_H >= listTop && rowY <= listBottom) {
                PokeStonksInGameHud.drawGtsPill(context, canvasBridge, uiCanvas,
                        panelX + 6, rowY, CTRL_W - 12, ROW_H, 4.5f, COLOR_PILL_BG,
                        cfg.hideNonCombatHudsInBattle ? COLOR_PILL_BORDER : 0x88FF6464);
                PokeStonksInGameHud.drawScaledText(context, this.textRenderer, "Masquer hors-combat",
                        panelX + 12, rowY + 3.0f, 0.88f, cfg.hideNonCombatHudsInBattle ? COLOR_WHITE : COLOR_MUTED, true);
                drawTogglePill(context, panelX + CTRL_W - 58, rowY + 1, 48, ROW_H - 2, cfg.hideNonCombatHudsInBattle, mouseX, mouseY);
            }
            rowY += ROW_H + ROW_GAP;
            if (rowY + ROW_H >= listTop && rowY <= listBottom) {
                PokeStonksInGameHud.drawGtsPill(context, canvasBridge, uiCanvas,
                        panelX + 6, rowY, CTRL_W - 12, ROW_H, 4.5f, COLOR_PILL_BG,
                        cfg.battleAttackAnimations ? COLOR_PILL_BORDER : 0x88FF6464);
                PokeStonksInGameHud.drawScaledText(context, this.textRenderer, "Animations attaques (Beta)",
                        panelX + 12, rowY + 3.0f, 0.82f, cfg.battleAttackAnimations ? COLOR_WHITE : COLOR_MUTED, true);
                drawTogglePill(context, panelX + CTRL_W - 58, rowY + 1, 48, ROW_H - 2, cfg.battleAttackAnimations, mouseX, mouseY);
            }
        }

        context.draw();
        context.disableScissor();

        // Boutons d'action fixes en bas : [Réinitialiser] et [✓ Enregistrer]
        int btnY = panelY + curH - 22;
        int resetW = 104;
        int saveW = CTRL_W - 12 - resetW - 6;
        drawMiniButton(context, panelX + 6, btnY, resetW, 17, "Réinitialiser", mouseX, mouseY, false);
        drawMiniButton(context, panelX + 6 + resetW + 6, btnY, saveW, 17, "✓ Enregistrer", mouseX, mouseY, true);
    }

    private void setProfileStatus(String msg, int color) {
        this.profileStatusMsg = msg;
        this.profileStatusColor = color;
        this.profileStatusAt = System.currentTimeMillis();
    }

    private void renderProfilesTab(
            DrawContext context,
            HudCanvasBridge canvasBridge,
            Object uiCanvas,
            int curH,
            int mouseX,
            int mouseY
    ) {
        String activeName = PokeStonksHudProfileManager.getActiveProfileName();
        PokeStonksInGameHud.drawScaledText(context, this.textRenderer,
                "Profil actif : " + PokeStonksInGameHud.truncate(this.textRenderer, activeName, CTRL_W - 72),
                panelX + 8, panelY + 40, 0.78f, COLOR_GOLD, true);

        // Champ texte (nom du profil ou code à importer)
        int inputX = panelX + 6;
        int inputY = panelY + 51;
        int inputW = CTRL_W - 12;
        int inputH = 15;
        int inputBorder = profileInputFocused ? COLOR_GOLD : COLOR_PILL_BORDER;
        context.fill(inputX, inputY, inputX + inputW, inputY + inputH, 0xEE061936);
        PokeStonksInGameHud.drawRectBorder(context, inputX, inputY, inputW, inputH, inputBorder);

        if (profileInputText.isEmpty() && !profileInputFocused) {
            PokeStonksInGameHud.drawScaledText(context, this.textRenderer,
                    "Nom du profil ou code POKESTONKS-HUD:...",
                    inputX + 4, inputY + 4, 0.72f, COLOR_MUTED, false);
        } else {
            String cursor = (profileInputFocused && (System.currentTimeMillis() / 500L) % 2L == 0L) ? "_" : "";
            String visible = profileInputText + cursor;
            while (Math.round(this.textRenderer.getWidth(visible) * 0.78f) > inputW - 8 && visible.length() > 1) {
                visible = visible.substring(1);
            }
            PokeStonksInGameHud.drawScaledText(context, this.textRenderer,
                    visible, inputX + 4, inputY + 4, 0.78f, COLOR_WHITE, false);
        }

        // Ligne 1 : [+ Créer] et [✎ Renommer]
        int halfW = (CTRL_W - 16) / 2;
        int actY1 = panelY + 69;
        drawMiniButton(context, panelX + 6, actY1, halfW, 14, "+ Créer / Sauver", mouseX, mouseY, false);
        drawMiniButton(context, panelX + 6 + halfW + 4, actY1, halfW, 14, "✎ Renommer", mouseX, mouseY, false);

        // Ligne 2 : [Exporter] et [Importer]
        int actY2 = panelY + 86;
        drawMiniButton(context, panelX + 6, actY2, halfW, 14, "Exporter (Copier)", mouseX, mouseY, false);
        drawMiniButton(context, panelX + 6 + halfW + 4, actY2, halfW, 14, "Importer (Coller)", mouseX, mouseY, true);

        // Message de statut
        boolean showStatus = !profileStatusMsg.isEmpty() && (System.currentTimeMillis() - profileStatusAt) < 4500L;
        String statusLine = showStatus ? profileStatusMsg : "Cliquez un profil ci-dessous pour le sélectionner";
        int statusCol = showStatus ? profileStatusColor : COLOR_SUBTEXT;
        PokeStonksInGameHud.drawScaledText(context, this.textRenderer,
                PokeStonksInGameHud.truncate(this.textRenderer, statusLine, CTRL_W - 16),
                panelX + 8, panelY + 104, 0.72f, statusCol, true);

        // Liste scrollable des profils
        int listTop = panelY + 115;
        int listBottom = panelY + curH - 24;
        int rowY = listTop - ctrlScroll;

        context.draw();
        context.enableScissor(panelX + 4, listTop, panelX + CTRL_W - 4, listBottom);

        List<HudProfile> profiles = PokeStonksHudProfileManager.getProfiles();
        for (HudProfile p : profiles) {
            if (rowY + PROFILE_ROW_H >= listTop && rowY <= listBottom) {
                boolean isActive = p.name != null && p.name.equalsIgnoreCase(activeName);
                boolean isSelected = p.name != null && p.name.equalsIgnoreCase(selectedProfileName);
                int border = isSelected ? COLOR_GOLD : (isActive ? COLOR_GREEN : COLOR_PILL_BORDER);
                PokeStonksInGameHud.drawGtsPill(context, canvasBridge, uiCanvas,
                        panelX + 6, rowY, CTRL_W - 12, PROFILE_ROW_H, 4.5f,
                        isSelected ? 0xEB1258A8 : COLOR_PILL_BG, border);

                String label = (isActive ? "★ " : "") + p.name;
                PokeStonksInGameHud.drawScaledText(context, this.textRenderer,
                        PokeStonksInGameHud.truncate(this.textRenderer, label, CTRL_W - 102),
                        panelX + 11, rowY + 4, 0.80f, isActive ? COLOR_GOLD : COLOR_WHITE, true);

                int delX = panelX + CTRL_W - 22;
                int updX = delX - 28;
                int loadX = updX - 42;
                drawMiniButton(context, loadX, rowY + 1, 40, PROFILE_ROW_H - 2,
                        isActive ? "Actif" : "Charger", mouseX, mouseY, false);
                drawMiniButton(context, updX, rowY + 1, 26, PROFILE_ROW_H - 2,
                        "MàJ", mouseX, mouseY, false);
                drawMiniButton(context, delX, rowY + 1, 14, PROFILE_ROW_H - 2,
                        "✕", mouseX, mouseY, false);
            }
            rowY += PROFILE_ROW_H + PROFILE_ROW_GAP;
        }

        context.draw();
        context.disableScissor();
    }

    private void drawMiniButton(DrawContext context, int x, int y, int w, int h, String label, int mouseX, int mouseY, boolean goldPrimary) {
        boolean hovered = mouseX >= x && mouseX < x + w && mouseY >= y && mouseY < y + h;
        int bg = goldPrimary
                ? (hovered ? 0xFFFFF078 : COLOR_GOLD)
                : (hovered ? 0xFF1760B8 : COLOR_PILL_DARK);
        int border = goldPrimary ? COLOR_GOLD_BOTTOM : (hovered ? COLOR_GOLD : COLOR_PILL_BORDER);
        int fg = goldPrimary ? COLOR_GOLD_TEXT_DARK : COLOR_WHITE;

        context.fill(x, y, x + w, y + h, bg);
        PokeStonksInGameHud.drawRectBorder(context, x, y, w, h, border);
        int lw = this.textRenderer.getWidth(label);
        context.drawText(this.textRenderer, label, x + (w - lw) / 2, y + (h - 8) / 2, fg, !goldPrimary);
    }

    private void drawTogglePill(DrawContext context, int x, int y, int w, int h, boolean enabled, int mouseX, int mouseY) {
        boolean hovered = mouseX >= x && mouseX < x + w && mouseY >= y && mouseY < y + h;
        int bg = enabled
                ? (hovered ? 0xFF1D7A4A : 0xFF145935)
                : (hovered ? 0xFF8C232E : 0xFF631820);
        int border = enabled ? COLOR_GREEN : COLOR_RED_URGENT;
        String txt = enabled ? "ACTIF" : "OFF";

        context.fill(x, y, x + w, y + h, bg);
        PokeStonksInGameHud.drawRectBorder(context, x, y, w, h, border);
        int tw = Math.round(this.textRenderer.getWidth(txt) * 0.78f);
        PokeStonksInGameHud.drawScaledText(context, this.textRenderer, txt,
                x + (w - tw) / 2.0f, y + 3, 0.78f, border, true);
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        int mx = (int) mouseX;
        int my = (int) mouseY;

        // 1. Interaction avec le panneau de contrôle central
        if (isInsideControlPanel(mx, my)) {
            return handleControlPanelClick(mx, my, button);
        }
        profileInputFocused = false;

        // 2. Interaction avec les modules HUD du mode actif
        boolean combat = isCombatMode();
        HudType[] types = HudType.values();
        for (int i = types.length - 1; i >= 0; i--) {
            HudType type = types[i];
            if (type.combatOnly != combat) {
                continue;
            }
            HudLayout layout = PokeStonksInGameHud.getLayout(type);
            if (!layout.enabled) {
                continue;
            }
            float[] bounds = PokeStonksInGameHud.computeScreenBounds(type, this.textRenderer, this.width, this.height, true);
            int bx = Math.round(bounds[0]);
            int by = Math.round(bounds[1]);
            int bw = Math.round(bounds[2]);
            int bh = Math.round(bounds[3]);

            int tagY = (by >= 15) ? (by - 13) : (by + 2);
            int tagH = 12;
            int toggleW = 24;
            int toggleX = bx + bw - toggleW - 2;
            int toggleY = tagY + 1;
            int toggleH = tagH - 2;

            // Clic sur le badge [ON]/[OFF] du HUD
            if (button == 0 && mx >= toggleX && mx <= toggleX + toggleW && my >= toggleY && my <= toggleY + toggleH) {
                layout.enabled = !layout.enabled;
                GtsConfig.save();
                return true;
            }

            boolean insideBox = mx >= bx && mx <= bx + bw && my >= Math.min(by, tagY) && my <= by + bh;
            if (insideBox) {
                if (button == 1) {
                    // Clic droit -> Active / Désactive directement le HUD
                    layout.enabled = !layout.enabled;
                    GtsConfig.save();
                    return true;
                } else if (button == 0) {
                    // Clic gauche -> Démarre le déplacement (Drag & Drop)
                    draggingHud = type;
                    dragOffsetX = (float) mouseX - bounds[0];
                    dragOffsetY = (float) mouseY - bounds[1];
                    return true;
                }
            }
        }

        return super.mouseClicked(mouseX, mouseY, button);
    }

    private boolean handleControlPanelClick(int mx, int my, int button) {
        if (button != 0) {
            return true;
        }

        // Bouton Réduire/Agrandir [-] / [+]
        int colBtnX = panelX + CTRL_W - 22;
        int colBtnY = panelY + 6;
        if (mx >= colBtnX && mx <= colBtnX + 14 && my >= colBtnY && my <= colBtnY + 12) {
            panelCollapsed = !panelCollapsed;
            return true;
        }

        // Barre de titre -> Déplacer le panneau central
        if (my >= panelY && my <= panelY + 22) {
            draggingControlPanel = true;
            panelDragOffsetX = mx - panelX;
            panelDragOffsetY = my - panelY;
            return true;
        }

        if (panelCollapsed) {
            return true;
        }

        int tabY = panelY + 23;
        int tabW = (CTRL_W - 20) / 3;
        if (my >= tabY && my <= tabY + 14) {
            if (mx >= panelX + 6 && mx <= panelX + 6 + tabW) {
                activeTab = EditorTab.NORMAL;
                ctrlScroll = 0;
                draggingHud = null;
                profileInputFocused = false;
                return true;
            }
            if (mx >= panelX + 6 + tabW + 4 && mx <= panelX + 6 + tabW * 2 + 4) {
                activeTab = EditorTab.COMBAT;
                ctrlScroll = 0;
                draggingHud = null;
                profileInputFocused = false;
                return true;
            }
            if (mx >= panelX + 6 + (tabW + 4) * 2 && mx <= panelX + 6 + tabW * 3 + 8) {
                activeTab = EditorTab.PROFILES;
                ctrlScroll = 0;
                draggingHud = null;
                if (selectedProfileName == null) {
                    selectedProfileName = PokeStonksHudProfileManager.getActiveProfileName();
                }
                return true;
            }
        }

        int curH = getVisiblePanelHeight();
        int btnY = panelY + curH - 22;
        int resetW = 104;
        int saveW = CTRL_W - 12 - resetW - 6;
        if (my >= btnY && my <= btnY + 17) {
            if (mx >= panelX + 6 && mx <= panelX + 6 + resetW) {
                GtsConfig.get().resetHudLayouts();
                return true;
            }
            if (mx >= panelX + 6 + resetW + 6 && mx <= panelX + 6 + resetW + 6 + saveW) {
                this.close();
                return true;
            }
        }

        if (activeTab == EditorTab.PROFILES) {
            return handleProfilesTabClick(mx, my, curH);
        }

        int listTop = panelY + 50;
        int listBottom = panelY + curH - 24;
        if (my < listTop || my > listBottom) {
            return true;
        }

        int rowY = listTop - ctrlScroll;
        boolean combat = isCombatMode();

        for (HudType type : HudType.values()) {
            if (type.combatOnly != combat) {
                continue;
            }
            HudLayout layout = PokeStonksInGameHud.getLayout(type);
            int minusX = panelX + 128;
            int plusX = panelX + 172;
            int togX = panelX + CTRL_W - 58;

            if (my >= rowY && my <= rowY + ROW_H) {
                if (mx >= minusX && mx <= minusX + 14) {
                    layout.scale = GtsConfig.clamp(Math.round((layout.scale - 0.05f) * 20f) / 20f, 0.5f, 1.75f);
                    GtsConfig.save();
                    return true;
                }
                if (mx >= plusX && mx <= plusX + 14) {
                    layout.scale = GtsConfig.clamp(Math.round((layout.scale + 0.05f) * 20f) / 20f, 0.5f, 1.75f);
                    GtsConfig.save();
                    return true;
                }
                if (mx >= togX && mx <= togX + 48) {
                    layout.enabled = !layout.enabled;
                    GtsConfig.save();
                    return true;
                }
            }
            rowY += ROW_H + ROW_GAP;
        }

        if (!combat) {
            // Ligne Sens du Sélecteur d'équipe
            GtsConfig cfg = GtsConfig.get();
            int togX = panelX + CTRL_W - 58;
            if (my >= rowY && my <= rowY + ROW_H && mx >= togX && mx <= togX + 48) {
                cfg.partySelectorHorizontal = !cfg.partySelectorHorizontal;
                GtsConfig.save();
                return true;
            }
            rowY += ROW_H + ROW_GAP;

            // Ligne Prix GTS dans le Lore
            if (my >= rowY && my <= rowY + ROW_H && mx >= togX && mx <= togX + 48) {
                cfg.showPriceInItemLore = !cfg.showPriceInItemLore;
                GtsConfig.save();
                return true;
            }
            rowY += ROW_H + ROW_GAP;

            // Ligne Thème Visuel (cycle entre les 5 thèmes)
            int themeBtnX = panelX + CTRL_W - 88;
            if (my >= rowY && my <= rowY + ROW_H && mx >= themeBtnX && mx <= themeBtnX + 78) {
                cfg.themeId = PokeStonksTheme.current().next().id;
                GtsConfig.save();
                return true;
            }
        } else {
            GtsConfig cfg = GtsConfig.get();
            int togX = panelX + CTRL_W - 58;
            if (my >= rowY && my <= rowY + ROW_H && mx >= togX && mx <= togX + 48) {
                cfg.hideNonCombatHudsInBattle = !cfg.hideNonCombatHudsInBattle;
                GtsConfig.save();
                return true;
            }
            rowY += ROW_H + ROW_GAP;
            if (my >= rowY && my <= rowY + ROW_H && mx >= togX && mx <= togX + 48) {
                cfg.battleAttackAnimations = !cfg.battleAttackAnimations;
                GtsConfig.save();
                return true;
            }
        }

        return true;
    }

    private boolean handleProfilesTabClick(int mx, int my, int curH) {
        int inputX = panelX + 6;
        int inputY = panelY + 51;
        int inputW = CTRL_W - 12;
        int inputH = 15;
        if (mx >= inputX && mx <= inputX + inputW && my >= inputY && my <= inputY + inputH) {
            profileInputFocused = true;
            return true;
        }
        profileInputFocused = false;

        int halfW = (CTRL_W - 16) / 2;
        int actY1 = panelY + 69;
        if (my >= actY1 && my <= actY1 + 14) {
            if (mx >= panelX + 6 && mx <= panelX + 6 + halfW) {
                String desired = profileInputText.trim();
                HudProfile created = PokeStonksHudProfileManager.saveCurrentAsNew(desired);
                selectedProfileName = created.name;
                profileInputText = created.name;
                setProfileStatus("✓ Profil '" + created.name + "' créé !", COLOR_GREEN);
                return true;
            }
            if (mx >= panelX + 6 + halfW + 4 && mx <= panelX + 6 + halfW * 2 + 4) {
                String target = (selectedProfileName != null) ? selectedProfileName : PokeStonksHudProfileManager.getActiveProfileName();
                String desired = profileInputText.trim();
                if (desired.isEmpty()) {
                    setProfileStatus("Entrez un nouveau nom dans le champ ci-dessus.", COLOR_RED_URGENT);
                    return true;
                }
                String renamed = PokeStonksHudProfileManager.renameProfile(target, desired);
                if (renamed != null) {
                    selectedProfileName = renamed;
                    profileInputText = renamed;
                    setProfileStatus("✓ Renommé en '" + renamed + "' !", COLOR_GREEN);
                } else {
                    setProfileStatus("Aucun profil sélectionné.", COLOR_RED_URGENT);
                }
                return true;
            }
        }

        int actY2 = panelY + 86;
        if (my >= actY2 && my <= actY2 + 14) {
            if (mx >= panelX + 6 && mx <= panelX + 6 + halfW) {
                String target = (selectedProfileName != null) ? selectedProfileName : PokeStonksHudProfileManager.getActiveProfileName();
                String code = PokeStonksHudProfileManager.exportProfileCode(target);
                if (this.client != null && this.client.keyboard != null) {
                    this.client.keyboard.setClipboard(code);
                }
                setProfileStatus("✓ Code de '" + target + "' copié dans le presse-papiers !", COLOR_GREEN);
                return true;
            }
            if (mx >= panelX + 6 + halfW + 4 && mx <= panelX + 6 + halfW * 2 + 4) {
                String raw = profileInputText.trim();
                if (!raw.startsWith("POKESTONKS-HUD:") && !raw.startsWith("{")) {
                    raw = (this.client != null && this.client.keyboard != null) ? this.client.keyboard.getClipboard() : "";
                }
                try {
                    HudProfile imported = PokeStonksHudProfileManager.importProfileCode(raw);
                    selectedProfileName = imported.name;
                    profileInputText = imported.name;
                    setProfileStatus("✓ Profil '" + imported.name + "' importé et appliqué !", COLOR_GREEN);
                } catch (IllegalArgumentException ex) {
                    setProfileStatus("✕ " + ex.getMessage(), COLOR_RED_URGENT);
                }
                return true;
            }
        }

        int listTop = panelY + 115;
        int listBottom = panelY + curH - 24;
        if (my < listTop || my > listBottom) {
            return true;
        }

        int rowY = listTop - ctrlScroll;
        List<HudProfile> profiles = PokeStonksHudProfileManager.getProfiles();
        for (int i = 0; i < profiles.size(); i++) {
            HudProfile p = profiles.get(i);
            if (my >= rowY && my <= rowY + PROFILE_ROW_H) {
                int delX = panelX + CTRL_W - 22;
                int updX = delX - 28;
                int loadX = updX - 42;
                if (mx >= loadX && mx <= loadX + 40) {
                    PokeStonksHudProfileManager.loadProfile(p.name);
                    selectedProfileName = p.name;
                    profileInputText = p.name;
                    setProfileStatus("✓ Profil '" + p.name + "' chargé !", COLOR_GREEN);
                    return true;
                }
                if (mx >= updX && mx <= updX + 26) {
                    PokeStonksHudProfileManager.updateProfile(p.name);
                    selectedProfileName = p.name;
                    profileInputText = p.name;
                    setProfileStatus("✓ Profil '" + p.name + "' mis à jour !", COLOR_GREEN);
                    return true;
                }
                if (mx >= delX && mx <= delX + 14) {
                    String deleted = p.name;
                    PokeStonksHudProfileManager.deleteProfile(deleted);
                    selectedProfileName = PokeStonksHudProfileManager.getActiveProfileName();
                    setProfileStatus("Profil '" + deleted + "' supprimé.", COLOR_GOLD);
                    return true;
                }
                selectedProfileName = p.name;
                profileInputText = p.name;
                return true;
            }
            rowY += PROFILE_ROW_H + PROFILE_ROW_GAP;
        }
        return true;
    }

    @Override
    public boolean mouseDragged(double mouseX, double mouseY, int button, double deltaX, double deltaY) {
        if (button == 0 && draggingControlPanel) {
            int curH = getVisiblePanelHeight();
            panelX = Math.max(4, Math.min(this.width - CTRL_W - 4, (int) mouseX - panelDragOffsetX));
            panelY = Math.max(4, Math.min(this.height - curH - 4, (int) mouseY - panelDragOffsetY));
            return true;
        }

        if (button == 0 && draggingHud != null) {
            HudLayout layout = PokeStonksInGameHud.getLayout(draggingHud);
            float[] bounds = PokeStonksInGameHud.computeScreenBounds(draggingHud, this.textRenderer, this.width, this.height, true);
            float scaledW = bounds[2];
            float scaledH = bounds[3];

            float targetX = (float) mouseX - dragOffsetX;
            float targetY = (float) mouseY - dragOffsetY;

            float availW = Math.max(1.0f, this.width - 2 * MARGIN - scaledW);
            float availH = Math.max(1.0f, this.height - 2 * MARGIN - scaledH);

            float newRatioX = GtsConfig.clamp((targetX - MARGIN) / availW, 0.0f, 1.0f);
            float newRatioY = GtsConfig.clamp((targetY - MARGIN) / availH, 0.0f, 1.0f);

            // Aimantation douce au centre (0.5) et aux bords (0.0 / 1.0)
            snappedCenterX = Math.abs(newRatioX - 0.5f) < 0.022f;
            snappedCenterY = Math.abs(newRatioY - 0.5f) < 0.022f;
            if (snappedCenterX) newRatioX = 0.5f;
            else if (newRatioX < 0.015f) newRatioX = 0.0f;
            else if (newRatioX > 0.985f) newRatioX = 1.0f;

            if (snappedCenterY) newRatioY = 0.5f;
            else if (newRatioY < 0.015f) newRatioY = 0.0f;
            else if (newRatioY > 0.985f) newRatioY = 1.0f;

            layout.x = newRatioX;
            layout.y = newRatioY;
            return true;
        }

        return super.mouseDragged(mouseX, mouseY, button, deltaX, deltaY);
    }

    @Override
    public boolean mouseReleased(double mouseX, double mouseY, int button) {
        if (button == 0) {
            if (draggingHud != null) {
                draggingHud = null;
                snappedCenterX = false;
                snappedCenterY = false;
                GtsConfig.save();
                return true;
            }
            if (draggingControlPanel) {
                draggingControlPanel = false;
                return true;
            }
        }
        return super.mouseReleased(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double horizontalAmount, double verticalAmount) {
        if (isInsideControlPanel((int) mouseX, (int) mouseY)) {
            if (!panelCollapsed && verticalAmount != 0) {
                int maxScroll = getMaxScroll(getVisiblePanelHeight());
                int delta = verticalAmount < 0 ? (ROW_H + ROW_GAP) : -(ROW_H + ROW_GAP);
                ctrlScroll = Math.max(0, Math.min(maxScroll, ctrlScroll + delta));
                return true;
            }
        } else {
            HudType hovered = findHoveredHud((int) mouseX, (int) mouseY);
            if (hovered != null && verticalAmount != 0) {
                HudLayout layout = PokeStonksInGameHud.getLayout(hovered);
                float step = verticalAmount > 0 ? 0.05f : -0.05f;
                layout.scale = GtsConfig.clamp(Math.round((layout.scale + step) * 20f) / 20f, 0.5f, 1.75f);
                GtsConfig.save();
                return true;
            }
        }
        return super.mouseScrolled(mouseX, mouseY, horizontalAmount, verticalAmount);
    }

    private boolean isInsideControlPanel(int mx, int my) {
        int curH = getVisiblePanelHeight();
        return mx >= panelX && mx <= panelX + CTRL_W && my >= panelY && my <= panelY + curH;
    }

    private HudType findHoveredHud(int mx, int my) {
        boolean combat = isCombatMode();
        HudType[] types = HudType.values();
        for (int i = types.length - 1; i >= 0; i--) {
            HudType type = types[i];
            if (type.combatOnly != combat) {
                continue;
            }
            if (!PokeStonksInGameHud.getLayout(type).enabled) {
                continue;
            }
            float[] bounds = PokeStonksInGameHud.computeScreenBounds(type, this.textRenderer, this.width, this.height, true);
            int bx = Math.round(bounds[0]);
            int by = Math.round(bounds[1]);
            int bw = Math.round(bounds[2]);
            int bh = Math.round(bounds[3]);
            int tagY = (by >= 15) ? (by - 13) : (by + 2);
            if (mx >= bx && mx <= bx + bw && my >= Math.min(by, tagY) && my <= by + bh) {
                return type;
            }
        }
        return null;
    }

    @Override
    public boolean charTyped(char chr, int modifiers) {
        if (activeTab == EditorTab.PROFILES && profileInputFocused) {
            if (chr >= 32 && chr != 127 && profileInputText.length() < 4096) {
                profileInputText += chr;
                return true;
            }
        }
        return super.charTyped(chr, modifiers);
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (activeTab == EditorTab.PROFILES && profileInputFocused) {
            if (keyCode == GLFW.GLFW_KEY_ESCAPE) {
                profileInputFocused = false;
                return true;
            }
            if (keyCode == GLFW.GLFW_KEY_BACKSPACE && !profileInputText.isEmpty()) {
                profileInputText = profileInputText.substring(0, profileInputText.length() - 1);
                return true;
            }
            if ((modifiers & GLFW.GLFW_MOD_CONTROL) != 0 && keyCode == GLFW.GLFW_KEY_V) {
                if (this.client != null && this.client.keyboard != null) {
                    String clip = this.client.keyboard.getClipboard();
                    if (clip != null && !clip.isEmpty()) {
                        String combined = profileInputText + clip.trim();
                        profileInputText = combined.length() > 4096 ? combined.substring(0, 4096) : combined;
                    }
                }
                return true;
            }
            if ((modifiers & GLFW.GLFW_MOD_CONTROL) != 0 && keyCode == GLFW.GLFW_KEY_A) {
                profileInputText = "";
                return true;
            }
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    @Override
    public void close() {
        GtsConfig.save();
        if (this.client != null) {
            this.client.setScreen(this.parent);
        }
    }

    @Override
    public boolean shouldPause() {
        return false;
    }
}
