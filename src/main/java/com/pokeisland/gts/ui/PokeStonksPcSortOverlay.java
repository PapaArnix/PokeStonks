package com.pokeisland.gts.ui;

import com.pokeisland.gts.client.GtsConfig;
import com.pokeisland.gts.ui.PokeStonksInGameHud.HudCanvasBridge;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.fabricmc.fabric.api.client.screen.v1.ScreenKeyboardEvents;
import net.fabricmc.fabric.api.client.screen.v1.ScreenMouseEvents;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.sound.PositionedSoundInstance;
import net.minecraft.sound.SoundEvents;
import org.lwjgl.glfw.GLFW;

import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

import static com.pokeisland.gts.ui.PokeStonksInGameHud.*;

/**
 * Panneau de tri complet intégré à l'écran PC de Cobblemon (zéro Mixin) :
 * - Tri par Pokédex #, Nom, Niveau, Shiny, Légendaire, IVs Totaux %, Type
 * - Sens Croissant / Décroissant
 * - Portée : Boîte actuelle ou Tout le PC
 * - Exécution progressive via MovePCPokemonPacket / SwapPCPokemonPacket (anti-spam serveur)
 */
public final class PokeStonksPcSortOverlay {

    public enum SortCriterion {
        POKEDEX("Pokédex #"),
        NAME("Nom (A–Z)"),
        LEVEL("Niveau"),
        SHINY("Shiny d'abord"),
        LEGENDARY("Légendaires"),
        IV_PERCENT("IVs Totaux %"),
        TYPE("Type");

        public final String label;

        SortCriterion(String label) {
            this.label = label;
        }

        public SortCriterion next() {
            SortCriterion[] all = values();
            return all[(this.ordinal() + 1) % all.length];
        }
    }

    private record SortTarget(Object pokemon, UUID uuid, int box, int slot) {}
    private record SearchHit(Object pokemon, String name, int level, boolean shiny, int box, int slot) {}

    private static SortCriterion criterion = SortCriterion.POKEDEX;
    private static boolean ascending = true;
    private static boolean entirePc = false;

    private static String searchQuery = "";
    private static boolean searchFocused = false;
    private static final List<SearchHit> searchResults = new ArrayList<>();
    private static int searchScroll = 0;

    private static final int MAX_OPS_PER_TICK = 5;
    private static final long IN_FLIGHT_COOLDOWN_MS = 250L;
    private static final Map<UUID, Long> IN_FLIGHT_UUIDS = new HashMap<>();
    private static final Map<Long, Long> IN_FLIGHT_SLOTS = new HashMap<>();

    private static Screen activePcScreen = null;
    private static Object activePc = null;
    private static List<SortTarget> desiredOrder = null;
    private static int totalSteps = 0;
    private static int completedSteps = 0;
    private static int tickCooldown = 0;
    private static int stuckTicks = 0;
    private static UUID lastMovedUuid = null;
    private static String statusMsg = "";
    private static int statusColor = COLOR_SUBTEXT;
    private static long statusAt = 0L;

    private static boolean reflectionChecked = false;
    private static Method pcguiGetPcMethod;
    private static Method pcguiGetStorageMethod;
    private static Method pcguiSetPreviewMethod;
    private static Method storageGetBoxMethod;
    private static Method storageSetBoxMethod;
    private static Method storageSetupSlotsMethod;
    private static Method storageSetSelectedPosMethod;
    private static Method pcGetBoxesMethod;
    private static Method pcGetMethod;
    private static Method pcGetPositionMethod;
    private static Constructor<?> pcPositionCtor;
    private static Method posGetBoxMethod;
    private static Method posGetSlotMethod;
    private static Constructor<?> movePacketCtor;
    private static Method movePacketSendMethod;
    private static Constructor<?> swapPacketCtor;
    private static Method swapPacketSendMethod;

    private static Method pokeGetUuidMethod;
    private static Method pokeGetSpeciesMethod;
    private static Method pokeGetLevelMethod;
    private static Method pokeGetShinyMethod;
    private static Method pokeIsLegendaryMethod;
    private static Method pokeIsMythicalMethod;
    private static Method pokeIsUltraBeastMethod;
    private static Method pokeGetIvsMethod;
    private static Method ivsIteratorMethod;
    private static Method pokeGetDisplayNameMethod;
    private static Method speciesGetDexMethod;
    private static Method speciesGetTranslatedNameMethod;
    private static Method speciesGetPrimaryTypeMethod;
    private static Method typeGetNameMethod;

    private PokeStonksPcSortOverlay() {}

