package com.pokeisland.gts.client;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import net.fabricmc.loader.api.FabricLoader;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Configuration du mod chargée depuis config/gts-chart-tracker/config.json.
 * Permet d'activer le debugMode et de personnaliser les noms des champs de réflexion
 * sans recompiler le mod si le serveur PokeIsland met à jour son interface GTS.
 */
public class GtsConfig {

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final Path CONFIG_DIR = FabricLoader.getInstance().getConfigDir().resolve("gts-chart-tracker");
    private static final Path CONFIG_FILE = CONFIG_DIR.resolve("config.json");

    private static GtsConfig INSTANCE;

    /** Active l'inspection détaillée dans latest.log lors de l'ouverture d'un écran GTS. */
    public boolean debugMode = true;

    /** Active l'affichage des prix (Moyenne 30j, Min 30j, Max 30j) directement dans le Lore (infobulle) de tous les items. */
    public boolean showPriceInItemLore = true;

    /** Active le HUD en jeu du Timer des Légendaires & Événements (style GTS PokeIsland). */
    public boolean showLegendaryTimerHud = true;

    /** Active le HUD en jeu de la Liste des Quêtes à effectuer (style GTS PokeIsland). */
    public boolean showQuestsHud = true;

    /** Masque automatiquement les anciens HUDs texturés de Légendaire/Quêtes de PokeIsland pour éviter tout doublon à l'écran. */
    public boolean replaceDefaultPokeIslandHuds = true;

    /** Masque les HUDs hors-combat pendant un duel pour éviter tout chevauchement. */
    public boolean hideNonCombatHudsInBattle = true;

    /** Active les effets visuels (particules/projectiles/ondes de choc) sur les attaques en combat (Beta). */
    public boolean battleAttackAnimations = true;

    /** Ancre horaire (epoch ms) du check de spawn légendaire synchronisée via /legendaire (comme dans PokeHUD). */
    public long legendCheckAnchor = 0L;

    /** Onglet actif du panneau Missions (-1 = Tout, 0..6 = catégorie). */
    public int missionsTab = -1;

    /** Thème visuel global du mod (GTS_BLUE, NEON_DARK, EMERALD, CRIMSON, ROYAL_GOLD). */
    public String themeId = "GTS_BLUE";

    /** Positions personnalisées (décalage X/Y) et noms des 5 coffres privés (/pv). */
    public int pvTopOffsetX = 0;
    public int pvTopOffsetY = 0;
    public int pvSideOffsetX = 0;
    public int pvSideOffsetY = 0;
    public List<String> pvVaultNames = new ArrayList<>(List.of("Coffre #1", "Coffre #2", "Coffre #3", "Coffre #4", "Coffre #5"));

    /** Configurations individuelles de position (x, y en ratio 0..1), échelle (scale) et activation (enabled) de chaque HUD. */
    public HudLayout timerLayout = new HudLayout(false, 1.0f, 0.0f, 1.0f);
    public HudLayout legendsLayout = new HudLayout(false, 1.0f, 0.09f, 0.9f);
    public HudLayout bigTimerLayout = new HudLayout(false, 0.5f, 0.16f, 1.0f);
    public HudLayout missionsLayout = new HudLayout(false, 1.0f, 0.56f, 0.9f);
    public HudLayout passQuestsLayout = new HudLayout(false, 0.0f, 0.42f, 0.9f);
    public HudLayout questAlertLayout = new HudLayout(false, 0.5f, 0.28f, 1.0f);
    public HudLayout equipmentLayout = new HudLayout(false, 0.0f, 0.92f, 0.95f);
    public HudLayout trainerXpLayout = new HudLayout(false, 0.0f, 0.15f, 0.95f);
    public HudLayout pokedexLayout = new HudLayout(false, 0.0f, 0.26f, 0.95f);
    public HudLayout pokeHuntLayout = new HudLayout(false, 0.5f, 0.01f, 0.95f);
    public HudLayout fpsCpsLayout = new HudLayout(false, 0.0f, 0.01f, 0.95f);
    public HudLayout minimapLayout = new HudLayout(false, 1.0f, 0.96f, 1.0f);
    public HudLayout eggHatchLayout = new HudLayout(false, 0.0f, 0.72f, 0.95f);
    public HudLayout radarAlertLayout = new HudLayout(false, 0.5f, 0.10f, 1.0f);
    public HudLayout raidAlertLayout = new HudLayout(false, 0.5f, 0.20f, 1.0f);
    public HudLayout evoAlertLayout = new HudLayout(false, 0.5f, 0.82f, 1.0f);
    public HudLayout moneyLayout = new HudLayout(false, 0.0f, 0.09f, 0.95f);
    public HudLayout partySelectorLayout = new HudLayout(false, 0.0f, 0.50f, 0.95f);
    public HudLayout pmLayout = new HudLayout(false, 0.0f, 0.80f, 0.95f);
    public HudLayout pmAlertLayout = new HudLayout(false, 0.5f, 0.14f, 1.0f);
    public HudLayout gtsAlertsLayout = new HudLayout(false, 0.5f, 0.22f, 1.0f);
    public HudLayout updateAlertLayout = new HudLayout(true, 0.5f, 0.04f, 1.0f);
    public boolean partySelectorHorizontal = false;
    public boolean customPcHud = true;
    public boolean customPastureHud = true;
    public boolean customGtsGui = true;
    public java.util.Set<String> gtsFavorites = new java.util.LinkedHashSet<>();
    public java.util.Set<Integer> lockedPcBoxes = new java.util.LinkedHashSet<>();
    public java.util.Map<Integer, String> pcBoxRules = new java.util.LinkedHashMap<>();
    public HudLayout battleAllyLayout = new HudLayout(false, 0.0f, 0.02f, 1.0f);
    public HudLayout battleEnemyLayout = new HudLayout(false, 1.0f, 0.02f, 1.0f);
    public HudLayout battleLogLayout = new HudLayout(false, 0.0f, 0.94f, 0.95f);
    public HudLayout battleMenuLayout = new HudLayout(false, 1.0f, 0.98f, 1.0f);

