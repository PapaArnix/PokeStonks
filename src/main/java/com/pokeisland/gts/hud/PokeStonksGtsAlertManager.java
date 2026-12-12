package com.pokeisland.gts.hud;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.pokeisland.gts.client.GtsConfig;
import com.pokeisland.gts.data.GtsListing;
import com.pokeisland.gts.data.PriceHistoryRepository;
import com.pokeisland.gts.data.PriceHistoryRepository.PriceStats;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.sound.PositionedSoundInstance;
import net.minecraft.sound.SoundEvents;

import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.text.Normalizer;
import java.time.Instant;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Gestionnaire des alertes de prix GTS (Sniper / Wishlist) et de l'historique
 * des achats & ventes GTS avec sauvegarde persistante sur disque.
 */
public final class PokeStonksGtsAlertManager {

    public static final class GtsPriceAlert {
        public String id;
        public String query;
        public double maxPrice;
        public boolean unitPriceMode = true;
        public boolean enabled = true;

        public GtsPriceAlert() {}

        public GtsPriceAlert(String id, String query, double maxPrice, boolean unitPriceMode, boolean enabled) {
            this.id = id;
            this.query = query;
            this.maxPrice = maxPrice;
            this.unitPriceMode = unitPriceMode;
            this.enabled = enabled;
        }
    }

    public record GtsDealHit(
            String listingUid,
            String displayName,
            double unitPrice,
            double totalPrice,
            int quantity,
            String alertQuery,
            double maxPrice,
            long foundAtMs
    ) {}

    public record GtsTransaction(
            boolean sale,
            String label,
            double amount,
            long timestampMs,
            String timeLabel
    ) {}

    public record GtsFlipOpportunity(
            String listingUid,
            String displayName,
            double buyUnitPrice,
            double avg30dPrice,
            int quantity,
            double totalProfit,
            double roiPct,
            long seenAtMs
    ) {}

    private static final class AlertStore {
        List<GtsPriceAlert> alerts = new ArrayList<>();
    }

    private static final class TransactionStore {
        List<GtsTransaction> transactions = new ArrayList<>();
    }

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final Path ALERTS_FILE = GtsConfig.getConfigDir().resolve("gts-alerts.json");
    private static final Path TX_FILE = GtsConfig.getConfigDir().resolve("gts-transactions.json");
    private static final DateTimeFormatter TIME_FMT = DateTimeFormatter.ofPattern("HH:mm");

    public static final long DEAL_POPUP_DURATION_MS = 20_000L;
    private static final long DEAL_COOLDOWN_MS = 60_000L;
    private static final int MAX_RECENT_DEALS = 25;
    private static final int MAX_TRANSACTIONS = 150;

    private static final List<GtsPriceAlert> ALERTS = new ArrayList<>();
    private static final List<GtsDealHit> ACTIVE_POPUPS = new ArrayList<>();
    private static final List<GtsDealHit> RECENT_DEALS = new ArrayList<>();
    private static final List<GtsTransaction> TRANSACTIONS = new ArrayList<>();
    private static final List<GtsFlipOpportunity> FLIP_OPPORTUNITIES = new ArrayList<>();
    private static final Map<String, Long> SEEN_LISTING_COOLDOWN = new HashMap<>();

    private static boolean alertsLoaded = false;
    private static boolean txLoaded = false;

    // Motifs de détection des achats / ventes GTS dans le chat serveur
    private static final Pattern BUY_PATTERN = Pattern.compile(
            "(?i)(?:vous avez|tu as)\\s+achet[ée]\\s+(.+?)\\s+(?:pour|à|au prix de)\\s+([0-9][0-9\\s.,_]*)(?:\\s*(?:\\$|₽|pokedollars?|pokédollars?|coins?))?");
    private static final Pattern SELL_PATTERN = Pattern.compile(
            "(?i)(?:votre|ton)?\\s*(?:offre|annonce|objet|item|pok[eé]mon)?\\s*(.+?)\\s+(?:a été vendu[e]?|vendu[e]?)\\s+(?:pour|à|au prix de)?\\s*([0-9][0-9\\s.,_]*)(?:\\s*(?:\\$|₽|pokedollars?|pokédollars?|coins?))?");
    private static final Pattern GENERIC_GTS_TX = Pattern.compile(
            "(?i)(?:\\[?GTS\\]?|hôtel des ventes).*?(vendu[e]?|vente|achet[ée]|achat).*?([0-9][0-9\\s.,_]+)\\s*(?:\\$|₽|pokedollars?|pokédollars?|coins?)");

    private PokeStonksGtsAlertManager() {}

