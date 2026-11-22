package com.pokeisland.gts.hud;

import net.minecraft.client.MinecraftClient;
import net.minecraft.component.ComponentType;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Tracker client d'éclosion d'œufs Cobbreeding (équipe Cobblemon + œufs en inventaire)
 * par réflexion pure (zéro Mixin, zéro dépendance de compilation).
 */
public final class PokeStonksEggTracker {

    public record EggEntry(
            String displayName,
            String progressText,
            String percentText,
            float progress,
            boolean ready,
            ItemStack icon,
            boolean isPartyEgg
    ) {}

    private static final long SCAN_INTERVAL_MS = 500L;
    private static final Map<String, Integer> MAX_TIMER_SEEN = new HashMap<>();
    private static List<EggEntry> cachedEggs = List.of();
    private static long lastScanAt = 0L;

    private static boolean reflectionChecked = false;

    // Équipe Cobblemon
    private static Object cobblemonClientInstance;
    private static Method getStorageMethod;
    private static Method getPartyMethod;
    private static Method getSlotsMethod;
    private static Method propGetSpeciesMethod;

    // Cobbreeding Egg (équipe)
    private static Object eggInstance;
    private static Method eggIsEggMethod;
    private static Method eggClientIsEggMethod;
    private static Method eggGetCurrentStepsMethod;
    private static Method eggGetRequiredStepsMethod;
    private static Method eggGetPropertiesMethod;

    // Cobbreeding PokemonEgg (item inventaire)
    private static Class<?> pokemonEggItemClass;
    private static ComponentType<Integer> timerComponentType;
    private static ComponentType<String> nameComponentType;

    // Cobblemon SpeciesLookup -> getEggCycles
    private static Object pokemonSpeciesInstance;
    private static Method speciesGetByNameMethod;
    private static Method speciesGetEggCyclesMethod;

    private PokeStonksEggTracker() {}

    public static List<EggEntry> getEggs(boolean preview) {
        long now = System.currentTimeMillis();
        if (now - lastScanAt > SCAN_INTERVAL_MS) {
            lastScanAt = now;
            cachedEggs = scanEggs();
        }
        if (cachedEggs.isEmpty() && preview) {
            return List.of(
                    new EggEntry("Dracaufeu", "1420/2000 pas", "71%", 0.71f, false,
                            PokeStonksPlayerTracker.resolveSpeciesIcon("charizard"), true),
                    new EggEntry("Évoli", "1m 15s", "62%", 0.62f, false,
                            PokeStonksPlayerTracker.resolveSpeciesIcon("eevee"), false)
            );
        }
        return cachedEggs;
    }

    private static List<EggEntry> scanEggs() {
        MinecraftClient client = MinecraftClient.getInstance();
        if (client == null || client.player == null || client.world == null) {
            return List.of();
        }

        initReflection();
        List<EggEntry> out = new ArrayList<>();

        // 1. Œufs dans l'équipe Cobblemon (système à pas)
        if (cobblemonClientInstance != null && getStorageMethod != null && getPartyMethod != null && getSlotsMethod != null) {
            try {
                Object storage = getStorageMethod.invoke(cobblemonClientInstance);
                Object party = storage != null ? getPartyMethod.invoke(storage) : null;
                Object slotsObj = party != null ? getSlotsMethod.invoke(party) : null;
                if (slotsObj instanceof List<?> slots) {
                    for (Object pokemon : slots) {
                        if (pokemon == null || !isPokemonEgg(pokemon)) continue;

                        int curSteps = 0;
                        int reqSteps = 1;
                        if (eggInstance != null && eggGetCurrentStepsMethod != null && eggGetRequiredStepsMethod != null) {
                            Object curObj = eggGetCurrentStepsMethod.invoke(eggInstance, pokemon);
                            Object reqObj = eggGetRequiredStepsMethod.invoke(eggInstance, pokemon);
                            if (curObj instanceof Number n) curSteps = Math.max(0, n.intValue());
                            if (reqObj instanceof Number n) reqSteps = Math.max(1, n.intValue());
                        }

                        String speciesKey = extractPartyEggSpecies(pokemon);
                        String displayName = (speciesKey != null && !speciesKey.isEmpty())
                                ? PokeStonksPlayerTracker.resolveSpeciesName(speciesKey)
                                : "Œuf Pokémon";
                        ItemStack icon = (speciesKey != null && !speciesKey.isEmpty())
                                ? PokeStonksPlayerTracker.resolveSpeciesIcon(speciesKey)
                                : new ItemStack(Items.EGG);

                        float progress = Math.max(0.0f, Math.min(1.0f, curSteps / (float) reqSteps));
                        boolean ready = curSteps >= reqSteps;
                        String progTxt = ready ? "Prêt !" : (curSteps + "/" + reqSteps + " pas");
                        String pctTxt = Math.round(progress * 100.0f) + "%";
                        out.add(new EggEntry(displayName, progTxt, pctTxt, progress, ready, icon, true));
                    }
                }
            } catch (Throwable ignored) {
            }
        }

        // 2. Œufs items Cobbreeding dans l'inventaire et la seconde main (système à timer)
        if (pokemonEggItemClass != null && timerComponentType != null) {
            try {
                scanInventoryList(client.player.getInventory().main, "main", out);
                scanInventoryList(client.player.getInventory().offHand, "off", out);
            } catch (Throwable ignored) {
            }
        }

        return out;
    }