    /** Paramètres de la carte (Minimap + Carte plein écran + Radar + Waypoints). */
    public MapSettings map = new MapSettings();

    public static class MapSettings {
        public boolean minimapCircle = false;
        public boolean minimapRotateWithPlayer = false;
        public float minimapZoom = 1.5f;
        public boolean showChunkGrid = false;
        public boolean showTopographyContours = false;
        public boolean showPlayers = true;
        public boolean showPokemon = true;
        public boolean showSpecialPokemonLabels = true;
        public boolean highlightUncaughtPokedex = true;
        public boolean highlightLivingDex = true;
        public boolean showRaidCrystals = true;
        public int raidMinTier = 1;
        public boolean raidActiveOnly = false;
        public boolean showHostileMobs = true;
        public boolean showPassiveMobs = false;
        public boolean showWaypoints = true;
        public boolean showWaypointBeacons = true;
        public boolean autoDeathWaypoint = true;
        public boolean autoCaveMode = true;
        public boolean alertShiny = true;
        public boolean alertLegendary = true;
        public boolean alertHunt = true;
        public boolean alertWishlist = true;
        public boolean alertRaid = true;
        public boolean alertSound = true;
        public List<String> wishlistSpecies = new ArrayList<>();
        public String mapViewMode = "SURFACE";

        public void ensureDefaults() {
            minimapZoom = clamp(minimapZoom <= 0f ? 1.5f : minimapZoom, 0.5f, 4.0f);
            raidMinTier = Math.max(1, Math.min(7, raidMinTier));
            if (wishlistSpecies == null) {
                wishlistSpecies = new ArrayList<>();
            }
            if (mapViewMode == null || mapViewMode.isBlank()) {
                mapViewMode = "SURFACE";
            }
        }
    }

    public static class HudLayout {
        public boolean enabled;
        public float x;
        public float y;
        public float scale;

        public HudLayout() {
            this(true, 0.0f, 0.0f, 1.0f);
        }

        public HudLayout(boolean enabled, float x, float y, float scale) {
            this.enabled = enabled;
            this.x = x;
            this.y = y;
            this.scale = scale;
        }

        public void set(boolean enabled, float x, float y, float scale) {
            this.enabled = enabled;
            this.x = clamp(x, 0.0f, 1.0f);
            this.y = clamp(y, 0.0f, 1.0f);
            this.scale = clamp(scale, 0.5f, 1.75f);
        }
    }

