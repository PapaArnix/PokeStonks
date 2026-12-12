package com.pokeisland.gts.ui;

import com.mojang.blaze3d.systems.RenderSystem;
import com.pokeisland.gts.client.GtsConfig;
import com.pokeisland.gts.client.GtsTrackerClient;
import com.pokeisland.gts.hud.PokeStonksPlayerTracker;
import com.pokeisland.gts.ui.PokeStonksInGameHud.HudCanvasBridge;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.fabricmc.fabric.api.client.screen.v1.ScreenKeyboardEvents;
import net.fabricmc.fabric.api.client.screen.v1.ScreenMouseEvents;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.item.ItemStack;
import net.minecraft.text.Text;
import org.lwjgl.glfw.GLFW;
import org.lwjgl.opengl.GL11;

import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static com.pokeisland.gts.ui.PokeStonksInGameHud.*;

/**
 * Overlay Pâturage 100 % PokéStonks attaché directement sur PCGUI (PasturePCGUIConfiguration).
 * En gardant PCGUI comme écran actif, tous les paquets Cobblemon (PokemonPasturedPacket,
 * PokemonUnpasturedPacket, UpdatePastureConflictFlagPacket, ClosePasturePacket) fonctionnent
 * nativement en temps réel sans casser la session serveur du pâturage.
 */
public final class PokeStonksCustomPastureScreen {

    private record PasturedEntry(
            UUID pokemonId,
            UUID playerId,
            String name,
            String ownerName,
            int level,
            boolean shiny,
            boolean conflictEnabled,
            ItemStack icon
    ) {}

    private final MinecraftClient client;
    private final Screen pcguiScreen;
    private final Object pc;
    private final UUID pastureId;
    private final int limit;
    private final Object pasturedObservable;
    private final boolean canPasture;
    private final boolean canUnpastureOthers;

    private int currentBox = 0;
    private int pastureScroll = 0;
    private String searchQuery = "";
    private boolean searchFocused = false;
    private String feedbackMsg = "";
    private long feedbackUntilMs = 0L;

    private final Map<String, ItemStack> speciesIconCache = new HashMap<>();
    private final Map<UUID, ItemStack> pcIconCache = new HashMap<>();

    // Réflexion Cobblemon Pasture & PC
    private static boolean reflInit = false;
    private static Class<?> pastureConfigCls;
    private static Method pcguiGetPcM;
    private static Method pcguiGetConfigM;
    private static Method cfgGetPastureIdM;
    private static Method cfgGetLimitM;
    private static Method cfgGetPasturedM;
    private static Method cfgGetPermissionsM;
    private static Method obsGetM;
    private static Method permCanPastureM;
    private static Method permCanUnpastureOthersM;
    private static Method permMaxPokemonM;

    private static Method dtoGetPokemonIdM;
    private static Method dtoGetPlayerIdM;
    private static Method dtoGetDisplayNameM;
    private static Method dtoGetOwnerNameM;
    private static Method dtoGetSpeciesM;
    private static Method dtoGetAspectsM;
    private static Method dtoGetLevelM;
    private static Method dtoGetBehaviourFlagsM;

    private static Constructor<?> pasturePktCtor;
    private static Method pasturePktSendM;
    private static Constructor<?> unpasturePktCtor;
    private static Method unpasturePktSendM;
    private static Constructor<?> unpastureAllPktCtor;
    private static Method unpastureAllPktSendM;
    private static Constructor<?> conflictPktCtor;
    private static Method conflictPktSendM;

    private static Method pcGetBoxesM;
    private static Method boxGetSlotsM;
    private static Method pokemonItemFromM;
    private static Method pokeGetUuidM;
    private static Method pokeGetLevelM;
    private static Method pokeGetShinyM;
    private static Method pokeIsLegendM;
    private static Method pokeIsMythM;
    private static Method pokeGetSpeciesM;
    private static Method speciesGetTranslatedNameM;
    private static Method speciesGetNameM;

    private PokeStonksCustomPastureScreen(MinecraftClient client, Screen pcguiScreen, Object pc,
                                          UUID pastureId, int limit, Object pasturedObservable,
                                          boolean canPasture, boolean canUnpastureOthers) {
        this.client = client;
        this.pcguiScreen = pcguiScreen;
        this.pc = pc;
        this.pastureId = pastureId;
        this.limit = limit;
        this.pasturedObservable = pasturedObservable;
        this.canPasture = canPasture;
        this.canUnpastureOthers = canUnpastureOthers;
    }

    public static boolean isPasturePcGui(Screen screen) {
        if (screen == null) return false;
        initReflection();
        if (pcguiGetConfigM == null || pastureConfigCls == null) return false;
        try {
            Object cfg = pcguiGetConfigM.invoke(screen);
            return pastureConfigCls.isInstance(cfg);
        } catch (Throwable ignored) {
            return false;
        }
    }

