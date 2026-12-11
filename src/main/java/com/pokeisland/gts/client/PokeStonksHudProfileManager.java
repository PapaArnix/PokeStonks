package com.pokeisland.gts.client;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.pokeisland.gts.client.GtsConfig.HudLayout;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;

/**
 * Gestionnaire des profils/configurations de HUDs PokéStonks :
 * sauvegarde locale dans config/gts-chart-tracker/hud-profiles.json,
 * renommage, suppression et export/import par code partageable.
 */
public final class PokeStonksHudProfileManager {

    private static final Gson PRETTY_GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final Gson COMPACT_GSON = new Gson();
    private static final Path PROFILES_FILE = GtsConfig.getConfigDir().resolve("hud-profiles.json");
    private static final String SHARE_PREFIX = "POKESTONKS-HUD:";

    private static ProfileStore STORE;

    private PokeStonksHudProfileManager() {}

    public static class ProfileStore {
        public String activeProfile = "Défaut";
        public List<HudProfile> profiles = new ArrayList<>();
    }

    public static class HudProfile {
        public String name;
        public long updatedAt;
        public HudProfileData data;

        public HudProfile() {}

        public HudProfile(String name, long updatedAt, HudProfileData data) {
            this.name = name;
            this.updatedAt = updatedAt;
            this.data = data;
        }
    }

    public static class SharePayload {
        public String format = "POKESTONKS_HUD_V1";
        public String name;
        public HudProfileData data;

        public SharePayload() {}

        public SharePayload(String name, HudProfileData data) {
            this.name = name;
            this.data = data;
        }
    }

    public static class HudProfileData {
        public HudLayout timerLayout;
        public HudLayout legendsLayout;
        public HudLayout bigTimerLayout;
        public HudLayout missionsLayout;
        public HudLayout passQuestsLayout;
        public HudLayout questAlertLayout;
        public HudLayout equipmentLayout;
        public HudLayout trainerXpLayout;
        public HudLayout pokedexLayout;
        public HudLayout pokeHuntLayout;
        public HudLayout fpsCpsLayout;
        public HudLayout minimapLayout;
        public HudLayout eggHatchLayout;
        public HudLayout radarAlertLayout;
        public HudLayout raidAlertLayout;
        public HudLayout evoAlertLayout;
        public HudLayout moneyLayout;
        public HudLayout partySelectorLayout;
        public HudLayout pmLayout;
        public HudLayout pmAlertLayout;
        public HudLayout gtsAlertsLayout;
        public HudLayout updateAlertLayout;
        public boolean partySelectorHorizontal;
        public HudLayout battleAllyLayout;
        public HudLayout battleEnemyLayout;
        public HudLayout battleLogLayout;
        public HudLayout battleMenuLayout;
        public boolean showPriceInItemLore = true;
        public boolean showLegendaryTimerHud = true;
        public boolean showQuestsHud = true;
        public boolean hideNonCombatHudsInBattle = false;
        public String themeId = "GTS_BLUE";

