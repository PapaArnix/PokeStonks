package com.pokeisland.gts.hud;

import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.MinecraftClient;
import net.minecraft.entity.EquipmentSlot;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import org.lwjgl.glfw.GLFW;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Properties;
import java.util.Set;
import java.util.TreeMap;
import java.util.HashSet;

/**
 * Tracker dédié aux 3 nouveaux HUDs joueur :
 * 1. Barre d'EXP de Dresseur (compatible avec config/pokehud-trainer-xp.properties + SyncDataManager + MenuVariables)
 * 2. Pourcentage & Progression du Pokédex du Serveur (SyncDataManager + Cobblemon ClientPokedexManager + MenuVariables)
 * 3. Armure équipée & Outil en main avec durabilité restante en chiffres.
 */
public final class PokeStonksPlayerTracker {

    private static final Path TRAINER_XP_FILE = FabricLoader.getInstance().getConfigDir().resolve("pokehud-trainer-xp.properties");
    public static final int TRAINER_MAX_LEVEL = 100;
    public static final int DEFAULT_NATIONAL_DEX_TOTAL = 1025;

    // =========================================================================
    // État Trainer XP (basé sur fr.geeko.pokehud.extras.TrainerXp)
    // =========================================================================

    public enum XpState {
        EXACT,
        ESTIMATED,
        CALIBRATING,
        MAX
    }

    public record TrainerXpInfo(
            int level,
            int prestige,
            long totalXp,
            boolean isMaxLevel,
            float globalProgress,
            float levelProgress,
            XpState state,
            long xpIntoLevel,
            long xpNeededForLevel
    ) {}

    private static final TreeMap<Integer, Long> LEARNED_THRESHOLDS = new TreeMap<>();
    private static final TreeMap<Integer, Long> NEED_PER_LEVEL = new TreeMap<>();
    private static boolean perLevelMode = false;
    private static boolean xpFileLoaded = false;
    private static int lastObservedLevel = -1;
    private static long lastObservedXp = -1L;

    // =========================================================================
    // État Pokédex du serveur
    // =========================================================================

    public record PokedexInfo(
            int caughtCount,
            int seenCount,
            int totalCount,
            double percent,
            String formattedPercent
    ) {}

    private static PokedexInfo cachedPokedexInfo = new PokedexInfo(0, 0, DEFAULT_NATIONAL_DEX_TOTAL, 0.0, "0.00%");
    private static long lastPokedexCheckAt = 0L;

    // =========================================================================
    // État Armure & Outil en main
    // =========================================================================

    public record SlotDurabilityEntry(
            String slotLabel,
            ItemStack stack,
            boolean damageable,
            int remainingDurability,
            int maxDurability,
            float durabilityRatio
    ) {}

    public record EquipmentInfo(
            List<SlotDurabilityEntry> armorSlots, // HEAD, CHEST, LEGS, FEET
            SlotDurabilityEntry mainHand,
            SlotDurabilityEntry offHand
    ) {
        public boolean hasAnyEquipment() {
            if (mainHand != null && !mainHand.stack().isEmpty()) return true;
            if (offHand != null && !offHand.stack().isEmpty()) return true;
            for (SlotDurabilityEntry a : armorSlots) {
                if (!a.stack().isEmpty()) return true;
            }
            return false;
        }
    }

    // =========================================================================
    // Ponts de réflexion mis en cache
    // =========================================================================

    private static boolean syncReflectionChecked = false;
    private static Object syncDataManager;
    private static Method getCurrentDataMethod;
    private static Method trainerLevelMethod;
    private static Method trainerXpMethod;
    private static Method pokemonCaughtMethod;
    private static Method pokedexPercentMethod;
    private static Method huntSpeciesMethod;
    private static Method huntRaritiesMethod;
    private static Method huntResetFormattedMethod;
    private static Method serverNameMethod;
    private static Method balanceMethod;
    private static Method formattedBalanceMethod;
    private static Method gemsBalanceMethod;

    public record MoneyInfo(
            double balance,
            String formattedBalance,
            double gemsBalance,
            boolean hasData
    ) {}

    private static MoneyInfo cachedMoneyInfo = new MoneyInfo(0.0, "0 $", 0.0, false);
    private static long lastMoneyCheckAt = 0L;

    // =========================================================================
    // État Chasse aux Pokémon (PokéHunt) & FPS / CPS
    // =========================================================================

    public record HuntEntry(
            String rawSpecies,
            String displayName,
            String rarity,
            int rarityColor,
            ItemStack icon
    ) {}

    public record HuntInfo(
            List<HuntEntry> entries,
            String resetTimer
    ) {}

    private static HuntInfo cachedHuntInfo = new HuntInfo(List.of(), "");
    private static long lastHuntCheckAt = 0L;
    private static final Map<String, ItemStack> SPECIES_ICON_CACHE = new HashMap<>();
    private static final Map<String, String> SPECIES_NAME_CACHE = new HashMap<>();

    private static boolean huntIconReflectionChecked = false;
    private static Method speciesLookupFindMethod;
    private static Method appearanceDecodeMethod;
    private static Method appearanceSpeciesMethod;
    private static Object pokemonItemCompanion;
    private static Method pokemonItemFromSpeciesMethod;
    private static Method speciesTranslatedNameMethod;

    private static final Deque<Long> LEFT_CLICKS = new ArrayDeque<>();
    private static final Deque<Long> RIGHT_CLICKS = new ArrayDeque<>();
    private static boolean lastLeftDown = false;
    private static boolean lastRightDown = false;

    private static boolean varProvidersChecked = false;
    private static Object menuDataStoreInstance;
    private static Method menuDataStoreFindMethod;
    private static Method menuVariablesRawMethod;
    private static Method fancyMenuGetVariableMethod;
    private static Method fancyMenuGetValueMethod;

