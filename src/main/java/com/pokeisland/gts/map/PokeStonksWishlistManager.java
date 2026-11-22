package com.pokeisland.gts.map;

import com.pokeisland.gts.client.GtsConfig;
import com.pokeisland.gts.hud.PokeStonksPlayerTracker;
import net.minecraft.item.ItemStack;
import net.minecraft.text.Text;
import net.minecraft.util.Identifier;

import java.lang.reflect.Method;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Gestionnaire persistant de la Wishlist Radar personnalisée (espèces de Pokémon ciblées).
 * Supporte les noms français, anglais et clés Cobblemon (insensible à la casse et aux accents).
 */
public final class PokeStonksWishlistManager {

    public record SpeciesEntry(
            String speciesKey,
            String frenchName,
            String englishName,
            String normKey,
            String normFrench,
            String normEnglish
    ) {}

    public record WishlistDisplayEntry(
            String speciesKey,
            String displayName,
            ItemStack icon
    ) {}

    public record AddResult(
            boolean added,
            String speciesKey,
            String displayName
    ) {}

    private static final int MAX_NORM_CACHE = 512;
    private static final Map<String, String> NORM_CACHE = new HashMap<>();

    private static boolean catalogLoaded = false;
    private static final List<SpeciesEntry> CATALOG = new ArrayList<>();
    private static final Map<String, SpeciesEntry> BY_NORM_KEY = new HashMap<>();
    private static final Map<String, SpeciesEntry> BY_NORM_FRENCH = new HashMap<>();
    private static final Map<String, SpeciesEntry> BY_NORM_ENGLISH = new HashMap<>();

    private static final Set<String> CACHED_NORM_SET = new HashSet<>();
    private static int configVersion = 0;
    private static int syncedVersion = -1;
    private static int syncedListHash = 0;

    private PokeStonksWishlistManager() {}

    public static String normalize(String s) {
        if (s == null || s.isEmpty()) return "";
        String nfd = Normalizer.normalize(s, Normalizer.Form.NFD);
        StringBuilder sb = new StringBuilder(nfd.length());
        for (int i = 0; i < nfd.length(); i++) {
            char c = nfd.charAt(i);
            if (Character.getType(c) == Character.NON_SPACING_MARK) continue;
            char lc = Character.toLowerCase(c);
            if ((lc >= 'a' && lc <= 'z') || (lc >= '0' && lc <= '9')) {
                sb.append(lc);
            }
        }
        return sb.toString();
    }

    private static String normalizeCached(String s) {
        if (s == null || s.isEmpty()) return "";
        String cached = NORM_CACHE.get(s);
        if (cached != null) return cached;
        if (NORM_CACHE.size() >= MAX_NORM_CACHE) {
            NORM_CACHE.clear();
        }
        String norm = normalize(s);
        NORM_CACHE.put(s, norm);
        return norm;
    }

    public static boolean isWishlisted(String speciesKey, String displayName) {
        GtsConfig cfg = GtsConfig.get();
        cfg.ensureLayoutsInitialized();
        List<String> list = cfg.map.wishlistSpecies;
        if (list == null || list.isEmpty()) {
            return false;
        }
        ensureSynced(list);
        if (CACHED_NORM_SET.isEmpty()) {
            return false;
        }
        if (speciesKey != null && !speciesKey.isEmpty()) {
            String nk = normalizeCached(speciesKey);
            if (!nk.isEmpty() && CACHED_NORM_SET.contains(nk)) {
                return true;
            }
        }
        if (displayName != null && !displayName.isEmpty()) {
            String nd = normalizeCached(displayName);
            if (!nd.isEmpty() && CACHED_NORM_SET.contains(nd)) {
                return true;
            }
        }
        return false;
    }

    public static boolean matchesWishlistEntry(String queryName, String speciesKey, String displayName) {
        String nq = normalizeCached(queryName);
        if (nq.isEmpty()) return false;
        if (nq.equals(normalizeCached(speciesKey)) || nq.equals(normalizeCached(displayName))) {
            return true;
        }
        ensureCatalogLoaded();
        SpeciesEntry entry = BY_NORM_KEY.get(normalizeCached(speciesKey));
        if (entry != null) {
            return nq.equals(entry.normKey()) || nq.equals(entry.normFrench()) || nq.equals(entry.normEnglish());
        }
        return false;
    }

