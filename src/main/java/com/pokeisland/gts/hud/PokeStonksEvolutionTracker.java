package com.pokeisland.gts.hud;

import com.pokeisland.gts.client.GtsConfig;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.sound.PositionedSoundInstance;
import net.minecraft.item.ItemStack;
import net.minecraft.registry.Registries;
import net.minecraft.sound.SoundEvents;
import net.minecraft.text.Text;
import net.minecraft.util.Identifier;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

/**
 * Détecteur client d'évolutions prêtes dans l'équipe Cobblemon par réflexion pure (zéro Mixin) :
 * lit EvolutionProxy.client() de chaque Pokémon de l'équipe (hors œufs et Pierre Stase)
 * et déclenche une alerte HUD + son discret lorsqu'une évolution est disponible.
 */
public final class PokeStonksEvolutionTracker {

    public record ReadyEvolution(
            UUID pokemonUuid,
            int slotIndex,
            String currentName,
            int level,
            boolean shiny,
            ItemStack currentIcon,
            String targetName,
            ItemStack targetIcon,
            int optionCount
    ) {}

    private static final long SCAN_INTERVAL_MS = 500L;
    private static final Set<UUID> NOTIFIED_UUIDS = new HashSet<>();
    private static List<ReadyEvolution> cachedReady = List.of();
    private static long lastScanAt = 0L;
    private static long joinedAtMs = 0L;
    private static int tickDiv = 0;

    private static boolean reflectionChecked = false;
    private static Object cobblemonClientInstance;
    private static Method getStorageMethod;
    private static Method getPartyMethod;
    private static Method getSlotsMethod;

    private static Method pokemonGetUuidMethod;
    private static Method pokemonGetSpeciesMethod;
    private static Method pokemonGetAspectsMethod;
    private static Method pokemonGetLevelMethod;
    private static Method pokemonGetShinyMethod;
    private static Method pokemonGetDisplayNameMethod;
    private static Method pokemonHeldItemMethod;
    private static Method pokemonGetEvolutionProxyMethod;

    private static Method proxyClientMethod;
    private static Method evoDisplayGetSpeciesMethod;
    private static Method evoDisplayGetAspectsMethod;
    private static Method speciesGetTranslatedNameMethod;

    private static Object eggInstance;
    private static Method eggIsEggMethod;
    private static Method eggClientIsEggMethod;

    private PokeStonksEvolutionTracker() {}

    public static void clear() {
        NOTIFIED_UUIDS.clear();
        cachedReady = List.of();
        lastScanAt = 0L;
        joinedAtMs = System.currentTimeMillis();
    }

    public static void tick(MinecraftClient client) {
        if (++tickDiv % 10 != 0) {
            return;
        }
        scanAndNotify(client, true);
    }

    public static List<ReadyEvolution> getReadyEvolutions(boolean preview) {
        long now = System.currentTimeMillis();
        if (now - lastScanAt > SCAN_INTERVAL_MS) {
            scanAndNotify(MinecraftClient.getInstance(), false);
        }
        if (cachedReady.isEmpty() && preview) {
            return List.of(new ReadyEvolution(
                    null,
                    0,
                    "Reptincel",
                    36,
                    false,
                    PokeStonksPlayerTracker.resolveSpeciesIcon("charmeleon"),
                    "Dracaufeu",
                    PokeStonksPlayerTracker.resolveSpeciesIcon("charizard"),
                    1
            ));
        }
        return cachedReady;
    }