    private static boolean cobblemonReflectionChecked = false;
    private static Object cobblemonClientInstance;
    private static Method getClientPokedexDataMethod;
    private static Method getKnowledgeForSpeciesMethod;
    private static Method getHighestKnowledgeForSpeciesMethod;
    private static Method getSpeciesRecordsMethod;
    private static Object pokemonSpeciesInstance;
    private static Method getImplementedSpeciesMethod;
    private static Method getNationalPokedexNumberMethod;
    private static Method getResourceIdentifierMethod;

    private PokeStonksPlayerTracker() {}

    public static void init() {
        loadTrainerXpTable();
    }

    // =========================================================================
    // 1. Calcul de la Barre d'EXP de Dresseur
    // =========================================================================

    public static TrainerXpInfo getTrainerXpInfo(boolean preview) {
        if (!xpFileLoaded) {
            loadTrainerXpTable();
        }

        int level = -1;
        long xp = -1L;
        int prestige = 0;

        initSyncReflection();
        if (syncDataManager != null && getCurrentDataMethod != null) {
            try {
                Object data = getCurrentDataMethod.invoke(syncDataManager);
                if (data != null) {
                    if (trainerLevelMethod != null) {
                        level = (int) trainerLevelMethod.invoke(data);
                    }
                    if (trainerXpMethod != null) {
                        xp = (long) trainerXpMethod.invoke(data);
                    }
                }
            } catch (Throwable ignored) {
            }
        }

        // Fallback via variables serveur si SyncDataManager n'a pas encore synchronisé
        if (level <= 0) {
            String lvlVar = readVariable("pokeisland_trainer_level");
            if (lvlVar == null || lvlVar.isBlank()) {
                lvlVar = readVariable("joueur_niveau");
            }
            level = parseIntSafe(lvlVar, -1);
        }
        if (xp < 0L) {
            String xpVar = readVariable("pokeisland_trainer_xp");
            xp = parseLongSafe(xpVar, -1L);
        }
        String prestVar = readVariable("pokeisland_trainer_prestige");
        prestige = Math.max(0, parseIntSafe(prestVar, 0));

        if (level <= 0) {
            if (preview) {
                return new TrainerXpInfo(31, 0, 110376L, false, 0.31f, 0.634f, XpState.EXACT, 4350L, 6859L);
            }
            return null;
        }
        if (xp < 0L) {
            xp = 0L;
        }

        observeTrainerXp(level, xp);

        float globalProgress = Math.max(0.0f, Math.min(1.0f, level / (float) TRAINER_MAX_LEVEL));

        if (level >= TRAINER_MAX_LEVEL) {
            return new TrainerXpInfo(level, prestige, xp, true, 1.0f, 1.0f, XpState.MAX, 0L, 0L);
        }

        if (perLevelMode) {
            Long need = NEED_PER_LEVEL.get(level);
            XpState state = XpState.EXACT;
            if (need == null) {
                Map.Entry<Integer, Long> entry = NEED_PER_LEVEL.floorEntry(level);
                if (entry == null) {
                    entry = NEED_PER_LEVEL.ceilingEntry(level);
                }
                if (entry == null) {
                    return new TrainerXpInfo(level, prestige, xp, false, globalProgress, globalProgress, XpState.CALIBRATING, xp, 0L);
                }
                need = entry.getValue();
                state = XpState.ESTIMATED;
            }
            long validNeed = Math.max(1L, need);
            long clampedInto = Math.min(xp, validNeed);
            float progress = Math.min(1.0f, (float) xp / (float) validNeed);
            return new TrainerXpInfo(level, prestige, xp, false, globalProgress, progress, state, clampedInto, validNeed);
        }

        Long startThreshold = getThreshold(level);
        Long nextThreshold = getThreshold(level + 1);
        XpState state = XpState.EXACT;

        if (startThreshold == null || nextThreshold == null) {
            long[] estimated = estimateThresholds(level);
            if (estimated == null) {
                return new TrainerXpInfo(level, prestige, xp, false, globalProgress, globalProgress, XpState.CALIBRATING, xp, 0L);
            }
            if (startThreshold == null) startThreshold = estimated[0];
            if (nextThreshold == null) nextThreshold = estimated[1];
            state = XpState.ESTIMATED;
        }

        // Si l'XP actuelle dépasse déjà l'estimation du palier suivant, on ajuste dynamiquement la borne
        if (xp >= nextThreshold && state == XpState.ESTIMATED) {
            long step = Math.max(1000L, nextThreshold - startThreshold);
            nextThreshold = xp + Math.max(500L, step / 4L);
        }

        long span = Math.max(1L, nextThreshold - startThreshold);
        long into = Math.max(0L, Math.min(span, xp - startThreshold));
        float progress = Math.max(0.0f, Math.min(1.0f, (float) into / (float) span));
        return new TrainerXpInfo(level, prestige, xp, false, globalProgress, progress, state, into, span);
    }

    private static void observeTrainerXp(int level, long xp) {
        if (lastObservedLevel > 0 && level == lastObservedLevel + 1 && lastObservedXp >= 0L) {
            if (xp >= lastObservedXp && !perLevelMode && !LEARNED_THRESHOLDS.containsKey(level)) {
                LEARNED_THRESHOLDS.put(level, (lastObservedXp + 1L + xp) / 2L);
                saveTrainerXpTable();
            } else if (xp < lastObservedXp) {
                perLevelMode = true;
                NEED_PER_LEVEL.put(lastObservedLevel, lastObservedXp + xp);
                saveTrainerXpTable();
            }
        }
        lastObservedLevel = level;
        lastObservedXp = xp;
    }