    public static void attach(MinecraftClient client, Screen pcguiScreen) {
        initReflection();
        if (client == null || pcguiScreen == null || !isPasturePcGui(pcguiScreen)) {
            return;
        }
        try {
            Object pc = pcguiGetPcM != null ? pcguiGetPcM.invoke(pcguiScreen) : null;
            Object cfg = pcguiGetConfigM.invoke(pcguiScreen);
            if (pc == null || cfg == null) return;

            UUID pastureId = (UUID) cfgGetPastureIdM.invoke(cfg);
            int limit = cfgGetLimitM != null ? ((Number) cfgGetLimitM.invoke(cfg)).intValue() : 16;
            Object obs = cfgGetPasturedM != null ? cfgGetPasturedM.invoke(cfg) : null;
            Object perm = cfgGetPermissionsM != null ? cfgGetPermissionsM.invoke(cfg) : null;

            boolean canP = perm == null || permCanPastureM == null || Boolean.TRUE.equals(permCanPastureM.invoke(perm));
            boolean canUnpOthers = perm != null && permCanUnpastureOthersM != null && Boolean.TRUE.equals(permCanUnpastureOthersM.invoke(perm));
            if (perm != null && permMaxPokemonM != null) {
                int maxP = ((Number) permMaxPokemonM.invoke(perm)).intValue();
                if (maxP > 0) limit = Math.min(limit, maxP);
            }

            PokeStonksCustomPastureScreen overlay = new PokeStonksCustomPastureScreen(
                    client, pcguiScreen, pc, pastureId, limit, obs, canP, canUnpOthers);

            ScreenEvents.afterRender(pcguiScreen).register((scr, context, mouseX, mouseY, delta) ->
                    overlay.render(context, mouseX, mouseY));

            ScreenMouseEvents.allowMouseClick(pcguiScreen).register((scr, mouseX, mouseY, button) ->
                    overlay.allowMouseClick((int) mouseX, (int) mouseY, button));

            ScreenMouseEvents.allowMouseScroll(pcguiScreen).register((scr, mouseX, mouseY, horiz, vert) ->
                    overlay.allowMouseScroll(mouseX, vert));

            ScreenKeyboardEvents.allowKeyPress(pcguiScreen).register((scr, key, scancode, modifiers) ->
                    overlay.allowKeyPress(key, modifiers));
        } catch (Throwable t) {
            GtsTrackerClient.LOGGER.warn("[PokéStonks] Impossible d'attacher l'interface Pâturage PokéStonks: {}", t.toString());
        }
    }

