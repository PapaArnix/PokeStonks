package com.pokeisland.gts.map;

import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.MapColor;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.color.world.BiomeColors;
import net.minecraft.client.resource.language.I18n;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.fluid.FluidState;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.registry.entry.RegistryEntry;
import net.minecraft.registry.tag.BlockTags;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.ColorHelper;
import net.minecraft.world.Heightmap;
import net.minecraft.world.biome.Biome;
import net.minecraft.world.chunk.WorldChunk;

/**
 * Échantillonnage des couleurs du terrain, profondeur de l'eau, ombrage 3D (hillshade),
 * courbes topographiques, mode Grottes et biomes pour la carte PokéStonks.
 */
public final class MapColorSampler {

    public enum MapViewMode {
        SURFACE("Surface"),
        NIGHT("Nuit"),
        CAVE("Grottes"),
        BIOME("Biomes");

        public final String label;

        MapViewMode(String label) {
            this.label = label;
        }

        public static MapViewMode fromName(String name) {
            if (name != null) {
                for (MapViewMode m : values()) {
                    if (m.name().equalsIgnoreCase(name)) {
                        return m;
                    }
                }
            }
            return SURFACE;
        }
    }

    /** Buffer réutilisable pour retourner couleur RGB et altitude sans allocation par colonne. */
    public static final class ColumnSample {
        public int rgb;
        public short y;
    }

    private static final BlockPos.Mutable WATER_POS_TMP = new BlockPos.Mutable();
    private static final BlockPos.Mutable BIOME_NAME_POS = new BlockPos.Mutable();
    private static int lastBiomeCellX = Integer.MIN_VALUE;
    private static int lastBiomeCellY = Integer.MIN_VALUE;
    private static int lastBiomeCellZ = Integer.MIN_VALUE;
    private static String lastBiomeWorldId = "";
    private static String lastBiomeDisplayName = "Inconnu";

    private MapColorSampler() {}

    /**
     * Échantillonne la colonne de surface (RGB + altitude Y).
     */
    public static void sampleSurfaceColumn(
            ClientWorld world,
            WorldChunk chunk,
            int worldX,
            int worldZ,
            BlockPos.Mutable pos,
            ColumnSample out
    ) {
        int localX = worldX & 15;
        int localZ = worldZ & 15;
        int bottomY = world.getBottomY();
        int topY = world.getTopY() - 1;

        int startY = chunk.sampleHeightmap(Heightmap.Type.WORLD_SURFACE, localX, localZ);
        if (startY > topY) startY = topY;
        if (startY < bottomY) startY = bottomY;

        int waterDepth = 0;
        int waterTopY = Integer.MIN_VALUE;
        boolean hasWaterTop = false;

        for (int y = startY; y >= bottomY; y--) {
            pos.set(worldX, y, worldZ);
            BlockState state = chunk.getBlockState(pos);
            if (state.isAir()) {
                continue;
            }

            FluidState fluid = state.getFluidState();
            if (!fluid.isEmpty()) {
                if (waterDepth == 0) {
                    waterTopY = y;
                    WATER_POS_TMP.set(worldX, y, worldZ);
                    hasWaterTop = true;
                }
                waterDepth++;
                // Continue jusqu'au fond pour mesurer la profondeur d'eau (cap à 24 blocs pour la perf)
                if (waterDepth >= 24) {
                    out.rgb = shadeWater(world, hasWaterTop ? WATER_POS_TMP : pos, waterDepth);
                    out.y = (short) waterTopY;
                    return;
                }
                continue;
            }

            MapColor mc = state.getMapColor(world, pos);
            if (mc == MapColor.CLEAR && !state.isOpaque()) {
                continue;
            }

            if (waterDepth > 0) {
                int waterRgb = shadeWater(world, hasWaterTop ? WATER_POS_TMP : pos, waterDepth);
                // Légère transparence près des berges (profondeur <= 3)
                if (waterDepth <= 3 && mc != MapColor.CLEAR) {
                    int bedRgb = resolveBlockRgb(world, state, pos, mc);
                    float blend = waterDepth * 0.22f;
                    out.rgb = blendRgb(bedRgb, waterRgb, 0.35f + blend);
                } else {
                    out.rgb = waterRgb;
                }
                out.y = (short) waterTopY;
                return;
            }

            out.rgb = resolveBlockRgb(world, state, pos, mc);
            out.y = (short) y;
            return;
        }

        if (waterDepth > 0) {
            out.rgb = shadeWater(world, hasWaterTop ? WATER_POS_TMP : pos, waterDepth);
            out.y = (short) waterTopY;
            return;
        }

        out.rgb = 0x101824;
        out.y = (short) bottomY;
    }