    private static Long getThreshold(int level) {
        if (level <= 1) return 0L;
        return LEARNED_THRESHOLDS.get(level);
    }

    private static long[] estimateThresholds(int level) {
        TreeMap<Integer, Long> known = new TreeMap<>(LEARNED_THRESHOLDS);
        known.put(1, 0L);

        Map.Entry<Integer, Long> floor = known.floorEntry(level);
        if (floor == null || floor.getKey() <= 1) {
            // Si le joueur est à un niveau inférieur aux niveaux appris (ex: < 17), on utilise les 2 premiers points connus
            Map.Entry<Integer, Long> first = known.higherEntry(1);
            if (first == null) return null;
            double avgSlope = (double) first.getValue() / Math.max(1, first.getKey() - 1);
            long estStart = Math.round(avgSlope * (level - 1));
            long estNext = Math.round(avgSlope * level);
            return new long[]{Math.max(0L, estStart), Math.max(100L, estNext)};
        }

        Map.Entry<Integer, Long> lower = known.lowerEntry(floor.getKey());
        if (lower == null) return null;

        double slope = (double) (floor.getValue() - lower.getValue()) / (double) (floor.getKey() - lower.getKey());
        if (slope <= 0.0) return null;

        long estStart = Math.round(floor.getValue() + slope * (level - floor.getKey()));
        Map.Entry<Integer, Long> higher = known.higherEntry(level);
        long estNext;
        if (higher != null) {
            estNext = Math.round(estStart + (double) (higher.getValue() - estStart) / (double) (higher.getKey() - level));
        } else {
            estNext = Math.round(estStart + slope);
        }
        return new long[]{estStart, estNext};
    }

    private static void loadTrainerXpTable() {
        xpFileLoaded = true;
        if (!Files.exists(TRAINER_XP_FILE)) {
            return;
        }
        try (BufferedReader reader = Files.newBufferedReader(TRAINER_XP_FILE, StandardCharsets.UTF_8)) {
            Properties props = new Properties();
            props.load(reader);
            perLevelMode = "level".equalsIgnoreCase(props.getProperty("mode"));
            for (String key : props.stringPropertyNames()) {
                try {
                    if (key.startsWith("level.")) {
                        int lvl = Integer.parseInt(key.substring(6).trim());
                        long val = Long.parseLong(props.getProperty(key).trim());
                        LEARNED_THRESHOLDS.put(lvl, val);
                    } else if (key.startsWith("need.")) {
                        int lvl = Integer.parseInt(key.substring(5).trim());
                        long val = Long.parseLong(props.getProperty(key).trim());
                        NEED_PER_LEVEL.put(lvl, val);
                    }
                } catch (NumberFormatException ignored) {
                }
            }
        } catch (Exception ignored) {
        }
    }

    private static void saveTrainerXpTable() {
        try {
            Properties props = new Properties();
            LEARNED_THRESHOLDS.forEach((k, v) -> props.setProperty("level." + k, String.valueOf(v)));
            NEED_PER_LEVEL.forEach((k, v) -> props.setProperty("need." + k, String.valueOf(v)));
            props.setProperty("mode", perLevelMode ? "level" : "total");
            try (BufferedWriter writer = Files.newBufferedWriter(TRAINER_XP_FILE, StandardCharsets.UTF_8)) {
                props.store(writer, "XP totale relevee au passage de chaque niveau de dresseur (appris automatiquement)");
            }
        } catch (Exception ignored) {
        }
    }

    // =========================================================================
    // 2. Calcul du Pourcentage & Progression du Pokédex du Serveur
    // =========================================================================

    public static PokedexInfo getPokedexInfo(boolean preview) {
        long now = System.currentTimeMillis();
        if (now - lastPokedexCheckAt > 1000L) {
            lastPokedexCheckAt = now;
            cachedPokedexInfo = computePokedexInfo();
        }
        if (cachedPokedexInfo.caughtCount() <= 0 && cachedPokedexInfo.percent() <= 0.0 && preview) {
            return new PokedexInfo(412, 580, DEFAULT_NATIONAL_DEX_TOTAL, 40.20, "40.20%");
        }
        return cachedPokedexInfo;
    }

