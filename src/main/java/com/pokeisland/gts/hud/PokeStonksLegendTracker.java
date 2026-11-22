package com.pokeisland.gts.hud;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.reflect.TypeToken;
import com.pokeisland.gts.client.GtsConfig;
import com.pokeisland.gts.client.GtsTrackerClient;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayNetworkHandler;
import net.minecraft.text.Text;
import net.minecraft.util.Language;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.lang.reflect.Type;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Tracker exact du timer horaire de spawn des Légendaires et de la liste des Légendaires par biome,
 * basé à 100% sur LegendTracker & LegendCache de PokeHUD (fr.geeko.pokehud).
 *
 * - Compatible avec config/pokehud.properties (legends.checkAnchor) et config/pokehud-legendaires.json
 * - Synchronise automatiquement le prochain check et les probabilités du biome via /legendaire
 * - Intercepte et masque les lignes de réponse automatique dans le chat (fenêtre de 6s)
 */
public final class PokeStonksLegendTracker {

    private static final String COMMAND = "legendaire";
    private static final long CAPTURE_TIMEOUT_MS = 1500L;
    private static final long AUTO_REPLY_WINDOW_MS = 6000L;
    private static final long AUTO_MIN_INTERVAL_MS = 30000L;
    private static final long NO_ANSWER_MS = 10000L;
    private static final long MANUAL_MIN_INTERVAL_MS = 15000L;
    private static final long BIOME_SETTLE_MS = 4000L;
    private static final long JOIN_DELAY_MS = 8000L;
    private static final long HOUR_MS = 3600000L;
    private static final long CHECK_GRACE_MS = 5000L;
    private static final long CACHE_MAX_AGE_MS = 86400000L; // 24h

    private static final Pattern FORMAT_CODES = Pattern.compile("(?i)[§&].");
    private static final Pattern COOLDOWN = Pattern.compile("patiente encore\\s*(?:(\\d+)\\s*m\\D*)?(\\d+)\\s*s");
    private static final Pattern ENTRY_PATTERN = Pattern.compile("^[-•*]\\s*(.+?)\\s*:\\s*(\\d+(?:[.,]\\d+)?)\\s*%$");
    private static final Pattern GLOBAL_PATTERN = Pattern.compile("(\\d+)\\s+joueurs?.*?(\\d+(?:[.,]\\d+)?)\\s*%");
    private static final Pattern NEXT_PATTERN = Pattern.compile("prochain check dans\\s*:\\s*(?:(\\d+)\\s*h\\s*)?(?:(\\d+)\\s*m\\s*)?(\\d+)\\s*s");

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final Path POKEHUD_LEGENDS_FILE = FabricLoader.getInstance().getConfigDir().resolve("pokehud-legendaires.json");
    private static final Path POKEHUD_PROPS_FILE = FabricLoader.getInstance().getConfigDir().resolve("pokehud.properties");

    private static Map<String, BiomeCacheEntry> biomeCache = new LinkedHashMap<>();

    private static int players = -1;
    private static float globalChance = -1.0f;
    private static boolean onCommandServer = false;
    private static String currentBiome = null;
    private static long biomeSince = 0L;

    private static boolean capturing = false;
    private static long captureStart = 0L;
    private static String capBiome = null;
    private static boolean capFallback = false;
    private static final List<LegendEntry> capEntries = new ArrayList<>();
    private static int capPlayers = -1;
    private static float capGlobal = -1.0f;
    private static long capNext = -1L;

    private static long lastAutoSend = -1L;
    private static long lastRequest = -1L;
    private static long lastAnswer = -1L;
    private static long joinedAt = -1L;
    private static String pendingBiome = null;
    private static final Set<String> asked = new HashSet<>();
    private static int unanswered = 0;
    private static long serverCooldownUntil = -1L;
    private static boolean syncedAnchorThisSession = false;

    public record LegendEntry(String name, float percent) {}

    public static class BiomeCacheEntry {
        public boolean fallback;
        public long updated;
        public List<LegendEntry> entries = new ArrayList<>();
    }

    private PokeStonksLegendTracker() {}

    public static void init() {
        loadBiomeCache();
        loadLegacyPokeHudAnchor();
    }

    private static void loadLegacyPokeHudAnchor() {
        GtsConfig cfg = GtsConfig.get();
        if (Files.exists(POKEHUD_PROPS_FILE)) {
            try (BufferedReader reader = Files.newBufferedReader(POKEHUD_PROPS_FILE, StandardCharsets.UTF_8)) {
                Properties props = new Properties();
                props.load(reader);
                String anchorStr = props.getProperty("legends.checkAnchor");
                if (anchorStr != null && !anchorStr.isBlank()) {
                    long parsed = Long.parseLong(anchorStr.trim());
                    if (parsed > cfg.legendCheckAnchor) {
                        cfg.legendCheckAnchor = parsed;
                        GtsConfig.save();
                        GtsTrackerClient.LOGGER.info("[PokéStonks] Ancre du timer légendaire importée depuis pokehud.properties : {}", parsed);
                    }
                }
            } catch (Exception ignored) {
            }
        }
    }