    public static SpeciesEntry resolveSpecies(String rawInput) {
        String norm = normalize(rawInput);
        if (norm.isEmpty()) return null;
        ensureCatalogLoaded();

        SpeciesEntry exact = BY_NORM_KEY.get(norm);
        if (exact == null) exact = BY_NORM_FRENCH.get(norm);
        if (exact == null) exact = BY_NORM_ENGLISH.get(norm);
        if (exact != null) return exact;

        SpeciesEntry bestPrefix = null;
        for (SpeciesEntry e : CATALOG) {
            if (e.normFrench().startsWith(norm) || e.normEnglish().startsWith(norm) || e.normKey().startsWith(norm)) {
                if (bestPrefix == null || e.frenchName().length() < bestPrefix.frenchName().length()) {
                    bestPrefix = e;
                }
            }
        }
        return bestPrefix;
    }

    public static List<SpeciesEntry> searchSuggestions(String query, int limit) {
        String norm = normalize(query);
        if (norm.isEmpty() || limit <= 0) {
            return List.of();
        }
        ensureCatalogLoaded();
        if (CATALOG.isEmpty()) {
            return List.of();
        }

        GtsConfig cfg = GtsConfig.get();
        cfg.ensureLayoutsInitialized();
        ensureSynced(cfg.map.wishlistSpecies);

        List<SpeciesEntry> prefixMatches = new ArrayList<>();
        List<SpeciesEntry> substringMatches = new ArrayList<>();

        for (SpeciesEntry e : CATALOG) {
            if (CACHED_NORM_SET.contains(e.normKey())) {
                continue;
            }
            if (e.normFrench().startsWith(norm) || e.normEnglish().startsWith(norm) || e.normKey().startsWith(norm)) {
                prefixMatches.add(e);
            } else if (e.normFrench().contains(norm) || e.normEnglish().contains(norm) || e.normKey().contains(norm)) {
                substringMatches.add(e);
            }
        }

        Comparator<SpeciesEntry> alpha = Comparator.comparing(SpeciesEntry::frenchName, String.CASE_INSENSITIVE_ORDER);
        prefixMatches.sort(alpha);
        substringMatches.sort(alpha);

        List<SpeciesEntry> out = new ArrayList<>(Math.min(limit, prefixMatches.size() + substringMatches.size()));
        for (SpeciesEntry e : prefixMatches) {
            out.add(e);
            if (out.size() >= limit) return out;
        }
        for (SpeciesEntry e : substringMatches) {
            out.add(e);
            if (out.size() >= limit) return out;
        }
        return out;
    }

    public static AddResult add(String rawInput) {
        if (rawInput == null || rawInput.isBlank()) {
            return new AddResult(false, "", "");
        }
        SpeciesEntry entry = resolveSpecies(rawInput);
        String key = entry != null ? entry.speciesKey() : normalize(rawInput);
        if (key.isEmpty()) {
            return new AddResult(false, "", "");
        }
        String displayName = entry != null ? entry.frenchName() : PokeStonksPlayerTracker.resolveSpeciesName(key);

        GtsConfig cfg = GtsConfig.get();
        cfg.ensureLayoutsInitialized();
        List<String> list = cfg.map.wishlistSpecies;
        String normKey = normalize(key);
        for (String existing : list) {
            if (normKey.equals(normalize(existing))) {
                return new AddResult(false, key, displayName);
            }
        }

        list.add(key);
        configVersion++;
        GtsConfig.save();
        return new AddResult(true, key, displayName);
    }

    public static boolean remove(String rawInput) {
        String norm = normalize(rawInput);
        if (norm.isEmpty()) return false;

        SpeciesEntry resolved = resolveSpecies(rawInput);
        String resolvedNormKey = resolved != null ? resolved.normKey() : "";

        GtsConfig cfg = GtsConfig.get();
        cfg.ensureLayoutsInitialized();
        boolean removed = false;
        Iterator<String> it = cfg.map.wishlistSpecies.iterator();
        while (it.hasNext()) {
            String cur = it.next();
            String nc = normalize(cur);
            if (nc.equals(norm) || (!resolvedNormKey.isEmpty() && nc.equals(resolvedNormKey))) {
                it.remove();
                removed = true;
            }
        }
        if (removed) {
            configVersion++;
            GtsConfig.save();
        }
        return removed;
    }

    public static void clear() {
        GtsConfig cfg = GtsConfig.get();
        cfg.ensureLayoutsInitialized();
        if (!cfg.map.wishlistSpecies.isEmpty()) {
            cfg.map.wishlistSpecies.clear();
            configVersion++;
            GtsConfig.save();
        }
    }

    public static int count() {
        GtsConfig cfg = GtsConfig.get();
        cfg.ensureLayoutsInitialized();
        return cfg.map.wishlistSpecies.size();
    }

