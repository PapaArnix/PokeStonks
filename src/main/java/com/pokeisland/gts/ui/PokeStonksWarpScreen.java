package com.pokeisland.gts.ui;

import com.mojang.brigadier.suggestion.Suggestion;
import com.mojang.brigadier.suggestion.Suggestions;
import com.pokeisland.gts.hud.PokeStonksWarpManager;
import com.pokeisland.gts.hud.PokeStonksWarpManager.WarpEntry;
import com.pokeisland.gts.ui.PokeStonksInGameHud.HudCanvasBridge;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.ChatInputSuggestor;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.TextFieldWidget;
import net.minecraft.text.Text;
import org.lwjgl.glfw.GLFW;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;

import static com.pokeisland.gts.ui.PokeStonksInGameHud.*;

/**
 * Menu des Warps PokéStonks :
 * - Détecte automatiquement la liste des warps existants du serveur via l'autocomplétion /warp
 * - Barre de recherche + filtres par catégorie (Tout, ★ Favoris, Villes, Zones, Shops, Autre)
 * - Favoris (★) épinglés en haut, choix de catégorie en 1 clic, téléportation en 1 clic
 */
public class PokeStonksWarpScreen extends Screen {

    private final Screen parent;
    private String selectedFilter = "Tout";
    private String searchDraft = "";
    private int scrollOffset = 0;

    private TextFieldWidget hiddenCmdField;
    private ChatInputSuggestor warpSuggestor;
    private Field pendingSuggestionsField;
    private boolean discoveryApplied = false;

    public PokeStonksWarpScreen(Screen parent) {
        super(Text.literal("PokéStonks - Warps"));
        this.parent = parent;
    }

    @Override
    protected void init() {
        super.init();
        triggerWarpDiscovery();
    }

    private void triggerWarpDiscovery() {
        if (this.client == null || this.client.player == null) return;
        this.discoveryApplied = false;
        this.hiddenCmdField = new TextFieldWidget(this.textRenderer, 0, -50, 200, 14, Text.literal(""));
        this.hiddenCmdField.setMaxLength(128);
        this.hiddenCmdField.setText("/is warp ");
        this.hiddenCmdField.setCursor(9, false);

        this.warpSuggestor = new ChatInputSuggestor(
                this.client, this, this.hiddenCmdField, this.textRenderer,
                false, false, 0, 10, false, 0x80000000
        );
        this.warpSuggestor.setWindowActive(false);
        this.warpSuggestor.refresh();

        if (this.pendingSuggestionsField == null) {
            for (Field f : ChatInputSuggestor.class.getDeclaredFields()) {
                if (CompletableFuture.class.isAssignableFrom(f.getType())) {
                    f.setAccessible(true);
                    this.pendingSuggestionsField = f;
                    break;
                }
            }
        }
        pollWarpSuggestions();
    }

    @SuppressWarnings("unchecked")
    private void pollWarpSuggestions() {
        if (this.discoveryApplied || this.warpSuggestor == null || this.pendingSuggestionsField == null) {
            return;
        }
        try {
            Object raw = this.pendingSuggestionsField.get(this.warpSuggestor);
            if (raw instanceof CompletableFuture<?> future && future.isDone() && !future.isCompletedExceptionally()) {
                Suggestions suggestions = (Suggestions) future.getNow(null);
                if (suggestions != null && !suggestions.isEmpty()) {
                    List<String> names = new ArrayList<>();
                    for (Suggestion s : suggestions.getList()) {
                        if (s != null && s.getText() != null && !s.getText().isBlank()) {
                            names.add(s.getText());
                        }
                    }
                    PokeStonksWarpManager.registerDiscoveredWarps(names);
                    this.discoveryApplied = true;
                }
            }
        } catch (Throwable ignored) {
        }
    }

    @Override
    public void tick() {
        super.tick();
        pollWarpSuggestions();
    }

    @Override
    public void renderBackground(DrawContext context, int mouseX, int mouseY, float delta) {
        context.fill(0, 0, this.width, this.height, 0x77041022);
    }

