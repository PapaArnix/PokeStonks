package com.pokeisland.gts.ui;

import com.pokeisland.gts.ui.PokeStonksInGameHud.HudCanvasBridge;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.fabricmc.fabric.api.client.screen.v1.ScreenMouseEvents;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.screen.ingame.GenericContainerScreen;

import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static com.pokeisland.gts.ui.PokeStonksInGameHud.*;

/**
 * Barre de navigation rapide intégrée aux coffres privés (/pv) sur PokeIsland :
 * permet de passer directement d'un coffre privé à un autre (◀, 1..10, ▶, Menu) sans retaper /pv.
 */
public final class PokeStonksPvSwitchOverlay {

    private static final Pattern TITLE_NUM_PATTERN = Pattern.compile("#?(\\d+)");
    private static final int MAX_QUICK_VAULTS = 10;

    private static long lastPvHintAtMs = 0L;
    private static int lastVaultNumber = 1;
    private static long lastClickAtMs = 0L;

    private PokeStonksPvSwitchOverlay() {}

    public static void onSystemMessage(String plainText) {
        if (plainText == null) return;
        String low = plainText.toLowerCase(Locale.ROOT);
        if (low.contains("coffre personnel") || low.contains("coffre privé") || low.contains("coffre prive")) {
            lastPvHintAtMs = System.currentTimeMillis();
        }
    }

    public static void attachIfPrivateChest(MinecraftClient client, GenericContainerScreen screen) {
        String title = screen.getTitle() != null
                ? screen.getTitle().getString().replaceAll("(?i)[§&][0-9A-FK-OR]", "").trim()
                : "";
        String low = title.toLowerCase(Locale.ROOT);

        boolean titleMatches = low.contains("coffre")
                || low.contains("personnel")
                || low.contains("privé")
                || low.contains("prive")
                || low.contains("vault")
                || low.matches(".*\\bpv\\b.*");
        boolean recentHint = (System.currentTimeMillis() - lastPvHintAtMs) <= 4500L;

        if (!titleMatches && !recentHint) {
            return;
        }

        Matcher m = TITLE_NUM_PATTERN.matcher(title);
        if (m.find()) {
            try {
                int parsed = Integer.parseInt(m.group(1));
                if (parsed >= 1 && parsed <= 99) {
                    lastVaultNumber = parsed;
                }
            } catch (NumberFormatException ignored) {
            }
        }

        int rows = Math.max(1, Math.min(6, screen.getScreenHandler().getRows()));

        ScreenEvents.afterRender(screen).register((scr, context, mouseX, mouseY, delta) ->
                renderBar(client, scr, rows, context, mouseX, mouseY));

        ScreenMouseEvents.allowMouseClick(screen).register((scr, mouseX, mouseY, button) ->
                handleClick(client, scr, rows, (int) mouseX, (int) mouseY, button));
    }

    private static int[] getBarRect(Screen scr, int rows) {
        int barW = 248;
        int barH = 22;
        int containerH = 114 + rows * 18;
        int containerTop = (scr.height - containerH) / 2;
        int bx = Math.max(4, (scr.width - barW) / 2);
        int by = Math.max(4, containerTop - barH - 4);
        return new int[]{bx, by, barW, barH};
    }

