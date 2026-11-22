package com.pokeisland.gts.data;

import java.util.Locale;
import java.util.Objects;

/**
 * Clé de normalisation immuable identifiant de manière unique un Item ou une variante de Pokémon.
 * - Objet : item_id (ex: "cobblemon:poke_ball")
 * - Pokémon : espece_shiny_talent (ex: "charizard_shiny_true_solar_power")
 */
public final class NormalizedKey {

    private final String value;
    private final boolean pokemon;

    private NormalizedKey(String value, boolean pokemon) {
        this.value = sanitize(value);
        this.pokemon = pokemon;
    }

    /**
     * Construit une clé normalisée pour un item Minecraft / Cobblemon.
     *
     * @param itemId Identifiant du registre (ex: "cobblemon:poke_ball")
     */
    public static NormalizedKey forItem(String itemId) {
        if (itemId == null || itemId.isBlank()) {
            return new NormalizedKey("minecraft:air", false);
        }
        return new NormalizedKey(itemId.trim().toLowerCase(Locale.ROOT), false);
    }

    /**
     * Construit une clé normalisée pour un Pokémon afin de séparer les variantes rares (Shiny / Talent Caché).
     * Format : espece_shiny_<true|false>_<talent> (ex: "charizard_shiny_true_solar_power").
     *
     * @param species Nom ou ID de l'espèce (ex: "charizard" ou "cobblemon:charizard")
     * @param shiny   true si le Pokémon est shiny
     * @param ability Nom ou ID du talent (ex: "solar_power" ou "Solar Power")
     */
    public static NormalizedKey forPokemon(String species, boolean shiny, String ability) {
        String cleanSpecies = cleanToken(species, "unknown_species");
        // Retire un éventuel namespace (ex: cobblemon:charizard -> charizard)
        int colonIdx = cleanSpecies.indexOf(':');
        if (colonIdx >= 0 && colonIdx + 1 < cleanSpecies.length()) {
            cleanSpecies = cleanSpecies.substring(colonIdx + 1);
        }

        String cleanAbility = cleanToken(ability, "default");
        String formatted = String.format(Locale.ROOT, "%s_shiny_%s_%s", cleanSpecies, shiny, cleanAbility);
        return new NormalizedKey(formatted, true);
    }

    /**
     * Reconstruit une clé depuis la sauvegarde JSON.
     */
    public static NormalizedKey fromRawString(String rawKey) {
        boolean isPoke = rawKey != null && rawKey.contains("_shiny_");
        return new NormalizedKey(rawKey != null ? rawKey : "unknown", isPoke);
    }

    private static String cleanToken(String input, String fallback) {
        if (input == null || input.isBlank()) {
            return fallback;
        }
        String cleaned = input.trim().toLowerCase(Locale.ROOT)
                .replaceAll("[\\s\\-]+", "_")
                .replaceAll("[^a-z0-9_:]", "");
        return cleaned.isEmpty() ? fallback : cleaned;
    }

    private static String sanitize(String raw) {
        return raw.trim().toLowerCase(Locale.ROOT);
    }

    public String getValue() {
        return value;
    }

    public boolean isPokemon() {
        return pokemon;
    }

    @Override
    public String toString() {
        return value;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof NormalizedKey that)) return false;
        return Objects.equals(value, that.value);
    }

    @Override
    public int hashCode() {
        return Objects.hashCode(value);
    }
}
