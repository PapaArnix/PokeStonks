package com.pokeisland.gts.hud;

import com.pokeisland.gts.client.GtsConfig;
import com.pokeisland.gts.map.PokeStonksWishlistManager;
import net.minecraft.client.MinecraftClient;
import net.minecraft.item.ItemStack;
import net.minecraft.text.OrderedText;
import net.minecraft.text.Text;
import net.minecraft.util.Identifier;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Tracker client de combat Cobblemon par réflexion pure (zéro Mixin) :
 * lit le ClientBattle actif (alliés, adversaires, PV, statuts, boosts, types, Pokédex/Wishlist)
 * et masque les anciennes tuiles de BattleOverlay via hidePortraits lorsque nos HUDs de combat GTS sont actifs.
 */
public final class PokeStonksBattleTracker {

    public record StatBoostBadge(String label, int stage) {}

    public record BattleMonEntry(
            String name,
            int level,
            float hpValue,
            float maxHp,
            float hpRatio,
            boolean hpFlat,
            boolean fainted,
            boolean shiny,
            String genderSymbol,
            int genderColor,
            String statusTag,
            int statusColor,
            String type1Name,
            int type1Color,
            String type2Name,
            int type2Color,
            List<StatBoostBadge> boosts,
            boolean uncaught,
            boolean wishlisted,
            ItemStack icon,
            String abilityName,
            String natureName,
            String heldItemName,
            int statHp,
            int statAtk,
            int statDef,
            int statSpa,
            int statSpd,
            int statSpe,
            boolean statsAreBase,
            String speedRange
    ) {}

    public record BattleSnapshot(
            boolean inBattle,
            boolean wildBattle,
            boolean mustChoose,
            String allyTrainerName,
            int allyAliveCount,
            int allyTotalCount,
            List<BattleMonEntry> allyActive,
            String enemyTrainerName,
            int enemyAliveCount,
            int enemyTotalCount,
            List<BattleMonEntry> enemyActive,
            List<String> recentMessages
    ) {}

    private static final BattleSnapshot EMPTY_SNAPSHOT = new BattleSnapshot(
            false, false, false, "", 0, 0, List.of(), "", 0, 0, List.of(), List.of()
    );

    private static boolean reflectionChecked = false;
    private static Object cobblemonClientInstance;
    private static Method getBattleMethod;
    private static Method getBattleOverlayMethod;
    private static Field hidePortraitsField;

    private static Method battleGetSide1Method;
    private static Method battleGetSide2Method;
    private static Method battleIsPvWMethod;
    private static Method battleGetMustChooseMethod;
    private static Method battleGetMessagesMethod;
    private static Field messageQueueMessagesField;

    private static Method sideGetActorsMethod;
    private static Method actorGetUuidMethod;
    private static Method actorGetDisplayNameMethod;
    private static Method actorGetPokemonMethod;
    private static Method actorGetActivePokemonMethod;

    private static Method activeGetBattlePokemonMethod;
    private static Method activeGetAnimationsMethod;
    private static Method animShouldHoldMethod;
    private static Method animInvokeMethod;
    private static Method monGetDisplayNameMethod;
    private static Method monGetPropertiesMethod;
    private static Method monGetHpValueMethod;
    private static Method monGetMaxHpMethod;
    private static Method monIsHpFlatMethod;
    private static Method monGetStatusMethod;
    private static Method monGetStatChangesMethod;
    private static Method monGetSpeciesMethod;
    private static Method monGetLevelMethod;
    private static Method monGetGenderMethod;

    private static Method propGetAspectsMethod;
    private static Method propGetShinyMethod;
    private static Method pokemonIsFaintedMethod;
    private static Method monGetUuidMethod;
    private static Method getStorageMethod;
    private static Method storageGetMyPartyMethod;
    private static Method partyFindByUuidMethod;
    private static Method pokemonGetMaxHealthMethod;
    private static Method pokemonGetAttackMethod;
    private static Method pokemonGetDefenceMethod;
    private static Method pokemonGetSpaMethod;
    private static Method pokemonGetSpdMethod;
    private static Method pokemonGetSpeedMethod;
    private static Method pokemonGetAbilityMethod;
    private static Method pokemonGetNatureMethod;
    private static Method pokemonGetHeldItemMethod;
    private static Method abilityGetDisplayNameMethod;
    private static Method natureGetDisplayNameMethod;
    private static Method speciesGetBaseStatsMethod;
    private static Method speciesGetResourceIdMethod;
    private static Method speciesGetPrimaryTypeMethod;
    private static Method speciesGetSecondaryTypeMethod;
    private static Method typeGetNameMethod;
    private static Method typeGetDisplayNameMethod;
    private static Method typeGetHueMethod;
    private static Method statGetShowdownIdMethod;