    public static void attach(MinecraftClient client, Screen pcScreen) {
        initReflection();
        activePcScreen = pcScreen;
        try {
            activePc = pcguiGetPcMethod != null ? pcguiGetPcMethod.invoke(pcScreen) : null;
        } catch (Throwable ignored) {
            activePc = null;
        }
        desiredOrder = null;
        statusMsg = "";
        searchFocused = false;
        refreshSearchResults();

        ScreenEvents.afterRender(pcScreen).register((scr, context, mouseX, mouseY, delta) ->
                renderPanel(client, scr, context, mouseX, mouseY));

        ScreenMouseEvents.allowMouseClick(pcScreen).register((scr, mouseX, mouseY, button) ->
                handleMouseClick(client, scr, (int) mouseX, (int) mouseY, button));

        ScreenMouseEvents.allowMouseScroll(pcScreen).register((scr, mouseX, mouseY, horiz, vert) -> {
            int[] r = getPanelRect(scr);
            if (mouseX >= r[0] && mouseX <= r[0] + r[2] && mouseY >= r[1] && mouseY <= r[1] + r[3]) {
                if (!searchResults.isEmpty() && vert != 0) {
                    int maxScroll = Math.max(0, searchResults.size() - 5);
                    searchScroll = Math.max(0, Math.min(maxScroll, searchScroll + (vert < 0 ? 1 : -1)));
                }
                return false;
            }
            return true;
        });

        ScreenKeyboardEvents.allowKeyPress(pcScreen).register((scr, key, scancode, modifiers) ->
                handleKeyPress(client, key, scancode, modifiers));

        ScreenEvents.remove(pcScreen).register(scr -> {
            if (activePcScreen == scr) {
                desiredOrder = null;
                activePcScreen = null;
                activePc = null;
                searchFocused = false;
            }
        });
    }

    public static void tick(MinecraftClient client) {
        if (desiredOrder == null || activePc == null || activePcScreen == null || client.currentScreen != activePcScreen) {
            return;
        }
        if (tickCooldown > 0) {
            tickCooldown--;
            return;
        }
        tickCooldown = 0;

        long now = System.currentTimeMillis();
        IN_FLIGHT_UUIDS.entrySet().removeIf(e -> (now - e.getValue()) > IN_FLIGHT_COOLDOWN_MS);
        IN_FLIGHT_SLOTS.entrySet().removeIf(e -> (now - e.getValue()) > IN_FLIGHT_COOLDOWN_MS);

        try {
            int opsSent = 0;
            boolean allMatched = true;
            for (int i = 0; i < desiredOrder.size(); i++) {
                SortTarget target = desiredOrder.get(i);
                if (target.pokemon() == null) {
                    continue;
                }
                Object targetPos = pcPositionCtor.newInstance(target.box(), target.slot());
                Object liveAtTarget = pcGetMethod.invoke(activePc, targetPos);

                UUID liveUuid = readUuid(liveAtTarget);
                if (target.uuid().equals(liveUuid)) {
                    IN_FLIGHT_UUIDS.remove(target.uuid());
                    continue;
                }
                allMatched = false;

                long targetSlotKey = (((long) target.box()) << 16) | (target.slot() & 0xFFFFL);
                if (IN_FLIGHT_UUIDS.containsKey(target.uuid()) || IN_FLIGHT_SLOTS.containsKey(targetSlotKey)) {
                    continue;
                }

                Object curPos = pcGetPositionMethod.invoke(activePc, target.pokemon());
                if (curPos == null) {
                    cancelSort("Pokémon déplacé manuellement, tri annulé.", COLOR_RED_URGENT);
                    return;
                }
                int curBox = ((Number) posGetBoxMethod.invoke(curPos)).intValue();
                int curSlot = ((Number) posGetSlotMethod.invoke(curPos)).intValue();
                long curSlotKey = (((long) curBox) << 16) | (curSlot & 0xFFFFL);
                if (IN_FLIGHT_SLOTS.containsKey(curSlotKey)) {
                    continue;
                }
                if (liveAtTarget != null) {
                    UUID occUuid = readUuid(liveAtTarget);
                    if (occUuid == null) {
                        cancelSort("Erreur lecture slot PC.", COLOR_RED_URGENT);
                        return;
                    }
                    if (IN_FLIGHT_UUIDS.containsKey(occUuid)) {
                        continue;
                    }
                    Object pkt = swapPacketCtor.newInstance(target.uuid(), curPos, occUuid, targetPos);
                    swapPacketSendMethod.invoke(pkt);
                    IN_FLIGHT_UUIDS.put(occUuid, now);
                } else {
                    Object pkt = movePacketCtor.newInstance(target.uuid(), curPos, targetPos);
                    movePacketSendMethod.invoke(pkt);
                }

                IN_FLIGHT_UUIDS.put(target.uuid(), now);
                IN_FLIGHT_SLOTS.put(curSlotKey, now);
                IN_FLIGHT_SLOTS.put(targetSlotKey, now);
                completedSteps++;
                opsSent++;
                if (opsSent >= MAX_OPS_PER_TICK) {
                    return;
                }
            }

            if (allMatched) {
                desiredOrder = null;
                IN_FLIGHT_UUIDS.clear();
                IN_FLIGHT_SLOTS.clear();
                setStatus("✓ Tri du PC terminé !", COLOR_GREEN);
                if (client.getSoundManager() != null) {
                    client.getSoundManager().play(PositionedSoundInstance.master(SoundEvents.ENTITY_EXPERIENCE_ORB_PICKUP, 1.2f, 0.5f));
                }
            } else if (opsSent == 0 && !IN_FLIGHT_UUIDS.isEmpty()) {
                stuckTicks++;
                if (stuckTicks > 30) {
                    cancelSort("Serveur occupé, tri interrompu.", COLOR_RED_URGENT);
                }
            } else if (opsSent > 0) {
                stuckTicks = 0;
            }
        } catch (Throwable t) {
            cancelSort("Erreur pendant le tri.", COLOR_RED_URGENT);
        }
    }