    private void render(DrawContext context, int mouseX, int mouseY) {
        TextRenderer tr = client.textRenderer;
        int w = pcguiScreen.width;
        int h = pcguiScreen.height;

        if (!GtsConfig.get().customPastureHud) {
            // Mode Classique : petit bouton discret en haut à droite pour revenir au style PokéStonks
            HudCanvasBridge bridge = getCanvasBridge();
            Object uiCanvas = bridge.isValid() ? bridge.createCanvas(context) : null;
            int bw = 112;
            int bx = w - bw - 8;
            int by = 8;
            drawMiniBtn(context, tr, bridge, uiCanvas, bx, by, bw, 16, "✦ Pâturage PokéStonks", mouseX, mouseY, COLOR_GREEN);
            return;
        }

        // Vide le depth-buffer de PCGUI (ModelWidget 3D) et passe au-dessus en Z
        context.draw();
        RenderSystem.clear(GL11.GL_DEPTH_BUFFER_BIT, MinecraftClient.IS_SYSTEM_MAC);
        context.getMatrices().push();
        context.getMatrices().translate(0.0f, 0.0f, 450.0f);

        // Masque complètement l'écran Cobblemon dessous
        context.fill(0, 0, w, h, 0xEE030A18);

        int winW = Math.min(w - 14, 560);
        int winH = Math.min(h - 14, 330);
        int wx = (w - winW) / 2;
        int wy = (h - winH) / 2;

        HudCanvasBridge bridge = getCanvasBridge();
        Object uiCanvas = bridge.isValid() ? bridge.createCanvas(context) : null;
        PokeStonksTheme theme = PokeStonksTheme.current();

        drawGtsWindowPanel(context, bridge, uiCanvas, wx, wy, winW, winH, 9.0f);

        int boxCount = Math.max(1, getBoxCount());
        if (currentBox >= boxCount) currentBox = boxCount - 1;
        if (currentBox < 0) currentBox = 0;

        // Barre de titre
        drawGtsPill(context, bridge, uiCanvas, wx + 6, wy + 6, winW - 12, 18, 5.0f, COLOR_PILL_DARK, theme.accent);
        drawScaledText(context, tr, "✦ PÂTURAGE POKÉSTONKS", wx + 12, wy + 11, 0.78f, COLOR_GREEN, true);

        int navX = wx + 150;
        drawMiniBtn(context, tr, bridge, uiCanvas, navX, wy + 8, 16, 14, "◀", mouseX, mouseY, COLOR_GOLD);
        drawScaledText(context, tr, "Boîte #" + (currentBox + 1) + "/" + boxCount, navX + 20, wy + 11, 0.70f, COLOR_WHITE, true);
        drawMiniBtn(context, tr, bridge, uiCanvas, navX + 76, wy + 8, 16, 14, "▶", mouseX, mouseY, COLOR_GOLD);

        int clsW = 106;
        int clsX = wx + winW - 24 - clsW - 5;
        drawMiniBtn(context, tr, bridge, uiCanvas, clsX, wy + 8, clsW, 14, "Pâturage Classique", mouseX, mouseY, COLOR_SUBTEXT);

        int closeX = wx + winW - 22;
        int closeY = wy + 8;
        boolean hovClose = mouseX >= closeX && mouseX < closeX + 14 && mouseY >= closeY && mouseY < closeY + 14;
        context.fill(closeX, closeY, closeX + 14, closeY + 14, hovClose ? 0xFF8C232E : 0xFF631820);
        drawRectBorder(context, closeX, closeY, 14, 14, COLOR_RED_URGENT);
        drawScaledText(context, tr, "✕", closeX + 4, closeY + 4, 0.75f, COLOR_WHITE, true);

        int bodyY = wy + 28;
        int footerY = wy + winH - 16;
        int bodyH = footerY - bodyY - 3;

        // =====================================================================
        // Colonne Gauche : Pokémon actuellement au Pâturage
        // =====================================================================
        int leftW = 205;
        int leftX = wx + 6;
        drawGtsPill(context, bridge, uiCanvas, leftX, bodyY, leftW, bodyH, 6.0f, COLOR_PILL_BG, COLOR_GREEN);

        List<PasturedEntry> pastured = readPasturedEntries();
        drawScaledText(context, tr, "Au pâturage (" + pastured.size() + "/" + limit + ")",
                leftX + 8, bodyY + 7, 0.68f, COLOR_GREEN, true);
        drawMiniBtn(context, tr, bridge, uiCanvas, leftX + leftW - 82, bodyY + 5, 76, 13,
                "Tout rappeler", mouseX, mouseY, pastured.isEmpty() ? COLOR_MUTED : COLOR_RED_URGENT);

        int listY = bodyY + 22;
        int rowH = 26;
        int maxRows = Math.max(1, (bodyH - 26) / (rowH + 2));
        if (pastureScroll > Math.max(0, pastured.size() - maxRows)) {
            pastureScroll = Math.max(0, pastured.size() - maxRows);
        }

        if (pastured.isEmpty()) {
            drawScaledText(context, tr, "Aucun Pokémon dans ce pâturage.",
                    leftX + 10, listY + 10, 0.60f, COLOR_MUTED, true);
            drawScaledText(context, tr, "Clique sur un Pokémon du PC à droite",
                    leftX + 10, listY + 21, 0.56f, COLOR_SUBTEXT, true);
            drawScaledText(context, tr, "pour l'envoyer se promener ici !",
                    leftX + 10, listY + 30, 0.56f, COLOR_SUBTEXT, true);
        } else {
            UUID myUuid = client.player != null ? client.player.getUuid() : null;
            int ry = listY;
            for (int i = pastureScroll; i < Math.min(pastured.size(), pastureScroll + maxRows); i++) {
                PasturedEntry pe = pastured.get(i);
                boolean hov = mouseX >= leftX + 6 && mouseX < leftX + leftW - 6 && mouseY >= ry && mouseY < ry + rowH;
                drawGtsPill(context, bridge, uiCanvas, leftX + 6, ry, leftW - 12, rowH, 4.0f,
                        hov ? 0xFF153763 : COLOR_PILL_DARK, pe.shiny() ? COLOR_GOLD : COLOR_PILL_BORDER);

                if (pe.icon() != null && !pe.icon().isEmpty()) {
                    drawScaledItem(context, pe.icon(), leftX + 8, ry + 2.5f, 1.3f);
                }
                drawScaledText(context, tr, truncate(tr, pe.name(), leftW - 100),
                        leftX + 31, ry + 4, 0.64f, pe.shiny() ? COLOR_GOLD : COLOR_WHITE, true);
                String sub = "Nv." + pe.level() + (pe.ownerName().isEmpty() ? "" : " · " + pe.ownerName());
                drawScaledText(context, tr, truncate(tr, sub, leftW - 100),
                        leftX + 31, ry + 14, 0.54f, COLOR_SUBTEXT, true);

                boolean canRecall = canUnpastureOthers || (myUuid != null && myUuid.equals(pe.playerId()));
                drawMiniBtn(context, tr, bridge, uiCanvas, leftX + leftW - 64, ry + 6, 16, 14,
                        pe.conflictEnabled() ? "⚔" : "🛡", mouseX, mouseY,
                        pe.conflictEnabled() ? COLOR_RED_URGENT : COLOR_SUBTEXT);
                drawMiniBtn(context, tr, bridge, uiCanvas, leftX + leftW - 45, ry + 6, 35, 14,
                        "Retirer", mouseX, mouseY, canRecall ? COLOR_GOLD : COLOR_MUTED);
                ry += rowH + 2;
            }
        }

        // =====================================================================
        // Colonne Droite : Grille 6x5 du PC + Recherche
        // =====================================================================
        int rightX = leftX + leftW + 6;
        int rightW = winW - 18 - leftW;
        drawGtsPill(context, bridge, uiCanvas, rightX, bodyY, rightW, bodyH, 6.0f, COLOR_PILL_BG, COLOR_PILL_BORDER);

        drawScaledText(context, tr, "Envoyer depuis le PC (1 clic) :",
                rightX + 8, bodyY + 7, 0.62f, COLOR_GOLD, true);

        int sbx = rightX + rightW - 140;
        int sbw = 132;
        drawGtsPill(context, bridge, uiCanvas, sbx, bodyY + 4, sbw, 14, 3.5f, COLOR_PILL_DARK,
                searchFocused ? theme.accent : COLOR_PILL_BORDER);
        String qVis = searchQuery.isEmpty() && !searchFocused ? "🔍 Filtrer boîte..." : searchQuery;
        if (searchFocused && (System.currentTimeMillis() / 500L) % 2L == 0L) qVis += "_";
        drawScaledText(context, tr, truncate(tr, qVis, sbw - 8),
                sbx + 4, bodyY + 8, 0.54f, searchQuery.isEmpty() && !searchFocused ? COLOR_MUTED : COLOR_WHITE, true);

        int gridX = rightX + 8;
        int gridY = bodyY + 22;
        int cellGap = 4;
        int cellW = (rightW - 16 - 5 * cellGap) / 6;
        int cellH = (bodyH - 28 - 4 * cellGap) / 5;
        String normQ = normalize(searchQuery);

        for (int s = 0; s < 30; s++) {
            int col = s % 6;
            int row = s / 6;
            int cx = gridX + col * (cellW + cellGap);
            int cy = gridY + row * (cellH + cellGap);
            Object mon = getBoxSlotMon(currentBox, s);
            boolean hov = mouseX >= cx && mouseX < cx + cellW && mouseY >= cy && mouseY < cy + cellH;
            boolean matchesSearch = true;
            if (mon != null && !normQ.isEmpty()) {
                matchesSearch = normalize(getPokemonName(mon)).contains(normQ);
            }

            if (mon == null) {
                drawGtsPill(context, bridge, uiCanvas, cx, cy, cellW, cellH, 4.0f,
                        hov ? 0x55122640 : 0x44071122, COLOR_PILL_BORDER);
            } else {
                UUID uid = getPokemonUuid(mon);
                boolean inPasture = isAlreadyPastured(pastured, uid);
                boolean shiny = isShiny(mon);
                boolean legend = isLegendaryOrMythical(mon);
                int border = inPasture ? COLOR_GREEN : (shiny ? COLOR_GOLD : (legend ? 0xFFD966FF : COLOR_PILL_BORDER));
                int bg = inPasture ? 0xFF123C29 : (hov ? 0xFF173D6E : COLOR_PILL_DARK);
                if (!matchesSearch) bg = 0x5508101D;

                drawGtsPill(context, bridge, uiCanvas, cx, cy, cellW, cellH, 4.0f, bg, border);
                ItemStack icon = getPcIcon(mon, uid);
                if (!icon.isEmpty()) {
                    float itemScale = Math.min(2.25f, Math.max(1.4f, (Math.min(cellW, cellH) - 10) / 16.0f));
                    float ix = cx + (cellW - 16.0f * itemScale) / 2.0f;
                    float iy = cy + Math.max(2.0f, (cellH - 16.0f * itemScale) / 2.0f - 2.0f);
                    drawScaledItem(context, icon, ix, iy, itemScale);
                }
                int lvl = getLevel(mon);
                drawScaledText(context, tr, "N." + lvl, cx + 3, cy + cellH - 10, 0.52f,
                        inPasture ? COLOR_GREEN : COLOR_WHITE, true);
                if (inPasture) {
                    drawScaledText(context, tr, "✓", cx + cellW - 10, cy + 3, 0.60f, COLOR_GREEN, true);
                } else if (shiny) {
                    drawScaledText(context, tr, "✦", cx + cellW - 9, cy + 3, 0.58f, COLOR_GOLD, true);
                }
            }
        }

        // Pied de page
        String foot = (System.currentTimeMillis() < feedbackUntilMs && !feedbackMsg.isEmpty())
                ? feedbackMsg
                : "Pâturage PokéStonks · Clic PC = envoyer au pâturage · Molette = changer de boîte";
        int footCol = (System.currentTimeMillis() < feedbackUntilMs && !feedbackMsg.isEmpty()) ? COLOR_GOLD : COLOR_SUBTEXT;
        drawScaledText(context, tr, foot, wx + 10, footerY + 2, 0.60f, footCol, true);
        context.getMatrices().pop();
    }

