package com.pokeisland.gts.hud;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.pokeisland.gts.client.GtsConfig;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.screen.ingame.GenericContainerScreen;
import net.minecraft.item.ItemStack;

import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Gestionnaire persistant des Warps PokéStonks :
 * - Capture automatiquement les warps utilisés (/warp <nom>) et les listes (/warps) du chat
 * - Permet d'ajouter, catégoriser, filtrer et mettre en favori (★) ses warps
 * - Sauvegarde locale dans config/gts-chart-tracker/warps.json
 */
public final class PokeStonksWarpManager {

    public static final String[] CATEGORIES = {"Tout", "Favoris", "Villes", "Zones", "Shops", "Autre"};
    public static final String[] ASSIGNABLE_CATEGORIES = {"Autre", "Villes", "Zones", "Shops"};

    public static final class WarpEntry {
        public String name;
        public String category = "Autre";
        public boolean favorite = false;
        public int useCount = 0;
        public long lastUsedMs = 0L;

        public WarpEntry() {}

        public WarpEntry(String name, String category, boolean favorite) {
            this.name = name;
            this.category = category == null ? "Autre" : category;
            this.favorite = favorite;
        }
    }

    private static final class WarpStore {
        List<WarpEntry> warps = new ArrayList<>();
    }

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final Path WARPS_FILE = GtsConfig.getConfigDir().resolve("warps.json");
    private static final Map<String, WarpEntry> WARPS = new LinkedHashMap<>();
    private static boolean loaded = false;

    private static final Pattern WARP_LIST_LINE = Pattern.compile(
            "(?i)^(?:.*?»\\s*)?(?:warps?(?:\\s+disponibles?)?|liste\\s+des\\s+warps?)\\s*:\\s*(.+)$");
    private static final Pattern WARP_TOKEN = Pattern.compile("^[A-Za-z0-9_\\-]{1,32}$");

    private PokeStonksWarpManager() {}

    public static synchronized List<WarpEntry> getFilteredWarps(String categoryFilter, String searchQuery) {
        ensureLoaded();
        String normQ = normalize(searchQuery);
        List<WarpEntry> out = new ArrayList<>();
        for (WarpEntry w : WARPS.values()) {
            if (w == null || w.name == null || w.name.isBlank()) continue;
            if ("Favoris".equals(categoryFilter) && !w.favorite) continue;
            if (categoryFilter != null && !"Tout".equals(categoryFilter) && !"Favoris".equals(categoryFilter)) {
                if (!categoryFilter.equalsIgnoreCase(w.category)) continue;
            }
            if (!normQ.isEmpty()) {
                if (!normalize(w.name).contains(normQ) && !normalize(w.category).contains(normQ)) continue;
            }
            out.add(w);
        }
        out.sort(Comparator
                .comparing((WarpEntry w) -> !w.favorite)
                .thenComparing(Comparator.comparingInt((WarpEntry w) -> w.useCount).reversed())
                .thenComparing(w -> w.name.toLowerCase(Locale.ROOT)));
        return out;
    }

    public static synchronized void registerDiscoveredWarps(Collection<String> names) {
        if (names == null || names.isEmpty()) return;
        ensureLoaded();
        boolean changed = false;
        for (String raw : names) {
            if (raw == null) continue;
            String w = raw.trim();
            if (w.isEmpty() || !WARP_TOKEN.matcher(w).matches()) continue;
            // Ignore les mots génériques de commande
            String low = w.toLowerCase(Locale.ROOT);
            if (low.equals("list") || low.equals("help") || low.equals("set") || low.equals("del") || low.equals("delete")) {
                continue;
            }
            if (!WARPS.containsKey(low)) {
                WARPS.put(low, new WarpEntry(w, guessCategory(w), false));
                changed = true;
            }
        }
        if (changed) {
            save();
        }
    }

