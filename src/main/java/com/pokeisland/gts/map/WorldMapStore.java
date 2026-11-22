package com.pokeisland.gts.map;

import com.pokeisland.gts.client.GtsConfig;
import com.pokeisland.gts.client.GtsTrackerClient;
import com.pokeisland.gts.hud.PokeStonksPlayerTracker;
import com.pokeisland.gts.map.MapColorSampler.ColumnSample;
import com.pokeisland.gts.map.MapColorSampler.MapViewMode;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientChunkEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ServerInfo;
import net.minecraft.client.texture.NativeImage;
import net.minecraft.client.texture.NativeImageBackedTexture;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.server.integrated.IntegratedServer;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.world.Heightmap;
import net.minecraft.world.chunk.ChunkStatus;
import net.minecraft.world.chunk.WorldChunk;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Moteur de carte persistante par régions 512×512 (sauvegarde .png sur disque par serveur/sous-serveur et dimension).
 * Gère les couches Surface/Nuit, Biomes et Grottes dynamiques avec chargement paresseux des tuiles déjà explorées.
 */
public final class WorldMapStore {

    public static final int REGION_SIZE = 512;
    public static final int REGION_SHIFT = 9;
    public static final int REGION_MASK = 511;

    public static final int CAVE_SIZE = 192;
    private static final int CAVE_ROWS_PER_TICK = 32;

    private static final int MAX_LOADED_REGIONS = 48;
    private static final Path MAP_ROOT_DIR = FabricLoader.getInstance()
            .getConfigDir()
            .resolve("gts-chart-tracker")
            .resolve("map");
    private static final Pattern REGION_FILE_PATTERN = Pattern.compile("^r\\.(-?\\d+)\\.(-?\\d+)\\.png$");