    public static synchronized List<GtsPriceAlert> getAlerts() {
        ensureAlertsLoaded();
        return List.copyOf(ALERTS);
    }

    public static synchronized void addAlert(String query, double maxPrice, boolean unitPriceMode) {
        ensureAlertsLoaded();
        if (query == null || query.isBlank() || maxPrice <= 0.0) return;
        ALERTS.add(0, new GtsPriceAlert(
                UUID.randomUUID().toString().substring(0, 8),
                query.trim(),
                maxPrice,
                unitPriceMode,
                true
        ));
        saveAlerts();
    }

    public static synchronized void toggleAlert(String id) {
        ensureAlertsLoaded();
        for (GtsPriceAlert alert : ALERTS) {
            if (alert.id != null && alert.id.equals(id)) {
                alert.enabled = !alert.enabled;
                saveAlerts();
                return;
            }
        }
    }

    public static synchronized void removeAlert(String id) {
        ensureAlertsLoaded();
        if (ALERTS.removeIf(a -> a.id != null && a.id.equals(id))) {
            saveAlerts();
        }
    }

    public static synchronized GtsPriceAlert isDealMatch(GtsListing listing) {
        ensureAlertsLoaded();
        if (listing == null || ALERTS.isEmpty()) return null;
        String normName = normalize(listing.getDisplayName());
        String normKey = normalize(listing.getKey().getValue());
        for (GtsPriceAlert alert : ALERTS) {
            if (!alert.enabled || alert.query == null || alert.query.isBlank() || alert.maxPrice <= 0.0) continue;
            String normQ = normalize(alert.query);
            if (!normName.contains(normQ) && !normKey.contains(normQ)) continue;
            double price = alert.unitPriceMode ? listing.getUnitPrice() : listing.getTotalPrice();
            if (price <= alert.maxPrice) {
                return alert;
            }
        }
        return null;
    }

    public static synchronized void checkListings(List<GtsListing> listings) {
        ensureAlertsLoaded();
        if (listings == null || listings.isEmpty() || ALERTS.isEmpty()) return;

        long now = System.currentTimeMillis();
        SEEN_LISTING_COOLDOWN.entrySet().removeIf(e -> (now - e.getValue()) > DEAL_COOLDOWN_MS);

        boolean playedSound = false;
        for (GtsListing listing : listings) {
            GtsPriceAlert match = isDealMatch(listing);
            if (match == null) continue;

            String uid = listing.getListingUid();
            Long lastSeen = SEEN_LISTING_COOLDOWN.get(uid);
            if (lastSeen != null && (now - lastSeen) < DEAL_COOLDOWN_MS) {
                continue;
            }
            SEEN_LISTING_COOLDOWN.put(uid, now);

            GtsDealHit hit = new GtsDealHit(
                    uid,
                    listing.getDisplayName(),
                    listing.getUnitPrice(),
                    listing.getTotalPrice(),
                    listing.getQuantity(),
                    match.query,
                    match.maxPrice,
                    now
            );
            ACTIVE_POPUPS.add(0, hit);
            while (ACTIVE_POPUPS.size() > 2) {
                ACTIVE_POPUPS.remove(ACTIVE_POPUPS.size() - 1);
            }
            RECENT_DEALS.add(0, hit);
            while (RECENT_DEALS.size() > MAX_RECENT_DEALS) {
                RECENT_DEALS.remove(RECENT_DEALS.size() - 1);
            }

            if (!playedSound) {
                playedSound = true;
                MinecraftClient client = MinecraftClient.getInstance();
                if (client != null && client.getSoundManager() != null) {
                    try {
                        client.getSoundManager().play(
                                PositionedSoundInstance.master(SoundEvents.ENTITY_PLAYER_LEVELUP, 1.35f, 0.35f));
                    } catch (Throwable ignored) {
                    }
                }
            }
        }
    }

    public static synchronized List<GtsDealHit> getActiveDealPopups() {
        if (ACTIVE_POPUPS.isEmpty()) return List.of();
        long now = System.currentTimeMillis();
        ACTIVE_POPUPS.removeIf(p -> (now - p.foundAtMs()) > DEAL_POPUP_DURATION_MS);
        return ACTIVE_POPUPS.isEmpty() ? List.of() : List.copyOf(ACTIVE_POPUPS);
    }

    public static synchronized List<GtsDealHit> getRecentDeals() {
        return List.copyOf(RECENT_DEALS);
    }

