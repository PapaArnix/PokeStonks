package com.pokeisland.gts.hud;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.pokeisland.gts.client.GtsConfig;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.sound.PositionedSoundInstance;
import net.minecraft.sound.SoundEvents;

import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Gestionnaire client de messagerie privée (/msg, /mp, /w, /tell) :
 * capture automatiquement les messages privés entrants et sortants dans le chat
 * et permet de répondre en 1 clic depuis l'interface Messagerie sans retaper /msg.
 */
public final class PokeStonksPmManager {

    public record PmMessage(boolean outgoing, String text, long timestampMs, String timeLabel) {}

    public record PmPopup(String peerName, String text, String timeLabel, long createdAtMs) {}

    public static final class PmConversation {
        public final String peerName;
        public final List<PmMessage> messages = new ArrayList<>();
        public int unreadCount = 0;
        public long lastActivityMs = 0L;

        PmConversation(String peerName) {
            this.peerName = peerName;
        }

        public PmMessage getLastMessage() {
            return messages.isEmpty() ? null : messages.get(messages.size() - 1);
        }
    }

    private static final DateTimeFormatter TIME_FMT = DateTimeFormatter.ofPattern("HH:mm");
    private static final int MAX_MESSAGES_PER_PEER = 80;
    private static final int MAX_CONVERSATIONS = 40;
    public static final long POPUP_DURATION_MS = 20_000L;
    private static final int MAX_ACTIVE_POPUPS = 2;
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final Path HISTORY_FILE = GtsConfig.getConfigDir().resolve("pm-history.json");
    private static final Map<String, PmConversation> CONVERSATIONS = new LinkedHashMap<>();
    private static final List<PmPopup> ACTIVE_POPUPS = new ArrayList<>();
    private static boolean loaded = false;

    private static final class PmHistoryStore {
        String lastPeer;
        List<PmConversationData> conversations = new ArrayList<>();
    }

    private static final class PmConversationData {
        String peerName;
        int unreadCount;
        long lastActivityMs;
        List<PmMessage> messages = new ArrayList<>();
    }

    // Formats courants de MP (Minecraft Vanilla / EssentialsX / Velocity / PokeIsland "갚 » [De/À Pseudo] msg")
    private static final Pattern BRACKET_ARROW = Pattern.compile(
            "^(?:.*?»\\s*)?\\[(?:MP|MSG|PM)?\\s*([^\\]\\->]+?)\\s*(?:->|→)\\s*([^\\]]+?)\\]\\s*(.+)$", Pattern.CASE_INSENSITIVE);
    private static final Pattern PLAIN_ARROW = Pattern.compile(
            "^(?:.*?»\\s*)?(?:\\[MP\\]\\s*)?([A-Za-z0-9_]{2,20}|Moi|Vous|Me|You)\\s*(?:->|→)\\s*([A-Za-z0-9_]{2,20}|Moi|Vous|Me|You)\\s*:\\s*(.+)$", Pattern.CASE_INSENSITIVE);
    private static final Pattern WHISPER_FR_IN = Pattern.compile(
            "^(?:.*?»\\s*)?([A-Za-z0-9_]{2,20})\\s+(?:vous chuchote|te chuchote)\\s*:\\s*(.+)$", Pattern.CASE_INSENSITIVE);
    private static final Pattern WHISPER_FR_OUT = Pattern.compile(
            "^(?:.*?»\\s*)?(?:Vous chuchotez [àa]|Tu chuchotes [àa])\\s+([A-Za-z0-9_]{2,20})\\s*:\\s*(.+)$", Pattern.CASE_INSENSITIVE);
    private static final Pattern WHISPER_EN_IN = Pattern.compile(
            "^(?:.*?»\\s*)?([A-Za-z0-9_]{2,20})\\s+whispers to you:\\s*(.+)$", Pattern.CASE_INSENSITIVE);
    private static final Pattern WHISPER_EN_OUT = Pattern.compile(
            "^(?:.*?»\\s*)?You whisper to\\s+([A-Za-z0-9_]{2,20}):\\s*(.+)$", Pattern.CASE_INSENSITIVE);
    private static final Pattern DE_A_PATTERN = Pattern.compile(
            "^(?:.*?»\\s*)?\\[(De|À|A|From|To)\\s+([A-Za-z0-9_]{2,20})\\]\\s*(.+)$", Pattern.CASE_INSENSITIVE);