    @SuppressWarnings("unchecked")
    private static void scanAndNotify(MinecraftClient client, boolean allowSound) {
        lastScanAt = System.currentTimeMillis();
        if (client == null || client.player == null || client.world == null) {
            if (!cachedReady.isEmpty()) {
                cachedReady = List.of();
            }
            return;
        }

        initReflection();
        if (cobblemonClientInstance == null || getStorageMethod == null || getPartyMethod == null || getSlotsMethod == null
                || pokemonGetEvolutionProxyMethod == null || proxyClientMethod == null) {
            cachedReady = List.of();
            return;
        }

        List<ReadyEvolution> out = new ArrayList<>();
        Set<UUID> currentReadyUuids = new HashSet<>();

        try {
            Object storage = getStorageMethod.invoke(cobblemonClientInstance);
            Object party = storage != null ? getPartyMethod.invoke(storage) : null;
            Object slotsObj = party != null ? getSlotsMethod.invoke(party) : null;
            if (!(slotsObj instanceof List<?> slots)) {
                cachedReady = List.of();
                return;
            }

            for (int slotIdx = 0; slotIdx < slots.size(); slotIdx++) {
                Object pokemon = slots.get(slotIdx);
                if (pokemon == null || isPokemonEgg(pokemon) || holdsEverstone(pokemon)) {
                    continue;
                }

                Object proxy = pokemonGetEvolutionProxyMethod.invoke(pokemon);
                Object ctrl = proxy != null ? proxyClientMethod.invoke(proxy) : null;
                if (!(ctrl instanceof Collection<?> evoCol) || evoCol.isEmpty()) {
                    continue;
                }

                Object firstDisplay = evoCol.iterator().next();
                if (firstDisplay == null) {
                    continue;
                }

                UUID uuid = pokemonGetUuidMethod != null && pokemonGetUuidMethod.invoke(pokemon) instanceof UUID u ? u : null;
                int level = pokemonGetLevelMethod != null && pokemonGetLevelMethod.invoke(pokemon) instanceof Number n ? n.intValue() : 1;
                boolean shiny = pokemonGetShinyMethod != null && Boolean.TRUE.equals(pokemonGetShinyMethod.invoke(pokemon));

                Object curSpecies = pokemonGetSpeciesMethod != null ? pokemonGetSpeciesMethod.invoke(pokemon) : null;
                Set<String> curAspects = pokemonGetAspectsMethod != null && pokemonGetAspectsMethod.invoke(pokemon) instanceof Set<?> s
                        ? new HashSet<>((Set<String>) s)
                        : new HashSet<>();
                if (shiny) {
                    curAspects.add("shiny");
                }
                ItemStack curIcon = curSpecies != null
                        ? PokeStonksPlayerTracker.resolveSpeciesIcon(curSpecies, curAspects)
                        : ItemStack.EMPTY;

                String currentName = "";
                if (pokemonGetDisplayNameMethod != null) {
                    Object dnObj = pokemonGetDisplayNameMethod.invoke(pokemon, false);
                    if (dnObj instanceof Text txt) {
                        currentName = txt.getString().trim();
                    }
                }
                if (currentName.isEmpty() && curSpecies != null) {
                    currentName = resolveTranslatedSpeciesName(curSpecies, "Pokémon");
                }

                Object targetSpecies = evoDisplayGetSpeciesMethod != null ? evoDisplayGetSpeciesMethod.invoke(firstDisplay) : null;
                Set<String> targetAspects = evoDisplayGetAspectsMethod != null && evoDisplayGetAspectsMethod.invoke(firstDisplay) instanceof Set<?> ts
                        ? new HashSet<>((Set<String>) ts)
                        : new HashSet<>();
                if (shiny) {
                    targetAspects.add("shiny");
                }
                ItemStack targetIcon = targetSpecies != null
                        ? PokeStonksPlayerTracker.resolveSpeciesIcon(targetSpecies, targetAspects)
                        : ItemStack.EMPTY;
                String targetName = resolveTranslatedSpeciesName(targetSpecies, "Évolution");

                out.add(new ReadyEvolution(
                        uuid,
                        slotIdx,
                        currentName,
                        level,
                        shiny,
                        curIcon,
                        targetName,
                        targetIcon,
                        evoCol.size()
                ));
                if (uuid != null) {
                    currentReadyUuids.add(uuid);
                }
            }
        } catch (Throwable ignored) {
        }

        cachedReady = out;
        NOTIFIED_UUIDS.retainAll(currentReadyUuids);

        boolean playedSoundThisScan = false;
        GtsConfig cfg = GtsConfig.get();
        cfg.ensureLayoutsInitialized();
        long now = System.currentTimeMillis();
        for (ReadyEvolution evo : out) {
            if (evo.pokemonUuid() != null && NOTIFIED_UUIDS.add(evo.pokemonUuid())) {
                if (allowSound && !playedSoundThisScan && (now - joinedAtMs) > 2500L
                        && cfg.evoAlertLayout.enabled && cfg.map.alertSound && client.getSoundManager() != null) {
                    try {
                        client.getSoundManager().play(PositionedSoundInstance.master(SoundEvents.ENTITY_PLAYER_LEVELUP, 1.35f, 0.55f));
                        playedSoundThisScan = true;
                    } catch (Throwable ignored) {
                    }
                }
            }
        }
    }