    public void ensureLayoutsInitialized() {
        if (timerLayout == null) timerLayout = new HudLayout(false, 1.0f, 0.0f, 1.0f);
        if (legendsLayout == null) legendsLayout = new HudLayout(false, 1.0f, 0.09f, 0.9f);
        if (bigTimerLayout == null) bigTimerLayout = new HudLayout(false, 0.5f, 0.16f, 1.0f);
        if (missionsLayout == null) missionsLayout = new HudLayout(false, 1.0f, 0.56f, 0.9f);
        if (passQuestsLayout == null) passQuestsLayout = new HudLayout(false, 0.0f, 0.42f, 0.9f);
        if (questAlertLayout == null) questAlertLayout = new HudLayout(false, 0.5f, 0.28f, 1.0f);
        if (equipmentLayout == null) equipmentLayout = new HudLayout(false, 0.0f, 0.92f, 0.95f);
        if (trainerXpLayout == null) trainerXpLayout = new HudLayout(false, 0.0f, 0.15f, 0.95f);
        if (pokedexLayout == null) pokedexLayout = new HudLayout(false, 0.0f, 0.26f, 0.95f);
        if (pokeHuntLayout == null) pokeHuntLayout = new HudLayout(false, 0.5f, 0.01f, 0.95f);
        if (fpsCpsLayout == null) fpsCpsLayout = new HudLayout(false, 0.0f, 0.01f, 0.95f);
        if (minimapLayout == null) minimapLayout = new HudLayout(false, 1.0f, 0.96f, 1.0f);
        if (eggHatchLayout == null) eggHatchLayout = new HudLayout(false, 0.0f, 0.72f, 0.95f);
        if (radarAlertLayout == null) radarAlertLayout = new HudLayout(false, 0.5f, 0.10f, 1.0f);
        if (raidAlertLayout == null) raidAlertLayout = new HudLayout(false, 0.5f, 0.20f, 1.0f);
        if (evoAlertLayout == null) evoAlertLayout = new HudLayout(false, 0.5f, 0.82f, 1.0f);
        if (moneyLayout == null) moneyLayout = new HudLayout(false, 0.0f, 0.09f, 0.95f);
        if (partySelectorLayout == null) partySelectorLayout = new HudLayout(false, 0.0f, 0.50f, 0.95f);
        if (pmLayout == null) pmLayout = new HudLayout(false, 0.0f, 0.80f, 0.95f);
        if (pmAlertLayout == null) pmAlertLayout = new HudLayout(false, 0.5f, 0.14f, 1.0f);
        if (gtsAlertsLayout == null) gtsAlertsLayout = new HudLayout(false, 0.5f, 0.22f, 1.0f);
        if (updateAlertLayout == null) updateAlertLayout = new HudLayout(true, 0.5f, 0.04f, 1.0f);
        if (battleAllyLayout == null) battleAllyLayout = new HudLayout(false, 0.0f, 0.02f, 1.0f);
        if (battleEnemyLayout == null) battleEnemyLayout = new HudLayout(false, 1.0f, 0.02f, 1.0f);
        if (battleLogLayout == null) battleLogLayout = new HudLayout(false, 0.0f, 0.94f, 0.95f);
        if (battleMenuLayout == null) battleMenuLayout = new HudLayout(false, 1.0f, 0.98f, 1.0f);
        if (map == null) map = new MapSettings();
        map.ensureDefaults();
        if (themeId == null || themeId.isBlank()) themeId = "GTS_BLUE";
        if (lockedPcBoxes == null) lockedPcBoxes = new java.util.LinkedHashSet<>();
        if (pcBoxRules == null) pcBoxRules = new java.util.LinkedHashMap<>();
        if (gtsFavorites == null) gtsFavorites = new java.util.LinkedHashSet<>();
        if (pvVaultNames == null) pvVaultNames = new ArrayList<>();
        for (int i = 0; i < 5; i++) {
            if (i >= pvVaultNames.size()) {
                pvVaultNames.add("Coffre #" + (i + 1));
            } else if (pvVaultNames.get(i) == null || pvVaultNames.get(i).isBlank()) {
                pvVaultNames.set(i, "Coffre #" + (i + 1));
            }
        }

        timerLayout.scale = clamp(timerLayout.scale <= 0f ? 1.0f : timerLayout.scale, 0.5f, 1.75f);
        legendsLayout.scale = clamp(legendsLayout.scale <= 0f ? 0.9f : legendsLayout.scale, 0.5f, 1.75f);
        bigTimerLayout.scale = clamp(bigTimerLayout.scale <= 0f ? 1.0f : bigTimerLayout.scale, 0.5f, 1.75f);
        missionsLayout.scale = clamp(missionsLayout.scale <= 0f ? 0.9f : missionsLayout.scale, 0.5f, 1.75f);
        passQuestsLayout.scale = clamp(passQuestsLayout.scale <= 0f ? 0.9f : passQuestsLayout.scale, 0.5f, 1.75f);
        questAlertLayout.scale = clamp(questAlertLayout.scale <= 0f ? 1.0f : questAlertLayout.scale, 0.5f, 1.75f);
        equipmentLayout.scale = clamp(equipmentLayout.scale <= 0f ? 0.95f : equipmentLayout.scale, 0.5f, 1.75f);
        trainerXpLayout.scale = clamp(trainerXpLayout.scale <= 0f ? 0.95f : trainerXpLayout.scale, 0.5f, 1.75f);
        pokedexLayout.scale = clamp(pokedexLayout.scale <= 0f ? 0.95f : pokedexLayout.scale, 0.5f, 1.75f);
        pokeHuntLayout.scale = clamp(pokeHuntLayout.scale <= 0f ? 0.95f : pokeHuntLayout.scale, 0.5f, 1.75f);
        fpsCpsLayout.scale = clamp(fpsCpsLayout.scale <= 0f ? 0.95f : fpsCpsLayout.scale, 0.5f, 1.75f);
        minimapLayout.scale = clamp(minimapLayout.scale <= 0f ? 1.0f : minimapLayout.scale, 0.5f, 1.75f);
        eggHatchLayout.scale = clamp(eggHatchLayout.scale <= 0f ? 0.95f : eggHatchLayout.scale, 0.5f, 1.75f);
        radarAlertLayout.scale = clamp(radarAlertLayout.scale <= 0f ? 1.0f : radarAlertLayout.scale, 0.5f, 1.75f);
        raidAlertLayout.scale = clamp(raidAlertLayout.scale <= 0f ? 1.0f : raidAlertLayout.scale, 0.5f, 1.75f);
        evoAlertLayout.scale = clamp(evoAlertLayout.scale <= 0f ? 1.0f : evoAlertLayout.scale, 0.5f, 1.75f);
        moneyLayout.scale = clamp(moneyLayout.scale <= 0f ? 0.95f : moneyLayout.scale, 0.5f, 1.75f);
        partySelectorLayout.scale = clamp(partySelectorLayout.scale <= 0f ? 0.95f : partySelectorLayout.scale, 0.5f, 1.75f);
        pmLayout.scale = clamp(pmLayout.scale <= 0f ? 0.95f : pmLayout.scale, 0.5f, 1.75f);
        pmAlertLayout.scale = clamp(pmAlertLayout.scale <= 0f ? 1.0f : pmAlertLayout.scale, 0.5f, 1.75f);
        gtsAlertsLayout.scale = clamp(gtsAlertsLayout.scale <= 0f ? 1.0f : gtsAlertsLayout.scale, 0.5f, 1.75f);
        updateAlertLayout.scale = clamp(updateAlertLayout.scale <= 0f ? 1.0f : updateAlertLayout.scale, 0.5f, 1.75f);
        battleAllyLayout.scale = clamp(battleAllyLayout.scale <= 0f ? 1.0f : battleAllyLayout.scale, 0.5f, 1.75f);
        battleEnemyLayout.scale = clamp(battleEnemyLayout.scale <= 0f ? 1.0f : battleEnemyLayout.scale, 0.5f, 1.75f);
        battleLogLayout.scale = clamp(battleLogLayout.scale <= 0f ? 0.95f : battleLogLayout.scale, 0.5f, 1.75f);
        battleMenuLayout.scale = clamp(battleMenuLayout.scale <= 0f ? 1.0f : battleMenuLayout.scale, 0.5f, 1.75f);
    }