    private static int[] getPanelRect(Screen scr) {
        int pw = 136;
        int visibleRes = searchQuery.isBlank() ? 0 : Math.min(5, Math.max(1, searchResults.size()));
        int ph = 152 + (visibleRes > 0 ? (visibleRes * 14 + 4) : 0);
        int pcLeft = (scr.width - 349) / 2;
        int px = Math.max(4, pcLeft - pw - 6);
        int py = Math.max(6, (scr.height - ph) / 2 - 10);
        return new int[]{px, py, pw, ph};
    }

    private static int getCurrentBoxIndex(Screen scr) {
        try {
            if (scr == null || pcguiGetStorageMethod == null || storageGetBoxMethod == null) return 0;
            Object storage = pcguiGetStorageMethod.invoke(scr);
            if (storage != null && storageGetBoxMethod.invoke(storage) instanceof Number n) {
                return Math.max(0, n.intValue());
            }
        } catch (Throwable ignored) {
        }
        return 0;
    }

    private static boolean isBoxLocked(int boxIdx) {
        GtsConfig cfg = GtsConfig.get();
        cfg.ensureLayoutsInitialized();
        return cfg.lockedPcBoxes.contains(boxIdx);
    }

    private static void toggleBoxLocked(int boxIdx) {
        GtsConfig cfg = GtsConfig.get();
        cfg.ensureLayoutsInitialized();
        if (!cfg.lockedPcBoxes.remove(boxIdx)) {
            cfg.lockedPcBoxes.add(boxIdx);
        }
        GtsConfig.save();
    }