    private static PokedexInfo computePokedexInfo() {
        int syncCaught = -1;
        double syncPercent = -1.0;

        initSyncReflection();
        if (syncDataManager != null && getCurrentDataMethod != null) {
            try {
                Object data = getCurrentDataMethod.invoke(syncDataManager);
                if (data != null) {
                    if (pokemonCaughtMethod != null) {
                        syncCaught = (int) pokemonCaughtMethod.invoke(data);
                    }
                    if (pokedexPercentMethod != null) {
                        syncPercent = (double) pokedexPercentMethod.invoke(data);
                    }
                }
            } catch (Throwable ignored) {
            }
        }

        if (syncCaught < 0) {
            syncCaught = parseIntSafe(readVariable("pokeisland_pokemon_caught"), -1);
            if (syncCaught < 0) {
                syncCaught = parseIntSafe(readVariable("joueur_pokemon"), -1);
            }
        }

        String rawPercentVar = readVariable("pokeisland_pokedex_percent");
        if (syncPercent < 0.0 && rawPercentVar != null && !rawPercentVar.isBlank()) {
            syncPercent = parseDoubleSafe(rawPercentVar, -1.0);
        }

        // Lecture depuis le ClientPokedexManager de Cobblemon en complément
        int cobblemonCaught = 0;
        int cobblemonSeen = 0;
        int cobblemonTotal = 0;

        initCobblemonReflection();
        if (cobblemonClientInstance != null && getClientPokedexDataMethod != null
                && pokemonSpeciesInstance != null && getImplementedSpeciesMethod != null) {
            try {
                Object pokedexManager = getClientPokedexDataMethod.invoke(cobblemonClientInstance);
                Collection<?> implemented = (Collection<?>) getImplementedSpeciesMethod.invoke(pokemonSpeciesInstance);
                if (pokedexManager != null && implemented != null && !implemented.isEmpty()) {
                    Set<Integer> uniqueDexNums = new HashSet<>();
                    Set<Integer> caughtDexNums = new HashSet<>();
                    Set<Integer> seenDexNums = new HashSet<>();

                    for (Object species : implemented) {
                        if (species == null) continue;
                        int dexNum = (int) getNationalPokedexNumberMethod.invoke(species);
                        if (dexNum < 1 || dexNum > DEFAULT_NATIONAL_DEX_TOTAL) continue;
                        uniqueDexNums.add(dexNum);

                        Object resId = getResourceIdentifierMethod.invoke(species);
                        if (resId != null) {
                            Object knowledge = getKnowledgeForSpeciesMethod.invoke(pokedexManager, resId);
                            if (knowledge != null) {
                                String kName = knowledge.toString();
                                if ("CAUGHT".equalsIgnoreCase(kName)) {
                                    caughtDexNums.add(dexNum);
                                    seenDexNums.add(dexNum);
                                } else if (!"NONE".equalsIgnoreCase(kName)) {
                                    seenDexNums.add(dexNum);
                                }
                            }
                        }
                    }

                    cobblemonTotal = uniqueDexNums.size();
                    cobblemonCaught = caughtDexNums.size();
                    cobblemonSeen = seenDexNums.size();
                }
            } catch (Throwable ignored) {
            }
        }

        // Priorité absolue aux valeurs synchronisées par le serveur PokeIsland (SyncedPlayerData)
        int finalCaught = syncCaught >= 0 ? syncCaught : cobblemonCaught;
        int finalSeen = Math.max(finalCaught, cobblemonSeen);
        int finalTotal = cobblemonTotal > 0 ? cobblemonTotal : DEFAULT_NATIONAL_DEX_TOTAL;

        double finalPercent;
        String formattedPct;
        if (syncPercent >= 0.0) {
            finalPercent = Math.max(0.0, Math.min(100.0, syncPercent));
            if (rawPercentVar != null && !rawPercentVar.isBlank()) {
                String cleanVar = rawPercentVar.trim();
                formattedPct = cleanVar.endsWith("%") ? cleanVar : (cleanVar + "%");
            } else {
                // Même formatage que FancyMenuSyncAdapter : String.format("%.2f", data.pokedexPercent())
                formattedPct = String.format("%.2f%%", finalPercent);
            }
            if (finalPercent > 0.0 && finalCaught > 0) {
                finalTotal = Math.max(finalCaught, (int) Math.round((finalCaught * 100.0) / finalPercent));
            }
        } else if (finalTotal > 0) {
            finalPercent = Math.min(100.0, (finalCaught * 100.0) / (double) finalTotal);
            formattedPct = String.format("%.2f%%", finalPercent);
        } else {
            finalPercent = 0.0;
            formattedPct = "0.00%";
        }

        return new PokedexInfo(finalCaught, finalSeen, finalTotal, finalPercent, formattedPct);
    }

    // =========================================================================
    // 3. Lecture de l'Armure & de l'Outil en main (Durabilité en chiffre)
    // =========================================================================

    private static EquipmentInfo cachedEquipmentInfo = new EquipmentInfo(List.of(), null, null);
    private static long lastEquipmentAtMs = 0L;

    public static EquipmentInfo getEquipmentInfo() {
        long now = System.currentTimeMillis();
        if (now - lastEquipmentAtMs < 100L) {
            return cachedEquipmentInfo;
        }
        MinecraftClient client = MinecraftClient.getInstance();
        PlayerEntity player = client != null ? client.player : null;
        if (player == null) {
            cachedEquipmentInfo = new EquipmentInfo(List.of(), null, null);
            lastEquipmentAtMs = now;
            return cachedEquipmentInfo;
        }

        List<SlotDurabilityEntry> armors = new ArrayList<>(4);
        armors.add( inspectStack("Casque", player.getEquippedStack(EquipmentSlot.HEAD)) );
        armors.add( inspectStack("Plastron", player.getEquippedStack(EquipmentSlot.CHEST)) );
        armors.add( inspectStack("Jambières", player.getEquippedStack(EquipmentSlot.LEGS)) );
        armors.add( inspectStack("Bottes", player.getEquippedStack(EquipmentSlot.FEET)) );

        SlotDurabilityEntry mainHand = inspectStack("Main", player.getMainHandStack());
        SlotDurabilityEntry offHand = inspectStack("2e Main", player.getOffHandStack());

        cachedEquipmentInfo = new EquipmentInfo(armors, mainHand, offHand);
        lastEquipmentAtMs = now;
        return cachedEquipmentInfo;
    }

    private static SlotDurabilityEntry inspectStack(String label, ItemStack stack) {
        if (stack == null || stack.isEmpty()) {
            return new SlotDurabilityEntry(label, ItemStack.EMPTY, false, 0, 0, 0.0f);
        }
        int maxDmg = stack.getMaxDamage();
        if (maxDmg > 0 && stack.isDamageable()) {
            int dmg = stack.getDamage();
            int rem = Math.max(0, maxDmg - dmg);
            float ratio = Math.max(0.0f, Math.min(1.0f, (float) rem / (float) maxDmg));
            return new SlotDurabilityEntry(label, stack, true, rem, maxDmg, ratio);
        }
        return new SlotDurabilityEntry(label, stack, false, stack.getCount(), stack.getMaxCount(), 1.0f);
    }