    private static int shadeWater(ClientWorld world, BlockPos pos, int depth) {
        int biomeWater;
        try {
            biomeWater = BiomeColors.getWaterColor(world, pos) & 0xFFFFFF;
        } catch (Throwable t) {
            biomeWater = 0x3F76E4;
        }
        if (biomeWater == 0) {
            biomeWater = 0x3F76E4;
        }
        // Teinte JourneyMap naturelle : bleu clair en eau peu profonde, plus saturé/profond ensuite
        float factor = Math.max(0.45f, 1.05f - depth * 0.026f);
        int r = Math.min(255, Math.round(((biomeWater >> 16) & 0xFF) * factor));
        int g = Math.min(255, Math.round(((biomeWater >> 8) & 0xFF) * factor));
        int b = Math.min(255, Math.round((biomeWater & 0xFF) * Math.min(1.08f, factor + 0.08f)));
        return (r << 16) | (g << 8) | b;
    }

    private static int resolveBlockRgb(ClientWorld world, BlockState state, BlockPos pos, MapColor mc) {
        Block block = state.getBlock();
        int base = mc != null ? (mc.color & 0xFFFFFF) : 0x7F7F7F;

        try {
            if (block == Blocks.GRASS_BLOCK || block == Blocks.SHORT_GRASS || block == Blocks.TALL_GRASS
                    || block == Blocks.FERN || block == Blocks.LARGE_FERN) {
                int grass = BiomeColors.getGrassColor(world, pos) & 0xFFFFFF;
                if (grass != 0) {
                    return block == Blocks.GRASS_BLOCK ? grass : darkenRgb(grass, 0.88f);
                }
            }
            if (state.isIn(BlockTags.LEAVES) || block == Blocks.VINE) {
                int foliage = MinecraftClient.getInstance().getBlockColors().getColor(state, world, pos, 0) & 0xFFFFFF;
                if (foliage == 0 || foliage == 0xFFFFFF) {
                    foliage = BiomeColors.getFoliageColor(world, pos) & 0xFFFFFF;
                }
                if (foliage != 0) {
                    return darkenRgb(foliage, 0.90f);
                }
            }
            if (block == Blocks.LAVA) {
                return 0xFF5A14;
            }
            if (block == Blocks.WATER) {
                return BiomeColors.getWaterColor(world, pos) & 0xFFFFFF;
            }
        } catch (Throwable ignored) {
        }

        return base != 0 ? base : 0x555E68;
    }

    /**
     * Applique l'ombrage 3D du relief (pente Nord-Ouest), les courbes de niveau optionnelles,
     * et convertit vers ABGR pour NativeImage.setColor.
     */
    public static int applyHillshadeAndFormatAbgr(
            int rgb,
            int y,
            int northY,
            int westY,
            boolean contours,
            boolean nightMode
    ) {
        int r = (rgb >> 16) & 0xFF;
        int g = (rgb >> 8) & 0xFF;
        int b = rgb & 0xFF;

        int dNorth = (northY == Short.MIN_VALUE) ? 0 : (y - northY);
        int dWest = (westY == Short.MIN_VALUE) ? 0 : (y - westY);
        int slope = Math.max(-6, Math.min(6, dNorth + dWest));

        float shade = 1.0f + slope * 0.045f;
        // Subtil effet d'élévation
        float elevBoost = Math.max(-0.08f, Math.min(0.10f, (y - 64) * 0.0012f));
        shade += elevBoost;

        if (contours && Math.floorMod(y, 8) == 0 && (dNorth != 0 || dWest != 0)) {
            shade *= 0.84f;
        }

        if (nightMode) {
            r = Math.round(r * shade * 0.44f);
            g = Math.round(g * shade * 0.49f);
            b = Math.round(b * shade * 0.70f);
        } else {
            r = Math.round(r * shade);
            g = Math.round(g * shade);
            b = Math.round(b * shade);
        }

        r = clampByte(r);
        g = clampByte(g);
        b = clampByte(b);
        return ColorHelper.Abgr.getAbgr(255, b, g, r);
    }

