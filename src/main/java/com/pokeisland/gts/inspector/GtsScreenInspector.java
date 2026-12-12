package com.pokeisland.gts.inspector;

import com.pokeisland.gts.client.GtsConfig;
import com.pokeisland.gts.client.GtsTrackerClient;
import com.pokeisland.gts.data.GtsListing;
import com.pokeisland.gts.data.NormalizedKey;
import net.minecraft.client.gui.Element;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.ClickableWidget;
import net.minecraft.client.resource.language.I18n;
import net.minecraft.component.DataComponentTypes;
import net.minecraft.component.type.LoreComponent;
import net.minecraft.component.type.NbtComponent;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.registry.Registries;
import net.minecraft.text.Text;
import net.minecraft.util.Identifier;

import java.lang.reflect.Array;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Inspecteur de l'écran GTS de PokeIsland.
 *
 * Supporte nativement l'architecture réelle de PokeIsland :
 * - Screen : fr.pokeisland.hud.screen.NativeMenuScreen (avec definition.id() == "gts")
 * - Grille virtuelle : ScrollAreas ("virtual.liste.<slot>" -> index d'offre 1..N) + MenuContext ("carte_slot<slot>")
 * - Source de données : fr.pokeisland.client.menu.MenuDataStore (variables gts_1_* jusqu'à gts_<gts_nombre>_*).
 *
 * Optimisation importante :
 * Enregistre en une seule fois TOUTES les offres reçues dans MenuDataStore (1..gts_nombre) dès que
 * MenuDataStore.version() évolue, sans obliger le joueur à scroller sur chaque carte une par une.
 */
public class GtsScreenInspector {

    // Caches de réflexion pour NativeMenuScreen (PokeIsland-HUD) afin d'avoir 0 impact sur les FPS
    private static volatile NativeHudReflectionCache NATIVE_HUD_CACHE;

    // Caches de réflexion génériques (fallback)
    private static final Map<Class<?>, ScreenReflectionCache> SCREEN_CACHE = new ConcurrentHashMap<>();
    private static final Map<Class<?>, CardReflectionCache> CARD_CACHE = new ConcurrentHashMap<>();
    private static final Map<Class<?>, PokemonReflectionCache> POKEMON_CACHE = new ConcurrentHashMap<>();

    private static final Set<String> LOGGED_SCREEN_CLASSES = Collections.synchronizedSet(new HashSet<>());
    private static final Set<String> LOGGED_CARD_CLASSES = Collections.synchronizedSet(new HashSet<>());

    private static final Pattern PRICE_TEXT_PATTERN = Pattern.compile("(?i)(?:prix|price|coût|cost)?\\s*:?\\s*([0-9][0-9\\s.,_]*)(?:\\s*(?:\\$|₽|pokedollars?|pokédollars?|coins?|€))?");
    private static final Pattern QUANTITY_TEXT_PATTERN = Pattern.compile("(?i)(?:x|qté|quantité|qty)\\s*([0-9]{1,4})");
    private static final Pattern ABILITY_TOOLTIP_PATTERN = Pattern.compile("(?i)(?:talent|ability|capacité)\\s*[:\\-]?\\s*([A-Za-zÀ-ÿ0-9_'\\- ]+)");
    private static final Pattern MC_FORMATTING_CODE = Pattern.compile("(?i)[§&][0-9A-FK-OR]");

    // Dernière version de MenuDataStore déjà indexée pour éviter de reparcourir 1..gts_nombre à chaque frame
    private long lastIndexedDataStoreVersion = -1L;

    /**
     * Détermine si l'écran ouvert correspond au Screen GTS de PokeIsland.
     */
    public boolean isGtsScreen(Screen screen) {
        if (screen == null) {
            return false;
        }
        String className = screen.getClass().getName();
        if (className.startsWith("com.pokeisland.gts.")) {
            return false;
        }

        // 1. Support natif de PokeIsland-HUD : fr.pokeisland.hud.screen.NativeMenuScreen avec definition.id() == "gts"
        if ("fr.pokeisland.hud.screen.NativeMenuScreen".equals(className)) {
            NativeHudReflectionCache hudCache = getOrInitNativeHudCache(screen);
            if (hudCache != null && hudCache.isValid()) {
                String menuId = hudCache.getMenuId(screen);
                return "gts".equalsIgnoreCase(menuId);
            }
        }

        // 2. Vérification par nom de classe exact si configuré dans config.json
        GtsConfig cfg = GtsConfig.get();
        if (cfg.exactScreenClassName != null && !cfg.exactScreenClassName.isBlank()) {
            return className.equals(cfg.exactScreenClassName.trim());
        }

        // 3. Vérification par mot-clé dans le nom complet de la classe ou du titre de l'écran
        String keyword = (cfg.screenClassKeyword == null || cfg.screenClassKeyword.isBlank())
                ? "gts"
                : cfg.screenClassKeyword.toLowerCase(Locale.ROOT);

        if (className.toLowerCase(Locale.ROOT).contains(keyword)) {
            return true;
        }

        Text title = screen.getTitle();
        if (title != null) {
            String titleStr = title.getString().toLowerCase(Locale.ROOT);
            return titleStr.contains("gts") || titleStr.contains("hôtel des ventes") || titleStr.contains("hotel des ventes");
        }
        return false;
    }

    /**
     * Appelé lors de ScreenEvents.AFTER_INIT.
     */
    public void onScreenInit(Screen screen) {
        if (!isGtsScreen(screen)) {
            return;
        }

        this.lastIndexedDataStoreVersion = -1L;

        Class<?> screenClass = screen.getClass();
        if (GtsConfig.get().debugMode && LOGGED_SCREEN_CLASSES.add(screenClass.getName())) {
            dumpClassHierarchy("SCREEN GTS POKEISLAND DÉTECTÉ", screen);
        }

        if (!"fr.pokeisland.hud.screen.NativeMenuScreen".equals(screenClass.getName())) {
            SCREEN_CACHE.computeIfAbsent(screenClass, ScreenReflectionCache::new);
        }
    }

    /**
     * Vérifie si l'utilisateur est sur l'onglet principal "Marché" du GTS (où la colonne des filtres est à gauche).
     */
    public boolean isMarketTabActive(Screen screen) {
        if (screen != null && "fr.pokeisland.hud.screen.NativeMenuScreen".equals(screen.getClass().getName())) {
            NativeHudReflectionCache hudCache = getOrInitNativeHudCache(screen);
            if (hudCache != null && hudCache.isValid()) {
                String onglet = hudCache.getVariable(screen, "gts_onglet");
                return onglet == null || onglet.isEmpty() || "0".equals(onglet) || "marche".equalsIgnoreCase(onglet);
            }
        }
        return true;
    }

    public int[] getWindowBounds(Screen screen) {
        if (screen != null && "fr.pokeisland.hud.screen.NativeMenuScreen".equals(screen.getClass().getName())) {
            NativeHudReflectionCache hudCache = getOrInitNativeHudCache(screen);
            if (hudCache != null && hudCache.isValid()) {
                int[] fenetreRect = hudCache.getElementRectById(screen, "fenetre");
                if (fenetreRect != null && fenetreRect[2] > 0 && fenetreRect[3] > 0) {
                    return fenetreRect;
                }
            }
        }
        int sw = screen != null ? screen.width : 880;
        int sh = screen != null ? screen.height : 500;
        return new int[]{(int) Math.round(sw * 0.03), (int) Math.round(sh * 0.08),
                (int) Math.round(sw * 0.94), (int) Math.round(sh * 0.84)};
    }

    /**
     * Retourne le rectangle exact [x, y, width, height] du panneau des filtres à gauche dans NativeMenuScreen.
     */
    public int[] getLeftFilterPanelBounds(Screen screen) {
        if (screen != null && "fr.pokeisland.hud.screen.NativeMenuScreen".equals(screen.getClass().getName())) {
            NativeHudReflectionCache hudCache = getOrInitNativeHudCache(screen);
            if (hudCache != null && hudCache.isValid()) {
                int[] fenetreRect = hudCache.getElementRectById(screen, "fenetre");
                if (fenetreRect != null && fenetreRect[2] > 0 && fenetreRect[3] > 0) {
                    double scaleX = fenetreRect[2] / 880.0;
                    double scaleY = fenetreRect[3] / 500.0;
                    int px = fenetreRect[0] + (int) Math.round(23 * scaleX);
                    int py = fenetreRect[1] + (int) Math.round(78 * scaleY);
                    int pw = (int) Math.round(176 * scaleX);
                    int ph = (int) Math.round(384 * scaleY);
                    return new int[]{px, py, pw, ph};
                }
            }
        }

        int sw = screen != null ? screen.width : 880;
        int sh = screen != null ? screen.height : 500;
        int x1 = (int) Math.round(sw * 0.032);
        int x2 = (int) Math.round(sw * 0.220);
        int y1 = (int) Math.round(sh * 0.145);
        int y2 = (int) Math.round(sh * 0.930);
        return new int[]{x1, y1, Math.max(90, x2 - x1), Math.max(130, y2 - y1)};
    }

    /**
     * Extrait les offres actuellement affichées à l'écran (avec leurs coordonnées de survol),
     * ET lors d'une mise à jour des données serveur (MenuDataStore.version()), extrait également
     * toutes les offres déjà préchargées en mémoire (1..gts_nombre) sans avoir besoin de scroller dessus.
     */
    public List<GtsListing> extractVisibleListings(Screen screen) {
        if (screen == null) {
            return Collections.emptyList();
        }

        // 1. Extraction native depuis PokeIsland-HUD (NativeMenuScreen + MenuDataStore)
        if ("fr.pokeisland.hud.screen.NativeMenuScreen".equals(screen.getClass().getName())) {
            NativeHudReflectionCache hudCache = getOrInitNativeHudCache(screen);
            if (hudCache != null && hudCache.isValid()) {
                long currentVersion = hudCache.getDataStoreVersion();
                boolean includeAllLoadedInMemory = (currentVersion != this.lastIndexedDataStoreVersion);
                List<GtsListing> extracted = hudCache.extractPokeIslandListings(screen, includeAllLoadedInMemory);
                if (!extracted.isEmpty() && includeAllLoadedInMemory) {
                    this.lastIndexedDataStoreVersion = currentVersion;
                }
                return extracted;
            }
        }

        // 2. Fallback générique par réflexion
        ScreenReflectionCache screenMeta = SCREEN_CACHE.computeIfAbsent(screen.getClass(), ScreenReflectionCache::new);
        List<Object> rawCards = screenMeta.extractRawListingObjects(screen);

        if (rawCards.isEmpty()) {
            return Collections.emptyList();
        }

        int screenW = screen.width;
        int screenH = screen.height;
        int gridLeft = (int) Math.round(screenW * 0.24);
        int gridRight = (int) Math.round(screenW * 0.72);
        int gridTop = (int) Math.round(screenH * 0.18);
        int gridBottom = (int) Math.round(screenH * 0.90);

        List<GtsListing> results = new ArrayList<>(rawCards.size());
        int index = 0;

        for (Object cardObj : rawCards) {
            if (cardObj == null) continue;
            Class<?> cardClass = cardObj.getClass();

            if (GtsConfig.get().debugMode && LOGGED_CARD_CLASSES.add(cardClass.getName())) {
                dumpClassHierarchy("CARTE D'OFFRE GTS DÉTECTÉE", cardObj);
            }

            CardReflectionCache cardMeta = CARD_CACHE.computeIfAbsent(cardClass, CardReflectionCache::new);
            GtsListing listing = cardMeta.buildListing(cardObj, index, rawCards.size(), gridLeft, gridTop, gridRight, gridBottom);
            if (listing != null) {
                results.add(listing);
                index++;
            }
        }

        return results;
    }

    /**
     * Détecte précisément quelle offre est survolée sous (mouseX, mouseY) dans la grille centrale.
     */
    public GtsListing findHoveredListing(Screen screen, List<GtsListing> visibleListings, double mouseX, double mouseY) {
        if (screen == null || visibleListings == null || visibleListings.isEmpty()) {
            return null;
        }

        if (!isMarketTabActive(screen)) {
            return null;
        }

        for (GtsListing listing : visibleListings) {
            if (listing.getWidth() > 0 && listing.getHeight() > 0 && listing.isHovered(mouseX, mouseY)) {
                return listing;
            }
        }
        return null;
    }

    private NativeHudReflectionCache getOrInitNativeHudCache(Screen screen) {
        if (NATIVE_HUD_CACHE == null) {
            synchronized (GtsScreenInspector.class) {
                if (NATIVE_HUD_CACHE == null) {
                    NATIVE_HUD_CACHE = new NativeHudReflectionCache(screen.getClass());
                }
            }
        }
        return NATIVE_HUD_CACHE;
    }

    // =========================================================================
    // Cache de réflexion spécifique à fr.pokeisland.hud.screen.NativeMenuScreen
    // =========================================================================

    private static class NativeHudReflectionCache {
        private final boolean valid;

        private final Field definitionField;
        private final Field contextField;
        private final Field areasField;

        private final Method definitionIdMethod;

        private final Field indexByIdField;
        private final Method contextRectMethod;
        private final Method contextFindMethod;

        private final Method slotItemMethod;

        private final Method rectXMethod;
        private final Method rectYMethod;
        private final Method rectWidthMethod;
        private final Method rectHeightMethod;

        private final Object dataStoreInstance;
        private final Method dataStoreVersionMethod;

        NativeHudReflectionCache(Class<?> nativeScreenClass) {
            Field defF = null;
            Field ctxF = null;
            Field areasF = null;
            Method defIdM = null;
            Field idxByIdF = null;
            Method ctxRectM = null;
            Method ctxFindM = null;
            Method slotItemM = null;
            Method rXM = null;
            Method rYM = null;
            Method rWM = null;
            Method rHM = null;
            Object dsInst = null;
            Method dsVerM = null;
            boolean ok = false;

            try {
                defF = nativeScreenClass.getDeclaredField("definition");
                defF.setAccessible(true);
                ctxF = nativeScreenClass.getDeclaredField("context");
                ctxF.setAccessible(true);
                areasF = nativeScreenClass.getDeclaredField("areas");
                areasF.setAccessible(true);

                defIdM = defF.getType().getDeclaredMethod("id");
                defIdM.setAccessible(true);

                Class<?> ctxClass = ctxF.getType();
                idxByIdF = ctxClass.getDeclaredField("indexById");
                idxByIdF.setAccessible(true);
                ctxRectM = ctxClass.getDeclaredMethod("rect", int.class);
                ctxRectM.setAccessible(true);
                ctxFindM = ctxClass.getDeclaredMethod("find", String.class);
                ctxFindM.setAccessible(true);

                Class<?> areasClass = areasF.getType();
                slotItemM = areasClass.getDeclaredMethod("slotItem", String.class);
                slotItemM.setAccessible(true);

                Class<?> rectClass = ctxRectM.getReturnType();
                rXM = rectClass.getDeclaredMethod("x");
                rXM.setAccessible(true);
                rYM = rectClass.getDeclaredMethod("y");
                rYM.setAccessible(true);
                rWM = rectClass.getDeclaredMethod("width");
                rWM.setAccessible(true);
                rHM = rectClass.getDeclaredMethod("height");
                rHM.setAccessible(true);

                try {
                    Class<?> dsClass = Class.forName("fr.pokeisland.client.menu.MenuDataStore");
                    Method getInstanceM = dsClass.getMethod("getInstance");
                    dsInst = getInstanceM.invoke(null);
                    dsVerM = dsClass.getMethod("version");
                } catch (Exception ignored) {
                }

                ok = true;
            } catch (Exception e) {
                GtsTrackerClient.LOGGER.error("[GTS-Tracker] Erreur d'initialisation du cache NativeMenuScreen", e);
            }

            this.definitionField = defF;
            this.contextField = ctxF;
            this.areasField = areasF;
            this.definitionIdMethod = defIdM;
            this.indexByIdField = idxByIdF;
            this.contextRectMethod = ctxRectM;
            this.contextFindMethod = ctxFindM;
            this.slotItemMethod = slotItemM;
            this.rectXMethod = rXM;
            this.rectYMethod = rYM;
            this.rectWidthMethod = rWM;
            this.rectHeightMethod = rHM;
            this.dataStoreInstance = dsInst;
            this.dataStoreVersionMethod = dsVerM;
            this.valid = ok;
        }

        boolean isValid() {
            return valid;
        }

        long getDataStoreVersion() {
            if (dataStoreInstance != null && dataStoreVersionMethod != null) {
                try {
                    return (long) dataStoreVersionMethod.invoke(dataStoreInstance);
                } catch (Exception ignored) {
                }
            }
            return -1L;
        }

        String getMenuId(Screen screen) {
            try {
                Object def = definitionField.get(screen);
                if (def != null) {
                    Object id = definitionIdMethod.invoke(def);
                    return id != null ? id.toString() : null;
                }
            } catch (Exception ignored) {
            }
            return null;
        }

        String getVariable(Screen screen, String key) {
            try {
                Object ctx = contextField.get(screen);
                if (ctx != null) {
                    Object optObj = contextFindMethod.invoke(ctx, key);
                    if (optObj instanceof Optional<?> opt && opt.isPresent()) {
                        return String.valueOf(opt.get());
                    }
                }
            } catch (Exception ignored) {
            }
            return null;
        }

        int[] getElementRectById(Screen screen, String elementId) {
            try {
                Object ctx = contextField.get(screen);
                if (ctx == null) return null;
                @SuppressWarnings("unchecked")
                Map<String, Integer> indexMap = (Map<String, Integer>) indexByIdField.get(ctx);
                if (indexMap == null) return null;
                Integer idx = indexMap.get(elementId);
                if (idx == null) return null;
                Object rectObj = contextRectMethod.invoke(ctx, idx);
                if (rectObj == null) return null;
                int x = (int) rectXMethod.invoke(rectObj);
                int y = (int) rectYMethod.invoke(rectObj);
                int w = (int) rectWidthMethod.invoke(rectObj);
                int h = (int) rectHeightMethod.invoke(rectObj);
                return new int[]{x, y, w, h};
            } catch (Exception ignored) {
                return null;
            }
        }

        /**
         * Extrait :
         * 1. Les cartes visibles dans les 12 slots virtuels de l'écran (avec leurs coordonnées exactes pour le survol).
         * 2. Si includeAllLoadedInMemory == true (nouvelle page/lot d'offres reçu du serveur), toutes les offres 1..gts_nombre
         *    déjà envoyées par le serveur dans MenuDataStore, même celles plus bas dans la liste pas encore scrollées.
         */
        List<GtsListing> extractPokeIslandListings(Screen screen, boolean includeAllLoadedInMemory) {
            try {
                Object ctx = contextField.get(screen);
                Object areas = areasField.get(screen);
                if (ctx == null || areas == null) {
                    return Collections.emptyList();
                }

                @SuppressWarnings("unchecked")
                Map<String, Integer> indexMap = (Map<String, Integer>) indexByIdField.get(ctx);
                if (indexMap == null) {
                    return Collections.emptyList();
                }

                int[] scrollBounds = getElementRectById(screen, "liste");
                List<GtsListing> listings = new ArrayList<>();
                Map<Integer, int[]> visibleBoundsByItemNumber = new HashMap<>();

                // 1. Parcourt les slots virtuels affichés à l'écran ("carte_slot0" .. "carte_slot20")
                for (int slot = 0; slot < 24; slot++) {
                    String cardElementId = "carte_slot" + slot;
                    Integer elementIdx = indexMap.get(cardElementId);
                    if (elementIdx == null) {
                        continue;
                    }

                    Object optItem = slotItemMethod.invoke(areas, "virtual.liste." + slot);
                    if (!(optItem instanceof Optional<?> opt) || opt.isEmpty()) {
                        continue;
                    }
                    int itemNumber;
                    try {
                        itemNumber = Integer.parseInt(String.valueOf(opt.get()));
                    } catch (NumberFormatException e) {
                        continue;
                    }
                    if (itemNumber <= 0) {
                        continue;
                    }

                    Object rectObj = contextRectMethod.invoke(ctx, elementIdx);
                    if (rectObj == null) {
                        continue;
                    }
                    int rx = (int) rectXMethod.invoke(rectObj);
                    int ry = (int) rectYMethod.invoke(rectObj);
                    int rw = (int) rectWidthMethod.invoke(rectObj);
                    int rh = (int) rectHeightMethod.invoke(rectObj);

                    if (scrollBounds != null) {
                        int sx1 = scrollBounds[0];
                        int sy1 = scrollBounds[1];
                        int sx2 = sx1 + scrollBounds[2];
                        int sy2 = sy1 + scrollBounds[3];

                        int cx1 = Math.max(rx, sx1);
                        int cy1 = Math.max(ry, sy1);
                        int cx2 = Math.min(rx + rw, sx2);
                        int cy2 = Math.min(ry + rh, sy2);

                        if (cx2 <= cx1 || cy2 <= cy1) {
                            rw = 0;
                            rh = 0;
                        } else {
                            rx = cx1;
                            ry = cy1;
                            rw = cx2 - cx1;
                            rh = cy2 - cy1;
                        }
                    }

                    visibleBoundsByItemNumber.put(itemNumber, new int[]{rx, ry, rw, rh});
                    GtsListing listing = buildListingFromVariables(screen, itemNumber, rx, ry, rw, rh);
                    if (listing != null) {
                        listings.add(listing);
                    }
                }

                // 2. Si MenuDataStore vient de recevoir des données du serveur, on indexe aussi toutes les offres
                //    déjà présentes en mémoire (1..gts_nombre) et mes propres ventes (1..gts_mes_nombre)
                if (includeAllLoadedInMemory) {
                    int loadedCount = parsePositiveInt(getVariable(screen, "gts_nombre"), 0);
                    int maxScan = Math.min(loadedCount, 500);
                    for (int i = 1; i <= maxScan; i++) {
                        if (visibleBoundsByItemNumber.containsKey(i)) {
                            continue;
                        }
                        GtsListing offscreenListing = buildListingFromVariables(screen, i, -1, -1, 0, 0);
                        if (offscreenListing != null) {
                            listings.add(offscreenListing);
                        }
                    }
                }

                return listings;
            } catch (Exception e) {
                return Collections.emptyList();
            }
        }

        private int parsePositiveInt(String val, int fallback) {
            if (val == null || val.isBlank()) return fallback;
            try {
                return Math.max(0, Integer.parseInt(val.trim()));
            } catch (NumberFormatException e) {
                return fallback;
            }
        }

        private GtsListing buildListingFromVariables(Screen screen, int i, int rx, int ry, int rw, int rh) {
            String prefix = "gts_" + i + "_";
            String offerId = getVariable(screen, prefix + "id");
            String type = getVariable(screen, prefix + "type");
            String priceStr = getVariable(screen, prefix + "prix");

            if (priceStr == null || priceStr.isBlank() || "0".equals(priceStr)) {
                return null;
            }

            double totalPrice;
            try {
                totalPrice = Double.parseDouble(priceStr.trim().replace(',', '.'));
            } catch (NumberFormatException e) {
                return null;
            }
            if (totalPrice <= 0) {
                return null;
            }

            String nomCle = getVariable(screen, prefix + "nom_cle");
            String nomRaw = getVariable(screen, prefix + "nom");
            String displayName = null;
            if (nomCle != null && !nomCle.isBlank() && !"0".equals(nomCle)) {
                displayName = I18n.translate(nomCle);
            }
            if (displayName == null || displayName.isBlank() || displayName.equals(nomCle)) {
                if (nomRaw != null && !nomRaw.isBlank() && !"0".equals(nomRaw)) {
                    displayName = stripFormatting(nomRaw);
                } else if (nomCle != null && !"0".equals(nomCle)) {
                    displayName = nomCle;
                }
            }

            int quantity = 1;
            NormalizedKey normalizedKey;

            if ("pokemon".equalsIgnoreCase(type)) {
                String apparence = getVariable(screen, prefix + "apparence");
                String shinyStr = getVariable(screen, prefix + "shiny");
                String infobulle = getVariable(screen, prefix + "infobulle");

                String species = "pokemon";
                boolean shiny = "true".equalsIgnoreCase(shinyStr);

                if (apparence != null && !apparence.isBlank()) {
                    String[] parts = apparence.split(":", 4);
                    if (parts.length > 0 && !parts[0].isBlank()) {
                        species = parts[0];
                    }
                    if (parts.length > 2) {
                        shiny = shiny || Boolean.parseBoolean(parts[2]);
                    }
                } else if (nomCle != null && !nomCle.isBlank()) {
                    species = nomCle;
                }

                String ability = extractAbilityFromTooltip(infobulle);
                normalizedKey = NormalizedKey.forPokemon(species, shiny, ability);

                if (displayName == null || displayName.isBlank()) {
                    displayName = species;
                }
                if (shiny && !displayName.contains("★")) {
                    displayName = displayName + " ★";
                }
                if (!"default".equalsIgnoreCase(ability)) {
                    displayName = displayName + " (" + ability + ")";
                }
            } else {
                String itemId = getVariable(screen, prefix + "objet");
                String qtyStr = getVariable(screen, prefix + "quantite");
                if (qtyStr != null && !qtyStr.isBlank()) {
                    try {
                        quantity = Math.max(1, Integer.parseInt(qtyStr.trim()));
                    } catch (NumberFormatException ignored) {
                    }
                }

                if (itemId == null || itemId.isBlank() || "0".equals(itemId)) {
                    itemId = (nomCle != null && !"0".equals(nomCle)) ? nomCle : (displayName != null ? displayName : "unknown_item");
                }
                normalizedKey = NormalizedKey.forItem(itemId);
                if (displayName == null || displayName.isBlank()) {
                    displayName = itemId;
                }
            }

            String uid = (offerId != null && !offerId.isBlank() && !"0".equals(offerId))
                    ? offerId
                    : (normalizedKey.getValue() + "#" + i + "@" + Math.round(totalPrice) + "x" + quantity);

            return new GtsListing(uid, normalizedKey, displayName, totalPrice, quantity, rx, ry, rw, rh);
        }

        private String extractAbilityFromTooltip(String tooltip) {
            if (tooltip == null || tooltip.isBlank() || "0".equals(tooltip)) {
                return "default";
            }
            String clean = stripFormatting(tooltip);
            for (String line : clean.split("\\r?\\n")) {
                Matcher m = ABILITY_TOOLTIP_PATTERN.matcher(line.trim());
                if (m.find()) {
                    String found = m.group(1).trim();
                    int sep = found.indexOf('·');
                    if (sep > 0) found = found.substring(0, sep).trim();
                    int pipe = found.indexOf('|');
                    if (pipe > 0) found = found.substring(0, pipe).trim();
                    if (!found.isEmpty()) {
                        return found;
                    }
                }
            }
            return "default";
        }

        private String stripFormatting(String input) {
            if (input == null) return "";
            return MC_FORMATTING_CODE.matcher(input).replaceAll("").trim();
        }
    }

    // =========================================================================
    // Dump Debug de la structure des classes (Premier chargement)
    // =========================================================================

    private void dumpClassHierarchy(String header, Object instance) {
        Class<?> clazz = instance.getClass();
        StringBuilder sb = new StringBuilder();
        sb.append("\n================================================================================\n");
        sb.append("[GTS-Tracker DEBUG] ").append(header).append("\n");
        sb.append("Classe exacte : ").append(clazz.getName()).append("\n");
        sb.append("Superclasse   : ").append(clazz.getSuperclass() != null ? clazz.getSuperclass().getName() : "none").append("\n");
        sb.append("--------------------------------------------------------------------------------\n");
        sb.append("Champs internes déclarés :\n");

        Class<?> current = clazz;
        while (current != null && current != Object.class && !current.getName().startsWith("net.minecraft.client.gui.screen.Screen")) {
            for (Field field : current.getDeclaredFields()) {
                if (Modifier.isStatic(field.getModifiers())) {
                    continue;
                }
                field.setAccessible(true);
                String valPreview;
                try {
                    Object val = field.get(instance);
                    if (val == null) {
                        valPreview = "null";
                    } else if (val instanceof Collection<?> col) {
                        Object first = col.isEmpty() ? null : col.iterator().next();
                        valPreview = "Collection[size=" + col.size() + ", elemType=" + (first != null ? first.getClass().getName() : "?") + "]";
                    } else if (val.getClass().isArray()) {
                        int len = Array.getLength(val);
                        valPreview = "Array[len=" + len + ", type=" + val.getClass().getComponentType().getName() + "]";
                    } else {
                        valPreview = val.getClass().getSimpleName() + " (" + truncate(String.valueOf(val), 60) + ")";
                    }
                } catch (Exception e) {
                    valPreview = "<inaccessible: " + e.getMessage() + ">";
                }
                sb.append(String.format("  - [%s] %s %s = %s%n",
                        current.getSimpleName(),
                        field.getType().getSimpleName(),
                        field.getName(),
                        valPreview));
            }
            current = current.getSuperclass();
        }
        sb.append("================================================================================");
        GtsTrackerClient.LOGGER.info(sb.toString());
    }

    private static String truncate(String s, int max) {
        if (s == null) return "";
        return s.length() <= max ? s : s.substring(0, max) + "...";
    }

    // =========================================================================
    // Cache de réflexion générique (Fallback)
    // =========================================================================

    private static class ScreenReflectionCache {
        private final List<Field> candidateCollectionFields = new ArrayList<>();

        ScreenReflectionCache(Class<?> screenClass) {
            List<Field> allFields = getAllInstanceFields(screenClass);
            String[] preferredNames = GtsConfig.get().listingsFieldCandidates;

            for (String candidate : preferredNames) {
                if (candidate == null || candidate.isBlank()) continue;
                String target = candidate.trim().toLowerCase(Locale.ROOT);
                for (Field f : allFields) {
                    if (f.getName().toLowerCase(Locale.ROOT).equals(target) || f.getName().toLowerCase(Locale.ROOT).contains(target)) {
                        if (Collection.class.isAssignableFrom(f.getType()) || f.getType().isArray()) {
                            f.setAccessible(true);
                            if (!candidateCollectionFields.contains(f)) {
                                candidateCollectionFields.add(f);
                            }
                        }
                    }
                }
            }

            for (Field f : allFields) {
                if (Collection.class.isAssignableFrom(f.getType()) || f.getType().isArray()) {
                    f.setAccessible(true);
                    if (!candidateCollectionFields.contains(f)) {
                        candidateCollectionFields.add(f);
                    }
                }
            }
        }

        List<Object> extractRawListingObjects(Screen screen) {
            for (Field field : candidateCollectionFields) {
                try {
                    Object value = field.get(screen);
                    List<Object> extracted = unwrapCollectionOrArray(value);
                    if (!extracted.isEmpty() && looksLikeListingCollection(extracted)) {
                        return extracted;
                    }
                } catch (Exception ignored) {
                }
            }

            List<? extends Element> children = screen.children();
            if (children != null && !children.isEmpty()) {
                List<Object> potentialCards = new ArrayList<>();
                for (Element child : children) {
                    if (child == null) continue;
                    String simpleName = child.getClass().getSimpleName().toLowerCase(Locale.ROOT);
                    if (simpleName.contains("listing") || simpleName.contains("offer") || simpleName.contains("card") || simpleName.contains("entry") || simpleName.contains("slot")) {
                        potentialCards.add(child);
                    }
                }
                if (!potentialCards.isEmpty()) {
                    return potentialCards;
                }
            }

            return Collections.emptyList();
        }

        private List<Object> unwrapCollectionOrArray(Object raw) {
            if (raw == null) return Collections.emptyList();
            if (raw instanceof Collection<?> col) {
                if (col.isEmpty()) return Collections.emptyList();
                List<Object> list = new ArrayList<>(col.size());
                for (Object o : col) {
                    if (o != null) list.add(o);
                }
                return list;
            }
            if (raw.getClass().isArray()) {
                int len = Array.getLength(raw);
                if (len == 0) return Collections.emptyList();
                List<Object> list = new ArrayList<>(len);
                for (int i = 0; i < len; i++) {
                    Object o = Array.get(raw, i);
                    if (o != null) list.add(o);
                }
                return list;
            }
            return Collections.emptyList();
        }

        private boolean looksLikeListingCollection(List<Object> items) {
            Object sample = items.get(0);
            Class<?> c = sample.getClass();
            if (c == String.class || Number.class.isAssignableFrom(c) || c == Boolean.class) {
                return false;
            }
            CardReflectionCache cardMeta = CARD_CACHE.computeIfAbsent(c, CardReflectionCache::new);
            return cardMeta.isValidListingType();
        }
    }

    private static class CardReflectionCache {
        private final Field xField;
        private final Field yField;
        private final Field widthField;
        private final Field heightField;

        private final Field priceField;
        private final Method priceGetter;

        private final Field quantityField;
        private final Field idField;

        private final Field itemStackField;
        private final Field pokemonField;
        private final Field nestedDataField;
        private final List<Field> textOrStringFields = new ArrayList<>();

        CardReflectionCache(Class<?> cardClass) {
            List<Field> allFields = getAllInstanceFields(cardClass);
            GtsConfig cfg = GtsConfig.get();

            this.xField = findNumericField(allFields, cfg.xFieldCandidates);
            this.yField = findNumericField(allFields, cfg.yFieldCandidates);
            this.widthField = findNumericField(allFields, cfg.widthFieldCandidates);
            this.heightField = findNumericField(allFields, cfg.heightFieldCandidates);

            this.priceField = findNumericField(allFields, cfg.priceFieldCandidates);
            this.priceGetter = findGetterByNames(cardClass, "getPrice", "getTotalPrice", "getCost", "price");

            this.quantityField = findNumericField(allFields, cfg.quantityFieldCandidates);
            this.idField = findFieldByNames(allFields, cfg.listingIdFieldCandidates);

            this.itemStackField = findFieldByAssignableType(allFields, ItemStack.class);
            this.pokemonField = findPokemonField(allFields, cfg.pokemonObjectFieldCandidates);
            this.nestedDataField = findNestedDataField(allFields);

            for (Field f : allFields) {
                if (f.getType() == String.class || Text.class.isAssignableFrom(f.getType())) {
                    f.setAccessible(true);
                    textOrStringFields.add(f);
                }
            }
        }

        boolean isValidListingType() {
            return itemStackField != null
                    || pokemonField != null
                    || priceField != null
                    || priceGetter != null
                    || nestedDataField != null;
        }

        GtsListing buildListing(Object cardObj, int index, int totalCount, int gridLeft, int gridTop, int gridRight, int gridBottom) {
            try {
                Object dataObj = cardObj;
                CardReflectionCache dataMeta = this;
                if (nestedDataField != null && itemStackField == null && pokemonField == null && priceField == null) {
                    Object nested = nestedDataField.get(cardObj);
                    if (nested != null) {
                        dataObj = nested;
                        dataMeta = CARD_CACHE.computeIfAbsent(nested.getClass(), CardReflectionCache::new);
                    }
                }

                int x = readInt(cardObj, xField, -1);
                int y = readInt(cardObj, yField, -1);
                int w = readInt(cardObj, widthField, -1);
                int h = readInt(cardObj, heightField, -1);

                if (cardObj instanceof ClickableWidget cw) {
                    if (x < 0) x = cw.getX();
                    if (y < 0) y = cw.getY();
                    if (w <= 0) w = cw.getWidth();
                    if (h <= 0) h = cw.getHeight();
                }

                int gridW = Math.max(100, gridRight - gridLeft);
                int gridH = Math.max(100, gridBottom - gridTop);
                int col = index % 2;
                int row = index / 2;
                int totalRows = Math.max(1, (totalCount + 1) / 2);
                int defaultCardW = (gridW - 8) / 2;
                int defaultCardH = Math.max(28, (gridH - (totalRows - 1) * 4) / totalRows);

                if (x < 0) x = gridLeft + col * (defaultCardW + 8);
                if (y < 0) y = gridTop + row * (defaultCardH + 4);
                if (w <= 0) w = defaultCardW;
                if (h <= 0) h = defaultCardH;

                ItemStack stack = dataMeta.readItemStack(dataObj);
                Object pokemonObj = dataMeta.readPokemonObject(dataObj);

                NormalizedKey normalizedKey = null;
                String displayName = null;
                int quantity = dataMeta.readInt(dataObj, dataMeta.quantityField, -1);

                if (pokemonObj != null) {
                    PokemonReflectionCache pokeMeta = POKEMON_CACHE.computeIfAbsent(pokemonObj.getClass(), PokemonReflectionCache::new);
                    String species = pokeMeta.readSpecies(pokemonObj);
                    boolean shiny = pokeMeta.readShiny(pokemonObj);
                    String ability = pokeMeta.readAbility(pokemonObj);
                    normalizedKey = NormalizedKey.forPokemon(species, shiny, ability);
                    displayName = pokeMeta.formatDisplayName(species, shiny, ability);
                    if (quantity <= 0) quantity = 1;
                } else if (stack != null && !stack.isEmpty()) {
                    NormalizedKey nbtPokeKey = tryExtractPokemonFromStackNbt(stack);
                    if (nbtPokeKey != null) {
                        normalizedKey = nbtPokeKey;
                    } else {
                        Identifier id = Registries.ITEM.getId(stack.getItem());
                        normalizedKey = NormalizedKey.forItem(id != null ? id.toString() : "minecraft:air");
                    }
                    displayName = stack.getName().getString();
                    if (quantity <= 0) {
                        quantity = Math.max(1, stack.getCount());
                    }
                }

                double totalPrice = dataMeta.readPrice(dataObj);
                if (totalPrice <= 0 && dataObj != cardObj) {
                    totalPrice = this.readPrice(cardObj);
                }

                if (totalPrice <= 0 || displayName == null) {
                    List<String> lines = collectAllTextLines(cardObj, dataObj, stack);
                    if (displayName == null && !lines.isEmpty()) {
                        displayName = lines.get(0);
                    }
                    if (totalPrice <= 0) {
                        totalPrice = parsePriceFromLines(lines);
                    }
                    if (quantity <= 0) {
                        quantity = parseQuantityFromLines(lines);
                    }
                }

                if (quantity <= 0) {
                    quantity = 1;
                }

                if (normalizedKey == null && displayName != null) {
                    normalizedKey = NormalizedKey.forItem("pokeisland:" + displayName.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9_]", "_"));
                }

                if (normalizedKey == null || totalPrice <= 0) {
                    return null;
                }

                String uid = dataMeta.readUid(dataObj);
                return new GtsListing(uid, normalizedKey, displayName, totalPrice, quantity, x, y, w, h);
            } catch (Exception e) {
                return null;
            }
        }

        private ItemStack readItemStack(Object obj) {
            if (itemStackField == null || obj == null) return null;
            try {
                Object val = itemStackField.get(obj);
                return (val instanceof ItemStack stack) ? stack : null;
            } catch (Exception e) {
                return null;
            }
        }

        private Object readPokemonObject(Object obj) {
            if (pokemonField == null || obj == null) return null;
            try {
                return pokemonField.get(obj);
            } catch (Exception e) {
                return null;
            }
        }

        private double readPrice(Object obj) {
            if (obj == null) return -1;
            if (priceField != null) {
                try {
                    Object val = priceField.get(obj);
                    if (val instanceof Number num) {
                        return num.doubleValue();
                    }
                } catch (Exception ignored) {
                }
            }
            if (priceGetter != null) {
                try {
                    Object val = priceGetter.invoke(obj);
                    if (val instanceof Number num) {
                        return num.doubleValue();
                    }
                } catch (Exception ignored) {
                }
            }
            return -1;
        }

        private int readInt(Object obj, Field field, int fallback) {
            if (obj == null || field == null) return fallback;
            try {
                Object val = field.get(obj);
                if (val instanceof Number num) {
                    return num.intValue();
                }
            } catch (Exception ignored) {
            }
            return fallback;
        }

        private String readUid(Object obj) {
            if (obj == null || idField == null) return null;
            try {
                Object val = idField.get(obj);
                if (val instanceof UUID uuid) return uuid.toString();
                if (val != null) return String.valueOf(val);
            } catch (Exception ignored) {
            }
            return null;
        }

        private List<String> collectAllTextLines(Object cardObj, Object dataObj, ItemStack stack) {
            List<String> lines = new ArrayList<>();
            collectTextFields(cardObj, this.textOrStringFields, lines);
            if (dataObj != null && dataObj != cardObj) {
                CardReflectionCache dm = CARD_CACHE.get(dataObj.getClass());
                if (dm != null) {
                    collectTextFields(dataObj, dm.textOrStringFields, lines);
                }
            }
            if (stack != null && !stack.isEmpty()) {
                lines.add(stack.getName().getString());
                LoreComponent lore = stack.get(DataComponentTypes.LORE);
                if (lore != null && lore.lines() != null) {
                    for (Text line : lore.lines()) {
                        if (line != null) {
                            lines.add(line.getString());
                        }
                    }
                }
            }
            return lines;
        }

        private void collectTextFields(Object instance, List<Field> fields, List<String> out) {
            for (Field f : fields) {
                try {
                    Object val = f.get(instance);
                    if (val instanceof Text t) {
                        String s = t.getString();
                        if (!s.isBlank()) out.add(s);
                    } else if (val instanceof String s && !s.isBlank()) {
                        out.add(s);
                    }
                } catch (Exception ignored) {
                }
            }
        }
    }

    private static class PokemonReflectionCache {
        private final Method getSpeciesMethod;
        private final Field speciesField;

        private final Method getShinyMethod;
        private final Field shinyField;

        private final Method getAbilityMethod;
        private final Field abilityField;

        PokemonReflectionCache(Class<?> pokeClass) {
            List<Field> fields = getAllInstanceFields(pokeClass);
            this.getSpeciesMethod = findGetterByNames(pokeClass, "getSpecies", "species");
            this.speciesField = findFieldByNames(fields, new String[]{"species", "pokemonSpecies", "speciesId"});

            this.getShinyMethod = findGetterByNames(pokeClass, "getShiny", "isShiny", "shiny");
            this.shinyField = findFieldByNames(fields, new String[]{"shiny", "isShiny"});

            this.getAbilityMethod = findGetterByNames(pokeClass, "getAbility", "ability");
            this.abilityField = findFieldByNames(fields, new String[]{"ability", "talent"});
        }

        String readSpecies(Object pokeObj) {
            Object raw = invokeOrGet(pokeObj, getSpeciesMethod, speciesField);
            if (raw == null) return "pokemon";
            try {
                Method getName = raw.getClass().getMethod("getName");
                Object nameVal = getName.invoke(raw);
                if (nameVal != null) return String.valueOf(nameVal);
            } catch (Exception ignored) {
            }
            return String.valueOf(raw);
        }

        boolean readShiny(Object pokeObj) {
            Object raw = invokeOrGet(pokeObj, getShinyMethod, shinyField);
            if (raw instanceof Boolean b) return b;
            return "true".equalsIgnoreCase(String.valueOf(raw));
        }

        String readAbility(Object pokeObj) {
            Object raw = invokeOrGet(pokeObj, getAbilityMethod, abilityField);
            if (raw == null) return "default";
            try {
                Method getName = raw.getClass().getMethod("getName");
                Object nameVal = getName.invoke(raw);
                if (nameVal != null) return String.valueOf(nameVal);
            } catch (Exception ignored) {
            }
            return String.valueOf(raw);
        }

        String formatDisplayName(String species, boolean shiny, String ability) {
            String capSpecies = species.isEmpty()
                    ? "Pokémon"
                    : Character.toUpperCase(species.charAt(0)) + species.substring(1);
            StringBuilder sb = new StringBuilder(capSpecies);
            if (shiny) {
                sb.append(" ★");
            }
            if (ability != null && !ability.isBlank() && !"default".equalsIgnoreCase(ability)) {
                sb.append(" (").append(ability).append(")");
            }
            return sb.toString();
        }

        private Object invokeOrGet(Object target, Method method, Field field) {
            if (target == null) return null;
            if (method != null) {
                try {
                    return method.invoke(target);
                } catch (Exception ignored) {
                }
            }
            if (field != null) {
                try {
                    return field.get(target);
                } catch (Exception ignored) {
                }
            }
            return null;
        }
    }

    private static NormalizedKey tryExtractPokemonFromStackNbt(ItemStack stack) {
        NbtComponent customData = stack.get(DataComponentTypes.CUSTOM_DATA);
        if (customData == null) {
            return null;
        }
        NbtCompound nbt = customData.copyNbt();
        if (nbt == null || nbt.isEmpty()) {
            return null;
        }

        NbtCompound pokeTag = nbt.contains("pokemon") ? nbt.getCompound("pokemon") : nbt;
        String species = getNbtString(pokeTag, "Species", "species", "pokemon_species");
        if (species == null || species.isBlank()) {
            return null;
        }
        boolean shiny = pokeTag.getBoolean("Shiny") || pokeTag.getBoolean("shiny") || pokeTag.getBoolean("is_shiny");
        String ability = getNbtString(pokeTag, "Ability", "ability", "talent");
        if (ability == null && pokeTag.contains("Ability", 10)) {
            NbtCompound abTag = pokeTag.getCompound("Ability");
            ability = getNbtString(abTag, "AbilityName", "name", "id");
        }
        return NormalizedKey.forPokemon(species, shiny, ability != null ? ability : "default");
    }

    private static String getNbtString(NbtCompound tag, String... keys) {
        for (String k : keys) {
            if (tag.contains(k, 8)) {
                String v = tag.getString(k);
                if (v != null && !v.isBlank()) return v;
            }
        }
        return null;
    }

    private static double parsePriceFromLines(List<String> lines) {
        for (String line : lines) {
            String lower = line.toLowerCase(Locale.ROOT);
            if (lower.contains("prix") || lower.contains("price") || lower.contains("$") || lower.contains("₽") || lower.contains("pokedollar")) {
                Matcher m = PRICE_TEXT_PATTERN.matcher(line);
                while (m.find()) {
                    String rawDigits = m.group(1).replaceAll("[\\s_]", "").replace(',', '.');
                    if (rawDigits.indexOf('.') != rawDigits.lastIndexOf('.')) {
                        rawDigits = rawDigits.replace(".", "");
                    }
                    try {
                        double val = Double.parseDouble(rawDigits);
                        if (val > 0) return val;
                    } catch (NumberFormatException ignored) {
                    }
                }
            }
        }
        return -1;
    }

    private static int parseQuantityFromLines(List<String> lines) {
        for (String line : lines) {
            Matcher m = QUANTITY_TEXT_PATTERN.matcher(line);
            if (m.find()) {
                try {
                    return Integer.parseInt(m.group(1));
                } catch (NumberFormatException ignored) {
                }
            }
        }
        return 1;
    }

    private static List<Field> getAllInstanceFields(Class<?> clazz) {
        List<Field> fields = new ArrayList<>();
        Class<?> current = clazz;
        while (current != null && current != Object.class) {
            for (Field f : current.getDeclaredFields()) {
                if (!Modifier.isStatic(f.getModifiers())) {
                    f.setAccessible(true);
                    fields.add(f);
                }
            }
            current = current.getSuperclass();
        }
        return fields;
    }

    private static Field findNumericField(List<Field> fields, String[] candidates) {
        if (candidates == null) return null;
        for (String candidate : candidates) {
            if (candidate == null || candidate.isBlank()) continue;
            String target = candidate.trim().toLowerCase(Locale.ROOT);
            for (Field f : fields) {
                if (isNumericType(f.getType()) && f.getName().toLowerCase(Locale.ROOT).equals(target)) {
                    return f;
                }
            }
        }
        return null;
    }

    private static Field findFieldByNames(List<Field> fields, String[] candidates) {
        if (candidates == null) return null;
        for (String candidate : candidates) {
            if (candidate == null || candidate.isBlank()) continue;
            String target = candidate.trim().toLowerCase(Locale.ROOT);
            for (Field f : fields) {
                if (f.getName().toLowerCase(Locale.ROOT).equals(target)) {
                    return f;
                }
            }
        }
        return null;
    }

    private static Field findFieldByAssignableType(List<Field> fields, Class<?> targetType) {
        for (Field f : fields) {
            if (targetType.isAssignableFrom(f.getType())) {
                return f;
            }
        }
        return null;
    }

    private static Field findPokemonField(List<Field> fields, String[] candidates) {
        Field byName = findFieldByNames(fields, candidates);
        if (byName != null) return byName;
        for (Field f : fields) {
            String typeName = f.getType().getName().toLowerCase(Locale.ROOT);
            if (typeName.contains("cobblemon") && typeName.contains("pokemon")) {
                return f;
            }
        }
        return null;
    }

    private static Field findNestedDataField(List<Field> fields) {
        for (Field f : fields) {
            String name = f.getName().toLowerCase(Locale.ROOT);
            String type = f.getType().getSimpleName().toLowerCase(Locale.ROOT);
            if (name.contains("listing") || name.contains("offer") || name.contains("entry")
                    || type.contains("listing") || type.contains("offer")) {
                return f;
            }
        }
        return null;
    }

    private static Method findGetterByNames(Class<?> clazz, String... methodNames) {
        for (String name : methodNames) {
            try {
                Method m = clazz.getMethod(name);
                if (m.getParameterCount() == 0 && m.getReturnType() != void.class) {
                    m.setAccessible(true);
                    return m;
                }
            } catch (NoSuchMethodException ignored) {
            }
        }
        return null;
    }

    private static boolean isNumericType(Class<?> type) {
        return type == int.class || type == long.class || type == double.class || type == float.class
                || Number.class.isAssignableFrom(type);
    }
}
