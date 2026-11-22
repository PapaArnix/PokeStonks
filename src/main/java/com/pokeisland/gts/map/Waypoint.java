package com.pokeisland.gts.map;

import java.util.UUID;

/**
 * Représente un point de repère (Waypoint) persistant sur la carte PokéStonks.
 */
public class Waypoint {

    public enum WaypointIcon {
        PIN("⚑", "Épingle"),
        STAR("★", "Étoile"),
        HOME("⌂", "Maison"),
        POKEBALL("◉", "Pokéball"),
        SKULL("☠", "Mort"),
        CHEST("▣", "Coffre"),
        PORTAL("◎", "Portail"),
        SHINY("✦", "Shiny");

        public final String symbol;
        public final String label;

        WaypointIcon(String symbol, String label) {
            this.symbol = symbol;
            this.label = label;
        }

        public static WaypointIcon fromName(String name) {
            if (name != null) {
                for (WaypointIcon icon : values()) {
                    if (icon.name().equalsIgnoreCase(name)) {
                        return icon;
                    }
                }
            }
            return PIN;
        }
    }

    /** Palette de 12 couleurs vives (RGB) adaptées au thème GTS. */
    public static final int[] PRESET_COLORS = new int[]{
            0xFFE74B, // Or GTS
            0x4ADE80, // Vert
            0x38BDF8, // Cyan
            0x60A5FA, // Bleu
            0xC084FC, // Violet
            0xF472B6, // Rose
            0xF87171, // Rouge
            0xFB923C, // Orange
            0xFFFFFF, // Blanc
            0x2DD4BF, // Menthe
            0xFBBF24, // Ambre
            0x818CF8  // Indigo
    };

    public String id;
    public String name;
    public int x;
    public int y;
    public int z;
    public int color;
    public String icon;
    public String worldKey;
    public String dimension;
    public boolean enabled;
    public boolean showBeacon;
    public boolean deathPoint;
    public long createdAt;

    public Waypoint() {
        this.id = UUID.randomUUID().toString();
        this.name = "Repère";
        this.color = 0xFFE74B;
        this.icon = WaypointIcon.PIN.name();
        this.worldKey = "";
        this.dimension = "minecraft:overworld";
        this.enabled = true;
        this.showBeacon = true;
        this.deathPoint = false;
        this.createdAt = System.currentTimeMillis();
    }

    public Waypoint(
            String name,
            int x,
            int y,
            int z,
            int color,
            WaypointIcon icon,
            String worldKey,
            String dimension,
            boolean enabled,
            boolean showBeacon,
            boolean deathPoint
    ) {
        this.id = UUID.randomUUID().toString();
        this.name = (name == null || name.isBlank()) ? "Repère" : name.trim();
        this.x = x;
        this.y = y;
        this.z = z;
        this.color = color & 0x00FFFFFF;
        this.icon = (icon != null ? icon : WaypointIcon.PIN).name();
        this.worldKey = worldKey != null ? worldKey : "";
        this.dimension = dimension != null ? dimension : "minecraft:overworld";
        this.enabled = enabled;
        this.showBeacon = showBeacon;
        this.deathPoint = deathPoint;
        this.createdAt = System.currentTimeMillis();
    }

    public WaypointIcon getIconEnum() {
        return WaypointIcon.fromName(icon);
    }

    public int argbColor() {
        return 0xFF000000 | (color & 0x00FFFFFF);
    }

    public double distanceTo(double px, double pz) {
        double dx = (x + 0.5) - px;
        double dz = (z + 0.5) - pz;
        return Math.sqrt(dx * dx + dz * dz);
    }

    public String formatCoords() {
        return x + ", " + y + ", " + z;
    }
}