    private boolean allowMouseClick(int mouseX, int mouseY, int button) {
        if (!GtsConfig.get().customPastureHud) {
            if (button == 0) {
                int w = pcguiScreen.width;
                int bw = 112;
                int bx = w - bw - 8;
                int by = 8;
                if (mouseX >= bx && mouseX < bx + bw && mouseY >= by && mouseY < by + 16) {
                    GtsConfig.get().customPastureHud = true;
                    GtsConfig.save();
                    return false;
                }
            }
            return true;
        }
        if (button != 0) return false;

        int w = pcguiScreen.width;
        int h = pcguiScreen.height;
        int winW = Math.min(w - 14, 560);
        int winH = Math.min(h - 14, 330);
        int wx = (w - winW) / 2;
        int wy = (h - winH) / 2;

        // Fermer (ferme proprement PCGUI pour délier le pâturage côté serveur)
        int closeX = wx + winW - 22;
        int closeY = wy + 8;
        if (mouseX >= closeX && mouseX < closeX + 14 && mouseY >= closeY && mouseY < closeY + 14) {
            pcguiScreen.close();
            return false;
        }

        // Pâturage Classique
        int clsW = 106;
        int clsX = wx + winW - 24 - clsW - 5;
        if (mouseX >= clsX && mouseX < clsX + clsW && mouseY >= wy + 8 && mouseY < wy + 22) {
            GtsConfig.get().customPastureHud = false;
            GtsConfig.save();
            return false;
        }

        // Navigation boîtes
        int boxCount = Math.max(1, getBoxCount());
        int navX = wx + 150;
        if (mouseY >= wy + 8 && mouseY < wy + 22) {
            if (mouseX >= navX && mouseX < navX + 16) {
                currentBox = (currentBox - 1 + boxCount) % boxCount;
                return false;
            }
            if (mouseX >= navX + 76 && mouseX < navX + 92) {
                currentBox = (currentBox + 1) % boxCount;
                return false;
            }
        }

        int bodyY = wy + 28;
        int footerY = wy + winH - 16;
        int bodyH = footerY - bodyY - 3;

        int leftW = 205;
        int leftX = wx + 6;
        List<PasturedEntry> pastured = readPasturedEntries();

        // Tout rappeler
        if (mouseX >= leftX + leftW - 82 && mouseX < leftX + leftW - 6 && mouseY >= bodyY + 5 && mouseY < bodyY + 18) {
            if (!pastured.isEmpty()) {
                sendUnpastureAll();
                showFeedback("Rappel de tous vos Pokémon en cours...");
            }
            return false;
        }

        // Liste pâturage (Conflit / Retirer)
        int listY = bodyY + 22;
        int rowH = 26;
        int maxRows = Math.max(1, (bodyH - 26) / (rowH + 2));
        UUID myUuid = client.player != null ? client.player.getUuid() : null;
        int ry = listY;
        for (int i = pastureScroll; i < Math.min(pastured.size(), pastureScroll + maxRows); i++) {
            PasturedEntry pe = pastured.get(i);
            if (mouseY >= ry + 6 && mouseY < ry + 20) {
                if (mouseX >= leftX + leftW - 64 && mouseX < leftX + leftW - 48) {
                    sendSetConflict(pe.pokemonId(), !pe.conflictEnabled());
                    showFeedback(pe.name() + " : mode " + (!pe.conflictEnabled() ? "Défense activé" : "Pacifique"));
                    return false;
                }
                if (mouseX >= leftX + leftW - 45 && mouseX < leftX + leftW - 10) {
                    boolean canRecall = canUnpastureOthers || (myUuid != null && myUuid.equals(pe.playerId()));
                    if (canRecall) {
                        sendUnpasture(pe.pokemonId());
                        showFeedback(pe.name() + " retiré du pâturage.");
                    } else {
                        showFeedback("Ce Pokémon appartient à " + pe.ownerName() + ".");
                    }
                    return false;
                }
            }
            ry += rowH + 2;
        }

        int rightX = leftX + leftW + 6;
        int rightW = winW - 18 - leftW;
        int sbx = rightX + rightW - 140;
        if (mouseX >= sbx && mouseX < sbx + 132 && mouseY >= bodyY + 4 && mouseY < bodyY + 18) {
            searchFocused = true;
            return false;
        }
        searchFocused = false;

        // Grille PC -> Envoyer au pâturage
        int gridX = rightX + 8;
        int gridY = bodyY + 22;
        int cellGap = 4;
        int cellW = (rightW - 16 - 5 * cellGap) / 6;
        int cellH = (bodyH - 28 - 4 * cellGap) / 5;
        for (int s = 0; s < 30; s++) {
            int col = s % 6;
            int row = s / 6;
            int cx = gridX + col * (cellW + cellGap);
            int cy = gridY + row * (cellH + cellGap);
            if (mouseX >= cx && mouseX < cx + cellW && mouseY >= cy && mouseY < cy + cellH) {
                Object mon = getBoxSlotMon(currentBox, s);
                if (mon != null) {
                    UUID uid = getPokemonUuid(mon);
                    if (uid != null) {
                        if (isAlreadyPastured(pastured, uid)) {
                            sendUnpasture(uid);
                            showFeedback(getPokemonName(mon) + " retiré du pâturage.");
                        } else if (!canPasture) {
                            showFeedback("Permission refusée pour ce pâturage.");
                        } else if (pastured.size() >= limit) {
                            showFeedback("Pâturage plein (" + pastured.size() + "/" + limit + ").");
                        } else {
                            sendPasture(uid);
                            showFeedback(getPokemonName(mon) + " envoyé au pâturage !");
                        }
                    }
                }
                return false;
            }
        }
        return false;
    }

