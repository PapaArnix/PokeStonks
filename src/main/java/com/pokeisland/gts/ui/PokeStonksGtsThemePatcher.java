package com.pokeisland.gts.ui;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Transforme dynamiquement tous les styles "gts_*" de PokeIsland-HUD (StyleLibrary)
 * pour remplacer l'habillage bleu d'origine par le thème sombre/doré PokéStonks,
 * tout en conservant 100 % des boutons, clics, tris, recherches et achats/ventes natifs.
 */
public final class PokeStonksGtsThemePatcher {

    private static boolean reflInit = false;
    private static Field stylesField;
    private static Constructor<?> styleCtor;
    private static Method styleWidthM;
    private static Method styleHeightM;
    private static Method styleDrawM;

    private static Class<?> panelCls;
    private static Constructor<?> panelCtor;
    private static Method pX, pY, pW, pH, pR, pTop, pBottom, pBw, pBc, pSlant;

    private static final Map<String, Object> ORIGINAL_GTS_STYLES = new HashMap<>();
    private static PokeStonksTheme lastAppliedTheme = null;

    private PokeStonksGtsThemePatcher() {}

    @SuppressWarnings("unchecked")
    public static synchronized void applyTheme(PokeStonksTheme theme) {
        if (theme == null) theme = PokeStonksTheme.current();
        if (theme == lastAppliedTheme && !ORIGINAL_GTS_STYLES.isEmpty()) {
            return;
        }
        ensureReflection();
        if (stylesField == null || styleCtor == null || panelCtor == null) {
            return;
        }
        try {
            Object rawMap = stylesField.get(null);
            if (!(rawMap instanceof Map<?, ?> currentMap) || currentMap.isEmpty()) {
                return;
            }
            Map<String, Object> mutable = new HashMap<>((Map<String, Object>) currentMap);

            if (ORIGINAL_GTS_STYLES.isEmpty()) {
                for (Map.Entry<String, Object> e : mutable.entrySet()) {
                    if (e.getKey() != null && e.getKey().startsWith("gts")) {
                        ORIGINAL_GTS_STYLES.put(e.getKey(), e.getValue());
                    }
                }
            }
            if (ORIGINAL_GTS_STYLES.isEmpty()) {
                return;
            }

            for (Map.Entry<String, Object> e : ORIGINAL_GTS_STYLES.entrySet()) {
                Object patched = recolorStyle(e.getKey(), e.getValue(), theme);
                if (patched != null) {
                    mutable.put(e.getKey(), patched);
                }
            }
            stylesField.set(null, mutable);
            lastAppliedTheme = theme;
        } catch (Throwable ignored) {
        }
    }

    private static Object recolorStyle(String styleName, Object styleObj, PokeStonksTheme theme) {
        try {
            int bw = ((Number) styleWidthM.invoke(styleObj)).intValue();
            int bh = ((Number) styleHeightM.invoke(styleObj)).intValue();
            List<?> drawList = (List<?>) styleDrawM.invoke(styleObj);
            if (drawList == null) return styleObj;

            List<Object> newDraw = new ArrayList<>(drawList.size());
            boolean isMainWindow = styleName.equals("gts") || styleName.contains("fenetre") || styleName.contains("window");
            for (Object prim : drawList) {
                if (prim != null && panelCls.isInstance(prim)) {
                    newDraw.add(recolorPanel(prim, theme, isMainWindow));
                } else {
                    newDraw.add(prim);
                }
            }
            return styleCtor.newInstance(bw, bh, newDraw);
        } catch (Throwable ignored) {
            return styleObj;
        }
    }

    private static Object recolorPanel(Object panel, PokeStonksTheme theme, boolean isMainWindow) throws ReflectiveOperationException {
        float x = ((Number) pX.invoke(panel)).floatValue();
        float y = ((Number) pY.invoke(panel)).floatValue();
        float w = ((Number) pW.invoke(panel)).floatValue();
        float h = ((Number) pH.invoke(panel)).floatValue();
        float r = ((Number) pR.invoke(panel)).floatValue();
        int top = ((Number) pTop.invoke(panel)).intValue();
        int bottom = ((Number) pBottom.invoke(panel)).intValue();
        float borderW = ((Number) pBw.invoke(panel)).floatValue();
        int borderCol = ((Number) pBc.invoke(panel)).intValue();
        float slant = ((Number) pSlant.invoke(panel)).floatValue();

        int newTop = remapColor(top, theme, isMainWindow, false);
        int newBottom = remapColor(bottom, theme, isMainWindow, false);
        int newBorder = remapColor(borderCol, theme, isMainWindow, true);

        return panelCtor.newInstance(x, y, w, h, r, newTop, newBottom, borderW, newBorder, slant);
    }

    private static int remapColor(int argb, PokeStonksTheme theme, boolean isMainWindow, boolean isBorder) {
        int a = (argb >>> 24) & 0xFF;
        if (a == 0) return 0;

        int red = (argb >>> 16) & 0xFF;
        int green = (argb >>> 8) & 0xFF;
        int blue = argb & 0xFF;

        // Préserve les couleurs d'accentuation (or/jaune, rouge fermer, vert valider)
        boolean isBlueDominant = blue > red + 20 && blue >= green;
        if (!isBlueDominant) {
            return argb;
        }

        if (isBorder) {
            int baseBorder = isMainWindow ? theme.accent : theme.pillBorder;
            return (a << 24) | (baseBorder & 0x00FFFFFF);
        }

        // Bleu clair/moyen (fond principal GTS & panneaux de colonnes) -> Sombre PokéStonks
        if (blue >= 150) {
            int darkBg = isMainWindow ? 0x060F1D : 0x0A172B;
            return (Math.max(a, 232) << 24) | darkBg;
        }
        // Bleu foncé (cartes d'offres, capsules, champs de texte) -> Pill Dark PokéStonks
        int pillDark = 0x0E1F38;
        return (Math.max(a, 224) << 24) | pillDark;
    }

    private static void ensureReflection() {
        if (reflInit) return;
        reflInit = true;
        try {
            Class<?> libCls = Class.forName("fr.pokeisland.hud.draw.StyleLibrary");
            stylesField = libCls.getDeclaredField("styles");
            stylesField.setAccessible(true);

            Class<?> styleCls = Class.forName("fr.pokeisland.hud.draw.Style");
            styleCtor = styleCls.getConstructor(int.class, int.class, List.class);
            styleWidthM = styleCls.getMethod("boxWidth");
            styleHeightM = styleCls.getMethod("boxHeight");
            styleDrawM = styleCls.getMethod("draw");

            panelCls = Class.forName("fr.pokeisland.hud.draw.Primitive$Panel");
            panelCtor = panelCls.getConstructor(
                    float.class, float.class, float.class, float.class, float.class,
                    int.class, int.class, float.class, int.class, float.class);
            pX = panelCls.getMethod("x");
            pY = panelCls.getMethod("y");
            pW = panelCls.getMethod("w");
            pH = panelCls.getMethod("h");
            pR = panelCls.getMethod("r");
            pTop = panelCls.getMethod("top");
            pBottom = panelCls.getMethod("bottom");
            pBw = panelCls.getMethod("borderWidth");
            pBc = panelCls.getMethod("borderColor");
            pSlant = panelCls.getMethod("slant");
        } catch (Throwable ignored) {
        }
    }
}
