package com.pokeisland.gts.map;

import com.pokeisland.gts.map.Waypoint.WaypointIcon;
import com.pokeisland.gts.ui.PokeStonksInGameHud;
import com.pokeisland.gts.ui.PokeStonksInGameHud.HudCanvasBridge;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.TextFieldWidget;
import net.minecraft.text.Text;
import org.lwjgl.glfw.GLFW;

import static com.pokeisland.gts.ui.PokeStonksInGameHud.*;

/**
 * Fenêtre modale GTS de création / édition de Waypoint (touche B ou depuis la carte).
 */
public class PokeStonksWaypointScreen extends Screen {

    private final Screen parent;
    private final Waypoint editingWaypoint;
    private final int initialX;
    private final int initialY;
    private final int initialZ;

    private TextFieldWidget nameField;
    private TextFieldWidget xField;
    private TextFieldWidget yField;
    private TextFieldWidget zField;

    private int selectedColor;
    private WaypointIcon selectedIcon;
    private boolean enabled;
    private boolean showBeacon;

    private int winX;
    private int winY;
    private static final int WIN_W = 246;
    private static final int WIN_H = 216;

    public PokeStonksWaypointScreen(Screen parent, int x, int y, int z) {
        this(parent, null, x, y, z);
    }

    public PokeStonksWaypointScreen(Screen parent, Waypoint existing, int x, int y, int z) {
        super(Text.literal(existing != null ? "Modifier le Waypoint" : "Nouveau Waypoint"));
        this.parent = parent;
        this.editingWaypoint = existing;
        if (existing != null) {
            this.initialX = existing.x;
            this.initialY = existing.y;
            this.initialZ = existing.z;
            this.selectedColor = existing.color;
            this.selectedIcon = existing.getIconEnum();
            this.enabled = existing.enabled;
            this.showBeacon = existing.showBeacon;
        } else {
            this.initialX = x;
            this.initialY = y;
            this.initialZ = z;
            this.selectedColor = Waypoint.PRESET_COLORS[0];
            this.selectedIcon = WaypointIcon.PIN;
            this.enabled = true;
            this.showBeacon = true;
        }
    }

    @Override
    protected void init() {
        super.init();
        winX = (this.width - WIN_W) / 2;
        winY = (this.height - WIN_H) / 2;

        String curName = nameField != null ? nameField.getText()
                : (editingWaypoint != null ? editingWaypoint.name : "Repère");
        String curX = xField != null ? xField.getText() : String.valueOf(initialX);
        String curY = yField != null ? yField.getText() : String.valueOf(initialY);
        String curZ = zField != null ? zField.getText() : String.valueOf(initialZ);

        nameField = new TextFieldWidget(this.textRenderer, winX + 10, winY + 38, WIN_W - 20, 16, Text.literal("Nom"));
        nameField.setMaxLength(32);
        nameField.setText(curName);
        this.addDrawableChild(nameField);
        this.setInitialFocus(nameField);

        int colW = (WIN_W - 28) / 3;
        xField = createCoordField(winX + 10, winY + 70, colW, "X", curX);
        yField = createCoordField(winX + 14 + colW, winY + 70, colW, "Y", curY);
        zField = createCoordField(winX + 18 + colW * 2, winY + 70, colW, "Z", curZ);
    }

    private TextFieldWidget createCoordField(int x, int y, int w, String label, String val) {
        TextFieldWidget field = new TextFieldWidget(this.textRenderer, x, y, w, 15, Text.literal(label));
        field.setMaxLength(10);
        field.setTextPredicate(s -> s.isEmpty() || s.matches("-?\\d*"));
        field.setText(val);
        this.addDrawableChild(field);
        return field;
    }

    @Override
    public void renderBackground(DrawContext context, int mouseX, int mouseY, float delta) {
    }

