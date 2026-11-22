package com.pokeisland.gts.data;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.reflect.TypeToken;
import com.pokeisland.gts.client.GtsConfig;
import com.pokeisland.gts.client.GtsTrackerClient;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.lang.reflect.Type;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Gestionnaire de l'historique des prix sur 30 jours glissants.
 * Stocke les données de manière asynchrone dans config/gts-chart-tracker/history.json.
 * Évite tout doublon lors d'un même rafraîchissement d'écran GTS.
 */
public class PriceHistoryRepository {

    private static final long THIRTY_DAYS_MS = 30L * 24L * 60L * 60L * 1000L;
    private static final int MAX_SAMPLES_PER_KEY = 250;
    private static final DateTimeFormatter DAY_FORMATTER = DateTimeFormatter.ISO_LOCAL_DATE;

    private final Gson gson = new GsonBuilder().setPrettyPrinting().create();
    private final Path historyFile;
    private final Map<String, ItemPriceHistory> database = new ConcurrentHashMap<>();

    // Déduplication par session d'écran GTS pour éviter d'enregistrer 60 fois par seconde la même annonce
    private final Set<String> currentScreenRecordedUids = Collections.synchronizedSet(new HashSet<>());

    private final ExecutorService ioExecutor = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "GTS-PriceHistory-IO");
        t.setDaemon(true);
        return t;
    });
    private final AtomicBoolean dirty = new AtomicBoolean(false);

    public PriceHistoryRepository() {
        this.historyFile = GtsConfig.getConfigDir().resolve("history.json");
    }

    /**
     * Charge l'historique depuis config/gts-chart-tracker/history.json au démarrage du client.
     */
    public void load() {
        try {
            if (!Files.exists(historyFile.getParent())) {
                Files.createDirectories(historyFile.getParent());
            }
            if (!Files.exists(historyFile)) {
                return;
            }
            try (Reader reader = Files.newBufferedReader(historyFile, StandardCharsets.UTF_8)) {
                Type type = new TypeToken<Map<String, ItemPriceHistory>>() {}.getType();
                Map<String, ItemPriceHistory> loaded = gson.fromJson(reader, type);
                if (loaded != null) {
                    database.clear();
                    database.putAll(loaded);
                    pruneExpiredEntries();
                }
            }
            GtsTrackerClient.LOGGER.info("[GTS-Tracker] Historique chargé ({} références suivies).", database.size());
        } catch ( Exception e) {
            GtsTrackerClient.LOGGER.error("[GTS-Tracker] Erreur lors du chargement de history.json", e);
        }
    }

    /**
     * Appelé à chaque ouverture ou réinitialisation (AFTER_INIT) de l'écran GTS
     * pour réinitialiser le filtre anti-doublon d'affichage.
     */
    public void onScreenSessionReset() {
        currentScreenRecordedUids.clear();
    }

    /**
     * Enregistre une collection d'offres visibles à l'écran.
     * Ignore les offres déjà relevées durant le même affichage d'écran.
     */
    public void recordVisibleListings(Collection<GtsListing> listings) {
        if (listings == null || listings.isEmpty()) {
            return;
        }
        long now = System.currentTimeMillis();
        String todayKey = LocalDate.ofInstant(Instant.ofEpochMilli(now), ZoneId.systemDefault()).format(DAY_FORMATTER);
        boolean addedAny = false;

        for (GtsListing listing : listings) {
            if (listing == null || listing.getUnitPrice() <= 0) {
                continue;
            }
            // Vérifie si cette annonce exacte a déjà été enregistrée sur cet écran
            if (!currentScreenRecordedUids.add(listing.getListingUid())) {
                continue;
            }

            String keyStr = listing.getKey().getValue();
            ItemPriceHistory history = database.computeIfAbsent(keyStr, k -> new ItemPriceHistory(keyStr, listing.getDisplayName()));
            synchronized (history) {
                history.displayName = listing.getDisplayName();
                if (history.addObservation(now, todayKey, listing.getUnitPrice(), listing.getListingUid())) {
                    addedAny = true;
                }
            }
        }

        if (addedAny) {
            scheduleAsyncSave();
        }
    }

    /**
     * Calcule les statistiques sur 30 jours glissants pour une clé normalisée.
     */
    public PriceStats getStats30Days(NormalizedKey key) {
        if (key == null) {
            return PriceStats.EMPTY;
        }
        ItemPriceHistory history = database.get(key.getValue());
        if (history == null) {
            return PriceStats.EMPTY;
        }

        long cutoff = System.currentTimeMillis() - THIRTY_DAYS_MS;
        List<PricePoint> validPoints = new ArrayList<>();
        double min = Double.MAX_VALUE;
        double max = Double.MIN_VALUE;
        double sum = 0.0;
        int count = 0;

        synchronized (history) {
            if (history.samples != null) {
                for (PricePoint pt : history.samples) {
                    if (pt.timestamp >= cutoff && pt.unitPrice > 0) {
                        validPoints.add(pt);
                        min = Math.min(min, pt.unitPrice);
                        max = Math.max(max, pt.unitPrice);
                        sum += pt.unitPrice;
                        count++;
                    }
                }
            }
            // Prend également en compte les min/max journaliers agrégés sur les 30 derniers jours
            if (history.dailyBuckets != null) {
                LocalDate cutoffDate = LocalDate.ofInstant(Instant.ofEpochMilli(cutoff), ZoneId.systemDefault());
                for (DailyBucket bucket : history.dailyBuckets) {
                    try {
                        LocalDate bucketDate = LocalDate.parse(bucket.day, DAY_FORMATTER);
                        if (!bucketDate.isBefore(cutoffDate)) {
                            min = Math.min(min, bucket.minUnitPrice);
                            max = Math.max(max, bucket.maxUnitPrice);
                        }
                    } catch (Exception ignored) {
                    }
                }
            }
        }

        if (count == 0) {
            return PriceStats.EMPTY;
        }

        validPoints.sort(Comparator.comparingLong(p -> p.timestamp));
        double avg = sum / count;
        return new PriceStats(validPoints, avg, min, max, count);
    }

    /**
     * Nettoie les entrées de plus de 30 jours.
     */
    public void pruneExpiredEntries() {
        long cutoff = System.currentTimeMillis() - THIRTY_DAYS_MS;
        LocalDate cutoffDate = LocalDate.ofInstant(Instant.ofEpochMilli(cutoff), ZoneId.systemDefault());

        database.values().forEach(history -> {
            synchronized (history) {
                if (history.samples != null) {
                    history.samples.removeIf(p -> p.timestamp < cutoff);
                }
                if (history.dailyBuckets != null) {
                    history.dailyBuckets.removeIf(b -> {
                        try {
                            return LocalDate.parse(b.day, DAY_FORMATTER).isBefore(cutoffDate);
                        } catch (Exception e) {
                            return true;
                        }
                    });
                }
            }
        });
    }

    /**
     * Planifie une sauvegarde JSON asynchrone non-bloquante pour le thread de rendu Minecraft.
     */
    public void scheduleAsyncSave() {
        if (dirty.compareAndSet(false, true)) {
            CompletableFuture.runAsync(() -> {
                try {
                    dirty.set(false);
                    pruneExpiredEntries();
                    if (!Files.exists(historyFile.getParent())) {
                        Files.createDirectories(historyFile.getParent());
                    }
                    Path tempFile = historyFile.resolveSibling("history.json.tmp");
                    try (Writer writer = Files.newBufferedWriter(tempFile, StandardCharsets.UTF_8)) {
                        gson.toJson(database, writer);
                    }
                    Files.move(tempFile, historyFile, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
                } catch (IOException e) {
                    GtsTrackerClient.LOGGER.error("[GTS-Tracker] Échec de la sauvegarde asynchrone de history.json", e);
                }
            }, ioExecutor);
        }
    }

    // =========================================================================
    // Modèles de données JSON internes
    // =========================================================================

    public static class ItemPriceHistory {
        public String normalizedKey;
        public String displayName;
        public List<PricePoint> samples = new ArrayList<>();
        public List<DailyBucket> dailyBuckets = new ArrayList<>();

        public ItemPriceHistory() {
        }

        public ItemPriceHistory(String normalizedKey, String displayName) {
            this.normalizedKey = normalizedKey;
            this.displayName = displayName;
        }

        public boolean addObservation(long timestamp, String dayKey, double unitPrice, String listingUid) {
            // Évite d'enregistrer un doublon exact (même prix unitaire et même UID dans les 15 dernières minutes)
            if (!samples.isEmpty()) {
                PricePoint last = samples.get(samples.size() - 1);
                if (Math.abs(last.unitPrice - unitPrice) < 0.001 && (timestamp - last.timestamp) < 15 * 60 * 1000L
                        && listingUid != null && listingUid.equals(last.listingUid)) {
                    return false;
                }
            }

            samples.add(new PricePoint(timestamp, unitPrice, listingUid));
            if (samples.size() > MAX_SAMPLES_PER_KEY) {
                samples.remove(0);
            }

            // Mise à jour du bucket journalier (Min / Max / Moyenne du jour)
            DailyBucket todayBucket = null;
            for (DailyBucket b : dailyBuckets) {
                if (dayKey.equals(b.day)) {
                    todayBucket = b;
                    break;
                }
            }
            if (todayBucket == null) {
                todayBucket = new DailyBucket(dayKey, unitPrice);
                dailyBuckets.add(todayBucket);
            } else {
                todayBucket.update(unitPrice);
            }
            return true;
        }
    }

    public static class PricePoint {
        public long timestamp;
        public double unitPrice;
        public String listingUid;

        public PricePoint() {
        }

        public PricePoint(long timestamp, double unitPrice, String listingUid) {
            this.timestamp = timestamp;
            this.unitPrice = unitPrice;
            this.listingUid = listingUid;
        }
    }

    public static class DailyBucket {
        public String day;
        public double minUnitPrice;
        public double maxUnitPrice;
        public double avgUnitPrice;
        public int sampleCount;

        public DailyBucket() {
        }

        public DailyBucket(String day, double firstPrice) {
            this.day = day;
            this.minUnitPrice = firstPrice;
            this.maxUnitPrice = firstPrice;
            this.avgUnitPrice = firstPrice;
            this.sampleCount = 1;
        }

        public void update(double price) {
            this.minUnitPrice = Math.min(this.minUnitPrice, price);
            this.maxUnitPrice = Math.max(this.maxUnitPrice, price);
            this.avgUnitPrice = ((this.avgUnitPrice * this.sampleCount) + price) / (this.sampleCount + 1);
            this.sampleCount++;
        }
    }

    public record PriceStats(
            List<PricePoint> points,
            double average30d,
            double min30d,
            double max30d,
            int totalSamples
    ) {
        public static final PriceStats EMPTY = new PriceStats(Collections.emptyList(), 0.0, 0.0, 0.0, 0);

        public boolean hasData() {
            return totalSamples > 0 && !points.isEmpty();
        }
    }
}
