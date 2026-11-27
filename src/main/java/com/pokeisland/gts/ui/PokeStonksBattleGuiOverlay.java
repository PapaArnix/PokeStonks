package com.pokeisland.gts.ui;

import com.pokeisland.gts.client.GtsConfig;
import com.pokeisland.gts.hud.PokeStonksPlayerTracker;
import com.pokeisland.gts.ui.PokeStonksInGameHud.HudCanvasBridge;
import com.pokeisland.gts.ui.PokeStonksInGameHud.HudType;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.fabricmc.fabric.api.client.screen.v1.ScreenMouseEvents;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.Drawable;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.item.ItemStack;
import net.minecraft.text.Text;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import static com.pokeisland.gts.ui.PokeStonksInGameHud.*;

/**
 * Remplace proprement le rendu visuel de BattleGUI (Attaque / Équipe / Capturer / Fuite,
 * sélection d'attaques, changement de Pokémon et masquage du BattleMessagePane vanilla dans BattleGUI)
 * par une interface GTS PokeIsland sans aucun Mixin.
 */
public final class PokeStonksBattleGuiOverlay {

    private record HitAction(int x, int y, int w, int h, Runnable action) {
        boolean contains(double mx, double my) {
            return mx >= x && mx < x + w && my >= y && my < y + h;
        }
    }

    private static final List<HitAction> HITS = new ArrayList<>();
    private static Field screenDrawablesField;
    private static Field screenChildrenField;
    private static boolean screenFieldsChecked = false;

    private static boolean battleRefChecked = false;
    private static Method getCurrentActionSelectionMethod;
    private static Method getActorMethod;
    private static Method changeActionSelectionMethod;
    private static Method deriveRootActionSelectionMethod;
    private static Method getRequestMethod;

    // General
    private static Class<?> generalSelectionClass;
    private static Method generalGetTilesMethod;
    private static Method optionGetTextMethod;
    private static Method optionGetOnClickMethod;

    // Move
    private static Class<?> moveSelectionClass;
    private static Method moveGetMoveTilesMethod;
    private static Method moveGetGimmickButtonsMethod;
    private static Method moveTileGetMoveMethod;
    private static Method moveTileGetTemplateMethod;
    private static Method moveTileGetElementalTypeMethod;
    private static Method moveTileGetSelectableMethod;
    private static Method moveTileOnClickMethod;
    private static Method inBattleMoveGetPpMethod;
    private static Method inBattleMoveGetMaxPpMethod;
    private static Method moveTemplateGetDisplayNameMethod;
    private static Method moveTemplateGetPowerMethod;
    private static Method moveTemplateGetAccuracyMethod;
    private static Method moveTemplateGetDamageCategoryMethod;
    private static Method typeGetDisplayNameMethod;
    private static Method typeGetHueMethod;
    private static Method moveGetMoveSetMethod;
    private static Method moveGetBaseTilesMethod;
    private static Method moveSetMoveTilesMethod;
    private static Method movesetGetCanTeraMethod;
    private static Field gimmickTextureField;
    private static Method gimmickGetToggledMethod;
    private static Method gimmickSetToggledMethod;
    private static Method gimmickToggleMethod;
    private static Method gimmickGetTilesMethod;
    private static Field battleGuiMessagePaneField;

    // Switch
    private static Class<?> switchSelectionClass;
    private static Method switchGetTilesMethod;
    private static Method switchMousePrimaryClickedMethod;
    private static Method switchTileGetXMethod;
    private static Method switchTileGetYMethod;
    private static Method switchTileGetPokemonMethod;
    private static Method switchTileIsFaintedMethod;
    private static Method switchTileIsInBattleMethod;
    private static Method pokemonGetSpeciesMethod;
    private static Method pokemonGetLevelMethod;
    private static Method pokemonGetCurrentHealthMethod;
    private static Method pokemonGetMaxHealthMethod;
    private static Method pokemonGetDisplayNameMethod;
    private static Method pokemonGetShinyMethod;
    private static Method pokemonGetAspectsMethod;

    private PokeStonksBattleGuiOverlay() {}