    public void resetHudLayouts() {
        timerLayout = new HudLayout(false, 1.0f, 0.0f, 1.0f);
        legendsLayout = new HudLayout(false, 1.0f, 0.09f, 0.9f);
        bigTimerLayout = new HudLayout(false, 0.5f, 0.16f, 1.0f);
        missionsLayout = new HudLayout(false, 1.0f, 0.56f, 0.9f);
        passQuestsLayout = new HudLayout(false, 0.0f, 0.42f, 0.9f);
        questAlertLayout = new HudLayout(false, 0.5f, 0.28f, 1.0f);
        equipmentLayout = new HudLayout(false, 0.0f, 0.92f, 0.95f);
        trainerXpLayout = new HudLayout(false, 0.0f, 0.15f, 0.95f);
        pokedexLayout = new HudLayout(false, 0.0f, 0.26f, 0.95f);
        pokeHuntLayout = new HudLayout(false, 0.5f, 0.01f, 0.95f);
        fpsCpsLayout = new HudLayout(false, 0.0f, 0.01f, 0.95f);
        minimapLayout = new HudLayout(false, 1.0f, 0.96f, 1.0f);
        eggHatchLayout = new HudLayout(false, 0.0f, 0.72f, 0.95f);
        radarAlertLayout = new HudLayout(false, 0.5f, 0.10f, 1.0f);
        raidAlertLayout = new HudLayout(false, 0.5f, 0.20f, 1.0f);
        evoAlertLayout = new HudLayout(false, 0.5f, 0.82f, 1.0f);
        moneyLayout = new HudLayout(false, 0.0f, 0.09f, 0.95f);
        partySelectorLayout = new HudLayout(false, 0.0f, 0.50f, 0.95f);
        pmLayout = new HudLayout(false, 0.0f, 0.80f, 0.95f);
        pmAlertLayout = new HudLayout(false, 0.5f, 0.14f, 1.0f);
        gtsAlertsLayout = new HudLayout(false, 0.5f, 0.22f, 1.0f);
        updateAlertLayout = new HudLayout(true, 0.5f, 0.04f, 1.0f);
        partySelectorHorizontal = false;
        battleAllyLayout = new HudLayout(false, 0.0f, 0.02f, 1.0f);
        battleEnemyLayout = new HudLayout(false, 1.0f, 0.02f, 1.0f);
        battleLogLayout = new HudLayout(false, 0.0f, 0.94f, 0.95f);
        battleMenuLayout = new HudLayout(false, 1.0f, 0.98f, 1.0f);
        showLegendaryTimerHud = true;
        showQuestsHud = true;
        save();
    }