        public static HudProfileData captureFromConfig(GtsConfig cfg) {
            cfg.ensureLayoutsInitialized();
            HudProfileData d = new HudProfileData();
            d.timerLayout = copyLayout(cfg.timerLayout);
            d.legendsLayout = copyLayout(cfg.legendsLayout);
            d.bigTimerLayout = copyLayout(cfg.bigTimerLayout);
            d.missionsLayout = copyLayout(cfg.missionsLayout);
            d.passQuestsLayout = copyLayout(cfg.passQuestsLayout);
            d.questAlertLayout = copyLayout(cfg.questAlertLayout);
            d.equipmentLayout = copyLayout(cfg.equipmentLayout);
            d.trainerXpLayout = copyLayout(cfg.trainerXpLayout);
            d.pokedexLayout = copyLayout(cfg.pokedexLayout);
            d.pokeHuntLayout = copyLayout(cfg.pokeHuntLayout);
            d.fpsCpsLayout = copyLayout(cfg.fpsCpsLayout);
            d.minimapLayout = copyLayout(cfg.minimapLayout);
            d.eggHatchLayout = copyLayout(cfg.eggHatchLayout);
            d.radarAlertLayout = copyLayout(cfg.radarAlertLayout);
            d.raidAlertLayout = copyLayout(cfg.raidAlertLayout);
            d.evoAlertLayout = copyLayout(cfg.evoAlertLayout);
            d.moneyLayout = copyLayout(cfg.moneyLayout);
            d.partySelectorLayout = copyLayout(cfg.partySelectorLayout);
            d.pmLayout = copyLayout(cfg.pmLayout);
            d.pmAlertLayout = copyLayout(cfg.pmAlertLayout);
            d.gtsAlertsLayout = copyLayout(cfg.gtsAlertsLayout);
            d.updateAlertLayout = copyLayout(cfg.updateAlertLayout);
            d.partySelectorHorizontal = cfg.partySelectorHorizontal;
            d.battleAllyLayout = copyLayout(cfg.battleAllyLayout);
            d.battleEnemyLayout = copyLayout(cfg.battleEnemyLayout);
            d.battleLogLayout = copyLayout(cfg.battleLogLayout);
            d.battleMenuLayout = copyLayout(cfg.battleMenuLayout);
            d.showPriceInItemLore = cfg.showPriceInItemLore;
            d.showLegendaryTimerHud = cfg.showLegendaryTimerHud;
            d.showQuestsHud = cfg.showQuestsHud;
            d.hideNonCombatHudsInBattle = cfg.hideNonCombatHudsInBattle;
            d.themeId = cfg.themeId;
            return d;
        }

        public void applyToConfig(GtsConfig cfg) {
            ensureDefaults();
            cfg.timerLayout = copyLayout(timerLayout);
            cfg.legendsLayout = copyLayout(legendsLayout);
            cfg.bigTimerLayout = copyLayout(bigTimerLayout);
            cfg.missionsLayout = copyLayout(missionsLayout);
            cfg.passQuestsLayout = copyLayout(passQuestsLayout);
            cfg.questAlertLayout = copyLayout(questAlertLayout);
            cfg.equipmentLayout = copyLayout(equipmentLayout);
            cfg.trainerXpLayout = copyLayout(trainerXpLayout);
            cfg.pokedexLayout = copyLayout(pokedexLayout);
            cfg.pokeHuntLayout = copyLayout(pokeHuntLayout);
            cfg.fpsCpsLayout = copyLayout(fpsCpsLayout);
            cfg.minimapLayout = copyLayout(minimapLayout);
            cfg.eggHatchLayout = copyLayout(eggHatchLayout);
            cfg.radarAlertLayout = copyLayout(radarAlertLayout);
            cfg.raidAlertLayout = copyLayout(raidAlertLayout);
            cfg.evoAlertLayout = copyLayout(evoAlertLayout);
            cfg.moneyLayout = copyLayout(moneyLayout);
            cfg.partySelectorLayout = copyLayout(partySelectorLayout);
            cfg.pmLayout = copyLayout(pmLayout);
            cfg.pmAlertLayout = copyLayout(pmAlertLayout);
            cfg.gtsAlertsLayout = copyLayout(gtsAlertsLayout);
            cfg.updateAlertLayout = copyLayout(updateAlertLayout);
            cfg.partySelectorHorizontal = partySelectorHorizontal;
            cfg.battleAllyLayout = copyLayout(battleAllyLayout);
            cfg.battleEnemyLayout = copyLayout(battleEnemyLayout);
            cfg.battleLogLayout = copyLayout(battleLogLayout);
            cfg.battleMenuLayout = copyLayout(battleMenuLayout);
            cfg.showPriceInItemLore = showPriceInItemLore;
            cfg.showLegendaryTimerHud = showLegendaryTimerHud;
            cfg.showQuestsHud = showQuestsHud;
            cfg.hideNonCombatHudsInBattle = hideNonCombatHudsInBattle;
            if (themeId != null && !themeId.isBlank()) cfg.themeId = themeId;
            cfg.ensureLayoutsInitialized();
            GtsConfig.save();
        }