    private static void loadBiomeCache() {
        if (!Files.exists(POKEHUD_LEGENDS_FILE)) {
            return;
        }
        try (BufferedReader reader = Files.newBufferedReader(POKEHUD_LEGENDS_FILE, StandardCharsets.UTF_8)) {
            Type type = new TypeToken<LinkedHashMap<String, BiomeCacheEntry>>() {}.getType();
            Map<String, BiomeCacheEntry> loaded = GSON.fromJson(reader, type);
            if (loaded != null) {
                biomeCache = loaded;
            }
        } catch (Exception e) {
            biomeCache = new LinkedHashMap<>();
        }
    }

    private static void saveBiomeCache() {
        try (BufferedWriter writer = Files.newBufferedWriter(POKEHUD_LEGENDS_FILE, StandardCharsets.UTF_8)) {
            GSON.toJson(biomeCache, writer);
        } catch (Exception ignored) {
        }
    }

    public static void putBiomeCache(String biome, boolean fallback, List<LegendEntry> entries) {
        if (biome == null || biome.isBlank() || entries == null || entries.isEmpty()) {
            return;
        }
        BiomeCacheEntry b = new BiomeCacheEntry();
        b.fallback = fallback;
        b.updated = System.currentTimeMillis();
        b.entries = new ArrayList<>(entries);
        biomeCache.put(biome, b);
        saveBiomeCache();
    }

    public static BiomeCacheEntry getBiomeCache(String biome) {
        if (biome == null) return null;
        return biomeCache.get(biome);
    }

    public static boolean isFresh(String biome) {
        BiomeCacheEntry b = getBiomeCache(biome);
        return b != null && b.entries != null && !b.entries.isEmpty()
                && (System.currentTimeMillis() - b.updated) < CACHE_MAX_AGE_MS;
    }

    public static void reset() {
        capturing = false;
        lastAutoSend = -1L;
        lastRequest = -1L;
        pendingBiome = null;
        currentBiome = null;
        onCommandServer = false;
        asked.clear();
        unanswered = 0;
        syncedAnchorThisSession = false;
        joinedAt = System.currentTimeMillis();
    }

    public static boolean requestNow() {
        long now = System.currentTimeMillis();
        if (lastRequest > 0L && now - lastRequest < MANUAL_MIN_INTERVAL_MS) {
            return false;
        }
        if (now < serverCooldownUntil) {
            return false;
        }
        unanswered = 0;
        send(now);
        return true;
    }

    public static void tick(MinecraftClient client) {
        long now = System.currentTimeMillis();
        if (capturing && now - captureStart > CAPTURE_TIMEOUT_MS) {
            commit(now);
        }

        if (client.player == null || client.world == null || client.getNetworkHandler() == null) {
            onCommandServer = false;
            return;
        }

        onCommandServer = serverHasCommand(client.getNetworkHandler());

        String biomeId = client.world.getBiome(client.player.getBlockPos())
                .getKey()
                .map(k -> k.getValue().toString())
                .orElse(null);

        if (biomeId == null) {
            return;
        }

        if (!biomeId.equals(currentBiome)) {
            currentBiome = biomeId;
            biomeSince = now;
        }

        if (!onCommandServer) {
            return;
        }

        if (pendingBiome != null && lastAutoSend > 0L && now - lastAutoSend > NO_ANSWER_MS) {
            asked.remove(pendingBiome);
            pendingBiome = null;
        }

        GtsConfig cfg = GtsConfig.get();
        cfg.ensureLayoutsInitialized();
        if (!cfg.timerLayout.enabled && !cfg.legendsLayout.enabled && !cfg.bigTimerLayout.enabled) {
            return;
        }

        boolean needBiomeSync = !isFresh(biomeId) && !asked.contains(biomeId);
        boolean needTimerSync = !syncedAnchorThisSession;
        if (!needBiomeSync && !needTimerSync) {
            return;
        }

        if (now - joinedAt < JOIN_DELAY_MS || now - biomeSince < BIOME_SETTLE_MS) {
            return;
        }
        if (lastRequest > 0L && now - lastRequest < AUTO_MIN_INTERVAL_MS) {
            return;
        }
        if (now < serverCooldownUntil || unanswered >= 2) {
            return;
        }

        asked.add(biomeId);
        syncedAnchorThisSession = true;
        send(now);
    }