    public static void attach(MinecraftClient client, Screen screen) {
        initBattleReflection();
        initScreenFields();

        ScreenEvents.beforeRender(screen).register((scr, context, mouseX, mouseY, tickDelta) -> {
            GtsConfig cfg = GtsConfig.get();
            cfg.ensureLayoutsInitialized();
            boolean hideLog = cfg.battleLogLayout.enabled;
            boolean hideActions = cfg.battleMenuLayout.enabled;
            stripVanillaDrawables(scr, hideLog, hideActions);
        });

        ScreenEvents.afterRender(screen).register((scr, context, mouseX, mouseY, tickDelta) -> {
            if (client == null || client.player == null || client.world == null) return;
            int sw = client.getWindow().getScaledWidth();
            int sh = client.getWindow().getScaledHeight();
            GtsConfig cfg = GtsConfig.get();

            if (!cfg.hideNonCombatHudsInBattle) {
                for (HudType type : HudType.values()) {
                    if (type.combatOnly) continue;
                    GtsConfig.HudLayout layout = getLayout(type);
                    if (layout.enabled && hasContent(type, false)) {
                        renderSingleHud(context, client.textRenderer, type, sw, sh, false, 1.0f);
                    }
                }
            }

            if (getLayout(HudType.BATTLE_ALLY).enabled && hasContent(HudType.BATTLE_ALLY, false)) {
                renderSingleHud(context, client.textRenderer, HudType.BATTLE_ALLY, sw, sh, false, 1.0f);
            }
            if (getLayout(HudType.BATTLE_ENEMY).enabled && hasContent(HudType.BATTLE_ENEMY, false)) {
                renderSingleHud(context, client.textRenderer, HudType.BATTLE_ENEMY, sw, sh, false, 1.0f);
            }
            if (getLayout(HudType.BATTLE_LOG).enabled && hasContent(HudType.BATTLE_LOG, false)) {
                renderSingleHud(context, client.textRenderer, HudType.BATTLE_LOG, sw, sh, false, 1.0f);
            }

            if (cfg.battleMenuLayout.enabled) {
                renderGtsBattleActionMenu(context, client.textRenderer, scr, sw, sh, mouseX, mouseY);
            } else {
                HITS.clear();
            }
        });

        ScreenMouseEvents.allowMouseClick(screen).register((scr, mouseX, mouseY, button) -> {
            if (button == 0) {
                for (int i = HITS.size() - 1; i >= 0; i--) {
                    HitAction hit = HITS.get(i);
                    if (hit.contains(mouseX, mouseY)) {
                        try {
                            hit.action().run();
                        } catch (Throwable ignored) {
                        }
                        return false;
                    }
                }
            }
            return true;
        });
    }

    private static void stripVanillaDrawables(Screen screen, boolean hideLog, boolean hideActions) {
        try {
            if (screenDrawablesField != null && screenDrawablesField.get(screen) instanceof List<?> drawables) {
                drawables.removeIf(d -> shouldHideWidget(d, hideLog, hideActions));
            }
            if (hideLog && screenChildrenField != null && screenChildrenField.get(screen) instanceof List<?> children) {
                children.removeIf(c -> c != null && c.getClass().getName().endsWith("BattleMessagePane"));
            }
            if (hideLog && battleGuiMessagePaneField != null) {
                Object pane = battleGuiMessagePaneField.get(screen);
                if (pane != null) {
                    try {
                        pane.getClass().getMethod("setY", int.class).invoke(pane, -10000);
                    } catch (Throwable ignored) {
                    }
                }
            }
        } catch (Throwable ignored) {
        }
    }

    private static boolean shouldHideWidget(Object obj, boolean hideLog, boolean hideActions) {
        if (obj == null) return false;
        String cn = obj.getClass().getName();
        if (hideLog && cn.endsWith("BattleMessagePane")) {
            return true;
        }
        if (hideActions && (cn.endsWith("BattleGeneralActionSelection")
                || cn.endsWith("BattleMoveSelection")
                || cn.endsWith("BattleSwitchPokemonSelection"))) {
            return true;
        }
        return false;
    }

    private static void renderGtsBattleActionMenu(
            DrawContext context,
            TextRenderer tr,
            Screen battleGui,
            int sw,
            int sh,
            int mouseX,
            int mouseY
    ) {
        HITS.clear();
        if (getCurrentActionSelectionMethod == null) return;

        Object selection;
        try {
            selection = getCurrentActionSelectionMethod.invoke(battleGui);
        } catch (Throwable t) {
            return;
        }
        if (selection == null) return;

        HudCanvasBridge bridge = PokeStonksInGameHud.getCanvasBridge();
        Object uiCanvas = bridge.isValid() ? bridge.createCanvas(context) : null;

        if (generalSelectionClass != null && generalSelectionClass.isInstance(selection)) {
            renderGeneralMenu(context, tr, bridge, uiCanvas, battleGui, selection, sw, sh, mouseX, mouseY);
        } else if (moveSelectionClass != null && moveSelectionClass.isInstance(selection)) {
            renderMoveMenu(context, tr, bridge, uiCanvas, battleGui, selection, sw, sh, mouseX, mouseY);
        } else if (switchSelectionClass != null && switchSelectionClass.isInstance(selection)) {
            renderSwitchMenu(context, tr, bridge, uiCanvas, battleGui, selection, sw, sh, mouseX, mouseY);
        }
    }