    private static void renderPanel(MinecraftClient client, Screen scr, DrawContext context, int mouseX, int mouseY) {
        TextRenderer tr = client.textRenderer;
        int[] r = getPanelRect(scr);
        int px = r[0], py = r[1], pw = r[2], ph = r[3];

        HudCanvasBridge bridge = getCanvasBridge();
        Object uiCanvas = bridge.isValid() ? bridge.createCanvas(context) : null;
        PokeStonksTheme theme = PokeStonksTheme.current();

        drawGtsWindowPanel(context, bridge, uiCanvas, px, py, pw, ph, 8.0f);
        drawGtsPill(context, bridge, uiCanvas, px + 4, py + 4, pw - 8, 14, 4.5f, COLOR_PILL_DARK, theme.accent);
        drawScaledText(context, tr, "⇅ TRI & RECHERCHE PC", px + 8, py + 8, 0.76f, theme.accent, true);

        // Critère
        drawSortBtn(context, tr, px + 6, py + 22, pw - 12, 15, "Critère: " + criterion.label, mouseX, mouseY, false);
        // Sens
        drawSortBtn(context, tr, px + 6, py + 40, pw - 12, 15, ascending ? "Sens: ▲ Croissant" : "Sens: ▼ Décroissant", mouseX, mouseY, false);
        // Portée
        drawSortBtn(context, tr, px + 6, py + 58, pw - 12, 15, entirePc ? "Portée: Tout le PC" : "Portée: Boîte actuelle", mouseX, mouseY, false);
        // Verrouillage boîte actuelle
        int curBox = getCurrentBoxIndex(scr);
        boolean curLocked = isBoxLocked(curBox);
        String lockLbl = curLocked ? ("🔒 Boîte #" + (curBox + 1) + " : BLOQUÉE") : ("🔓 Boîte #" + (curBox + 1) + " : Libre");
        drawSortBtn(context, tr, px + 6, py + 76, pw - 12, 15, lockLbl, mouseX, mouseY, false);

        // Bouton principal Trier / Annuler
        boolean sorting = desiredOrder != null;
        String actionLbl = sorting ? "✕ Annuler (" + completedSteps + ")" : "⇅ Lancer le tri";
        drawSortBtn(context, tr, px + 6, py + 95, pw - 12, 17, actionLbl, mouseX, mouseY, !sorting);

        // Statut tri
        if (sorting && totalSteps > 0) {
            float prog = Math.min(1.0f, (float) completedSteps / Math.max(1, totalSteps));
            drawProgressBar(context, px + 6, py + 115, pw - 12, 4, prog, COLOR_GREEN);
        } else if (!statusMsg.isEmpty() && (System.currentTimeMillis() - statusAt) < 5000L) {
            drawScaledText(context, tr, truncate(tr, statusMsg, pw - 12), px + 6, py + 114, 0.68f, statusColor, true);
        } else {
            int lockCount = GtsConfig.get().lockedPcBoxes != null ? GtsConfig.get().lockedPcBoxes.size() : 0;
            String info = lockCount > 0 ? ("🔒 " + lockCount + " boîte" + (lockCount > 1 ? "s" : "") + " bloquée" + (lockCount > 1 ? "s" : "")) : "Tri rapide (5 ops/tick)";
            drawScaledText(context, tr, info, px + 6, py + 114, 0.66f, lockCount > 0 ? COLOR_GOLD : theme.subtext, true);
        }

        // Barre de recherche PC
        int sbX = px + 6;
        int sbY = py + 128;
        int sbW = pw - 12;
        int sbH = 16;
        int sbBorder = searchFocused ? theme.accent : theme.pillBorder;
        context.fill(sbX, sbY, sbX + sbW, sbY + sbH, 0xEE061936);
        drawRectBorder(context, sbX, sbY, sbW, sbH, sbBorder);

        if (searchQuery.isEmpty() && !searchFocused) {
            drawScaledText(context, tr, "🔍 Nom, type, shiny...", sbX + 4, sbY + 5, 0.70f, theme.muted, false);
        } else {
            String cursor = (searchFocused && (System.currentTimeMillis() / 500L) % 2L == 0L) ? "_" : "";
            String vis = searchQuery + cursor;
            while (Math.round(tr.getWidth(vis) * 0.72f) > sbW - 18 && vis.length() > 1) {
                vis = vis.substring(1);
            }
            drawScaledText(context, tr, vis, sbX + 4, sbY + 5, 0.72f, COLOR_WHITE, false);
            if (!searchQuery.isEmpty()) {
                drawScaledText(context, tr, "✕", sbX + sbW - 10, sbY + 5, 0.72f, COLOR_RED_URGENT, false);
            }
        }

        // Résultats de recherche
        if (!searchQuery.isBlank()) {
            int resY = sbY + sbH + 4;
            if (searchResults.isEmpty()) {
                drawScaledText(context, tr, "Aucun Pokémon trouvé.", sbX + 2, resY + 2, 0.70f, COLOR_MUTED, true);
            } else {
                int maxVis = Math.min(5, searchResults.size() - searchScroll);
                for (int i = 0; i < maxVis; i++) {
                    SearchHit hit = searchResults.get(searchScroll + i);
                    int ry = resY + i * 14;
                    boolean hov = mouseX >= sbX && mouseX < sbX + sbW && mouseY >= ry && mouseY < ry + 13;
                    context.fill(sbX, ry, sbX + sbW, ry + 13, hov ? 0xFF1760B8 : theme.pillDark);
                    drawRectBorder(context, sbX, ry, sbW, 13, hov ? theme.accent : theme.pillBorder);

                    String boxTag = "B" + (hit.box() + 1) + "·" + (hit.slot() + 1);
                    int btw = Math.round(tr.getWidth(boxTag) * 0.64f);
                    drawScaledText(context, tr, boxTag, sbX + sbW - 3 - btw, ry + 3.5f, 0.64f, theme.accent, true);

                    String lbl = (hit.shiny() ? "✦ " : "") + hit.name() + " " + hit.level();
                    drawScaledText(context, tr, truncate(tr, lbl, sbW - btw - 8), sbX + 3, ry + 3.5f, 0.68f,
                            hit.shiny() ? COLOR_GOLD : COLOR_WHITE, true);
                }
            }
        }
    }

    private static void drawSortBtn(DrawContext context, TextRenderer tr, int x, int y, int w, int h, String lbl, int mx, int my, boolean primary) {
        PokeStonksTheme theme = PokeStonksTheme.current();
        boolean hovered = mx >= x && mx < x + w && my >= y && my < y + h;
        int bg = primary ? (hovered ? 0xFFFFF078 : theme.accent) : (hovered ? 0xFF1760B8 : theme.pillDark);
        int border = primary ? theme.accentBottom : (hovered ? theme.accent : theme.pillBorder);
        int fg = primary ? theme.accentTextDark : COLOR_WHITE;

        context.fill(x, y, x + w, y + h, bg);
        drawRectBorder(context, x, y, w, h, border);
        int lw = Math.round(tr.getWidth(lbl) * 0.74f);
        drawScaledText(context, tr, lbl, x + (w - lw) / 2.0f, y + (h - 6) / 2.0f, 0.74f, fg, !primary);
    }

