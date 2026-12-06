package com.pokeisland.gts.client;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Cache local du contenu des 5 coffres privés (/pv 1..5) pour permettre
 * la recherche multi-coffres instantanée sans requêter le serveur.
 */
public final class PokeStonksPvCache {

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final Path CACHE_FILE = GtsConfig.getConfigDir().resolve("pv-cache.json");

    public static class CachedItem {
        public String itemId;
        public String name;
        public int count;

        public CachedItem() {}

        public CachedItem(String itemId, String name, int count) {
            this.itemId = itemId;
            this.name = name;
            this.count = count;
        }
    }

    public static class CacheStore {
        public Map<String, List<CachedItem>> vaults = new HashMap<>();
    }

    public record CrossVaultMatch(int vaultNum, String itemName, int count) {}

    private static CacheStore STORE;
    private static final Map<Integer, Integer> LAST_HASH = new HashMap<>();

    private PokeStonksPvCache() {}

    private static CacheStore getStore() {
        if (STORE == null) {
            load();
        }
        return STORE;
    }

    public static void load() {
        try {
            if (Files.exists(CACHE_FILE)) {
                try (Reader r = Files.newBufferedReader(CACHE_FILE, StandardCharsets.UTF_8)) {
                    STORE = GSON.fromJson(r, CacheStore.class);
                }
            }
        } catch (IOException ignored) {
        }
        if (STORE == null) {
            STORE = new CacheStore();
        }
        if (STORE.vaults == null) {
            STORE.vaults = new HashMap<>();
        }
    }

    public static void save() {
        try {
            if (!Files.exists(GtsConfig.getConfigDir())) {
                Files.createDirectories(GtsConfig.getConfigDir());
            }
            try (Writer w = Files.newBufferedWriter(CACHE_FILE, StandardCharsets.UTF_8)) {
                GSON.toJson(STORE, w);
            }
        } catch (IOException ignored) {
        }
    }

    public static void updateVault(int vaultNum, List<CachedItem> items) {
        if (vaultNum < 1 || vaultNum > 5 || items == null) return;
        int h = 1;
        for (CachedItem ci : items) {
            h = 31 * h + (ci.itemId != null ? ci.itemId.hashCode() : 0);
            h = 31 * h + ci.count;
        }
        Integer prevH = LAST_HASH.get(vaultNum);
        if (prevH != null && prevH == h) {
            return;
        }
        LAST_HASH.put(vaultNum, h);
        getStore().vaults.put(String.valueOf(vaultNum), new ArrayList<>(items));
        save();
    }

    public static List<CrossVaultMatch> searchOtherVaults(int currentVault, String normQuery) {
        List<CrossVaultMatch> out = new ArrayList<>();
        if (normQuery == null || normQuery.isBlank()) {
            return out;
        }
        CacheStore store = getStore();
        for (int v = 1; v <= 5; v++) {
            if (v == currentVault) continue;
            List<CachedItem> items = store.vaults.get(String.valueOf(v));
            if (items == null) continue;
            for (CachedItem ci : items) {
                if (ci == null || ci.name == null) continue;
                String nName = normalize(ci.name);
                String nId = ci.itemId != null ? normalize(ci.itemId) : "";
                if (nName.contains(normQuery) || nId.contains(normQuery)) {
                    out.add(new CrossVaultMatch(v, ci.name, ci.count));
                }
            }
        }
        return out;
    }

    private static String normalize(String s) {
        return Normalizer.normalize(s, Normalizer.Form.NFD)
                .replaceAll("\\p{M}", "")
                .toLowerCase(Locale.ROOT);
    }
}
