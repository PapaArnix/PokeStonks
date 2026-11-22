package com.pokeisland.gts.hud;

import com.pokeisland.gts.client.GtsConfig;
import com.pokeisland.gts.map.MapEntityRadar;
import com.pokeisland.gts.map.MapEntityRadar.EntityKind;
import com.pokeisland.gts.map.MapEntityRadar.RadarEntity;
import com.pokeisland.gts.map.WorldMapStore;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.sound.PositionedSoundInstance;
import net.minecraft.item.ItemStack;
import net.minecraft.sound.SoundEvents;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Détecteur de proximité client pour les Pokémon Shiny, Légendaires et cibles de Chasse Pokémon :
 * déclenche une alerte HUD style GTS + un signal sonore discret, avec direction et distance en temps réel.
 */
public final class PokeStonksRadarAlertTracker {

    public enum AlertType {
        SHINY_LEGENDARY,
        SHINY,
        LEGENDARY,
        WISHLIST,
        HUNT
    }

    public record ActiveRadarAlert(
            UUID entityUuid,
            AlertType type,
            String header,
            String name,
            String subtitle,
            int accentColor,
            ItemStack icon,
            double x,
            double y,
            double z,
            long createdAtMs,
            long lastSeenAtMs
    ) {}

    private static final long ALERT_DURATION_MS = 12_000L;
    private static final long ENTITY_DEDUP_MS = 300_000L;
    private static final int MAX_ACTIVE_ALERTS = 3;

    private static final Map<UUID, Long> NOTIFIED_ENTITIES = new HashMap<>();
    private static final List<ActiveRadarAlert> ACTIVE_ALERTS = new ArrayList<>();
    private static String lastContextKey = "";
    private static int tickDiv = 0;

    private PokeStonksRadarAlertTracker() {}

    public static void clear() {
        NOTIFIED_ENTITIES.clear();
        ACTIVE_ALERTS.clear();
        lastContextKey = "";
    }

    public static void tick(MinecraftClient client) {
        if (++tickDiv % 5 != 0) {
            return;
        }
        if (client == null || client.player == null || client.world == null) {
            if (!ACTIVE_ALERTS.isEmpty()) {
                ACTIVE_ALERTS.clear();
            }
            return;
        }

        String contextKey = WorldMapStore.getCurrentWorldKey() + "|" + WorldMapStore.getCurrentDimensionRawId();
        if (!contextKey.equals(lastContextKey)) {
            NOTIFIED_ENTITIES.clear();
            ACTIVE_ALERTS.clear();
            lastContextKey = contextKey;
        }

        GtsConfig cfg = GtsConfig.get();
        cfg.ensureLayoutsInitialized();
        if (!cfg.radarAlertLayout.enabled) {
            if (!ACTIVE_ALERTS.isEmpty()) {
                ACTIVE_ALERTS.clear();
            }
            return;
        }

        GtsConfig.MapSettings mapCfg = cfg.map;
        if (!mapCfg.alertShiny && !mapCfg.alertLegendary && !mapCfg.alertHunt && !mapCfg.alertWishlist) {
            ACTIVE_ALERTS.clear();
            return;
        }

        long now = System.currentTimeMillis();
        List<RadarEntity> entities = MapEntityRadar.getEntities(client, null);
        Map<UUID, RadarEntity> liveByUuid = new HashMap<>();

        for (RadarEntity ent : entities) {
            if (ent.uuid() == null) continue;
            AlertType type = classifyAlert(ent, mapCfg);
            if (type == null) continue;

            liveByUuid.put(ent.uuid(), ent);
            Long prev = NOTIFIED_ENTITIES.get(ent.uuid());
            if (prev == null || (now - prev) > ENTITY_DEDUP_MS) {
                NOTIFIED_ENTITIES.put(ent.uuid(), now);
                ActiveRadarAlert created = buildAlert(ent, type, now);
                ACTIVE_ALERTS.add(0, created);
                ACTIVE_ALERTS.sort(Comparator.comparingInt(a -> priorityOf(a.type())));
                while (ACTIVE_ALERTS.size() > MAX_ACTIVE_ALERTS) {
                    ACTIVE_ALERTS.remove(ACTIVE_ALERTS.size() - 1);
                }
                if (mapCfg.alertSound && client.getSoundManager() != null) {
                    playAlertSound(client, type);
                }
            }
        }

        // Met à jour positions/délais et purge alertes expirées ou capturées
        for (int i = ACTIVE_ALERTS.size() - 1; i >= 0; i--) {
            ActiveRadarAlert al = ACTIVE_ALERTS.get(i);
            RadarEntity live = liveByUuid.get(al.entityUuid());
            long age = now - al.createdAtMs();
            if (live != null) {
                ACTIVE_ALERTS.set(i, new ActiveRadarAlert(
                        al.entityUuid(), al.type(), al.header(), al.name(), al.subtitle(),
                        al.accentColor(), al.icon(),
                        live.x(), live.y(), live.z(),
                        al.createdAtMs(), now
                ));
                if (age > ALERT_DURATION_MS) {
                    ACTIVE_ALERTS.remove(i);
                }
            } else {
                if ((now - al.lastSeenAtMs()) > 1500L || age > ALERT_DURATION_MS) {
                    ACTIVE_ALERTS.remove(i);
                }
            }
        }

        // Purge périodique du cache de déduplication
        if (tickDiv % 120 == 0 && !NOTIFIED_ENTITIES.isEmpty()) {
            Iterator<Map.Entry<UUID, Long>> it = NOTIFIED_ENTITIES.entrySet().iterator();
            while (it.hasNext()) {
                if ((now - it.next().getValue()) > ENTITY_DEDUP_MS) {
                    it.remove();
                }
            }
        }
    }