    /**
     * Échantillonne une coupe souterraine (grottes / Nether) centrée autour de playerY.
     * Retourne directement un ABGR pour NativeImage.
     */
    public static int sampleCaveColumnAbgr(
            ClientWorld world,
            WorldChunk chunk,
            int worldX,
            int worldZ,
            int playerY,
            BlockPos.Mutable pos
    ) {
        int bottomY = world.getBottomY();
        int topY = world.getTopY() - 1;
        int minY = Math.max(bottomY, playerY - 16);
        int maxY = Math.min(topY, playerY + 10);

        boolean inOpenAir = false;
        // Vérifie d'abord la tranche au-dessus de playerY jusqu'à maxY pour trouver un plafond ouvert
        for (int y = maxY; y >= minY; y--) {
            pos.set(worldX, y, worldZ);
            BlockState state = chunk.getBlockState(pos);
            if (state.isAir()) {
                inOpenAir = true;
                continue;
            }
            FluidState fluid = state.getFluidState();
            if (!fluid.isEmpty()) {
                int fluidRgb = (state.getBlock() == Blocks.LAVA) ? 0xFF5A14 : 0x2F6FE0;
                return rgbToAbgr(fluidRgb);
            }
            if (!state.isOpaque()) {
                inOpenAir = true;
                continue;
            }
            if (inOpenAir) {
                MapColor mc = state.getMapColor(world, pos);
                int rgb = resolveBlockRgb(world, state, pos, mc);
                int diff = y - playerY;
                float depthShade = Math.max(0.45f, Math.min(1.22f, 1.0f + diff * 0.025f));
                int r = clampByte(Math.round(((rgb >> 16) & 0xFF) * depthShade));
                int g = clampByte(Math.round(((rgb >> 8) & 0xFF) * depthShade));
                int b = clampByte(Math.round((rgb & 0xFF) * depthShade));
                return ColorHelper.Abgr.getAbgr(255, b, g, r);
            }
        }

        // Roche pleine sans cavité ouverte dans la tranche
        return ColorHelper.Abgr.getAbgr(255, 28, 22, 18);
    }

    /**
     * Calcule une couleur d'identification claire pour la couche Biomes (retourne ABGR).
     */
    public static int sampleBiomeColorAbgr(ClientWorld world, BlockPos.Mutable pos) {
        try {
            RegistryEntry<Biome> entry = world.getBiome(pos);
            Identifier id = entry.getKey().map(k -> k.getValue()).orElse(null);
            String path = id != null ? id.getPath() : "plains";

            int rgb;
            if (path.contains("ocean") || path.contains("river")) {
                rgb = path.contains("deep") ? 0x1D4ED8 : (path.contains("frozen") ? 0x7DD3FC : 0x3B82F6);
            } else if (path.contains("desert") || path.contains("beach")) {
                rgb = 0xEAB308;
            } else if (path.contains("badlands") || path.contains("mesa")) {
                rgb = 0xEA580C;
            } else if (path.contains("snow") || path.contains("ice") || path.contains("frozen") || path.contains("peaks")) {
                rgb = 0xE2E8F0;
            } else if (path.contains("nether") || path.contains("crimson") || path.contains("basalt")) {
                rgb = path.contains("warped") ? 0x0D9488 : 0xB91C1C;
            } else if (path.contains("end")) {
                rgb = 0x7E22CE;
            } else if (path.contains("swamp") || path.contains("mangrove")) {
                rgb = 0x4D7C0F;
            } else if (path.contains("cherry")) {
                rgb = 0xF472B6;
            } else if (path.contains("savanna")) {
                rgb = 0xA3A636;
            } else if (path.contains("mushroom")) {
                rgb = 0x9333EA;
            } else {
                int grass = BiomeColors.getGrassColor(world, pos) & 0xFFFFFF;
                int hash = id != null ? id.toString().hashCode() : 0;
                int deltaR = ((hash & 0x1F) - 16);
                int deltaG = (((hash >> 5) & 0x1F) - 16);
                int deltaB = (((hash >> 10) & 0x1F) - 16);
                int r = clampByte(((grass >> 16) & 0xFF) + deltaR);
                int g = clampByte(((grass >> 8) & 0xFF) + deltaG);
                int b = clampByte((grass & 0xFF) + deltaB);
                rgb = (r << 16) | (g << 8) | b;
            }
            return rgbToAbgr(rgb);
        } catch (Throwable t) {
            return ColorHelper.Abgr.getAbgr(255, 110, 140, 70);
        }
    }

