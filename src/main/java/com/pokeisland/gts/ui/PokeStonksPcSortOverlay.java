package com.pokeisland.gts.ui;

import com.pokeisland.gts.client.GtsConfig;
import com.pokeisland.gts.ui.PokeStonksInGameHud.HudCanvasBridge;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.fabricmc.fabric.api.client.screen.v1.ScreenKeyboardEvents;
import net.fabricmc.fabric.api.client.screen.v1.ScreenMouseEvents;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.Element;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.ClickableWidget;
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
import java.util.Set;
import java.util.UUID;

import static com.pokeisland.gts.ui.PokeStonksInGameHud.*;

/**
 * Panneau de tri complet intégré à l'écran PC de Cobblemon (zéro Mixin) :
 * - Tri par Pokédex #, Nom, Niveau, Shiny, Légendaire, IVs Totaux %, Type
 * - Sens Croissant / Décroissant
 * - Portée : Boîte actuelle ou Tout le PC
 * - Exécution progressive via MovePCPokemonPacket / SwapPCPokemonPacket
 * (anti-spam serveur)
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

    public enum BoxRule {
        AUTO("Libre / Auto", COLOR_SUBTEXT),
        SHINY("✦ Shiny", COLOR_GOLD),
        LEGENDARY("★ Légendaires", 0xFFE879F9),
        SKIN("◈ Skins", 0xFF38BDF8),
        FUSION("❖ Fusions", 0xFFFB923C),
        LOCKED("🔒 Bloquée", COLOR_RED_URGENT);

        public final String label;
        public final int color;

        BoxRule(String label, int color) {
            this.label = label;
            this.color = color;
        }

        public BoxRule next() {
            BoxRule[] all = values();
            return all[(this.ordinal() + 1) % all.length];
        }

        public static BoxRule fromName(String raw) {
            if (raw == null || raw.isBlank())
                return AUTO;
            for (BoxRule r : values()) {
                if (r.name().equalsIgnoreCase(raw.trim()))
                    return r;
            }
            return AUTO;
        }
    }

    private record SortTarget(Object pokemon, UUID uuid, int box, int slot) {
    }

    private record SearchHit(Object pokemon, String name, int level, boolean shiny, int box, int slot) {
    }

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
    private static Method pcguiGetPartyMethod;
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
    private static Method pokeGetNatureMethod;
    private static Method pokeGetAbilityMethod;
    private static Method pokeGetEvsMethod;
    private static Method natureGetDisplayNameMethod;
    private static Method abilityGetDisplayNameMethod;
    private static Method abilityGetNameMethod;
    private static Method speciesGetNameMethod;
    private static Method statGetShowdownIdMethod;
    private static Method pokeGetDisplayNameMethod;
    private static Method pokeGetAspectsMethod;
    private static Method pokeGetForcedAspectsMethod;
    private static Method pokeGetFormMethod;
    private static Method pokeGetPersistentDataMethod;
    private static Method pokeGetCosmeticItemMethod;
    private static Method pokeGetCustomPropertiesMethod;
    private static Method formGetNameMethod;
    private static Method boxSlotGetPokemonMethod;
    private static Method speciesGetDexMethod;
    private static Method speciesGetTranslatedNameMethod;
    private static Method speciesGetPrimaryTypeMethod;
    private static Method typeGetNameMethod;

    private PokeStonksPcSortOverlay() {
    }

    public static boolean tryOpenCustomPc(MinecraftClient client, Screen pcguiScreen) {
        initReflection();
        if (client == null || pcguiScreen == null || pcguiGetPcMethod == null || pcguiGetPartyMethod == null) {
            return false;
        }
        if (PokeStonksCustomPastureScreen.isPasturePcGui(pcguiScreen)) {
            return false;
        }
        try {
            Object pc = pcguiGetPcMethod.invoke(pcguiScreen);
            Object party = pcguiGetPartyMethod.invoke(pcguiScreen);
            if (pc == null || party == null)
                return false;
            activePc = pc;
            activePcScreen = null;
            desiredOrder = null;
            client.setScreen(new PokeStonksCustomPcScreen(pc, party));
            return true;
        } catch (Throwable ignored) {
            return false;
        }
    }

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

        ScreenEvents.afterRender(pcScreen)
                .register((scr, context, mouseX, mouseY, delta) -> renderPanel(client, scr, context, mouseX, mouseY));

        ScreenMouseEvents.allowMouseClick(pcScreen).register(
                (scr, mouseX, mouseY, button) -> handleMouseClick(client, scr, (int) mouseX, (int) mouseY, button));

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

        ScreenKeyboardEvents.allowKeyPress(pcScreen)
                .register((scr, key, scancode, modifiers) -> handleKeyPress(client, key, scancode, modifiers));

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
        boolean isCustomPc = client != null && client.currentScreen instanceof PokeStonksCustomPcScreen;
        if (desiredOrder == null || activePc == null
                || (!isCustomPc && (activePcScreen == null || client.currentScreen != activePcScreen))) {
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
                    client.getSoundManager()
                            .play(PositionedSoundInstance.master(SoundEvents.ENTITY_EXPERIENCE_ORB_PICKUP, 1.2f, 0.5f));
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
        int ph = 170 + (visibleRes > 0 ? (visibleRes * 14 + 4) : 0);
        int pcLeft = (scr.width - 349) / 2;
        int px = Math.max(4, pcLeft - pw - 6);
        int py = Math.max(6, (scr.height - ph) / 2 - 10);
        return new int[] { px, py, pw, ph };
    }

    private static int getCurrentBoxIndex(Screen scr) {
        try {
            if (scr == null || pcguiGetStorageMethod == null || storageGetBoxMethod == null)
                return 0;
            Object storage = pcguiGetStorageMethod.invoke(scr);
            if (storage != null && storageGetBoxMethod.invoke(storage) instanceof Number n) {
                return Math.max(0, n.intValue());
            }
        } catch (Throwable ignored) {
        }
        return 0;
    }

    public static BoxRule getBoxRule(int boxIdx) {
        GtsConfig cfg = GtsConfig.get();
        cfg.ensureLayoutsInitialized();
        if (cfg.lockedPcBoxes.contains(boxIdx)) {
            return BoxRule.LOCKED;
        }
        return BoxRule.fromName(cfg.pcBoxRules.get(boxIdx));
    }

    public static boolean isBoxLocked(int boxIdx) {
        return getBoxRule(boxIdx) == BoxRule.LOCKED;
    }

    public static void cycleBoxRule(int boxIdx) {
        GtsConfig cfg = GtsConfig.get();
        cfg.ensureLayoutsInitialized();
        BoxRule next = getBoxRule(boxIdx).next();
        if (next == BoxRule.LOCKED) {
            cfg.lockedPcBoxes.add(boxIdx);
            cfg.pcBoxRules.put(boxIdx, BoxRule.LOCKED.name());
        } else {
            cfg.lockedPcBoxes.remove(boxIdx);
            if (next == BoxRule.AUTO) {
                cfg.pcBoxRules.remove(boxIdx);
            } else {
                cfg.pcBoxRules.put(boxIdx, next.name());
            }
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
        int curBox = getCurrentBoxIndex(scr);
        BoxRule curRule = getBoxRule(curBox);

        renderPcThemeAndHighlights(scr, context, tr, bridge, uiCanvas, theme, curBox, curRule);

        drawGtsWindowPanel(context, bridge, uiCanvas, px, py, pw, ph, 8.0f);
        drawGtsPill(context, bridge, uiCanvas, px + 4, py + 4, pw - 8, 14, 4.5f, COLOR_PILL_DARK, theme.accent);
        drawScaledText(context, tr, "⇅ TRI & RECHERCHE PC", px + 8, py + 8, 0.76f, theme.accent, true);

        // Critère
        drawSortBtn(context, tr, px + 6, py + 22, pw - 12, 15, "Critère: " + criterion.label, mouseX, mouseY, false);
        // Sens
        drawSortBtn(context, tr, px + 6, py + 40, pw - 12, 15, ascending ? "Sens: ▲ Croissant" : "Sens: ▼ Décroissant",
                mouseX, mouseY, false);
        // Portée
        drawSortBtn(context, tr, px + 6, py + 58, pw - 12, 15,
                entirePc ? "Portée: Tout le PC" : "Portée: Boîte actuelle", mouseX, mouseY, false);
        // Règle de la boîte actuelle
        String ruleLbl = "Boîte #" + (curBox + 1) + ": " + curRule.label;
        drawSortBtn(context, tr, px + 6, py + 76, pw - 12, 15, ruleLbl, mouseX, mouseY, false);
        // Skin HUD PC
        boolean customHud = GtsConfig.get().customPcHud;
        drawSortBtn(context, tr, px + 6, py + 94, pw - 12, 15,
                customHud ? "🎨 Skin PC: PokéStonks" : "🎨 Skin PC: Classique", mouseX, mouseY, false);

        // Bouton principal Trier / Annuler
        boolean sorting = desiredOrder != null;
        String actionLbl = sorting ? "✕ Annuler (" + completedSteps + ")" : "⇅ Lancer le tri";
        drawSortBtn(context, tr, px + 6, py + 113, pw - 12, 17, actionLbl, mouseX, mouseY, !sorting);

        // Statut tri
        if (sorting && totalSteps > 0) {
            float prog = Math.min(1.0f, (float) completedSteps / Math.max(1, totalSteps));
            drawProgressBar(context, px + 6, py + 133, pw - 12, 4, prog, COLOR_GREEN);
        } else if (!statusMsg.isEmpty() && (System.currentTimeMillis() - statusAt) < 5000L) {
            drawScaledText(context, tr, truncate(tr, statusMsg, pw - 12), px + 6, py + 132, 0.68f, statusColor, true);
        } else {
            int ruleCount = GtsConfig.get().pcBoxRules != null ? GtsConfig.get().pcBoxRules.size() : 0;
            String info = ruleCount > 0
                    ? ("★ " + ruleCount + " boîte" + (ruleCount > 1 ? "s" : "") + " configurée"
                            + (ruleCount > 1 ? "s" : ""))
                    : "Tri rapide (5 ops/tick)";
            drawScaledText(context, tr, info, px + 6, py + 132, 0.66f, ruleCount > 0 ? COLOR_GOLD : theme.subtext,
                    true);
        }

        // Barre de recherche PC
        int sbX = px + 6;
        int sbY = py + 146;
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

    private static void drawSortBtn(DrawContext context, TextRenderer tr, int x, int y, int w, int h, String lbl,
            int mx, int my, boolean primary) {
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
        int sbY = py + 146;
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
                cycleBoxRule(curBox);
                BoxRule rRule = getBoxRule(curBox);
                setStatus("Boîte #" + (curBox + 1) + " → " + rRule.label, rRule.color);
                return false;
            }
            if (my >= py + 94 && my <= py + 109) {
                GtsConfig cfg = GtsConfig.get();
                cfg.customPcHud = !cfg.customPcHud;
                GtsConfig.save();
                return false;
            }
            if (my >= py + 113 && my <= py + 130) {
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
                    if (searchQuery.length() > 36)
                        searchQuery = searchQuery.substring(0, 36);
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
        if (s == null || s.isEmpty())
            return "";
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
            if (!(boxesObj instanceof List<?> boxes))
                return;
            for (int b = 0; b < boxes.size(); b++) {
                Object box = boxes.get(b);
                if (!(box instanceof Iterable<?> it))
                    continue;
                int slotIdx = 0;
                for (Object mon : it) {
                    if (mon != null && matchesSearch(mon, terms)) {
                        searchResults
                                .add(new SearchHit(mon, readName(mon), readLevel(mon), readShiny(mon), b, slotIdx));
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
        int dex = readDex(mon);
        String dexStr = String.valueOf(dex);
        String dexPad = String.format(Locale.ROOT, "%04d", dex);
        for (String rawT : terms) {
            String t = normalizeSearch(rawT);
            if (t.isEmpty())
                continue;
            String numT = t.startsWith("#") ? t.substring(1).trim() : t;
            if ("shiny".equals(t) || "chromatique".equals(t)) {
                if (!shiny)
                    return false;
            } else if ("leg".equals(t) || "legendaire".equals(t)) {
                if (!leg)
                    return false;
            } else if ("6iv".equals(t) || "parfait".equals(t)) {
                if (ivs < 186)
                    return false;
            } else if (!numT.isEmpty() && numT.chars().allMatch(Character::isDigit)) {
                if (!dexStr.equals(numT) && !dexStr.startsWith(numT) && !dexPad.contains(numT))
                    return false;
            } else {
                if (!name.contains(t) && !type.contains(t))
                    return false;
            }
        }
        return true;
    }

    private static void jumpToResult(Screen pcScreen, SearchHit hit) {
        try {
            Object storage = pcguiGetStorageMethod != null ? pcguiGetStorageMethod.invoke(pcScreen) : null;
            if (storage != null) {
                if (storageSetBoxMethod != null)
                    storageSetBoxMethod.invoke(storage, hit.box());
                if (storageSetupSlotsMethod != null)
                    storageSetupSlotsMethod.invoke(storage);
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

    public static SortCriterion getCriterion() {
        return criterion;
    }

    public static void nextCriterion() {
        criterion = criterion.next();
    }

    public static boolean isAscending() {
        return ascending;
    }

    public static void toggleAscending() {
        ascending = !ascending;
    }

    public static boolean isEntirePc() {
        return entirePc;
    }

    public static void toggleEntirePc() {
        entirePc = !entirePc;
    }

    public static boolean isSorting() {
        return desiredOrder != null;
    }

    public static int getCompletedSteps() {
        return completedSteps;
    }

    public static int getTotalSteps() {
        return totalSteps;
    }

    public static String getStatusMsg() {
        return statusMsg;
    }

    public static int getStatusColor() {
        return statusColor;
    }

    public static long getStatusAt() {
        return statusAt;
    }

    public static void cancelActiveSort(String msg, int color) {
        cancelSort(msg, color);
    }

    public static void startSortForBox(Object pc, int curBox) {
        activePc = pc;
        startSortInternal(curBox);
    }

    private static void startSort(Screen pcScreen) {
        startSortInternal(getCurrentBoxIndex(pcScreen));
    }

    private static void startSortInternal(int curBox) {
        if (activePc == null || pcGetBoxesMethod == null) {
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
                startBox = Math.max(0, Math.min(boxes.size() - 1, curBox));
                endBox = startBox;
                if (isBoxLocked(startBox)) {
                    setStatus("Boîte #" + (startBox + 1) + " bloquée !", COLOR_RED_URGENT);
                    return;
                }
            }

            List<Object> mons = new ArrayList<>();
            List<int[]> slots = new ArrayList<>();
            List<Integer> activeBoxes = new ArrayList<>();
            for (int b = startBox; b <= endBox; b++) {
                if (isBoxLocked(b))
                    continue;
                activeBoxes.add(b);
                Object box = boxes.get(b);
                if (!(box instanceof Iterable<?> it))
                    continue;
                int slotIdx = 0;
                for (Object mon : it) {
                    slots.add(new int[] { b, slotIdx });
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
            boolean hasCustomRules = false;
            if (entirePc) {
                for (int b : activeBoxes) {
                    if (getBoxRule(b) != BoxRule.AUTO) {
                        hasCustomRules = true;
                        break;
                    }
                }
            }

            if (hasCustomRules) {
                // Répartit les Pokémon dans leurs boîtes dédiées (FUSION / LEGENDARY / SHINY /
                // SKIN) puis AUTO
                Map<Integer, List<int[]>> slotsByBox = new java.util.LinkedHashMap<>();
                for (int[] bs : slots) {
                    slotsByBox.computeIfAbsent(bs[0], k -> new ArrayList<>()).add(bs);
                }
                Map<Integer, List<Object>> assignedByBox = new java.util.LinkedHashMap<>();
                for (int b : activeBoxes) {
                    assignedByBox.put(b, new ArrayList<>());
                }
                for (Object mon : mons) {
                    int targetBox = pickTargetBox(mon, activeBoxes, slotsByBox, assignedByBox);
                    if (targetBox >= 0) {
                        assignedByBox.get(targetBox).add(mon);
                    }
                }
                for (int b : activeBoxes) {
                    List<int[]> bSlots = slotsByBox.getOrDefault(b, List.of());
                    List<Object> bMons = assignedByBox.getOrDefault(b, List.of());
                    for (int i = 0; i < bSlots.size(); i++) {
                        int[] bs = bSlots.get(i);
                        Object m = i < bMons.size() ? bMons.get(i) : null;
                        UUID id = m != null ? readUuid(m) : null;
                        plan.add(new SortTarget(m, id, bs[0], bs[1]));
                    }
                }
            } else {
                for (int i = 0; i < slots.size(); i++) {
                    int[] bs = slots.get(i);
                    Object m = i < mons.size() ? mons.get(i) : null;
                    UUID id = m != null ? readUuid(m) : null;
                    plan.add(new SortTarget(m, id, bs[0], bs[1]));
                }
            }

            int mismatches = 0;
            for (SortTarget st : plan) {
                if (st.pokemon() != null) {
                    Object pos = pcPositionCtor.newInstance(st.box(), st.slot());
                    Object cur = pcGetMethod.invoke(activePc, pos);
                    if (!st.uuid().equals(readUuid(cur))) {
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

    public static UUID readUuid(Object mon) {
        if (mon == null || pokeGetUuidMethod == null)
            return null;
        try {
            return (UUID) pokeGetUuidMethod.invoke(mon);
        } catch (Throwable ignored) {
            return null;
        }
    }

    public static int readDex(Object mon) {
        try {
            Object sp = pokeGetSpeciesMethod.invoke(mon);
            if (sp != null && speciesGetDexMethod.invoke(sp) instanceof Number n)
                return n.intValue();
        } catch (Throwable ignored) {
        }
        return 99999;
    }

    public static String readName(Object mon) {
        try {
            if (pokeGetDisplayNameMethod != null) {
                Object txt = pokeGetDisplayNameMethod.invoke(mon, false);
                if (txt instanceof net.minecraft.text.Text t) {
                    String s = t.getString().trim();
                    if (!s.isEmpty())
                        return s;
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

    public static int readLevel(Object mon) {
        try {
            if (pokeGetLevelMethod.invoke(mon) instanceof Number n)
                return n.intValue();
        } catch (Throwable ignored) {
        }
        return 0;
    }

    public static boolean readShiny(Object mon) {
        try {
            return Boolean.TRUE.equals(pokeGetShinyMethod.invoke(mon));
        } catch (Throwable ignored) {
            return false;
        }
    }

    public static boolean readLegendary(Object mon) {
        try {
            return Boolean.TRUE.equals(pokeIsLegendaryMethod.invoke(mon))
                    || Boolean.TRUE.equals(pokeIsMythicalMethod.invoke(mon))
                    || Boolean.TRUE.equals(pokeIsUltraBeastMethod.invoke(mon));
        } catch (Throwable ignored) {
            return false;
        }
    }

    public static boolean readFusion(Object mon) {
        try {
            StringBuilder sb = new StringBuilder();
            appendAspectsAndForm(mon, sb);
            String txt = sb.toString().toLowerCase(Locale.ROOT);
            return txt.contains("fusion") || txt.contains("fused")
                    || txt.contains("kyurem_black") || txt.contains("kyurem_white")
                    || txt.contains("dusk_mane") || txt.contains("dawn_wings")
                    || txt.contains("ice_rider") || txt.contains("shadow_rider");
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static final Set<String> STANDARD_VANILLA_ASPECTS = Set.of(
            "male", "female", "genderless", "shiny", "radiant",
            "normal", "default", "none", "base", "regular", "unknown", "starter", "partner",
            "alolan", "alola", "galarian", "galar", "hisuian", "hisui", "paldean", "paldea",
            "mega", "mega-x", "mega-y", "mega_x", "mega_y", "gmax", "gigantamax", "dynamax", "primal",
            "origin", "altered", "therian", "incarnate", "land", "sky", "attack", "defense", "speed",
            "plant", "sandy", "trash", "heat", "wash", "frost", "fan", "mow",
            "sunny", "rainy", "snowy", "overcast", "sunshine", "west", "east",
            "red-striped", "blue-striped", "white-striped", "zen", "standard",
            "spring", "summer", "autumn", "winter", "resolute", "ordinary", "aria", "pirouette",
            "blade", "shield", "active", "neutral", "average", "small", "large", "super",
            "10-percent", "50-percent", "complete", "unbound", "confined",
            "pom-pom", "pau", "sensu", "baile", "midday", "midnight", "dusk", "solo", "school",
            "meteor", "red", "orange", "yellow", "green", "blue", "indigo", "violet",
            "busted", "disguised", "ultra", "original", "ash", "eternal", "crowned", "eternamax",
            "single-strike", "rapid-strike", "ice", "noice", "full-belly", "hangry", "amped", "low-key",
            "phony", "antique", "artisan", "masterpiece", "unremarkable", "counterfeit", "dada",
            "bloodmoon", "cornerstone", "hearthflame", "wellspring", "teal", "apex", "limited",
            "curly", "droopy", "stretchy", "two-segment", "three-segment",
            "family-of-three", "family-of-four", "roaming", "chest", "hero", "zero",
            "combat", "blaze", "aqua", "terastal", "stellar", "totem", "alpha", "boss");

    private static boolean isStandardVanillaAspect(String aspect) {
        if (aspect == null || aspect.isEmpty())
            return true;
        String low = aspect.toLowerCase(Locale.ROOT).trim();
        if (low.startsWith("-"))
            return true;
        if (STANDARD_VANILLA_ASPECTS.contains(low))
            return true;
        return low.startsWith("unown-") || low.startsWith("vivillon-") || low.startsWith("alcremie-")
                || low.startsWith("furfrou-") || low.startsWith("flabebe-") || low.startsWith("floette-")
                || low.startsWith("florges-") || low.startsWith("minior-") || low.startsWith("deerling-")
                || low.startsWith("sawsbuck-") || low.startsWith("squawkabilly-") || low.startsWith("tatsugiri-")
                || low.startsWith("spinda-") || low.startsWith("basculin-") || low.startsWith("maushold-")
                || low.startsWith("dudunsparce-") || low.startsWith("region-bias-")
                || low.startsWith("tera-") || low.startsWith("type-") || low.startsWith("gmax-")
                || low.startsWith("mega-") || low.startsWith("scale") || low.startsWith("size");
    }

    public static boolean readSkin(Object mon) {
        if (readFusion(mon))
            return false;
        try {
            if (pokeGetCosmeticItemMethod != null) {
                Object stack = pokeGetCosmeticItemMethod.invoke(mon);
                if (stack instanceof net.minecraft.item.ItemStack is && !is.isEmpty()) {
                    return true;
                }
            }
            if (pokeGetForcedAspectsMethod != null
                    && pokeGetForcedAspectsMethod.invoke(mon) instanceof Iterable<?> fa) {
                for (Object a : fa) {
                    if (!isStandardVanillaAspect(String.valueOf(a))) {
                        return true;
                    }
                }
            }
            if (pokeGetAspectsMethod != null && pokeGetAspectsMethod.invoke(mon) instanceof Iterable<?> aspects) {
                for (Object a : aspects) {
                    String low = String.valueOf(a).toLowerCase(Locale.ROOT).trim();
                    if (isExplicitSkinKeyword(low)) {
                        return true;
                    }
                }
            }
            if (pokeGetCustomPropertiesMethod != null
                    && pokeGetCustomPropertiesMethod.invoke(mon) instanceof Iterable<?> props) {
                for (Object p : props) {
                    if (p != null) {
                        String low = p.toString().toLowerCase(Locale.ROOT);
                        if (low.contains("skin") || low.contains("cosmetic") || low.contains("customtexture")
                                || low.contains("custom_texture")) {
                            return true;
                        }
                    }
                }
            }
            if (pokeGetPersistentDataMethod != null) {
                Object nbt = pokeGetPersistentDataMethod.invoke(mon);
                if (nbt != null) {
                    String low = nbt.toString().toLowerCase(Locale.ROOT);
                    if (low.contains("skin") || low.contains("cosmetic") || low.contains("customtexture")
                            || low.contains("custom_texture")) {
                        return true;
                    }
                }
            }
        } catch (Throwable ignored) {
        }
        return false;
    }

    private static boolean isExplicitSkinKeyword(String low) {
        if (low.isEmpty() || isStandardVanillaAspect(low)) {
            return false;
        }
        return low.contains("skin") || low.contains("custom") || low.contains("cosmetic")
                || low.contains("pokeisland") || low.contains("halloween") || low.contains("christmas")
                || low.contains("noel") || low.contains("easter") || low.contains("paques")
                || low.contains("valentine") || low.contains("sakura") || low.contains("cyber")
                || low.contains("neon") || low.contains("crystal") || low.contains("galaxy")
                || low.contains("rainbow") || low.contains("infernal") || low.contains("void")
                || low.contains("angel") || low.contains("demon") || low.contains("samurai")
                || low.contains("pirate") || low.contains("knight") || low.contains("event")
                || low.contains("special") || low.contains("lunar") || low.contains("steampunk");
    }

    private static void appendAspectsAndForm(Object mon, StringBuilder sb) {
        try {
            if (pokeGetAspectsMethod != null && pokeGetAspectsMethod.invoke(mon) instanceof Iterable<?> aspects) {
                for (Object a : aspects)
                    sb.append(a).append(' ');
            }
            if (pokeGetForcedAspectsMethod != null
                    && pokeGetForcedAspectsMethod.invoke(mon) instanceof Iterable<?> fa) {
                for (Object a : fa)
                    sb.append(a).append(' ');
            }
            if (pokeGetFormMethod != null && formGetNameMethod != null) {
                Object form = pokeGetFormMethod.invoke(mon);
                if (form != null)
                    sb.append(formGetNameMethod.invoke(form)).append(' ');
            }
            if (pokeGetPersistentDataMethod != null) {
                Object nbt = pokeGetPersistentDataMethod.invoke(mon);
                if (nbt != null)
                    sb.append(nbt).append(' ');
            }
        } catch (Throwable ignored) {
        }
    }

    private static int pickTargetBox(
            Object mon,
            List<Integer> activeBoxes,
            Map<Integer, List<int[]>> slotsByBox,
            Map<Integer, List<Object>> assignedByBox) {
        if (readFusion(mon)) {
            int b = findFirstAvailableBox(BoxRule.FUSION, activeBoxes, slotsByBox, assignedByBox);
            if (b >= 0)
                return b;
        }
        if (readLegendary(mon)) {
            int b = findFirstAvailableBox(BoxRule.LEGENDARY, activeBoxes, slotsByBox, assignedByBox);
            if (b >= 0)
                return b;
        }
        if (readShiny(mon)) {
            int b = findFirstAvailableBox(BoxRule.SHINY, activeBoxes, slotsByBox, assignedByBox);
            if (b >= 0)
                return b;
        }
        if (readSkin(mon)) {
            int b = findFirstAvailableBox(BoxRule.SKIN, activeBoxes, slotsByBox, assignedByBox);
            if (b >= 0)
                return b;
        }
        int auto = findFirstAvailableBox(BoxRule.AUTO, activeBoxes, slotsByBox, assignedByBox);
        if (auto >= 0)
            return auto;
        for (int b : activeBoxes) {
            if (assignedByBox.get(b).size() < slotsByBox.get(b).size())
                return b;
        }
        return -1;
    }

    private static int findFirstAvailableBox(
            BoxRule rule,
            List<Integer> activeBoxes,
            Map<Integer, List<int[]>> slotsByBox,
            Map<Integer, List<Object>> assignedByBox) {
        for (int b : activeBoxes) {
            if (getBoxRule(b) == rule && assignedByBox.get(b).size() < slotsByBox.get(b).size()) {
                return b;
            }
        }
        return -1;
    }

    private static void renderPcThemeAndHighlights(
            Screen scr,
            DrawContext context,
            TextRenderer tr,
            HudCanvasBridge bridge,
            Object uiCanvas,
            PokeStonksTheme theme,
            int curBox,
            BoxRule curRule) {
        long now = System.currentTimeMillis();
        float pulse = 0.65f + 0.35f * (float) Math.sin((now % 1100L) / 1100.0 * Math.PI * 2.0);

        if (GtsConfig.get().customPcHud) {
            int pcLeft = (scr.width - 349) / 2;
            int pcTop = (scr.height - 205) / 2;
            int pcW = 349;
            int pcH = 205;

            // Cadre thématique PokéStonks autour du PC
            drawRectBorder(context, pcLeft - 2, pcTop - 2, pcW + 4, pcH + 4, theme.accent);
            drawRectBorder(context, pcLeft - 3, pcTop - 3, pcW + 6, pcH + 6, theme.pillBorder);

            // Bandeau supérieur PokéStonks
            int hdrY = Math.max(2, pcTop - 21);
            drawGtsWindowPanel(context, bridge, uiCanvas, pcLeft, hdrY, pcW, 17, 6.0f);
            drawGtsPill(context, bridge, uiCanvas, pcLeft + 3, hdrY + 2, pcW - 6, 13, 4.0f, COLOR_PILL_DARK,
                    theme.accent);
            drawScaledText(context, tr, "✦ PC POKÉSTONKS · BOÎTE #" + (curBox + 1),
                    pcLeft + 8, hdrY + 5.5f, 0.72f, theme.accent, true);
            String ruleBadge = "Règle: " + curRule.label;
            int rbw = Math.round(tr.getWidth(ruleBadge) * 0.68f);
            drawScaledText(context, tr, ruleBadge, pcLeft + pcW - 8 - rbw, hdrY + 5.5f, 0.68f, curRule.color, true);

            // Légende inférieure
            int legY = Math.min(scr.height - 15, pcTop + pcH + 4);
            drawGtsWindowPanel(context, bridge, uiCanvas, pcLeft, legY, pcW, 13, 5.0f);
            int lx = pcLeft + 10;
            drawScaledText(context, tr, "✦ Shiny", lx, legY + 3.5f, 0.66f, COLOR_GOLD, true);
            drawScaledText(context, tr, "★ Légendaire", lx + 64, legY + 3.5f, 0.66f, 0xFFE879F9, true);
            drawScaledText(context, tr, "◈ Skin", lx + 148, legY + 3.5f, 0.66f, 0xFF38BDF8, true);
            drawScaledText(context, tr, "❖ Fusion", lx + 210, legY + 3.5f, 0.66f, 0xFFFB923C, true);
        }

        // Mise en valeur des slots Légendaires / Shiny / Skin / Fusion
        if (boxSlotGetPokemonMethod == null)
            return;
        for (Element el : scr.children()) {
            if (!(el instanceof ClickableWidget cw))
                continue;
            if (!cw.getClass().getName().endsWith("BoxStorageSlot"))
                continue;
            try {
                Object mon = boxSlotGetPokemonMethod.invoke(cw);
                if (mon == null)
                    continue;

                boolean fusion = readFusion(mon);
                boolean leg = readLegendary(mon);
                boolean shiny = readShiny(mon);
                boolean skin = !fusion && readSkin(mon);
                if (!fusion && !leg && !shiny && !skin)
                    continue;

                int color;
                String badge;
                if (fusion) {
                    color = 0xFFFB923C;
                    badge = "❖";
                } else if (leg) {
                    color = 0xFFE879F9;
                    badge = "★";
                } else if (shiny) {
                    color = 0xFFFFE74B;
                    badge = "✦";
                } else {
                    color = 0xFF38BDF8;
                    badge = "◈";
                }

                int sx = cw.getX();
                int sy = cw.getY();
                int sw = cw.getWidth();
                int sh = cw.getHeight();
                int alphaFill = Math.round(38 * pulse);
                int alphaBorder = 175 + Math.round(80 * pulse);
                context.fill(sx + 1, sy + 1, sx + sw - 1, sy + sh - 1, (alphaFill << 24) | (color & 0x00FFFFFF));
                drawRectBorder(context, sx, sy, sw, sh, (alphaBorder << 24) | (color & 0x00FFFFFF));
                drawScaledText(context, tr, badge, sx + 1.5f, sy + 1.0f, 0.60f, color, true);
            } catch (Throwable ignored) {
            }
        }
    }

    public static int readTotalIv(Object mon) {
        int[] ivs = readAllIvs(mon);
        int sum = 0;
        for (int v : ivs)
            sum += v;
        return sum;
    }

    public static int[] readAllIvs(Object mon) {
        return readStatArray(mon, pokeGetIvsMethod);
    }

    public static int[] readAllEvs(Object mon) {
        return readStatArray(mon, pokeGetEvsMethod);
    }

    private static int[] readStatArray(Object mon, Method getter) {
        int[] out = new int[6]; // 0=HP, 1=ATK, 2=DEF, 3=SPA, 4=SPD, 5=SPE
        if (mon == null || getter == null)
            return out;
        try {
            Object container = getter.invoke(mon);
            if (container instanceof Iterable<?> it) {
                for (Object entry : it) {
                    if (entry instanceof java.util.Map.Entry<?, ?> me && me.getValue() instanceof Number n) {
                        int idx = mapStatIndex(me.getKey());
                        if (idx >= 0)
                            out[idx] = n.intValue();
                    }
                }
            }
        } catch (Throwable ignored) {
        }
        return out;
    }

    private static int mapStatIndex(Object statKey) {
        if (statKey == null)
            return -1;
        String id = "";
        try {
            if (statGetShowdownIdMethod != null) {
                Object r = statGetShowdownIdMethod.invoke(statKey);
                if (r != null)
                    id = r.toString().toLowerCase(Locale.ROOT);
            }
        } catch (Throwable ignored) {
        }
        if (id.isEmpty())
            id = statKey.toString().toLowerCase(Locale.ROOT);
        if (id.equals("hp") || id.contains("hp"))
            return 0;
        if (id.equals("atk") || id.equals("attack"))
            return 1;
        if (id.equals("def") || id.equals("defence") || id.equals("defense"))
            return 2;
        if (id.equals("spa") || id.contains("special_attack") || id.contains("spatk"))
            return 3;
        if (id.equals("spd") || id.contains("special_defence") || id.contains("special_defense")
                || id.contains("spdef"))
            return 4;
        if (id.equals("spe") || id.equals("speed"))
            return 5;
        return -1;
    }

    public static String readSpeciesKey(Object mon) {
        try {
            Object sp = pokeGetSpeciesMethod.invoke(mon);
            if (sp != null && speciesGetNameMethod != null) {
                Object n = speciesGetNameMethod.invoke(sp);
                if (n != null)
                    return n.toString().toLowerCase(Locale.ROOT).trim();
            }
        } catch (Throwable ignored) {
        }
        return readName(mon).toLowerCase(Locale.ROOT);
    }

    public static String readNatureLabel(Object mon) {
        try {
            if (pokeGetNatureMethod != null) {
                Object nat = pokeGetNatureMethod.invoke(mon);
                if (nat != null && natureGetDisplayNameMethod != null) {
                    Object dn = natureGetDisplayNameMethod.invoke(nat);
                    if (dn instanceof String s)
                        return net.minecraft.client.resource.language.I18n.translate(s);
                    if (dn instanceof net.minecraft.text.Text t)
                        return t.getString();
                    if (dn != null)
                        return dn.toString();
                }
            }
        } catch (Throwable ignored) {
        }
        return "";
    }

    public static String readAbilityLabel(Object mon) {
        try {
            if (pokeGetAbilityMethod != null) {
                Object ab = pokeGetAbilityMethod.invoke(mon);
                if (ab != null) {
                    if (abilityGetDisplayNameMethod != null) {
                        Object dn = abilityGetDisplayNameMethod.invoke(ab);
                        if (dn instanceof String s)
                            return net.minecraft.client.resource.language.I18n.translate(s);
                        if (dn instanceof net.minecraft.text.Text t)
                            return t.getString();
                    }
                    if (abilityGetNameMethod != null) {
                        Object n = abilityGetNameMethod.invoke(ab);
                        if (n != null)
                            return n.toString();
                    }
                }
            }
        } catch (Throwable ignored) {
        }
        return "";
    }

    public static String readAbilityRawName(Object mon) {
        try {
            if (pokeGetAbilityMethod != null && abilityGetNameMethod != null) {
                Object ab = pokeGetAbilityMethod.invoke(mon);
                if (ab != null) {
                    Object n = abilityGetNameMethod.invoke(ab);
                    if (n != null)
                        return n.toString().toLowerCase(Locale.ROOT).trim();
                }
            }
        } catch (Throwable ignored) {
        }
        return "default";
    }

    public static String readPrimaryType(Object mon) {
        try {
            Object sp = pokeGetSpeciesMethod.invoke(mon);
            if (sp != null && speciesGetPrimaryTypeMethod != null) {
                Object t = speciesGetPrimaryTypeMethod.invoke(sp);
                if (t != null && typeGetNameMethod != null) {
                    Object n = typeGetNameMethod.invoke(t);
                    if (n != null)
                        return n.toString().toLowerCase(Locale.ROOT);
                }
            }
        } catch (Throwable ignored) {
        }
        return "";
    }

    private static void initReflection() {
        if (reflectionChecked)
            return;
        reflectionChecked = true;
        try {
            Class<?> pcguiClass = Class.forName("com.cobblemon.mod.common.client.gui.pc.PCGUI");
            pcguiGetPcMethod = pcguiClass.getMethod("getPc");
            pcguiGetPartyMethod = pcguiClass.getMethod("getParty");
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

            Class<?> movePktClass = Class
                    .forName("com.cobblemon.mod.common.net.messages.server.storage.pc.MovePCPokemonPacket");
            movePacketCtor = movePktClass.getConstructor(UUID.class, pcPosClass, pcPosClass);
            movePacketSendMethod = movePktClass.getMethod("sendToServer");

            Class<?> swapPktClass = Class
                    .forName("com.cobblemon.mod.common.net.messages.server.storage.pc.SwapPCPokemonPacket");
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
            pokeGetEvsMethod = pokeClass.getMethod("getEvs");
            pokeGetNatureMethod = pokeClass.getMethod("getNature");
            pokeGetAbilityMethod = pokeClass.getMethod("getAbility");
            pokeGetDisplayNameMethod = pokeClass.getMethod("getDisplayName", boolean.class);
            pokeGetAspectsMethod = pokeClass.getMethod("getAspects");
            pokeGetForcedAspectsMethod = pokeClass.getMethod("getForcedAspects");
            pokeGetFormMethod = pokeClass.getMethod("getForm");
            pokeGetPersistentDataMethod = pokeClass.getMethod("getPersistentData");
            pokeGetCosmeticItemMethod = pokeClass.getMethod("getCosmeticItem");
            pokeGetCustomPropertiesMethod = pokeClass.getMethod("getCustomProperties");

            Class<?> natureClass = Class.forName("com.cobblemon.mod.common.pokemon.Nature");
            natureGetDisplayNameMethod = natureClass.getMethod("getDisplayName");

            Class<?> abilityClass = Class.forName("com.cobblemon.mod.common.api.abilities.Ability");
            abilityGetDisplayNameMethod = abilityClass.getMethod("getDisplayName");
            abilityGetNameMethod = abilityClass.getMethod("getName");

            Class<?> statClass = Class.forName("com.cobblemon.mod.common.api.pokemon.stats.Stat");
            statGetShowdownIdMethod = statClass.getMethod("getShowdownId");

            Class<?> formClass = Class.forName("com.cobblemon.mod.common.pokemon.FormData");
            formGetNameMethod = formClass.getMethod("getName");

            Class<?> boxSlotClass = Class.forName("com.cobblemon.mod.common.client.gui.pc.BoxStorageSlot");
            boxSlotGetPokemonMethod = boxSlotClass.getMethod("getPokemon");

            Class<?> speciesClass = Class.forName("com.cobblemon.mod.common.pokemon.Species");
            speciesGetDexMethod = speciesClass.getMethod("getNationalPokedexNumber");
            speciesGetNameMethod = speciesClass.getMethod("getName");
            speciesGetTranslatedNameMethod = speciesClass.getMethod("getTranslatedName");
            speciesGetPrimaryTypeMethod = speciesClass.getMethod("getPrimaryType");

            Class<?> typeClass = Class.forName("com.cobblemon.mod.common.api.types.ElementalType");
            typeGetNameMethod = typeClass.getMethod("getName");
        } catch (Throwable ignored) {
        }
    }
}
