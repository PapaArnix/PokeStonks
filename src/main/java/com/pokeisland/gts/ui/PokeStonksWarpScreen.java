package com.pokeisland.gts.ui;

import com.pokeisland.gts.hud.PokeStonksWarpManager;
import com.pokeisland.gts.hud.PokeStonksWarpManager.WarpEntry;
import com.pokeisland.gts.ui.PokeStonksInGameHud.HudCanvasBridge;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.text.Text;
import org.lwjgl.glfw.GLFW;

import java.util.List;

import static com.pokeisland.gts.ui.PokeStonksInGameHud.*;

/**
 * Menu des Warps PokéStonks (même style que la Messagerie Privée) :
 * - Barre de recherche + filtres par catégorie (Tout, Favoris ★, Villes, Zones, Shops, Autre)
 * - Favoris épinglés en haut, téléportation en 1 clic (/warp <nom>)
 * - Ajout manuel + bouton Scanner (/warps)
 */
public class PokeStonksWarpScreen extends Screen {

    private final Screen parent;
    private String selectedFilter = "Tout";
    private String searchDraft = "";
    private String newWarpDraft = "";
    private int newCategoryIdx = 0;
    private int activeField = 0; // 0 = recherche, 1 = nouveau warp
    private int scrollOffset = 0;

    public PokeStonksWarpScreen(Screen parent) {
        super(Text.literal("PokéStonks - Warps"));
        this.parent = parent;
    }

    @Override
    public void renderBackground(DrawContext context, int mouseX, int mouseY, float delta) {
        context.fill(0, 0, this.width, this.height, 0x77041022);
    }

