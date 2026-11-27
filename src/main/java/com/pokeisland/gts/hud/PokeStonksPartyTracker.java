package com.pokeisland.gts.hud;

import com.pokeisland.gts.client.GtsConfig;
import net.minecraft.client.MinecraftClient;
import net.minecraft.item.ItemStack;
import net.minecraft.text.Text;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Tracker client de l'équipe Cobblemon pour le HUD Sélecteur d'équipe GTS (vertical ou horizontal)
 * et masquage propre de l'ancien PartyOverlay Cobblemon via HidePartyBinding (zéro Mixin).
 */
public final class PokeStonksPartyTracker {

    public record PartyMember(
            int slotIndex,
            String name,
            int level,
            int hp,
            int maxHp,
            float hpRatio,
            boolean fainted,
            boolean shiny,
            boolean sentOut,
            String genderSymbol,
            int genderColor,
            String statusTag,
            int statusColor,
            ItemStack icon
    ) {}

    public record PartySnapshot(
            List<PartyMember> members,
            int selectedSlot
    ) {}

    private static boolean reflectionChecked = false;
    private static Object cobblemonClientInstance;
    private static Method getStorageMethod;
    private static Method getPartyMethod;
    private static Method getSlotsMethod;
    private static Method getSelectedSlotMethod;

    private static Method pokemonGetSpeciesMethod;
    private static Method pokemonGetAspectsMethod;
    private static Method pokemonGetLevelMethod;
    private static Method pokemonGetCurrentHealthMethod;
    private static Method pokemonGetMaxHealthMethod;
    private static Method pokemonIsFaintedMethod;
    private static Method pokemonGetShinyMethod;
    private static Method pokemonGetGenderMethod;
    private static Method pokemonGetStatusMethod;
    private static Method pokemonGetStateMethod;
    private static Method pokemonGetDisplayNameMethod;
    private static Method speciesGetTranslatedNameMethod;

    private static Object eggInstance;
    private static Method eggIsEggMethod;
    private static Method eggClientIsEggMethod;

    private static Object hidePartyBindingInstance;
    private static Method hidePartySetShouldHideMethod;
    private static Boolean lastHiddenApplied = null;

    private PokeStonksPartyTracker() {}

    public static void syncVanillaPartyVisibility() {
        initReflection();
        if (hidePartyBindingInstance == null || hidePartySetShouldHideMethod == null) {
            return;
        }
        GtsConfig cfg = GtsConfig.get();
        cfg.ensureLayoutsInitialized();
        boolean shouldHide = cfg.partySelectorLayout.enabled;
        if (lastHiddenApplied == null || lastHiddenApplied != shouldHide) {
            try {
                hidePartySetShouldHideMethod.invoke(hidePartyBindingInstance, shouldHide);
                lastHiddenApplied = shouldHide;
            } catch (Throwable ignored) {
            }
        }
    }

    public static void resetVisibilityCache() {
        lastHiddenApplied = null;
    }

    private static PartySnapshot cachedLiveSnapshot = new PartySnapshot(List.of(), 0);
    private static long lastSnapshotAtMs = 0L;

    @SuppressWarnings("unchecked")
    public static PartySnapshot getSnapshot(boolean preview) {
        if (!preview) {
            long now = System.currentTimeMillis();
            if (now - lastSnapshotAtMs < 100L) {
                return cachedLiveSnapshot;
            }
        }
        PartySnapshot snap = computeSnapshotInternal(preview);
        if (!preview) {
            cachedLiveSnapshot = snap;
            lastSnapshotAtMs = System.currentTimeMillis();
        }
        return snap;
    }