    private static String lastPeer = null;
    private static String lastOutgoingEchoPeer = null;
    private static String lastOutgoingEchoText = null;
    private static long lastOutgoingEchoAtMs = 0L;

    private PokeStonksPmManager() {}

    public static void clear() {
        ensureLoaded();
        CONVERSATIONS.clear();
        ACTIVE_POPUPS.clear();
        lastPeer = null;
        save();
    }

    public static void onSystemOrChatMessage(String rawText) {
        if (rawText == null || rawText.isBlank()) return;
        String clean = rawText.replaceAll("(?i)[§&][0-9A-FK-OR]", "").trim();
        if (clean.isEmpty()) return;

        MinecraftClient client = MinecraftClient.getInstance();
        String selfName = (client != null && client.player != null)
                ? client.player.getName().getString() : "";

        // 1. [A -> B] msg
        Matcher m = BRACKET_ARROW.matcher(clean);
        if (m.matches()) {
            handleArrowPair(m.group(1).trim(), m.group(2).trim(), m.group(3).trim(), selfName);
            return;
        }
        // 2. A -> B : msg
        m = PLAIN_ARROW.matcher(clean);
        if (m.matches()) {
            handleArrowPair(m.group(1).trim(), m.group(2).trim(), m.group(3).trim(), selfName);
            return;
        }
        // 3. Chuchotements FR/EN
        m = WHISPER_FR_IN.matcher(clean);
        if (m.matches()) {
            recordMessage(m.group(1).trim(), false, m.group(2).trim(), true);
            return;
        }
        m = WHISPER_FR_OUT.matcher(clean);
        if (m.matches()) {
            recordMessage(m.group(1).trim(), true, m.group(2).trim(), false);
            return;
        }
        m = WHISPER_EN_IN.matcher(clean);
        if (m.matches()) {
            recordMessage(m.group(1).trim(), false, m.group(2).trim(), true);
            return;
        }
        m = WHISPER_EN_OUT.matcher(clean);
        if (m.matches()) {
            recordMessage(m.group(1).trim(), true, m.group(2).trim(), false);
            return;
        }
        // 4. [De Pseudo] / [À Pseudo]
        m = DE_A_PATTERN.matcher(clean);
        if (m.matches()) {
            String dir = m.group(1).toLowerCase(Locale.ROOT);
            boolean out = dir.equals("à") || dir.equals("a") || dir.equals("to");
            recordMessage(m.group(2).trim(), out, m.group(3).trim(), !out);
        }
    }

    public static void onOutgoingCommand(String command) {
        if (command == null || command.isBlank()) return;
        String trimmed = command.startsWith("/") ? command.substring(1).trim() : command.trim();
        String[] parts = trimmed.split("\\s+", 3);
        if (parts.length == 0) return;

        String cmd = parts[0].toLowerCase(Locale.ROOT);
        if (cmd.equals("msg") || cmd.equals("w") || cmd.equals("tell") || cmd.equals("mp") || cmd.equals("whisper") || cmd.equals("m")) {
            if (parts.length >= 3) {
                String target = parts[1].trim();
                String body = parts[2].trim();
                if (!target.isEmpty() && !body.isEmpty()) {
                    recordMessage(target, true, body, false);
                    markPendingEcho(target, body);
                }
            }
        } else if ((cmd.equals("r") || cmd.equals("reply")) && parts.length >= 2 && lastPeer != null) {
            String[] rParts = trimmed.split("\\s+", 2);
            if (rParts.length >= 2 && !rParts[1].isBlank()) {
                recordMessage(lastPeer, true, rParts[1].trim(), false);
                markPendingEcho(lastPeer, rParts[1].trim());
            }
        }
    }