    @Override
    public void render(DrawContext context, int mouseX, int mouseY, float delta) {
        context.fill(0, 0, this.width, this.height, 0x88041022);

        HudCanvasBridge bridge = PokeStonksInGameHud.getCanvasBridge();
        Object uiCanvas = bridge.isValid() ? bridge.createCanvas(context) : null;

        PokeStonksInGameHud.drawGtsWindowPanel(context, bridge, uiCanvas, winX, winY, WIN_W, WIN_H, 10.0f);

        String title = editingWaypoint != null ? "✎ MODIFIER LE WAYPOINT" : "⚑ NOUVEAU WAYPOINT";
        PokeStonksInGameHud.drawGtsPill(context, bridge, uiCanvas, winX + 5, winY + 5, WIN_W - 10, 18, 5.5f, COLOR_PILL_DARK, COLOR_GOLD);
        context.drawText(this.textRenderer, title, winX + 11, winY + 10, COLOR_GOLD, true);

        // Labels Champs
        drawScaledText(context, this.textRenderer, "Nom du repère", winX + 10, winY + 28, 0.78f, COLOR_SUBTEXT, true);
        int colW = (WIN_W - 28) / 3;
        drawScaledText(context, this.textRenderer, "X", winX + 10, winY + 60, 0.75f, COLOR_SUBTEXT, true);
        drawScaledText(context, this.textRenderer, "Y", winX + 14 + colW, winY + 60, 0.75f, COLOR_SUBTEXT, true);
        drawScaledText(context, this.textRenderer, "Z", winX + 18 + colW * 2, winY + 60, 0.75f, COLOR_SUBTEXT, true);

        // Palette de 12 couleurs
        drawScaledText(context, this.textRenderer, "Couleur", winX + 10, winY + 91, 0.78f, COLOR_SUBTEXT, true);
        int paletteY = winY + 101;
        for (int i = 0; i < Waypoint.PRESET_COLORS.length; i++) {
            int cx = winX + 10 + i * 19;
            int col = 0xFF000000 | Waypoint.PRESET_COLORS[i];
            boolean sel = (Waypoint.PRESET_COLORS[i] == (selectedColor & 0xFFFFFF));
            if (sel) {
                context.fill(cx - 1, paletteY - 1, cx + 16, paletteY + 15, COLOR_GOLD);
            }
            context.fill(cx, paletteY, cx + 15, paletteY + 14, col);
            PokeStonksInGameHud.drawRectBorder(context, cx, paletteY, 15, 14, sel ? COLOR_WHITE : 0xAA061326);
        }

        // Grille des 8 icônes
        drawScaledText(context, this.textRenderer, "Icône", winX + 10, winY + 121, 0.78f, COLOR_SUBTEXT, true);
        int iconY = winY + 131;
        WaypointIcon[] icons = WaypointIcon.values();
        for (int i = 0; i < icons.length; i++) {
            int ix = winX + 10 + i * 28;
            boolean sel = icons[i] == selectedIcon;
            int bg = sel ? 0xFF1760B8 : COLOR_PILL_DARK;
            int border = sel ? COLOR_GOLD : COLOR_PILL_BORDER;
            context.fill(ix, iconY, ix + 25, iconY + 16, bg);
            PokeStonksInGameHud.drawRectBorder(context, ix, iconY, 25, 16, border);
            int sw = this.textRenderer.getWidth(icons[i].symbol);
            context.drawText(this.textRenderer, icons[i].symbol, ix + (25 - sw) / 2, iconY + 4, 0xFF000000 | (selectedColor & 0xFFFFFF), true);
        }

        // Interrupteurs Visible & Balise 3D
        int toggleY = winY + 155;
        drawToggleBox(context, winX + 10, toggleY, 110, 18, "Visible", enabled, mouseX, mouseY);
        drawToggleBox(context, winX + 126, toggleY, 110, 18, "Balise 3D", showBeacon, mouseX, mouseY);

        // Boutons du bas : [Supprimer (si édition)] [Annuler] [✓ Enregistrer]
        int btnY = winY + WIN_H - 26;
        if (editingWaypoint != null) {
            drawButton(context, winX + 10, btnY, 64, 18, "Supprimer", 0xFF7F1D1D, 0xFFF87171, COLOR_WHITE, mouseX, mouseY);
            drawButton(context, winX + 80, btnY, 68, 18, "Annuler", COLOR_PILL_DARK, COLOR_PILL_BORDER, COLOR_WHITE, mouseX, mouseY);
            drawButton(context, winX + 154, btnY, 82, 18, "✓ Enregistrer", COLOR_GOLD, COLOR_GOLD_BOTTOM, COLOR_GOLD_TEXT_DARK, mouseX, mouseY);
        } else {
            drawButton(context, winX + 10, btnY, 108, 18, "Annuler", COLOR_PILL_DARK, COLOR_PILL_BORDER, COLOR_WHITE, mouseX, mouseY);
            drawButton(context, winX + 124, btnY, 112, 18, "✓ Enregistrer", COLOR_GOLD, COLOR_GOLD_BOTTOM, COLOR_GOLD_TEXT_DARK, mouseX, mouseY);
        }

        super.render(context, mouseX, mouseY, delta);
    }

    private void drawToggleBox(DrawContext context, int x, int y, int w, int h, String label, boolean state, int mx, int my) {
        boolean hov = mx >= x && mx < x + w && my >= y && my < y + h;
        int bg = state ? (hov ? 0xFF1D7A4A : 0xFF145935) : (hov ? 0xFF8C232E : 0xFF631820);
        int border = state ? COLOR_GREEN : COLOR_RED_URGENT;
        context.fill(x, y, x + w, y + h, bg);
        PokeStonksInGameHud.drawRectBorder(context, x, y, w, h, border);
        String txt = label + " : " + (state ? "ON" : "OFF");
        int tw = Math.round(this.textRenderer.getWidth(txt) * 0.80f);
        drawScaledText(context, this.textRenderer, txt, x + (w - tw) / 2.0f, y + 5, 0.80f, border, true);
    }