    private static void renderGeneralMenu(
            DrawContext context,
            TextRenderer tr,
            HudCanvasBridge bridge,
            Object uiCanvas,
            Screen battleGui,
            Object selection,
            int sw, int sh, int mx, int my
    ) {
        try {
            if (!(generalGetTilesMethod.invoke(selection) instanceof List<?> tiles) || tiles.isEmpty()) {
                return;
            }
            int cols = 2;
            int rows = (tiles.size() + 1) / 2;
            int btnW = 92;
            int btnH = 22;
            int gap = 4;
            int panelW = 10 + cols * btnW + (cols - 1) * gap;
            int panelH = 24 + rows * btnH + (rows - 1) * gap + 4;

            GtsConfig.HudLayout layout = getLayout(HudType.BATTLE_MENU);
            float scale = GtsConfig.clamp(layout.scale, 0.5f, 1.75f);
            float availW = Math.max(1.0f, sw - 2 * MARGIN - panelW * scale);
            float availH = Math.max(1.0f, sh - 2 * MARGIN - panelH * scale);
            float ox = MARGIN + availW * GtsConfig.clamp(layout.x, 0.0f, 1.0f);
            float oy = MARGIN + availH * GtsConfig.clamp(layout.y, 0.0f, 1.0f);
            int lmx = Math.round((mx - ox) / scale);
            int lmy = Math.round((my - oy) / scale);

            context.getMatrices().push();
            context.getMatrices().translate(ox, oy, 0.0f);
            context.getMatrices().scale(scale, scale, 1.0f);

            drawGtsWindowPanel(context, bridge, uiCanvas, 0, 0, panelW, panelH, 8.5f);
            drawGtsPill(context, bridge, uiCanvas, 4, 4, panelW - 8, 14, 4.5f, COLOR_PILL_BG, COLOR_GOLD);
            drawScaledText(context, tr, "⚔ ACTION DE COMBAT", 9, 7.5f, 0.72f, COLOR_GOLD, true);

            for (int i = 0; i < tiles.size(); i++) {
                Object tile = tiles.get(i);
                int col = i % cols;
                int row = i / cols;
                int bx = 5 + col * (btnW + gap);
                int by = 21 + row * (btnH + gap);

                String label = "Action";
                if (optionGetTextMethod != null && optionGetTextMethod.invoke(tile) instanceof Text txt) {
                    label = txt.getString().trim();
                }
                int accent = accentForActionLabel(label);
                boolean hov = lmx >= bx && lmx < bx + btnW && lmy >= by && lmy < by + btnH;

                drawGtsPill(context, bridge, uiCanvas, bx, by, btnW, btnH, 5.0f,
                        hov ? 0xEB15549E : COLOR_PILL_DARK, hov ? COLOR_GOLD : accent);

                String icon = symbolForActionLabel(label);
                String full = icon + " " + label;
                int fw = Math.round(tr.getWidth(full) * 0.80f);
                drawScaledText(context, tr, full, bx + (btnW - fw) / 2.0f, by + 7.5f, 0.80f, hov ? COLOR_GOLD : accent, true);

                Object onClickObj = optionGetOnClickMethod != null ? optionGetOnClickMethod.invoke(tile) : null;
                if (onClickObj != null) {
                    addScaledHit(ox, oy, scale, bx, by, btnW, btnH, () -> invokeKotlinFunction0(onClickObj));
                }
            }
            context.getMatrices().pop();
        } catch (Throwable ignored) {
        }
    }

