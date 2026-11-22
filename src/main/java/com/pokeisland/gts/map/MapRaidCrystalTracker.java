package com.pokeisland.gts.map;

import com.pokeisland.gts.client.GtsTrackerClient;
import com.pokeisland.gts.hud.PokeStonksPlayerTracker;
import net.minecraft.block.BlockState;
import net.minecraft.block.entity.BlockEntity;
import net.minecraft.client.MinecraftClient;
import net.minecraft.item.ItemStack;
import net.minecraft.state.property.Property;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.world.chunk.WorldChunk;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Détecteur client des Cristaux d'Antre de Raid (CobblemonRaidDens) par réflexion pure (zéro Mixin) :
 * lit le Tier (T1–T7), le Type élémentaire, le statut actif et le Boss éventuel sur les chunks chargés,
 * et conserve les cristaux découverts durant la session dans le même sous-serveur/dimension.
 */
public final class MapRaidCrystalTracker {

    public record RaidCrystalMarker(
            int x,
            int y,
            int z,
            int tier,
            String tierLabel,
            String stars,
            String raidTypeName,
            int typeColor,
            int tierColor,
            boolean active,
            boolean atMaxClears,
            int playerCount,
            String bossName,
            ItemStack bossIcon,
            boolean inLoadedChunk
    ) {}

    private static record BossDisplayCache(String bossName, ItemStack bossIcon) {}

    private static final long SCAN_INTERVAL_MS = 1000L;
    private static final int MAX_BOSS_CACHE = 128;
    private static final Map<BlockPos, RaidCrystalMarker> DISCOVERED_RAIDS = new HashMap<>();
    private static final Map<Identifier, BossDisplayCache> BOSS_DISPLAY_CACHE = new HashMap<>();
    private static List<RaidCrystalMarker> cachedList = List.of();
    private static long lastScanAt = 0L;
    private static String lastContextKey = "";

    private static boolean loggedFirstSuccess = false;
    private static boolean loggedReflectionError = false;
    private static boolean loggedBuildError = false;
    private static boolean reflectionChecked = false;
    private static Class<?> raidCrystalEntityClass;
    private static Property<?> raidTierProp;
    private static Property<?> raidTypeProp;
    private static Property<?> raidActiveProp;

    private static Method raidTypeGetColorMethod;
    private static Method entityGetBossLocMethod;
    private static Method entityGetRaidBossMethod;
    private static Method entityIsActiveMethod;
    private static Method entityGetPlayerCountMethod;
    private static Method entityIsAtMaxClearsMethod;

    private static Method registryGetRaidBossMethod;
    private static Method bossGetDisplaySpeciesMethod;
    private static Method bossGetDisplayAspectsMethod;
    private static Method bossGetRewardMethod;
    private static Method bossCreateDisplayAspectsMethod;
    private static Method speciesGetTranslatedNameMethod;

    private MapRaidCrystalTracker() {}

    public static void clear() {
        DISCOVERED_RAIDS.clear();
        BOSS_DISPLAY_CACHE.clear();
        cachedList = List.of();
        lastScanAt = 0L;
        lastContextKey = "";
    }