    public static synchronized void inspectWarpChestIfApplicable(GenericContainerScreen screen) {
        if (screen == null || screen.getTitle() == null) return;
        String title = screen.getTitle().getString().toLowerCase(Locale.ROOT);
        if (!title.contains("warp")) return;
        ensureLoaded();
        boolean changed = false;
        int containerSlots = screen.getScreenHandler().getRows() * 9;
        for (int i = 0; i < Math.min(containerSlots, screen.getScreenHandler().slots.size()); i++) {
            ItemStack stack = screen.getScreenHandler().slots.get(i).getStack();
            if (stack == null || stack.isEmpty()) continue;
            String itemName = stack.getName().getString().replaceAll("(?i)[§&][0-9A-FK-OR]", "").trim();
            if (itemName.isEmpty()) continue;
            String candidate = itemName.replaceAll("^[/✦★☆•\\s]+", "").split("\\s+")[0].trim();
            if (WARP_TOKEN.matcher(candidate).matches()) {
                String low = candidate.toLowerCase(Locale.ROOT);
                if (!low.equals("retour") && !low.equals("fermer") && !low.equals("page") && !WARPS.containsKey(low)) {
                    WARPS.put(low, new WarpEntry(candidate, guessCategory(candidate), false));
                    changed = true;
                }
            }
        }
        if (changed) {
            save();
        }
    }

    public static synchronized void addOrUpdateWarp(String name, String category) {
        ensureLoaded();
        if (name == null || name.isBlank()) return;
        String cleanName = name.trim();
        String key = cleanName.toLowerCase(Locale.ROOT);
        WarpEntry existing = WARPS.get(key);
        if (existing != null) {
            if (category != null && !category.isBlank()) {
                existing.category = category;
            }
        } else {
            WARPS.put(key, new WarpEntry(cleanName, normalizeCategory(category), false));
        }
        save();
    }

    public static synchronized void toggleFavorite(String name) {
        ensureLoaded();
        if (name == null) return;
        WarpEntry entry = WARPS.get(name.trim().toLowerCase(Locale.ROOT));
        if (entry != null) {
            entry.favorite = !entry.favorite;
            save();
        }
    }

    public static synchronized void cycleCategory(String name) {
        ensureLoaded();
        if (name == null) return;
        WarpEntry entry = WARPS.get(name.trim().toLowerCase(Locale.ROOT));
        if (entry != null) {
            int idx = 0;
            for (int i = 0; i < ASSIGNABLE_CATEGORIES.length; i++) {
                if (ASSIGNABLE_CATEGORIES[i].equalsIgnoreCase(entry.category)) {
                    idx = (i + 1) % ASSIGNABLE_CATEGORIES.length;
                    break;
                }
            }
            entry.category = ASSIGNABLE_CATEGORIES[idx];
            save();
        }
    }

    public static synchronized void removeWarp(String name) {
        ensureLoaded();
        if (name == null) return;
        if (WARPS.remove(name.trim().toLowerCase(Locale.ROOT)) != null) {
            save();
        }
    }

    public static synchronized void teleportTo(MinecraftClient client, String name) {
        ensureLoaded();
        if (client == null || client.player == null || client.player.networkHandler == null) return;
        if (name == null || name.isBlank()) return;
        String cleanName = name.trim();
        WarpEntry entry = WARPS.computeIfAbsent(cleanName.toLowerCase(Locale.ROOT),
                k -> new WarpEntry(cleanName, guessCategory(cleanName), false));
        entry.useCount++;
        entry.lastUsedMs = System.currentTimeMillis();
        save();
        client.player.networkHandler.sendChatCommand("is warp " + cleanName);
    }

    public static void requestServerWarpList(MinecraftClient client) {
        if (client != null && client.player != null && client.player.networkHandler != null) {
            client.player.networkHandler.sendChatCommand("is warps");
        }
    }