    // =========================================================================
    // Utilitaires de réflexion & parsing
    // =========================================================================

    private static void initSyncReflection() {
        if (syncReflectionChecked) return;
        syncReflectionChecked = true;
        try {
            Class<?> sdmClass = Class.forName("fr.pokeisland.client.sync.SyncDataManager");
            syncDataManager = sdmClass.getMethod("getInstance").invoke(null);
            getCurrentDataMethod = sdmClass.getMethod("getCurrentData");

            Class<?> spdClass = Class.forName("fr.pokeisland.common.sync.SyncedPlayerData");
            trainerLevelMethod = spdClass.getMethod("trainerLevel");
            trainerXpMethod = spdClass.getMethod("trainerXp");
            pokemonCaughtMethod = spdClass.getMethod("pokemonCaught");
            pokedexPercentMethod = spdClass.getMethod("pokedexPercent");
            try {
                huntSpeciesMethod = spdClass.getMethod("huntSpecies");
                huntRaritiesMethod = spdClass.getMethod("huntRarities");
                huntResetFormattedMethod = spdClass.getMethod("getFormattedHuntResetTime");
                serverNameMethod = spdClass.getMethod("serverName");
                balanceMethod = spdClass.getMethod("balance");
                formattedBalanceMethod = spdClass.getMethod("getFormattedBalance");
                gemsBalanceMethod = spdClass.getMethod("gemsBalance");
            } catch (Throwable ignored) {
            }
        } catch (Throwable ignored) {
        }
    }

    private static void initCobblemonReflection() {
        if (cobblemonReflectionChecked) return;
        cobblemonReflectionChecked = true;
        try {
            Class<?> ccClass = Class.forName("com.cobblemon.mod.common.client.CobblemonClient");
            Field instField = ccClass.getField("INSTANCE");
            cobblemonClientInstance = instField.get(null);
            getClientPokedexDataMethod = ccClass.getMethod("getClientPokedexData");

            Class<?> cpmClass = Class.forName("com.cobblemon.mod.common.api.storage.player.client.ClientPokedexManager");
            Class<?> idClass = net.minecraft.util.Identifier.class;
            getKnowledgeForSpeciesMethod = cpmClass.getMethod("getKnowledgeForSpecies", idClass);
            try {
                getHighestKnowledgeForSpeciesMethod = cpmClass.getMethod("getHighestKnowledgeForSpecies", idClass);
            } catch (Throwable ignored) {
            }
            try {
                getSpeciesRecordsMethod = cpmClass.getMethod("getSpeciesRecords");
            } catch (Throwable ignored) {
            }

            Class<?> psClass = Class.forName("com.cobblemon.mod.common.api.pokemon.PokemonSpecies");
            Field psInstField = psClass.getField("INSTANCE");
            pokemonSpeciesInstance = psInstField.get(null);
            getImplementedSpeciesMethod = psClass.getMethod("getImplemented");

            Class<?> speciesClass = Class.forName("com.cobblemon.mod.common.pokemon.Species");
            getNationalPokedexNumberMethod = speciesClass.getMethod("getNationalPokedexNumber");
            getResourceIdentifierMethod = speciesClass.getMethod("getResourceIdentifier");
        } catch (Throwable ignored) {
        }
    }

    private static String readVariable(String name) {
        if (!varProvidersChecked) {
            varProvidersChecked = true;
            try {
                Class<?> mdsClass = Class.forName("fr.pokeisland.client.menu.MenuDataStore");
                menuDataStoreInstance = mdsClass.getMethod("getInstance").invoke(null);
                menuDataStoreFindMethod = mdsClass.getMethod("find", String.class);
            } catch (Throwable ignored) {
            }
            try {
                Class<?> mvClass = Class.forName("fr.pokeisland.client.fancymenu.MenuVariables");
                menuVariablesRawMethod = mvClass.getMethod("raw", String.class);
            } catch (Throwable ignored) {
            }
            try {
                Class<?> vhClass = Class.forName("de.keksuccino.fancymenu.customization.variables.VariableHandler");
                fancyMenuGetVariableMethod = vhClass.getMethod("getVariable", String.class);
                Class<?> varClass = Class.forName("de.keksuccino.fancymenu.customization.variables.Variable");
                fancyMenuGetValueMethod = varClass.getMethod("getValue");
            } catch (Throwable ignored) {
            }
        }

        if (menuDataStoreInstance != null && menuDataStoreFindMethod != null) {
            try {
                Object optObj = menuDataStoreFindMethod.invoke(menuDataStoreInstance, name);
                if (optObj instanceof Optional<?> opt && opt.isPresent()) {
                    String val = opt.get().toString().trim();
                    if (!val.isEmpty()) return val;
                }
            } catch (Throwable ignored) {
            }
        }

        if (menuVariablesRawMethod != null) {
            try {
                Object rawObj = menuVariablesRawMethod.invoke(null, name);
                if (rawObj != null) {
                    String val = rawObj.toString().trim();
                    if (!val.isEmpty()) return val;
                }
            } catch (Throwable ignored) {
            }
        }

        if (fancyMenuGetVariableMethod != null && fancyMenuGetValueMethod != null) {
            try {
                Object varObj = fancyMenuGetVariableMethod.invoke(null, name);
                if (varObj != null) {
                    Object valObj = fancyMenuGetValueMethod.invoke(varObj);
                    if (valObj != null) {
                        String val = valObj.toString().trim();
                        if (!val.isEmpty()) return val;
                    }
                }
            } catch (Throwable ignored) {
            }
        }
        return null;
    }

