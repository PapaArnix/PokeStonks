package com.pokeisland.gts.ui;

import com.pokeisland.gts.ui.PokeStonksInGameHud.HudCanvasBridge;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.fabricmc.fabric.api.client.screen.v1.ScreenKeyboardEvents;
import net.fabricmc.fabric.api.client.screen.v1.ScreenMouseEvents;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.screen.ingame.GenericContainerScreen;
import net.minecraft.item.BlockItem;
import net.minecraft.item.ItemStack;
import net.minecraft.registry.Registries;
import net.minecraft.screen.slot.Slot;
import net.minecraft.util.Rarity;
import org.lwjgl.glfw.GLFW;

import java.text.Normalizer;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static com.pokeisland.gts.ui.PokeStonksInGameHud.*;

/**
 * Interface améliorée pour les coffres privés (/pv) sur PokeIsland :
 * - Navigation rapide entre les coffres 1 à 5 (◀, 1..5, ▶, Menu)
 * - Barre de recherche par nom d'item (insensible aux accents)
 * - Filtres rapides (Tout, Poké, Outils, Blocs, Rares) avec surlignage direct des slots
 * - Panneau latéral d'informations (taux de remplissage, résultats) au thème actif
 */
public final class PokeStonksPvSwitchOverlay {

    private enum ItemFilter {
        ALL("Tout"),
        COBBLEMON("Poké"),
        GEAR("Outils"),
        BLOCKS("Blocs"),
        RARE("Rares");

        final String label;

        ItemFilter(String label) {
            this.label = label;
        }
    }

    private static final Pattern TITLE_NUM_PATTERN = Pattern.compile("#?(\\d+)");
    private static final int MAX_VAULTS = 5;

    private static long lastPvHintAtMs = 0L;
    private static int lastVaultNumber = 1;
    private static long lastClickAtMs = 0L;