    private static void send(long now) {
        MinecraftClient client = MinecraftClient.getInstance();
        ClientPlayNetworkHandler handler = client.getNetworkHandler();
        if (handler == null || client.player == null || !serverHasCommand(handler)) {
            return;
        }
        if (lastAutoSend > 0L && lastAnswer < lastAutoSend) {
            unanswered++;
        }
        handler.sendChatCommand(COMMAND);
        pendingBiome = currentBiome;
        lastAutoSend = now;
        lastRequest = now;
    }

    private static boolean serverHasCommand(ClientPlayNetworkHandler handler) {
        try {
            return handler.getCommandDispatcher().getRoot().getChild(COMMAND) != null;
        } catch (Exception e) {
            return false;
        }
    }

    /**
     * Intercepte les messages système du serveur pour parser la réponse de /legendaire.
     * @return false si le message doit être masqué du chat (réponse à une requête automatique), true sinon.
     */
    public static boolean onSystemMessage(Text message) {
        long now = System.currentTimeMillis();
        String clean = FORMAT_CODES.matcher(message.getString()).replaceAll("").trim();
        String norm = normalize(clean);

        Matcher cooldownMatcher = COOLDOWN.matcher(norm);
        if (cooldownMatcher.find() && norm.contains("leg")) {
            long mins = cooldownMatcher.group(1) != null ? Long.parseLong(cooldownMatcher.group(1)) * 60L : 0L;
            long secs = Long.parseLong(cooldownMatcher.group(2));
            serverCooldownUntil = now + (mins + secs + 2L) * 1000L;
            boolean shouldHide = hide(now);
            if (pendingBiome != null) {
                asked.remove(pendingBiome);
            }
            pendingBiome = null;
            lastAnswer = now;
            unanswered = 0;
            if (shouldHide) {
                lastAutoSend = -1L;
            }
            return !shouldHide;
        }

        if (norm.startsWith("biome actuel")) {
            if (capturing) {
                commit(now);
            }
            capturing = true;
            captureStart = now;
            String after = afterColon(clean);
            capFallback = after.contains("(repli)");
            capBiome = after.split(" +")[0];
            capEntries.clear();
            capPlayers = -1;
            capGlobal = -1.0f;
            capNext = -1L;
            return !hide(now);
        }

        if (!capturing) {
            return true;
        }

        if (now - captureStart > CAPTURE_TIMEOUT_MS) {
            commit(now);
            return true;
        }

        if (!norm.isEmpty() && !norm.startsWith("chance globale")) {
            if (norm.startsWith("legendaires possibles")) {
                capFallback |= norm.contains("repli");
            } else {
                Matcher entryMatcher = ENTRY_PATTERN.matcher(clean);
                if (entryMatcher.matches()) {
                    capEntries.add(new LegendEntry(entryMatcher.group(1).trim(), parseFloat(entryMatcher.group(2))));
                } else {
                    Matcher nextMatcher = NEXT_PATTERN.matcher(norm);
                    if (nextMatcher.find()) {
                        int h = nextMatcher.group(1) != null ? Integer.parseInt(nextMatcher.group(1)) : 0;
                        int m = nextMatcher.group(2) != null ? Integer.parseInt(nextMatcher.group(2)) : 0;
                        int s = Integer.parseInt(nextMatcher.group(3));
                        long totalSecs = h * 3600L + m * 60L + s;
                        capNext = now + totalSecs * 1000L;
                        boolean shouldHide = hide(now);
                        commit(now);
                        return !shouldHide;
                    }
                    Matcher globalMatcher = GLOBAL_PATTERN.matcher(norm);
                    if (globalMatcher.find()) {
                        capPlayers = Integer.parseInt(globalMatcher.group(1));
                        capGlobal = parseFloat(globalMatcher.group(2));
                    } else if (clean.contains("•") || clean.contains("▪")) {
                        return true;
                    }
                }
            }
        }

        return !hide(now);
    }

    private static boolean hide(long now) {
        return lastAutoSend > 0L && (now - lastAutoSend) < AUTO_REPLY_WINDOW_MS;
    }

    private static void commit(long now) {
        capturing = false;
        putBiomeCache(capBiome, capFallback, capEntries);
        if (pendingBiome != null && !pendingBiome.equals(capBiome)) {
            putBiomeCache(pendingBiome, capFallback, capEntries);
        }
        pendingBiome = null;
        if (capPlayers >= 0) {
            players = capPlayers;
        }
        if (capGlobal >= 0.0f) {
            globalChance = capGlobal;
        }
        if (capNext > 0L) {
            learnCheck(capNext);
        }
        lastAnswer = now;
        unanswered = 0;
        if (hide(now)) {
            lastAutoSend = -1L;
        }
    }