    private static int parseIntSafe(String s, int fallback) {
        if (s == null || s.isBlank()) return fallback;
        try {
            String clean = s.replaceAll("[^0-9\\-]", "");
            return clean.isEmpty() ? fallback : Integer.parseInt(clean);
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    private static long parseLongSafe(String s, long fallback) {
        if (s == null || s.isBlank()) return fallback;
        try {
            String clean = s.replaceAll("[^0-9\\-]", "");
            return clean.isEmpty() ? fallback : Long.parseLong(clean);
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    private static double parseDoubleSafe(String s, double fallback) {
        if (s == null || s.isBlank()) return fallback;
        try {
            String clean = s.replace('%', ' ').replace(',', '.').trim();
            return Double.parseDouble(clean);
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    // =========================================================================
    // 4. Chasse aux Pokémon (PokéHunt)
    // =========================================================================

    public static HuntInfo getHuntInfo(boolean preview) {
        long now = System.currentTimeMillis();
        if (now - lastHuntCheckAt > 1000L) {
            lastHuntCheckAt = now;
            cachedHuntInfo = computeHuntInfo();
        }
        if (cachedHuntInfo.entries().isEmpty() && preview) {
            List<HuntEntry> sample = List.of(
                    new HuntEntry("pikachu", "Pikachu", "Commun", 0xFF4ADE80, resolveSpeciesIcon("pikachu")),
                    new HuntEntry("charizard", "Dracaufeu", "Rare", 0xFF60A5FA, resolveSpeciesIcon("charizard")),
                    new HuntEntry("gengar", "Ectoplasma", "Peu commun", 0xFFFBBF24, resolveSpeciesIcon("gengar")),
                    new HuntEntry("lucario", "Lucario", "Ultra Rare", 0xFFC084FC, resolveSpeciesIcon("lucario")),
                    new HuntEntry("eevee", "Évoli", "Commun", 0xFF4ADE80, resolveSpeciesIcon("eevee")),
                    new HuntEntry("dragonite", "Dracolosse", "Ultra Rare", 0xFFC084FC, resolveSpeciesIcon("dragonite"))
            );
            return new HuntInfo(sample, "42m 15s");
        }
        return cachedHuntInfo;
    }

    public static boolean isSpeciesUncaughtInPokedex(net.minecraft.util.Identifier speciesResId) {
        if (speciesResId == null) return false;
        initCobblemonReflection();
        if (cobblemonClientInstance == null || getClientPokedexDataMethod == null) {
            return false;
        }
        try {
            Object pokedexManager = getClientPokedexDataMethod.invoke(cobblemonClientInstance);
            if (pokedexManager == null) return false;

            if (getSpeciesRecordsMethod != null) {
                Object recObj = getSpeciesRecordsMethod.invoke(pokedexManager);
                if (recObj instanceof Map<?, ?> records && records.isEmpty() && cachedPokedexInfo.caughtCount() > 0) {
                    return false;
                }
            }

            Object knowledge = null;
            if (getHighestKnowledgeForSpeciesMethod != null) {
                knowledge = getHighestKnowledgeForSpeciesMethod.invoke(pokedexManager, speciesResId);
            } else if (getKnowledgeForSpeciesMethod != null) {
                knowledge = getKnowledgeForSpeciesMethod.invoke(pokedexManager, speciesResId);
            }
            return knowledge == null || !"CAUGHT".equalsIgnoreCase(knowledge.toString());
        } catch (Throwable t) {
            return false;
        }
    }

    public static boolean isSpeciesInActiveHunt(String speciesKey, String displayName) {
        HuntInfo info = cachedHuntInfo;
        if (info == null || info.entries().isEmpty()) {
            info = getHuntInfo(false);
        }
        if (info == null || info.entries().isEmpty()) {
            return false;
        }
        for (HuntEntry e : info.entries()) {
            if (speciesKey != null && !speciesKey.isEmpty() && speciesKey.equalsIgnoreCase(e.rawSpecies())) {
                return true;
            }
            if (displayName != null && !displayName.isEmpty() && displayName.equalsIgnoreCase(e.displayName())) {
                return true;
            }
        }
        return false;
    }

    @SuppressWarnings("unchecked")
    private static HuntInfo computeHuntInfo() {
        List<String> speciesList = null;
        List<String> raritiesList = null;
        String resetTimer = "";

        initSyncReflection();
        if (syncDataManager != null && getCurrentDataMethod != null) {
            try {
                Object data = getCurrentDataMethod.invoke(syncDataManager);
                if (data != null) {
                    if (huntSpeciesMethod != null) {
                        Object spObj = huntSpeciesMethod.invoke(data);
                        if (spObj instanceof List<?> list) {
                            speciesList = (List<String>) list;
                        }
                    }
                    if (huntRaritiesMethod != null) {
                        Object rarObj = huntRaritiesMethod.invoke(data);
                        if (rarObj instanceof List<?> list) {
                            raritiesList = (List<String>) list;
                        }
                    }
                    if (huntResetFormattedMethod != null) {
                        Object tObj = huntResetFormattedMethod.invoke(data);
                        if (tObj != null) {
                            resetTimer = tObj.toString().trim();
                        }
                    }
                }
            } catch (Throwable ignored) {
            }
        }

        if (resetTimer.isEmpty()) {
            String tVar = readVariable("pokeisland_hunt_reset_time");
            if (tVar != null) resetTimer = tVar.trim();
        }

        List<HuntEntry> entries = new ArrayList<>();
        if (speciesList != null && !speciesList.isEmpty()) {
            for (int i = 0; i < speciesList.size(); i++) {
                String raw = speciesList.get(i);
                if (raw == null || raw.isBlank()) continue;
                String rarity = (raritiesList != null && i < raritiesList.size() && raritiesList.get(i) != null)
                        ? raritiesList.get(i).replaceAll("(?i)[§&][0-9A-FK-OR]", "").trim()
                        : "Commun";
                String cleanSpecies = extractSpeciesKey(raw);
                String name = resolveSpeciesName(cleanSpecies);
                ItemStack icon = resolveSpeciesIcon(cleanSpecies);
                entries.add(new HuntEntry(cleanSpecies, name, rarity, huntRarityColor(rarity), icon));
            }
        } else {
            // Fallback via variables pokeisland_hunt_species_1..6 et pokeisland_hunt_rarity_1..6
            for (int i = 1; i <= 6; i++) {
                String sp = readVariable("pokeisland_hunt_species_" + i);
                if (sp == null || sp.isBlank()) continue;
                String rar = readVariable("pokeisland_hunt_rarity_" + i);
                String cleanRar = rar != null ? rar.replaceAll("(?i)[§&][0-9A-FK-OR]", "").trim() : "Commun";
                String cleanSp = sp.replaceAll("(?i)[§&][0-9A-FK-OR]", "").trim();
                ItemStack icon = resolveSpeciesIcon(cleanSp);
                entries.add(new HuntEntry(cleanSp, cleanSp, cleanRar, huntRarityColor(cleanRar), icon));
            }
        }

        return new HuntInfo(entries, resetTimer);
    }

    private static int huntRarityColor(String rarity) {
        if (rarity == null) return 0xFF4ADE80;
        String lower = rarity.toLowerCase(Locale.ROOT);
        if (lower.contains("ultra")) return 0xFFC084FC; // Violet Ultra Rare
        if (lower.contains("rare")) return 0xFF60A5FA;  // Bleu Rare
        if (lower.contains("peu") || lower.contains("uncommon")) return 0xFFFBBF24; // Or Peu commun
        return 0xFF4ADE80; // Vert Commun
    }

    private static String extractSpeciesKey(String raw) {
        if (raw == null || raw.isBlank()) return "";
        initHuntIconReflection();
        if (appearanceDecodeMethod != null && appearanceSpeciesMethod != null) {
            try {
                Object app = appearanceDecodeMethod.invoke(null, raw);
                if (app != null) {
                    Object sp = appearanceSpeciesMethod.invoke(app);
                    if (sp != null && !sp.toString().isBlank()) {
                        return sp.toString().trim();
                    }
                }
            } catch (Throwable ignored) {
            }
        }
        return raw.trim();
    }

    public static String getCurrentSubServerName() {
        initSyncReflection();
        if (syncDataManager != null && getCurrentDataMethod != null && serverNameMethod != null) {
            try {
                Object data = getCurrentDataMethod.invoke(syncDataManager);
                if (data != null) {
                    Object res = serverNameMethod.invoke(data);
                    if (res != null) {
                        return res.toString().trim();
                    }
                }
            } catch (Throwable ignored) {
            }
        }
        return "";
    }

    public static String resolveSpeciesName(String speciesKey) {
        if (speciesKey == null || speciesKey.isBlank()) return "?";
        String cached = SPECIES_NAME_CACHE.get(speciesKey);
        if (cached != null) return cached;

        initHuntIconReflection();
        String result = speciesKey;
        if (speciesLookupFindMethod != null && speciesTranslatedNameMethod != null) {
            try {
                Object speciesObj = speciesLookupFindMethod.invoke(null, speciesKey);
                if (speciesObj != null) {
                    Object textObj = speciesTranslatedNameMethod.invoke(speciesObj);
                    if (textObj instanceof net.minecraft.text.Text txt) {
                        String str = txt.getString();
                        if (str != null && !str.isBlank()) {
                            result = str.trim();
                        }
                    }
                }
            } catch (Throwable ignored) {
            }
        }
        if (result.equals(speciesKey) && !result.isEmpty()) {
            result = Character.toUpperCase(result.charAt(0)) + result.substring(1);
        }
        SPECIES_NAME_CACHE.put(speciesKey, result);
        return result;
    }

    public static ItemStack resolveSpeciesIcon(Object speciesObj, Set<String> aspects) {
        if (speciesObj == null) return ItemStack.EMPTY;
        initHuntIconReflection();
        if (pokemonItemFromSpeciesMethod != null) {
            try {
                Set<String> safeAspects = aspects != null ? aspects : Collections.emptySet();
                Object itemObj = pokemonItemFromSpeciesMethod.invoke(null, speciesObj, safeAspects, 1, null);
                if (itemObj instanceof ItemStack is && !is.isEmpty()) {
                    return is;
                }
            } catch (Throwable ignored) {
            }
        }
        return ItemStack.EMPTY;
    }

    public static ItemStack resolveSpeciesIcon(String speciesKey) {
        if (speciesKey == null || speciesKey.isBlank()) return new ItemStack(Items.NETHER_STAR);
        ItemStack cached = SPECIES_ICON_CACHE.get(speciesKey);
        if (cached != null) return cached;

        initHuntIconReflection();
        ItemStack stack = ItemStack.EMPTY;
        if (speciesLookupFindMethod != null) {
            try {
                Object speciesObj = speciesLookupFindMethod.invoke(null, speciesKey);
                if (speciesObj != null) {
                    stack = resolveSpeciesIcon(speciesObj, Collections.emptySet());
                }
            } catch (Throwable ignored) {
            }
        }
        if (stack.isEmpty()) {
            stack = new ItemStack(Items.NETHER_STAR);
        }
        SPECIES_ICON_CACHE.put(speciesKey, stack);
        return stack;
    }

    private static void initHuntIconReflection() {
        if (huntIconReflectionChecked) return;
        huntIconReflectionChecked = true;
        try {
            Class<?> lookupClass = Class.forName("fr.pokeisland.client.pokemon.PokemonSpeciesLookup");
            speciesLookupFindMethod = lookupClass.getMethod("find", String.class);
        } catch (Throwable ignored) {
        }
        try {
            Class<?> appClass = Class.forName("fr.pokeisland.common.pokemon.PokemonAppearance");
            appearanceDecodeMethod = appClass.getMethod("decode", String.class);
            appearanceSpeciesMethod = appClass.getMethod("species");
        } catch (Throwable ignored) {
        }
        try {
            Class<?> speciesClass = Class.forName("com.cobblemon.mod.common.pokemon.Species");
            speciesTranslatedNameMethod = speciesClass.getMethod("getTranslatedName");
            Class<?> pokeItemClass = Class.forName("com.cobblemon.mod.common.item.PokemonItem");
            pokemonItemCompanion = pokeItemClass;
            pokemonItemFromSpeciesMethod = pokeItemClass.getMethod("from", speciesClass, Set.class, int.class, org.joml.Vector4f.class);
        } catch (Throwable ignored) {
        }
    }

    // =========================================================================
    // 5. Suivi des FPS et des CPS (Clic Gauche & Clic Droit)
    // =========================================================================

    public static void pollCps() {
        MinecraftClient client = MinecraftClient.getInstance();
        if (client == null || client.getWindow() == null) return;

        long now = System.currentTimeMillis();
        long handle = client.getWindow().getHandle();

        boolean leftDown = GLFW.glfwGetMouseButton(handle, GLFW.GLFW_MOUSE_BUTTON_LEFT) == GLFW.GLFW_PRESS;
        boolean rightDown = GLFW.glfwGetMouseButton(handle, GLFW.GLFW_MOUSE_BUTTON_RIGHT) == GLFW.GLFW_PRESS;

        if (leftDown && !lastLeftDown) {
            LEFT_CLICKS.addLast(now);
        }
        if (rightDown && !lastRightDown) {
            RIGHT_CLICKS.addLast(now);
        }
        lastLeftDown = leftDown;
        lastRightDown = rightDown;

        long cutoff = now - 1000L;
        while (!LEFT_CLICKS.isEmpty() && LEFT_CLICKS.peekFirst() < cutoff) {
            LEFT_CLICKS.removeFirst();
        }
        while (!RIGHT_CLICKS.isEmpty() && RIGHT_CLICKS.peekFirst() < cutoff) {
            RIGHT_CLICKS.removeFirst();
        }
    }

    public static int getFps() {
        MinecraftClient client = MinecraftClient.getInstance();
        return client != null ? client.getCurrentFps() : 0;
    }

    public static int getLeftCps() {
        return LEFT_CLICKS.size();
    }

    public static int getRightCps() {
        return RIGHT_CLICKS.size();
    }

    public static String formatGroupedNumber(long num) {
        return String.format(Locale.FRANCE, "%,d", num).replace('\u00A0', ' ').replace('\u202F', ' ');
    }

    // =========================================================================
    // 6. Argent du Serveur (PokéDollars & Gemmes)
    // =========================================================================

    public static MoneyInfo getMoneyInfo(boolean preview) {
        long now = System.currentTimeMillis();
        if (now - lastMoneyCheckAt > 500L) {
            lastMoneyCheckAt = now;
            cachedMoneyInfo = computeMoneyInfo();
        }
        if (!cachedMoneyInfo.hasData() && preview) {
            return new MoneyInfo(125450.0, "125 450 $", 350.0, true);
        }
        return cachedMoneyInfo;
    }

    private static MoneyInfo computeMoneyInfo() {
        double bal = -1.0;
        double gems = -1.0;
        String formatted = "";
        boolean hasData = false;

        initSyncReflection();
        if (syncDataManager != null && getCurrentDataMethod != null) {
            try {
                Object data = getCurrentDataMethod.invoke(syncDataManager);
                if (data != null) {
                    if (balanceMethod != null && balanceMethod.invoke(data) instanceof Number n) {
                        bal = n.doubleValue();
                        hasData = true;
                    }
                    if (formattedBalanceMethod != null && formattedBalanceMethod.invoke(data) instanceof String s && !s.isBlank()) {
                        formatted = s.replaceAll("(?i)[§&][0-9A-FK-OR]", "")
                                .replace('\u00A0', ' ').replace('\u202F', ' ').trim();
                    }
                    if (gemsBalanceMethod != null && gemsBalanceMethod.invoke(data) instanceof Number g) {
                        gems = g.doubleValue();
                    }
                }
            } catch (Throwable ignored) {
            }
        }

        if (formatted.isEmpty()) {
            String soldeVar = readVariable("joueur_solde");
            if (soldeVar == null || soldeVar.isBlank()) {
                soldeVar = readVariable("pokeisland_balance");
            }
            if (soldeVar != null && !soldeVar.isBlank()) {
                formatted = soldeVar.replaceAll("(?i)[§&][0-9A-FK-OR]", "")
                        .replace('\u00A0', ' ').replace('\u202F', ' ').trim();
                hasData = true;
            }
        }
        if (gems < 0.0) {
            String gemsVar = readVariable("pokeisland_gems");
            if (gemsVar == null || gemsVar.isBlank()) {
                gemsVar = readVariable("joueur_gemmes");
            }
            if (gemsVar != null && !gemsVar.isBlank()) {
                gems = parseDoubleSafe(gemsVar, 0.0);
            }
        }

        if (formatted.isEmpty()) {
            formatted = formatGroupedNumber(Math.max(0L, Math.round(bal))) + " $";
        }
        return new MoneyInfo(Math.max(0.0, bal), formatted, Math.max(0.0, gems), hasData);
    }
}