    private static void renderMoveMenu(
            DrawContext context,
            TextRenderer tr,
            HudCanvasBridge bridge,
            Object uiCanvas,
            Screen battleGui,
            Object selection,
            int sw, int sh, int mx, int my
    ) {
        try {
            if (!(moveGetMoveTilesMethod.invoke(selection) instanceof List<?> tiles) || tiles.isEmpty()) {
                return;
            }
            List<?> gimmicks = (moveGetGimmickButtonsMethod != null
                    && moveGetGimmickButtonsMethod.invoke(selection) instanceof List<?> gl)
                    ? gl : List.of();
            boolean hasGimmicks = !gimmicks.isEmpty();

            int cols = 2;
            int rows = (tiles.size() + 1) / 2;
            int cardW = 114;
            int cardH = 34;
            int gap = 4;
            int panelW = 10 + cols * cardW + (cols - 1) * gap;
            int panelH = 26 + rows * cardH + (rows - 1) * gap + (hasGimmicks ? 22 : 4);

            GtsConfig.HudLayout layout = getLayout(HudType.BATTLE_MENU);
            float scale = GtsConfig.clamp(layout.scale, 0.5f, 1.75f);
            float availW = Math.max(1.0f, sw - 2 * MARGIN - panelW * scale);
            float availH = Math.max(1.0f, sh - 2 * MARGIN - panelH * scale);
            float ox = MARGIN + availW * GtsConfig.clamp(layout.x, 0.0f, 1.0f);
            float oy = MARGIN + availH * GtsConfig.clamp(layout.y, 0.0f, 1.0f);
            int lmx = Math.round((mx - ox) / scale);
            int lmy = Math.round((my - oy) / scale);

            context.getMatrices().push();
            context.getMatrices().translate(ox, oy, 0.0f);
            context.getMatrices().scale(scale, scale, 1.0f);

            drawGtsWindowPanel(context, bridge, uiCanvas, 0, 0, panelW, panelH, 8.5f);
            drawGtsPill(context, bridge, uiCanvas, 4, 4, panelW - 8, 16, 4.5f, COLOR_PILL_BG, COLOR_GOLD);
            drawScaledText(context, tr, "⚔ CHOISIR UNE ATTAQUE", 9, 8.5f, 0.72f, COLOR_GOLD, true);

            // Bouton Retour en haut à droite du panneau
            int backW = 46;
            int backX = panelW - backW - 6;
            int backY = 5;
            boolean hovBack = lmx >= backX && lmx < backX + backW && lmy >= backY && lmy < backY + 14;
            context.fill(backX, backY, backX + backW, backY + 14, hovBack ? 0xFF8C232E : 0xFF631820);
            drawRectBorder(context, backX, backY, backW, 14, hovBack ? COLOR_WHITE : COLOR_RED_URGENT);
            drawScaledText(context, tr, "← Retour", backX + 4, backY + 3.5f, 0.68f, COLOR_WHITE, true);
            addScaledHit(ox, oy, scale, backX, backY, backW, 14, () -> returnToRootSelection(battleGui, selection));

            for (int i = 0; i < tiles.size(); i++) {
                Object tile = tiles.get(i);
                int col = i % cols;
                int row = i / cols;
                int bx = 5 + col * (cardW + gap);
                int by = 23 + row * (cardH + gap);

                boolean selectable = moveTileGetSelectableMethod == null
                        || Boolean.TRUE.equals(moveTileGetSelectableMethod.invoke(tile));
                Object move = moveTileGetMoveMethod != null ? moveTileGetMoveMethod.invoke(tile) : null;
                Object tpl = moveTileGetTemplateMethod != null ? moveTileGetTemplateMethod.invoke(tile) : null;
                Object elType = moveTileGetElementalTypeMethod != null ? moveTileGetElementalTypeMethod.invoke(tile) : null;

                String moveName = "Attaque";
                if (tpl != null && moveTemplateGetDisplayNameMethod != null
                        && moveTemplateGetDisplayNameMethod.invoke(tpl) instanceof Text txt) {
                    moveName = txt.getString().trim();
                }

                String typeName = "";
                int typeCol = COLOR_PILL_BORDER;
                if (elType != null) {
                    if (typeGetDisplayNameMethod != null && typeGetDisplayNameMethod.invoke(elType) instanceof Text txt) {
                        typeName = txt.getString().trim();
                    }
                    if (typeGetHueMethod != null && typeGetHueMethod.invoke(elType) instanceof Number n) {
                        typeCol = 0xFF000000 | (n.intValue() & 0x00FFFFFF);
                    }
                }

                int pp = (move != null && inBattleMoveGetPpMethod != null && inBattleMoveGetPpMethod.invoke(move) instanceof Number n)
                        ? n.intValue() : 0;
                int maxPp = (move != null && inBattleMoveGetMaxPpMethod != null && inBattleMoveGetMaxPpMethod.invoke(move) instanceof Number n)
                        ? n.intValue() : 0;

                double power = (tpl != null && moveTemplateGetPowerMethod != null && moveTemplateGetPowerMethod.invoke(tpl) instanceof Number n)
                        ? n.doubleValue() : 0.0;
                String catTag = "STA";
                if (tpl != null && moveTemplateGetDamageCategoryMethod != null) {
                    Object cat = moveTemplateGetDamageCategoryMethod.invoke(tpl);
                    if (cat != null) {
                        String cs = cat.toString().toUpperCase(Locale.ROOT);
                        if (cs.contains("PHYS")) catTag = "PHY";
                        else if (cs.contains("SPEC")) catTag = "SPÉ";
                    }
                }

                boolean hov = selectable && lmx >= bx && lmx < bx + cardW && lmy >= by && lmy < by + cardH;
                int border = !selectable ? 0xFF475569 : (hov ? COLOR_GOLD : typeCol);
                int bg = !selectable ? 0xCC1E293B : (hov ? 0xEB15549E : COLOR_PILL_DARK);

                drawGtsPill(context, bridge, uiCanvas, bx, by, cardW, cardH, 5.0f, bg, border);
                context.fill(bx + 2, by + 4, bx + 4, by + cardH - 4, selectable ? typeCol : 0xFF475569);

                drawScaledText(context, tr, truncate(tr, moveName, cardW - 18), bx + 7, by + 4.5f, 0.78f,
                        selectable ? COLOR_WHITE : COLOR_MUTED, true);

                // Type + Catégorie + Puissance + PP
                if (!typeName.isEmpty()) {
                    drawScaledText(context, tr, typeName, bx + 7, by + 15.0f, 0.64f, typeCol, true);
                }
                String statTxt = (power > 0 ? ("P." + Math.round(power) + " · ") : "") + catTag;
                drawScaledText(context, tr, statTxt, bx + 7, by + 23.5f, 0.62f, COLOR_SUBTEXT, true);

                String ppTxt = "PP " + pp + "/" + maxPp;
                int ppCol = pp <= 0 ? COLOR_RED_URGENT : (pp <= maxPp / 4 ? COLOR_GOLD : COLOR_WHITE);
                int pw = Math.round(tr.getWidth(ppTxt) * 0.66f);
                drawScaledText(context, tr, ppTxt, bx + cardW - 5 - pw, by + 23.0f, 0.66f, ppCol, true);

                if (selectable && moveTileOnClickMethod != null) {
                    addScaledHit(ox, oy, scale, bx, by, cardW, cardH, () -> {
                        try {
                            moveTileOnClickMethod.invoke(tile);
                        } catch (Throwable ignored) {
                        }
                    });
                }
            }

            // Boutons Gimmick conditionnels (Méga-Évolution / Téracristallisation / Dynamax / Z)
            // Cobblemon ne les fournit que si le Pokémon a la capacité / porte l'objet requis.
            if (hasGimmicks) {
                String teraHint = "";
                try {
                    if (moveGetMoveSetMethod != null && movesetGetCanTeraMethod != null) {
                        Object ms = moveGetMoveSetMethod.invoke(selection);
                        Object ct = ms != null ? movesetGetCanTeraMethod.invoke(ms) : null;
                        if (ct instanceof String s && !s.isBlank()) {
                            teraHint = " " + s.substring(0, 1).toUpperCase(Locale.ROOT) + s.substring(1);
                        }
                    }
                } catch (Throwable ignored) {
                }

                int validCount = 0;
                for (Object gb : gimmicks) {
                    if (gb != null) validCount++;
                }
                if (validCount > 0) {
                    int gx = 5;
                    int gy = 23 + rows * (cardH + gap);
                    int availG = panelW - 10 - (validCount - 1) * 4;
                    int gw = Math.max(58, availG / validCount);

                    for (Object gb : gimmicks) {
                        if (gb == null) continue;
                        boolean toggled = gimmickGetToggledMethod != null && Boolean.TRUE.equals(gimmickGetToggledMethod.invoke(gb));
                        String tex = "";
                        try {
                            if (gimmickTextureField != null && gimmickTextureField.get(gb) instanceof String s) {
                                tex = s.toLowerCase(Locale.ROOT);
                            }
                        } catch (Throwable ignored) {
                        }

                        String gLabel = "★ Gimmick";
                        int gAccent = 0xFFC084FC;
                        int gActiveBg = 0xFF6B21A8;
                        if (tex.contains("mega")) {
                            gLabel = "✦ Méga-Évo";
                            gAccent = 0xFFF472B6;
                            gActiveBg = 0xFF831843;
                        } else if (tex.contains("terastal")) {
                            gLabel = "◆ Téra" + teraHint;
                            gAccent = 0xFF22D3EE;
                            gActiveBg = 0xFF155E75;
                        } else if (tex.contains("max")) {
                            gLabel = "★ Dynamax";
                            gAccent = 0xFFF43F5E;
                            gActiveBg = 0xFF881337;
                        } else if (tex.contains("zmove")) {
                            gLabel = "⚡ Attaque Z";
                            gAccent = 0xFFFACC15;
                            gActiveBg = 0xFF713F12;
                        } else if (tex.contains("ultra")) {
                            gLabel = "✧ Ultra";
                            gAccent = 0xFFC084FC;
                            gActiveBg = 0xFF581C87;
                        }

                        boolean hovG = lmx >= gx && lmx < gx + gw && lmy >= gy && lmy < gy + 16;
                        drawGtsPill(context, bridge, uiCanvas, gx, gy, gw, 16, 4.5f,
                                toggled ? gActiveBg : (hovG ? 0xEB15549E : COLOR_PILL_DARK),
                                toggled ? COLOR_GOLD : gAccent);
                        String txt = truncate(tr, toggled ? (gLabel + " ✓") : gLabel, gw - 8);
                        int tw = Math.round(tr.getWidth(txt) * 0.70f);
                        drawScaledText(context, tr, txt, gx + (gw - tw) / 2.0f, gy + 4.5f, 0.70f,
                                toggled ? COLOR_GOLD : gAccent, true);

                        if (gimmickToggleMethod != null) {
                            addScaledHit(ox, oy, scale, gx, gy, gw, 16, () -> {
                                try {
                                    for (Object other : gimmicks) {
                                        if (other != null && other != gb && gimmickSetToggledMethod != null) {
                                            gimmickSetToggledMethod.invoke(other, false);
                                        }
                                    }
                                    boolean nowToggled = Boolean.TRUE.equals(gimmickToggleMethod.invoke(gb));
                                    if (moveSetMoveTilesMethod != null) {
                                        Object newTiles = nowToggled
                                                ? (gimmickGetTilesMethod != null ? gimmickGetTilesMethod.invoke(gb) : null)
                                                : (moveGetBaseTilesMethod != null ? moveGetBaseTilesMethod.invoke(selection) : null);
                                        if (newTiles != null) {
                                            moveSetMoveTilesMethod.invoke(selection, newTiles);
                                        }
                                    }
                                } catch (Throwable ignored) {
                                }
                            });
                        }
                        gx += gw + 4;
                    }
                }
            }
            context.getMatrices().pop();
        } catch (Throwable ignored) {
        }
    }