    public static synchronized GtsFlipOpportunity getFlipForListing(GtsListing listing, PriceHistoryRepository repo) {
        if (listing == null || repo == null || listing.getUnitPrice() <= 0.0) {
            return null;
        }
        PriceStats stats = repo.getStats30Days(listing.getKey());
        if (stats == null || !stats.hasData() || stats.totalSamples() < 2) {
            return null;
        }
        double avg = stats.average30d();
        double buy = listing.getUnitPrice();
        if (avg <= buy) {
            return null;
        }
        double profitUnit = avg - buy;
        double totalProfit = profitUnit * listing.getQuantity();
        double roiPct = (profitUnit / buy) * 100.0;
        if (roiPct < 15.0 || totalProfit < 500.0) {
            return null;
        }
        return new GtsFlipOpportunity(
                listing.getListingUid(),
                listing.getDisplayName(),
                buy,
                avg,
                listing.getQuantity(),
                totalProfit,
                roiPct,
                System.currentTimeMillis()
        );
    }

    public static synchronized void scanFlipOpportunities(List<GtsListing> listings, PriceHistoryRepository repo) {
        if (listings == null || listings.isEmpty() || repo == null) {
            return;
        }
        Map<String, GtsFlipOpportunity> dedup = new HashMap<>();
        for (GtsListing listing : listings) {
            GtsFlipOpportunity flip = getFlipForListing(listing, repo);
            if (flip != null) {
                dedup.put(flip.listingUid(), flip);
            }
        }
        FLIP_OPPORTUNITIES.clear();
        FLIP_OPPORTUNITIES.addAll(dedup.values());
        FLIP_OPPORTUNITIES.sort(Comparator.comparingDouble(GtsFlipOpportunity::totalProfit).reversed());
        while (FLIP_OPPORTUNITIES.size() > 35) {
            FLIP_OPPORTUNITIES.remove(FLIP_OPPORTUNITIES.size() - 1);
        }
    }

    public static synchronized List<GtsFlipOpportunity> getFlipOpportunities() {
        return List.copyOf(FLIP_OPPORTUNITIES);
    }

    public static synchronized void onSystemMessage(String rawText) {
        if (rawText == null || rawText.isBlank()) return;
        String clean = rawText.replaceAll("(?i)[§&][0-9A-FK-OR]", "").trim();
        if (clean.isEmpty()) return;

        Matcher buyM = BUY_PATTERN.matcher(clean);
        if (buyM.find()) {
            double amount = parseAmount(buyM.group(2));
            if (amount > 0.0) {
                recordTransaction(false, buyM.group(1).trim(), amount);
            }
            return;
        }

        Matcher sellM = SELL_PATTERN.matcher(clean);
        if (sellM.find()) {
            double amount = parseAmount(sellM.group(2));
            if (amount > 0.0) {
                String label = sellM.group(1).trim();
                if (label.isEmpty()) label = "Offre GTS";
                recordTransaction(true, label, amount);
            }
            return;
        }

        Matcher genM = GENERIC_GTS_TX.matcher(clean);
        if (genM.find()) {
            String kind = genM.group(1).toLowerCase(Locale.ROOT);
            boolean sale = kind.startsWith("vend") || kind.startsWith("vent");
            double amount = parseAmount(genM.group(2));
            if (amount > 0.0) {
                recordTransaction(sale, sale ? "Vente GTS" : "Achat GTS", amount);
            }
        }
    }

    public static synchronized void recordTransaction(boolean sale, String label, double amount) {
        ensureTxLoaded();
        if (amount <= 0.0) return;
        long now = System.currentTimeMillis();
        String timeStr = LocalTime.ofInstant(Instant.ofEpochMilli(now), ZoneId.systemDefault()).format(TIME_FMT);
        String cleanLabel = (label == null || label.isBlank()) ? (sale ? "Vente GTS" : "Achat GTS") : label.trim();
        TRANSACTIONS.add(0, new GtsTransaction(sale, cleanLabel, amount, now, timeStr));
        while (TRANSACTIONS.size() > MAX_TRANSACTIONS) {
            TRANSACTIONS.remove(TRANSACTIONS.size() - 1);
        }
        saveTx();
    }

    public static synchronized List<GtsTransaction> getTransactions() {
        ensureTxLoaded();
        return List.copyOf(TRANSACTIONS);
    }

    public static synchronized void clearTransactions() {
        ensureTxLoaded();
        TRANSACTIONS.clear();
        saveTx();
    }

    public static synchronized double getTotalEarned() {
        ensureTxLoaded();
        double sum = 0.0;
        for (GtsTransaction tx : TRANSACTIONS) {
            if (tx.sale()) sum += tx.amount();
        }
        return sum;
    }

    public static synchronized double getTotalSpent() {
        ensureTxLoaded();
        double sum = 0.0;
        for (GtsTransaction tx : TRANSACTIONS) {
            if (!tx.sale()) sum += tx.amount();
        }
        return sum;
    }