    public static List<RaidCrystalMarker> getRaidCrystals(MinecraftClient client) {
        if (client == null || client.world == null || client.player == null) {
            if (!DISCOVERED_RAIDS.isEmpty()) {
                clear();
            }
            return List.of();
        }

        String contextKey = WorldMapStore.getCurrentWorldKey() + "|" + WorldMapStore.getCurrentDimensionRawId();
        if (!contextKey.equals(lastContextKey)) {
            DISCOVERED_RAIDS.clear();
            cachedList = List.of();
            lastContextKey = contextKey;
            lastScanAt = 0L;
        }

        long now = System.currentTimeMillis();
        if (now - lastScanAt < SCAN_INTERVAL_MS) {
            return cachedList;
        }
        lastScanAt = now;

        initReflection();
        if (raidCrystalEntityClass == null) {
            return List.of();
        }

        int pcx = client.player.getChunkPos().x;
        int pcz = client.player.getChunkPos().z;
        int radius = Math.min(12, client.options.getClampedViewDistance() + 1);

        Set<Long> loadedChunkKeys = new HashSet<>();
        Set<BlockPos> seenInLoaded = new HashSet<>();

        for (int dz = -radius; dz <= radius; dz++) {
            for (int dx = -radius; dx <= radius; dx++) {
                int cx = pcx + dx;
                int cz = pcz + dz;
                WorldChunk chunk = client.world.getChunkManager().getWorldChunk(cx, cz);
                if (chunk == null || chunk.isEmpty()) continue;

                loadedChunkKeys.add(ChunkPos.toLong(cx, cz));
                for (BlockEntity be : chunk.getBlockEntities().values()) {
                    if (be == null || !raidCrystalEntityClass.isInstance(be)) continue;
                    BlockPos pos = be.getPos().toImmutable();
                    RaidCrystalMarker marker = buildMarker(client, pos, be);
                    if (marker != null) {
                        DISCOVERED_RAIDS.put(pos, marker);
                        seenInLoaded.add(pos);
                    }
                }
            }
        }

        // Supprime uniquement les cristaux disparus dans des chunks actuellement chargés ;
        // marque les autres comme hors portée pour les garder visibles sur la carte.
        Iterator<Map.Entry<BlockPos, RaidCrystalMarker>> it = DISCOVERED_RAIDS.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<BlockPos, RaidCrystalMarker> entry = it.next();
            BlockPos pos = entry.getKey();
            if (seenInLoaded.contains(pos)) continue;

            long chunkKey = ChunkPos.toLong(pos.getX() >> 4, pos.getZ() >> 4);
            if (loadedChunkKeys.contains(chunkKey)) {
                it.remove();
            } else {
                RaidCrystalMarker old = entry.getValue();
                if (old.inLoadedChunk()) {
                    entry.setValue(new RaidCrystalMarker(
                            old.x(), old.y(), old.z(),
                            old.tier(), old.tierLabel(), old.stars(),
                            old.raidTypeName(), old.typeColor(), old.tierColor(),
                            old.active(), old.atMaxClears(), old.playerCount(),
                            old.bossName(), old.bossIcon(), false
                    ));
                }
            }
        }