    private boolean allowMouseScroll(double mouseX, double verticalAmount) {
        if (!GtsConfig.get().customPastureHud) {
            return true;
        }
        int winW = Math.min(pcguiScreen.width - 14, 560);
        int wx = (pcguiScreen.width - winW) / 2;
        int dir = verticalAmount > 0 ? -1 : 1;
        if (mouseX < wx + 215) {
            pastureScroll = Math.max(0, pastureScroll + dir);
        } else {
            int boxCount = Math.max(1, getBoxCount());
            currentBox = (currentBox + dir + boxCount) % boxCount;
        }
        return false;
    }

    private boolean allowKeyPress(int keyCode, int modifiers) {
        if (!GtsConfig.get().customPastureHud) {
            return true;
        }
        if (keyCode == GLFW.GLFW_KEY_ESCAPE) {
            return true; // Laisse PCGUI gérer ESC et fermer le pâturage proprement
        }
        if (searchFocused) {
            if (keyCode == GLFW.GLFW_KEY_BACKSPACE && !searchQuery.isEmpty()) {
                searchQuery = searchQuery.substring(0, searchQuery.length() - 1);
                return false;
            }
            if (keyCode >= GLFW.GLFW_KEY_A && keyCode <= GLFW.GLFW_KEY_Z && searchQuery.length() < 24) {
                char c = (char) ('a' + (keyCode - GLFW.GLFW_KEY_A));
                searchQuery += c;
                return false;
            }
            if (keyCode >= GLFW.GLFW_KEY_0 && keyCode <= GLFW.GLFW_KEY_9 && searchQuery.length() < 24) {
                char c = (char) ('0' + (keyCode - GLFW.GLFW_KEY_0));
                searchQuery += c;
                return false;
            }
            if (keyCode == GLFW.GLFW_KEY_SPACE && searchQuery.length() < 24) {
                searchQuery += ' ';
                return false;
            }
        }
        return false;
    }