    public static List<WishlistDisplayEntry> getDisplayEntries() {
        GtsConfig cfg = GtsConfig.get();
        cfg.ensureLayoutsInitialized();
        List<String> list = cfg.map.wishlistSpecies;
        List<WishlistDisplayEntry> out = new ArrayList<>(list.size());
        for (String key : list) {
            if (key == null || key.isBlank()) continue;
            String cleanKey = key.trim().toLowerCase(Locale.ROOT);
            String name = PokeStonksPlayerTracker.resolveSpeciesName(cleanKey);
            ItemStack icon = PokeStonksPlayerTracker.resolveSpeciesIcon(cleanKey);
            out.add(new WishlistDisplayEntry(cleanKey, name, icon));
        }
        return out;
    }

    private static void ensureSynced(List<String> list) {
        int listHash = list.hashCode();
        if (syncedVersion == configVersion && syncedListHash == listHash && catalogLoaded) {
            return;
        }
        ensureCatalogLoaded();
        CACHED_NORM_SET.clear();
        for (String raw : list) {
            if (raw == null || raw.isBlank()) continue;
            String norm = normalize(raw);
            if (!norm.isEmpty()) {
                CACHED_NORM_SET.add(norm);
            }
            SpeciesEntry entry = BY_NORM_KEY.get(norm);
            if (entry == null) entry = BY_NORM_FRENCH.get(norm);
            if (entry == null) entry = BY_NORM_ENGLISH.get(norm);
            if (entry != null) {
                if (!entry.normKey().isEmpty()) CACHED_NORM_SET.add(entry.normKey());
                if (!entry.normFrench().isEmpty()) CACHED_NORM_SET.add(entry.normFrench());
                if (!entry.normEnglish().isEmpty()) CACHED_NORM_SET.add(entry.normEnglish());
            }
        }
        syncedVersion = configVersion;
        syncedListHash = listHash;
    }

    private static void ensureCatalogLoaded() {
        if (catalogLoaded) return;
        try {
            Class<?> psClass = Class.forName("com.cobblemon.mod.common.api.pokemon.PokemonSpecies");
            Object psInst = psClass.getField("INSTANCE").get(null);
            Method getImplMethod = psClass.getMethod("getImplemented");
            Object implObj = getImplMethod.invoke(psInst);
            if (!(implObj instanceof Collection<?> speciesCol) || speciesCol.isEmpty()) {
                Method getAllMethod = psClass.getMethod("getSpecies");
                implObj = getAllMethod.invoke(psInst);
            }
            if (!(implObj instanceof Collection<?> speciesCol) || speciesCol.isEmpty()) {
                return;
            }

            Class<?> speciesClass = Class.forName("com.cobblemon.mod.common.pokemon.Species");
            Method getIdMethod = speciesClass.getMethod("getResourceIdentifier");
            Method getNameMethod = speciesClass.getMethod("getName");
            Method getTranslatedMethod = speciesClass.getMethod("getTranslatedName");

            CATALOG.clear();
            BY_NORM_KEY.clear();
            BY_NORM_FRENCH.clear();
            BY_NORM_ENGLISH.clear();

            for (Object sp : speciesCol) {
                if (sp == null) continue;
                Object idObj = getIdMethod.invoke(sp);
                if (!(idObj instanceof Identifier resId)) continue;

                String speciesKey = resId.getPath().toLowerCase(Locale.ROOT);
                Object enObj = getNameMethod.invoke(sp);
                String englishName = enObj != null ? enObj.toString().trim() : speciesKey;
                String frenchName = englishName;
                Object trObj = getTranslatedMethod.invoke(sp);
                if (trObj instanceof Text txt) {
                    String str = txt.getString();
                    if (str != null && !str.isBlank()) {
                        frenchName = str.trim();
                    }
                }

                String normKey = normalize(speciesKey);
                String normFrench = normalize(frenchName);
                String normEnglish = normalize(englishName);
                SpeciesEntry entry = new SpeciesEntry(speciesKey, frenchName, englishName, normKey, normFrench, normEnglish);
                CATALOG.add(entry);

                if (!normKey.isEmpty()) BY_NORM_KEY.putIfAbsent(normKey, entry);
                if (!normFrench.isEmpty()) BY_NORM_FRENCH.putIfAbsent(normFrench, entry);
                if (!normEnglish.isEmpty()) BY_NORM_ENGLISH.putIfAbsent(normEnglish, entry);
            }

            if (!CATALOG.isEmpty()) {
                catalogLoaded = true;
            }
        } catch (Throwable ignored) {
        }
    }
}
