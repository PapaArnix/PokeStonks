package com.pokeisland.gts.ui;

import com.pokeisland.gts.client.GtsConfig;
import com.pokeisland.gts.client.GtsTrackerClient;
import com.pokeisland.gts.client.PokeStonksPvCache;
import com.pokeisland.gts.client.PokeStonksPvCache.CachedItem;
import com.pokeisland.gts.client.PokeStonksPvCache.CrossVaultMatch;
import com.pokeisland.gts.data.NormalizedKey;
import com.pokeisland.gts.data.PriceHistoryRepository;
import com.pokeisland.gts.data.PriceHistoryRepository.PriceStats;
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
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.registry.Registries;
import net.minecraft.screen.slot.Slot;
import net.minecraft.util.Rarity;
import org.lwjgl.glfw.GLFW;

import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static com.pokeisland.gts.ui.PokeStonksInGameHud.*;

/**
 * Interface complète, déplaçable et thématisée pour les coffres privés (/pv 1..5) sur PokeIsland :
 * - Panneaux supérieur & latéral déplaçables (glisser-déposer + clic droit réinitialiser)
 * - Noms personnalisés sauvegardés pour les 5 coffres (bouton ✎)
 * - Navigation rapide 1..5 (◀, 1..5, ▶, Menu)
 * - Barre de recherche + filtres rapides + recherche multi-coffres via cache local
 * - Grande liste scrollable triable (Qté, Nom, Rareté, Valeur GTS) avec estimation de valeur GTS totale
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

    private enum ListSort {
        QTY("Qté"),
        NAME("Nom"),
        RARITY("Rareté"),
        VALUE("Valeur");

        final String label;

        ListSort(String label) {
            this.label = label;
        }

        ListSort next() {
            ListSort[] all = values();
            return all[(this.ordinal() + 1) % all.length];
        }
    }

    private record ListedItem(ItemStack sample, String name, int totalCount, Item item, double totalGtsValue) {}

    private static final Pattern TITLE_NUM_PATTERN = Pattern.compile("#?(\\d+)");
    private static final int MAX_VAULTS = 5;
    private static final DecimalFormat MONEY_FMT;

    static {
        DecimalFormatSymbols sym = new DecimalFormatSymbols(Locale.FRANCE);
        sym.setGroupingSeparator(' ');
        MONEY_FMT = new DecimalFormat("#,##0", sym);
    }

    private static long lastPvHintAtMs = 0L;
    private static int lastVaultNumber = 1;
    private static long lastClickAtMs = 0L;

    private static String searchQuery = "";
    private static boolean searchFocused = false;
    private static boolean renameFocused = false;
    private static String renameDraft = "";
    private static ItemFilter activeFilter = ItemFilter.ALL;
    private static ListSort activeSort = ListSort.QTY;
    private static int listScroll = 0;
    private static Item hoveredListItem = null;
    private static List<CrossVaultMatch> lastCrossMatches = List.of();

    // État Drag & Drop des 2 panneaux
    private static boolean draggingTop = false;
    private static boolean draggingSide = false;
    private static int dragStartMouseX = 0;
    private static int dragStartMouseY = 0;
    private static int dragStartOffX = 0;
    private static int dragStartOffY = 0;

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
        renameFocused = false;
        draggingTop = false;
        draggingSide = false;
        listScroll = 0;
        hoveredListItem = null;

        int rows = Math.max(1, Math.min(6, screen.getScreenHandler().getRows()));

        ScreenEvents.afterRender(screen).register((scr, context, mouseX, mouseY, delta) ->
                renderOverlay(client, (GenericContainerScreen) scr, rows, context, mouseX, mouseY));

        ScreenMouseEvents.allowMouseClick(screen).register((scr, mouseX, mouseY, button) ->
                handleClick(client, (GenericContainerScreen) scr, rows, (int) mouseX, (int) mouseY, button));

        ScreenMouseEvents.allowMouseScroll(screen).register((scr, mouseX, mouseY, horiz, vert) -> {
            int[] sr = getSideListRect(scr, rows);
            if (mouseX >= sr[0] && mouseX <= sr[0] + sr[2] && mouseY >= sr[1] && mouseY <= sr[1] + sr[3]) {
                if (vert != 0) {
                    listScroll = Math.max(0, listScroll + (vert < 0 ? 1 : -1));
                }
                return false;
            }
            return true;
        });

        ScreenKeyboardEvents.allowKeyPress(screen).register((scr, key, scancode, modifiers) ->
                handleKeyPress(client, key, scancode, modifiers));

        ScreenEvents.remove(screen).register(scr -> {
            searchFocused = false;
            renameFocused = false;
            draggingTop = false;
            draggingSide = false;
            hoveredListItem = null;
        });
    }

    private static String getVaultName(int num) {
        GtsConfig cfg = GtsConfig.get();
        cfg.ensureLayoutsInitialized();
        int idx = Math.max(0, Math.min(4, num - 1));
        return cfg.pvVaultNames.get(idx);
    }

    private static int[] getTopBarRect(Screen scr, int rows) {
        GtsConfig cfg = GtsConfig.get();
        int barW = Math.min(scr.width - 12, 354);
        int barH = 50;
        int containerH = 114 + rows * 18;
        int containerTop = (scr.height - containerH) / 2;
        int baseBx = (scr.width - barW) / 2;
        int baseBy = Math.max(4, containerTop - barH - 8);
        int bx = Math.max(4, Math.min(scr.width - barW - 4, baseBx + cfg.pvTopOffsetX));
        int by = Math.max(4, Math.min(scr.height - barH - 4, baseBy + cfg.pvTopOffsetY));
        return new int[]{bx, by, barW, barH};
    }

    private static int[] getSideListRect(Screen scr, int rows) {
        GtsConfig cfg = GtsConfig.get();
        int containerH = 114 + rows * 18;
        int guiLeft = (scr.width - 176) / 2;
        int guiTop = (scr.height - containerH) / 2;
        int sw = 166;
        int sh = Math.min(scr.height - 8, containerH + 10);
        int baseSx = guiLeft + 176 + 10;
        if (baseSx + sw > scr.width - 4) {
            baseSx = Math.max(4, guiLeft - sw - 10);
        }
        int baseSy = Math.max(4, guiTop - 5);
        int sx = Math.max(4, Math.min(scr.width - sw - 4, baseSx + cfg.pvSideOffsetX));
        int sy = Math.max(4, Math.min(scr.height - sh - 4, baseSy + cfg.pvSideOffsetY));
        return new int[]{sx, sy, sw, sh};
    }

    private static void updateDragging(MinecraftClient client, int mx, int my) {
        if (!draggingTop && !draggingSide) return;
        if (client != null && client.getWindow() != null
                && GLFW.glfwGetMouseButton(client.getWindow().getHandle(), GLFW.GLFW_MOUSE_BUTTON_LEFT) != GLFW.GLFW_PRESS) {
            draggingTop = false;
            draggingSide = false;
            GtsConfig.save();
            return;
        }
        GtsConfig cfg = GtsConfig.get();
        if (draggingTop) {
            cfg.pvTopOffsetX = dragStartOffX + (mx - dragStartMouseX);
            cfg.pvTopOffsetY = dragStartOffY + (my - dragStartMouseY);
        } else if (draggingSide) {
            cfg.pvSideOffsetX = dragStartOffX + (mx - dragStartMouseX);
            cfg.pvSideOffsetY = dragStartOffY + (my - dragStartMouseY);
        }
    }

    private static void renderOverlay(MinecraftClient client, GenericContainerScreen scr, int rows, DrawContext context, int mx, int my) {
        updateDragging(client, mx, my);

        TextRenderer tr = client.textRenderer;
        HudCanvasBridge bridge = getCanvasBridge();
        Object uiCanvas = bridge.isValid() ? bridge.createCanvas(context) : null;
        PokeStonksTheme theme = PokeStonksTheme.current();

        int containerSlots = rows * 9;
        int containerH = 114 + rows * 18;
        int guiLeft = (scr.width - 176) / 2;
        int guiTop = (scr.height - containerH) / 2;
        boolean filtering = !searchQuery.isBlank() || activeFilter != ItemFilter.ALL;
        String normQuery = normalizeSearch(searchQuery);

        renderThemedChestSkin(context, tr, bridge, uiCanvas, theme, guiLeft, guiTop, containerH, rows);

        int filledSlots = 0;
        double totalVaultGtsValue = 0.0;
        PriceHistoryRepository repo = GtsTrackerClient.getRepository();
        Map<String, ListedItem> grouped = new LinkedHashMap<>();
        Map<String, CachedItem> cacheGrouped = new LinkedHashMap<>();

        List<Slot> slots = scr.getScreenHandler().slots;
        for (int i = 0; i < slots.size(); i++) {
            Slot slot = slots.get(i);
            ItemStack stack = slot.getStack();
            boolean isChestSlot = i < containerSlots;
            boolean matchesFilter = !stack.isEmpty() && matchesItem(stack, normQuery, activeFilter);

            if (isChestSlot && !stack.isEmpty()) {
                filledSlots++;
                String itemId = Registries.ITEM.getId(stack.getItem()).toString();
                String itemName = stack.getName().getString();
                String key = itemId + "|" + itemName;

                double stackGts = 0.0;
                if (repo != null) {
                    PriceStats st = repo.getStats30Days(NormalizedKey.forItem(itemId));
                    if (st != null && st.hasData()) {
                        stackGts = st.average30d() * stack.getCount();
                        totalVaultGtsValue += stackGts;
                    }
                }

                CachedItem prevC = cacheGrouped.get(key);
                if (prevC == null) {
                    cacheGrouped.put(key, new CachedItem(itemId, itemName, stack.getCount()));
                } else {
                    prevC.count += stack.getCount();
                }

                if (matchesFilter) {
                    ListedItem prev = grouped.get(key);
                    if (prev == null) {
                        grouped.put(key, new ListedItem(stack, itemName, stack.getCount(), stack.getItem(), stackGts));
                    } else {
                        grouped.put(key, new ListedItem(prev.sample(), prev.name(), prev.totalCount() + stack.getCount(),
                                prev.item(), prev.totalGtsValue() + stackGts));
                    }
                }
            }

            if (filtering || hoveredListItem != null) {
                int sx = guiLeft + slot.x;
                int sy = guiTop + slot.y;
                boolean highlight = !stack.isEmpty() && (hoveredListItem != null
                        ? stack.getItem() == hoveredListItem
                        : matchesFilter);
                if (highlight) {
                    drawRectBorder(context, sx - 1, sy - 1, 18, 18, theme.accent);
                    context.fill(sx, sy, sx + 16, sy + 16, (0x3A << 24) | (theme.accent & 0x00FFFFFF));
                } else {
                    context.fill(sx, sy, sx + 16, sy + 16, 0x99040A14);
                }
            }
        }

        // Sauvegarde automatique dans le cache multi-coffres
        PokeStonksPvCache.updateVault(lastVaultNumber, new ArrayList<>(cacheGrouped.values()));

        // 1. Panneau supérieur déplaçable (Nom coffre + Renommer + Navigation 1..5 + Recherche + Filtres)
        int[] r = getTopBarRect(scr, rows);
        int bx = r[0], by = r[1], bw = r[2], bh = r[3];

        drawGtsWindowPanel(context, bridge, uiCanvas, bx, by, bw, bh, 7.5f);

        int x = bx + 6;
        int y1 = by + 6;
        String vaultName = getVaultName(lastVaultNumber);
        if (renameFocused) {
            context.fill(x, y1, x + 92, y1 + 15, 0xEE061936);
            drawRectBorder(context, x, y1, 92, 15, theme.accent);
            String cur = (System.currentTimeMillis() / 500L) % 2L == 0L ? "_" : "";
            String visR = renameDraft + cur;
            while (Math.round(tr.getWidth(visR) * 0.72f) > 84 && visR.length() > 1) visR = visR.substring(1);
            drawScaledText(context, tr, visR, x + 3, y1 + 4.5f, 0.72f, COLOR_WHITE, false);
            drawBtn(context, tr, x + 94, y1, 14, 15, "✓", mx, my, true, true);
        } else {
            drawScaledText(context, tr, "⋮⋮ " + truncate(tr, vaultName, 84), x, y1 + 4, 0.74f, theme.accent, true);
            drawBtn(context, tr, x + 94, y1, 14, 15, "✎", mx, my, false, true);
        }

        int navX = bx + 118;
        drawBtn(context, tr, navX, y1, 18, 16, "◀", mx, my, false, lastVaultNumber > 1);
        navX += 20;
        for (int num = 1; num <= MAX_VAULTS; num++) {
            drawBtn(context, tr, navX, y1, 24, 16, String.valueOf(num), mx, my, num == lastVaultNumber, true);
            navX += 26;
        }
        drawBtn(context, tr, navX, y1, 18, 16, "▶", mx, my, false, lastVaultNumber < MAX_VAULTS);
        navX += 20;
        int menuW = bx + bw - 6 - navX;
        drawBtn(context, tr, navX, y1, menuW, 16, "Menu", mx, my, false, true);

        // Ligne 2 : Barre de recherche + Filtres rapides
        int y2 = by + 27;
        int sbW = 136;
        int sbBorder = searchFocused ? theme.accent : theme.pillBorder;
        context.fill(x, y2, x + sbW, y2 + 16, 0xEE061936);
        drawRectBorder(context, x, y2, sbW, 16, sbBorder);

        if (searchQuery.isEmpty() && !searchFocused) {
            drawScaledText(context, tr, "🔍 Chercher (5 coffres)...", x + 5, y2 + 5, 0.68f, theme.muted, false);
        } else {
            String cursor = (searchFocused && (System.currentTimeMillis() / 500L) % 2L == 0L) ? "_" : "";
            String vis = searchQuery + cursor;
            while (Math.round(tr.getWidth(vis) * 0.72f) > sbW - 18 && vis.length() > 1) {
                vis = vis.substring(1);
            }
            drawScaledText(context, tr, vis, x + 5, y2 + 5, 0.72f, COLOR_WHITE, false);
            if (!searchQuery.isEmpty()) {
                drawScaledText(context, tr, "✕", x + sbW - 10, y2 + 5, 0.72f, COLOR_RED_URGENT, false);
            }
        }

        int fx = x + sbW + 5;
        ItemFilter[] filters = ItemFilter.values();
        int fw = (bx + bw - 6 - fx - (filters.length - 1) * 3) / filters.length;
        for (ItemFilter f : filters) {
            drawBtn(context, tr, fx, y2, fw, 16, f.label, mx, my, activeFilter == f, true);
            fx += fw + 3;
        }

        // 2. Grand panneau latéral EN LISTE déplaçable
        int[] sr = getSideListRect(scr, rows);
        int sx = sr[0], sy = sr[1], sw = sr[2], sh = sr[3];
        drawGtsWindowPanel(context, bridge, uiCanvas, sx, sy, sw, sh, 7.5f);
        drawGtsPill(context, bridge, uiCanvas, sx + 5, sy + 5, sw - 50, 15, 4.5f, COLOR_PILL_DARK, theme.accent);
        drawScaledText(context, tr, "⋮⋮ LISTE (" + filledSlots + "/" + containerSlots + ")", sx + 9, sy + 9, 0.70f, theme.accent, true);
        drawBtn(context, tr, sx + sw - 43, sy + 5, 38, 15, "⇅ " + activeSort.label, mx, my, false, true);

        float fillRatio = containerSlots > 0 ? (float) filledSlots / containerSlots : 0f;
        drawProgressBar(context, sx + 6, sy + 23, sw - 12, 3, fillRatio, fillRatio > 0.9f ? COLOR_RED_URGENT : COLOR_GREEN);

        String valStr = totalVaultGtsValue >= 1.0
                ? ("💰 GTS : ~" + MONEY_FMT.format(Math.round(totalVaultGtsValue)) + " $")
                : "💰 GTS : —";
        drawScaledText(context, tr, valStr, sx + 7, sy + 29, 0.68f, COLOR_GOLD, true);

        List<ListedItem> items = new ArrayList<>(grouped.values());
        sortListedItems(items);

        lastCrossMatches = !searchQuery.isBlank()
                ? PokeStonksPvCache.searchOtherVaults(lastVaultNumber, normQuery)
                : List.of();
        int crossReserve = lastCrossMatches.isEmpty() ? 0 : (14 + Math.min(3, lastCrossMatches.size()) * 14);
        int footerReserve = filtering ? 22 : 16;

        int listTop = sy + 40;
        int listBottom = sy + sh - crossReserve - footerReserve;
        int rowH = 18;
        int maxRows = Math.max(1, (listBottom - listTop) / (rowH + 2));
        int maxScroll = Math.max(0, items.size() - maxRows);
        listScroll = Math.max(0, Math.min(maxScroll, listScroll));

        hoveredListItem = null;
        if (items.isEmpty()) {
            drawScaledText(context, tr, filtering ? "Aucun résultat ici." : "Coffre vide.", sx + 10, listTop + 6, 0.72f, theme.muted, true);
        } else {
            for (int i = 0; i < Math.min(maxRows, items.size() - listScroll); i++) {
                ListedItem entry = items.get(listScroll + i);
                int ry = listTop + i * (rowH + 2);
                boolean hov = mx >= sx + 5 && mx < sx + sw - 5 && my >= ry && my < ry + rowH;
                if (hov) {
                    hoveredListItem = entry.item();
                }

                drawGtsPill(context, bridge, uiCanvas, sx + 5, ry, sw - 10, rowH, 4.0f,
                        hov ? 0xEB15549E : theme.pillDark, hov ? theme.accent : theme.pillBorder);

                context.getMatrices().push();
                context.getMatrices().translate(sx + 7.5f, ry + 2.0f, 0.0f);
                context.getMatrices().scale(0.85f, 0.85f, 1.0f);
                context.drawItem(entry.sample(), 0, 0);
                context.getMatrices().pop();

                String rightTxt = "×" + entry.totalCount();
                if (entry.totalGtsValue() >= 1.0) {
                    rightTxt += " · " + formatCompactMoney(entry.totalGtsValue());
                }
                int rw = Math.round(tr.getWidth(rightTxt) * 0.64f);
                drawScaledText(context, tr, rightTxt, sx + sw - 8 - rw, ry + 6.0f, 0.64f, theme.accent, true);

                Integer rCol = entry.sample().getRarity().getFormatting().getColorValue();
                int nameCol = (entry.sample().getRarity() != Rarity.COMMON && rCol != null) ? (0xFF000000 | rCol) : COLOR_WHITE;
                drawScaledText(context, tr, truncate(tr, entry.name(), sw - 34 - rw),
                        sx + 23, ry + 5.5f, 0.70f, nameCol, true);
            }
        }

        // Section multi-coffres (résultats dans les autres coffres mémorisés)
        if (!lastCrossMatches.isEmpty()) {
            int cy = sy + sh - crossReserve - footerReserve + 2;
            drawScaledText(context, tr, "🔎 Autres coffres (clic) :", sx + 7, cy, 0.66f, COLOR_GREEN, true);
            cy += 11;
            int shown = Math.min(3, lastCrossMatches.size());
            for (int i = 0; i < shown; i++) {
                CrossVaultMatch cm = lastCrossMatches.get(i);
                int ry = cy + i * 14;
                boolean hovC = mx >= sx + 5 && mx < sx + sw - 5 && my >= ry && my < ry + 13;
                context.fill(sx + 5, ry, sx + sw - 5, ry + 13, hovC ? 0xFF155E38 : theme.pillDark);
                drawRectBorder(context, sx + 5, ry, sw - 10, 13, hovC ? COLOR_GOLD : COLOR_GREEN);
                String tag = "#" + cm.vaultNum() + " ×" + cm.count();
                int tw = Math.round(tr.getWidth(tag) * 0.64f);
                drawScaledText(context, tr, tag, sx + sw - 8 - tw, ry + 3.5f, 0.64f, COLOR_GOLD, true);
                drawScaledText(context, tr, truncate(tr, cm.itemName(), sw - 18 - tw), sx + 8, ry + 3.5f, 0.66f, COLOR_WHITE, true);
            }
        }

        if (filtering) {
            drawBtn(context, tr, sx + 6, sy + sh - 19, sw - 12, 14, "✕ Effacer filtre (" + items.size() + ")", mx, my, false, true);
        } else {
            drawScaledText(context, tr, "Glisser ⋮⋮: déplacer · Clic D: reset", sx + 7, sy + sh - 12, 0.60f, theme.muted, true);
        }
    }

    private static void sortListedItems(List<ListedItem> items) {
        Comparator<ListedItem> cmp = switch (activeSort) {
            case QTY -> Comparator.comparingInt(ListedItem::totalCount).reversed();
            case NAME -> Comparator.comparing(ListedItem::name, String.CASE_INSENSITIVE_ORDER);
            case RARITY -> Comparator.comparingInt((ListedItem e) -> e.sample().getRarity().ordinal()).reversed()
                    .thenComparingInt(ListedItem::totalCount).reversed();
            case VALUE -> Comparator.comparingDouble(ListedItem::totalGtsValue).reversed();
        };
        items.sort(cmp.thenComparing(ListedItem::name, String.CASE_INSENSITIVE_ORDER));
    }

    private static String formatCompactMoney(double val) {
        if (val >= 1_000_000.0) return String.format(Locale.FRANCE, "%.1fM$", val / 1_000_000.0);
        if (val >= 1_000.0) return String.format(Locale.FRANCE, "%.1fk$", val / 1_000.0);
        return Math.round(val) + "$";
    }

    private static void renderThemedChestSkin(
            DrawContext context,
            TextRenderer tr,
            HudCanvasBridge bridge,
            Object uiCanvas,
            PokeStonksTheme theme,
            int guiLeft,
            int guiTop,
            int containerH,
            int rows
    ) {
        int x0 = guiLeft - 5;
        int y0 = guiTop - 5;
        int w = 176 + 10;
        int h = containerH + 10;

        context.fill(x0, y0, x0 + w, guiTop + 17, theme.innerBottom);
        context.fill(x0, guiTop + 17, guiLeft + 7, y0 + h, theme.innerBottom);
        context.fill(guiLeft + 176 - 7, guiTop + 17, x0 + w, y0 + h, theme.innerBottom);
        context.fill(x0, guiTop + containerH - 7, x0 + w, y0 + h, theme.innerBottom);

        int invHeaderY = guiTop + 17 + rows * 18;
        context.fill(guiLeft + 7, invHeaderY, guiLeft + 176 - 7, invHeaderY + 13, theme.innerBottom);
        drawGtsPill(context, bridge, uiCanvas, guiLeft + 7, invHeaderY + 1, 162, 11, 3.0f, theme.pillDark, theme.pillBorder);
        drawScaledText(context, tr, "🎒 Inventaire", guiLeft + 12, invHeaderY + 3.5f, 0.68f, theme.subtext, true);

        drawGtsPill(context, bridge, uiCanvas, guiLeft + 5, guiTop + 2, 166, 13, 4.0f, theme.pillDark, theme.accent);
        drawScaledText(context, tr, "📦 " + truncate(tr, getVaultName(lastVaultNumber), 154), guiLeft + 10, guiTop + 5.5f, 0.72f, theme.accent, true);

        drawRectBorder(context, x0, y0, w, h, theme.outerTop);
        drawRectBorder(context, x0 + 1, y0 + 1, w - 2, h - 2, theme.outerBottom);
        if (theme.ornamentStyle == PokeStonksTheme.OrnamentStyle.CYBER_CHAMFER
                || theme.ornamentStyle == PokeStonksTheme.OrnamentStyle.ROYAL_FILIGREE
                || theme.ornamentStyle == PokeStonksTheme.OrnamentStyle.MAGMA_CLAW) {
            int len = 10;
            context.fill(x0 - 1, y0 - 1, x0 + len, y0 + 1, theme.accent);
            context.fill(x0 - 1, y0 - 1, x0 + 1, y0 + len, theme.accent);
            context.fill(x0 + w - len, y0 - 1, x0 + w + 1, y0 + 1, theme.accent);
            context.fill(x0 + w - 1, y0 - 1, x0 + w + 1, y0 + len, theme.accent);
            context.fill(x0 - 1, y0 + h - 1, x0 + len, y0 + h + 1, theme.accent);
            context.fill(x0 - 1, y0 + h - len, x0 + 1, y0 + h + 1, theme.accent);
            context.fill(x0 + w - len, y0 + h - 1, x0 + w + 1, y0 + h + 1, theme.accent);
            context.fill(x0 + w - 1, y0 + h - len, x0 + w + 1, y0 + h + 1, theme.accent);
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

    private static boolean handleClick(MinecraftClient client, GenericContainerScreen scr, int rows, int mx, int my, int button) {
        int[] r = getTopBarRect(scr, rows);
        int bx = r[0], by = r[1], bw = r[2], bh = r[3];
        int[] sr = getSideListRect(scr, rows);
        int sx = sr[0], sy = sr[1], sw = sr[2], sh = sr[3];

        boolean inTop = mx >= bx && mx <= bx + bw && my >= by && my <= by + bh;
        boolean inSide = mx >= sx && mx <= sx + sw && my >= sy && my <= sy + sh;

        if (!inTop && !inSide) {
            searchFocused = false;
            commitRenameIfActive();
            return true;
        }

        GtsConfig cfg = GtsConfig.get();
        if (button == 1) {
            if (inTop && my <= by + 23) {
                cfg.pvTopOffsetX = 0;
                cfg.pvTopOffsetY = 0;
                GtsConfig.save();
            } else if (inSide && my <= sy + 22) {
                cfg.pvSideOffsetX = 0;
                cfg.pvSideOffsetY = 0;
                GtsConfig.save();
            }
            return false;
        }
        if (button != 0) {
            return false;
        }

        if (inSide) {
            searchFocused = false;
            commitRenameIfActive();

            // Bouton Tri [⇅ ...]
            if (mx >= sx + sw - 43 && mx <= sx + sw - 5 && my >= sy + 5 && my <= sy + 20) {
                activeSort = activeSort.next();
                listScroll = 0;
                return false;
            }

            boolean filtering = !searchQuery.isBlank() || activeFilter != ItemFilter.ALL;
            if (filtering && mx >= sx + 6 && mx <= sx + sw - 6 && my >= sy + sh - 19 && my <= sy + sh - 5) {
                searchQuery = "";
                activeFilter = ItemFilter.ALL;
                listScroll = 0;
                return false;
            }

            if (!lastCrossMatches.isEmpty()) {
                int crossReserve = 14 + Math.min(3, lastCrossMatches.size()) * 14;
                int footerReserve = filtering ? 22 : 16;
                int cy = sy + sh - crossReserve - footerReserve + 13;
                int shown = Math.min(3, lastCrossMatches.size());
                for (int i = 0; i < shown; i++) {
                    int ry = cy + i * 14;
                    if (mx >= sx + 5 && mx <= sx + sw - 5 && my >= ry && my <= ry + 13) {
                        openVault(client, lastCrossMatches.get(i).vaultNum());
                        return false;
                    }
                }
            }

            if (hoveredListItem != null && my >= sy + 40) {
                searchQuery = hoveredListItem.getName().getString();
                listScroll = 0;
                return false;
            }

            // Tout autre clic sur le panneau latéral (en-tête, barre GTS, marges, fond) permet de le déplacer
            draggingSide = true;
            dragStartMouseX = mx;
            dragStartMouseY = my;
            dragStartOffX = cfg.pvSideOffsetX;
            dragStartOffY = cfg.pvSideOffsetY;
            return false;
        }

        // Clic dans le panneau du haut
        int x = bx + 6;
        int y1 = by + 6;
        int y2 = by + 27;
        int sbW = 136;

        // Bouton Renommer [✎] / Valider [✓]
        if (mx >= x + 94 && mx <= x + 108 && my >= y1 && my <= y1 + 15) {
            if (renameFocused) {
                commitRenameIfActive();
            } else {
                renameFocused = true;
                renameDraft = getVaultName(lastVaultNumber);
                searchFocused = false;
            }
            return false;
        }
        // Drag sur l'en-tête du panneau supérieur
        if (mx >= bx && mx < x + 94 && my >= by && my <= by + 23 && !renameFocused) {
            draggingTop = true;
            dragStartMouseX = mx;
            dragStartMouseY = my;
            dragStartOffX = cfg.pvTopOffsetX;
            dragStartOffY = cfg.pvTopOffsetY;
            return false;
        }

        // Barre de recherche
        if (mx >= x && mx <= x + sbW && my >= y2 && my <= y2 + 16) {
            commitRenameIfActive();
            if (!searchQuery.isEmpty() && mx >= x + sbW - 14) {
                searchQuery = "";
                listScroll = 0;
            }
            searchFocused = true;
            return false;
        }
        searchFocused = false;
        commitRenameIfActive();

        if (my >= y2 && my <= y2 + 16) {
            int fx = x + sbW + 5;
            ItemFilter[] filters = ItemFilter.values();
            int fw = (bx + bw - 6 - fx - (filters.length - 1) * 3) / filters.length;
            for (ItemFilter f : filters) {
                if (mx >= fx && mx < fx + fw) {
                    activeFilter = (activeFilter == f && f != ItemFilter.ALL) ? ItemFilter.ALL : f;
                    listScroll = 0;
                    return false;
                }
                fx += fw + 3;
            }
            return false;
        }

        if (my < y1 || my > y1 + 16) {
            draggingTop = true;
            dragStartMouseX = mx;
            dragStartMouseY = my;
            dragStartOffX = cfg.pvTopOffsetX;
            dragStartOffY = cfg.pvTopOffsetY;
            return false;
        }
        long now = System.currentTimeMillis();
        if (now - lastClickAtMs < 250L) {
            return false;
        }

        int navX = bx + 118;
        if (mx >= navX && mx < navX + 18) {
            if (lastVaultNumber > 1) openVault(client, lastVaultNumber - 1);
            return false;
        }
        navX += 20;

        for (int num = 1; num <= MAX_VAULTS; num++) {
            if (mx >= navX && mx < navX + 24) {
                openVault(client, num);
                return false;
            }
            navX += 26;
        }

        if (mx >= navX && mx < navX + 18) {
            if (lastVaultNumber < MAX_VAULTS) openVault(client, lastVaultNumber + 1);
            return false;
        }
        navX += 20;

        int menuW = bx + bw - 6 - navX;
        if (mx >= navX && mx < navX + menuW) {
            lastClickAtMs = now;
            if (client.player != null && client.player.networkHandler != null) {
                client.player.networkHandler.sendChatCommand("pv");
            }
            return false;
        }

        draggingTop = true;
        dragStartMouseX = mx;
        dragStartMouseY = my;
        dragStartOffX = cfg.pvTopOffsetX;
        dragStartOffY = cfg.pvTopOffsetY;
        return false;
    }

    private static void commitRenameIfActive() {
        if (!renameFocused) return;
        renameFocused = false;
        String clean = renameDraft != null ? renameDraft.trim() : "";
        if (clean.isEmpty()) clean = "Coffre #" + lastVaultNumber;
        if (clean.length() > 22) clean = clean.substring(0, 22).trim();
        GtsConfig cfg = GtsConfig.get();
        cfg.ensureLayoutsInitialized();
        cfg.pvVaultNames.set(Math.max(0, Math.min(4, lastVaultNumber - 1)), clean);
        GtsConfig.save();
    }

    private static boolean handleKeyPress(MinecraftClient client, int key, int scancode, int modifiers) {
        if (renameFocused) {
            if (key == GLFW.GLFW_KEY_ESCAPE) {
                renameFocused = false;
                return false;
            }
            if (key == GLFW.GLFW_KEY_ENTER || key == GLFW.GLFW_KEY_KP_ENTER) {
                commitRenameIfActive();
                return false;
            }
            if (key == GLFW.GLFW_KEY_BACKSPACE && !renameDraft.isEmpty()) {
                renameDraft = ((modifiers & GLFW.GLFW_MOD_CONTROL) != 0)
                        ? ""
                        : renameDraft.substring(0, renameDraft.length() - 1);
                return false;
            }
            if (key == GLFW.GLFW_KEY_SPACE && renameDraft.length() < 22) {
                renameDraft += " ";
                return false;
            }
            String mapped = GLFW.glfwGetKeyName(key, scancode);
            if (mapped != null && mapped.length() == 1 && renameDraft.length() < 22) {
                renameDraft += mapped;
            } else if (key >= GLFW.GLFW_KEY_KP_0 && key <= GLFW.GLFW_KEY_KP_9 && renameDraft.length() < 22) {
                renameDraft += (char) ('0' + (key - GLFW.GLFW_KEY_KP_0));
            }
            return false;
        }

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
                listScroll = 0;
            }
            return false;
        }
        if ((modifiers & GLFW.GLFW_MOD_CONTROL) != 0 && key == GLFW.GLFW_KEY_V) {
            if (client.keyboard != null) {
                String clip = client.keyboard.getClipboard();
                if (clip != null && !clip.isEmpty()) {
                    searchQuery += clip.trim();
                    if (searchQuery.length() > 32) searchQuery = searchQuery.substring(0, 32);
                    listScroll = 0;
                }
            }
            return false;
        }
        if ((modifiers & GLFW.GLFW_MOD_CONTROL) != 0 && key == GLFW.GLFW_KEY_A) {
            searchQuery = "";
            listScroll = 0;
            return false;
        }
        if (key == GLFW.GLFW_KEY_SPACE) {
            if (searchQuery.length() < 32) {
                searchQuery += " ";
                listScroll = 0;
            }
            return false;
        }
        String mapped = GLFW.glfwGetKeyName(key, scancode);
        if (mapped != null && mapped.length() == 1 && searchQuery.length() < 32) {
            searchQuery += mapped;
            listScroll = 0;
        } else if (key >= GLFW.GLFW_KEY_KP_0 && key <= GLFW.GLFW_KEY_KP_9 && searchQuery.length() < 32) {
            searchQuery += (char) ('0' + (key - GLFW.GLFW_KEY_KP_0));
            listScroll = 0;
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
        listScroll = 0;
        renameFocused = false;
        if (client.player != null && client.player.networkHandler != null) {
            client.player.networkHandler.sendChatCommand("pv " + num);
        }
    }
}