    private static final ExecutorService IO_EXECUTOR = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "PokeStonks-MapIO");
        t.setDaemon(true);
        return t;
    });

    private static final Map<Long, RegionTile> REGIONS = new HashMap<>();
    private static final Set<Long> KNOWN_DISK_REGIONS = new HashSet<>();
    private static final Deque<Long> PENDING_CHUNKS = new ArrayDeque<>();
    private static final Set<Long> PENDING_CHUNK_SET = new HashSet<>();

    private static final ColumnSample SAMPLE_TMP = new ColumnSample();
    private static final BlockPos.Mutable MUTABLE_POS = new BlockPos.Mutable();

    private static String currentWorldKey = "";
    private static String currentDimKey = "";
    private static String currentDimRawId = "minecraft:overworld";
    private static int tickCounter = 0;
    private static long lastTickErrLogMs = 0L;

    // Couche dynamique Grottes 192x192 centrée autour du joueur (scan incrémental)
    private static int caveOriginX = 0;
    private static int caveOriginZ = 0;
    private static int caveLastPlayerX = Integer.MIN_VALUE;
    private static int caveLastPlayerY = Integer.MIN_VALUE;
    private static int caveLastPlayerZ = Integer.MIN_VALUE;
    private static int caveScanOriginX = 0;
    private static int caveScanOriginZ = 0;
    private static int caveScanPlayerY = 64;
    private static int caveRowCursor = 0;
    private static boolean caveScanInProgress = false;
    private static NativeImageBackedTexture caveTexture = null;
    private static Identifier caveTextureId = null;
    private static final int[] CAVE_PIXELS = new int[CAVE_SIZE * CAVE_SIZE];
    private static final int[] CAVE_WORK_PIXELS = new int[CAVE_SIZE * CAVE_SIZE];
    private static boolean caveValid = false;

    public static final class RegionTile {
        public final int rx;
        public final int rz;
        public final int[] surfacePixels = new int[REGION_SIZE * REGION_SIZE];
        public final int[] biomePixels = new int[REGION_SIZE * REGION_SIZE];
        public final short[] heights = new short[REGION_SIZE * REGION_SIZE];

        private NativeImageBackedTexture surfaceTex;
        private Identifier surfaceTexId;
        private NativeImageBackedTexture biomeTex;
        private Identifier biomeTexId;

        private boolean surfaceGpuDirty = false;
        private boolean surfaceTexNeedsFullCopy = false;
        private boolean biomeGpuDirty = false;
        private boolean biomeTexNeedsFullCopy = false;
        private boolean diskDirty = false;
        private long lastAccessMs = System.currentTimeMillis();

        public RegionTile(int rx, int rz) {
            this.rx = rx;
            this.rz = rz;
            Arrays.fill(this.heights, Short.MIN_VALUE);
        }

        public Identifier getSurfaceTexture(MinecraftClient client) {
            lastAccessMs = System.currentTimeMillis();
            if (surfaceTex == null) {
                NativeImage img = new NativeImage(REGION_SIZE, REGION_SIZE, false);
                copyIntArrayToImage(surfacePixels, REGION_SIZE, img);
                surfaceTex = new NativeImageBackedTexture(img);
                surfaceTex.setFilter(false, false);
                surfaceTexId = client.getTextureManager().registerDynamicTexture("pokestonks_map_s_" + rx + "_" + rz, surfaceTex);
                surfaceGpuDirty = false;
                surfaceTexNeedsFullCopy = false;
            } else if (surfaceGpuDirty) {
                if (surfaceTexNeedsFullCopy) {
                    NativeImage img = surfaceTex.getImage();
                    if (img != null) {
                        copyIntArrayToImage(surfacePixels, REGION_SIZE, img);
                    }
                    surfaceTexNeedsFullCopy = false;
                }
                surfaceTex.upload();
                surfaceGpuDirty = false;
            }
            return surfaceTexId;
        }

        public Identifier getBiomeTexture(MinecraftClient client) {
            lastAccessMs = System.currentTimeMillis();
            if (biomeTex == null) {
                NativeImage img = new NativeImage(REGION_SIZE, REGION_SIZE, false);
                copyIntArrayToImage(biomePixels, REGION_SIZE, img);
                biomeTex = new NativeImageBackedTexture(img);
                biomeTex.setFilter(false, false);
                biomeTexId = client.getTextureManager().registerDynamicTexture("pokestonks_map_b_" + rx + "_" + rz, biomeTex);
                biomeGpuDirty = false;
                biomeTexNeedsFullCopy = false;
            } else if (biomeGpuDirty) {
                if (biomeTexNeedsFullCopy) {
                    NativeImage img = biomeTex.getImage();
                    if (img != null) {
                        copyIntArrayToImage(biomePixels, REGION_SIZE, img);
                    }
                    biomeTexNeedsFullCopy = false;
                }
                biomeTex.upload();
                biomeGpuDirty = false;
            }
            return biomeTexId;
        }

        public void updateChunkPixelsInTextures(int localRx, int localRz, boolean surfaceChanged, boolean biomeChanged) {
            if (surfaceChanged && surfaceTex != null) {
                NativeImage img = surfaceTex.getImage();
                if (img != null) {
                    for (int lz = 0; lz < 16; lz++) {
                        int pixZ = localRz + lz;
                        int rowBase = pixZ * REGION_SIZE;
                        for (int lx = 0; lx < 16; lx++) {
                            int pixX = localRx + lx;
                            img.setColor(pixX, pixZ, surfacePixels[rowBase + pixX]);
                        }
                    }
                }
            }
            if (biomeChanged && biomeTex != null) {
                NativeImage img = biomeTex.getImage();
                if (img != null) {
                    for (int lz = 0; lz < 16; lz++) {
                        int pixZ = localRz + lz;
                        int rowBase = pixZ * REGION_SIZE;
                        for (int lx = 0; lx < 16; lx++) {
                            int pixX = localRx + lx;
                            img.setColor(pixX, pixZ, biomePixels[rowBase + pixX]);
                        }
                    }
                }
            }
        }

        public void uploadIfDirty(MinecraftClient client) {
            if (surfaceTex != null && surfaceGpuDirty) {
                if (surfaceTexNeedsFullCopy) {
                    NativeImage img = surfaceTex.getImage();
                    if (img != null) {
                        copyIntArrayToImage(surfacePixels, REGION_SIZE, img);
                    }
                    surfaceTexNeedsFullCopy = false;
                }
                surfaceTex.upload();
                surfaceGpuDirty = false;
            }
            if (biomeTex != null && biomeGpuDirty) {
                if (biomeTexNeedsFullCopy) {
                    NativeImage img = biomeTex.getImage();
                    if (img != null) {
                        copyIntArrayToImage(biomePixels, REGION_SIZE, img);
                    }
                    biomeTexNeedsFullCopy = false;
                }
                biomeTex.upload();
                biomeGpuDirty = false;
            }
        }

        public void destroyTextures(MinecraftClient client) {
            if (surfaceTexId != null) {
                try {
                    client.getTextureManager().destroyTexture(surfaceTexId);
                } catch (Throwable ignored) {
                }
                surfaceTexId = null;
                surfaceTex = null;
            }
            if (biomeTexId != null) {
                try {
                    client.getTextureManager().destroyTexture(biomeTexId);
                } catch (Throwable ignored) {
                }
                biomeTexId = null;
                biomeTex = null;
            }
        }
    }

    private WorldMapStore() {}

    public static void register() {
        ClientChunkEvents.CHUNK_LOAD.register((world, chunk) -> {
            if (chunk != null) {
                enqueueChunk(chunk.getPos().x, chunk.getPos().z);
            }
        });

        ClientPlayConnectionEvents.JOIN.register((handler, sender, client) -> {
            resetSessionState(client);
        });

        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> {
            flushAllToDisk(false);
            clearMemoryOnly(client);
            MapRaidCrystalTracker.clear();
            currentWorldKey = "";
            currentDimKey = "";
        });
    }

    public static void tick(MinecraftClient client) {
        if (client == null || client.player == null || client.world == null) {
            return;
        }

        try {
            tickCounter++;

            // Vérifie si le monde / sous-serveur / dimension a changé
            String targetWorld = computeWorldKey(client);
            String targetDimRaw = client.world.getRegistryKey().getValue().toString();
            String targetDim = sanitizeSegment(targetDimRaw);

            if (!targetWorld.equals(currentWorldKey) || !targetDim.equals(currentDimKey)) {
                if (!currentWorldKey.isEmpty() && !currentDimKey.isEmpty()) {
                    flushAllToDisk(false);
                    clearMemoryOnly(client);
                }
                currentWorldKey = targetWorld;
                currentDimKey = targetDim;
                currentDimRawId = targetDimRaw;
                caveValid = false;
                caveScanInProgress = false;
                caveRowCursor = 0;
                scanDiskRegionsIndex();
                enqueueLoadedChunksAroundPlayer(client, false);
            }

            // Toutes les 100 ticks (~5s), rafraîchit les chunks 3x3 autour du joueur
            if (tickCounter % 100 == 0) {
                enqueueNearbyChunks(client, 1);
            }
            // Toutes les 80 ticks (~4s), comble les éventuels chunks chargés non encore cartographiés
            if (tickCounter % 80 == 0) {
                enqueueLoadedChunksAroundPlayer(client, true);
            }

            // Capture jusqu'à 6 chunks par tick
            int processed = 0;
            while (processed < 6 && !PENDING_CHUNKS.isEmpty()) {
                long key = PENDING_CHUNKS.removeFirst();
                PENDING_CHUNK_SET.remove(key);
                int cx = ChunkPos.getPackedX(key);
                int cz = ChunkPos.getPackedZ(key);
                WorldChunk chunk = client.world.getChunkManager().getWorldChunk(cx, cz);
                if (chunk != null && !chunk.isEmpty()) {
                    sampleAndWriteChunk(client.world, chunk);
                    processed++;
                }
            }

            // Met à jour la tranche souterraine (Grottes) de manière incrémentale si pertinente
            GtsConfig cfg = GtsConfig.get();
            cfg.ensureLayoutsInitialized();
            if (shouldSampleCave(client, cfg)) {
                stepCaveSlice(client, tickCounter % 60 == 0);
            }

            // Upload GPU régulier des régions modifiées
            if (tickCounter % 6 == 0) {
                for (RegionTile tile : REGIONS.values()) {
                    tile.uploadIfDirty(client);
                }
            }

            // Sauvegarde disque toutes les 15 secondes
            if (tickCounter % 300 == 0) {
                flushAllToDisk(true);
                trimRegionCache(client);
            }
        } catch (Throwable t) {
            long now = System.currentTimeMillis();
            if (now - lastTickErrLogMs > 5000L) {
                lastTickErrLogMs = now;
                GtsTrackerClient.LOGGER.warn("[PokéStonks Map] Erreur ignorée durant le tick carte.", t);
            }
        }
    }

    private static boolean shouldSampleCave(MinecraftClient client, GtsConfig cfg) {
        if (!cfg.minimapLayout.enabled && !(client.currentScreen instanceof PokeStonksWorldMapScreen)) {
            return false;
        }
        MapViewMode mode = MapViewMode.fromName(cfg.map.mapViewMode);
        if (mode == MapViewMode.CAVE) {
            return true;
        }
        if (cfg.map.autoCaveMode && isPlayerUndergroundOrNether(client)) {
            return true;
        }
        return client.currentScreen instanceof PokeStonksWorldMapScreen wms && wms.isCaveViewActive();
    }

    public static boolean isPlayerUndergroundOrNether(MinecraftClient client) {
        if (client == null || client.world == null || client.player == null) {
            return false;
        }
        if (client.world.getRegistryKey().getValue().getPath().contains("nether")) {
            return true;
        }
        int px = (int) Math.floor(client.player.getX());
        int py = (int) Math.floor(client.player.getY());
        int pz = (int) Math.floor(client.player.getZ());
        int topY = client.world.getTopY(Heightmap.Type.MOTION_BLOCKING_NO_LEAVES, px, pz);
        return (topY - py) >= 6 && !client.world.isSkyVisible(client.player.getBlockPos().up());
    }

    public static MapViewMode getEffectiveMinimapMode(MinecraftClient client) {
        GtsConfig cfg = GtsConfig.get();
        cfg.ensureLayoutsInitialized();
        MapViewMode mode = MapViewMode.fromName(cfg.map.mapViewMode);
        if (mode == MapViewMode.BIOME || mode == MapViewMode.NIGHT || mode == MapViewMode.CAVE) {
            return mode;
        }
        if (cfg.map.autoCaveMode && isPlayerUndergroundOrNether(client)) {
            return MapViewMode.CAVE;
        }
        return MapViewMode.SURFACE;
    }

    private static void stepCaveSlice(MinecraftClient client, boolean periodicRefresh) {
        ClientWorld world = client.world;
        if (world == null || client.player == null) return;

        int px = (int) Math.floor(client.player.getX());
        int py = (int) Math.floor(client.player.getY());
        int pz = (int) Math.floor(client.player.getZ());

        if (!caveScanInProgress) {
            boolean movedFar = Math.abs(px - caveLastPlayerX) >= 4
                    || Math.abs(pz - caveLastPlayerZ) >= 4
                    || Math.abs(py - caveLastPlayerY) >= 2;
            if (!caveValid || movedFar || periodicRefresh) {
                caveScanOriginX = px - CAVE_SIZE / 2;
                caveScanOriginZ = pz - CAVE_SIZE / 2;
                caveScanPlayerY = py;
                caveRowCursor = 0;
                caveScanInProgress = true;
                Arrays.fill(CAVE_WORK_PIXELS, ColorHelperAbgrDarkCave());
            } else {
                return;
            }
        }

        int rowStart = caveRowCursor;
        int rowEnd = Math.min(CAVE_SIZE, rowStart + CAVE_ROWS_PER_TICK) - 1;
        sampleCaveRows(world, caveScanOriginX, caveScanOriginZ, caveScanPlayerY, rowStart, rowEnd, CAVE_WORK_PIXELS);
        caveRowCursor = rowEnd + 1;

        if (caveRowCursor >= CAVE_SIZE) {
            caveScanInProgress = false;
            System.arraycopy(CAVE_WORK_PIXELS, 0, CAVE_PIXELS, 0, CAVE_PIXELS.length);
            caveOriginX = caveScanOriginX;
            caveOriginZ = caveScanOriginZ;
            caveLastPlayerX = px;
            caveLastPlayerY = py;
            caveLastPlayerZ = pz;
            uploadCaveTexture(client);
            caveValid = true;
        }
    }

    private static void updateCaveSliceSync(MinecraftClient client) {
        ClientWorld world = client.world;
        if (world == null || client.player == null) return;

        int px = (int) Math.floor(client.player.getX());
        int py = (int) Math.floor(client.player.getY());
        int pz = (int) Math.floor(client.player.getZ());

        caveOriginX = px - CAVE_SIZE / 2;
        caveOriginZ = pz - CAVE_SIZE / 2;
        caveLastPlayerX = px;
        caveLastPlayerY = py;
        caveLastPlayerZ = pz;
        caveScanInProgress = false;
        caveRowCursor = 0;

        Arrays.fill(CAVE_PIXELS, ColorHelperAbgrDarkCave());
        sampleCaveRows(world, caveOriginX, caveOriginZ, py, 0, CAVE_SIZE - 1, CAVE_PIXELS);
        uploadCaveTexture(client);
        caveValid = true;
    }

    private static void sampleCaveRows(
            ClientWorld world,
            int originX,
            int originZ,
            int playerY,
            int rowStart,
            int rowEnd,
            int[] targetPixels
    ) {
        if (rowStart > rowEnd) return;
        int minCx = Math.floorDiv(originX, 16);
        int maxCx = Math.floorDiv(originX + CAVE_SIZE - 1, 16);
        int minCz = Math.floorDiv(originZ + rowStart, 16);
        int maxCz = Math.floorDiv(originZ + rowEnd, 16);

        int wzMin = originZ + rowStart;
        int wzMax = originZ + rowEnd;

        for (int cz = minCz; cz <= maxCz; cz++) {
            for (int cx = minCx; cx <= maxCx; cx++) {
                WorldChunk chunk = world.getChunkManager().getChunk(cx, cz, ChunkStatus.FULL, false);
                if (chunk == null || chunk.isEmpty()) continue;

                int chunkStartX = cx << 4;
                int chunkStartZ = cz << 4;
                int xStart = Math.max(originX, chunkStartX);
                int xEnd = Math.min(originX + CAVE_SIZE - 1, chunkStartX + 15);
                int zStart = Math.max(wzMin, chunkStartZ);
                int zEnd = Math.min(wzMax, chunkStartZ + 15);

                for (int wz = zStart; wz <= zEnd; wz++) {
                    int imgY = wz - originZ;
                    int rowBase = imgY * CAVE_SIZE;
                    for (int wx = xStart; wx <= xEnd; wx++) {
                        int imgX = wx - originX;
                        targetPixels[rowBase + imgX] = MapColorSampler.sampleCaveColumnAbgr(world, chunk, wx, wz, playerY, MUTABLE_POS);
                    }
                }
            }
        }
    }

    private static void uploadCaveTexture(MinecraftClient client) {
        if (caveTexture == null) {
            NativeImage img = new NativeImage(CAVE_SIZE, CAVE_SIZE, false);
            copyIntArrayToImage(CAVE_PIXELS, CAVE_SIZE, img);
            caveTexture = new NativeImageBackedTexture(img);
            caveTexture.setFilter(false, false);
            caveTextureId = client.getTextureManager().registerDynamicTexture("pokestonks_map_cave", caveTexture);
        } else {
            NativeImage img = caveTexture.getImage();
            if (img != null) {
                copyIntArrayToImage(CAVE_PIXELS, CAVE_SIZE, img);
                caveTexture.upload();
            }
        }
    }

    private static int ColorHelperAbgrDarkCave() {
        return 0xFF1A1410; // ABGR sombre
    }

    public static Identifier getCaveTexture(MinecraftClient client) {
        if (!caveValid && client != null && client.world != null && client.player != null) {
            updateCaveSliceSync(client);
        }
        return caveTextureId;
    }

    public static int getCaveOriginX() {
        return caveOriginX;
    }

    public static int getCaveOriginZ() {
        return caveOriginZ;
    }

    private static void enqueueChunk(int cx, int cz) {
        long key = ChunkPos.toLong(cx, cz);
        if (PENDING_CHUNK_SET.add(key)) {
            PENDING_CHUNKS.addLast(key);
        }
    }

    private static void enqueueNearbyChunks(MinecraftClient client, int chunkRadius) {
        if (client.player == null || client.world == null) return;
        int pcx = client.player.getChunkPos().x;
        int pcz = client.player.getChunkPos().z;
        for (int dz = -chunkRadius; dz <= chunkRadius; dz++) {
            for (int dx = -chunkRadius; dx <= chunkRadius; dx++) {
                enqueueChunk(pcx + dx, pcz + dz);
            }
        }
    }

    private static void enqueueLoadedChunksAroundPlayer(MinecraftClient client, boolean onlyUnmapped) {
        if (client == null || client.player == null || client.world == null) return;
        int pcx = client.player.getChunkPos().x;
        int pcz = client.player.getChunkPos().z;
        int radius = Math.min(14, client.options.getClampedViewDistance() + 1);
        for (int dz = -radius; dz <= radius; dz++) {
            for (int dx = -radius; dx <= radius; dx++) {
                int cx = pcx + dx;
                int cz = pcz + dz;
                WorldChunk chunk = client.world.getChunkManager().getWorldChunk(cx, cz);
                if (chunk == null || chunk.isEmpty()) continue;

                if (onlyUnmapped) {
                    int startX = cx << 4;
                    int startZ = cz << 4;
                    int rx = Math.floorDiv(startX, REGION_SIZE);
                    int rz = Math.floorDiv(startZ, REGION_SIZE);
                    long rKey = packRegionKey(rx, rz);
                    RegionTile tile = REGIONS.get(rKey);
                    if (tile == null) {
                        tile = getOrLoadRegion(rx, rz, true);
                    }
                    if (tile != null) {
                        int localRx = startX & REGION_MASK;
                        int localRz = startZ & REGION_MASK;
                        int centerPix = tile.surfacePixels[(localRz + 8) * REGION_SIZE + (localRx + 8)];
                        if (centerPix != 0) {
                            continue;
                        }
                    }
                }
                enqueueChunk(cx, cz);
            }
        }
    }

    private static void sampleAndWriteChunk(ClientWorld world, WorldChunk chunk) {
        int startX = chunk.getPos().getStartX();
        int startZ = chunk.getPos().getStartZ();
        int rx = Math.floorDiv(startX, REGION_SIZE);
        int rz = Math.floorDiv(startZ, REGION_SIZE);

        RegionTile tile = getOrLoadRegion(rx, rz, true);
        if (tile == null) {
            tile = new RegionTile(rx, rz);
            REGIONS.put(packRegionKey(rx, rz), tile);
            KNOWN_DISK_REGIONS.add(packRegionKey(rx, rz));
        }

        boolean contours = GtsConfig.get().map != null && GtsConfig.get().map.showTopographyContours;

        int localRx = startX & REGION_MASK;
        int localRz = startZ & REGION_MASK;

        // Passe 1 : collecte hauteur & couleur brute pour les 16x16 colonnes
        int[] rawRgb = new int[256];
        for (int lz = 0; lz < 16; lz++) {
            int wz = startZ + lz;
            int pixZ = localRz + lz;
            int rowBase = pixZ * REGION_SIZE;
            for (int lx = 0; lx < 16; lx++) {
                int wx = startX + lx;
                int pixX = localRx + lx;
                MapColorSampler.sampleSurfaceColumn(world, chunk, wx, wz, MUTABLE_POS, SAMPLE_TMP);
                rawRgb[(lz << 4) | lx] = SAMPLE_TMP.rgb;
                tile.heights[rowBase + pixX] = SAMPLE_TMP.y;
            }
        }

        // Passe 1b : échantillonnage biome par bloc 4x4 (résolution native Minecraft)
        boolean biomeChanged = false;
        for (int bz = 0; bz < 16; bz += 4) {
            int wz = startZ + bz + 2;
            for (int bx = 0; bx < 16; bx += 4) {
                int wx = startX + bx + 2;
                short sampleY = tile.heights[(localRz + bz + 2) * REGION_SIZE + (localRx + bx + 2)];
                MUTABLE_POS.set(wx, sampleY, wz);
                int biomeCol = MapColorSampler.sampleBiomeColorAbgr(world, MUTABLE_POS);
                for (int dz = 0; dz < 4; dz++) {
                    int rowBase = (localRz + bz + dz) * REGION_SIZE + localRx + bx;
                    for (int dx = 0; dx < 4; dx++) {
                        if (tile.biomePixels[rowBase + dx] != biomeCol) {
                            tile.biomePixels[rowBase + dx] = biomeCol;
                            biomeChanged = true;
                        }
                    }
                }
            }
        }

        // Passe 2 : applique l'ombrage 3D du relief avec le voisin Nord (z-1) et Ouest (x-1)
        boolean surfaceChanged = false;
        for (int lz = 0; lz < 16; lz++) {
            int pixZ = localRz + lz;
            int rowBase = pixZ * REGION_SIZE;
            for (int lx = 0; lx < 16; lx++) {
                int pixX = localRx + lx;
                int idx = rowBase + pixX;
                int y = tile.heights[idx];

                int northY = (pixZ > 0) ? tile.heights[(pixZ - 1) * REGION_SIZE + pixX] : getHeightAt(startX + lx, startZ + lz - 1);
                int westY = (pixX > 0) ? tile.heights[rowBase + (pixX - 1)] : getHeightAt(startX + lx - 1, startZ + lz);

                int newCol = MapColorSampler.applyHillshadeAndFormatAbgr(
                        rawRgb[(lz << 4) | lx],
                        y,
                        northY,
                        westY,
                        contours,
                        false
                );
                if (tile.surfacePixels[idx] != newCol) {
                    tile.surfacePixels[idx] = newCol;
                    surfaceChanged = true;
                }
            }
        }

        if (surfaceChanged || biomeChanged) {
            tile.updateChunkPixelsInTextures(localRx, localRz, surfaceChanged, biomeChanged);
            if (surfaceChanged) {
                tile.surfaceGpuDirty = true;
                tile.diskDirty = true;
            }
            if (biomeChanged) {
                tile.biomeGpuDirty = true;
            }
        }
        tile.lastAccessMs = System.currentTimeMillis();
    }

    public static RegionTile getOrLoadRegion(int rx, int rz, boolean loadFromDisk) {
        long key = packRegionKey(rx, rz);
        RegionTile tile = REGIONS.get(key);
        if (tile != null) {
            tile.lastAccessMs = System.currentTimeMillis();
            return tile;
        }
        if (!loadFromDisk || currentWorldKey.isEmpty() || currentDimKey.isEmpty()) {
            return null;
        }
        if (!KNOWN_DISK_REGIONS.isEmpty() && !KNOWN_DISK_REGIONS.contains(key)) {
            return null;
        }
        Path file = getRegionFilePath(rx, rz);
        if (!Files.exists(file)) {
            return null;
        }

        tile = new RegionTile(rx, rz);
        try (InputStream in = Files.newInputStream(file);
             NativeImage img = NativeImage.read(in)) {
            int w = Math.min(REGION_SIZE, img.getWidth());
            int h = Math.min(REGION_SIZE, img.getHeight());
            for (int y = 0; y < h; y++) {
                int base = y * REGION_SIZE;
                for (int x = 0; x < w; x++) {
                    tile.surfacePixels[base + x] = img.getColor(x, y);
                }
            }
            tile.surfaceGpuDirty = true;
            REGIONS.put(key, tile);
            KNOWN_DISK_REGIONS.add(key);
            return tile;
        } catch (IOException e) {
            GtsTrackerClient.LOGGER.warn("[PokéStonks Map] Impossible de charger région {}", file, e);
            return null;
        }
    }

    public static int getHeightAt(int blockX, int blockZ) {
        int rx = Math.floorDiv(blockX, REGION_SIZE);
        int rz = Math.floorDiv(blockZ, REGION_SIZE);
        RegionTile tile = REGIONS.get(packRegionKey(rx, rz));
        if (tile == null) {
            return Short.MIN_VALUE;
        }
        int lx = blockX & REGION_MASK;
        int lz = blockZ & REGION_MASK;
        return tile.heights[lz * REGION_SIZE + lx];
    }

    public static void flushAllToDisk(boolean asyncOnly) {
        if (currentWorldKey.isEmpty() || currentDimKey.isEmpty()) {
            return;
        }
        for (RegionTile tile : REGIONS.values()) {
            if (!tile.diskDirty) continue;
            tile.diskDirty = false;
            final int[] snapshot = tile.surfacePixels.clone();
            final Path targetFile = getRegionFilePath(tile.rx, tile.rz);
            KNOWN_DISK_REGIONS.add(packRegionKey(tile.rx, tile.rz));

            Runnable saveTask = () -> writeRegionPngSync(snapshot, targetFile);
            if (asyncOnly) {
                IO_EXECUTOR.execute(saveTask);
            } else {
                IO_EXECUTOR.execute(saveTask);
            }
        }
    }

    private static void writeRegionPngSync(int[] abgrPixels, Path targetFile) {
        try {
            Path dir = targetFile.getParent();
            if (dir != null && !Files.exists(dir)) {
                Files.createDirectories(dir);
            }
            Path tmpFile = targetFile.resolveSibling(targetFile.getFileName().toString() + ".tmp");
            try (NativeImage img = new NativeImage(REGION_SIZE, REGION_SIZE, false)) {
                copyIntArrayToImage(abgrPixels, REGION_SIZE, img);
                img.writeTo(tmpFile);
            }
            Files.move(tmpFile, targetFile, StandardCopyOption.REPLACE_EXISTING);
        } catch (Throwable t) {
            GtsTrackerClient.LOGGER.warn("[PokéStonks Map] Erreur sauvegarde PNG {}", targetFile, t);
        }
    }

    private static void copyIntArrayToImage(int[] srcAbgr, int stride, NativeImage dst) {
        if (srcAbgr == null || dst == null || stride <= 0) return;
        int maxW = Math.min(stride, dst.getWidth());
        int maxH = Math.min(srcAbgr.length / stride, dst.getHeight());
        for (int y = 0; y < maxH; y++) {
            int rowBase = y * stride;
            for (int x = 0; x < maxW; x++) {
                dst.setColor(x, y, srcAbgr[rowBase + x]);
            }
        }
    }

    private static void trimRegionCache(MinecraftClient client) {
        if (REGIONS.size() <= MAX_LOADED_REGIONS) return;
        long now = System.currentTimeMillis();
        Iterator<Map.Entry<Long, RegionTile>> it = REGIONS.entrySet().iterator();
        while (it.hasNext() && REGIONS.size() > MAX_LOADED_REGIONS) {
            Map.Entry<Long, RegionTile> e = it.next();
            RegionTile tile = e.getValue();
            if (!tile.diskDirty && (now - tile.lastAccessMs) > 60_000L) {
                tile.destroyTextures(client);
                it.remove();
            }
        }
    }

    public static void clearCurrentDimensionMap(MinecraftClient client) {
        clearMemoryOnly(client);
        KNOWN_DISK_REGIONS.clear();
        if (!currentWorldKey.isEmpty() && !currentDimKey.isEmpty()) {
            Path dir = getDimensionDir();
            if (Files.exists(dir)) {
                try (DirectoryStream<Path> ds = Files.newDirectoryStream(dir, "*.png")) {
                    for (Path p : ds) {
                        Files.deleteIfExists(p);
                    }
                } catch (IOException ignored) {
                }
            }
        }
        enqueueLoadedChunksAroundPlayer(client, false);
    }

    private static void clearMemoryOnly(MinecraftClient client) {
        PENDING_CHUNKS.clear();
        PENDING_CHUNK_SET.clear();
        KNOWN_DISK_REGIONS.clear();
        if (client != null) {
            for (RegionTile tile : REGIONS.values()) {
                tile.destroyTextures(client);
            }
            if (caveTextureId != null) {
                try {
                    client.getTextureManager().destroyTexture(caveTextureId);
                } catch (Throwable ignored) {
                }
                caveTextureId = null;
                caveTexture = null;
            }
        }
        REGIONS.clear();
        caveValid = false;
        caveScanInProgress = false;
        caveRowCursor = 0;
        caveLastPlayerX = Integer.MIN_VALUE;
        caveLastPlayerY = Integer.MIN_VALUE;
        caveLastPlayerZ = Integer.MIN_VALUE;
    }

    private static void resetSessionState(MinecraftClient client) {
        clearMemoryOnly(client);
        currentWorldKey = "";
        currentDimKey = "";
        tickCounter = 0;
    }

    private static void scanDiskRegionsIndex() {
        KNOWN_DISK_REGIONS.clear();
        Path dir = getDimensionDir();
        if (!Files.exists(dir)) {
            return;
        }
        try (DirectoryStream<Path> ds = Files.newDirectoryStream(dir, "r.*.*.png")) {
            for (Path p : ds) {
                String fn = p.getFileName().toString();
                Matcher m = REGION_FILE_PATTERN.matcher(fn);
                if (m.matches()) {
                    int rx = Integer.parseInt(m.group(1));
                    int rz = Integer.parseInt(m.group(2));
                    KNOWN_DISK_REGIONS.add(packRegionKey(rx, rz));
                }
            }
        } catch (Exception ignored) {
        }
    }

    public static int getExploredRegionCount() {
        Set<Long> merged = new HashSet<>(KNOWN_DISK_REGIONS);
        merged.addAll(REGIONS.keySet());
        return merged.size();
    }

    public static String getCurrentWorldKey() {
        return currentWorldKey;
    }

    public static String getCurrentDimensionRawId() {
        return currentDimRawId;
    }

    public static String getCurrentDimensionDisplayName() {
        if (currentDimRawId.contains("the_nether")) return "Nether";
        if (currentDimRawId.contains("the_end")) return "End";
        if (currentDimRawId.contains("donjon")) return "Donjon";
        String sub = PokeStonksPlayerTracker.getCurrentSubServerName();
        if (sub != null && !sub.isEmpty()) {
            return sub;
        }
        return "Surface";
    }

    private static Path getDimensionDir() {
        return MAP_ROOT_DIR.resolve(currentWorldKey).resolve(currentDimKey);
    }

    private static Path getRegionFilePath(int rx, int rz) {
        return getDimensionDir().resolve("r." + rx + "." + rz + ".png");
    }

    private static String computeWorldKey(MinecraftClient client) {
        String base;
        ServerInfo entry = client.getCurrentServerEntry();
        if (entry != null && entry.address != null && !entry.address.isBlank()) {
            base = entry.address;
        } else {
            IntegratedServer integrated = client.getServer();
            if (integrated != null && integrated.getSaveProperties() != null) {
                base = "sp_" + integrated.getSaveProperties().getLevelName();
            } else {
                base = "singleplayer";
            }
        }
        String sub = PokeStonksPlayerTracker.getCurrentSubServerName();
        if (sub != null && !sub.isBlank()) {
            base = base + "__" + sub;
        }
        return sanitizeSegment(base);
    }

    private static String sanitizeSegment(String raw) {
        if (raw == null || raw.isBlank()) return "default";
        return raw.toLowerCase(java.util.Locale.ROOT).replaceAll("[^a-z0-9._-]+", "_");
    }

    public static long packRegionKey(int rx, int rz) {
        return ChunkPos.toLong(rx, rz);
    }
}