        public void ensureDefaults() {
            timerLayout = sanitizeLayout(timerLayout, true, 1.0f, 0.0f, 1.0f);
            legendsLayout = sanitizeLayout(legendsLayout, true, 1.0f, 0.09f, 0.9f);
            bigTimerLayout = sanitizeLayout(bigTimerLayout, true, 0.5f, 0.16f, 1.0f);
            missionsLayout = sanitizeLayout(missionsLayout, true, 1.0f, 0.56f, 0.9f);
            passQuestsLayout = sanitizeLayout(passQuestsLayout, true, 0.0f, 0.42f, 0.9f);
            questAlertLayout = sanitizeLayout(questAlertLayout, true, 0.5f, 0.28f, 1.0f);
            equipmentLayout = sanitizeLayout(equipmentLayout, true, 0.0f, 0.92f, 0.95f);
            trainerXpLayout = sanitizeLayout(trainerXpLayout, true, 0.0f, 0.15f, 0.95f);
            pokedexLayout = sanitizeLayout(pokedexLayout, true, 0.0f, 0.26f, 0.95f);
            pokeHuntLayout = sanitizeLayout(pokeHuntLayout, true, 0.5f, 0.01f, 0.95f);
            fpsCpsLayout = sanitizeLayout(fpsCpsLayout, true, 0.0f, 0.01f, 0.95f);
            minimapLayout = sanitizeLayout(minimapLayout, true, 1.0f, 0.96f, 1.0f);
            eggHatchLayout = sanitizeLayout(eggHatchLayout, true, 0.0f, 0.72f, 0.95f);
            radarAlertLayout = sanitizeLayout(radarAlertLayout, true, 0.5f, 0.10f, 1.0f);
            raidAlertLayout = sanitizeLayout(raidAlertLayout, true, 0.5f, 0.20f, 1.0f);
            evoAlertLayout = sanitizeLayout(evoAlertLayout, true, 0.5f, 0.82f, 1.0f);
            moneyLayout = sanitizeLayout(moneyLayout, true, 0.0f, 0.09f, 0.95f);
            partySelectorLayout = sanitizeLayout(partySelectorLayout, true, 0.0f, 0.50f, 0.95f);
            pmLayout = sanitizeLayout(pmLayout, true, 0.0f, 0.80f, 0.95f);
            pmAlertLayout = sanitizeLayout(pmAlertLayout, true, 0.5f, 0.14f, 1.0f);
            gtsAlertsLayout = sanitizeLayout(gtsAlertsLayout, true, 0.5f, 0.22f, 1.0f);
            updateAlertLayout = sanitizeLayout(updateAlertLayout, true, 0.5f, 0.04f, 1.0f);
            battleAllyLayout = sanitizeLayout(battleAllyLayout, true, 0.0f, 0.02f, 1.0f);
            battleEnemyLayout = sanitizeLayout(battleEnemyLayout, true, 1.0f, 0.02f, 1.0f);
            battleLogLayout = sanitizeLayout(battleLogLayout, true, 0.0f, 0.94f, 0.95f);
            battleMenuLayout = sanitizeLayout(battleMenuLayout, true, 1.0f, 0.98f, 1.0f);
        }

        private static HudLayout copyLayout(HudLayout src) {
            if (src == null) return new HudLayout();
            return new HudLayout(src.enabled, GtsConfig.clamp(src.x, 0.0f, 1.0f),
                    GtsConfig.clamp(src.y, 0.0f, 1.0f), GtsConfig.clamp(src.scale <= 0f ? 1.0f : src.scale, 0.5f, 1.75f));
        }

        private static HudLayout sanitizeLayout(HudLayout src, boolean defEn, float defX, float defY, float defScale) {
            if (src == null) return new HudLayout(defEn, defX, defY, defScale);
            return new HudLayout(src.enabled, GtsConfig.clamp(src.x, 0.0f, 1.0f),
                    GtsConfig.clamp(src.y, 0.0f, 1.0f), GtsConfig.clamp(src.scale <= 0f ? defScale : src.scale, 0.5f, 1.75f));
        }
    }

    private static ProfileStore getStore() {
        if (STORE == null) {
            load();
        }
        return STORE;
    }