    public static void sendMessage(MinecraftClient client, String peer, String text) {
        if (client == null || client.player == null || client.player.networkHandler == null) return;
        if (peer == null || peer.isBlank() || text == null || text.isBlank()) return;
        String cleanPeer = peer.trim();
        String cleanText = text.trim();
        recordMessage(cleanPeer, true, cleanText, false);
        markPendingEcho(cleanPeer, cleanText);
        client.player.networkHandler.sendChatCommand("msg " + cleanPeer + " " + cleanText);
    }

    public static PmConversation getOrCreateConversation(String peerName) {
        ensureLoaded();
        if (peerName == null || peerName.isBlank()) return null;
        String key = peerName.trim().toLowerCase(Locale.ROOT);
        return CONVERSATIONS.computeIfAbsent(key, k -> new PmConversation(peerName.trim()));
    }

    public static void markRead(String peerName) {
        ensureLoaded();
        if (peerName == null) return;
        PmConversation conv = CONVERSATIONS.get(peerName.trim().toLowerCase(Locale.ROOT));
        if (conv != null && conv.unreadCount > 0) {
            conv.unreadCount = 0;
            save();
        }
        ACTIVE_POPUPS.removeIf(p -> p.peerName().equalsIgnoreCase(peerName.trim()));
    }

    public static List<PmPopup> getActivePopups() {
        if (ACTIVE_POPUPS.isEmpty()) return List.of();
        long now = System.currentTimeMillis();
        ACTIVE_POPUPS.removeIf(p -> (now - p.createdAtMs()) > POPUP_DURATION_MS);
        return ACTIVE_POPUPS.isEmpty() ? List.of() : List.copyOf(ACTIVE_POPUPS);
    }

    public static List<PmConversation> getConversationsSorted() {
        ensureLoaded();
        List<PmConversation> list = new ArrayList<>(CONVERSATIONS.values());
        list.sort(Comparator.comparingLong((PmConversation c) -> c.lastActivityMs).reversed());
        return list;
    }

    public static int getTotalUnreadCount() {
        ensureLoaded();
        int sum = 0;
        for (PmConversation c : CONVERSATIONS.values()) {
            sum += c.unreadCount;
        }
        return sum;
    }

    public static String getLastPeer() {
        ensureLoaded();
        return lastPeer;
    }

    private static void handleArrowPair(String left, String right, String text, String selfName) {
        boolean leftIsSelf = isSelfToken(left, selfName);
        boolean rightIsSelf = isSelfToken(right, selfName);
        if (leftIsSelf && !rightIsSelf) {
            recordMessage(right, true, text, false);
        } else if (rightIsSelf && !leftIsSelf) {
            recordMessage(left, false, text, true);
        }
    }

    private static boolean isSelfToken(String token, String selfName) {
        String low = token.toLowerCase(Locale.ROOT);
        if (low.equals("moi") || low.equals("vous") || low.equals("me") || low.equals("you")) {
            return true;
        }
        return !selfName.isEmpty() && selfName.equalsIgnoreCase(token);
    }

    private static void markPendingEcho(String peer, String text) {
        lastOutgoingEchoPeer = peer;
        lastOutgoingEchoText = text;
        lastOutgoingEchoAtMs = System.currentTimeMillis();
    }

