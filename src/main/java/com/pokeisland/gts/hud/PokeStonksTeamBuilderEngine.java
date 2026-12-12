package com.pokeisland.gts.hud;

import net.minecraft.item.ItemStack;

import java.lang.reflect.Method;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Moteur stratégique local 100% gratuit ("Team Builder IA PokéStonks").
 * Analyse les Pokémon du joueur (Équipe + PC Cobblemon) ou un pool méta complet
 * pour générer l'équipe de 6 optimale (rôles, couverture des 18 types, Nature, EVs, Objet, Moveset).
 */
public final class PokeStonksTeamBuilderEngine {

    public enum TeamMode {
        BALANCED("Équilibrée / PvP", "Couverture maximale, équilibre Sweeper/Tank et aucune faiblesse critique."),
        RAIDS_T4("Raids T4 (Ecto/Alak/Macko)", "Optimisée pour contrer Ectoplasma, Alakazam et Mackogneur T4."),
        BOSS_ADV("Boss & Aventure", "Gros stats offensives, sustain et polyvalence multi-types."),
        MONOTYPE("Autour d'un Pokémon", "Construit la meilleure synergie autour du Pokémon sélectionné.");

        public final String label;
        public final String description;

        TeamMode(String label, String description) {
            this.label = label;
            this.description = description;
        }
    }

    public static final String[] TYPES = {
            "normal", "fire", "water", "electric", "grass", "ice",
            "fighting", "poison", "ground", "flying", "psychic", "bug",
            "rock", "ghost", "dragon", "dark", "steel", "fairy"
    };

    private static final Map<String, String> TYPE_FR = Map.ofEntries(
            Map.entry("normal", "Normal"),
            Map.entry("fire", "Feu"),
            Map.entry("water", "Eau"),
            Map.entry("electric", "Électrik"),
            Map.entry("grass", "Plante"),
            Map.entry("ice", "Glace"),
            Map.entry("fighting", "Combat"),
            Map.entry("poison", "Poison"),
            Map.entry("ground", "Sol"),
            Map.entry("flying", "Vol"),
            Map.entry("psychic", "Psy"),
            Map.entry("bug", "Insecte"),
            Map.entry("rock", "Roche"),
            Map.entry("ghost", "Spectre"),
            Map.entry("dragon", "Dragon"),
            Map.entry("dark", "Ténèbres"),
            Map.entry("steel", "Acier"),
            Map.entry("fairy", "Fée")
    );

    private static final Map<String, Integer> TYPE_COLOR = Map.ofEntries(
            Map.entry("normal", 0xFFA8A878),
            Map.entry("fire", 0xFFF08030),
            Map.entry("water", 0xFF6890F0),
            Map.entry("electric", 0xFFF8D030),
            Map.entry("grass", 0xFF78C850),
            Map.entry("ice", 0xFF98D8D8),
            Map.entry("fighting", 0xFFC03028),
            Map.entry("poison", 0xFFA040A0),
            Map.entry("ground", 0xFFE0C068),
            Map.entry("flying", 0xFFA890F0),
            Map.entry("psychic", 0xFFF85888),
            Map.entry("bug", 0xFFA8B820),
            Map.entry("rock", 0xFFB8A038),
            Map.entry("ghost", 0xFF705898),
            Map.entry("dragon", 0xFF7038F8),
            Map.entry("dark", 0xFF705848),
            Map.entry("steel", 0xFFB8B8D0),
            Map.entry("fairy", 0xFFEE99AC)
    );

    // Matrice offensive [attaquant][défenseur] : 2.0, 0.5, 0.0 (1.0 par défaut)
    private static final Map<String, Map<String, Double>> CHART = buildTypeChart();

    public record CandidateMon(
            String speciesId,
            String displayName,
            String type1,
            String type2,
            int level,
            int ivPercent,
            boolean shiny,
            boolean legendary,
            boolean fromPlayer,
            String sourceLabel,
            int hp,
            int atk,
            int def,
            int spa,
            int spd,
            int spe,
            String ability,
            ItemStack icon
    ) {
        public int bst() {
            return hp + atk + def + spa + spd + spe;
        }
    }

    public record RecommendedSlot(
            CandidateMon mon,
            String role,
            String nature,
            String evSpread,
            String heldItem,
            String ability,
            List<String> moves,
            String reason
    ) {}

    public record TypeBalanceEntry(
            String typeKey,
            String typeFr,
            int color,
            int weakCount,
            int resistCount,
            int immuneCount
    ) {}

    public record TeamBuildResult(
            List<RecommendedSlot> slots,
            int synergyScore,
            List<TypeBalanceEntry> typeBalance,
            List<String> insights
    ) {}

    private record MetaTemplate(
            String speciesId, String name, String t1, String t2,
            int hp, int atk, int def, int spa, int spd, int spe,
            String ability, String nature, String evs, String item,
            List<String> moves
    ) {}