    private static void renderBar(MinecraftClient client, Screen scr, int rows, DrawContext context, int mx, int my) {
        TextRenderer tr = client.textRenderer;
        int[] r = getBarRect(scr, rows);
        int bx = r[0], by = r[1], bw = r[2], bh = r[3];

        HudCanvasBridge bridge = getCanvasBridge();
        Object uiCanvas = bridge.isValid() ? bridge.createCanvas(context) : null;
        PokeStonksTheme theme = PokeStonksTheme.current();

        drawGtsWindowPanel(context, bridge, uiCanvas, bx, by, bw, bh, 6.0f);

        int x = bx + 4;
        int btnY = by + 4;
        int btnH = 14;

        // Bouton [◀]
        drawBtn(context, tr, x, btnY, 14, btnH, "◀", mx, my, false, lastVaultNumber > 1);
        x += 16;

        // Boutons rapides [1] .. [10]
        int pageStart = lastVaultNumber > MAX_QUICK_VAULTS ? (lastVaultNumber - MAX_QUICK_VAULTS + 1) : 1;
        for (int i = 0; i < MAX_QUICK_VAULTS; i++) {
            int num = pageStart + i;
            boolean active = (num == lastVaultNumber);
            drawBtn(context, tr, x, btnY, 16, btnH, String.valueOf(num), mx, my, active, true);
            x += 17;
        }

        // Bouton [▶]
        drawBtn(context, tr, x, btnY, 14, btnH, "▶", mx, my, false, true);
        x += 16;

        // Bouton [Menu]
        int menuW = bx + bw - 4 - x;
        drawBtn(context, tr, x, btnY, menuW, btnH, "Menu", mx, my, false, true);
    }

    private static void drawBtn(DrawContext context, TextRenderer tr, int x, int y, int w, int h, String lbl, int mx, int my, boolean active, boolean enabled) {
        PokeStonksTheme theme = PokeStonksTheme.current();
        boolean hov = enabled && mx >= x && mx < x + w && my >= y && my < y + h;
        int bg = !enabled ? 0xAA1E293B
                : (active ? theme.accent : (hov ? 0xFF1760B8 : theme.pillDark));
        int border = !enabled ? 0xFF475569
                : (active ? theme.accentBottom : (hov ? theme.accent : theme.pillBorder));
        int fg = !enabled ? COLOR_MUTED
                : (active ? theme.accentTextDark : COLOR_WHITE);

        context.fill(x, y, x + w, y + h, bg);
        drawRectBorder(context, x, y, w, h, border);
        int lw = Math.round(tr.getWidth(lbl) * 0.72f);
        drawScaledText(context, tr, lbl, x + (w - lw) / 2.0f, y + 4.0f, 0.72f, fg, !active);
    }

    private static boolean handleClick(MinecraftClient client, Screen scr, int rows, int mx, int my, int button) {
        int[] r = getBarRect(scr, rows);
        int bx = r[0], by = r[1], bw = r[2], bh = r[3];
        if (mx < bx || mx > bx + bw || my < by || my > by + bh) {
            return true;
        }
        if (button != 0) {
            return false;
        }
        long now = System.currentTimeMillis();
        if (now - lastClickAtMs < 250L) {
            return false;
        }

        int btnY = by + 4;
        int btnH = 14;
        if (my < btnY || my > btnY + btnH) {
            return false;
        }

        int x = bx + 4;
        if (mx >= x && mx < x + 14) {
            if (lastVaultNumber > 1) {
                openVault(client, lastVaultNumber - 1);
            }
            return false;
        }
        x += 16;

        int pageStart = lastVaultNumber > MAX_QUICK_VAULTS ? (lastVaultNumber - MAX_QUICK_VAULTS + 1) : 1;
        for (int i = 0; i < MAX_QUICK_VAULTS; i++) {
            int num = pageStart + i;
            if (mx >= x && mx < x + 16) {
                openVault(client, num);
                return false;
            }
            x += 17;
        }

        if (mx >= x && mx < x + 14) {
            openVault(client, lastVaultNumber + 1);
            return false;
        }
        x += 16;

        int menuW = bx + bw - 4 - x;
        if (mx >= x && mx < x + menuW) {
            lastClickAtMs = now;
            if (client.player != null && client.player.networkHandler != null) {
                client.player.networkHandler.sendChatCommand("pv");
            }
            return false;
        }
        return false;
    }

    private static void openVault(MinecraftClient client, int num) {
        if (num < 1) return;
        lastClickAtMs = System.currentTimeMillis();
        lastVaultNumber = num;
        lastPvHintAtMs = System.currentTimeMillis();
        if (client.player != null && client.player.networkHandler != null) {
            client.player.networkHandler.sendChatCommand("pv " + num);
        }
    }
}