    public static synchronized void onOutgoingCommand(String command) {
        if (command == null || command.isBlank()) return;
        String trimmed = command.startsWith("/") ? command.substring(1).trim() : command.trim();
        String[] parts = trimmed.split("\\s+");
        String target = null;
        if (parts.length >= 3 && parts[0].equalsIgnoreCase("is") && parts[1].equalsIgnoreCase("warp")) {
            target = parts[2].trim();
        } else if (parts.length >= 2 && parts[0].equalsIgnoreCase("warp")) {
            target = parts[1].trim();
        }
        if (target != null && WARP_TOKEN.matcher(target).matches()) {
            ensureLoaded();
            final String warpName = target;
            String key = warpName.toLowerCase(Locale.ROOT);
            WarpEntry entry = WARPS.computeIfAbsent(key,
                    k -> new WarpEntry(warpName, guessCategory(warpName), false));
            entry.useCount++;
            entry.lastUsedMs = System.currentTimeMillis();
            save();
        }
    }

    public static synchronized void onSystemMessage(String rawText) {
        if (rawText == null || rawText.isBlank()) return;
        String clean = rawText.replaceAll("(?i)[§&][0-9A-FK-OR]", "").trim();
        Matcher m = WARP_LIST_LINE.matcher(clean);
        if (!m.matches()) return;

        ensureLoaded();
        String listPart = m.group(1);
        String[] tokens = listPart.split("[,;|/]+");
        boolean changed = false;
        for (String tok : tokens) {
            String w = tok.trim();
            if (w.isEmpty() || !WARP_TOKEN.matcher(w).matches()) continue;
            String key = w.toLowerCase(Locale.ROOT);
            if (!WARPS.containsKey(key)) {
                WARPS.put(key, new WarpEntry(w, guessCategory(w), false));
                changed = true;
            }
        }
        if (changed) {
            save();
        }
    }

    private static String guessCategory(String name) {
        String low = name.toLowerCase(Locale.ROOT);
        if (low.contains("shop") || low.contains("mart") || low.contains("gts") || low.contains("boutique")) {
            return "Shops";
        }
        if (low.contains("spawn") || low.contains("ville") || low.contains("city") || low.contains("hub") || low.contains("centre")) {
            return "Villes";
        }
        if (low.contains("safari") || low.contains("mine") || low.contains("ev") || low.contains("xp")
                || low.contains("end") || low.contains("nether") || low.contains("zone") || low.contains("ile")) {
            return "Zones";
        }
        return "Autre";
    }

    private static String normalizeCategory(String cat) {
        if (cat == null) return "Autre";
        for (String c : ASSIGNABLE_CATEGORIES) {
            if (c.equalsIgnoreCase(cat.trim())) return c;
        }
        return "Autre";
    }

    private static String normalize(String input) {
        if (input == null) return "";
        return Normalizer.normalize(input, Normalizer.Form.NFD)
                .replaceAll("\\p{M}+", "")
                .toLowerCase(Locale.ROOT)
                .trim();
    }

    private static void ensureLoaded() {
        if (loaded) return;
        loaded = true;
        if (!Files.exists(WARPS_FILE)) return;
        try (Reader reader = Files.newBufferedReader(WARPS_FILE, StandardCharsets.UTF_8)) {
            WarpStore store = GSON.fromJson(reader, WarpStore.class);
            if (store != null && store.warps != null) {
                WARPS.clear();
                for (WarpEntry w : store.warps) {
                    if (w != null && w.name != null && !w.name.isBlank()) {
                        w.category = normalizeCategory(w.category);
                        WARPS.put(w.name.trim().toLowerCase(Locale.ROOT), w);
                    }
                }
            }
        } catch (Throwable ignored) {
        }
    }

    private static void save() {
        try {
            Files.createDirectories(WARPS_FILE.getParent());
            WarpStore store = new WarpStore();
            store.warps.addAll(WARPS.values());
            try (Writer writer = Files.newBufferedWriter(WARPS_FILE, StandardCharsets.UTF_8)) {
                GSON.toJson(store, writer);
            }
        } catch (Throwable ignored) {
        }
    }
}