    private static final List<MetaTemplate> META_POOL = List.of(
            new MetaTemplate("garchomp", "Carchacrok", "dragon", "ground", 108, 130, 95, 80, 85, 102,
                    "Peau Dure", "Jovial (+Vit -SpA)", "252 Atk / 252 Vit / 4 PV", "Ceinture Force / Casque Brut",
                    List.of("Séisme", "Colère / Dracogriffe", "Danse Lames", "Tête de Fer / Éboulement")),
            new MetaTemplate("gengar", "Ectoplasma", "ghost", "poison", 60, 65, 60, 130, 75, 110,
                    "Corps Maudit", "Timide (+Vit -Atk)", "252 SpA / 252 Vit / 4 PV", "Orbe Vie / Ceinture Force",
                    List.of("Ball'Ombre", "Cradovague", "Exploforce", "Machination / Tonnerre")),
            new MetaTemplate("greninja", "Amphinobi", "water", "dark", 72, 95, 67, 103, 71, 122,
                    "Protéen / Synergie", "Timide (+Vit -Atk)", "252 SpA / 252 Vit / 4 PV", "Orbe Vie / Lunettes Choix",
                    List.of("Hydrocanon / Surf", "Vibrobscur", "Laser Glace", "Demi-Tour / Extrasenseur")),
            new MetaTemplate("charizard", "Dracaufeu", "fire", "flying", 78, 84, 78, 109, 85, 100,
                    "Force Soleil", "Timide (+Vit -Atk)", "252 SpA / 252 Vit / 4 PV", "Grosses Bottes / Orbe Vie",
                    List.of("Lance-Flammes", "Lame d'Air", "Lance-Soleil", "Atterrissage / Dracochoc")),
            new MetaTemplate("tyranitar", "Tyranocif", "rock", "dark", 100, 134, 110, 95, 100, 61,
                    "Sable Volant", "Rigide (+Atk -SpA)", "252 PV / 252 Atk / 4 DefSp", "Veste de Combat / Restes",
                    List.of("Mâchouille", "Lame de Roc", "Séisme", "Poing Glace / Danse Draco")),
            new MetaTemplate("metagross", "Métalosse", "steel", "psychic", 80, 135, 130, 95, 90, 70,
                    "Corps Sain", "Rigide (+Atk -SpA)", "252 PV / 252 Atk / 4 Vit", "Veste de Combat / Bandeau Choix",
                    List.of("Poing Météor", "Psykoud'Boul", "Séisme", "Pisto-Poing")),
            new MetaTemplate("gardevoir", "Gardevoir", "psychic", "fairy", 68, 65, 65, 125, 115, 80,
                    "Calque", "Timide (+Vit -Atk)", "252 SpA / 252 Vit / 4 PV", "Mouchoir Choix / Lunettes Choix",
                    List.of("Pouvoir Lunaire", "Psyko", "Feu Ensorcelé", "Ball'Ombre / Plénitude")),
            new MetaTemplate("dragonite", "Dracolosse", "dragon", "flying", 91, 134, 95, 100, 100, 80,
                    "Multiécaille", "Jovial (+Vit -SpA)", "252 Atk / 252 Vit / 4 PV", "Grosses Bottes / Restes",
                    List.of("Danse Draco", "Vitesse Extrême", "Colère / Dracogriffe", "Séisme / Atterrissage")),
            new MetaTemplate("scizor", "Cizayox", "bug", "steel", 70, 130, 100, 55, 80, 65,
                    "Technicien", "Rigide (+Atk -SpA)", "252 PV / 252 Atk / 4 Def", "Bandeau Choix / Restes",
                    List.of("Pisto-Poing", "Demi-Tour", "Danse Lames", "Sabotage / Close Combat")),
            new MetaTemplate("corviknight", "Corvaillus", "flying", "steel", 98, 87, 105, 53, 85, 67,
                    "Armure Miroir", "Malin (+Def -SpA)", "252 PV / 252 Def / 4 DefSp", "Restes / Casque Brut",
                    List.of("Rapace", "Big Splash", "Atterrissage", "Demi-Tour / Anti-Brume")),
            new MetaTemplate("dragapult", "Lanssorien", "dragon", "ghost", 88, 120, 75, 100, 75, 142,
                    "Infiltration", "Timide (+Vit -Atk)", "252 SpA / 252 Vit / 4 PV", "Lunettes Choix / Orbe Vie",
                    List.of("Ball'Ombre", "Draco-Météore", "Lance-Flammes", "Demi-Tour")),
            new MetaTemplate("gholdengo", "Gromago", "steel", "ghost", 87, 60, 95, 133, 91, 84,
                    "Corps en Or", "Timide (+Vit -Atk)", "252 SpA / 252 Vit / 4 PV", "Mouchoir Choix / Restes",
                    List.of("Ruée d'Or", "Ball'Ombre", "Machination", "Soin / Exploforce")),
            new MetaTemplate("kingambit", "Scalpereur", "dark", "steel", 100, 135, 120, 60, 85, 50,
                    "Général Suprême", "Rigide (+Atk -SpA)", "252 PV / 252 Atk / 4 DefSp", "Restes / Lunettes Noires",
                    List.of("Coup Bas", "Génusection", "Tête de Fer", "Danse Lames")),
            new MetaTemplate("annihilape", "Courrousinge", "fighting", "ghost", 110, 115, 80, 50, 90, 90,
                    "Acharné", "Prudent (+DefSp -SpA)", "252 PV / 252 DefSp / 4 Vit", "Restes",
                    List.of("Poing de Colère", "Vampi-Poing", "Gonflette", "Provoc")),
            new MetaTemplate("mimikyu", "Mimiqui", "ghost", "fairy", 55, 90, 80, 50, 105, 96,
                    "Fantômasque", "Jovial (+Vit -SpA)", "252 Atk / 252 Vit / 4 PV", "Orbe Vie",
                    List.of("Danse Lames", "Câlinerie", "Griffe Ombre", "Ombre Portée")),
            new MetaTemplate("hydreigon", "Trioxhydre", "dark", "dragon", 92, 105, 90, 125, 90, 98,
                    "Lévitation", "Timide (+Vit -Atk)", "252 SpA / 252 Vit / 4 PV", "Orbe Vie / Restes",
                    List.of("Vibrobscur", "Draco-Météore", "Luminocanon", "Machination / Atterrissage")),
            new MetaTemplate("volcarona", "Pyrax", "bug", "fire", 85, 60, 65, 135, 105, 100,
                    "Corps Ardent", "Timide (+Vit -Atk)", "252 SpA / 252 Vit / 4 PV", "Grosses Bottes / Restes",
                    List.of("Papillodanse", "Danse du Feu", "Bourdon", "Giga-Sangsue / Atterrissage")),
            new MetaTemplate("azumarill", "Azumarill", "water", "fairy", 100, 50, 80, 60, 80, 50,
                    "Coloforce", "Rigide (+Atk -SpA)", "252 PV / 252 Atk / 4 DefSp", "Baie Sitrus / Veste de Combat",
                    List.of("Cognobidon", "Aqua-Jet", "Câlinerie", "Liquidation")),
            new MetaTemplate("ceruledge", "Malvalame", "fire", "ghost", 75, 125, 80, 60, 100, 85,
                    "Torche", "Jovial (+Vit -SpA)", "252 Atk / 252 Vit / 4 PV", "Ceinture Force / Orbe Vie",
                    List.of("Lame en Peine", "Danse Lames", "Ombre Portée", "Close Combat")),
            new MetaTemplate("meowscarada", "Miascarade", "grass", "dark", 76, 110, 70, 81, 70, 123,
                    "Protéen", "Jovial (+Vit -SpA)", "252 Atk / 252 Vit / 4 PV", "Bandeau Choix / Ceinture Force",
                    List.of("Magie Florale", "Sabotage", "Demi-Tour", "Câlinerie")),
            new MetaTemplate("skeledirge", "Flâmigator", "fire", "ghost", 104, 75, 100, 110, 75, 66,
                    "Inconscient", "Assuré (+Def -Atk)", "252 PV / 252 Def / 4 DefSp", "Grosses Bottes / Restes",
                    List.of("Chant Flamboyant", "Ball'Ombre", "Paresse", "Feu Follet")),
            new MetaTemplate("lucario", "Lucario", "fighting", "steel", 70, 110, 70, 115, 70, 90,
                    "Attention", "Jovial (+Vit -SpA)", "252 Atk / 252 Vit / 4 PV", "Orbe Vie / Ceinture Force",
                    List.of("Danse Lames", "Close Combat", "Vitesse Extrême", "Poing Météor")),
            new MetaTemplate("gyarados", "Léviator", "water", "flying", 95, 125, 79, 60, 100, 81,
                    "Intimidation / Impudence", "Jovial (+Vit -SpA)", "252 Atk / 252 Vit / 4 PV", "Restes / Grosses Bottes",
                    List.of("Danse Draco", "Cascade", "Mâchouille", "Crocs Givre / Séisme")),
            new MetaTemplate("togekiss", "Togekiss", "fairy", "flying", 85, 50, 95, 120, 115, 80,
                    "Sérénité", "Timide (+Vit -Atk)", "252 SpA / 252 Vit / 4 PV", "Restes / Mouchoir Choix",
                    List.of("Lame d'Air", "Éclat Magique", "Machination / Cage-Éclair", "Atterrissage")),
            new MetaTemplate("excadrill", "Minotaupe", "ground", "steel", 110, 135, 60, 50, 65, 88,
                    "Baigne Sable / Brise Moule", "Jovial (+Vit -SpA)", "252 Atk / 252 Vit / 4 PV", "Ceinture Force / Restes",
                    List.of("Séisme", "Tête de Fer", "Tour Rapide", "Danse Lames")),
            new MetaTemplate("ferrothorn", "Noacier", "grass", "steel", 74, 94, 131, 54, 116, 20,
                    "Épine de Fer", "Relax (+Def -Vit)", "252 PV / 252 Def / 4 DefSp", "Restes / Casque Brut",
                    List.of("Vampigraine", "Gyroballe", "Mégafouet", "Piège de Roc")),
            new MetaTemplate("blissey", "Leuphorie", "normal", "", 255, 10, 10, 75, 135, 55,
                    "Médic Nature", "Calme (+DefSp -Atk)", "252 PV / 252 Def / 4 DefSp", "Restes / Grosses Bottes",
                    List.of("E-Coque", "Frappe Atlas", "Cage-Éclair / Toxik", "Glas de Soin")),
            new MetaTemplate("mewtwo", "Mewtwo", "psychic", "", 106, 110, 90, 154, 90, 130,
                    "Pression", "Timide (+Vit -Atk)", "252 SpA / 252 Vit / 4 PV", "Orbe Vie",
                    List.of("Frappe Psy", "Aurasphère", "Laser Glace", "Plénitude")),
            new MetaTemplate("rayquaza", "Rayquaza", "dragon", "flying", 105, 150, 90, 150, 90, 95,
                    "Air Lock", "Jovial (+Vit -SpA)", "252 Atk / 252 Vit / 4 PV", "Orbe Vie / Bandeau Choix",
                    List.of("Draco-Ascension", "Danse Draco", "Vitesse Extrême", "Séisme")),
            new MetaTemplate("xerneas", "Xerneas", "fairy", "", 126, 131, 95, 131, 98, 99,
                    "Aura Féérique", "Timide (+Vit -Atk)", "252 SpA / 252 Vit / 4 PV", "Herbe Pouvoir",
                    List.of("Géo-Contrôle", "Pouvoir Lunaire", "Tonnerre", "Exploforce"))
    );