    public static synchronized double getNetProfit() {
        return getTotalEarned() - getTotalSpent();
    }

    public record TopProfitItem(String label, double netAmount, int count) {}

    public static synchronized List<TopProfitItem> getTopProfitableItems(int limit) {
        ensureTxLoaded();
        Map<String, double[]> agg = new HashMap<>(); // [0]=net, [1]=count
        for (GtsTransaction tx : TRANSACTIONS) {
            String key = tx.label() == null || tx.label().isBlank() ? "Offre GTS" : tx.label().trim();
            double[] arr = agg.computeIfAbsent(key, k -> new double[2]);
            arr[0] += tx.sale() ? tx.amount() : -tx.amount();
            arr[1] += 1;
        }
        List<TopProfitItem> list = new ArrayList<>();
        for (Map.Entry<String, double[]> e : agg.entrySet()) {
            list.add(new TopProfitItem(e.getKey(), e.getValue()[0], (int) e.getValue()[1]));
        }
        list.sort(Comparator.comparingDouble(TopProfitItem::netAmount).reversed());
        return list.size() > limit ? List.copyOf(list.subList(0, limit)) : List.copyOf(list);
    }

    public static String formatMoney(double amount) {
        if (Math.abs(amount) >= 1_000_000) {
            return String.format(Locale.FRANCE, "%.2fM $", amount / 1_000_000.0);
        }
        if (Math.abs(amount) >= 1_000) {
            return String.format(Locale.FRANCE, "%,.0f $", amount);
        }
        return String.format(Locale.FRANCE, "%.0f $", amount);
    }

    private static double parseAmount(String raw) {
        if (raw == null) return 0.0;
        String cleaned = raw.replaceAll("[\\s_]", "").replace(',', '.');
        int lastDot = cleaned.lastIndexOf('.');
        if (lastDot >= 0 && cleaned.length() - lastDot - 1 == 3) {
            cleaned = cleaned.replace(".", "");
        }
        try {
            return Double.parseDouble(cleaned);
        } catch (NumberFormatException ignored) {
            return 0.0;
        }
    }

    private static String normalize(String input) {
        if (input == null) return "";
        String decomposed = Normalizer.normalize(input, Normalizer.Form.NFD);
        return decomposed.replaceAll("\\p{M}+", "").toLowerCase(Locale.ROOT).trim();
    }

    private static void ensureAlertsLoaded() {
        if (alertsLoaded) return;
        alertsLoaded = true;
        if (!Files.exists(ALERTS_FILE)) return;
        try (Reader reader = Files.newBufferedReader(ALERTS_FILE, StandardCharsets.UTF_8)) {
            AlertStore store = GSON.fromJson(reader, AlertStore.class);
            if (store != null && store.alerts != null) {
                ALERTS.clear();
                for (GtsPriceAlert a : store.alerts) {
                    if (a != null && a.query != null && !a.query.isBlank() && a.maxPrice > 0.0) {
                        ALERTS.add(a);
                    }
                }
            }
        } catch (Throwable ignored) {
        }
    }

    private static void saveAlerts() {
        try {
            Files.createDirectories(ALERTS_FILE.getParent());
            AlertStore store = new AlertStore();
            store.alerts.addAll(ALERTS);
            try (Writer writer = Files.newBufferedWriter(ALERTS_FILE, StandardCharsets.UTF_8)) {
                GSON.toJson(store, writer);
            }
        } catch (Throwable ignored) {
        }
    }

    private static void ensureTxLoaded() {
        if (txLoaded) return;
        txLoaded = true;
        if (!Files.exists(TX_FILE)) return;
        try (Reader reader = Files.newBufferedReader(TX_FILE, StandardCharsets.UTF_8)) {
            TransactionStore store = GSON.fromJson(reader, TransactionStore.class);
            if (store != null && store.transactions != null) {
                TRANSACTIONS.clear();
                for (GtsTransaction tx : store.transactions) {
                    if (tx != null && tx.amount() > 0.0) {
                        TRANSACTIONS.add(tx);
                    }
                }
            }
        } catch (Throwable ignored) {
        }
    }

    private static void saveTx() {
        try {
            Files.createDirectories(TX_FILE.getParent());
            TransactionStore store = new TransactionStore();
            store.transactions.addAll(TRANSACTIONS);
            try (Writer writer = Files.newBufferedWriter(TX_FILE, StandardCharsets.UTF_8)) {
                GSON.toJson(store, writer);
            }
        } catch (Throwable ignored) {
        }
    }
}
