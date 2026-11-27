package com.pokeisland.gts.ui;

import com.pokeisland.gts.client.GtsConfig;

/**
 * Thèmes visuels globaux de PokéStonks (couleurs, forme et ornements).
 */
public enum PokeStonksTheme {
    GTS_BLUE(
            "GTS_BLUE",
            "GTS Classique",
            OrnamentStyle.GTS_ROUNDED,
            0xEA6AB3F2, 0xEA4A9ADF,
            0xE82E84E0, 0xE81F72C9,
            0xEB0D4A90, 0xEB083366, 0xFF3D83C2,
            0xFFFFE74B, 0xFFEAC823, 0xFF142238,
            0xFFD4EAFF, 0xFF9AC5F0,
            1.0f
    ),
    NEON_DARK(
            "NEON_DARK",
            "Néon Sombre",
            OrnamentStyle.CYBER_CHAMFER,
            0xEE1E293B, 0xEE0F172A,
            0xEE0B1120, 0xEE060A14,
            0xEB111C33, 0xEB080E1C, 0xFF22D3EE,
            0xFF22D3EE, 0xFF0891B2, 0xFF041421,
            0xFFE2E8F0, 0xFF94A3B8,
            0.0f
    ),
    EMERALD(
            "EMERALD",
            "Émeraude",
            OrnamentStyle.LEAF_CRYSTAL,
            0xEA34D399, 0xEA10B981,
            0xE80D5C43, 0xE8063B2B,
            0xEB063828, 0xEB04261B, 0xFF34D399,
            0xFFA7F3D0, 0xFF6EE7B7, 0xFF052E16,
            0xFFD1FAE5, 0xFF6EE7B7,
            0.9f
    ),
    CRIMSON(
            "CRIMSON",
            "Pokéball Crimson",
            OrnamentStyle.POKEBALL_TECH,
            0xEAF87171, 0xEADC2626,
            0xE87F1D1D, 0xE8450A0A,
            0xEB3B0A10, 0xEB240509, 0xFFF87171,
            0xFFFDE047, 0xFFEAB308, 0xFF2E0808,
            0xFFFEE2E2, 0xFFFCA5A5,
            0.65f
    ),
    ROYAL_GOLD(
            "ROYAL_GOLD",
            "Royaume Doré",
            OrnamentStyle.ROYAL_FILIGREE,
            0xEAFFD54F, 0xEAD97706,
            0xE81E1B2E, 0xE8110F1C,
            0xEB1A172B, 0xEB0E0C18, 0xFFFBBF24,
            0xFFFFE74B, 0xFFF59E0B, 0xFF1C1404,
            0xFFFEF3C7, 0xFFFCD34D,
            1.25f
    ),
    AMETHYST(
            "AMETHYST",
            "Améthyste",
            OrnamentStyle.AMETHYST_RUNE,
            0xEAC084FC, 0xEA7E22CE,
            0xE83B0764, 0xE81E0536,
            0xEB2E084E, 0xEB19042B, 0xFFC084FC,
            0xFFF0ABFC, 0xFFD946EF, 0xFF240433,
            0xFFF3E8FF, 0xFFD8B4FE,
            0.55f
    ),
    FROST_ICE(
            "FROST_ICE",
            "Glace Polaire",
            OrnamentStyle.FROST_CRYSTAL,
            0xEABAE6FD, 0xEA38BDF8,
            0xE80C4A6E, 0xE8082F49,
            0xEB093854, 0xEB052236, 0xFF7DD3FC,
            0xFFE0F2FE, 0xFF38BDF8, 0xFF082F49,
            0xFFE0F2FE, 0xFF7DD3FC,
            0.25f
    ),
    MAGMA_FIRE(
            "MAGMA_FIRE",
            "Magma Braise",
            OrnamentStyle.MAGMA_CLAW,
            0xEAFF8A3D, 0xEAEA580C,
            0xE83B1206, 0xE81F0803,
            0xEB2E0E05, 0xEB1A0702, 0xFFFB923C,
            0xFFFDE047, 0xFFF97316, 0xFF290D02,
            0xFFFFEDD5, 0xFFFDBA74,
            0.0f
    );

    public enum OrnamentStyle {
        GTS_ROUNDED,
        CYBER_CHAMFER,
        LEAF_CRYSTAL,
        POKEBALL_TECH,
        ROYAL_FILIGREE,
        AMETHYST_RUNE,
        FROST_CRYSTAL,
        MAGMA_CLAW
    }

    public final String id;
    public final String displayName;
    public final OrnamentStyle ornamentStyle;
    public final int outerTop;
    public final int outerBottom;
    public final int innerTop;
    public final int innerBottom;
    public final int pillBg;
    public final int pillDark;
    public final int pillBorder;
    public final int accent;
    public final int accentBottom;
    public final int accentTextDark;
    public final int subtext;
    public final int muted;
    public final float radiusScale;

    PokeStonksTheme(
            String id, String displayName, OrnamentStyle ornamentStyle,
            int outerTop, int outerBottom,
            int innerTop, int innerBottom,
            int pillBg, int pillDark, int pillBorder,
            int accent, int accentBottom, int accentTextDark,
            int subtext, int muted,
            float radiusScale
    ) {
        this.id = id;
        this.displayName = displayName;
        this.ornamentStyle = ornamentStyle;
        this.outerTop = outerTop;
        this.outerBottom = outerBottom;
        this.innerTop = innerTop;
        this.innerBottom = innerBottom;
        this.pillBg = pillBg;
        this.pillDark = pillDark;
        this.pillBorder = pillBorder;
        this.accent = accent;
        this.accentBottom = accentBottom;
        this.accentTextDark = accentTextDark;
        this.subtext = subtext;
        this.muted = muted;
        this.radiusScale = radiusScale;
    }

    public static PokeStonksTheme current() {
        String id = GtsConfig.get().themeId;
        return fromId(id);
    }

    public static PokeStonksTheme fromId(String id) {
        if (id != null) {
            for (PokeStonksTheme t : values()) {
                if (t.id.equalsIgnoreCase(id.trim())) {
                    return t;
                }
            }
        }
        return GTS_BLUE;
    }

    public PokeStonksTheme next() {
        PokeStonksTheme[] all = values();
        return all[(this.ordinal() + 1) % all.length];
    }

    public int remapColor(int col) {
        if (this == GTS_BLUE) {
            return col;
        }
        if (col == PokeStonksInGameHud.COLOR_PILL_BG) return pillBg;
        if (col == PokeStonksInGameHud.COLOR_PILL_DARK) return pillDark;
        if (col == PokeStonksInGameHud.COLOR_PILL_BORDER) return pillBorder;
        if (col == PokeStonksInGameHud.COLOR_GOLD) return accent;
        if (col == PokeStonksInGameHud.COLOR_OUTER_TOP) return outerTop;
        if (col == PokeStonksInGameHud.COLOR_OUTER_BOTTOM) return outerBottom;
        if (col == PokeStonksInGameHud.COLOR_INNER_TOP) return innerTop;
        if (col == PokeStonksInGameHud.COLOR_INNER_BOTTOM) return innerBottom;
        return col;
    }
}