    private static final Map<String, MetaTemplate> META_BY_SPECIES = buildMetaIndex();

    private static Map<String, MetaTemplate> buildMetaIndex() {
        Map<String, MetaTemplate> map = new HashMap<>();
        for (MetaTemplate t : META_POOL) {
            map.put(normalize(t.speciesId()), t);
            map.put(normalize(t.name()), t);
        }
        return map;
    }

    // Réflexion Cobblemon
    private static boolean reflInit = false;
    private static Object cobblemonStorage;
    private static Method getPartyM;
    private static Method getPcM;
    private static Method partyGetM;
    private static Method pcGetBoxesM;
    private static Method boxGetSlotsM;
    private static Method pokemonGetSpeciesM;
    private static Method pokemonGetLevelM;
    private static Method pokemonGetShinyM;
    private static Method pokemonGetIvsM;
    private static Method pokemonIsLegendM;
    private static Method pokemonGetAbilityM;
    private static Method pokemonGetDisplayNameM;
    private static Method speciesGetNameM;
    private static Method speciesGetTranslatedNameM;
    private static Method speciesGetPrimaryTypeM;
    private static Method speciesGetSecondaryTypeM;
    private static Method speciesGetBaseStatsM;
    private static Method typeGetNameM;
    private static Method abilityGetNameM;
    private static Method ivsIteratorM;
    private static Method pokemonItemFromM;