    private static Boolean lastHidePortraitsApplied = null;
    private static BattleSnapshot cachedLiveSnapshot = EMPTY_SNAPSHOT;
    private static long lastSnapshotAtMs = 0L;

    private PokeStonksBattleTracker() {}

    public static void syncVanillaBattleOverlayVisibility() {
        initReflection();
        if (cobblemonClientInstance == null || getBattleOverlayMethod == null || hidePortraitsField == null) {
            return;
        }
        GtsConfig cfg = GtsConfig.get();
        cfg.ensureLayoutsInitialized();
        boolean shouldHide = cfg.battleAllyLayout.enabled || cfg.battleEnemyLayout.enabled || cfg.battleLogLayout.enabled;
        if (lastHidePortraitsApplied == null || lastHidePortraitsApplied != shouldHide) {
            try {
                Object overlay = getBattleOverlayMethod.invoke(cobblemonClientInstance);
                if (overlay != null) {
                    hidePortraitsField.setBoolean(overlay, shouldHide);
                    lastHidePortraitsApplied = shouldHide;
                }
            } catch (Throwable ignored) {
            }
        }
    }

    public static void resetVisibilityCache() {
        lastHidePortraitsApplied = null;
        cachedLiveSnapshot = EMPTY_SNAPSHOT;
        lastSnapshotAtMs = 0L;
    }

    /**
     * Lorsque hidePortraits = true masque BattleOverlay, Cobblemon n'exécute plus
     * les TileAnimation (notamment HealthChangeAnimation) de ActiveClientBattlePokemon.
     * On les fait donc avancer ici à chaque tick client (deltaTicks = 1.0f) pour que
     * ClientBattlePokemon.hpValue reste parfaitement synchronisé avec le combat.
     */
    public static void tickAnimations() {
        if (!Boolean.TRUE.equals(lastHidePortraitsApplied)) {
            return;
        }
        initReflection();
        if (cobblemonClientInstance == null || getBattleMethod == null
                || activeGetAnimationsMethod == null || animInvokeMethod == null) {
            return;
        }
        try {
            Object battle = getBattleMethod.invoke(cobblemonClientInstance);
            if (battle == null) return;
            tickSideAnimations(battleGetSide1Method.invoke(battle));
            tickSideAnimations(battleGetSide2Method.invoke(battle));
        } catch (Throwable ignored) {
        }
    }

    private static void tickSideAnimations(Object side) {
        if (side == null || sideGetActorsMethod == null || actorGetActivePokemonMethod == null) return;
        try {
            if (!(sideGetActorsMethod.invoke(side) instanceof List<?> actors)) return;
            for (Object actor : actors) {
                if (actor == null) continue;
                if (!(actorGetActivePokemonMethod.invoke(actor) instanceof List<?> actList)) continue;
                for (Object act : actList) {
                    if (act == null) continue;
                    Object animObj = activeGetAnimationsMethod.invoke(act);
                    if (!(animObj instanceof java.util.Queue<?> queue) || queue.isEmpty()) continue;
                    boolean held = false;
                    Iterator<?> it = queue.iterator();
                    while (it.hasNext() && !held) {
                        Object anim = it.next();
                        if (anim == null) {
                            it.remove();
                            continue;
                        }
                        if (animShouldHoldMethod != null && Boolean.TRUE.equals(animShouldHoldMethod.invoke(anim))) {
                            held = true;
                        }
                        if (Boolean.TRUE.equals(animInvokeMethod.invoke(anim, act, 1.0f))) {
                            it.remove();
                        }
                    }
                }
            }
        } catch (Throwable ignored) {
        }
    }

    public static BattleSnapshot getSnapshot(boolean preview) {
        if (!preview) {
            long now = System.currentTimeMillis();
            if (now - lastSnapshotAtMs < 50L) {
                return cachedLiveSnapshot;
            }
        }
        BattleSnapshot snap = computeSnapshotInternal(preview);
        if (!preview) {
            cachedLiveSnapshot = snap;
            lastSnapshotAtMs = System.currentTimeMillis();
        }
        return snap;
    }

