package com.pokeisland.gts.map;

import com.pokeisland.gts.client.GtsConfig;
import com.pokeisland.gts.hud.PokeStonksPlayerTracker;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.AbstractClientPlayerEntity;
import net.minecraft.entity.Entity;
import net.minecraft.entity.mob.HostileEntity;
import net.minecraft.entity.mob.WaterCreatureEntity;
import net.minecraft.entity.passive.PassiveEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.util.Identifier;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Radar d'entités client compatible Cobblemon :
 * détecte les Pokémon sauvages (normaux, Shiny, Légendaires/Fabuleux/Ultra-Chimères),
 * les joueurs, les mobs hostiles et les mobs passifs.
 */
public final class MapEntityRadar {

    public enum EntityKind {
        PLAYER,
        POKEMON_NORMAL,
        POKEMON_SHINY,
        POKEMON_LEGENDARY,
        POKEMON_SHINY_LEGENDARY,
        HOSTILE,
        PASSIVE
    }

    public record RadarEntity(
            double x,
            double y,
            double z,
            float yaw,
            EntityKind kind,
            String name,
            String subtitle,
            int color,
            ItemStack pokemonIcon,
            Identifier skinTexture,
            UUID uuid,
            boolean uncaught,
            boolean huntTarget,
            boolean wishlisted,
            boolean livingDexMissing
    ) {}

    private static final int MAX_ICON_CACHE = 512;
    private static final Map<String, ItemStack> ICON_CACHE = new HashMap<>();

    private static List<RadarEntity> cachedEntities = List.of();
    private static long lastScanAt = 0L;

    private static boolean cobblemonEntityReflectionChecked = false;
    private static final Set<Identifier> LIVING_DEX_OWNED_CACHE = new HashSet<>();
    private static long lastLivingDexScanAt = 0L;
    private static Method ccGetStorageMethod;
    private static Method storageGetPartyMethod;
    private static Method storageGetPcMethod;
    private static Method pcGetBoxesMethod;
    private static Object ccInstanceForStorage;
    private static Class<?> pokemonEntityClass;
    private static Method entityGetPokemonMethod;
    private static Method entityGetExposedSpeciesMethod;
    private static Method entityGetExposedAspectsMethod;
    private static Method entityGetAspectsMethod;
    private static Method entityLabelLevelMethod;
    private static Method pokemonGetSpeciesMethod;
    private static Method pokemonGetLevelMethod;
    private static Method pokemonGetShinyMethod;
    private static Method pokemonIsLegendaryMethod;
    private static Method pokemonIsMythicalMethod;
    private static Method pokemonIsUltraBeastMethod;
    private static Method pokemonItemFromPokemonMethod;
    private static Method speciesGetResourceIdMethod;
    private static Method speciesGetLabelsMethod;
    private static Method speciesGetTranslatedNameMethod;

    private MapEntityRadar() {}

    public static List<RadarEntity> getEntities(MinecraftClient client, GtsConfig.MapSettings settings) {
        long now = System.currentTimeMillis();
        if (now - lastScanAt > 250L) {
            lastScanAt = now;
            cachedEntities = scanInternal(client);
        }

        if (settings == null) {
            return cachedEntities;
        }
        List<RadarEntity> filtered = new ArrayList<>(cachedEntities.size());
        for (RadarEntity re : cachedEntities) {
            boolean show = switch (re.kind()) {
                case PLAYER -> settings.showPlayers;
                case POKEMON_NORMAL, POKEMON_SHINY, POKEMON_LEGENDARY, POKEMON_SHINY_LEGENDARY -> settings.showPokemon;
                case HOSTILE -> settings.showHostileMobs;
                case PASSIVE -> settings.showPassiveMobs;
            };
            if (show) {
                filtered.add(re);
            }
        }
        return filtered;
    }