    private PokeStonksTeamBuilderEngine() {}

    public static String getTypeFr(String type) {
        if (type == null || type.isEmpty()) return "";
        return TYPE_FR.getOrDefault(type.toLowerCase(Locale.ROOT), type);
    }

    public static int getTypeColor(String type) {
        if (type == null || type.isEmpty()) return 0xFF8899AA;
        return TYPE_COLOR.getOrDefault(type.toLowerCase(Locale.ROOT), 0xFF8899AA);
    }

    /**
     * Collecte tous les Pokémon disponibles du joueur (Équipe + PC Cobblemon).
     */
    @SuppressWarnings("unchecked")
    public static List<CandidateMon> collectPlayerMons(Object explicitPc, Object explicitParty) {
        initReflection();
        List<CandidateMon> out = new ArrayList<>();
        try {
            Object partyObj = explicitParty;
            Object pcObj = explicitPc;
            if (cobblemonStorage != null) {
                if (partyObj == null && getPartyM != null) partyObj = getPartyM.invoke(cobblemonStorage);
                if (pcObj == null && getPcM != null) pcObj = getPcM.invoke(cobblemonStorage);
            }
            if (partyObj != null && partyGetM != null) {
                for (int i = 0; i < 6; i++) {
                    Object mon = partyGetM.invoke(partyObj, i);
                    CandidateMon cm = convertCobblemon(mon, "Équipe #" + (i + 1));
                    if (cm != null) out.add(cm);
                }
            }
            if (pcObj != null && pcGetBoxesM != null && boxGetSlotsM != null) {
                List<?> boxes = (List<?>) pcGetBoxesM.invoke(pcObj);
                if (boxes != null) {
                    for (int b = 0; b < boxes.size(); b++) {
                        Object box = boxes.get(b);
                        if (box == null) continue;
                        List<?> slots = (List<?>) boxGetSlotsM.invoke(box);
                        if (slots == null) continue;
                        for (int s = 0; s < slots.size(); s++) {
                            Object mon = slots.get(s);
                            CandidateMon cm = convertCobblemon(mon, "Boîte " + (b + 1));
                            if (cm != null) out.add(cm);
                        }
                    }
                }
            }
        } catch (Throwable ignored) {
        }
        return out;
    }

    public static List<CandidateMon> getMetaPoolCandidates() {
        List<CandidateMon> out = new ArrayList<>(META_POOL.size());
        for (MetaTemplate t : META_POOL) {
            ItemStack icon = PokeStonksPlayerTracker.resolveSpeciesIcon(t.speciesId());
            out.add(new CandidateMon(
                    t.speciesId(), t.name(), t.t1(), t.t2(),
                    100, 100, false,
                    t.speciesId().equals("mewtwo") || t.speciesId().equals("rayquaza") || t.speciesId().equals("xerneas"),
                    false, "Méta IA",
                    t.hp(), t.atk(), t.def(), t.spa(), t.spd(), t.spe(),
                    t.ability(), icon
            ));
        }
        return out;
    }

    /**
     * Génère l'équipe optimale de 6 Pokémon selon le mode et l'éventuel Pokémon pilier.
     */
    public static TeamBuildResult buildOptimalTeam(List<CandidateMon> pool, TeamMode mode, CandidateMon anchor) {
        if (pool == null || pool.isEmpty()) {
            pool = getMetaPoolCandidates();
        }

        List<CandidateMon> workingPool = new ArrayList<>(pool);
        List<CandidateMon> chosen = new ArrayList<>(6);

        if (anchor != null) {
            chosen.add(anchor);
        }

        while (chosen.size() < 6 && chosen.size() < workingPool.size()) {
            CandidateMon best = null;
            double bestScore = -1e9;
            for (CandidateMon cand : workingPool) {
                if (alreadyPickedSpecies(chosen, cand)) continue;
                double sc = scoreCandidateForTeam(cand, chosen, mode, anchor);
                if (sc > bestScore) {
                    bestScore = sc;
                    best = cand;
                }
            }
            if (best == null) break;
            chosen.add(best);
        }

        List<RecommendedSlot> slots = new ArrayList<>(chosen.size());
        for (CandidateMon mon : chosen) {
            slots.add(buildConfigForMon(mon, mode));
        }

        List<TypeBalanceEntry> balance = computeTypeBalance(chosen);
        int synergy = computeSynergyScore(chosen, balance, mode);
        List<String> insights = buildInsights(chosen, balance, mode, synergy);
        return new TeamBuildResult(slots, synergy, balance, insights);
    }

    private static boolean alreadyPickedSpecies(List<CandidateMon> chosen, CandidateMon cand) {
        String key = normalize(cand.speciesId());
        for (CandidateMon c : chosen) {
            if (normalize(c.speciesId()).equals(key)) return true;
        }
        return false;
    }