    private void drawButton(DrawContext context, int x, int y, int w, int h, String label, int bg, int border, int fg, int mx, int my) {
        boolean hov = mx >= x && mx < x + w && my >= y && my < y + h;
        context.fill(x, y, x + w, y + h, bg);
        PokeStonksInGameHud.drawRectBorder(context, x, y, w, h, hov ? COLOR_WHITE : border);
        int tw = Math.round(this.textRenderer.getWidth(label) * 0.82f);
        drawScaledText(context, this.textRenderer, label, x + (w - tw) / 2.0f, y + 5, 0.82f, fg, fg != COLOR_GOLD_TEXT_DARK);
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (super.mouseClicked(mouseX, mouseY, button)) {
            return true;
        }
        if (button != 0) return false;

        int mx = (int) mouseX;
        int my = (int) mouseY;

        // Clic sur couleur
        int paletteY = winY + 101;
        if (my >= paletteY && my <= paletteY + 14) {
            for (int i = 0; i < Waypoint.PRESET_COLORS.length; i++) {
                int cx = winX + 10 + i * 19;
                if (mx >= cx && mx <= cx + 15) {
                    selectedColor = Waypoint.PRESET_COLORS[i];
                    return true;
                }
            }
        }

        // Clic sur icône
        int iconY = winY + 131;
        WaypointIcon[] icons = WaypointIcon.values();
        if (my >= iconY && my <= iconY + 16) {
            for (int i = 0; i < icons.length; i++) {
                int ix = winX + 10 + i * 28;
                if (mx >= ix && mx <= ix + 25) {
                    selectedIcon = icons[i];
                    return true;
                }
            }
        }

        // Clic sur Visible / Balise 3D
        int toggleY = winY + 155;
        if (my >= toggleY && my <= toggleY + 18) {
            if (mx >= winX + 10 && mx <= winX + 120) {
                enabled = !enabled;
                return true;
            }
            if (mx >= winX + 126 && mx <= winX + 236) {
                showBeacon = !showBeacon;
                return true;
            }
        }

        // Boutons bas
        int btnY = winY + WIN_H - 26;
        if (my >= btnY && my <= btnY + 18) {
            if (editingWaypoint != null) {
                if (mx >= winX + 10 && mx <= winX + 74) {
                    WaypointManager.remove(editingWaypoint.id);
                    close();
                    return true;
                }
                if (mx >= winX + 80 && mx <= winX + 148) {
                    close();
                    return true;
                }
                if (mx >= winX + 154 && mx <= winX + 236) {
                    saveWaypoint();
                    return true;
                }
            } else {
                if (mx >= winX + 10 && mx <= winX + 118) {
                    close();
                    return true;
                }
                if (mx >= winX + 124 && mx <= winX + 236) {
                    saveWaypoint();
                    return true;
                }
            }
        }

        return false;
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (keyCode == GLFW.GLFW_KEY_ENTER || keyCode == GLFW.GLFW_KEY_KP_ENTER) {
            saveWaypoint();
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    private void saveWaypoint() {
        String name = nameField.getText().trim();
        if (name.isEmpty()) name = "Repère";

        int x = parseCoord(xField.getText(), initialX);
        int y = parseCoord(yField.getText(), initialY);
        int z = parseCoord(zField.getText(), initialZ);

        if (editingWaypoint != null) {
            editingWaypoint.name = name;
            editingWaypoint.x = x;
            editingWaypoint.y = y;
            editingWaypoint.z = z;
            editingWaypoint.color = selectedColor & 0x00FFFFFF;
            editingWaypoint.icon = selectedIcon.name();
            editingWaypoint.enabled = enabled;
            editingWaypoint.showBeacon = showBeacon;
            WaypointManager.update(editingWaypoint);
        } else {
            Waypoint wp = new Waypoint(
                    name,
                    x,
                    y,
                    z,
                    selectedColor,
                    selectedIcon,
                    WorldMapStore.getCurrentWorldKey(),
                    WorldMapStore.getCurrentDimensionRawId(),
                    enabled,
                    showBeacon,
                    false
            );
            WaypointManager.add(wp);
        }
        close();
    }

    private static int parseCoord(String s, int fallback) {
        if (s == null || s.isBlank() || "-".equals(s)) return fallback;
        try {
            return Integer.parseInt(s.trim());
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    @Override
    public void close() {
        if (this.client != null) {
            this.client.setScreen(parent);
        }
    }

    @Override
    public boolean shouldPause() {
        return false;
    }
}