    private static String searchQuery = "";
    private static boolean searchFocused = false;
    private static ItemFilter activeFilter = ItemFilter.ALL;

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
                if (parsed >= 1 && parsed <= MAX_VAULTS) {
                    lastVaultNumber = parsed;
                }
            } catch (NumberFormatException ignored) {
            }
        }
        searchFocused = false;

        int rows = Math.max(1, Math.min(6, screen.getScreenHandler().getRows()));

        ScreenEvents.afterRender(screen).register((scr, context, mouseX, mouseY, delta) ->
                renderOverlay(client, (GenericContainerScreen) scr, rows, context, mouseX, mouseY));

        ScreenMouseEvents.allowMouseClick(screen).register((scr, mouseX, mouseY, button) ->
                handleClick(client, scr, rows, (int) mouseX, (int) mouseY, button));

        ScreenKeyboardEvents.allowKeyPress(screen).register((scr, key, scancode, modifiers) ->
                handleKeyPress(client, key, scancode, modifiers));

        ScreenEvents.remove(screen).register(scr -> searchFocused = false);
    }

    private static int[] getTopBarRect(Screen scr, int rows) {
        int barW = 266;
        int barH = 44;
        int containerH = 114 + rows * 18;
        int containerTop = (scr.height - containerH) / 2;
        int bx = Math.max(4, (scr.width - barW) / 2);
        int by = Math.max(4, containerTop - barH - 4);
        return new int[]{bx, by, barW, barH};
    }

    private static int[] getSideInfoRect(Screen scr, int rows) {
        int containerH = 114 + rows * 18;
        int guiLeft = (scr.width - 176) / 2;
        int guiTop = (scr.height - containerH) / 2;
        int sw = 108;
        int sh = 86;
        int sx = guiLeft + 176 + 6;
        if (sx + sw > scr.width - 4) {
            sx = Math.max(4, guiLeft - sw - 6);
        }
        int sy = Math.max(4, guiTop);
        return new int[]{sx, sy, sw, sh};
    }

    private static void renderOverlay(MinecraftClient client, GenericContainerScreen scr, int rows, DrawContext context, int mx, int my) {
        TextRenderer tr = client.textRenderer;
        HudCanvasBridge bridge = getCanvasBridge();
        Object uiCanvas = bridge.isValid() ? bridge.createCanvas(context) : null;
        PokeStonksTheme theme = PokeStonksTheme.current();

        int containerSlots = rows * 9;
        int guiLeft = (scr.width - 176) / 2;
        int guiTop = (scr.height - (114 + rows * 18)) / 2;
        boolean filtering = !searchQuery.isBlank() || activeFilter != ItemFilter.ALL;
        String normQuery = normalizeSearch(searchQuery);

        int filledSlots = 0;
        int matchCount = 0;
        List<Slot> slots = scr.getScreenHandler().slots;
        for (int i = 0; i < slots.size(); i++) {
            Slot slot = slots.get(i);
            ItemStack stack = slot.getStack();
            boolean isChestSlot = i < containerSlots;
            if (isChestSlot && !stack.isEmpty()) {
                filledSlots++;
            }
            if (filtering) {
                int sx = guiLeft + slot.x;
                int sy = guiTop + slot.y;
                boolean matches = !stack.isEmpty() && matchesItem(stack, normQuery, activeFilter);
                if (matches) {
                    if (isChestSlot) matchCount++;
                    drawRectBorder(context, sx - 1, sy - 1, 18, 18, theme.accent);
                    context.fill(sx, sy, sx + 16, sy + 16, (0x33 << 24) | (theme.accent & 0x00FFFFFF));
                } else {
                    context.fill(sx, sy, sx + 16, sy + 16, 0x99040A14);
                }
            }
        }

        // 1. Panneau principal au-dessus du coffre (Navigation 1..5 + Recherche + Filtres)
        int[] r = getTopBarRect(scr, rows);
        int bx = r[0], by = r[1], bw = r[2], bh = r[3];

        drawGtsWindowPanel(context, bridge, uiCanvas, bx, by, bw, bh, 7.0f);

        // Ligne 1 : Titre + Coffres privés 1..5
        int x = bx + 5;
        int y1 = by + 5;
        drawScaledText(context, tr, "📦 COFFRE #" + lastVaultNumber, x, y1 + 3, 0.76f, theme.accent, true);

        int navX = bx + 78;
        drawBtn(context, tr, navX, y1, 14, 14, "◀", mx, my, false, lastVaultNumber > 1);
        navX += 16;
        for (int num = 1; num <= MAX_VAULTS; num++) {
            drawBtn(context, tr, navX, y1, 18, 14, String.valueOf(num), mx, my, num == lastVaultNumber, true);
            navX += 20;
        }
        drawBtn(context, tr, navX, y1, 14, 14, "▶", mx, my, false, lastVaultNumber < MAX_VAULTS);
        navX += 16;
        int menuW = bx + bw - 5 - navX;
        drawBtn(context, tr, navX, y1, menuW, 14, "Menu", mx, my, false, true);

        // Ligne 2 : Barre de recherche + Filtres rapides
        int y2 = by + 23;
        int sbW = 104;
        int sbBorder = searchFocused ? theme.accent : theme.pillBorder;
        context.fill(x, y2, x + sbW, y2 + 15, 0xEE061936);
        drawRectBorder(context, x, y2, sbW, 15, sbBorder);

        if (searchQuery.isEmpty() && !searchFocused) {
            drawScaledText(context, tr, "🔍 Rechercher...", x + 4, y2 + 4.5f, 0.68f, theme.muted, false);
        } else {
            String cursor = (searchFocused && (System.currentTimeMillis() / 500L) % 2L == 0L) ? "_" : "";
            String vis = searchQuery + cursor;
            while (Math.round(tr.getWidth(vis) * 0.70f) > sbW - 16 && vis.length() > 1) {
                vis = vis.substring(1);
            }
            drawScaledText(context, tr, vis, x + 4, y2 + 4.5f, 0.70f, COLOR_WHITE, false);
            if (!searchQuery.isEmpty()) {
                drawScaledText(context, tr, "✕", x + sbW - 9, y2 + 4.5f, 0.70f, COLOR_RED_URGENT, false);
            }
        }

        int fx = x + sbW + 4;
        ItemFilter[] filters = ItemFilter.values();
        int fw = (bx + bw - 5 - fx - (filters.length - 1) * 2) / filters.length;
        for (ItemFilter f : filters) {
            drawBtn(context, tr, fx, y2, fw, 15, f.label, mx, my, activeFilter == f, true);
            fx += fw + 2;
        }

        // 2. Panneau latéral d'informations du coffre
        int[] sr = getSideInfoRect(scr, rows);
        int sx = sr[0], sy = sr[1], sw = sr[2], sh = sr[3];
        drawGtsWindowPanel(context, bridge, uiCanvas, sx, sy, sw, sh, 7.0f);
        drawGtsPill(context, bridge, uiCanvas, sx + 4, sy + 4, sw - 8, 14, 4.5f, COLOR_PILL_DARK, theme.accent);
        drawScaledText(context, tr, "📊 INFOS COFFRE", sx + 8, sy + 8, 0.70f, theme.accent, true);

        float fillRatio = containerSlots > 0 ? (float) filledSlots / containerSlots : 0f;
        drawScaledText(context, tr, "Slots : " + filledSlots + " / " + containerSlots, sx + 7, sy + 23, 0.70f, COLOR_WHITE, true);
        drawProgressBar(context, sx + 7, sy + 33, sw - 14, 4, fillRatio, fillRatio > 0.9f ? COLOR_RED_URGENT : COLOR_GREEN);

        String filterTxt = "Filtre : " + activeFilter.label;
        drawScaledText(context, tr, filterTxt, sx + 7, sy + 43, 0.68f, theme.subtext, true);
        String resTxt = filtering ? ("Trouvés : " + matchCount) : "Tapez pour filtrer";
        drawScaledText(context, tr, resTxt, sx + 7, sy + 54, 0.68f, filtering ? COLOR_GREEN : theme.muted, true);

        if (filtering) {
            drawBtn(context, tr, sx + 7, sy + 66, sw - 14, 14, "✕ Réinitialiser", mx, my, false, true);
        } else {
            drawScaledText(context, tr, "Coffres : 1 à " + MAX_VAULTS, sx + 7, sy + 69, 0.66f, theme.muted, true);
        }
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
        int lw = Math.round(tr.getWidth(lbl) * 0.68f);
        drawScaledText(context, tr, lbl, x + (w - lw) / 2.0f, y + (h - 5.5f) / 2.0f, 0.68f, fg, !active);
    }

    private static boolean handleClick(MinecraftClient client, Screen scr, int rows, int mx, int my, int button) {
        int[] r = getTopBarRect(scr, rows);
        int bx = r[0], by = r[1], bw = r[2], bh = r[3];
        int[] sr = getSideInfoRect(scr, rows);
        int sx = sr[0], sy = sr[1], sw = sr[2], sh = sr[3];

        boolean inTop = mx >= bx && mx <= bx + bw && my >= by && my <= by + bh;
        boolean inSide = mx >= sx && mx <= sx + sw && my >= sy && my <= sy + sh;

        if (!inTop && !inSide) {
            searchFocused = false;
            return true;
        }
        if (button != 0) {
            return false;
        }

        if (inSide) {
            searchFocused = false;
            boolean filtering = !searchQuery.isBlank() || activeFilter != ItemFilter.ALL;
            if (filtering && mx >= sx + 7 && mx <= sx + sw - 7 && my >= sy + 66 && my <= sy + 80) {
                searchQuery = "";
                activeFilter = ItemFilter.ALL;
            }
            return false;
        }

        // Clic dans le panneau du haut
        int x = bx + 5;
        int y1 = by + 5;
        int y2 = by + 23;
        int sbW = 104;

        // Barre de recherche
        if (mx >= x && mx <= x + sbW && my >= y2 && my <= y2 + 15) {
            if (!searchQuery.isEmpty() && mx >= x + sbW - 12) {
                searchQuery = "";
            }
            searchFocused = true;
            return false;
        }
        searchFocused = false;

        // Filtres rapides
        if (my >= y2 && my <= y2 + 15) {
            int fx = x + sbW + 4;
            ItemFilter[] filters = ItemFilter.values();
            int fw = (bx + bw - 5 - fx - (filters.length - 1) * 2) / filters.length;
            for (ItemFilter f : filters) {
                if (mx >= fx && mx < fx + fw) {
                    activeFilter = (activeFilter == f && f != ItemFilter.ALL) ? ItemFilter.ALL : f;
                    return false;
                }
                fx += fw + 2;
            }
            return false;
        }

        // Navigation coffres 1..5
        if (my < y1 || my > y1 + 14) {
            return false;
        }
        long now = System.currentTimeMillis();
        if (now - lastClickAtMs < 250L) {
            return false;
        }

        int navX = bx + 78;
        if (mx >= navX && mx < navX + 14) {
            if (lastVaultNumber > 1) openVault(client, lastVaultNumber - 1);
            return false;
        }
        navX += 16;

        for (int num = 1; num <= MAX_VAULTS; num++) {
            if (mx >= navX && mx < navX + 18) {
                openVault(client, num);
                return false;
            }
            navX += 20;
        }

        if (mx >= navX && mx < navX + 14) {
            if (lastVaultNumber < MAX_VAULTS) openVault(client, lastVaultNumber + 1);
            return false;
        }
        navX += 16;

        int menuW = bx + bw - 5 - navX;
        if (mx >= navX && mx < navX + menuW) {
            lastClickAtMs = now;
            if (client.player != null && client.player.networkHandler != null) {
                client.player.networkHandler.sendChatCommand("pv");
            }
            return false;
        }
        return false;
    }

    private static boolean handleKeyPress(MinecraftClient client, int key, int scancode, int modifiers) {
        if (!searchFocused) {
            return true;
        }
        if (key == GLFW.GLFW_KEY_ESCAPE || key == GLFW.GLFW_KEY_ENTER || key == GLFW.GLFW_KEY_KP_ENTER) {
            searchFocused = false;
            return false;
        }
        if (key == GLFW.GLFW_KEY_BACKSPACE) {
            if (!searchQuery.isEmpty()) {
                if ((modifiers & GLFW.GLFW_MOD_CONTROL) != 0) {
                    searchQuery = "";
                } else {
                    searchQuery = searchQuery.substring(0, searchQuery.length() - 1);
                }
            }
            return false;
        }
        if ((modifiers & GLFW.GLFW_MOD_CONTROL) != 0 && key == GLFW.GLFW_KEY_V) {
            if (client.keyboard != null) {
                String clip = client.keyboard.getClipboard();
                if (clip != null && !clip.isEmpty()) {
                    searchQuery += clip.trim();
                    if (searchQuery.length() > 32) searchQuery = searchQuery.substring(0, 32);
                }
            }
            return false;
        }
        if ((modifiers & GLFW.GLFW_MOD_CONTROL) != 0 && key == GLFW.GLFW_KEY_A) {
            searchQuery = "";
            return false;
        }
        if (key == GLFW.GLFW_KEY_SPACE) {
            if (searchQuery.length() < 32) searchQuery += " ";
            return false;
        }
        String mapped = GLFW.glfwGetKeyName(key, scancode);
        if (mapped != null && mapped.length() == 1 && searchQuery.length() < 32) {
            searchQuery += mapped;
        } else if (key >= GLFW.GLFW_KEY_KP_0 && key <= GLFW.GLFW_KEY_KP_9 && searchQuery.length() < 32) {
            searchQuery += (char) ('0' + (key - GLFW.GLFW_KEY_KP_0));
        }
        return false;
    }

    private static boolean matchesItem(ItemStack stack, String normQuery, ItemFilter filter) {
        if (!normQuery.isEmpty()) {
            String itemName = normalizeSearch(stack.getName().getString());
            String idPath = normalizeSearch(Registries.ITEM.getId(stack.getItem()).getPath());
            if (!itemName.contains(normQuery) && !idPath.contains(normQuery)) {
                return false;
            }
        }
        return switch (filter) {
            case ALL -> true;
            case COBBLEMON -> {
                String ns = Registries.ITEM.getId(stack.getItem()).getNamespace().toLowerCase(Locale.ROOT);
                yield ns.contains("cobble") || ns.contains("poke") || ns.contains("mega");
            }
            case GEAR -> stack.isDamageable() || stack.hasEnchantments();
            case BLOCKS -> stack.getItem() instanceof BlockItem;
            case RARE -> stack.getRarity() != Rarity.COMMON || stack.hasEnchantments();
        };
    }

    private static String normalizeSearch(String s) {
        if (s == null || s.isEmpty()) return "";
        return Normalizer.normalize(s, Normalizer.Form.NFD)
                .replaceAll("\\p{M}", "")
                .toLowerCase(Locale.ROOT);
    }

    private static void openVault(MinecraftClient client, int num) {
        if (num < 1 || num > MAX_VAULTS) return;
        lastClickAtMs = System.currentTimeMillis();
        lastVaultNumber = num;
        lastPvHintAtMs = System.currentTimeMillis();
        if (client.player != null && client.player.networkHandler != null) {
            client.player.networkHandler.sendChatCommand("pv " + num);
        }
    }
}