    public static List<ActiveRadarAlert> getActiveAlerts() {
        return ACTIVE_ALERTS;
    }

    public static String formatRelativeDirection(double dx, double dz) {
        double deg = Math.toDegrees(Math.atan2(dz, dx));
        // En Minecraft : -Z = Nord (-90°), +X = Est (0°), +Z = Sud (+90°), -X = Ouest (±180°)
        if (deg >= -22.5 && deg < 22.5) return "E";
        if (deg >= 22.5 && deg < 67.5) return "SE";
        if (deg >= 67.5 && deg < 112.5) return "S";
        if (deg >= 112.5 && deg < 157.5) return "SO";
        if (deg >= -67.5 && deg < -22.5) return "NE";
        if (deg >= -112.5 && deg < -67.5) return "N";
        if (deg >= -157.5 && deg < -112.5) return "NO";
        return "O";
    }

    private static AlertType classifyAlert(RadarEntity ent, GtsConfig.MapSettings mapCfg) {
        AlertType primary = switch (ent.kind()) {
            case POKEMON_SHINY_LEGENDARY -> (mapCfg.alertShiny || mapCfg.alertLegendary) ? AlertType.SHINY_LEGENDARY : null;
            case POKEMON_SHINY -> mapCfg.alertShiny ? AlertType.SHINY : null;
            case POKEMON_LEGENDARY -> mapCfg.alertLegendary ? AlertType.LEGENDARY : null;
            default -> null;
        };
        if (primary != null) {
            return primary;
        }
        if (ent.wishlisted() && mapCfg.alertWishlist) {
            return AlertType.WISHLIST;
        }
        if (ent.huntTarget() && mapCfg.alertHunt) {
            return AlertType.HUNT;
        }
        return null;
    }

    private static ActiveRadarAlert buildAlert(RadarEntity ent, AlertType type, long now) {
        String header;
        int color;
        switch (type) {
            case SHINY_LEGENDARY -> {
                header = "✦★ SHINY LÉGENDAIRE !";
                color = 0xFFFFE74B;
            }
            case SHINY -> {
                header = "✦ SHINY DÉTECTÉ !";
                color = 0xFFFFE74B;
            }
            case LEGENDARY -> {
                header = "★ LÉGENDAIRE PROCHE !";
                color = 0xFFC084FC;
            }
            case WISHLIST -> {
                header = "♥ WISHLIST DÉTECTÉ !";
                color = 0xFFF472B6;
            }
            default -> {
                header = "◆ CIBLE CHASSE !";
                color = 0xFFFB923C;
            }
        }
        return new ActiveRadarAlert(
                ent.uuid(),
                type,
                header,
                ent.name(),
                ent.subtitle(),
                color,
                ent.pokemonIcon(),
                ent.x(),
                ent.y(),
                ent.z(),
                now,
                now
        );
    }

    private static int priorityOf(AlertType t) {
        return switch (t) {
            case SHINY_LEGENDARY -> 0;
            case SHINY -> 1;
            case LEGENDARY -> 2;
            case WISHLIST -> 3;
            case HUNT -> 4;
        };
    }

    private static void playAlertSound(MinecraftClient client, AlertType type) {
        try {
            switch (type) {
                case SHINY_LEGENDARY, LEGENDARY ->
                        client.getSoundManager().play(PositionedSoundInstance.master(SoundEvents.ENTITY_PLAYER_LEVELUP, 1.25f, 0.6f));
                case SHINY ->
                        client.getSoundManager().play(PositionedSoundInstance.master(SoundEvents.ENTITY_EXPERIENCE_ORB_PICKUP, 1.5f, 0.75f));
                case WISHLIST ->
                        client.getSoundManager().play(PositionedSoundInstance.master(SoundEvents.ENTITY_EXPERIENCE_ORB_PICKUP, 1.35f, 0.72f));
                case HUNT ->
                        client.getSoundManager().play(PositionedSoundInstance.master(SoundEvents.ENTITY_EXPERIENCE_ORB_PICKUP, 1.15f, 0.6f));
            }
        } catch (Throwable ignored) {
        }
    }
}