    private static void scanInventoryList(List<ItemStack> stacks, String listTag, List<EggEntry> out) {
        if (stacks == null) return;
        for (int i = 0; i < stacks.size(); i++) {
            ItemStack stack = stacks.get(i);
            if (stack == null || stack.isEmpty() || !pokemonEggItemClass.isInstance(stack.getItem())) {
                continue;
            }

            Integer timerVal = stack.get(timerComponentType);
            int timerTicks = timerVal != null ? Math.max(0, timerVal) : 0;

            String rawName = nameComponentType != null ? stack.get(nameComponentType) : null;
            String speciesKey = parseEggItemSpeciesKey(rawName);
            boolean knownSpecies = !speciesKey.isEmpty() && !"egg".equalsIgnoreCase(speciesKey);

            String displayName = knownSpecies
                    ? PokeStonksPlayerTracker.resolveSpeciesName(speciesKey)
                    : "Œuf Pokémon";
            ItemStack icon = knownSpecies
                    ? PokeStonksPlayerTracker.resolveSpeciesIcon(speciesKey)
                    : stack;

            String timerKey = listTag + ":" + i + ":" + (knownSpecies ? speciesKey : "egg");
            int defaultMaxTicks = resolveEstimatedMaxTicks(knownSpecies ? speciesKey : "", timerTicks);
            int prevMax = MAX_TIMER_SEEN.getOrDefault(timerKey, defaultMaxTicks);
            int maxTicks = Math.max(prevMax, timerTicks);
            if (MAX_TIMER_SEEN.size() > 128) {
                MAX_TIMER_SEEN.clear();
            }
            MAX_TIMER_SEEN.put(timerKey, maxTicks);

            boolean ready = timerTicks <= 0;
            float progress = ready
                    ? 1.0f
                    : (maxTicks > 0 ? Math.max(0.0f, Math.min(1.0f, 1.0f - (timerTicks / (float) maxTicks))) : 0.0f);

            int secs = Math.max(0, timerTicks / 20);
            String progTxt;
            if (ready || secs <= 0) {
                progTxt = "Prêt !";
            } else if (secs >= 60) {
                progTxt = String.format(Locale.ROOT, "%dm %02ds", secs / 60, secs % 60);
            } else {
                progTxt = secs + "s";
            }
            String pctTxt = Math.round(progress * 100.0f) + "%";
            out.add(new EggEntry(displayName, progTxt, pctTxt, progress, ready, icon, false));
        }
    }

    private static boolean isPokemonEgg(Object pokemon) {
        try {
            if (eggClientIsEggMethod != null) {
                Object res = eggClientIsEggMethod.invoke(null, pokemon);
                if (res instanceof Boolean b && b) return true;
            }
            if (eggInstance != null && eggIsEggMethod != null) {
                Object res = eggIsEggMethod.invoke(eggInstance, pokemon);
                if (res instanceof Boolean b) return b;
            }
        } catch (Throwable ignored) {
        }
        return false;
    }

    private static String extractPartyEggSpecies(Object pokemon) {
        try {
            if (eggInstance != null && eggGetPropertiesMethod != null && propGetSpeciesMethod != null) {
                Object props = eggGetPropertiesMethod.invoke(eggInstance, pokemon);
                if (props != null) {
                    Object sp = propGetSpeciesMethod.invoke(props);
                    if (sp != null) {
                        return sp.toString().trim().toLowerCase(Locale.ROOT);
                    }
                }
            }
        } catch (Throwable ignored) {
        }
        return "";
    }