    private void showFeedback(String msg) {
        this.feedbackMsg = msg;
        this.feedbackUntilMs = System.currentTimeMillis() + 3500L;
    }

    @SuppressWarnings("unchecked")
    private List<PasturedEntry> readPasturedEntries() {
        List<PasturedEntry> out = new ArrayList<>();
        if (pasturedObservable == null || obsGetM == null) return out;
        try {
            Object raw = obsGetM.invoke(pasturedObservable);
            if (raw instanceof List<?> list) {
                for (Object dto : list) {
                    if (dto == null) continue;
                    UUID pokeId = (UUID) dtoGetPokemonIdM.invoke(dto);
                    UUID playerId = (UUID) dtoGetPlayerIdM.invoke(dto);
                    Object dispObj = dtoGetDisplayNameM.invoke(dto);
                    String name = dispObj instanceof Text t ? t.getString() : String.valueOf(dispObj);
                    String owner = String.valueOf(dtoGetOwnerNameM.invoke(dto));
                    Object spId = dtoGetSpeciesM.invoke(dto);
                    Set<String> aspects = (Set<String>) dtoGetAspectsM.invoke(dto);
                    int lvl = ((Number) dtoGetLevelM.invoke(dto)).intValue();
                    Set<?> flags = dtoGetBehaviourFlagsM != null ? (Set<?>) dtoGetBehaviourFlagsM.invoke(dto) : Set.of();

                    boolean shiny = aspects != null && aspects.contains("shiny");
                    boolean conflict = flags != null && !flags.isEmpty();
                    String spStr = spId != null ? spId.toString() : "";
                    String spShort = spStr.contains(":") ? spStr.substring(spStr.indexOf(':') + 1) : spStr;
                    ItemStack icon = speciesIconCache.computeIfAbsent(spShort,
                            k -> PokeStonksPlayerTracker.resolveSpeciesIcon(k));

                    out.add(new PasturedEntry(pokeId, playerId, name, owner, lvl, shiny, conflict, icon));
                }
            }
        } catch (Throwable ignored) {
        }
        return out;
    }

    private static boolean isAlreadyPastured(List<PasturedEntry> pastured, UUID uid) {
        if (uid == null) return false;
        for (PasturedEntry e : pastured) {
            if (uid.equals(e.pokemonId())) return true;
        }
        return false;
    }

    private int getBoxCount() {
        if (pc == null || pcGetBoxesM == null) return 30;
        try {
            List<?> boxes = (List<?>) pcGetBoxesM.invoke(pc);
            return boxes != null ? boxes.size() : 30;
        } catch (Throwable ignored) {
            return 30;
        }
    }