    private static boolean handleMouseClick(MinecraftClient client, Screen scr, int mx, int my, int button) {
        int[] r = getPanelRect(scr);
        int px = r[0], py = r[1], pw = r[2], ph = r[3];
        if (mx < px || mx > px + pw || my < py || my > py + ph) {
            searchFocused = false;
            return true;
        }
        if (button != 0) {
            return false;
        }
        int sbX = px + 6;
        int sbY = py + 128;
        int sbW = pw - 12;
        if (mx >= sbX && mx <= sbX + sbW && my >= sbY && my <= sbY + 16) {
            if (!searchQuery.isEmpty() && mx >= sbX + sbW - 14) {
                searchQuery = "";
                refreshSearchResults();
            }
            searchFocused = true;
            return false;
        }
        searchFocused = false;

        if (!searchQuery.isBlank() && !searchResults.isEmpty()) {
            int resY = sbY + 20;
            int maxVis = Math.min(5, searchResults.size() - searchScroll);
            for (int i = 0; i < maxVis; i++) {
                int ry = resY + i * 14;
                if (mx >= sbX && mx <= sbX + sbW && my >= ry && my <= ry + 13) {
                    jumpToResult(scr, searchResults.get(searchScroll + i));
                    return false;
                }
            }
        }

        if (mx >= px + 6 && mx <= px + pw - 6) {
            if (my >= py + 22 && my <= py + 37 && desiredOrder == null) {
                criterion = criterion.next();
                return false;
            }
            if (my >= py + 40 && my <= py + 55 && desiredOrder == null) {
                ascending = !ascending;
                return false;
            }
            if (my >= py + 58 && my <= py + 73 && desiredOrder == null) {
                entirePc = !entirePc;
                return false;
            }
            if (my >= py + 76 && my <= py + 91 && desiredOrder == null) {
                int curBox = getCurrentBoxIndex(scr);
                toggleBoxLocked(curBox);
                setStatus(isBoxLocked(curBox) ? ("Boîte #" + (curBox + 1) + " bloquée") : ("Boîte #" + (curBox + 1) + " débloquée"),
                        isBoxLocked(curBox) ? COLOR_GOLD : COLOR_GREEN);
                return false;
            }
            if (my >= py + 95 && my <= py + 112) {
                if (desiredOrder != null) {
                    cancelSort("Tri annulé.", themeAccent());
                } else {
                    startSort(scr);
                }
                return false;
            }
        }
        return false;
    }

    private static boolean handleKeyPress(MinecraftClient client, int key, int scancode, int modifiers) {
        if (!searchFocused) {
            return true;
        }
        if (key == GLFW.GLFW_KEY_ESCAPE || key == GLFW.GLFW_KEY_ENTER || key == GLFW.GLFW_KEY_KP_ENTER) {
            searchFocused = false;
            return false;
        }
        if (key == GLFW.GLFW_KEY_BACKSPACE) {
            if (!searchQuery.isEmpty()) {
                if ((modifiers & GLFW.GLFW_MOD_CONTROL) != 0) {
                    searchQuery = "";
                } else {
                    searchQuery = searchQuery.substring(0, searchQuery.length() - 1);
                }
                refreshSearchResults();
            }
            return false;
        }
        if ((modifiers & GLFW.GLFW_MOD_CONTROL) != 0 && key == GLFW.GLFW_KEY_V) {
            if (client.keyboard != null) {
                String clip = client.keyboard.getClipboard();
                if (clip != null && !clip.isEmpty()) {
                    searchQuery = (searchQuery + clip.trim());
                    if (searchQuery.length() > 36) searchQuery = searchQuery.substring(0, 36);
                    refreshSearchResults();
                }
            }
            return false;
        }
        if ((modifiers & GLFW.GLFW_MOD_CONTROL) != 0 && key == GLFW.GLFW_KEY_A) {
            searchQuery = "";
            refreshSearchResults();
            return false;
        }
        if (key == GLFW.GLFW_KEY_SPACE) {
            if (searchQuery.length() < 36) {
                searchQuery += " ";
                refreshSearchResults();
            }
            return false;
        }
        String mapped = GLFW.glfwGetKeyName(key, scancode);
        if (mapped != null && mapped.length() == 1 && searchQuery.length() < 36) {
            searchQuery += mapped;
            refreshSearchResults();
        } else if (key >= GLFW.GLFW_KEY_KP_0 && key <= GLFW.GLFW_KEY_KP_9 && searchQuery.length() < 36) {
            searchQuery += (char) ('0' + (key - GLFW.GLFW_KEY_KP_0));
            refreshSearchResults();
        }
        return false;
    }