    /**
     * Retourne le nom traduit ou nettoyé du biome aux coordonnées données.
     */
    public static String getBiomeDisplayName(ClientWorld world, int x, int y, int z) {
        if (world == null) return "Inconnu";
        try {
            int clampedY = Math.max(world.getBottomY(), Math.min(world.getTopY() - 1, y));
            int cx = x >> 2;
            int cy = clampedY >> 2;
            int cz = z >> 2;
            String worldId = world.getRegistryKey().getValue().toString();
            if (cx == lastBiomeCellX && cy == lastBiomeCellY && cz == lastBiomeCellZ && worldId.equals(lastBiomeWorldId)) {
                return lastBiomeDisplayName;
            }

            BIOME_NAME_POS.set(x, clampedY, z);
            RegistryEntry<Biome> entry = world.getBiome(BIOME_NAME_POS);
            Identifier id = entry.getKey()
                    .map(k -> k.getValue())
                    .orElseGet(() -> world.getRegistryManager().get(RegistryKeys.BIOME).getId(entry.value()));
            String resolved;
            if (id == null) {
                resolved = "Inconnu";
            } else {
                String langKey = "biome." + id.getNamespace() + "." + id.getPath();
                if (I18n.hasTranslation(langKey)) {
                    resolved = I18n.translate(langKey);
                } else {
                    String[] parts = id.getPath().split("_");
                    StringBuilder sb = new StringBuilder();
                    for (String p : parts) {
                        if (p.isEmpty()) continue;
                        if (!sb.isEmpty()) sb.append(' ');
                        sb.append(Character.toUpperCase(p.charAt(0))).append(p.substring(1));
                    }
                    resolved = sb.isEmpty() ? id.toString() : sb.toString();
                }
            }
            lastBiomeCellX = cx;
            lastBiomeCellY = cy;
            lastBiomeCellZ = cz;
            lastBiomeWorldId = worldId;
            lastBiomeDisplayName = resolved;
            return resolved;
        } catch (Throwable t) {
            return "Inconnu";
        }
    }

    public static int abgrToArgb(int abgr) {
        int a = (abgr >>> 24) & 0xFF;
        int b = (abgr >>> 16) & 0xFF;
        int g = (abgr >>> 8) & 0xFF;
        int r = abgr & 0xFF;
        return (a << 24) | (r << 16) | (g << 8) | b;
    }

    public static int rgbToAbgr(int rgb) {
        int r = (rgb >> 16) & 0xFF;
        int g = (rgb >> 8) & 0xFF;
        int b = rgb & 0xFF;
        return ColorHelper.Abgr.getAbgr(255, b, g, r);
    }

    private static int blendRgb(int rgbA, int rgbB, float tB) {
        float tA = 1.0f - tB;
        int r = clampByte(Math.round(((rgbA >> 16) & 0xFF) * tA + ((rgbB >> 16) & 0xFF) * tB));
        int g = clampByte(Math.round(((rgbA >> 8) & 0xFF) * tA + ((rgbB >> 8) & 0xFF) * tB));
        int b = clampByte(Math.round((rgbA & 0xFF) * tA + (rgbB & 0xFF) * tB));
        return (r << 16) | (g << 8) | b;
    }

    private static int darkenRgb(int rgb, float factor) {
        int r = clampByte(Math.round(((rgb >> 16) & 0xFF) * factor));
        int g = clampByte(Math.round(((rgb >> 8) & 0xFF) * factor));
        int b = clampByte(Math.round((rgb & 0xFF) * factor));
        return (r << 16) | (g << 8) | b;
    }

    private static int clampByte(int v) {
        return Math.max(0, Math.min(255, v));
    }
}