    private static boolean holdsEverstone(Object pokemon) {
        if (pokemonHeldItemMethod == null) return false;
        try {
            Object held = pokemonHeldItemMethod.invoke(pokemon);
            if (held instanceof ItemStack stack && !stack.isEmpty()) {
                Identifier id = Registries.ITEM.getId(stack.getItem());
                return id != null && id.getPath().toLowerCase(Locale.ROOT).contains("everstone");
            }
        } catch (Throwable ignored) {
        }
        return false;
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

    private static String resolveTranslatedSpeciesName(Object speciesObj, String fallback) {
        if (speciesObj != null && speciesGetTranslatedNameMethod != null) {
            try {
                Object txtObj = speciesGetTranslatedNameMethod.invoke(speciesObj);
                if (txtObj instanceof Text txt) {
                    String s = txt.getString();
                    if (s != null && !s.isBlank()) {
                        return s.trim();
                    }
                }
            } catch (Throwable ignored) {
            }
        }
        return fallback;
    }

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

            Class<?> pokemonClass = Class.forName("com.cobblemon.mod.common.pokemon.Pokemon");
            pokemonGetUuidMethod = pokemonClass.getMethod("getUuid");
            pokemonGetSpeciesMethod = pokemonClass.getMethod("getSpecies");
            pokemonGetAspectsMethod = pokemonClass.getMethod("getAspects");
            pokemonGetLevelMethod = pokemonClass.getMethod("getLevel");
            pokemonGetShinyMethod = pokemonClass.getMethod("getShiny");
            pokemonGetDisplayNameMethod = pokemonClass.getMethod("getDisplayName", boolean.class);
            pokemonHeldItemMethod = pokemonClass.getMethod("heldItem");
            pokemonGetEvolutionProxyMethod = pokemonClass.getMethod("getEvolutionProxy");

            Class<?> proxyClass = Class.forName("com.cobblemon.mod.common.api.pokemon.evolution.EvolutionProxy");
            proxyClientMethod = proxyClass.getMethod("client");

            Class<?> evoDispClass = Class.forName("com.cobblemon.mod.common.api.pokemon.evolution.EvolutionDisplay");
            evoDisplayGetSpeciesMethod = evoDispClass.getMethod("getSpecies");
            evoDisplayGetAspectsMethod = evoDispClass.getMethod("getAspects");

            Class<?> speciesClass = Class.forName("com.cobblemon.mod.common.pokemon.Species");
            speciesGetTranslatedNameMethod = speciesClass.getMethod("getTranslatedName");

            try {
                Class<?> eggClass = Class.forName("ludichat.cobbreeding.egg.Egg");
                eggInstance = eggClass.getField("INSTANCE").get(null);
                eggIsEggMethod = eggClass.getMethod("isEgg", pokemonClass);
                Class<?> ecrClass = Class.forName("ludichat.cobbreeding.egg.EggClientRender");
                eggClientIsEggMethod = ecrClass.getMethod("isEggClient", pokemonClass);
            } catch (Throwable ignored) {
            }
        } catch (Throwable ignored) {
        }
    }
}