    private static String normalizeSearch(String s) {
        if (s == null || s.isEmpty()) return "";
        String nfd = Normalizer.normalize(s, Normalizer.Form.NFD);
        return nfd.replaceAll("\\p{M}", "").toLowerCase(Locale.ROOT);
    }

    private static void refreshSearchResults() {
        searchResults.clear();
        searchScroll = 0;
        if (activePc == null || pcGetBoxesMethod == null || searchQuery.isBlank()) {
            return;
        }
        String[] terms = searchQuery.trim().toLowerCase(Locale.ROOT).split("\\s+");
        try {
            Object boxesObj = pcGetBoxesMethod.invoke(activePc);
            if (!(boxesObj instanceof List<?> boxes)) return;
            for (int b = 0; b < boxes.size(); b++) {
                Object box = boxes.get(b);
                if (!(box instanceof Iterable<?> it)) continue;
                int slotIdx = 0;
                for (Object mon : it) {
                    if (mon != null && matchesSearch(mon, terms)) {
                        searchResults.add(new SearchHit(mon, readName(mon), readLevel(mon), readShiny(mon), b, slotIdx));
                    }
                    slotIdx++;
                }
            }
        } catch (Throwable ignored) {
        }
    }

    private static boolean matchesSearch(Object mon, String[] terms) {
        String name = normalizeSearch(readName(mon));
        String type = normalizeSearch(readPrimaryType(mon));
        boolean shiny = readShiny(mon);
        boolean leg = readLegendary(mon);
        int ivs = readTotalIv(mon);
        for (String rawT : terms) {
            String t = normalizeSearch(rawT);
            if (t.isEmpty()) continue;
            if ("shiny".equals(t) || "chromatique".equals(t)) {
                if (!shiny) return false;
            } else if ("leg".equals(t) || "legendaire".equals(t)) {
                if (!leg) return false;
            } else if ("6iv".equals(t) || "parfait".equals(t)) {
                if (ivs < 186) return false;
            } else {
                if (!name.contains(t) && !type.contains(t)) return false;
            }
        }
        return true;
    }

    private static void jumpToResult(Screen pcScreen, SearchHit hit) {
        try {
            Object storage = pcguiGetStorageMethod != null ? pcguiGetStorageMethod.invoke(pcScreen) : null;
            if (storage != null) {
                if (storageSetBoxMethod != null) storageSetBoxMethod.invoke(storage, hit.box());
                if (storageSetupSlotsMethod != null) storageSetupSlotsMethod.invoke(storage);
                if (storageSetSelectedPosMethod != null && pcPositionCtor != null) {
                    storageSetSelectedPosMethod.invoke(storage, pcPositionCtor.newInstance(hit.box(), hit.slot()));
                }
            }
            if (pcguiSetPreviewMethod != null) {
                pcguiSetPreviewMethod.invoke(pcScreen, hit.pokemon(), false);
            }
            setStatus("→ Boîte " + (hit.box() + 1) + " · Slot " + (hit.slot() + 1), COLOR_GREEN);
        } catch (Throwable ignored) {
        }
    }

    private static int themeAccent() {
        return PokeStonksTheme.current().accent;
    }

    private static void startSort(Screen pcScreen) {
        if (activePc == null || pcGetBoxesMethod == null || pcguiGetStorageMethod == null) {
            setStatus("PC non disponible.", COLOR_RED_URGENT);
            return;
        }
        try {
            Object boxesObj = pcGetBoxesMethod.invoke(activePc);
            if (!(boxesObj instanceof List<?> boxes) || boxes.isEmpty()) {
                setStatus("Aucune boîte PC trouvée.", COLOR_RED_URGENT);
                return;
            }

            int startBox = 0;
            int endBox = boxes.size() - 1;
            if (!entirePc) {
                int curBox = getCurrentBoxIndex(pcScreen);
                startBox = Math.max(0, Math.min(boxes.size() - 1, curBox));
                endBox = startBox;
                if (isBoxLocked(startBox)) {
                    setStatus("Boîte #" + (startBox + 1) + " bloquée !", COLOR_RED_URGENT);
                    return;
                }
            }

            List<Object> mons = new ArrayList<>();
            List<int[]> slots = new ArrayList<>();
            for (int b = startBox; b <= endBox; b++) {
                if (isBoxLocked(b)) continue;
                Object box = boxes.get(b);
                if (!(box instanceof Iterable<?> it)) continue;
                int slotIdx = 0;
                for (Object mon : it) {
                    slots.add(new int[]{b, slotIdx});
                    if (mon != null && readUuid(mon) != null) {
                        mons.add(mon);
                    }
                    slotIdx++;
                }
            }

            if (mons.size() <= 1) {
                setStatus("Rien à trier.", COLOR_SUBTEXT);
                return;
            }

            Comparator<Object> cmp = buildComparator();
            if (!ascending) {
                cmp = cmp.reversed();
            }
            // Critères secondaires stables
            cmp = cmp.thenComparingInt(PokeStonksPcSortOverlay::readDex)
                    .thenComparing(PokeStonksPcSortOverlay::readName, String.CASE_INSENSITIVE_ORDER)
                    .thenComparing(Comparator.comparingInt(PokeStonksPcSortOverlay::readLevel).reversed());
            mons.sort(cmp);

            List<SortTarget> plan = new ArrayList<>(slots.size());
            int mismatches = 0;
            for (int i = 0; i < slots.size(); i++) {
                int[] bs = slots.get(i);
                Object m = i < mons.size() ? mons.get(i) : null;
                UUID id = m != null ? readUuid(m) : null;
                plan.add(new SortTarget(m, id, bs[0], bs[1]));
                if (m != null) {
                    Object pos = pcPositionCtor.newInstance(bs[0], bs[1]);
                    Object cur = pcGetMethod.invoke(activePc, pos);
                    if (!id.equals(readUuid(cur))) {
                        mismatches++;
                    }
                }
            }

            if (mismatches == 0) {
                setStatus("Déjà trié !", COLOR_GREEN);
                return;
            }

            desiredOrder = plan;
            totalSteps = mismatches;
            completedSteps = 0;
            tickCooldown = 0;
            lastMovedUuid = null;
            stuckTicks = 0;
            IN_FLIGHT_UUIDS.clear();
            IN_FLIGHT_SLOTS.clear();
        } catch (Throwable t) {
            setStatus("Impossible de démarrer le tri.", COLOR_RED_URGENT);
        }
    }