    @SuppressWarnings("unchecked")
    private static PartySnapshot computeSnapshotInternal(boolean preview) {
        MinecraftClient client = MinecraftClient.getInstance();
        if (client == null || client.player == null || client.world == null) {
            return preview ? sampleSnapshot() : new PartySnapshot(List.of(), 0);
        }

        initReflection();
        if (cobblemonClientInstance == null || getStorageMethod == null || getPartyMethod == null || getSlotsMethod == null) {
            return preview ? sampleSnapshot() : new PartySnapshot(List.of(), 0);
        }

        try {
            Object storage = getStorageMethod.invoke(cobblemonClientInstance);
            if (storage == null) {
                return preview ? sampleSnapshot() : new PartySnapshot(List.of(), 0);
            }
            int selectedSlot = (getSelectedSlotMethod != null && getSelectedSlotMethod.invoke(storage) instanceof Number n)
                    ? n.intValue() : 0;
            Object party = getPartyMethod.invoke(storage);
            Object slotsObj = party != null ? getSlotsMethod.invoke(party) : null;
            if (!(slotsObj instanceof List<?> slots)) {
                return preview ? sampleSnapshot() : new PartySnapshot(List.of(), 0);
            }

            List<PartyMember> members = new ArrayList<>(6);
            for (int i = 0; i < slots.size(); i++) {
                Object pokemon = slots.get(i);
                if (pokemon == null) continue;

                boolean isEgg = isPokemonEgg(pokemon);
                int level = (pokemonGetLevelMethod != null && pokemonGetLevelMethod.invoke(pokemon) instanceof Number n) ? n.intValue() : 1;
                int hp = (pokemonGetCurrentHealthMethod != null && pokemonGetCurrentHealthMethod.invoke(pokemon) instanceof Number n) ? Math.max(0, n.intValue()) : 0;
                int maxHp = (pokemonGetMaxHealthMethod != null && pokemonGetMaxHealthMethod.invoke(pokemon) instanceof Number n) ? Math.max(1, n.intValue()) : 1;
                boolean fainted = (pokemonIsFaintedMethod != null && Boolean.TRUE.equals(pokemonIsFaintedMethod.invoke(pokemon))) || hp <= 0;
                boolean shiny = !isEgg && pokemonGetShinyMethod != null && Boolean.TRUE.equals(pokemonGetShinyMethod.invoke(pokemon));
                float hpRatio = Math.max(0.0f, Math.min(1.0f, hp / (float) maxHp));

                String name = "";
                if (isEgg) {
                    name = "Œuf Pokémon";
                } else {
                    if (pokemonGetDisplayNameMethod != null && pokemonGetDisplayNameMethod.invoke(pokemon, false) instanceof Text txt) {
                        name = txt.getString().trim();
                    }
                    if (name.isEmpty() && pokemonGetSpeciesMethod != null) {
                        Object sp = pokemonGetSpeciesMethod.invoke(pokemon);
                        if (sp != null && speciesGetTranslatedNameMethod != null && speciesGetTranslatedNameMethod.invoke(sp) instanceof Text txt) {
                            name = txt.getString().trim();
                        }
                    }
                    if (name.isEmpty()) name = "Pokémon";
                }

                ItemStack icon;
                if (isEgg) {
                    icon = new ItemStack(net.minecraft.item.Items.EGG);
                } else {
                    Object species = pokemonGetSpeciesMethod != null ? pokemonGetSpeciesMethod.invoke(pokemon) : null;
                    Set<String> aspects = pokemonGetAspectsMethod != null && pokemonGetAspectsMethod.invoke(pokemon) instanceof Set<?> s
                            ? new HashSet<>((Set<String>) s)
                            : new HashSet<>();
                    if (shiny) aspects.add("shiny");
                    icon = species != null ? PokeStonksPlayerTracker.resolveSpeciesIcon(species, aspects) : ItemStack.EMPTY;
                }

                boolean sentOut = false;
                if (pokemonGetStateMethod != null) {
                    Object st = pokemonGetStateMethod.invoke(pokemon);
                    if (st != null && st.getClass().getSimpleName().contains("SentOut")) {
                        sentOut = true;
                    }
                }

                String genderSym = "";
                int genderCol = 0xFFFFFFFF;
                if (!isEgg && pokemonGetGenderMethod != null) {
                    Object g = pokemonGetGenderMethod.invoke(pokemon);
                    if (g != null) {
                        String gs = g.toString().toUpperCase(Locale.ROOT);
                        if ("MALE".equals(gs)) {
                            genderSym = "♂";
                            genderCol = 0xFF60A5FA;
                        } else if ("FEMALE".equals(gs)) {
                            genderSym = "♀";
                            genderCol = 0xFFF472B6;
                        }
                    }
                }

                String statusTag = "";
                int statusCol = 0xFFFFFFFF;
                if (!isEgg && pokemonGetStatusMethod != null) {
                    Object stCont = pokemonGetStatusMethod.invoke(pokemon);
                    if (stCont != null) {
                        String s = stCont.toString().toLowerCase(Locale.ROOT);
                        if (s.contains("burn")) { statusTag = "BRN"; statusCol = 0xFFFB923C; }
                        else if (s.contains("para")) { statusTag = "PAR"; statusCol = 0xFFFACC15; }
                        else if (s.contains("poison")) { statusTag = "PSN"; statusCol = 0xFFC084FC; }
                        else if (s.contains("sleep")) { statusTag = "SLP"; statusCol = 0xFF94A3B8; }
                        else if (s.contains("frozen") || s.contains("freeze")) { statusTag = "FRZ"; statusCol = 0xFF38BDF8; }
                    }
                }

                members.add(new PartyMember(
                        i, name, level, hp, maxHp, hpRatio, fainted, shiny, sentOut,
                        genderSym, genderCol, statusTag, statusCol, icon
                ));
            }

            if (members.isEmpty() && preview) {
                return sampleSnapshot();
            }
            return new PartySnapshot(members, selectedSlot);
        } catch (Throwable ignored) {
            return preview ? sampleSnapshot() : new PartySnapshot(List.of(), 0);
        }
    }