    public static float clamp(float val, float min, float max) {
        return Math.max(min, Math.min(max, val));
    }

    /** Mot-clé contenu dans le nom de la classe du Screen GTS (insensible à la casse). */
    public String screenClassKeyword = "gts";

    /** Nom exact de la classe du Screen GTS (si connu, prioritaire sur screenClassKeyword). */
    public String exactScreenClassName = "";

    /**
     * Noms candidats pour le champ contenant la liste des offres dans le Screen GTS.
     * L'inspecteur teste ces noms, puis bascule en découverte automatique sur tous les champs Collection/List/Array.
     */
    public String[] listingsFieldCandidates = new String[]{
            "listings", "offers", "entries", "items", "displayedListings", "cards", " listingWidgets", "gtsListings"
    };

    /** Noms candidats pour les coordonnées X/Y et dimensions d'une carte d'annonce. */
    public String[] xFieldCandidates = new String[]{"x", "posX", "renderX", "left", "cardX"};
    public String[] yFieldCandidates = new String[]{"y", "posY", "renderY", "top", "cardY"};
    public String[] widthFieldCandidates = new String[]{"width", "w", "cardWidth", "sizeX"};
    public String[] heightFieldCandidates = new String[]{"height", "h", "cardHeight", "sizeY"};

    /** Noms candidats pour le prix total, la quantité, le vendeur et l'ID unique de l'offre. */
    public String[] priceFieldCandidates = new String[]{"price", "totalPrice", "cost", "amount", "prix", "buyoutPrice"};
    public String[] quantityFieldCandidates = new String[]{"quantity", "count", "amount", "stackSize", "quantite"};
    public String[] listingIdFieldCandidates = new String[]{"id", "uuid", "listingId", "offerId", "listingUUID"};
    public String[] pokemonObjectFieldCandidates = new String[]{"pokemon", "mon", "pokemonData", "species"};

    public static GtsConfig get() {
        if (INSTANCE == null) {
            load();
        }
        return INSTANCE;
    }

    public static void load() {
        try {
            if (!Files.exists(CONFIG_DIR)) {
                Files.createDirectories(CONFIG_DIR);
            }
            if (Files.exists(CONFIG_FILE)) {
                try (Reader reader = Files.newBufferedReader(CONFIG_FILE, StandardCharsets.UTF_8)) {
                    INSTANCE = GSON.fromJson(reader, GtsConfig.class);
                }
            }
            if (INSTANCE == null) {
                INSTANCE = new GtsConfig();
                save();
            } else {
                INSTANCE.ensureLayoutsInitialized();
            }
        } catch (IOException e) {
            GtsTrackerClient.LOGGER.error("[GTS-Tracker] Impossible de charger config.json, utilisation des valeurs par défaut.", e);
            INSTANCE = new GtsConfig();
        }
    }

    public static void save() {
        try {
            if (!Files.exists(CONFIG_DIR)) {
                Files.createDirectories(CONFIG_DIR);
            }
            try (Writer writer = Files.newBufferedWriter(CONFIG_FILE, StandardCharsets.UTF_8)) {
                GSON.toJson(INSTANCE, writer);
            }
        } catch (IOException e) {
            GtsTrackerClient.LOGGER.error("[GTS-Tracker] Impossible de sauvegarder config.json.", e);
        }
    }

    public static Path getConfigDir() {
        return CONFIG_DIR;
    }
}