    private static List<RadarEntity> scanInternal(MinecraftClient client) {
        if (client == null || client.world == null || client.player == null) {
            return List.of();
        }
        initCobblemonEntityReflection();

        List<RadarEntity> out = new ArrayList<>();
        for (Entity entity : client.world.getEntities()) {
            if (entity == null || entity == client.player || !entity.isAlive()) {
                continue;
            }

            if (entity instanceof PlayerEntity otherPlayer) {
                Identifier skinTex = (otherPlayer instanceof AbstractClientPlayerEntity acpe)
                        ? acpe.getSkinTextures().texture()
                        : null;
                out.add(new RadarEntity(
                        otherPlayer.getX(),
                        otherPlayer.getY(),
                        otherPlayer.getZ(),
                        otherPlayer.getYaw(),
                        EntityKind.PLAYER,
                        otherPlayer.getName().getString(),
                        "Joueur",
                        0xFF38BDF8,
                        ItemStack.EMPTY,
                        skinTex,
                        otherPlayer.getUuid(),
                        false,
                        false,
                        false,
                        false
                ));
                continue;
            }

            if (pokemonEntityClass != null && pokemonEntityClass.isInstance(entity)) {
                RadarEntity pokeEntry = buildPokemonRadarEntry(entity);
                if (pokeEntry != null) {
                    out.add(pokeEntry);
                }
                continue;
            }

            if (entity instanceof HostileEntity) {
                out.add(new RadarEntity(
                        entity.getX(),
                        entity.getY(),
                        entity.getZ(),
                        entity.getYaw(),
                        EntityKind.HOSTILE,
                        entity.getName().getString(),
                        "Monstre hostile",
                        0xFFF87171,
                        ItemStack.EMPTY,
                        null,
                        entity.getUuid(),
                        false,
                        false,
                        false,
                        false
                ));
                continue;
            }

            if (entity instanceof PassiveEntity || entity instanceof WaterCreatureEntity) {
                out.add(new RadarEntity(
                        entity.getX(),
                        entity.getY(),
                        entity.getZ(),
                        entity.getYaw(),
                        EntityKind.PASSIVE,
                        entity.getName().getString(),
                        "Créature passive",
                        0xFF86EFAC,
                        ItemStack.EMPTY,
                        null,
                        entity.getUuid(),
                        false,
                        false,
                        false,
                        false
                ));
            }
        }
        out.sort(Comparator.comparingInt(MapEntityRadar::renderPriority));
        return out;
    }

    private static int renderPriority(RadarEntity ent) {
        return switch (ent.kind()) {
            case PASSIVE -> 0;
            case HOSTILE -> 1;
            case POKEMON_NORMAL -> ent.wishlisted() ? 5 : (ent.huntTarget() ? 4 : (ent.uncaught() ? 3 : 2));
            case PLAYER -> 6;
            case POKEMON_LEGENDARY -> 7;
            case POKEMON_SHINY -> 8;
            case POKEMON_SHINY_LEGENDARY -> 9;
        };
    }

