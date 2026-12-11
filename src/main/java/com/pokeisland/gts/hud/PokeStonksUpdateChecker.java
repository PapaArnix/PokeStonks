package com.pokeisland.gts.hud;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.MinecraftClient;
import net.minecraft.text.ClickEvent;
import net.minecraft.text.HoverEvent;
import net.minecraft.text.MutableText;
import net.minecraft.text.Style;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;

/**
 * Vérificateur asynchrone de mise à jour PokéStonks via GitHub Releases :
 * - Compare la version installée avec la dernière release sur PapaArnix/PokeStonks
 * - Affiche un message cliquable dans le chat + une pop-up HUD de 15 s à la connexion
 */
public final class PokeStonksUpdateChecker {

    private static final String LATEST_RELEASE_API = "https://api.github.com/repos/PapaArnix/PokeStonks/releases/latest";
    private static final String RELEASES_PAGE = "https://github.com/PapaArnix/PokeStonks/releases/latest";
    public static final long POPUP_DURATION_MS = 15_000L;

    private static volatile boolean checkStarted = false;
    private static volatile boolean updateAvailable = false;
    private static volatile String installedVersion = "";
    private static volatile String latestVersion = "";
    private static volatile String latestUrl = RELEASES_PAGE;
    private static volatile boolean chatNotified = false;
    private static volatile long popupStartMs = 0L;

    private PokeStonksUpdateChecker() {}

    public static void init() {
        if (checkStarted) return;
        checkStarted = true;
        installedVersion = FabricLoader.getInstance()
                .getModContainer("pokestonks")
                .map(c -> c.getMetadata().getVersion().getFriendlyString())
                .orElse("0.0.0");

        Thread t = new Thread(() -> {
            try {
                HttpClient http = HttpClient.newBuilder()
                        .connectTimeout(Duration.ofSeconds(5))
                        .build();
                HttpRequest req = HttpRequest.newBuilder()
                        .uri(URI.create(LATEST_RELEASE_API))
                        .timeout(Duration.ofSeconds(6))
                        .header("Accept", "application/vnd.github+json")
                        .header("User-Agent", "PokeStonks-Mod/" + installedVersion)
                        .GET()
                        .build();
                HttpResponse<String> resp = http.send(req, HttpResponse.BodyHandlers.ofString());
                if (resp.statusCode() != 200 || resp.body() == null || resp.body().isBlank()) {
                    return;
                }
                JsonObject json = JsonParser.parseString(resp.body()).getAsJsonObject();
                String tag = json.has("tag_name") && !json.get("tag_name").isJsonNull()
                        ? json.get("tag_name").getAsString().trim() : "";
                String htmlUrl = json.has("html_url") && !json.get("html_url").isJsonNull()
                        ? json.get("html_url").getAsString().trim() : RELEASES_PAGE;
                if (!tag.isEmpty() && isNewerVersion(tag, installedVersion)) {
                    latestVersion = tag.startsWith("v") || tag.startsWith("V") ? tag.substring(1) : tag;
                    latestUrl = htmlUrl.isEmpty() ? RELEASES_PAGE : htmlUrl;
                    updateAvailable = true;
                }
            } catch (Throwable ignored) {
            }
        }, "PokeStonks-UpdateChecker");
        t.setDaemon(true);
        t.start();
    }

    public static void onWorldJoin() {
        if (updateAvailable && popupStartMs == 0L) {
            popupStartMs = System.currentTimeMillis();
        }
    }

    public static void tick(MinecraftClient client) {
        if (!updateAvailable || chatNotified || client == null || client.player == null) {
            return;
        }
        chatNotified = true;
        if (popupStartMs == 0L) {
            popupStartMs = System.currentTimeMillis();
        }

        MutableText msg = Text.literal("★ [PokéStonks] ").formatted(Formatting.GOLD, Formatting.BOLD)
                .append(Text.literal("Nouvelle mise à jour disponible : ").formatted(Formatting.YELLOW))
                .append(Text.literal("v" + latestVersion).formatted(Formatting.GREEN, Formatting.BOLD))
                .append(Text.literal(" (installée : v" + cleanVersion(installedVersion) + ") ").formatted(Formatting.GRAY))
                .append(Text.literal("[Télécharger]")
                        .setStyle(Style.EMPTY
                                .withColor(Formatting.AQUA)
                                .withBold(true)
                                .withUnderline(true)
                                .withClickEvent(new ClickEvent(ClickEvent.Action.OPEN_URL, latestUrl))
                                .withHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT,
                                        Text.literal("Ouvrir la page GitHub de la v" + latestVersion)))));
        client.player.sendMessage(msg, false);
    }

    public static boolean isPopupActive() {
        if (!updateAvailable || popupStartMs == 0L) return false;
        return (System.currentTimeMillis() - popupStartMs) <= POPUP_DURATION_MS;
    }

    public static long getPopupRemainingMs() {
        if (!updateAvailable || popupStartMs == 0L) return 0L;
        return Math.max(0L, POPUP_DURATION_MS - (System.currentTimeMillis() - popupStartMs));
    }

    public static String getLatestVersion() {
        return latestVersion;
    }

    public static String getInstalledVersion() {
        return cleanVersion(installedVersion);
    }

    private static String cleanVersion(String raw) {
        if (raw == null) return "0.0.0";
        String s = raw.trim();
        if (s.startsWith("v") || s.startsWith("V")) s = s.substring(1);
        int dash = s.indexOf('-');
        if (dash > 0) s = s.substring(0, dash);
        int plus = s.indexOf('+');
        if (plus > 0) s = s.substring(0, plus);
        return s;
    }

    private static boolean isNewerVersion(String candidateRaw, String currentRaw) {
        String[] candParts = cleanVersion(candidateRaw).split("\\.");
        String[] curParts = cleanVersion(currentRaw).split("\\.");
        int len = Math.max(candParts.length, curParts.length);
        for (int i = 0; i < len; i++) {
            int a = i < candParts.length ? parseIntSafe(candParts[i]) : 0;
            int b = i < curParts.length ? parseIntSafe(curParts[i]) : 0;
            if (a != b) {
                return a > b;
            }
        }
        return false;
    }

    private static int parseIntSafe(String s) {
        try {
            return Integer.parseInt(s.replaceAll("[^0-9]", ""));
        } catch (NumberFormatException ignored) {
            return 0;
        }
    }
}