    private static BattleSnapshot computeSnapshotInternal(boolean preview) {
        MinecraftClient client = MinecraftClient.getInstance();
        if (client == null || client.player == null || client.world == null) {
            return preview ? sampleSnapshot() : EMPTY_SNAPSHOT;
        }

        initReflection();
        if (cobblemonClientInstance == null || getBattleMethod == null) {
            return preview ? sampleSnapshot() : EMPTY_SNAPSHOT;
        }

        try {
            Object battle = getBattleMethod.invoke(cobblemonClientInstance);
            if (battle == null) {
                return preview ? sampleSnapshot() : EMPTY_SNAPSHOT;
            }

            Object side1 = battleGetSide1Method.invoke(battle);
            Object side2 = battleGetSide2Method.invoke(battle);
            boolean isWild = battleIsPvWMethod != null && Boolean.TRUE.equals(battleIsPvWMethod.invoke(battle));
            boolean mustChoose = battleGetMustChooseMethod != null && Boolean.TRUE.equals(battleGetMustChooseMethod.invoke(battle));

            UUID playerUuid = client.player.getUuid();
            Object allySide = side1;
            Object enemySide = side2;
            if (side2 != null && sideContainsActor(side2, playerUuid) && !sideContainsActor(side1, playerUuid)) {
                allySide = side2;
                enemySide = side1;
            }

            SideSummary allySum = readSide(allySide, false);
            SideSummary enemySum = readSide(enemySide, isWild);
            List<String> recentMsgs = readRecentMessages(battle, 4);

            return new BattleSnapshot(
                    true,
                    isWild,
                    mustChoose,
                    allySum.trainerName.isEmpty() ? client.player.getName().getString() : allySum.trainerName,
                    allySum.aliveCount,
                    allySum.totalCount,
                    allySum.activeMons,
                    enemySum.trainerName.isEmpty() ? (isWild ? "Pokémon Sauvage" : "Adversaire") : enemySum.trainerName,
                    enemySum.aliveCount,
                    enemySum.totalCount,
                    enemySum.activeMons,
                    recentMsgs
            );
        } catch (Throwable ignored) {
            return preview ? sampleSnapshot() : EMPTY_SNAPSHOT;
        }
    }

    private record SideSummary(String trainerName, int aliveCount, int totalCount, List<BattleMonEntry> activeMons) {}

    private static boolean sideContainsActor(Object side, UUID playerUuid) {
        if (side == null || playerUuid == null || sideGetActorsMethod == null || actorGetUuidMethod == null) {
            return false;
        }
        try {
            if (sideGetActorsMethod.invoke(side) instanceof List<?> actors) {
                for (Object actor : actors) {
                    if (actor != null && playerUuid.equals(actorGetUuidMethod.invoke(actor))) {
                        return true;
                    }
                }
            }
        } catch (Throwable ignored) {
        }
        return false;
    }

    private static SideSummary readSide(Object side, boolean isWildSide) {
        if (side == null || sideGetActorsMethod == null) {
            return new SideSummary("", 0, 0, List.of());
        }
        StringBuilder nameSb = new StringBuilder();
        int totalCount = 0;
        int aliveCount = 0;
        List<BattleMonEntry> active = new ArrayList<>(3);

        try {
            if (sideGetActorsMethod.invoke(side) instanceof List<?> actors) {
                for (Object actor : actors) {
                    if (actor == null) continue;
                    if (actorGetDisplayNameMethod != null && actorGetDisplayNameMethod.invoke(actor) instanceof Text txt) {
                        String s = txt.getString().trim();
                        if (!s.isEmpty()) {
                            if (nameSb.length() > 0) nameSb.append(" & ");
                            nameSb.append(s);
                        }
                    }
                    if (actorGetPokemonMethod != null && actorGetPokemonMethod.invoke(actor) instanceof List<?> party) {
                        for (Object mon : party) {
                            if (mon == null) continue;
                            totalCount++;
                            boolean fainted = pokemonIsFaintedMethod != null && Boolean.TRUE.equals(pokemonIsFaintedMethod.invoke(mon));
                            if (!fainted) aliveCount++;
                        }
                    }
                    if (actorGetActivePokemonMethod != null && actorGetActivePokemonMethod.invoke(actor) instanceof List<?> actList) {
                        for (Object act : actList) {
                            if (act == null) continue;
                            Object battleMon = activeGetBattlePokemonMethod != null ? activeGetBattlePokemonMethod.invoke(act) : null;
                            if (battleMon != null) {
                                BattleMonEntry entry = buildBattleMon(battleMon, isWildSide);
                                if (entry != null) {
                                    active.add(entry);
                                }
                            }
                        }
                    }
                }
            }
        } catch (Throwable ignored) {
        }

        if (totalCount == 0 && !active.isEmpty()) {
            totalCount = active.size();
            for (BattleMonEntry e : active) {
                if (!e.fainted()) aliveCount++;
            }
        }
        return new SideSummary(nameSb.toString(), aliveCount, totalCount, active);
    }