    private static String parseEggItemSpeciesKey(String rawName) {
        if (rawName == null || rawName.isBlank()) {
            return "";
        }
        String trimmed = rawName.trim();
        int spaceIdx = trimmed.indexOf(' ');
        String first = spaceIdx > 0 ? trimmed.substring(0, spaceIdx) : trimmed;
        return first.toLowerCase(Locale.ROOT);
    }

    private static int resolveEstimatedMaxTicks(String speciesKey, int curTicks) {
        if (!speciesKey.isEmpty() && speciesGetByNameMethod != null && speciesGetEggCyclesMethod != null) {
            try {
                Object speciesObj = speciesGetByNameMethod.invoke(null, speciesKey);
                if (speciesObj != null) {
                    Object cyclesObj = speciesGetEggCyclesMethod.invoke(speciesObj);
                    if (cyclesObj instanceof Number n && n.intValue() > 0) {
                        return Math.max(curTicks, n.intValue() * 600);
                    }
                }
            } catch (Throwable ignored) {
            }
        }
        return Math.max(curTicks, 6000);
    }

    @SuppressWarnings("unchecked")
    private static void initReflection() {
        if (reflectionChecked) return;
        reflectionChecked = true;
        try {
            Class<?> ccClass = Class.forName("com.cobblemon.mod.common.client.CobblemonClient");
            cobblemonClientInstance = ccClass.getField("INSTANCE").get(null);
            getStorageMethod = ccClass.getMethod("getStorage");

            Class<?> csmClass = Class.forName("com.cobblemon.mod.common.client.storage.ClientStorageManager");
            getPartyMethod = csmClass.getMethod("getParty");

            Class<?> cpClass = Class.forName("com.cobblemon.mod.common.client.storage.ClientParty");
            getSlotsMethod = cpClass.getMethod("getSlots");
        } catch (Throwable ignored) {
        }

        try {
            Class<?> pokemonClass = Class.forName("com.cobblemon.mod.common.pokemon.Pokemon");
            Class<?> propClass = Class.forName("com.cobblemon.mod.common.api.pokemon.PokemonProperties");
            propGetSpeciesMethod = propClass.getMethod("getSpecies");

            Class<?> eggClass = Class.forName("ludichat.cobbreeding.egg.Egg");
            eggInstance = eggClass.getField("INSTANCE").get(null);
            eggIsEggMethod = eggClass.getMethod("isEgg", pokemonClass);
            eggGetCurrentStepsMethod = eggClass.getMethod("getCurrentSteps", pokemonClass);
            eggGetRequiredStepsMethod = eggClass.getMethod("getRequiredSteps", pokemonClass);
            eggGetPropertiesMethod = eggClass.getMethod("getProperties", pokemonClass);

            Class<?> ecrClass = Class.forName("ludichat.cobbreeding.egg.EggClientRender");
            eggClientIsEggMethod = ecrClass.getMethod("isEggClient", pokemonClass);
        } catch (Throwable ignored) {
        }

        try {
            pokemonEggItemClass = Class.forName("ludichat.cobbreeding.PokemonEgg");
            Field compField = pokemonEggItemClass.getField("Companion");
            Object comp = compField.get(null);
            Method getTimerMethod = comp.getClass().getMethod("getTIMER");
            Method getNameMethod = comp.getClass().getMethod("getNAME");
            Object tObj = getTimerMethod.invoke(comp);
            Object nObj = getNameMethod.invoke(comp);
            if (tObj instanceof ComponentType<?> ct) {
                timerComponentType = (ComponentType<Integer>) ct;
            }
            if (nObj instanceof ComponentType<?> ct) {
                nameComponentType = (ComponentType<String>) ct;
            }
        } catch (Throwable ignored) {
        }

        try {
            Class<?> psClass = Class.forName("com.cobblemon.mod.common.api.pokemon.PokemonSpecies");
            pokemonSpeciesInstance = psClass.getField("INSTANCE").get(null);
            speciesGetByNameMethod = psClass.getMethod("getByName", String.class);
            Class<?> speciesClass = Class.forName("com.cobblemon.mod.common.pokemon.Species");
            speciesGetEggCyclesMethod = speciesClass.getMethod("getEggCycles");
        } catch (Throwable ignored) {
        }
    }
}