    @SuppressWarnings("unchecked")
    private static void renderSwitchMenu(
            DrawContext context,
            TextRenderer tr,
            HudCanvasBridge bridge,
            Object uiCanvas,
            Screen battleGui,
            Object selection,
            int sw, int sh, int mx, int my
    ) {
        try {
            if (!(switchGetTilesMethod.invoke(selection) instanceof List<?> tiles) || tiles.isEmpty()) {
                return;
            }
            int cols = 2;
            int rows = (tiles.size() + 1) / 2;
            int cardW = 118;
            int cardH = 30;
            int gap = 4;
            int panelW = 10 + cols * cardW + (cols - 1) * gap;
            int panelH = 26 + rows * cardH + (rows - 1) * gap + 4;

            GtsConfig.HudLayout layout = getLayout(HudType.BATTLE_MENU);
            float scale = GtsConfig.clamp(layout.scale, 0.5f, 1.75f);
            float availW = Math.max(1.0f, sw - 2 * MARGIN - panelW * scale);
            float availH = Math.max(1.0f, sh - 2 * MARGIN - panelH * scale);
            float ox = MARGIN + availW * GtsConfig.clamp(layout.x, 0.0f, 1.0f);
            float oy = MARGIN + availH * GtsConfig.clamp(layout.y, 0.0f, 1.0f);
            int lmx = Math.round((mx - ox) / scale);
            int lmy = Math.round((my - oy) / scale);

            context.getMatrices().push();
            context.getMatrices().translate(ox, oy, 0.0f);
            context.getMatrices().scale(scale, scale, 1.0f);

            drawGtsWindowPanel(context, bridge, uiCanvas, 0, 0, panelW, panelH, 8.5f);
            drawGtsPill(context, bridge, uiCanvas, 4, 4, panelW - 8, 16, 4.5f, COLOR_PILL_BG, COLOR_GREEN);
            drawScaledText(context, tr, "⇄ CHANGER DE POKÉMON", 9, 8.5f, 0.72f, COLOR_GREEN, true);

            int backW = 46;
            int backX = panelW - backW - 6;
            int backY = 5;
            boolean hovBack = lmx >= backX && lmx < backX + backW && lmy >= backY && lmy < backY + 14;
            context.fill(backX, backY, backX + backW, backY + 14, hovBack ? 0xFF8C232E : 0xFF631820);
            drawRectBorder(context, backX, backY, backW, 14, hovBack ? COLOR_WHITE : COLOR_RED_URGENT);
            drawScaledText(context, tr, "← Retour", backX + 4, backY + 3.5f, 0.68f, COLOR_WHITE, true);
            addScaledHit(ox, oy, scale, backX, backY, backW, 14, () -> returnToRootSelection(battleGui, selection));

            for (int i = 0; i < tiles.size(); i++) {
                Object tile = tiles.get(i);
                int col = i % cols;
                int row = i / cols;
                int bx = 5 + col * (cardW + gap);
                int by = 23 + row * (cardH + gap);

                Object pokemon = switchTileGetPokemonMethod != null ? switchTileGetPokemonMethod.invoke(tile) : null;
                boolean fainted = switchTileIsFaintedMethod != null && Boolean.TRUE.equals(switchTileIsFaintedMethod.invoke(tile));
                boolean inBattle = switchTileIsInBattleMethod != null && Boolean.TRUE.equals(switchTileIsInBattleMethod.invoke(tile));
                boolean canSwitch = !fainted && !inBattle;

                String name = "Pokémon";
                int lvl = 1;
                int hp = 0;
                int maxHp = 1;
                boolean shiny = false;
                ItemStack icon = ItemStack.EMPTY;
                if (pokemon != null) {
                    if (pokemonGetDisplayNameMethod != null && pokemonGetDisplayNameMethod.invoke(pokemon, false) instanceof Text txt) {
                        name = txt.getString().trim();
                    }
                    if (pokemonGetLevelMethod != null && pokemonGetLevelMethod.invoke(pokemon) instanceof Number n) lvl = n.intValue();
                    if (pokemonGetCurrentHealthMethod != null && pokemonGetCurrentHealthMethod.invoke(pokemon) instanceof Number n) hp = Math.max(0, n.intValue());
                    if (pokemonGetMaxHealthMethod != null && pokemonGetMaxHealthMethod.invoke(pokemon) instanceof Number n) maxHp = Math.max(1, n.intValue());
                    if (pokemonGetShinyMethod != null) shiny = Boolean.TRUE.equals(pokemonGetShinyMethod.invoke(pokemon));
                    Object sp = pokemonGetSpeciesMethod != null ? pokemonGetSpeciesMethod.invoke(pokemon) : null;
                    java.util.Set<String> aspects = pokemonGetAspectsMethod != null && pokemonGetAspectsMethod.invoke(pokemon) instanceof java.util.Set<?> s
                            ? new java.util.HashSet<>((java.util.Set<String>) s)
                            : new java.util.HashSet<>();
                    if (shiny) aspects.add("shiny");
                    icon = sp != null ? PokeStonksPlayerTracker.resolveSpeciesIcon(sp, aspects) : ItemStack.EMPTY;
                }

                float ratio = Math.max(0.0f, Math.min(1.0f, hp / (float) maxHp));
                boolean hov = canSwitch && lmx >= bx && lmx < bx + cardW && lmy >= by && lmy < by + cardH;
                int border = fainted ? COLOR_RED_URGENT : (inBattle ? COLOR_GOLD : (hov ? COLOR_GOLD : COLOR_GREEN));
                int bg = !canSwitch ? 0xCC1E293B : (hov ? 0xEB15549E : COLOR_PILL_DARK);

                drawGtsPill(context, bridge, uiCanvas, bx, by, cardW, cardH, 5.0f, bg, border);
                if (!icon.isEmpty()) {
                    context.getMatrices().push();
                    context.getMatrices().translate(bx + 4.0f, by + 5.5f, 0.0f);
                    context.getMatrices().scale(0.95f, 0.95f, 1.0f);
                    context.drawItem(icon, 0, 0);
                    context.getMatrices().pop();
                }

                String lvlStr = "Nv." + lvl;
                int lw = Math.round(tr.getWidth(lvlStr) * 0.65f);
                drawScaledText(context, tr, truncate(tr, (shiny ? "✦ " : "") + name, cardW - 30 - lw),
                        bx + 22, by + 4.5f, 0.74f, fainted ? COLOR_RED_URGENT : COLOR_WHITE, true);
                drawScaledText(context, tr, lvlStr, bx + cardW - 4 - lw, by + 5.0f, 0.65f, COLOR_GOLD, true);

                String hpStr = fainted ? "K.O." : (inBattle ? "En jeu" : (hp + "/" + maxHp));
                int hpCol = fainted ? COLOR_RED_URGENT : (inBattle ? COLOR_GOLD : (ratio > 0.5f ? COLOR_GREEN : (ratio > 0.2f ? COLOR_GOLD : COLOR_RED_URGENT)));
                int hw = Math.round(tr.getWidth(hpStr) * 0.62f);
                drawProgressBar(context, bx + 22, by + 18, Math.max(20, cardW - 28 - hw - 4), 3, ratio, hpCol);
                drawScaledText(context, tr, hpStr, bx + cardW - 4 - hw, by + 16.5f, 0.62f, hpCol, true);

                if (canSwitch && switchMousePrimaryClickedMethod != null) {
                    addScaledHit(ox, oy, scale, bx, by, cardW, cardH, () -> {
                        try {
                            float tx = ((Number) switchTileGetXMethod.invoke(tile)).floatValue();
                            float ty = ((Number) switchTileGetYMethod.invoke(tile)).floatValue();
                            switchMousePrimaryClickedMethod.invoke(selection, tx + 4.0, ty + 4.0);
                        } catch (Throwable ignored) {
                        }
                    });
                }
            }
            context.getMatrices().pop();
        } catch (Throwable ignored) {
        }
    }