    private static void learnCheck(long nextTimestamp) {
        GtsConfig cfg = GtsConfig.get();
        long prev = cfg.legendCheckAnchor;
        long diff = prev > 0L
                ? Math.floorMod(nextTimestamp - prev + 1800000L, HOUR_MS) - 1800000L
                : Long.MAX_VALUE;
        cfg.legendCheckAnchor = nextTimestamp;
        if (Math.abs(diff) > 2000L) {
            GtsConfig.save();
            saveLegacyPokeHudAnchor(nextTimestamp);
        }
    }

    private static void saveLegacyPokeHudAnchor(long nextTimestamp) {
        if (!Files.exists(POKEHUD_PROPS_FILE)) {
            return;
        }
        try {
            Properties props = new Properties();
            try (BufferedReader reader = Files.newBufferedReader(POKEHUD_PROPS_FILE, StandardCharsets.UTF_8)) {
                props.load(reader);
            }
            props.setProperty("legends.checkAnchor", String.valueOf(nextTimestamp));
            try (BufferedWriter writer = Files.newBufferedWriter(POKEHUD_PROPS_FILE, StandardCharsets.UTF_8)) {
                props.store(writer, "PokeIsland HUD - synced by PokeStonks");
            }
        } catch (Exception ignored) {
        }
    }

    private static long anchor() {
        long a = GtsConfig.get().legendCheckAnchor;
        return a > 0L ? a : 0L;
    }

    private static long lastPassedCheck(long now) {
        long a = anchor();
        return now - Math.floorMod(now - a, HOUR_MS);
    }

    public static long nextCheckAt() {
        long now = System.currentTimeMillis();
        long last = lastPassedCheck(now);
        return (now - last < CHECK_GRACE_MS) ? last : (last + HOUR_MS);
    }

    public static boolean checkEstimated() {
        return GtsConfig.get().legendCheckAnchor <= 0L;
    }

    public static long secondsLeft() {
        return Math.max(0L, (long) Math.ceil((nextCheckAt() - System.currentTimeMillis()) / 1000.0));
    }

    public static long msLeft() {
        return nextCheckAt() - System.currentTimeMillis();
    }

    public static String formatCountdown(long totalSeconds) {
        long s = Math.max(0L, totalSeconds);
        long h = s / 3600L;
        long m = (s % 3600L) / 60L;
        long sec = s % 60L;
        if (h > 0L) {
            return String.format("%dh %02dm", h, m);
        }
        return String.format("%dm %02ds", m, sec);
    }

    public static boolean hasBiomeData() {
        return currentBiome != null && getBiomeCache(currentBiome) != null
                && getBiomeCache(currentBiome).entries != null
                && !getBiomeCache(currentBiome).entries.isEmpty();
    }

    public static String currentBiome() {
        return currentBiome;
    }

    public static String formattedBiomeName() {
        return biomeName(currentBiome) + (fallbackPool() ? " (repli)" : "");
    }

    public static boolean fallbackPool() {
        BiomeCacheEntry b = getBiomeCache(currentBiome);
        return b != null && b.fallback;
    }

    public static List<LegendEntry> entries() {
        BiomeCacheEntry b = getBiomeCache(currentBiome);
        return (b == null || b.entries == null) ? Collections.emptyList() : b.entries;
    }

    public static int players() {
        return players;
    }

    public static float globalChance() {
        return globalChance;
    }

    public static String formatPercent(float pct) {
        if ((double) pct == Math.floor(pct)) {
            return ((int) pct) + "%";
        }
        return String.format(Locale.ROOT, "%.1f%%", pct);
    }

    public static String biomeName(String biomeId) {
        if (biomeId == null || biomeId.isEmpty()) {
            return "?";
        }
        int colon = biomeId.indexOf(':');
        String namespace = colon < 0 ? "minecraft" : biomeId.substring(0, colon);
        String path = colon < 0 ? biomeId : biomeId.substring(colon + 1);
        String translationKey = "biome." + namespace + "." + path.replace('/', '.');
        Language lang = Language.getInstance();
        if (lang != null && lang.hasTranslation(translationKey)) {
            return lang.get(translationKey);
        }
        String clean = path.replace('_', ' ');
        if (clean.isEmpty()) {
            return biomeId;
        }
        return Character.toUpperCase(clean.charAt(0)) + clean.substring(1);
    }

    private static String afterColon(String s) {
        int idx = s.indexOf(':');
        return idx < 0 ? s : s.substring(idx + 1).trim();
    }

    private static float parseFloat(String s) {
        try {
            return Float.parseFloat(s.replace(',', '.').trim());
        } catch (Exception e) {
            return 0.0f;
        }
    }

    private static String normalize(String s) {
        return Normalizer.normalize(s, Normalizer.Form.NFD)
                .replaceAll("\\p{M}", "")
                .toLowerCase(Locale.ROOT)
                .trim();
    }
}