    private static double scoreCandidateForTeam(CandidateMon cand, List<CandidateMon> current, TeamMode mode, CandidateMon anchor) {
        double score = 0.0;

        // Puissance brute + IV + niveau
        score += cand.bst() * 0.12;
        score += cand.ivPercent() * 0.45;
        if (cand.fromPlayer()) {
            score += cand.level() * 0.15;
        }

        // Bonus selon mode
        if (mode == TeamMode.RAIDS_T4) {
            // Contres Ectoplasma (Spectre/Poison), Alakazam (Psy), Mackogneur (Combat)
            if (hasType(cand, "dark") || hasType(cand, "ghost") || hasType(cand, "ground")) score += 26;
            if (hasType(cand, "fairy") || hasType(cand, "flying") || hasType(cand, "psychic")) score += 24;
            if (hasType(cand, "steel")) score += 16;
            score += (cand.hp() + Math.max(cand.atk(), cand.spa())) * 0.08;
        } else if (mode == TeamMode.BOSS_ADV) {
            score += Math.max(cand.atk(), cand.spa()) * 0.18 + cand.spe() * 0.10;
        } else if (mode == TeamMode.MONOTYPE && anchor != null) {
            if (hasType(cand, anchor.type1()) || (!anchor.type2().isEmpty() && hasType(cand, anchor.type2()))) {
                score += 40;
            }
        }

        // Synergie avec l'équipe actuelle : diversité des types + couverture des faiblesses
        for (CandidateMon existing : current) {
            if (existing.type1().equals(cand.type1())) score -= 18;
            if (!cand.type2().isEmpty() && (existing.type1().equals(cand.type2()) || existing.type2().equals(cand.type2()))) {
                score -= 14;
            }
        }

        // Vérifie si ce candidat couvre des faiblesses existantes ou empire une triple faiblesse
        for (String atkType : TYPES) {
            int weakBefore = 0;
            for (CandidateMon ex : current) {
                if (getDefenseMultiplier(atkType, ex.type1(), ex.type2()) >= 2.0) weakBefore++;
            }
            double candMult = getDefenseMultiplier(atkType, cand.type1(), cand.type2());
            if (candMult < 1.0 && weakBefore >= 1) {
                score += 12.0 * weakBefore; // résiste ou immunise une faiblesse d'équipe !
            }
            if (candMult >= 2.0 && weakBefore >= 2) {
                score -= 22.0; // évite les triples faiblesses
            }
        }

        // Équilibre physique / spécial
        int physCount = 0;
        int specCount = 0;
        for (CandidateMon ex : current) {
            if (ex.atk() >= ex.spa()) physCount++;
            else specCount++;
        }
        if (cand.atk() > cand.spa() && physCount < 3) score += 12;
        if (cand.spa() > cand.atk() && specCount < 3) score += 12;

        return score;
    }

    private static RecommendedSlot buildConfigForMon(CandidateMon mon, TeamMode mode) {
        MetaTemplate meta = META_BY_SPECIES.get(normalize(mon.speciesId()));
        if (meta == null) meta = META_BY_SPECIES.get(normalize(mon.displayName()));

        String role;
        String nature;
        String evs;
        String item;
        String ability = mon.ability();
        List<String> moves;

        boolean phys = mon.atk() >= mon.spa();
        boolean fast = mon.spe() >= 90;
        boolean bulky = (mon.hp() + (mon.def() + mon.spd()) / 2) >= 185;

        if (phys && fast) role = "Sweeper Physique";
        else if (!phys && fast) role = "Sweeper Spécial";
        else if (bulky && Math.max(mon.atk(), mon.spa()) >= 100) role = "Bulky Attacker";
        else if (mon.def() > mon.spd() + 15) role = "Tank Physique";
        else if (mon.spd() > mon.def() + 15) role = "Tank Spécial";
        else role = phys ? "Attaquant Physique" : "Attaquant Spécial";

        if (meta != null) {
            nature = meta.nature();
            evs = meta.evs();
            item = meta.item();
            if (ability == null || ability.isEmpty() || "Talent".equals(ability)) ability = meta.ability();
            moves = meta.moves();
        } else {
            if (phys && fast) {
                nature = "Jovial (+Vit -SpA)";
                evs = "252 Atk / 252 Vit / 4 PV";
                item = "Orbe Vie / Ceinture Force";
            } else if (!phys && fast) {
                nature = "Timide (+Vit -Atk)";
                evs = "252 SpA / 252 Vit / 4 PV";
                item = "Orbe Vie / Lunettes Choix";
            } else if (phys) {
                nature = "Rigide (+Atk -SpA)";
                evs = "252 PV / 252 Atk / 4 DefSp";
                item = "Veste de Combat / Restes";
            } else if (!phys && Math.max(mon.atk(), mon.spa()) >= 95) {
                nature = "Modeste (+SpA -Atk)";
                evs = "252 PV / 252 SpA / 4 DefSp";
                item = "Restes / Lunettes Choix";
            } else if (mon.def() >= mon.spd()) {
                nature = "Malin (+Def -SpA)";
                evs = "252 PV / 252 Def / 4 DefSp";
                item = "Casque Brut / Restes";
            } else {
                nature = "Calme (+DefSp -Atk)";
                evs = "252 PV / 252 DefSp / 4 Def";
                item = "Restes";
            }
            moves = suggestMovesByTypes(mon.type1(), mon.type2(), phys);
        }

        String reason = mode == TeamMode.RAIDS_T4
                ? "Efficace contre les Raids T4 (" + getTypeFr(mon.type1()) + (!mon.type2().isEmpty() ? "/" + getTypeFr(mon.type2()) : "") + ")"
                : (role + " · Couverture " + getTypeFr(mon.type1()) + (!mon.type2().isEmpty() ? "/" + getTypeFr(mon.type2()) : ""));

        return new RecommendedSlot(mon, role, nature, evs, item,
                (ability == null || ability.isEmpty()) ? "Standard" : ability, moves, reason);
    }