    private static void recordMessage(String peer, boolean outgoing, String text, boolean notify) {
        if (peer.isEmpty() || text.isEmpty()) return;
        long now = System.currentTimeMillis();

        // Évite les doublons quand le serveur renvoie l'écho du /msg qu'on vient d'envoyer
        if (outgoing && lastOutgoingEchoPeer != null && lastOutgoingEchoPeer.equalsIgnoreCase(peer)
                && lastOutgoingEchoText != null && lastOutgoingEchoText.equals(text)
                && (now - lastOutgoingEchoAtMs) < 1200L) {
            lastOutgoingEchoText = null;
            return;
        }

        PmConversation conv = getOrCreateConversation(peer);
        if (conv == null) return;
        String timeStr = LocalTime.ofInstant(Instant.ofEpochMilli(now), ZoneId.systemDefault()).format(TIME_FMT);
        conv.messages.add(new PmMessage(outgoing, text, now, timeStr));
        if (conv.messages.size() > MAX_MESSAGES_PER_PEER) {
            conv.messages.remove(0);
        }
        conv.lastActivityMs = now;
        lastPeer = conv.peerName;

        if (!outgoing) {
            conv.unreadCount++;
            ACTIVE_POPUPS.add(0, new PmPopup(conv.peerName, text, timeStr, now));
            while (ACTIVE_POPUPS.size() > MAX_ACTIVE_POPUPS) {
                ACTIVE_POPUPS.remove(ACTIVE_POPUPS.size() - 1);
            }
            if (notify) {
                MinecraftClient client = MinecraftClient.getInstance();
                if (client != null && client.getSoundManager() != null) {
                    try {
                        client.getSoundManager().play(
                                PositionedSoundInstance.master(SoundEvents.ENTITY_EXPERIENCE_ORB_PICKUP, 1.45f, 0.35f));
                    } catch (Throwable ignored) {
                    }
                }
            }
        }
        save();
    }

    private static synchronized void ensureLoaded() {
        if (loaded) return;
        loaded = true;
        if (!Files.exists(HISTORY_FILE)) return;
        try (Reader reader = Files.newBufferedReader(HISTORY_FILE, StandardCharsets.UTF_8)) {
            PmHistoryStore store = GSON.fromJson(reader, PmHistoryStore.class);
            if (store == null || store.conversations == null) return;
            CONVERSATIONS.clear();
            for (PmConversationData data : store.conversations) {
                if (data == null || data.peerName == null || data.peerName.isBlank()) continue;
                String key = data.peerName.trim().toLowerCase(Locale.ROOT);
                PmConversation conv = new PmConversation(data.peerName.trim());
                conv.unreadCount = Math.max(0, data.unreadCount);
                conv.lastActivityMs = data.lastActivityMs;
                if (data.messages != null) {
                    int start = Math.max(0, data.messages.size() - MAX_MESSAGES_PER_PEER);
                    for (int i = start; i < data.messages.size(); i++) {
                        PmMessage msg = data.messages.get(i);
                        if (msg != null && msg.text() != null) {
                            conv.messages.add(msg);
                        }
                    }
                }
                CONVERSATIONS.put(key, conv);
            }
            lastPeer = store.lastPeer;
        } catch (Throwable ignored) {
        }
    }

    private static synchronized void save() {
        try {
            Files.createDirectories(HISTORY_FILE.getParent());
            PmHistoryStore store = new PmHistoryStore();
            store.lastPeer = lastPeer;
            List<PmConversation> sorted = new ArrayList<>(CONVERSATIONS.values());
            sorted.sort(Comparator.comparingLong((PmConversation c) -> c.lastActivityMs).reversed());
            int limit = Math.min(MAX_CONVERSATIONS, sorted.size());
            for (int i = 0; i < limit; i++) {
                PmConversation conv = sorted.get(i);
                PmConversationData data = new PmConversationData();
                data.peerName = conv.peerName;
                data.unreadCount = conv.unreadCount;
                data.lastActivityMs = conv.lastActivityMs;
                data.messages.addAll(conv.messages);
                store.conversations.add(data);
            }
            try (Writer writer = Files.newBufferedWriter(HISTORY_FILE, StandardCharsets.UTF_8)) {
                GSON.toJson(store, writer);
            }
        } catch (Throwable ignored) {
        }
    }
}