    @SuppressWarnings("unchecked")
    private static RadarEntity buildPokemonRadarEntry(Entity entity) {
        try {
            Object pokemon = entityGetPokemonMethod != null ? entityGetPokemonMethod.invoke(entity) : null;
            Object species = entityGetExposedSpeciesMethod != null ? entityGetExposedSpeciesMethod.invoke(entity) : null;
            if (species == null && pokemon != null && pokemonGetSpeciesMethod != null) {
                species = pokemonGetSpeciesMethod.invoke(pokemon);
            }

            Set<String> aspects = Collections.emptySet();
            if (entityGetExposedAspectsMethod != null) {
                Object aspObj = entityGetExposedAspectsMethod.invoke(entity);
                if (aspObj instanceof Set<?> s && !s.isEmpty()) {
                    aspects = (Set<String>) s;
                }
            }
            if (aspects.isEmpty() && entityGetAspectsMethod != null) {
                Object aspObj = entityGetAspectsMethod.invoke(entity);
                if (aspObj instanceof Set<?> s && !s.isEmpty()) {
                    aspects = (Set<String>) s;
                }
            }

            String speciesKey = "";
            Identifier speciesResId = null;
            String speciesDisplayName = "";
            boolean hasSpecialLabel = false;
            if (species != null) {
                if (speciesGetResourceIdMethod != null) {
                    Object resId = speciesGetResourceIdMethod.invoke(species);
                    if (resId instanceof Identifier id) {
                        speciesResId = id;
                        speciesKey = id.getPath();
                    }
                }
                if (speciesGetTranslatedNameMethod != null) {
                    Object textObj = speciesGetTranslatedNameMethod.invoke(species);
                    if (textObj instanceof net.minecraft.text.Text txt) {
                        String s = txt.getString();
                        if (s != null && !s.isBlank()) {
                            speciesDisplayName = s.trim();
                        }
                    }
                }
                if (speciesGetLabelsMethod != null) {
                    Object labelsObj = speciesGetLabelsMethod.invoke(species);
                    if (labelsObj instanceof Collection<?> labels) {
                        for (Object lbl : labels) {
                            String s = String.valueOf(lbl).toLowerCase(Locale.ROOT);
                            if (s.contains("legendary") || s.contains("mythical") || s.contains("ultra_beast") || s.contains("paradox")) {
                                hasSpecialLabel = true;
                                break;
                            }
                        }
                    }
                }
            }

            int level = 1;
            if (entityLabelLevelMethod != null) {
                Object lvlObj = entityLabelLevelMethod.invoke(entity);
                if (lvlObj instanceof Integer li && li > 0) {
                    level = li;
                }
            }
            if (level == 1 && pokemon != null && pokemonGetLevelMethod != null) {
                Object lvlObj = pokemonGetLevelMethod.invoke(pokemon);
                if (lvlObj instanceof Integer li && li > 0) {
                    level = li;
                }
            }

            boolean shiny = pokemon != null && pokemonGetShinyMethod != null && (boolean) pokemonGetShinyMethod.invoke(pokemon);
            if (!shiny && aspects != null) {
                for (String asp : aspects) {
                    if ("shiny".equalsIgnoreCase(asp)) {
                        shiny = true;
                        break;
                    }
                }
            }

            boolean legendary = hasSpecialLabel
                    || (pokemon != null && pokemonIsLegendaryMethod != null && (boolean) pokemonIsLegendaryMethod.invoke(pokemon))
                    || (pokemon != null && pokemonIsMythicalMethod != null && (boolean) pokemonIsMythicalMethod.invoke(pokemon))
                    || (pokemon != null && pokemonIsUltraBeastMethod != null && (boolean) pokemonIsUltraBeastMethod.invoke(pokemon));

            String displayName = !speciesDisplayName.isEmpty()
                    ? speciesDisplayName
                    : (!speciesKey.isEmpty() ? PokeStonksPlayerTracker.resolveSpeciesName(speciesKey) : entity.getName().getString());

            boolean uncaught = speciesResId != null && PokeStonksPlayerTracker.isSpeciesUncaughtInPokedex(speciesResId);
            boolean livingDexMissing = speciesResId != null && !isSpeciesInLivingDex(speciesResId);
            boolean huntTarget = PokeStonksPlayerTracker.isSpeciesInActiveHunt(speciesKey, displayName);
            boolean wishlisted = PokeStonksWishlistManager.isWishlisted(speciesKey, displayName);

            Set<String> iconAspects = new HashSet<>(aspects);
            if (shiny) {
                iconAspects.add("shiny");
            }
            ItemStack icon = resolveCachedPokemonIcon(speciesKey, species, pokemon, iconAspects);

            EntityKind kind;
            int color;
            String subtitle;
            if (legendary && shiny) {
                kind = EntityKind.POKEMON_SHINY_LEGENDARY;
                color = 0xFFFFE74B;
                subtitle = "✦ SHINY · ★ Légendaire · Niv. " + level;
            } else if (legendary) {
                kind = EntityKind.POKEMON_LEGENDARY;
                color = 0xFFC084FC; // Violet Légendaire
                subtitle = "★ Légendaire · Niv. " + level;
            } else if (shiny) {
                kind = EntityKind.POKEMON_SHINY;
                color = 0xFFFFE74B; // Or Shiny
                subtitle = "✦ SHINY · Niv. " + level;
            } else {
                kind = EntityKind.POKEMON_NORMAL;
                color = wishlisted ? 0xFFF472B6
                        : (huntTarget ? 0xFFFB923C
                        : (uncaught ? 0xFF22D3EE
                        : (livingDexMissing ? 0xFF22C55E : 0xFF4ADE80)));
                subtitle = "Pokémon · Niv. " + level;
            }
            if (wishlisted) {
                subtitle += " · ♥ Wishlist";
            }
            if (huntTarget) {
                subtitle += " · ◆ Chasse";
            }
            if (uncaught) {
                subtitle += " · ◎ Non capturé";
            }
            if (livingDexMissing) {
                subtitle += " · ✚ Living Dex";
            }

            return new RadarEntity(
                    entity.getX(),
                    entity.getY(),
                    entity.getZ(),
                    entity.getYaw(),
                    kind,
                    displayName,
                    subtitle,
                    color,
                    icon,
                    null,
                    entity.getUuid(),
                    uncaught,
                    huntTarget,
                    wishlisted,
                    livingDexMissing
            );
        } catch (Throwable t) {
            return null;
        }
    }

    private static ItemStack resolveCachedPokemonIcon(String speciesKey, Object species, Object pokemon, Set<String> iconAspects) {
        List<String> sortedAspects = new ArrayList<>(iconAspects);
        Collections.sort(sortedAspects);
        String cacheKey = speciesKey + "|" + String.join(",", sortedAspects);
        ItemStack cached = ICON_CACHE.get(cacheKey);
        if (cached != null) {
            return cached;
        }

        ItemStack icon = PokeStonksPlayerTracker.resolveSpeciesIcon(species, iconAspects);
        if (icon.isEmpty() && pokemon != null && pokemonItemFromPokemonMethod != null) {
            try {
                Object obj = pokemonItemFromPokemonMethod.invoke(null, pokemon);
                if (obj instanceof ItemStack is && !is.isEmpty()) {
                    icon = is;
                }
            } catch (Throwable ignored) {
            }
        }
        if (icon.isEmpty() && !speciesKey.isEmpty()) {
            icon = PokeStonksPlayerTracker.resolveSpeciesIcon(speciesKey);
        }
        if (ICON_CACHE.size() >= MAX_ICON_CACHE) {
            ICON_CACHE.clear();
        }
        ICON_CACHE.put(cacheKey, icon);
        return icon;
    }