    private static List<String> suggestMovesByTypes(String t1, String t2, boolean phys) {
        List<String> out = new ArrayList<>(4);
        String m1 = bestMoveForType(t1, phys);
        if (m1 != null) out.add(m1);
        if (t2 != null && !t2.isEmpty()) {
            String m2 = bestMoveForType(t2, phys);
            if (m2 != null && !out.contains(m2)) out.add(m2);
        }
        String cov1 = phys ? "Séisme" : "Tonnerre / Laser Glace";
        String cov2 = phys ? "Danse Lames / Close Combat" : "Ball'Ombre / Plénitude";
        if (!out.contains(cov1)) out.add(cov1);
        if (!out.contains(cov2)) out.add(cov2);
        while (out.size() < 4) {
            out.add(phys ? "Sabotage" : "Soin / Abri");
        }
        return out.subList(0, 4);
    }

    private static String bestMoveForType(String t, boolean phys) {
        if (t == null || t.isEmpty()) return null;
        return switch (t.toLowerCase(Locale.ROOT)) {
            case "fire" -> phys ? "Boutefeu" : "Lance-Flammes";
            case "water" -> phys ? "Cascade / Liquidation" : "Surf / Hydrocanon";
            case "grass" -> phys ? "Mégafouet / Lame-Feuille" : "Éco-Sphère / Tempête Verte";
            case "electric" -> phys ? "Éclair Fou" : "Tonnerre / Change Éclair";
            case "ice" -> phys ? "Chute Glace" : "Laser Glace";
            case "fighting" -> phys ? "Close Combat" : "Aurasphère";
            case "poison" -> phys ? "Direct Toxik" : "Cradovague / Bombe Beurk";
            case "ground" -> phys ? "Séisme" : "Telluriforce";
            case "flying" -> phys ? "Rapace" : "Lame d'Air / Vent Violent";
            case "psychic" -> phys ? "Psykoud'Boul" : "Psyko";
            case "bug" -> phys ? "Demi-Tour / Plaie-Croix" : "Bourdon";
            case "rock" -> phys ? "Lame de Roc" : "Rayon Gemme";
            case "ghost" -> phys ? "Griffe Ombre / Esprit Frappeur" : "Ball'Ombre";
            case "dragon" -> phys ? "Dracogriffe / Colère" : "Draco-Météore";
            case "dark" -> phys ? "Sabotage / Mâchouille" : "Vibrobscur";
            case "steel" -> phys ? "Tête de Fer" : "Luminocanon";
            case "fairy" -> phys ? "Câlinerie" : "Pouvoir Lunaire";
            default -> phys ? "Plaquage / Retour" : "Mégaphone";
        };
    }

    private static List<TypeBalanceEntry> computeTypeBalance(List<CandidateMon> team) {
        List<TypeBalanceEntry> out = new ArrayList<>(TYPES.length);
        for (String atk : TYPES) {
            int weak = 0;
            int resist = 0;
            int immune = 0;
            for (CandidateMon m : team) {
                double mult = getDefenseMultiplier(atk, m.type1(), m.type2());
                if (mult == 0.0) immune++;
                else if (mult < 1.0) resist++;
                else if (mult >= 2.0) weak++;
            }
            out.add(new TypeBalanceEntry(atk, getTypeFr(atk), getTypeColor(atk), weak, resist, immune));
        }
        return out;
    }

    private static int computeSynergyScore(List<CandidateMon> team, List<TypeBalanceEntry> balance, TeamMode mode) {
        if (team.isEmpty()) return 0;
        double score = 68.0;
        int phys = 0, spec = 0;
        for (CandidateMon m : team) {
            if (m.atk() >= m.spa()) phys++;
            else spec++;
            score += Math.min(4.0, (m.bst() - 420) / 60.0);
        }
        if (phys >= 2 && spec >= 2) score += 8;
        for (TypeBalanceEntry e : balance) {
            if (e.weakCount() >= 3 && e.resistCount() + e.immuneCount() == 0) score -= 9;
            else if (e.weakCount() >= 3) score -= 4;
            if (e.weakCount() > 0 && (e.resistCount() + e.immuneCount()) > 0) score += 0.6;
        }
        return (int) Math.max(25, Math.min(99, Math.round(score)));
    }

    private static List<String> buildInsights(List<CandidateMon> team, List<TypeBalanceEntry> balance, TeamMode mode, int synergy) {
        List<String> out = new ArrayList<>();
        int phys = 0, spec = 0;
        for (CandidateMon m : team) {
            if (m.atk() >= m.spa()) phys++;
            else spec++;
        }
        out.add("Équilibre : " + phys + " Physique(s) · " + spec + " Spécial(aux) · Synergie " + synergy + "/100");
        List<String> alerts = new ArrayList<>();
        for (TypeBalanceEntry e : balance) {
            if (e.weakCount() >= 3 && e.resistCount() + e.immuneCount() == 0) {
                alerts.add(e.typeFr() + " (" + e.weakCount() + "x)");
            }
        }
        if (alerts.isEmpty()) {
            out.add("✓ Excellente couverture : aucune faiblesse critique non couverte.");
        } else {
            out.add("⚠ Faiblesses exposées : " + String.join(", ", alerts));
        }
        if (mode == TeamMode.RAIDS_T4) {
            out.add("★ Prête pour Raids T4 Ectoplasma / Alakazam / Mackogneur.");
        }
        return out;
    }

    private static boolean hasType(CandidateMon m, String t) {
        return t != null && (t.equalsIgnoreCase(m.type1()) || t.equalsIgnoreCase(m.type2()));
    }

    public static double getDefenseMultiplier(String atkType, String def1, String def2) {
        double m1 = getSingleMult(atkType, def1);
        double m2 = (def2 == null || def2.isEmpty()) ? 1.0 : getSingleMult(atkType, def2);
        return m1 * m2;
    }

    private static double getSingleMult(String atk, String def) {
        if (atk == null || def == null || def.isEmpty()) return 1.0;
        Map<String, Double> row = CHART.get(atk.toLowerCase(Locale.ROOT));
        if (row == null) return 1.0;
        return row.getOrDefault(def.toLowerCase(Locale.ROOT), 1.0);
    }