        List<RaidCrystalMarker> sorted = new ArrayList<>(DISCOVERED_RAIDS.values());
        sorted.sort(Comparator.comparingInt(RaidCrystalMarker::tier));
        cachedList = sorted;
        if (!loggedFirstSuccess && !cachedList.isEmpty()) {
            loggedFirstSuccess = true;
            GtsTrackerClient.LOGGER.info("[PokéStonks RaidTracker] {} cristal(aux) de raid détecté(s).", cachedList.size());
        }
        return cachedList;
    }

    @SuppressWarnings("unchecked")
    private static RaidCrystalMarker buildMarker(MinecraftClient client, BlockPos pos, BlockEntity be) {
        try {
            BlockState state = client.world.getBlockState(pos);
            int tier = 1;
            if (raidTierProp != null && state.contains(raidTierProp)) {
                Object val = state.get(raidTierProp);
                if (val instanceof Enum<?> e) {
                    tier = parseTierFromEnum(e.name());
                }
            }
            int tierColor = colorForTier(tier);
            String tierLabel = "T" + tier;
            String stars = "★".repeat(Math.max(1, tier));

            String typeName = "";
            int typeColor = tierColor;
            if (raidTypeProp != null && state.contains(raidTypeProp)) {
                Object val = state.get(raidTypeProp);
                if (val instanceof Enum<?> e) {
                    typeName = translateRaidType(e.name());
                    if (!"NONE".equalsIgnoreCase(e.name()) && raidTypeGetColorMethod != null) {
                        Object colObj = raidTypeGetColorMethod.invoke(val);
                        if (colObj instanceof Number n) {
                            int rgb = n.intValue() & 0x00FFFFFF;
                            if (rgb != 0) {
                                typeColor = 0xFF000000 | rgb;
                            }
                        }
                    }
                }
            }

            boolean active = true;
            if (raidActiveProp != null && state.contains(raidActiveProp)) {
                Object actObj = state.get(raidActiveProp);
                if (actObj instanceof Boolean b) {
                    active = b;
                }
            } else if (entityIsActiveMethod != null) {
                Object actObj = entityIsActiveMethod.invoke(be, state);
                if (actObj instanceof Boolean b) active = b;
            }

            int playerCount = 0;
            try {
                if (entityGetPlayerCountMethod != null && entityGetPlayerCountMethod.invoke(be) instanceof Number n) {
                    playerCount = n.intValue();
                }
            } catch (Throwable ignored) {
            }

            String bossName = "";
            ItemStack bossIcon = ItemStack.EMPTY;
            boolean bossResolved = false;
            Identifier bossLoc = null;
            try {
                if (entityGetBossLocMethod != null && entityGetBossLocMethod.invoke(be) instanceof Identifier id) {
                    bossLoc = id;
                }
            } catch (Throwable ignored) {
            }

            BossDisplayCache cachedBoss = bossLoc != null ? BOSS_DISPLAY_CACHE.get(bossLoc) : null;
            if (cachedBoss != null) {
                bossName = cachedBoss.bossName();
                bossIcon = cachedBoss.bossIcon();
                bossResolved = true;
            } else {
                try {
                    Object boss = resolveRaidBoss(be, bossLoc);
                    if (boss != null) {
                        bossResolved = true;
                        if (bossGetDisplaySpeciesMethod != null) {
                            Object species = bossGetDisplaySpeciesMethod.invoke(boss);
                            if (species == null && bossGetRewardMethod != null && bossCreateDisplayAspectsMethod != null) {
                                if (bossGetRewardMethod.invoke(boss) != null) {
                                    bossCreateDisplayAspectsMethod.invoke(boss);
                                    species = bossGetDisplaySpeciesMethod.invoke(boss);
                                }
                            }
                            if (species != null) {
                                if (speciesGetTranslatedNameMethod != null) {
                                    Object textObj = speciesGetTranslatedNameMethod.invoke(species);
                                    if (textObj instanceof net.minecraft.text.Text txt) {
                                        String s = txt.getString();
                                        if (s != null) bossName = s.trim();
                                    }
                                }
                                Set<String> aspects = null;
                                if (bossGetDisplayAspectsMethod != null) {
                                    Object aspObj = bossGetDisplayAspectsMethod.invoke(boss);
                                    if (aspObj instanceof Set<?> s) {
                                        aspects = (Set<String>) s;
                                    }
                                }
                                bossIcon = PokeStonksPlayerTracker.resolveSpeciesIcon(species, aspects);
                            }
                        }
                    }
                    if (bossLoc != null && (!bossName.isEmpty() || !bossIcon.isEmpty())) {
                        if (BOSS_DISPLAY_CACHE.size() >= MAX_BOSS_CACHE) {
                            BOSS_DISPLAY_CACHE.clear();
                        }
                        BOSS_DISPLAY_CACHE.put(bossLoc, new BossDisplayCache(bossName, bossIcon));
                    }
                } catch (Throwable ignored) {
                }
            }

            // RaidCrystalBlockEntity.isAtMaxClears() retourne true par défaut si getRaidBoss() est null côté client.
            boolean atMaxClears = false;
            try {
                if (bossResolved && entityIsAtMaxClearsMethod != null) {
                    Object maxObj = entityIsAtMaxClearsMethod.invoke(be);
                    if (maxObj instanceof Boolean b) atMaxClears = b;
                }
            } catch (Throwable ignored) {
            }

            return new RaidCrystalMarker(
                    pos.getX(), pos.getY(), pos.getZ(),
                    tier, tierLabel, stars,
                    typeName, typeColor, tierColor,
                    active, atMaxClears, playerCount,
                    bossName, bossIcon, true
            );
        } catch (Throwable t) {
            if (!loggedBuildError) {
                loggedBuildError = true;
                GtsTrackerClient.LOGGER.warn("[PokéStonks RaidTracker] Erreur buildMarker en {}: {}", pos, t.toString());
            }
            return null;
        }
    }

    private static Object resolveRaidBoss(BlockEntity be, Identifier bossLoc) {
        try {
            if (bossLoc != null && registryGetRaidBossMethod != null) {
                Object boss = registryGetRaidBossMethod.invoke(null, bossLoc);
                if (boss != null) return boss;
            }
            if (entityGetRaidBossMethod != null) {
                return entityGetRaidBossMethod.invoke(be);
            }
        } catch (Throwable t) {
            if (!loggedReflectionError) {
                loggedReflectionError = true;
                GtsTrackerClient.LOGGER.warn("[PokéStonks RaidTracker] Réflexion CobblemonRaidDens partielle/échouée: {}", t.toString());
            }
        }
        return null;
    }

    private static int parseTierFromEnum(String enumName) {
        if (enumName == null) return 1;
        return switch (enumName.toUpperCase(Locale.ROOT)) {
            case "TIER_ONE" -> 1;
            case "TIER_TWO" -> 2;
            case "TIER_THREE" -> 3;
            case "TIER_FOUR" -> 4;
            case "TIER_FIVE" -> 5;
            case "TIER_SIX" -> 6;
            case "TIER_SEVEN" -> 7;
            default -> 1;
        };
    }

    public static int colorForTier(int tier) {
        return switch (tier) {
            case 2 -> 0xFF4ADE80;
            case 3 -> 0xFF38BDF8;
            case 4 -> 0xFFC084FC;
            case 5 -> 0xFFFB923C;
            case 6 -> 0xFFF43F5E;
            case 7 -> 0xFFFFE74B;
            default -> 0xFFCBD5E1;
        };
    }

    private static String translateRaidType(String enumName) {
        if (enumName == null) return "";
        return switch (enumName.toUpperCase(Locale.ROOT)) {
            case "NONE" -> "";
            case "NORMAL" -> "Normal";
            case "FIGHTING" -> "Combat";
            case "FLYING" -> "Vol";
            case "POISON" -> "Poison";
            case "GROUND" -> "Sol";
            case "ROCK" -> "Roche";
            case "BUG" -> "Insecte";
            case "GHOST" -> "Spectre";
            case "STEEL" -> "Acier";
            case "FIRE" -> "Feu";
            case "WATER" -> "Eau";
            case "GRASS" -> "Plante";
            case "ELECTRIC" -> "Électrik";
            case "PSYCHIC" -> "Psy";
            case "ICE" -> "Glace";
            case "DRAGON" -> "Dragon";
            case "DARK" -> "Ténèbres";
            case "FAIRY" -> "Fée";
            case "STELLAR" -> "Stellaire";
            default -> enumName;
        };
    }

    private static void initReflection() {
        if (reflectionChecked) return;
        reflectionChecked = true;
        try {
            raidCrystalEntityClass = Class.forName("com.necro.raid.dens.common.blocks.entity.RaidCrystalBlockEntity");
            Class<?> blockClass = Class.forName("com.necro.raid.dens.common.blocks.block.RaidCrystalBlock");
            raidTierProp = readPropertyField(blockClass, "RAID_TIER");
            raidTypeProp = readPropertyField(blockClass, "RAID_TYPE");
            raidActiveProp = readPropertyField(blockClass, "ACTIVE");

            Class<?> raidTypeClass = Class.forName("com.necro.raid.dens.common.data.raid.RaidType");
            raidTypeGetColorMethod = raidTypeClass.getMethod("getColor");

            entityGetBossLocMethod = raidCrystalEntityClass.getMethod("getRaidBossLocation");
            entityGetRaidBossMethod = raidCrystalEntityClass.getMethod("getRaidBoss");
            entityIsActiveMethod = raidCrystalEntityClass.getMethod("isActive", BlockState.class);
            entityGetPlayerCountMethod = raidCrystalEntityClass.getMethod("getPlayerCount");
            entityIsAtMaxClearsMethod = raidCrystalEntityClass.getMethod("isAtMaxClears");

            Class<?> regClass = Class.forName("com.necro.raid.dens.common.client.ClientRaidRegistry");
            registryGetRaidBossMethod = regClass.getMethod("getRaidBoss", Identifier.class);

            Class<?> bossClass = Class.forName("com.necro.raid.dens.common.data.raid.RaidBoss");
            bossGetDisplaySpeciesMethod = bossClass.getMethod("getDisplaySpecies");
            bossGetDisplayAspectsMethod = bossClass.getMethod("getDisplayAspects");
            bossGetRewardMethod = bossClass.getMethod("getReward");
            bossCreateDisplayAspectsMethod = bossClass.getMethod("createDisplayAspects");

            Class<?> speciesClass = Class.forName("com.cobblemon.mod.common.pokemon.Species");
            speciesGetTranslatedNameMethod = speciesClass.getMethod("getTranslatedName");
        } catch (Throwable t) {
            if (!loggedReflectionError) {
                loggedReflectionError = true;
                GtsTrackerClient.LOGGER.warn("[PokéStonks RaidTracker] Réflexion CobblemonRaidDens partielle/échouée: {}", t.toString());
            }
        }
    }

    private static Property<?> readPropertyField(Class<?> cls, String name) {
        try {
            Field f = cls.getField(name);
            Object v = f.get(null);
            if (v instanceof Property<?> p) {
                return p;
            }
        } catch (Throwable t) {
            if (!loggedReflectionError) {
                loggedReflectionError = true;
                GtsTrackerClient.LOGGER.warn("[PokéStonks RaidTracker] Réflexion CobblemonRaidDens partielle/échouée: {}", t.toString());
            }
        }
        return null;
    }
}