    @SuppressWarnings("unchecked")
    private static BattleMonEntry buildBattleMon(Object mon, boolean checkWildBadges) {
        try {
            String name = "Pokémon";
            if (monGetDisplayNameMethod != null && monGetDisplayNameMethod.invoke(mon) instanceof Text txt) {
                String s = txt.getString().trim();
                if (!s.isEmpty()) name = s;
            }

            int level = (monGetLevelMethod != null && monGetLevelMethod.invoke(mon) instanceof Number n) ? n.intValue() : 1;
            float hpVal = (monGetHpValueMethod != null && monGetHpValueMethod.invoke(mon) instanceof Number n) ? Math.max(0.0f, n.floatValue()) : 0.0f;
            float maxHp = (monGetMaxHpMethod != null && monGetMaxHpMethod.invoke(mon) instanceof Number n) ? Math.max(0.0001f, n.floatValue()) : 1.0f;
            boolean hpFlat = monIsHpFlatMethod != null && Boolean.TRUE.equals(monIsHpFlatMethod.invoke(mon));
            float hpRatio = hpFlat
                    ? Math.max(0.0f, Math.min(1.0f, hpVal / maxHp))
                    : Math.max(0.0f, Math.min(1.0f, (maxHp > 1.5f && hpVal > 1.0f) ? (hpVal / maxHp) : hpVal));
            boolean fainted = hpVal <= 0.0f;

            Object props = monGetPropertiesMethod != null ? monGetPropertiesMethod.invoke(mon) : null;
            Set<String> aspects = Collections.emptySet();
            boolean shiny = false;
            if (props != null) {
                if (propGetAspectsMethod != null && propGetAspectsMethod.invoke(props) instanceof Set<?> s) {
                    aspects = new HashSet<>((Set<String>) s);
                }
                if (propGetShinyMethod != null && Boolean.TRUE.equals(propGetShinyMethod.invoke(props))) {
                    shiny = true;
                }
            }
            if (!shiny) {
                for (String a : aspects) {
                    if ("shiny".equalsIgnoreCase(a)) {
                        shiny = true;
                        break;
                    }
                }
            }
            Set<String> iconAspects = new HashSet<>(aspects);
            if (shiny) iconAspects.add("shiny");

            Object species = monGetSpeciesMethod != null ? monGetSpeciesMethod.invoke(mon) : null;
            ItemStack icon = species != null ? PokeStonksPlayerTracker.resolveSpeciesIcon(species, iconAspects) : ItemStack.EMPTY;

            String speciesKey = "";
            Identifier speciesResId = null;
            String type1Name = "";
            int type1Color = 0xFF94A3B8;
            String type2Name = "";
            int type2Color = 0xFF94A3B8;

            if (species != null) {
                if (speciesGetResourceIdMethod != null && speciesGetResourceIdMethod.invoke(species) instanceof Identifier id) {
                    speciesResId = id;
                    speciesKey = id.getPath();
                }
                if (speciesGetPrimaryTypeMethod != null) {
                    Object t1 = speciesGetPrimaryTypeMethod.invoke(species);
                    if (t1 != null) {
                        type1Name = readTypeName(t1);
                        type1Color = readTypeColor(t1);
                    }
                }
                if (speciesGetSecondaryTypeMethod != null) {
                    Object t2 = speciesGetSecondaryTypeMethod.invoke(species);
                    if (t2 != null) {
                        type2Name = readTypeName(t2);
                        type2Color = readTypeColor(t2);
                    }
                }
            }

            String genderSym = "";
            int genderCol = 0xFFFFFFFF;
            if (monGetGenderMethod != null) {
                Object g = monGetGenderMethod.invoke(mon);
                if (g != null) {
                    String gs = g.toString().toUpperCase(Locale.ROOT);
                    if ("MALE".equals(gs)) { genderSym = "♂"; genderCol = 0xFF60A5FA; }
                    else if ("FEMALE".equals(gs)) { genderSym = "♀"; genderCol = 0xFFF472B6; }
                }
            }

            String statusTag = "";
            int statusCol = 0xFFFFFFFF;
            if (monGetStatusMethod != null) {
                Object st = monGetStatusMethod.invoke(mon);
                if (st != null) {
                    String s = st.toString().toLowerCase(Locale.ROOT);
                    if (s.contains("burn")) { statusTag = "BRN"; statusCol = 0xFFFB923C; }
                    else if (s.contains("para")) { statusTag = "PAR"; statusCol = 0xFFFACC15; }
                    else if (s.contains("tox")) { statusTag = "TOX"; statusCol = 0xFFA855F7; }
                    else if (s.contains("poison")) { statusTag = "PSN"; statusCol = 0xFFC084FC; }
                    else if (s.contains("sleep")) { statusTag = "SLP"; statusCol = 0xFF94A3B8; }
                    else if (s.contains("frozen") || s.contains("freeze")) { statusTag = "FRZ"; statusCol = 0xFF38BDF8; }
                }
            }

            List<StatBoostBadge> boosts = new ArrayList<>();
            if (monGetStatChangesMethod != null && monGetStatChangesMethod.invoke(mon) instanceof Map<?, ?> map) {
                for (Map.Entry<?, ?> entry : map.entrySet()) {
                    if (entry.getKey() == null || !(entry.getValue() instanceof Number n)) continue;
                    int stage = n.intValue();
                    if (stage == 0) continue;
                    String id = statGetShowdownIdMethod != null
                            ? String.valueOf(statGetShowdownIdMethod.invoke(entry.getKey()))
                            : entry.getKey().toString();
                    String shortStat = formatShortStat(id);
                    String sign = stage > 0 ? "+" : "";
                    boosts.add(new StatBoostBadge(sign + stage + " " + shortStat, stage));
                }
            }

            boolean uncaught = checkWildBadges && speciesResId != null && PokeStonksPlayerTracker.isSpeciesUncaughtInPokedex(speciesResId);
            boolean wishlisted = checkWildBadges && PokeStonksWishlistManager.isWishlisted(speciesKey, name);

            String abilityName = "";
            String natureName = "";
            String heldItemName = "";
            int sHp = 0, sAtk = 0, sDef = 0, sSpa = 0, sSpd = 0, sSpe = 0;
            boolean statsAreBase = true;
            String speedRange = "";

            Object ownPoke = findOwnPartyPokemon(mon);
            if (ownPoke != null) {
                statsAreBase = false;
                sHp = readInt(pokemonGetMaxHealthMethod, ownPoke);
                sAtk = readInt(pokemonGetAttackMethod, ownPoke);
                sDef = readInt(pokemonGetDefenceMethod, ownPoke);
                sSpa = readInt(pokemonGetSpaMethod, ownPoke);
                sSpd = readInt(pokemonGetSpdMethod, ownPoke);
                sSpe = readInt(pokemonGetSpeedMethod, ownPoke);
                abilityName = readTranslatedDisplay(pokemonGetAbilityMethod, ownPoke, abilityGetDisplayNameMethod);
                natureName = readTranslatedDisplay(pokemonGetNatureMethod, ownPoke, natureGetDisplayNameMethod);
                if (pokemonGetHeldItemMethod != null) {
                    Object heldObj = pokemonGetHeldItemMethod.invoke(ownPoke);
                    if (heldObj instanceof ItemStack stack && !stack.isEmpty()) {
                        heldItemName = stack.getName().getString().trim();
                    }
                }
            } else if (species != null && speciesGetBaseStatsMethod != null) {
                if (speciesGetBaseStatsMethod.invoke(species) instanceof Map<?, ?> baseMap) {
                    for (Map.Entry<?, ?> e : baseMap.entrySet()) {
                        if (e.getKey() == null || !(e.getValue() instanceof Number nv)) continue;
                        String id = statGetShowdownIdMethod != null
                                ? String.valueOf(statGetShowdownIdMethod.invoke(e.getKey())).toLowerCase(Locale.ROOT)
                                : e.getKey().toString().toLowerCase(Locale.ROOT);
                        int val = nv.intValue();
                        switch (id) {
                            case "hp" -> sHp = val;
                            case "atk", "attack" -> sAtk = val;
                            case "def", "defence", "defense" -> sDef = val;
                            case "spa", "special_attack" -> sSpa = val;
                            case "spd", "special_defence", "special_defense" -> sSpd = val;
                            case "spe", "speed" -> sSpe = val;
                        }
                    }
                    if (sSpe > 0) {
                        int minSpe = Math.max(1, ((2 * sSpe) * level / 100 + 5) * 9 / 10);
                        int maxSpe = Math.max(minSpe, ((2 * sSpe + 31 + 63) * level / 100 + 5) * 11 / 10);
                        speedRange = minSpe + "–" + maxSpe;
                    }
                }
            }

            return new BattleMonEntry(
                    name, level, hpVal, maxHp, hpRatio, hpFlat, fainted, shiny,
                    genderSym, genderCol, statusTag, statusCol,
                    type1Name, type1Color, type2Name, type2Color,
                    boosts, uncaught, wishlisted, icon,
                    abilityName, natureName, heldItemName,
                    sHp, sAtk, sDef, sSpa, sSpd, sSpe, statsAreBase, speedRange
            );
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static Object findOwnPartyPokemon(Object clientBattleMon) {
        if (clientBattleMon == null || monGetUuidMethod == null || cobblemonClientInstance == null
                || getStorageMethod == null || storageGetMyPartyMethod == null || partyFindByUuidMethod == null) {
            return null;
        }
        try {
            Object uuidObj = monGetUuidMethod.invoke(clientBattleMon);
            if (!(uuidObj instanceof UUID uuid)) return null;
            Object storage = getStorageMethod.invoke(cobblemonClientInstance);
            if (storage == null) return null;
            Object party = storageGetMyPartyMethod.invoke(storage);
            if (party == null) return null;
            return partyFindByUuidMethod.invoke(party, uuid);
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static int readInt(Method m, Object target) {
        if (m == null || target == null) return 0;
        try {
            Object v = m.invoke(target);
            return (v instanceof Number n) ? n.intValue() : 0;
        } catch (Throwable ignored) {
            return 0;
        }
    }

    private static String readTranslatedDisplay(Method getter, Object target, Method displayMethod) {
        if (getter == null || target == null) return "";
        try {
            Object obj = getter.invoke(target);
            if (obj == null) return "";
            if (displayMethod != null) {
                Object disp = displayMethod.invoke(obj);
                if (disp instanceof Text txt) return txt.getString().trim();
                if (disp instanceof String s) {
                    String translated = Text.translatable(s).getString().trim();
                    return translated.isEmpty() ? s : translated;
                }
            }
        } catch (Throwable ignored) {
        }
        return "";
    }

    private static String readTypeName(Object typeObj) {
        try {
            if (typeGetDisplayNameMethod != null && typeGetDisplayNameMethod.invoke(typeObj) instanceof Text txt) {
                String s = txt.getString().trim();
                if (!s.isEmpty()) return s;
            }
            if (typeGetNameMethod != null) {
                Object n = typeGetNameMethod.invoke(typeObj);
                if (n != null) return n.toString().trim();
            }
        } catch (Throwable ignored) {
        }
        return "";
    }

    private static int readTypeColor(Object typeObj) {
        try {
            if (typeGetHueMethod != null && typeGetHueMethod.invoke(typeObj) instanceof Number n) {
                return 0xFF000000 | (n.intValue() & 0x00FFFFFF);
            }
        } catch (Throwable ignored) {
        }
        return 0xFF94A3B8;
    }

    private static String formatShortStat(String showdownId) {
        if (showdownId == null) return "STAT";
        return switch (showdownId.toLowerCase(Locale.ROOT)) {
            case "atk", "attack" -> "ATQ";
            case "def", "defence", "defense" -> "DEF";
            case "spa", "special_attack" -> "ATQ.S";
            case "spd", "special_defence", "special_defense" -> "DEF.S";
            case "spe", "speed" -> "VIT";
            case "accuracy" -> "PRÉ";
            case "evasion" -> "ESQ";
            default -> showdownId.toUpperCase(Locale.ROOT);
        };
    }

    private static List<String> readRecentMessages(Object battle, int limit) {
        if (battle == null || battleGetMessagesMethod == null || messageQueueMessagesField == null) {
            return List.of();
        }
        try {
            Object queue = battleGetMessagesMethod.invoke(battle);
            Object listObj = queue != null ? messageQueueMessagesField.get(queue) : null;
            if (!(listObj instanceof List<?> rawList) || rawList.isEmpty()) {
                return List.of();
            }
            int size = rawList.size();
            int start = Math.max(0, size - limit);
            List<String> out = new ArrayList<>(limit);
            for (int i = start; i < size; i++) {
                Object item = rawList.get(i);
                if (item instanceof OrderedText ot) {
                    StringBuilder sb = new StringBuilder();
                    ot.accept((idx, style, cp) -> {
                        sb.appendCodePoint(cp);
                        return true;
                    });
                    String line = sb.toString().replaceAll("(?i)[§&][0-9A-FK-OR]", "").trim();
                    if (!line.isEmpty()) {
                        out.add(line);
                    }
                }
            }
            return out;
        } catch (Throwable ignored) {
            return List.of();
        }
    }

    private static BattleSnapshot sampleSnapshot() {
        BattleMonEntry ally = new BattleMonEntry(
                "Dracaufeu", 78, 198f, 240f, 0.825f, true, false, false,
                "♂", 0xFF60A5FA, "", 0,
                "Feu", 0xFFFB923C, "Vol", 0xFF93C5FD,
                List.of(new StatBoostBadge("+1 ATQ.S", 1), new StatBoostBadge("+1 VIT", 1)),
                false, false, PokeStonksPlayerTracker.resolveSpeciesIcon("charizard"),
                "Brasier", "Timide", "Restes",
                240, 148, 152, 214, 165, 208, false, ""
        );
        BattleMonEntry enemy = new BattleMonEntry(
                "Rayquaza", 70, 0.64f, 1.0f, 0.64f, false, false, true,
                "", 0xFFFFFFFF, "PAR", 0xFFFACC15,
                "Dragon", 0xFF818CF8, "Vol", 0xFF93C5FD,
                List.of(), true, true, PokeStonksPlayerTracker.resolveSpeciesIcon("rayquaza"),
                "", "", "",
                105, 150, 90, 150, 90, 95, true, "124–206"
        );
        return new BattleSnapshot(
                true, true, true, "Dresseur", 5, 6, List.of(ally),
                "Pokémon Sauvage", 1, 1, List.of(enemy),
                List.of(
                        "Dracaufeu utilise Lance-Flammes !",
                        "Rayquaza est paralysé !",
                        "Choisissez votre action."
                )
        );
    }

    private static void initReflection() {
        if (reflectionChecked) return;
        reflectionChecked = true;
        try {
            Class<?> ccClass = Class.forName("com.cobblemon.mod.common.client.CobblemonClient");
            cobblemonClientInstance = ccClass.getField("INSTANCE").get(null);
            getBattleMethod = ccClass.getMethod("getBattle");
            getBattleOverlayMethod = ccClass.getMethod("getBattleOverlay");
            getStorageMethod = ccClass.getMethod("getStorage");

            Class<?> storageMgrClass = Class.forName("com.cobblemon.mod.common.client.storage.ClientStorageManager");
            storageGetMyPartyMethod = storageMgrClass.getMethod("getParty");
            Class<?> partyClass = Class.forName("com.cobblemon.mod.common.client.storage.ClientParty");
            partyFindByUuidMethod = partyClass.getMethod("findByUUID", UUID.class);

            Class<?> overlayClass = Class.forName("com.cobblemon.mod.common.client.gui.battle.BattleOverlay");
            hidePortraitsField = overlayClass.getDeclaredField("hidePortraits");
            hidePortraitsField.setAccessible(true);

            Class<?> battleClass = Class.forName("com.cobblemon.mod.common.client.battle.ClientBattle");
            battleGetSide1Method = battleClass.getMethod("getSide1");
            battleGetSide2Method = battleClass.getMethod("getSide2");
            battleIsPvWMethod = battleClass.getMethod("isPvW");
            battleGetMustChooseMethod = battleClass.getMethod("getMustChoose");
            battleGetMessagesMethod = battleClass.getMethod("getMessages");

            Class<?> queueClass = Class.forName("com.cobblemon.mod.common.client.battle.ClientBattleMessageQueue");
            messageQueueMessagesField = queueClass.getDeclaredField("messages");
            messageQueueMessagesField.setAccessible(true);

            Class<?> sideClass = Class.forName("com.cobblemon.mod.common.client.battle.ClientBattleSide");
            sideGetActorsMethod = sideClass.getMethod("getActors");

            Class<?> actorClass = Class.forName("com.cobblemon.mod.common.client.battle.ClientBattleActor");
            actorGetUuidMethod = actorClass.getMethod("getUuid");
            actorGetDisplayNameMethod = actorClass.getMethod("getDisplayName");
            actorGetPokemonMethod = actorClass.getMethod("getPokemon");
            actorGetActivePokemonMethod = actorClass.getMethod("getActivePokemon");

            Class<?> actClass = Class.forName("com.cobblemon.mod.common.client.battle.ActiveClientBattlePokemon");
            activeGetBattlePokemonMethod = actClass.getMethod("getBattlePokemon");
            activeGetAnimationsMethod = actClass.getMethod("getAnimations");

            Class<?> tileAnimClass = Class.forName("com.cobblemon.mod.common.client.battle.animations.TileAnimation");
            animShouldHoldMethod = tileAnimClass.getMethod("shouldHoldUntilNextAnimation");
            animInvokeMethod = tileAnimClass.getMethod("invoke", actClass, float.class);

            Class<?> monClass = Class.forName("com.cobblemon.mod.common.client.battle.ClientBattlePokemon");
            monGetUuidMethod = monClass.getMethod("getUuid");
            monGetDisplayNameMethod = monClass.getMethod("getDisplayName");
            monGetPropertiesMethod = monClass.getMethod("getProperties");
            monGetHpValueMethod = monClass.getMethod("getHpValue");
            monGetMaxHpMethod = monClass.getMethod("getMaxHp");
            monIsHpFlatMethod = monClass.getMethod("isHpFlat");
            monGetStatusMethod = monClass.getMethod("getStatus");
            monGetStatChangesMethod = monClass.getMethod("getStatChanges");
            monGetSpeciesMethod = monClass.getMethod("getSpecies");
            monGetLevelMethod = monClass.getMethod("getLevel");
            monGetGenderMethod = monClass.getMethod("getGender");

            Class<?> propClass = Class.forName("com.cobblemon.mod.common.api.pokemon.PokemonProperties");
            propGetAspectsMethod = propClass.getMethod("getAspects");
            propGetShinyMethod = propClass.getMethod("getShiny");

            Class<?> pokeClass = Class.forName("com.cobblemon.mod.common.pokemon.Pokemon");
            pokemonIsFaintedMethod = pokeClass.getMethod("isFainted");
            pokemonGetMaxHealthMethod = pokeClass.getMethod("getMaxHealth");
            pokemonGetAttackMethod = pokeClass.getMethod("getAttack");
            pokemonGetDefenceMethod = pokeClass.getMethod("getDefence");
            pokemonGetSpaMethod = pokeClass.getMethod("getSpecialAttack");
            pokemonGetSpdMethod = pokeClass.getMethod("getSpecialDefence");
            pokemonGetSpeedMethod = pokeClass.getMethod("getSpeed");
            pokemonGetAbilityMethod = pokeClass.getMethod("getAbility");
            pokemonGetNatureMethod = pokeClass.getMethod("getNature");
            pokemonGetHeldItemMethod = pokeClass.getMethod("getHeldItem$common");

            Class<?> abilityClass = Class.forName("com.cobblemon.mod.common.api.abilities.Ability");
            abilityGetDisplayNameMethod = abilityClass.getMethod("getDisplayName");
            Class<?> natureClass = Class.forName("com.cobblemon.mod.common.pokemon.Nature");
            natureGetDisplayNameMethod = natureClass.getMethod("getDisplayName");

            Class<?> speciesClass = Class.forName("com.cobblemon.mod.common.pokemon.Species");
            speciesGetBaseStatsMethod = speciesClass.getMethod("getBaseStats");
            speciesGetResourceIdMethod = speciesClass.getMethod("getResourceIdentifier");
            speciesGetPrimaryTypeMethod = speciesClass.getMethod("getPrimaryType");
            speciesGetSecondaryTypeMethod = speciesClass.getMethod("getSecondaryType");

            Class<?> typeClass = Class.forName("com.cobblemon.mod.common.api.types.ElementalType");
            typeGetNameMethod = typeClass.getMethod("getName");
            typeGetDisplayNameMethod = typeClass.getMethod("getDisplayName");
            typeGetHueMethod = typeClass.getMethod("getHue");

            Class<?> statClass = Class.forName("com.cobblemon.mod.common.api.pokemon.stats.Stat");
            statGetShowdownIdMethod = statClass.getMethod("getShowdownId");
        } catch (Throwable ignored) {
        }
    }
}