    // =========================================================================
    // Conversion Cobblemon via réflexion (zéro dépendance dure)
    // =========================================================================

    @SuppressWarnings("unchecked")
    private static CandidateMon convertCobblemon(Object mon, String sourceLabel) {
        if (mon == null) return null;
        try {
            Object sp = pokemonGetSpeciesM.invoke(mon);
            if (sp == null) return null;

            String spName = String.valueOf(speciesGetNameM.invoke(sp));
            String disp = spName;
            if (speciesGetTranslatedNameM != null) {
                Object tr = speciesGetTranslatedNameM.invoke(sp);
                if (tr != null) {
                    String s = tr.toString();
                    if (s.startsWith("literal{") && s.endsWith("}")) s = s.substring(8, s.length() - 1);
                    if (!s.isBlank()) disp = s;
                }
            } else if (pokemonGetDisplayNameM != null) {
                Object d = pokemonGetDisplayNameM.invoke(mon);
                if (d != null) disp = d.toString();
            }

            String t1 = extractTypeName(speciesGetPrimaryTypeM != null ? speciesGetPrimaryTypeM.invoke(sp) : null);
            String t2 = extractTypeName(speciesGetSecondaryTypeM != null ? speciesGetSecondaryTypeM.invoke(sp) : null);
            if (t2.equals(t1)) t2 = "";

            int lvl = pokemonGetLevelM != null ? ((Number) pokemonGetLevelM.invoke(mon)).intValue() : 50;
            boolean shiny = pokemonGetShinyM != null && Boolean.TRUE.equals(pokemonGetShinyM.invoke(mon));
            boolean legend = pokemonIsLegendM != null && Boolean.TRUE.equals(pokemonIsLegendM.invoke(mon));

            int ivSum = 0;
            int ivCount = 0;
            if (pokemonGetIvsM != null && ivsIteratorM != null) {
                Object ivs = pokemonGetIvsM.invoke(mon);
                if (ivs != null) {
                    var it = (java.util.Iterator<?>) ivsIteratorM.invoke(ivs);
                    while (it.hasNext()) {
                        Object entry = it.next();
                        if (entry instanceof Map.Entry<?, ?> me && me.getValue() instanceof Number n) {
                            ivSum += n.intValue();
                            ivCount++;
                        }
                    }
                }
            }
            int ivPct = ivCount > 0 ? Math.round((ivSum * 100.0f) / 186.0f) : 50;

            int hp = 80, atk = 80, def = 80, spa = 80, spd = 80, spe = 80;
            if (speciesGetBaseStatsM != null) {
                Object bsObj = speciesGetBaseStatsM.invoke(sp);
                if (bsObj instanceof Map<?, ?> bsMap) {
                    for (Map.Entry<?, ?> e : bsMap.entrySet()) {
                        String k = String.valueOf(e.getKey()).toLowerCase(Locale.ROOT);
                        int v = (e.getValue() instanceof Number n) ? n.intValue() : 80;
                        if (k.contains("hp")) hp = v;
                        else if (k.contains("special_attack") || k.contains("spa")) spa = v;
                        else if (k.contains("special_defence") || k.contains("special_defense") || k.contains("spd")) spd = v;
                        else if (k.contains("attack") || k.contains("atk")) atk = v;
                        else if (k.contains("defence") || k.contains("defense") || k.contains("def")) def = v;
                        else if (k.contains("speed") || k.contains("spe")) spe = v;
                    }
                }
            }

            String ability = "";
            if (pokemonGetAbilityM != null) {
                Object ab = pokemonGetAbilityM.invoke(mon);
                if (ab != null && abilityGetNameM != null) {
                    ability = String.valueOf(abilityGetNameM.invoke(ab));
                }
            }

            ItemStack icon = ItemStack.EMPTY;
            if (pokemonItemFromM != null) {
                Object st = pokemonItemFromM.invoke(null, mon, 1);
                if (st instanceof ItemStack is) icon = is;
            }
            if (icon.isEmpty()) {
                icon = PokeStonksPlayerTracker.resolveSpeciesIcon(spName);
            }

            return new CandidateMon(spName, disp, t1, t2, lvl, ivPct, shiny, legend, true, sourceLabel,
                    hp, atk, def, spa, spd, spe, ability, icon);
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static String extractTypeName(Object typeObj) {
        if (typeObj == null) return "";
        try {
            String raw = typeGetNameM != null ? String.valueOf(typeGetNameM.invoke(typeObj)) : typeObj.toString();
            return raw.toLowerCase(Locale.ROOT).replace("cobblemon:", "").trim();
        } catch (Throwable ignored) {
            return "";
        }
    }

    private static String normalize(String s) {
        if (s == null) return "";
        return Normalizer.normalize(s, Normalizer.Form.NFD)
                .replaceAll("\\p{M}+", "")
                .toLowerCase(Locale.ROOT)
                .replaceAll("[^a-z0-9]", "");
    }

    private static void initReflection() {
        if (reflInit) return;
        reflInit = true;
        try {
            Class<?> cc = Class.forName("com.cobblemon.mod.common.client.CobblemonClient");
            Object inst = cc.getField("INSTANCE").get(null);
            Method getStorage = cc.getMethod("getStorage");
            cobblemonStorage = getStorage.invoke(inst);
            if (cobblemonStorage != null) {
                getPartyM = cobblemonStorage.getClass().getMethod("getParty");
                getPcM = cobblemonStorage.getClass().getMethod("getPc");
            }
            Class<?> partyCls = Class.forName("com.cobblemon.mod.common.client.storage.ClientParty");
            partyGetM = partyCls.getMethod("get", int.class);
            Class<?> pcCls = Class.forName("com.cobblemon.mod.common.client.storage.ClientPC");
            pcGetBoxesM = pcCls.getMethod("getBoxes");
            Class<?> boxCls = Class.forName("com.cobblemon.mod.common.client.storage.ClientBox");
            boxGetSlotsM = boxCls.getMethod("getSlots");

            Class<?> pokeCls = Class.forName("com.cobblemon.mod.common.pokemon.Pokemon");
            pokemonGetSpeciesM = pokeCls.getMethod("getSpecies");
            pokemonGetLevelM = pokeCls.getMethod("getLevel");
            pokemonGetShinyM = pokeCls.getMethod("getShiny");
            pokemonGetIvsM = pokeCls.getMethod("getIvs");
            pokemonIsLegendM = pokeCls.getMethod("isLegendary");
            pokemonGetAbilityM = pokeCls.getMethod("getAbility");
            pokemonGetDisplayNameM = pokeCls.getMethod("getDisplayName");

            Class<?> spCls = Class.forName("com.cobblemon.mod.common.pokemon.Species");
            speciesGetNameM = spCls.getMethod("getName");
            speciesGetTranslatedNameM = spCls.getMethod("getTranslatedName");
            speciesGetPrimaryTypeM = spCls.getMethod("getPrimaryType");
            speciesGetSecondaryTypeM = spCls.getMethod("getSecondaryType");
            speciesGetBaseStatsM = spCls.getMethod("getBaseStats");

            Class<?> typeCls = Class.forName("com.cobblemon.mod.common.api.types.ElementalType");
            typeGetNameM = typeCls.getMethod("getName");
            Class<?> abCls = Class.forName("com.cobblemon.mod.common.api.abilities.Ability");
            abilityGetNameM = abCls.getMethod("getName");
            Class<?> ivsCls = Class.forName("com.cobblemon.mod.common.pokemon.IVs");
            ivsIteratorM = ivsCls.getMethod("iterator");

            Class<?> itemCls = Class.forName("com.cobblemon.mod.common.item.PokemonItem");
            pokemonItemFromM = itemCls.getMethod("from", pokeCls, int.class);
        } catch (Throwable ignored) {
        }
    }

    private static Map<String, Map<String, Double>> buildTypeChart() {
        Map<String, Map<String, Double>> c = new LinkedHashMap<>();
        put(c, "normal", Map.of("rock", 0.5, "steel", 0.5, "ghost", 0.0));
        put(c, "fire", Map.of("grass", 2.0, "ice", 2.0, "bug", 2.0, "steel", 2.0, "fire", 0.5, "water", 0.5, "rock", 0.5, "dragon", 0.5));
        put(c, "water", Map.of("fire", 2.0, "ground", 2.0, "rock", 2.0, "water", 0.5, "grass", 0.5, "dragon", 0.5));
        put(c, "electric", Map.of("water", 2.0, "flying", 2.0, "electric", 0.5, "grass", 0.5, "dragon", 0.5, "ground", 0.0));
        put(c, "grass", Map.of("water", 2.0, "ground", 2.0, "rock", 2.0, "fire", 0.5, "grass", 0.5, "poison", 0.5, "flying", 0.5, "bug", 0.5, "dragon", 0.5, "steel", 0.5));
        put(c, "ice", Map.of("grass", 2.0, "ground", 2.0, "flying", 2.0, "dragon", 2.0, "fire", 0.5, "water", 0.5, "ice", 0.5, "steel", 0.5));
        put(c, "fighting", Map.ofEntries(
                Map.entry("normal", 2.0), Map.entry("ice", 2.0), Map.entry("rock", 2.0),
                Map.entry("dark", 2.0), Map.entry("steel", 2.0), Map.entry("poison", 0.5),
                Map.entry("flying", 0.5), Map.entry("psychic", 0.5), Map.entry("bug", 0.5),
                Map.entry("fairy", 0.5), Map.entry("ghost", 0.0)));
        put(c, "poison", Map.of("grass", 2.0, "fairy", 2.0, "poison", 0.5, "ground", 0.5, "rock", 0.5, "ghost", 0.5, "steel", 0.0));
        put(c, "ground", Map.of("fire", 2.0, "electric", 2.0, "poison", 2.0, "rock", 2.0, "steel", 2.0, "grass", 0.5, "bug", 0.5, "flying", 0.0));
        put(c, "flying", Map.of("grass", 2.0, "fighting", 2.0, "bug", 2.0, "electric", 0.5, "rock", 0.5, "steel", 0.5));
        put(c, "psychic", Map.of("fighting", 2.0, "poison", 2.0, "psychic", 0.5, "steel", 0.5, "dark", 0.0));
        put(c, "bug", Map.of("grass", 2.0, "psychic", 2.0, "dark", 2.0, "fire", 0.5, "fighting", 0.5, "poison", 0.5, "flying", 0.5, "ghost", 0.5, "steel", 0.5, "fairy", 0.5));
        put(c, "rock", Map.of("fire", 2.0, "ice", 2.0, "flying", 2.0, "bug", 2.0, "fighting", 0.5, "ground", 0.5, "steel", 0.5));
        put(c, "ghost", Map.of("psychic", 2.0, "ghost", 2.0, "dark", 0.5, "normal", 0.0));
        put(c, "dragon", Map.of("dragon", 2.0, "steel", 0.5, "fairy", 0.0));
        put(c, "dark", Map.of("psychic", 2.0, "ghost", 2.0, "fighting", 0.5, "dark", 0.5, "fairy", 0.5));
        put(c, "steel", Map.of("ice", 2.0, "rock", 2.0, "fairy", 2.0, "fire", 0.5, "water", 0.5, "electric", 0.5, "steel", 0.5));
        put(c, "fairy", Map.of("fighting", 2.0, "dragon", 2.0, "dark", 2.0, "fire", 0.5, "poison", 0.5, "steel", 0.5));
        return c;
    }

    private static void put(Map<String, Map<String, Double>> c, String atk, Map<String, Double> row) {
        c.put(atk, row);
    }
}