    public static void load() {
        try {
            if (!Files.exists(GtsConfig.getConfigDir())) {
                Files.createDirectories(GtsConfig.getConfigDir());
            }
            if (Files.exists(PROFILES_FILE)) {
                try (Reader reader = Files.newBufferedReader(PROFILES_FILE, StandardCharsets.UTF_8)) {
                    STORE = PRETTY_GSON.fromJson(reader, ProfileStore.class);
                }
            }
        } catch (IOException e) {
            GtsTrackerClient.LOGGER.error("[PokéStonks] Impossible de charger hud-profiles.json.", e);
        }
        if (STORE == null) {
            STORE = new ProfileStore();
        }
        if (STORE.profiles == null) {
            STORE.profiles = new ArrayList<>();
        }
        if (STORE.profiles.isEmpty()) {
            STORE.profiles.add(new HudProfile("Défaut", System.currentTimeMillis(), HudProfileData.captureFromConfig(GtsConfig.get())));
            STORE.activeProfile = "Défaut";
            save();
        } else {
            for (HudProfile p : STORE.profiles) {
                if (p.data == null) {
                    p.data = HudProfileData.captureFromConfig(GtsConfig.get());
                } else {
                    p.data.ensureDefaults();
                }
                if (p.name == null || p.name.isBlank()) {
                    p.name = "Profil";
                }
            }
            if (findProfile(STORE.activeProfile) == null) {
                STORE.activeProfile = STORE.profiles.get(0).name;
            }
        }
    }

    public static void save() {
        try {
            if (!Files.exists(GtsConfig.getConfigDir())) {
                Files.createDirectories(GtsConfig.getConfigDir());
            }
            try (Writer writer = Files.newBufferedWriter(PROFILES_FILE, StandardCharsets.UTF_8)) {
                PRETTY_GSON.toJson(STORE, writer);
            }
        } catch (IOException e) {
            GtsTrackerClient.LOGGER.error("[PokéStonks] Impossible de sauvegarder hud-profiles.json.", e);
        }
    }

    public static List<HudProfile> getProfiles() {
        return getStore().profiles;
    }

    public static String getActiveProfileName() {
        return getStore().activeProfile;
    }

    public static HudProfile findProfile(String name) {
        if (name == null) return null;
        for (HudProfile p : getStore().profiles) {
            if (p.name != null && p.name.equalsIgnoreCase(name.trim())) {
                return p;
            }
        }
        return null;
    }

    public static HudProfile saveCurrentAsNew(String rawName) {
        ProfileStore store = getStore();
        String base = (rawName == null || rawName.isBlank()) ? "Nouveau Profil" : rawName.trim();
        if (base.length() > 28) base = base.substring(0, 28).trim();
        String unique = makeUniqueName(base, null);
        HudProfile created = new HudProfile(unique, System.currentTimeMillis(), HudProfileData.captureFromConfig(GtsConfig.get()));
        store.profiles.add(created);
        store.activeProfile = unique;
        save();
        return created;
    }

    public static HudProfile updateProfile(String name) {
        ProfileStore store = getStore();
        HudProfile p = findProfile(name);
        if (p == null) {
            return saveCurrentAsNew(name);
        }
        p.data = HudProfileData.captureFromConfig(GtsConfig.get());
        p.updatedAt = System.currentTimeMillis();
        store.activeProfile = p.name;
        save();
        return p;
    }

    public static boolean loadProfile(String name) {
        ProfileStore store = getStore();
        HudProfile p = findProfile(name);
        if (p == null || p.data == null) {
            return false;
        }
        p.data.applyToConfig(GtsConfig.get());
        store.activeProfile = p.name;
        save();
        return true;
    }

    public static String renameProfile(String oldName, String rawNewName) {
        ProfileStore store = getStore();
        HudProfile p = findProfile(oldName);
        if (p == null) return null;
        String clean = (rawNewName == null || rawNewName.isBlank()) ? p.name : rawNewName.trim();
        if (clean.length() > 28) clean = clean.substring(0, 28).trim();
        if (clean.equalsIgnoreCase(p.name)) {
            p.name = clean;
            if (store.activeProfile != null && store.activeProfile.equalsIgnoreCase(oldName)) {
                store.activeProfile = clean;
            }
            save();
            return clean;
        }
        String unique = makeUniqueName(clean, p);
        boolean wasActive = store.activeProfile != null && store.activeProfile.equalsIgnoreCase(p.name);
        p.name = unique;
        p.updatedAt = System.currentTimeMillis();
        if (wasActive) {
            store.activeProfile = unique;
        }
        save();
        return unique;
    }