    private static void addScaledHit(float ox, float oy, float scale, int lx, int ly, int lw, int lh, Runnable action) {
        int sx = Math.round(ox + lx * scale);
        int sy = Math.round(oy + ly * scale);
        int sw = Math.round(lw * scale);
        int sh = Math.round(lh * scale);
        HITS.add(new HitAction(sx, sy, sw, sh, action));
    }

    private static void returnToRootSelection(Screen battleGui, Object currentSelection) {
        try {
            if (getActorMethod != null && getRequestMethod != null && deriveRootActionSelectionMethod != null && changeActionSelectionMethod != null) {
                Object actor = getActorMethod.invoke(battleGui);
                Object request = getRequestMethod.invoke(currentSelection);
                if (actor != null && request != null) {
                    Object root = deriveRootActionSelectionMethod.invoke(battleGui, actor, request);
                    if (root != null) {
                        changeActionSelectionMethod.invoke(battleGui, root);
                    }
                }
            }
        } catch (Throwable ignored) {
        }
    }

    private static void invokeKotlinFunction0(Object fn) {
        try {
            Method m = fn.getClass().getMethod("invoke");
            m.setAccessible(true);
            m.invoke(fn);
        } catch (Throwable ignored) {
        }
    }

    private static int accentForActionLabel(String label) {
        String l = label.toLowerCase(Locale.ROOT);
        if (l.contains("attaq") || l.contains("fight")) return COLOR_RED_URGENT;
        if (l.contains("équip") || l.contains("equip") || l.contains("switch") || l.contains("chang")) return COLOR_GREEN;
        if (l.contains("capt") || l.contains("bag") || l.contains("sac")) return COLOR_GOLD;
        return 0xFF38BDF8;
    }

