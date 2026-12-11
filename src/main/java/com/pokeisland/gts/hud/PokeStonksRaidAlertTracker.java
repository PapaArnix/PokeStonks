package com.pokeisland.gts.hud;

import com.pokeisland.gts.client.GtsConfig;
import com.pokeisland.gts.map.MapRaidCrystalTracker;
import com.pokeisland.gts.map.MapRaidCrystalTracker.RaidCrystalMarker;
import com.pokeisland.gts.map.WorldMapStore;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.sound.PositionedSoundInstance;
import net.minecraft.sound.SoundEvents;
import net.minecraft.text.Text;
import net.minecraft.util.math.BlockPos;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Détecteur de proximité client pour les Cristaux d'Antre de Raid :
 * déclenche une alerte HUD style GTS + un signal sonore cristallin,
 * avec direction, distance en temps réel, Tier et infos du Pokémon Boss.
 */
public final class PokeStonksRaidAlertTracker {

    public record ActiveRaidAlert(
            BlockPos pos,
            RaidCrystalMarker marker,
            long createdAtMs,
            long lastSeenAtMs
    ) {}

    private static final long ALERT_DURATION_MS = 12_000L;
    private static final long PRIORITY_ALERT_DURATION_MS = 25_000L;
    private static final long CRYSTAL_DEDUP_MS = 300_000L;
    private static final int MAX_ACTIVE_ALERTS = 3;

    public static boolean isPriorityBossRaid(RaidCrystalMarker rc) {
        if (rc == null || rc.tier() != 4 || rc.bossName() == null || rc.bossName().isBlank()) {
            return false;
        }
        String norm = Normalizer.normalize(rc.bossName(), Normalizer.Form.NFD)
                .replaceAll("\\p{M}+", "")
                .toLowerCase(Locale.ROOT);
        return norm.contains("ectoplasma")
                || norm.contains("gengar")
                || norm.contains("alakazam")
                || norm.contains("makogneur")
                || norm.contains("mackogneur")
                || norm.contains("machamp");
    }

    private static final Map<BlockPos, Long> NOTIFIED_CRYSTALS = new HashMap<>();
    private static final List<ActiveRaidAlert> ACTIVE_ALERTS = new ArrayList<>();
    private static String lastContextKey = "";
    private static int tickDiv = 0;

    private PokeStonksRaidAlertTracker() {}

    public static void clear() {
        NOTIFIED_CRYSTALS.clear();
        ACTIVE_ALERTS.clear();
        lastContextKey = "";
    }

    public static void tick(MinecraftClient client) {
        if (++tickDiv % 10 != 0) {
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
            NOTIFIED_CRYSTALS.clear();
            ACTIVE_ALERTS.clear();
            lastContextKey = contextKey;
        }

        GtsConfig cfg = GtsConfig.get();
        cfg.ensureLayoutsInitialized();
        if (!cfg.raidAlertLayout.enabled || !cfg.map.alertRaid) {
            if (!ACTIVE_ALERTS.isEmpty()) {
                ACTIVE_ALERTS.clear();
            }
            return;
        }

        long now = System.currentTimeMillis();
        List<RaidCrystalMarker> crystals = MapRaidCrystalTracker.getRaidCrystals(client);
        Map<BlockPos, RaidCrystalMarker> liveByPos = new HashMap<>();

        for (RaidCrystalMarker rc : crystals) {
            if (!rc.inLoadedChunk()) {
                continue;
            }
            BlockPos pos = new BlockPos(rc.x(), rc.y(), rc.z());
            liveByPos.put(pos, rc);

            Long prev = NOTIFIED_CRYSTALS.get(pos);
            if (prev == null || (now - prev) > CRYSTAL_DEDUP_MS) {
                NOTIFIED_CRYSTALS.put(pos, now);
                boolean priority = isPriorityBossRaid(rc);
                ACTIVE_ALERTS.add(0, new ActiveRaidAlert(pos, rc, now, now));
                ACTIVE_ALERTS.sort(Comparator
                        .comparing((ActiveRaidAlert a) -> !isPriorityBossRaid(a.marker()))
                        .thenComparing(Comparator.comparingInt((ActiveRaidAlert a) -> a.marker().tier()).reversed()));
                while (ACTIVE_ALERTS.size() > MAX_ACTIVE_ALERTS) {
                    ACTIVE_ALERTS.remove(ACTIVE_ALERTS.size() - 1);
                }
                if (priority) {
                    notifyPriorityChat(client, rc);
                }
                if (cfg.map.alertSound && client.getSoundManager() != null) {
                    if (priority) {
                        playPriorityRaidSound(client);
                    } else {
                        playRaidSound(client);
                    }
                }
            }
        }

        for (int i = ACTIVE_ALERTS.size() - 1; i >= 0; i--) {
            ActiveRaidAlert al = ACTIVE_ALERTS.get(i);
            RaidCrystalMarker live = liveByPos.get(al.pos());
            long age = now - al.createdAtMs();
            long maxAge = isPriorityBossRaid(al.marker()) ? PRIORITY_ALERT_DURATION_MS : ALERT_DURATION_MS;
            if (live != null) {
                ACTIVE_ALERTS.set(i, new ActiveRaidAlert(al.pos(), live, al.createdAtMs(), now));
                if (age > maxAge) {
                    ACTIVE_ALERTS.remove(i);
                }
            } else if ((now - al.lastSeenAtMs()) > 2000L || age > maxAge) {
                ACTIVE_ALERTS.remove(i);
            }
        }

        if (tickDiv % 120 == 0 && !NOTIFIED_CRYSTALS.isEmpty()) {
            Iterator<Map.Entry<BlockPos, Long>> it = NOTIFIED_CRYSTALS.entrySet().iterator();
            while (it.hasNext()) {
                if ((now - it.next().getValue()) > CRYSTAL_DEDUP_MS) {
                    it.remove();
                }
            }
        }
    }

    public static List<ActiveRaidAlert> getActiveAlerts() {
        return ACTIVE_ALERTS;
    }

    private static void playRaidSound(MinecraftClient client) {
        try {
            client.getSoundManager().play(
                    PositionedSoundInstance.master(SoundEvents.BLOCK_AMETHYST_BLOCK_CHIME, 1.15f, 0.7f)
            );
        } catch (Throwable ignored) {
        }
    }

    private static void playPriorityRaidSound(MinecraftClient client) {
        try {
            client.getSoundManager().play(
                    PositionedSoundInstance.master(SoundEvents.ENTITY_PLAYER_LEVELUP, 1.25f, 0.85f)
            );
            client.getSoundManager().play(
                    PositionedSoundInstance.master(SoundEvents.BLOCK_AMETHYST_BLOCK_CHIME, 1.45f, 0.9f)
            );
        } catch (Throwable ignored) {
        }
    }

    private static void notifyPriorityChat(MinecraftClient client, RaidCrystalMarker rc) {
        if (client.player == null) return;
        int dist = (int) Math.round(Math.hypot(
                (rc.x() + 0.5) - client.player.getX(),
                (rc.z() + 0.5) - client.player.getZ()));
        String boss = (rc.bossName() == null || rc.bossName().isBlank()) ? "Boss" : rc.bossName();
        client.player.sendMessage(Text.literal(
                "§6★ §d[PokéStonks] §lRAID PRIORITAIRE T4 " + boss
                        + " §e(" + rc.x() + ", " + rc.y() + ", " + rc.z() + " · " + dist + "m)"),
                false);
    }
}