    private Object getBoxSlotMon(int boxIdx, int slotIdx) {
        if (pc == null || pcGetBoxesM == null || boxGetSlotsM == null) return null;
        try {
            List<?> boxes = (List<?>) pcGetBoxesM.invoke(pc);
            if (boxes == null || boxIdx < 0 || boxIdx >= boxes.size()) return null;
            Object box = boxes.get(boxIdx);
            if (box == null) return null;
            List<?> slots = (List<?>) boxGetSlotsM.invoke(box);
            return (slots != null && slotIdx >= 0 && slotIdx < slots.size()) ? slots.get(slotIdx) : null;
        } catch (Throwable ignored) {
            return null;
        }
    }

    private ItemStack getPcIcon(Object mon, UUID uid) {
        if (uid != null && pcIconCache.containsKey(uid)) {
            return pcIconCache.get(uid);
        }
        ItemStack icon = ItemStack.EMPTY;
        try {
            if (pokemonItemFromM != null) {
                Object st = pokemonItemFromM.invoke(null, mon, 1);
                if (st instanceof ItemStack is) icon = is;
            }
        } catch (Throwable ignored) {
        }
        if (uid != null && !icon.isEmpty()) {
            pcIconCache.put(uid, icon);
        }
        return icon;
    }

    private void sendPasture(UUID pokemonId) {
        try {
            if (pasturePktCtor != null && pasturePktSendM != null) {
                Object pkt = pasturePktCtor.newInstance(pokemonId, pastureId);
                pasturePktSendM.invoke(pkt);
            }
        } catch (Throwable ignored) {
        }
    }

    private void sendUnpasture(UUID pokemonId) {
        try {
            if (unpasturePktCtor != null && unpasturePktSendM != null) {
                Object pkt = unpasturePktCtor.newInstance(pastureId, pokemonId);
                unpasturePktSendM.invoke(pkt);
            }
        } catch (Throwable ignored) {
        }
    }

    private void sendUnpastureAll() {
        try {
            if (unpastureAllPktCtor != null && unpastureAllPktSendM != null) {
                Object pkt = unpastureAllPktCtor.newInstance(pastureId);
                unpastureAllPktSendM.invoke(pkt);
            }
        } catch (Throwable ignored) {
        }
    }

    private void sendSetConflict(UUID pokemonId, boolean enabled) {
        try {
            if (conflictPktCtor != null && conflictPktSendM != null) {
                Object pkt = conflictPktCtor.newInstance(pokemonId, enabled);
                conflictPktSendM.invoke(pkt);
            }
        } catch (Throwable ignored) {
        }
    }

    private static void drawScaledItem(DrawContext context, ItemStack stack, float x, float y, float scale) {
        context.getMatrices().push();
        context.getMatrices().translate(x, y, 0.0f);
        context.getMatrices().scale(scale, scale, 1.0f);
        context.drawItem(stack, 0, 0);
        context.getMatrices().pop();
    }

    private static void drawMiniBtn(DrawContext context, TextRenderer tr, HudCanvasBridge bridge, Object uiCanvas,
                                    int x, int y, int w, int h, String lbl, int mx, int my, int color) {
        boolean hov = mx >= x && mx < x + w && my >= y && my < y + h;
        drawGtsPill(context, bridge, uiCanvas, x, y, w, h, 4.0f, hov ? 0xFF1760B8 : COLOR_PILL_BG, color);
        int lw = Math.round(tr.getWidth(lbl) * 0.56f);
        drawScaledText(context, tr, truncate(tr, lbl, w - 4),
                x + Math.max(2, (w - lw) / 2.0f), y + 4.0f, 0.56f, color, true);
    }