    private static void initCobblemonEntityReflection() {
        if (cobblemonEntityReflectionChecked) return;
        cobblemonEntityReflectionChecked = true;
        try {
            pokemonEntityClass = Class.forName("com.cobblemon.mod.common.entity.pokemon.PokemonEntity");
            entityGetPokemonMethod = pokemonEntityClass.getMethod("getPokemon");
            entityGetExposedSpeciesMethod = pokemonEntityClass.getMethod("getExposedSpecies");
            entityGetExposedAspectsMethod = pokemonEntityClass.getMethod("getExposedAspects");
            entityGetAspectsMethod = pokemonEntityClass.getMethod("getAspects");
            entityLabelLevelMethod = pokemonEntityClass.getMethod("labelLevel");

            Class<?> pokemonClass = Class.forName("com.cobblemon.mod.common.pokemon.Pokemon");
            pokemonGetSpeciesMethod = pokemonClass.getMethod("getSpecies");
            pokemonGetLevelMethod = pokemonClass.getMethod("getLevel");
            pokemonGetShinyMethod = pokemonClass.getMethod("getShiny");
            pokemonIsLegendaryMethod = pokemonClass.getMethod("isLegendary");
            pokemonIsMythicalMethod = pokemonClass.getMethod("isMythical");
            pokemonIsUltraBeastMethod = pokemonClass.getMethod("isUltraBeast");

            Class<?> pokeItemClass = Class.forName("com.cobblemon.mod.common.item.PokemonItem");
            pokemonItemFromPokemonMethod = pokeItemClass.getMethod("from", pokemonClass);

            Class<?> speciesClass = Class.forName("com.cobblemon.mod.common.pokemon.Species");
            speciesGetResourceIdMethod = speciesClass.getMethod("getResourceIdentifier");
            speciesGetLabelsMethod = speciesClass.getMethod("getLabels");
            speciesGetTranslatedNameMethod = speciesClass.getMethod("getTranslatedName");

            Class<?> ccClass = Class.forName("com.cobblemon.mod.common.client.CobblemonClient");
            ccInstanceForStorage = ccClass.getField("INSTANCE").get(null);
            ccGetStorageMethod = ccClass.getMethod("getStorage");
            Class<?> smClass = Class.forName("com.cobblemon.mod.common.client.storage.ClientStorageManager");
            storageGetPartyMethod = smClass.getMethod("getParty");
            storageGetPcMethod = smClass.getMethod("getPcStores");
            Class<?> pcClass = Class.forName("com.cobblemon.mod.common.client.storage.ClientPC");
            pcGetBoxesMethod = pcClass.getMethod("getBoxes");
        } catch (Throwable ignored) {
        }
    }

    private static boolean isSpeciesInLivingDex(Identifier speciesResId) {
        if (speciesResId == null) return true;
        long now = System.currentTimeMillis();
        if (now - lastLivingDexScanAt > 2000L) {
            lastLivingDexScanAt = now;
            refreshLivingDexCache();
        }
        return LIVING_DEX_OWNED_CACHE.contains(speciesResId);
    }

    private static void refreshLivingDexCache() {
        LIVING_DEX_OWNED_CACHE.clear();
        if (ccInstanceForStorage == null || ccGetStorageMethod == null || pokemonGetSpeciesMethod == null || speciesGetResourceIdMethod == null) {
            return;
        }
        try {
            Object storage = ccGetStorageMethod.invoke(ccInstanceForStorage);
            if (storage == null) return;
            if (storageGetPartyMethod != null && storageGetPartyMethod.invoke(storage) instanceof Iterable<?> party) {
                for (Object mon : party) {
                    collectSpeciesId(mon);
                }
            }
            if (storageGetPcMethod != null && pcGetBoxesMethod != null) {
                Object pcsObj = storageGetPcMethod.invoke(storage);
                if (pcsObj instanceof java.util.Map<?, ?> pcMap) {
                    for (Object pc : pcMap.values()) {
                        if (pc != null && pcGetBoxesMethod.invoke(pc) instanceof Iterable<?> boxes) {
                            for (Object box : boxes) {
                                if (box instanceof Iterable<?> slots) {
                                    for (Object mon : slots) {
                                        collectSpeciesId(mon);
                                    }
                                }
                            }
                        }
                    }
                }
            }
        } catch (Throwable ignored) {
        }
    }

    private static void collectSpeciesId(Object mon) {
        if (mon == null) return;
        try {
            Object sp = pokemonGetSpeciesMethod.invoke(mon);
            if (sp != null && speciesGetResourceIdMethod.invoke(sp) instanceof Identifier id) {
                LIVING_DEX_OWNED_CACHE.add(id);
            }
        } catch (Throwable ignored) {
        }
    }
}