    public static boolean deleteProfile(String name) {
        ProfileStore store = getStore();
        HudProfile target = findProfile(name);
        if (target == null) return false;
        store.profiles.remove(target);
        if (store.profiles.isEmpty()) {
            HudProfile def = new HudProfile("Défaut", System.currentTimeMillis(), HudProfileData.captureFromConfig(GtsConfig.get()));
            store.profiles.add(def);
            store.activeProfile = def.name;
        } else if (store.activeProfile != null && store.activeProfile.equalsIgnoreCase(target.name)) {
            store.activeProfile = store.profiles.get(0).name;
        }
        save();
        return true;
    }

    public static String exportProfileCode(String name) {
        HudProfile p = findProfile(name);
        HudProfileData data = (p != null && p.data != null) ? p.data : HudProfileData.captureFromConfig(GtsConfig.get());
        String exportName = (p != null && p.name != null) ? p.name : "PokéStonks";
        SharePayload payload = new SharePayload(exportName, data);
        String json = COMPACT_GSON.toJson(payload);
        String b64 = Base64.getEncoder().encodeToString(json.getBytes(StandardCharsets.UTF_8));
        return SHARE_PREFIX + b64;
    }

    public static HudProfile importProfileCode(String rawInput) {
        if (rawInput == null || rawInput.isBlank()) {
            throw new IllegalArgumentException("Presse-papiers vide.");
        }
        String trimmed = rawInput.trim();
        String json;
        if (trimmed.startsWith(SHARE_PREFIX)) {
            String b64 = trimmed.substring(SHARE_PREFIX.length()).replaceAll("\\s+", "");
            try {
                json = new String(Base64.getDecoder().decode(b64), StandardCharsets.UTF_8);
            } catch (IllegalArgumentException e) {
                throw new IllegalArgumentException("Code Base64 invalide.");
            }
        } else if (trimmed.startsWith("{")) {
            json = trimmed;
        } else {
            throw new IllegalArgumentException("Format invalide (attendu POKESTONKS-HUD:...).");
        }

        SharePayload payload;
        try {
            payload = COMPACT_GSON.fromJson(json, SharePayload.class);
        } catch (Exception e) {
            throw new IllegalArgumentException("JSON corrompu ou incompatible.");
        }

        HudProfileData importedData = null;
        String importedName = "Importé";
        if (payload != null && payload.data != null) {
            importedData = payload.data;
            if (payload.name != null && !payload.name.isBlank()) {
                importedName = payload.name.trim();
            }
        } else {
            try {
                HudProfileData direct = COMPACT_GSON.fromJson(json, HudProfileData.class);
                if (direct != null && (direct.timerLayout != null || direct.minimapLayout != null || direct.battleAllyLayout != null)) {
                    importedData = direct;
                }
            } catch (Exception ignored) {
            }
        }

        if (importedData == null) {
            throw new IllegalArgumentException("Aucune donnée de HUD trouvée.");
        }

        importedData.ensureDefaults();
        if (importedName.length() > 28) {
            importedName = importedName.substring(0, 28).trim();
        }
        String uniqueName = makeUniqueName(importedName, null);
        ProfileStore store = getStore();
        HudProfile created = new HudProfile(uniqueName, System.currentTimeMillis(), importedData);
        store.profiles.add(created);
        store.activeProfile = uniqueName;
        importedData.applyToConfig(GtsConfig.get());
        save();
        return created;
    }

    private static String makeUniqueName(String base, HudProfile ignore) {
        String candidate = base;
        int idx = 2;
        while (true) {
            boolean conflict = false;
            for (HudProfile p : getStore().profiles) {
                if (p != ignore && p.name != null && p.name.equalsIgnoreCase(candidate)) {
                    conflict = true;
                    break;
                }
            }
            if (!conflict) return candidate;
            candidate = base + " (" + idx + ")";
            idx++;
        }
    }
}