    private static Comparator<Object> buildComparator() {
        return switch (criterion) {
            case POKEDEX -> Comparator.comparingInt(PokeStonksPcSortOverlay::readDex);
            case NAME -> Comparator.comparing(PokeStonksPcSortOverlay::readName, String.CASE_INSENSITIVE_ORDER);
            case LEVEL -> Comparator.comparingInt(PokeStonksPcSortOverlay::readLevel);
            case SHINY -> Comparator.comparingInt(m -> readShiny(m) ? 0 : 1);
            case LEGENDARY -> Comparator.comparingInt(m -> readLegendary(m) ? 0 : 1);
            case IV_PERCENT -> Comparator.comparingInt(PokeStonksPcSortOverlay::readTotalIv);
            case TYPE -> Comparator.comparing(PokeStonksPcSortOverlay::readPrimaryType, String.CASE_INSENSITIVE_ORDER);
        };
    }

    private static void cancelSort(String msg, int color) {
        desiredOrder = null;
        lastMovedUuid = null;
        setStatus(msg, color);
    }

    private static void setStatus(String msg, int color) {
        statusMsg = msg;
        statusColor = color;
        statusAt = System.currentTimeMillis();
    }

    private static UUID readUuid(Object mon) {
        if (mon == null || pokeGetUuidMethod == null) return null;
        try {
            return (UUID) pokeGetUuidMethod.invoke(mon);
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static int readDex(Object mon) {
        try {
            Object sp = pokeGetSpeciesMethod.invoke(mon);
            if (sp != null && speciesGetDexMethod.invoke(sp) instanceof Number n) return n.intValue();
        } catch (Throwable ignored) {
        }
        return 99999;
    }

    private static String readName(Object mon) {
        try {
            if (pokeGetDisplayNameMethod != null) {
                Object txt = pokeGetDisplayNameMethod.invoke(mon, false);
                if (txt instanceof net.minecraft.text.Text t) {
                    String s = t.getString().trim();
                    if (!s.isEmpty()) return s;
                }
            }
            if (pokeGetSpeciesMethod != null && speciesGetTranslatedNameMethod != null) {
                Object sp = pokeGetSpeciesMethod.invoke(mon);
                if (sp != null && speciesGetTranslatedNameMethod.invoke(sp) instanceof net.minecraft.text.Text t) {
                    return t.getString().trim();
                }
            }
        } catch (Throwable ignored) {
        }
        return "";
    }

    private static int readLevel(Object mon) {
        try {
            if (pokeGetLevelMethod.invoke(mon) instanceof Number n) return n.intValue();
        } catch (Throwable ignored) {
        }
        return 0;
    }

    private static boolean readShiny(Object mon) {
        try {
            return Boolean.TRUE.equals(pokeGetShinyMethod.invoke(mon));
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static boolean readLegendary(Object mon) {
        try {
            return Boolean.TRUE.equals(pokeIsLegendaryMethod.invoke(mon))
                    || Boolean.TRUE.equals(pokeIsMythicalMethod.invoke(mon))
                    || Boolean.TRUE.equals(pokeIsUltraBeastMethod.invoke(mon));
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static int readTotalIv(Object mon) {
        try {
            Object ivs = pokeGetIvsMethod.invoke(mon);
            if (ivs instanceof Iterable<?> it) {
                int sum = 0;
                for (Object entry : it) {
                    if (entry instanceof java.util.Map.Entry<?, ?> me && me.getValue() instanceof Number n) {
                        sum += n.intValue();
                    }
                }
                return sum;
            }
        } catch (Throwable ignored) {
        }
        return 0;
    }

    private static String readPrimaryType(Object mon) {
        try {
            Object sp = pokeGetSpeciesMethod.invoke(mon);
            if (sp != null && speciesGetPrimaryTypeMethod != null) {
                Object t = speciesGetPrimaryTypeMethod.invoke(sp);
                if (t != null && typeGetNameMethod != null) {
                    Object n = typeGetNameMethod.invoke(t);
                    if (n != null) return n.toString().toLowerCase(Locale.ROOT);
                }
            }
        } catch (Throwable ignored) {
        }
        return "";
    }

    private static void initReflection() {
        if (reflectionChecked) return;
        reflectionChecked = true;
        try {
            Class<?> pcguiClass = Class.forName("com.cobblemon.mod.common.client.gui.pc.PCGUI");
            pcguiGetPcMethod = pcguiClass.getMethod("getPc");
            pcguiGetStorageMethod = pcguiClass.getMethod("getStorage");

            Class<?> storageWidgetClass = Class.forName("com.cobblemon.mod.common.client.gui.pc.StorageWidget");
            storageGetBoxMethod = storageWidgetClass.getMethod("getBox");
            storageSetBoxMethod = storageWidgetClass.getMethod("setBox", int.class);
            storageSetupSlotsMethod = storageWidgetClass.getMethod("setupStorageSlots");
            Class<?> storePosClass = Class.forName("com.cobblemon.mod.common.api.storage.StorePosition");
            storageSetSelectedPosMethod = storageWidgetClass.getMethod("setSelectedPosition", storePosClass);

            Class<?> clientPcClass = Class.forName("com.cobblemon.mod.common.client.storage.ClientPC");
            pcGetBoxesMethod = clientPcClass.getMethod("getBoxes");

            Class<?> pcPosClass = Class.forName("com.cobblemon.mod.common.api.storage.pc.PCPosition");
            pcPositionCtor = pcPosClass.getConstructor(int.class, int.class);
            posGetBoxMethod = pcPosClass.getMethod("getBox");
            posGetSlotMethod = pcPosClass.getMethod("getSlot");
            pcGetMethod = clientPcClass.getMethod("get", pcPosClass);

            Class<?> pokeClass = Class.forName("com.cobblemon.mod.common.pokemon.Pokemon");
            pcGetPositionMethod = clientPcClass.getMethod("getPosition", pokeClass);
            pcguiSetPreviewMethod = pcguiClass.getMethod("setPreviewPokemon", pokeClass, boolean.class);

            Class<?> movePktClass = Class.forName("com.cobblemon.mod.common.net.messages.server.storage.pc.MovePCPokemonPacket");
            movePacketCtor = movePktClass.getConstructor(UUID.class, pcPosClass, pcPosClass);
            movePacketSendMethod = movePktClass.getMethod("sendToServer");

            Class<?> swapPktClass = Class.forName("com.cobblemon.mod.common.net.messages.server.storage.pc.SwapPCPokemonPacket");
            swapPacketCtor = swapPktClass.getConstructor(UUID.class, pcPosClass, UUID.class, pcPosClass);
            swapPacketSendMethod = swapPktClass.getMethod("sendToServer");

            pokeGetUuidMethod = pokeClass.getMethod("getUuid");
            pokeGetSpeciesMethod = pokeClass.getMethod("getSpecies");
            pokeGetLevelMethod = pokeClass.getMethod("getLevel");
            pokeGetShinyMethod = pokeClass.getMethod("getShiny");
            pokeIsLegendaryMethod = pokeClass.getMethod("isLegendary");
            pokeIsMythicalMethod = pokeClass.getMethod("isMythical");
            pokeIsUltraBeastMethod = pokeClass.getMethod("isUltraBeast");
            pokeGetIvsMethod = pokeClass.getMethod("getIvs");
            pokeGetDisplayNameMethod = pokeClass.getMethod("getDisplayName", boolean.class);

            Class<?> speciesClass = Class.forName("com.cobblemon.mod.common.pokemon.Species");
            speciesGetDexMethod = speciesClass.getMethod("getNationalPokedexNumber");
            speciesGetTranslatedNameMethod = speciesClass.getMethod("getTranslatedName");
            speciesGetPrimaryTypeMethod = speciesClass.getMethod("getPrimaryType");

            Class<?> typeClass = Class.forName("com.cobblemon.mod.common.api.types.ElementalType");
            typeGetNameMethod = typeClass.getMethod("getName");
        } catch (Throwable ignored) {
        }
    }
}