    @Override
    public void render(DrawContext context, int mouseX, int mouseY, float delta) {
        this.renderBackground(context, mouseX, mouseY, delta);

        int winW = Math.min(this.width - 16, 420);
        int winH = Math.min(this.height - 16, 268);
        int wx = (this.width - winW) / 2;
        int wy = (this.height - winH) / 2;

        HudCanvasBridge bridge = PokeStonksInGameHud.getCanvasBridge();
        Object uiCanvas = bridge.isValid() ? bridge.createCanvas(context) : null;
        PokeStonksTheme theme = PokeStonksTheme.current();

        drawGtsWindowPanel(context, bridge, uiCanvas, wx, wy, winW, winH, 9.0f);

        // Barre de titre
        drawGtsPill(context, bridge, uiCanvas, wx + 6, wy + 6, winW - 12, 18, 5.0f, COLOR_PILL_DARK, theme.accent);
        drawScaledText(context, this.textRenderer, "✦ MENU DES WARPS POKÉSTONKS", wx + 12, wy + 11, 0.80f, theme.accent, true);

        // Bouton Scanner (/warps)
        int scanW = 82;
        int scanX = wx + winW - 24 - scanW - 6;
        int scanY = wy + 8;
        boolean hovScan = mouseX >= scanX && mouseX < scanX + scanW && mouseY >= scanY && mouseY < scanY + 14;
        drawGtsPill(context, bridge, uiCanvas, scanX, scanY, scanW, 14, 4.0f,
                hovScan ? 0xFF1F4D36 : COLOR_PILL_BG, COLOR_GOLD);
        drawScaledText(context, this.textRenderer, "⟳ Scanner (/warps)", scanX + 5, scanY + 4, 0.62f, COLOR_GOLD, true);

        int closeX = wx + winW - 24;
        int closeY = wy + 8;
        boolean hovClose = mouseX >= closeX && mouseX < closeX + 14 && mouseY >= closeY && mouseY < closeY + 14;
        context.fill(closeX, closeY, closeX + 14, closeY + 14, hovClose ? 0xFF8C232E : 0xFF631820);
        drawRectBorder(context, closeX, closeY, 14, 14, COLOR_RED_URGENT);
        drawScaledText(context, this.textRenderer, "✕", closeX + 4, closeY + 4, 0.75f, COLOR_WHITE, true);

        // Barre de recherche + filtres
        int searchY = wy + 28;
        int searchW = winW - 12;
        drawGtsPill(context, bridge, uiCanvas, wx + 6, searchY, searchW, 16, 4.5f, COLOR_PILL_DARK,
                activeField == 0 ? theme.accent : COLOR_PILL_BORDER);
        String searchTxt = searchDraft.isEmpty() ? "Rechercher un warp..." : searchDraft;
        if (activeField == 0 && (System.currentTimeMillis() / 500L) % 2L == 0L) {
            searchTxt = searchDraft + "_";
        }
        drawScaledText(context, this.textRenderer, truncate(this.textRenderer, "⌕ " + searchTxt, searchW - 12),
                wx + 12, searchY + 5, 0.70f, searchDraft.isEmpty() ? COLOR_MUTED : COLOR_WHITE, true);

        // Onglets filtres
        int filterY = searchY + 20;
        int fx = wx + 6;
        int tabW = (winW - 12 - (PokeStonksWarpManager.CATEGORIES.length - 1) * 4) / PokeStonksWarpManager.CATEGORIES.length;
        for (String cat : PokeStonksWarpManager.CATEGORIES) {
            boolean active = cat.equals(selectedFilter);
            String label = "Favoris".equals(cat) ? "★ Favoris" : cat;
            drawGtsPill(context, bridge, uiCanvas, fx, filterY, tabW, 15, 4.0f,
                    active ? 0xFF1A4272 : COLOR_PILL_DARK, active ? theme.accent : COLOR_PILL_BORDER);
            int lw = Math.round(this.textRenderer.getWidth(label) * 0.64f);
            drawScaledText(context, this.textRenderer, label, fx + Math.max(3, (tabW - lw) / 2), filterY + 5, 0.64f,
                    active ? theme.accent : COLOR_SUBTEXT, true);
            fx += tabW + 4;
        }

        // Liste des warps
        int listY = filterY + 19;
        int addBarY = wy + winH - 26;
        int listH = addBarY - listY - 4;
        drawGtsPill(context, bridge, uiCanvas, wx + 6, listY, winW - 12, listH, 6.0f, COLOR_PILL_BG, COLOR_PILL_BORDER);

        List<WarpEntry> warps = PokeStonksWarpManager.getFilteredWarps(selectedFilter, searchDraft);
        int rowH = 20;
        int maxRows = Math.max(1, (listH - 8) / (rowH + 2));
        if (scrollOffset > Math.max(0, warps.size() - maxRows)) {
            scrollOffset = Math.max(0, warps.size() - maxRows);
        }

        if (warps.isEmpty()) {
            drawScaledText(context, this.textRenderer,
                    "Aucun warp trouvé. Clique sur 'Scanner (/warps)' ou ajoute-en un ci-dessous !",
                    wx + 14, listY + 12, 0.66f, COLOR_MUTED, true);
        } else {
            int ry = listY + 4;
            int rowX = wx + 10;
            int rowW = winW - 20;
            for (int i = scrollOffset; i < Math.min(warps.size(), scrollOffset + maxRows); i++) {
                WarpEntry w = warps.get(i);
                boolean hovRow = mouseX >= rowX && mouseX < rowX + rowW && mouseY >= ry && mouseY < ry + rowH;
                drawGtsPill(context, bridge, uiCanvas, rowX, ry, rowW, rowH, 4.5f,
                        hovRow ? 0xFF163A66 : COLOR_PILL_DARK, w.favorite ? COLOR_GOLD : COLOR_PILL_BORDER);

                // Bouton Favori ★
                int favX = rowX + 4;
                drawScaledText(context, this.textRenderer, w.favorite ? "★" : "☆", favX + 2, ry + 6, 0.80f,
                        w.favorite ? COLOR_GOLD : COLOR_MUTED, true);

                // Nom du warp
                drawScaledText(context, this.textRenderer, truncate(this.textRenderer, w.name, rowW - 175),
                        rowX + 22, ry + 6, 0.74f, w.favorite ? COLOR_GOLD : COLOR_WHITE, true);

                // Badge catégorie (cliquable pour changer)
                int catX = rowX + rowW - 134;
                drawGtsPill(context, bridge, uiCanvas, catX, ry + 3, 46, 14, 3.5f, COLOR_PILL_BG, COLOR_PILL_BORDER);
                int cw = Math.round(this.textRenderer.getWidth(w.category) * 0.60f);
                drawScaledText(context, this.textRenderer, w.category, catX + Math.max(3, (46 - cw) / 2), ry + 7, 0.60f, COLOR_SUBTEXT, true);

                // Bouton TP
                int tpX = rowX + rowW - 82;
                drawGtsPill(context, bridge, uiCanvas, tpX, ry + 3, 60, 14, 3.5f, 0xFF165031, COLOR_GREEN);
                drawScaledText(context, this.textRenderer, "Téléporter", tpX + 8, ry + 7, 0.62f, COLOR_WHITE, true);

                // Bouton Supprimer
                int delX = rowX + rowW - 18;
                drawGtsPill(context, bridge, uiCanvas, delX, ry + 3, 14, 14, 3.0f, 0xFF5A1820, COLOR_RED_URGENT);
                drawScaledText(context, this.textRenderer, "✕", delX + 4, ry + 7, 0.60f, COLOR_WHITE, true);

                ry += rowH + 2;
            }
        }

        // Barre inférieure : Ajouter un warp
        int ax = wx + 6;
        int nameW = winW - 12 - 58 - 64;
        drawGtsPill(context, bridge, uiCanvas, ax, addBarY, nameW, 20, 4.5f, COLOR_PILL_DARK,
                activeField == 1 ? theme.accent : COLOR_PILL_BORDER);
        String newTxt = newWarpDraft.isEmpty() ? "Ajouter un warp (ex: spawn, shop...)" : newWarpDraft;
        if (activeField == 1 && (System.currentTimeMillis() / 500L) % 2L == 0L) {
            newTxt = newWarpDraft + "_";
        }
        drawScaledText(context, this.textRenderer, truncate(this.textRenderer, newTxt, nameW - 10),
                ax + 6, addBarY + 6, 0.68f, newWarpDraft.isEmpty() ? COLOR_MUTED : COLOR_WHITE, true);

        String selCat = PokeStonksWarpManager.ASSIGNABLE_CATEGORIES[newCategoryIdx];
        int catBtnX = ax + nameW + 4;
        drawGtsPill(context, bridge, uiCanvas, catBtnX, addBarY, 54, 20, 4.5f, COLOR_PILL_DARK, COLOR_GOLD);
        int scw = Math.round(this.textRenderer.getWidth(selCat) * 0.64f);
        drawScaledText(context, this.textRenderer, selCat, catBtnX + Math.max(4, (54 - scw) / 2), addBarY + 6, 0.64f, COLOR_GOLD, true);

        int addBtnX = catBtnX + 58;
        boolean canAdd = !newWarpDraft.isBlank();
        drawGtsPill(context, bridge, uiCanvas, addBtnX, addBarY, 56, 20, 4.5f,
                canAdd ? 0xFF165031 : COLOR_PILL_DARK, canAdd ? COLOR_GREEN : COLOR_PILL_BORDER);
        drawScaledText(context, this.textRenderer, "+ Ajouter", addBtnX + 8, addBarY + 6, 0.66f,
                canAdd ? COLOR_WHITE : COLOR_MUTED, true);
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (button != 0) return super.mouseClicked(mouseX, mouseY, button);

        int winW = Math.min(this.width - 16, 420);
        int winH = Math.min(this.height - 16, 268);
        int wx = (this.width - winW) / 2;
        int wy = (this.height - winH) / 2;

        // Fermer
        int closeX = wx + winW - 24;
        int closeY = wy + 8;
        if (mouseX >= closeX && mouseX < closeX + 14 && mouseY >= closeY && mouseY < closeY + 14) {
            this.close();
            return true;
        }

        // Scanner (/warps)
        int scanW = 82;
        int scanX = wx + winW - 24 - scanW - 6;
        int scanY = wy + 8;
        if (mouseX >= scanX && mouseX < scanX + scanW && mouseY >= scanY && mouseY < scanY + 14) {
            PokeStonksWarpManager.requestServerWarpList(this.client);
            return true;
        }

        // Recherche
        int searchY = wy + 28;
        if (mouseX >= wx + 6 && mouseX < wx + winW - 6 && mouseY >= searchY && mouseY < searchY + 16) {
            activeField = 0;
            return true;
        }

        // Filtres
        int filterY = searchY + 20;
        int fx = wx + 6;
        int tabW = (winW - 12 - (PokeStonksWarpManager.CATEGORIES.length - 1) * 4) / PokeStonksWarpManager.CATEGORIES.length;
        if (mouseY >= filterY && mouseY < filterY + 15) {
            for (String cat : PokeStonksWarpManager.CATEGORIES) {
                if (mouseX >= fx && mouseX < fx + tabW) {
                    selectedFilter = cat;
                    scrollOffset = 0;
                    return true;
                }
                fx += tabW + 4;
            }
        }

        // Liste des warps
        int listY = filterY + 19;
        int addBarY = wy + winH - 26;
        int listH = addBarY - listY - 4;
        List<WarpEntry> warps = PokeStonksWarpManager.getFilteredWarps(selectedFilter, searchDraft);
        int rowH = 20;
        int maxRows = Math.max(1, (listH - 8) / (rowH + 2));
        int ry = listY + 4;
        int rowX = wx + 10;
        int rowW = winW - 20;
        for (int i = scrollOffset; i < Math.min(warps.size(), scrollOffset + maxRows); i++) {
            WarpEntry w = warps.get(i);
            if (mouseY >= ry && mouseY < ry + rowH && mouseX >= rowX && mouseX < rowX + rowW) {
                int favEnd = rowX + 20;
                int catX = rowX + rowW - 134;
                int tpX = rowX + rowW - 82;
                int delX = rowX + rowW - 18;
                if (mouseX <= favEnd) {
                    PokeStonksWarpManager.toggleFavorite(w.name);
                } else if (mouseX >= catX && mouseX < catX + 46) {
                    PokeStonksWarpManager.cycleCategory(w.name);
                } else if (mouseX >= delX && mouseX < delX + 14) {
                    PokeStonksWarpManager.removeWarp(w.name);
                } else if (mouseX >= tpX && mouseX < tpX + 60 || mouseX > favEnd) {
                    PokeStonksWarpManager.teleportTo(this.client, w.name);
                    this.close();
                }
                return true;
            }
            ry += rowH + 2;
        }

        // Barre inférieure : Ajouter un warp
        int ax = wx + 6;
        int nameW = winW - 12 - 58 - 64;
        if (mouseY >= addBarY && mouseY < addBarY + 20) {
            if (mouseX >= ax && mouseX < ax + nameW) {
                activeField = 1;
                return true;
            }
            int catBtnX = ax + nameW + 4;
            if (mouseX >= catBtnX && mouseX < catBtnX + 54) {
                newCategoryIdx = (newCategoryIdx + 1) % PokeStonksWarpManager.ASSIGNABLE_CATEGORIES.length;
                return true;
            }
            int addBtnX = catBtnX + 58;
            if (mouseX >= addBtnX && mouseX < addBtnX + 56 && !newWarpDraft.isBlank()) {
                PokeStonksWarpManager.addOrUpdateWarp(newWarpDraft.trim(),
                        PokeStonksWarpManager.ASSIGNABLE_CATEGORIES[newCategoryIdx]);
                newWarpDraft = "";
                return true;
            }
        }

        return super.mouseClicked(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double horizontalAmount, double verticalAmount) {
        scrollOffset = Math.max(0, scrollOffset + (verticalAmount > 0 ? -1 : 1));
        return true;
    }

    @Override
    public boolean charTyped(char chr, int modifiers) {
        if (chr >= 32 && chr != 127) {
            if (activeField == 0 && searchDraft.length() < 32) {
                searchDraft += chr;
                scrollOffset = 0;
                return true;
            }
            if (activeField == 1 && newWarpDraft.length() < 32 && !Character.isWhitespace(chr)) {
                newWarpDraft += chr;
                return true;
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
        if (keyCode == GLFW.GLFW_KEY_TAB) {
            activeField = (activeField == 0) ? 1 : 0;
            return true;
        }
        if (keyCode == GLFW.GLFW_KEY_BACKSPACE) {
            if (activeField == 0 && !searchDraft.isEmpty()) {
                searchDraft = searchDraft.substring(0, searchDraft.length() - 1);
                scrollOffset = 0;
            } else if (activeField == 1 && !newWarpDraft.isEmpty()) {
                newWarpDraft = newWarpDraft.substring(0, newWarpDraft.length() - 1);
            }
            return true;
        }
        if ((keyCode == GLFW.GLFW_KEY_ENTER || keyCode == GLFW.GLFW_KEY_KP_ENTER) && activeField == 1 && !newWarpDraft.isBlank()) {
            PokeStonksWarpManager.addOrUpdateWarp(newWarpDraft.trim(),
                    PokeStonksWarpManager.ASSIGNABLE_CATEGORIES[newCategoryIdx]);
            newWarpDraft = "";
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    @Override
    public void close() {
        if (this.client != null) {
            this.client.setScreen(this.parent);
        }
    }
}