    @Override
    public void render(DrawContext context, int mouseX, int mouseY, float delta) {
        pollWarpSuggestions();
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

        // Bouton Actualiser
        int scanW = 72;
        int scanX = wx + winW - 24 - scanW - 6;
        int scanY = wy + 8;
        boolean hovScan = mouseX >= scanX && mouseX < scanX + scanW && mouseY >= scanY && mouseY < scanY + 14;
        drawGtsPill(context, bridge, uiCanvas, scanX, scanY, scanW, 14, 4.0f,
                hovScan ? 0xFF1F4D36 : COLOR_PILL_BG, COLOR_GOLD);
        drawScaledText(context, this.textRenderer, "⟳ Actualiser", scanX + 8, scanY + 4, 0.64f, COLOR_GOLD, true);

        int closeX = wx + winW - 24;
        int closeY = wy + 8;
        boolean hovClose = mouseX >= closeX && mouseX < closeX + 14 && mouseY >= closeY && mouseY < closeY + 14;
        context.fill(closeX, closeY, closeX + 14, closeY + 14, hovClose ? 0xFF8C232E : 0xFF631820);
        drawRectBorder(context, closeX, closeY, 14, 14, COLOR_RED_URGENT);
        drawScaledText(context, this.textRenderer, "✕", closeX + 4, closeY + 4, 0.75f, COLOR_WHITE, true);

        // Barre de recherche
        int searchY = wy + 28;
        int searchW = winW - 12;
        drawGtsPill(context, bridge, uiCanvas, wx + 6, searchY, searchW, 16, 4.5f, COLOR_PILL_DARK, theme.accent);
        String searchTxt = searchDraft.isEmpty() ? "Rechercher un warp..." : searchDraft;
        if ((System.currentTimeMillis() / 500L) % 2L == 0L) {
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
        int footerY = wy + winH - 16;
        int listH = footerY - listY - 4;
        drawGtsPill(context, bridge, uiCanvas, wx + 6, listY, winW - 12, listH, 6.0f, COLOR_PILL_BG, COLOR_PILL_BORDER);

        List<WarpEntry> warps = PokeStonksWarpManager.getFilteredWarps(selectedFilter, searchDraft);
        int rowH = 20;
        int maxRows = Math.max(1, (listH - 8) / (rowH + 2));
        if (scrollOffset > Math.max(0, warps.size() - maxRows)) {
            scrollOffset = Math.max(0, warps.size() - maxRows);
        }

        if (warps.isEmpty()) {
            String emptyMsg = this.discoveryApplied
                    ? "Aucun warp dans cette catégorie."
                    : "Récupération automatique des warps du serveur...";
            drawScaledText(context, this.textRenderer, emptyMsg, wx + 14, listY + 12, 0.68f, COLOR_MUTED, true);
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
                drawScaledText(context, this.textRenderer, truncate(this.textRenderer, w.name, rowW - 160),
                        rowX + 22, ry + 6, 0.74f, w.favorite ? COLOR_GOLD : COLOR_WHITE, true);

                // Badge catégorie (cliquable pour changer)
                int catX = rowX + rowW - 118;
                drawGtsPill(context, bridge, uiCanvas, catX, ry + 3, 50, 14, 3.5f, COLOR_PILL_BG, COLOR_PILL_BORDER);
                int cw = Math.round(this.textRenderer.getWidth(w.category) * 0.60f);
                drawScaledText(context, this.textRenderer, w.category, catX + Math.max(3, (50 - cw) / 2), ry + 7, 0.60f, COLOR_SUBTEXT, true);

                // Bouton TP
                int tpX = rowX + rowW - 64;
                drawGtsPill(context, bridge, uiCanvas, tpX, ry + 3, 60, 14, 3.5f, 0xFF165031, COLOR_GREEN);
                drawScaledText(context, this.textRenderer, "Téléporter", tpX + 8, ry + 7, 0.62f, COLOR_WHITE, true);

                ry += rowH + 2;
            }
        }

        // Pied de page informatif
        String footer = warps.size() + " warp" + (warps.size() > 1 ? "s" : "")
                + " · ★ Favori · Clic sur la catégorie pour classer · Clic pour TP";
        drawScaledText(context, this.textRenderer, footer, wx + 10, footerY + 2, 0.62f, COLOR_SUBTEXT, true);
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

        // Actualiser
        int scanW = 72;
        int scanX = wx + winW - 24 - scanW - 6;
        int scanY = wy + 8;
        if (mouseX >= scanX && mouseX < scanX + scanW && mouseY >= scanY && mouseY < scanY + 14) {
            triggerWarpDiscovery();
            return true;
        }

        // Filtres
        int filterY = wy + 48;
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
        int footerY = wy + winH - 16;
        int listH = footerY - listY - 4;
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
                int catX = rowX + rowW - 118;
                if (mouseX <= favEnd) {
                    PokeStonksWarpManager.toggleFavorite(w.name);
                } else if (mouseX >= catX && mouseX < catX + 50) {
                    PokeStonksWarpManager.cycleCategory(w.name);
                } else {
                    PokeStonksWarpManager.teleportTo(this.client, w.name);
                    this.close();
                }
                return true;
            }
            ry += rowH + 2;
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
        if (chr >= 32 && chr != 127 && searchDraft.length() < 32) {
            searchDraft += chr;
            scrollOffset = 0;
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
        if (keyCode == GLFW.GLFW_KEY_BACKSPACE && !searchDraft.isEmpty()) {
            searchDraft = searchDraft.substring(0, searchDraft.length() - 1);
            scrollOffset = 0;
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