    private static String symbolForActionLabel(String label) {
        String l = label.toLowerCase(Locale.ROOT);
        if (l.contains("attaq") || l.contains("fight")) return "⚔";
        if (l.contains("équip") || l.contains("equip") || l.contains("switch") || l.contains("chang")) return "⇄";
        if (l.contains("capt") || l.contains("bag") || l.contains("sac")) return "◎";
        return "»";
    }

    private static void initScreenFields() {
        if (screenFieldsChecked) return;
        screenFieldsChecked = true;
        try {
            for (Field f : Screen.class.getDeclaredFields()) {
                if (List.class.isAssignableFrom(f.getType())) {
                    f.setAccessible(true);
                    String name = f.getName().toLowerCase(Locale.ROOT);
                    if (name.contains("drawable") || name.equals("field_33816")) {
                        screenDrawablesField = f;
                    } else if (name.contains("child") || name.equals("field_22786")) {
                        screenChildrenField = f;
                    }
                }
            }
        } catch (Throwable ignored) {
        }
    }

    private static void initBattleReflection() {
        if (battleRefChecked) return;
        battleRefChecked = true;
        try {
            Class<?> guiClass = Class.forName("com.cobblemon.mod.common.client.gui.battle.BattleGUI");
            getCurrentActionSelectionMethod = guiClass.getMethod("getCurrentActionSelection");
            getActorMethod = guiClass.getMethod("getActor");
            try {
                battleGuiMessagePaneField = guiClass.getDeclaredField("messagePane");
                battleGuiMessagePaneField.setAccessible(true);
            } catch (Throwable ignored) {
            }

            Class<?> actionSelClass = Class.forName("com.cobblemon.mod.common.client.gui.battle.subscreen.BattleActionSelection");
            getRequestMethod = actionSelClass.getMethod("getRequest");
            changeActionSelectionMethod = guiClass.getMethod("changeActionSelection", actionSelClass);

            Class<?> actorClass = Class.forName("com.cobblemon.mod.common.client.battle.ClientBattleActor");
            Class<?> reqClass = Class.forName("com.cobblemon.mod.common.client.battle.SingleActionRequest");
            deriveRootActionSelectionMethod = guiClass.getMethod("deriveRootActionSelection", actorClass, reqClass);

            generalSelectionClass = Class.forName("com.cobblemon.mod.common.client.gui.battle.subscreen.BattleGeneralActionSelection");
            generalGetTilesMethod = generalSelectionClass.getMethod("getTiles");
            Class<?> optClass = Class.forName("com.cobblemon.mod.common.client.gui.battle.widgets.BattleOptionTile");
            optionGetTextMethod = optClass.getMethod("getText");
            optionGetOnClickMethod = optClass.getMethod("getOnClick");

            moveSelectionClass = Class.forName("com.cobblemon.mod.common.client.gui.battle.subscreen.BattleMoveSelection");
            moveGetMoveTilesMethod = moveSelectionClass.getMethod("getMoveTiles");
            moveGetGimmickButtonsMethod = moveSelectionClass.getMethod("getGimmickButtons");
            moveGetMoveSetMethod = moveSelectionClass.getMethod("getMoveSet");
            moveGetBaseTilesMethod = moveSelectionClass.getMethod("getBaseTiles");
            moveSetMoveTilesMethod = moveSelectionClass.getMethod("setMoveTiles", List.class);

            Class<?> movesetClass = Class.forName("com.cobblemon.mod.common.battles.ShowdownMoveset");
            movesetGetCanTeraMethod = movesetClass.getMethod("getCanTerastallize");

            Class<?> moveTileClass = Class.forName("com.cobblemon.mod.common.client.gui.battle.subscreen.BattleMoveSelection$MoveTile");
            moveTileGetMoveMethod = moveTileClass.getMethod("getMove");
            moveTileGetTemplateMethod = moveTileClass.getMethod("getMoveTemplate");
            moveTileGetElementalTypeMethod = moveTileClass.getMethod("getElementalType");
            moveTileGetSelectableMethod = moveTileClass.getMethod("getSelectable");
            moveTileOnClickMethod = moveTileClass.getMethod("onClick");

            Class<?> ibmClass = Class.forName("com.cobblemon.mod.common.battles.InBattleMove");
            inBattleMoveGetPpMethod = ibmClass.getMethod("getPp");
            inBattleMoveGetMaxPpMethod = ibmClass.getMethod("getMaxpp");

            Class<?> mtClass = Class.forName("com.cobblemon.mod.common.api.moves.MoveTemplate");
            moveTemplateGetDisplayNameMethod = mtClass.getMethod("getDisplayName");
            moveTemplateGetPowerMethod = mtClass.getMethod("getPower");
            moveTemplateGetAccuracyMethod = mtClass.getMethod("getAccuracy");
            moveTemplateGetDamageCategoryMethod = mtClass.getMethod("getDamageCategory");

            Class<?> typeClass = Class.forName("com.cobblemon.mod.common.api.types.ElementalType");
            typeGetDisplayNameMethod = typeClass.getMethod("getDisplayName");
            typeGetHueMethod = typeClass.getMethod("getHue");

            try {
                Class<?> gbClass = Class.forName("com.cobblemon.mod.common.client.gui.battle.subscreen.BattleGimmickButton");
                gimmickGetToggledMethod = gbClass.getMethod("getToggled");
                gimmickSetToggledMethod = gbClass.getMethod("setToggled", boolean.class);
                gimmickToggleMethod = gbClass.getMethod("toggle");
                gimmickGetTilesMethod = gbClass.getMethod("getTiles");
                gimmickTextureField = gbClass.getDeclaredField("texture");
                gimmickTextureField.setAccessible(true);
            } catch (Throwable ignored) {
            }

            switchSelectionClass = Class.forName("com.cobblemon.mod.common.client.gui.battle.subscreen.BattleSwitchPokemonSelection");
            switchGetTilesMethod = switchSelectionClass.getMethod("getTiles");
            switchMousePrimaryClickedMethod = switchSelectionClass.getMethod("mousePrimaryClicked", double.class, double.class);

            Class<?> swTileClass = Class.forName("com.cobblemon.mod.common.client.gui.battle.subscreen.BattleSwitchPokemonSelection$SwitchTile");
            switchTileGetXMethod = swTileClass.getMethod("getX");
            switchTileGetYMethod = swTileClass.getMethod("getY");
            switchTileGetPokemonMethod = swTileClass.getMethod("getPokemon");
            switchTileIsFaintedMethod = swTileClass.getMethod("isFainted");
            switchTileIsInBattleMethod = swTileClass.getMethod("isCurrentlyInBattle");

            Class<?> pokeClass = Class.forName("com.cobblemon.mod.common.pokemon.Pokemon");
            pokemonGetSpeciesMethod = pokeClass.getMethod("getSpecies");
            pokemonGetLevelMethod = pokeClass.getMethod("getLevel");
            pokemonGetCurrentHealthMethod = pokeClass.getMethod("getCurrentHealth");
            pokemonGetMaxHealthMethod = pokeClass.getMethod("getMaxHealth");
            pokemonGetDisplayNameMethod = pokeClass.getMethod("getDisplayName", boolean.class);
            pokemonGetShinyMethod = pokeClass.getMethod("getShiny");
            pokemonGetAspectsMethod = pokeClass.getMethod("getAspects");
        } catch (Throwable ignored) {
        }
    }
}