    private static UUID getPokemonUuid(Object mon) {
        try {
            return mon != null && pokeGetUuidM != null ? (UUID) pokeGetUuidM.invoke(mon) : null;
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static int getLevel(Object mon) {
        try {
            return mon != null && pokeGetLevelM != null ? ((Number) pokeGetLevelM.invoke(mon)).intValue() : 1;
        } catch (Throwable ignored) {
            return 1;
        }
    }

    private static boolean isShiny(Object mon) {
        try {
            return mon != null && pokeGetShinyM != null && Boolean.TRUE.equals(pokeGetShinyM.invoke(mon));
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static boolean isLegendaryOrMythical(Object mon) {
        try {
            if (mon == null) return false;
            boolean l = pokeIsLegendM != null && Boolean.TRUE.equals(pokeIsLegendM.invoke(mon));
            boolean m = pokeIsMythM != null && Boolean.TRUE.equals(pokeIsMythM.invoke(mon));
            return l || m;
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static String getPokemonName(Object mon) {
        try {
            if (mon == null || pokeGetSpeciesM == null) return "Pokémon";
            Object sp = pokeGetSpeciesM.invoke(mon);
            if (sp == null) return "Pokémon";
            if (speciesGetTranslatedNameM != null) {
                Object tr = speciesGetTranslatedNameM.invoke(sp);
                if (tr instanceof Text t) return t.getString();
                if (tr != null) return tr.toString();
            }
            if (speciesGetNameM != null) {
                return String.valueOf(speciesGetNameM.invoke(sp));
            }
        } catch (Throwable ignored) {
        }
        return "Pokémon";
    }

    private static String normalize(String s) {
        if (s == null) return "";
        return Normalizer.normalize(s, Normalizer.Form.NFD)
                .replaceAll("\\p{M}+", "")
                .toLowerCase(Locale.ROOT)
                .trim();
    }

    private static void initReflection() {
        if (reflInit) return;
        reflInit = true;
        try {
            Class<?> pcguiCls = Class.forName("com.cobblemon.mod.common.client.gui.pc.PCGUI");
            pcguiGetPcM = pcguiCls.getMethod("getPc");
            pcguiGetConfigM = pcguiCls.getMethod("getConfiguration");

            pastureConfigCls = Class.forName("com.cobblemon.mod.common.client.gui.pasture.PasturePCGUIConfiguration");
            cfgGetPastureIdM = pastureConfigCls.getMethod("getPastureId");
            cfgGetLimitM = pastureConfigCls.getMethod("getLimit");
            cfgGetPasturedM = pastureConfigCls.getMethod("getPasturedPokemon");
            cfgGetPermissionsM = pastureConfigCls.getMethod("getPermissions");

            Class<?> obsCls = Class.forName("com.cobblemon.mod.common.api.reactive.SettableObservable");
            obsGetM = obsCls.getMethod("get");

            Class<?> permCls = Class.forName("com.cobblemon.mod.common.api.pasture.PasturePermissions");
            permCanPastureM = permCls.getMethod("getCanPasture");
            permCanUnpastureOthersM = permCls.getMethod("getCanUnpastureOthers");
            permMaxPokemonM = permCls.getMethod("getMaxPokemon");

            Class<?> dtoCls = Class.forName("com.cobblemon.mod.common.net.messages.client.pasture.OpenPasturePacket$PasturePokemonDataDTO");
            dtoGetPokemonIdM = dtoCls.getMethod("getPokemonId");
            dtoGetPlayerIdM = dtoCls.getMethod("getPlayerId");
            dtoGetDisplayNameM = dtoCls.getMethod("getDisplayName");
            dtoGetOwnerNameM = dtoCls.getMethod("getOwnerName");
            dtoGetSpeciesM = dtoCls.getMethod("getSpecies");
            dtoGetAspectsM = dtoCls.getMethod("getAspects");
            dtoGetLevelM = dtoCls.getMethod("getLevel");
            dtoGetBehaviourFlagsM = dtoCls.getMethod("getBehaviourFlags");

            Class<?> pasturePktCls = Class.forName("com.cobblemon.mod.common.net.messages.server.pasture.PasturePokemonPacket");
            pasturePktCtor = pasturePktCls.getConstructor(UUID.class, UUID.class);
            pasturePktSendM = pasturePktCls.getMethod("sendToServer");

            Class<?> unpasturePktCls = Class.forName("com.cobblemon.mod.common.net.messages.server.pasture.UnpasturePokemonPacket");
            unpasturePktCtor = unpasturePktCls.getConstructor(UUID.class, UUID.class);
            unpasturePktSendM = unpasturePktCls.getMethod("sendToServer");

            Class<?> unpastureAllPktCls = Class.forName("com.cobblemon.mod.common.net.messages.server.pasture.UnpastureAllPokemonPacket");
            unpastureAllPktCtor = unpastureAllPktCls.getConstructor(UUID.class);
            unpastureAllPktSendM = unpastureAllPktCls.getMethod("sendToServer");

            Class<?> conflictPktCls = Class.forName("com.cobblemon.mod.common.net.messages.server.pasture.SetPastureConflictPacket");
            conflictPktCtor = conflictPktCls.getConstructor(UUID.class, boolean.class);
            conflictPktSendM = conflictPktCls.getMethod("sendToServer");

            Class<?> pcCls = Class.forName("com.cobblemon.mod.common.client.storage.ClientPC");
            pcGetBoxesM = pcCls.getMethod("getBoxes");
            Class<?> boxCls = Class.forName("com.cobblemon.mod.common.client.storage.ClientBox");
            boxGetSlotsM = boxCls.getMethod("getSlots");

            Class<?> pokeCls = Class.forName("com.cobblemon.mod.common.pokemon.Pokemon");
            pokeGetUuidM = pokeCls.getMethod("getUuid");
            pokeGetLevelM = pokeCls.getMethod("getLevel");
            pokeGetShinyM = pokeCls.getMethod("getShiny");
            pokeIsLegendM = pokeCls.getMethod("isLegendary");
            pokeIsMythM = pokeCls.getMethod("isMythical");
            pokeGetSpeciesM = pokeCls.getMethod("getSpecies");
            Class<?> spCls = Class.forName("com.cobblemon.mod.common.pokemon.Species");
            speciesGetTranslatedNameM = spCls.getMethod("getTranslatedName");
            speciesGetNameM = spCls.getMethod("getName");
            Class<?> itemCls = Class.forName("com.cobblemon.mod.common.item.PokemonItem");
            pokemonItemFromM = itemCls.getMethod("from", pokeCls, int.class);
        } catch (Throwable t) {
            GtsTrackerClient.LOGGER.warn("[PokéStonks] Erreur réflexion Pâturage: {}", t.toString());
        }
    }
}
