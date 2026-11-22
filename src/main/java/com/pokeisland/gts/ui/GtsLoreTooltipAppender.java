package com.pokeisland.gts.ui;

import com.pokeisland.gts.client.GtsConfig;
import com.pokeisland.gts.data.NormalizedKey;
import com.pokeisland.gts.data.PriceHistoryRepository;
import com.pokeisland.gts.data.PriceHistoryRepository.PriceStats;
import net.fabricmc.fabric.api.client.item.v1.ItemTooltipCallback;
import net.minecraft.component.DataComponentTypes;
import net.minecraft.component.type.NbtComponent;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.registry.Registries;
import net.minecraft.text.MutableText;
import net.minecraft.text.Style;
import net.minecraft.text.Text;
import net.minecraft.text.TextColor;
import net.minecraft.util.Formatting;
import net.minecraft.util.Identifier;

import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.util.List;
import java.util.Locale;

/**
 * Injecte passivement les prix enregistrés par PokéStonks (Moyenne 30j, Min 30j, Max 30j et prix du lot)
 * directement dans le Lore (infobulle) des items partout en jeu :
 * - Inventaire joueur, Coffres, Hôtel des Ventes, et onglet "Vendre" du GTS de PokeIsland !
 */
public final class GtsLoreTooltipAppender {

    // Couleurs assorties à la charte graphique PokéStonks / PokeIsland
    private static final int HEX_GOLD = 0xFFD11A;
    private static final int HEX_BLUE_LABEL = 0x9FD2FF;
    private static final int HEX_GREEN_MIN = 0x4ADE80;
    private static final int HEX_RED_MAX = 0xF87171;
    private static final int HEX_WHITE = 0xFFFFFF;

    private static final DecimalFormat PRICE_FORMAT;

    static {
        DecimalFormatSymbols symbols = new DecimalFormatSymbols(Locale.FRANCE);
        symbols.setGroupingSeparator(' ');
        symbols.setDecimalSeparator(',');
        PRICE_FORMAT = new DecimalFormat("#,##0.##", symbols);
    }

    private GtsLoreTooltipAppender() {
    }

    /**
     * Enregistre le callback Fabric ItemTooltipCallback.EVENT.
     */
    public static void register(PriceHistoryRepository repository) {
        ItemTooltipCallback.EVENT.register((stack, tooltipContext, tooltipType, lines) -> {
            if (!GtsConfig.get().showPriceInItemLore || stack == null || stack.isEmpty()) {
                return;
            }

            NormalizedKey key = resolveNormalizedKey(stack);
            if (key == null) {
                return;
            }

            PriceStats stats = repository.getStats30Days(key);
            if (stats == null || !stats.hasData()) {
                return;
            }

            appendPriceLore(stack, stats, lines);
        });
    }

    private static void appendPriceLore(ItemStack stack, PriceStats stats, List<Text> lines) {
        int count = Math.max(1, stack.getCount());
        double avgUnit = stats.average30d();
        double minUnit = stats.min30d();
        double maxUnit = stats.max30d();

        lines.add(Text.empty());

        // En-tête : 📈 PokéStonks (30j)
        MutableText header = Text.literal("▪ ")
                .setStyle(Style.EMPTY.withColor(TextColor.fromRgb(HEX_BLUE_LABEL)).withItalic(false))
                .append(Text.literal("PokéStonks GTS (30j)")
                        .setStyle(Style.EMPTY.withColor(TextColor.fromRgb(HEX_GOLD)).withBold(true).withItalic(false)));
        lines.add(header);

        // Ligne 1 : Prix Moyen unitaire (+ estimation du stack si count > 1)
        MutableText avgLine = Text.literal("  Moyenne : ")
                .setStyle(Style.EMPTY.withColor(TextColor.fromRgb(HEX_BLUE_LABEL)).withItalic(false))
                .append(Text.literal(formatPrice(avgUnit) + "/u")
                        .setStyle(Style.EMPTY.withColor(TextColor.fromRgb(HEX_WHITE)).withItalic(false)));

        if (count > 1) {
            avgLine.append(Text.literal(" (Lot x" + count + " : " + formatPrice(avgUnit * count) + ")")
                    .setStyle(Style.EMPTY.withColor(TextColor.fromRgb(HEX_GOLD)).withItalic(false)));
        }
        lines.add(avgLine);

        // Ligne 2 : Min 30j & Max 30j sur une seule ligne compacte et lisible
        MutableText minMaxLine = Text.literal("  Min : ")
                .setStyle(Style.EMPTY.withColor(TextColor.fromRgb(HEX_BLUE_LABEL)).withItalic(false))
                .append(Text.literal(formatPrice(minUnit))
                        .setStyle(Style.EMPTY.withColor(TextColor.fromRgb(HEX_GREEN_MIN)).withItalic(false)))
                .append(Text.literal("  ·  Max : ")
                        .setStyle(Style.EMPTY.withColor(TextColor.fromRgb(HEX_BLUE_LABEL)).withItalic(false)))
                .append(Text.literal(formatPrice(maxUnit))
                        .setStyle(Style.EMPTY.withColor(TextColor.fromRgb(HEX_RED_MAX)).withItalic(false)));
        lines.add(minMaxLine);
    }

    private static NormalizedKey resolveNormalizedKey(ItemStack stack) {
        // 1. Vérifie si l'item contient les données NBT d'un Pokémon Cobblemon
        NbtComponent customData = stack.get(DataComponentTypes.CUSTOM_DATA);
        if (customData != null) {
            NbtCompound nbt = customData.copyNbt();
            if (nbt != null && !nbt.isEmpty()) {
                NbtCompound pokeTag = nbt.contains("pokemon") ? nbt.getCompound("pokemon") : nbt;
                String species = getNbtString(pokeTag, "Species", "species", "pokemon_species");
                if (species != null && !species.isBlank()) {
                    boolean shiny = pokeTag.getBoolean("Shiny") || pokeTag.getBoolean("shiny") || pokeTag.getBoolean("is_shiny");
                    String ability = getNbtString(pokeTag, "Ability", "ability", "talent");
                    if (ability == null && pokeTag.contains("Ability", 10)) {
                        NbtCompound abTag = pokeTag.getCompound("Ability");
                        ability = getNbtString(abTag, "AbilityName", "name", "id");
                    }
                    return NormalizedKey.forPokemon(species, shiny, ability != null ? ability : "default");
                }
            }
        }

        // 2. Clé d'objet standard (ex: "cobblemon:poke_ball")
        Identifier id = Registries.ITEM.getId(stack.getItem());
        if (id == null || "minecraft:air".equals(id.toString())) {
            return null;
        }
        return NormalizedKey.forItem(id.toString());
    }

    private static String getNbtString(NbtCompound tag, String... keys) {
        for (String k : keys) {
            if (tag.contains(k, 8)) {
                String v = tag.getString(k);
                if (v != null && !v.isBlank()) return v;
            }
        }
        return null;
    }

    private static String formatPrice(double value) {
        return PRICE_FORMAT.format(value) + " $";
    }
}
