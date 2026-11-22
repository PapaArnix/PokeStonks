package com.pokeisland.gts.map;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.reflect.TypeToken;
import com.pokeisland.gts.client.GtsConfig;
import com.pokeisland.gts.client.GtsTrackerClient;
import com.pokeisland.gts.map.Waypoint.WaypointIcon;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.text.Text;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.lang.reflect.Type;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Gestionnaire persistant des Waypoints dans config/gts-chart-tracker/map/waypoints.json.
 * Gère également la création automatique d'un waypoint de mort.
 */
public final class WaypointManager {

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final Path WAYPOINTS_FILE = FabricLoader.getInstance()
            .getConfigDir()
            .resolve("gts-chart-tracker")
            .resolve("map")
            .resolve("waypoints.json");
    private static final DateTimeFormatter TIME_FMT = DateTimeFormatter.ofPattern("HH:mm");

    private static final CopyOnWriteArrayList<Waypoint> WAYPOINTS = new CopyOnWriteArrayList<>();
    private static boolean loaded = false;
    private static boolean wasDeadLastTick = false;

    private WaypointManager() {}

    public static void load() {
        loaded = true;
        WAYPOINTS.clear();
        try {
            if (!Files.exists(WAYPOINTS_FILE)) {
                return;
            }
            Type listType = new TypeToken<List<Waypoint>>() {}.getType();
            try (Reader reader = Files.newBufferedReader(WAYPOINTS_FILE, StandardCharsets.UTF_8)) {
                List<Waypoint> list = GSON.fromJson(reader, listType);
                if (list != null) {
                    for (Waypoint wp : list) {
                        if (wp != null) {
                            if (wp.id == null || wp.id.isBlank()) {
                                wp.id = java.util.UUID.randomUUID().toString();
                            }
                            WAYPOINTS.add(wp);
                        }
                    }
                }
            }
        } catch (Exception e) {
            GtsTrackerClient.LOGGER.error("[PokéStonks Map] Erreur chargement waypoints.json", e);
        }
    }

    public static void save() {
        try {
            Path parent = WAYPOINTS_FILE.getParent();
            if (parent != null && !Files.exists(parent)) {
                Files.createDirectories(parent);
            }
            try (Writer writer = Files.newBufferedWriter(WAYPOINTS_FILE, StandardCharsets.UTF_8)) {
                GSON.toJson(new ArrayList<>(WAYPOINTS), writer);
            }
        } catch (IOException e) {
            GtsTrackerClient.LOGGER.error("[PokéStonks Map] Erreur sauvegarde waypoints.json", e);
        }
    }

    private static void ensureLoaded() {
        if (!loaded) {
            load();
        }
    }

    public static List<Waypoint> getAll() {
        ensureLoaded();
        return Collections.unmodifiableList(new ArrayList<>(WAYPOINTS));
    }

    /**
     * Retourne les waypoints correspondant au monde/sous-serveur et à la dimension actuels.
     */
    public static List<Waypoint> getForCurrentDimension() {
        ensureLoaded();
        String curWorld = WorldMapStore.getCurrentWorldKey();
        String curDim = WorldMapStore.getCurrentDimensionRawId();
        List<Waypoint> out = new ArrayList<>();
        for (Waypoint wp : WAYPOINTS) {
            if (matchesContext(wp, curWorld, curDim)) {
                out.add(wp);
            }
        }
        return out;
    }

    private static boolean matchesContext(Waypoint wp, String curWorld, String curDim) {
        boolean dimMatch = wp.dimension == null || wp.dimension.isBlank() || wp.dimension.equals(curDim);
        if (!dimMatch) {
            return false;
        }
        if (wp.worldKey == null || wp.worldKey.isBlank() || curWorld == null || curWorld.isBlank()) {
            return true;
        }
        return wp.worldKey.equals(curWorld);
    }

    public static void add(Waypoint wp) {
        if (wp == null) return;
        ensureLoaded();
        WAYPOINTS.add(wp);
        save();
    }

    public static void update(Waypoint updated) {
        if (updated == null || updated.id == null) return;
        ensureLoaded();
        for (int i = 0; i < WAYPOINTS.size(); i++) {
            if (updated.id.equals(WAYPOINTS.get(i).id)) {
                WAYPOINTS.set(i, updated);
                save();
                return;
            }
        }
        WAYPOINTS.add(updated);
        save();
    }

    public static void remove(String id) {
        if (id == null) return;
        ensureLoaded();
        WAYPOINTS.removeIf(w -> id.equals(w.id));
        save();
    }

    public static void tick(MinecraftClient client) {
        if (client == null || client.player == null || client.world == null) {
            wasDeadLastTick = false;
            return;
        }
        ClientPlayerEntity player = client.player;
        boolean deadNow = player.isDead() || player.getHealth() <= 0.0f;
        if (deadNow && !wasDeadLastTick) {
            GtsConfig cfg = GtsConfig.get();
            cfg.ensureLayoutsInitialized();
            if (cfg.map.autoDeathWaypoint) {
                int dx = (int) Math.floor(player.getX());
                int dy = (int) Math.floor(player.getY());
                int dz = (int) Math.floor(player.getZ());
                String timeStr = LocalTime.now().format(TIME_FMT);
                String name = "Mort (" + timeStr + ")";
                Waypoint wp = new Waypoint(
                        name,
                        dx,
                        dy,
                        dz,
                        0xF87171,
                        WaypointIcon.SKULL,
                        WorldMapStore.getCurrentWorldKey(),
                        WorldMapStore.getCurrentDimensionRawId(),
                        true,
                        true,
                        true
                );
                add(wp);
                player.sendMessage(Text.literal("§6[PokéStonks] §cPoint de mort enregistré en §f" + dx + ", " + dy + ", " + dz), false);
            }
        }
        wasDeadLastTick = deadNow;
    }
}