    private static PartySnapshot sampleSnapshot() {
        return new PartySnapshot(List.of(
                new PartyMember(0, "Dracaufeu", 78, 240, 240, 1.0f, false, true, true, "♂", 0xFF60A5FA, "", 0,
                        PokeStonksPlayerTracker.resolveSpeciesIcon("charizard")),
                new PartyMember(1, "Lucario", 65, 145, 195, 0.74f, false, false, false, "♂", 0xFF60A5FA, "", 0,
                        PokeStonksPlayerTracker.resolveSpeciesIcon("lucario")),
                new PartyMember(2, "Gardevoir", 62, 52, 180, 0.29f, false, false, false, "♀", 0xFFF472B6, "PAR", 0xFFFACC15,
                        PokeStonksPlayerTracker.resolveSpeciesIcon("gardevoir")),
                new PartyMember(3, "Évoli", 25, 0, 72, 0.0f, true, false, false, "♀", 0xFFF472B6, "", 0,
                        PokeStonksPlayerTracker.resolveSpeciesIcon("eevee"))
        ), 0);
    }

    private static boolean isPokemonEgg(Object pokemon) {
        try {
            if (eggClientIsEggMethod != null && Boolean.TRUE.equals(eggClientIsEggMethod.invoke(null, pokemon))) {
                return true;
            }
            if (eggInstance != null && eggIsEggMethod != null && Boolean.TRUE.equals(eggIsEggMethod.invoke(eggInstance, pokemon))) {
                return true;
            }
        } catch (Throwable ignored) {
        }
        return false;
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
            getSelectedSlotMethod = csmClass.getMethod("getSelectedSlot");

            Class<?> cpClass = Class.forName("com.cobblemon.mod.common.client.storage.ClientParty");
            getSlotsMethod = cpClass.getMethod("getSlots");

            Class<?> pokemonClass = Class.forName("com.cobblemon.mod.common.pokemon.Pokemon");
            pokemonGetSpeciesMethod = pokemonClass.getMethod("getSpecies");
            pokemonGetAspectsMethod = pokemonClass.getMethod("getAspects");
            pokemonGetLevelMethod = pokemonClass.getMethod("getLevel");
            pokemonGetCurrentHealthMethod = pokemonClass.getMethod("getCurrentHealth");
            pokemonGetMaxHealthMethod = pokemonClass.getMethod("getMaxHealth");
            pokemonIsFaintedMethod = pokemonClass.getMethod("isFainted");
            pokemonGetShinyMethod = pokemonClass.getMethod("getShiny");
            pokemonGetGenderMethod = pokemonClass.getMethod("getGender");
            pokemonGetStatusMethod = pokemonClass.getMethod("getStatus");
            pokemonGetStateMethod = pokemonClass.getMethod("getState");
            pokemonGetDisplayNameMethod = pokemonClass.getMethod("getDisplayName", boolean.class);

            Class<?> speciesClass = Class.forName("com.cobblemon.mod.common.pokemon.Species");
            speciesGetTranslatedNameMethod = speciesClass.getMethod("getTranslatedName");

            try {
                Class<?> hideClass = Class.forName("com.cobblemon.mod.common.client.keybind.keybinds.HidePartyBinding");
                hidePartyBindingInstance = hideClass.getField("INSTANCE").get(null);
                hidePartySetShouldHideMethod = hideClass.getMethod("setShouldHide", boolean.class);
            } catch (Throwable ignored) {
            }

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
