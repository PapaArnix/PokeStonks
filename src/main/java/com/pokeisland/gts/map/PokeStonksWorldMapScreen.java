package com.pokeisland.gts.map;

import com.mojang.blaze3d.systems.RenderSystem;
import com.pokeisland.gts.client.GtsConfig;
import com.pokeisland.gts.hud.PokeStonksPlayerTracker;
import com.pokeisland.gts.map.MapColorSampler.MapViewMode;
import com.pokeisland.gts.map.MapEntityRadar.EntityKind;
import com.pokeisland.gts.map.MapEntityRadar.RadarEntity;
import com.pokeisland.gts.map.MapRaidCrystalTracker.RaidCrystalMarker;
import com.pokeisland.gts.map.PokeStonksWishlistManager.AddResult;
import com.pokeisland.gts.map.PokeStonksWishlistManager.SpeciesEntry;
import com.pokeisland.gts.map.PokeStonksWishlistManager.WishlistDisplayEntry;
import com.pokeisland.gts.ui.PokeStonksInGameHud;
import com.pokeisland.gts.ui.PokeStonksInGameHud.HudCanvasBridge;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.TextFieldWidget;
import net.minecraft.client.render.BufferBuilder;
import net.minecraft.client.render.BufferRenderer;
import net.minecraft.client.render.BuiltBuffer;
import net.minecraft.client.render.GameRenderer;
import net.minecraft.client.render.Tessellator;
import net.minecraft.client.render.VertexFormat;
import net.minecraft.client.render.VertexFormats;
import net.minecraft.item.ItemStack;
import net.minecraft.text.Text;
import net.minecraft.util.Identifier;
import org.joml.Matrix4f;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

import static com.pokeisland.gts.ui.PokeStonksInGameHud.*;

/**
 * Carte plein écran interactive complète inspirée de JourneyMap au style GTS PokeIsland.
 * - Déplacement (glisser-déposer clic gauche) & zoom fluide centré sur le curseur (0.125x à 8.0x)
 * - Modes de vue : Surface, Nuit, Grottes, Biomes
 * - Radar d'entités Cobblemon (icônes, Shiny, Légendaires, Joueurs, Mobs) avec infobulles détaillées
 * - Double-clic ou clic droit pour créer un Waypoint, copier/partager les coordonnées ou centrer
 * - Tiroir latéral Gestionnaire de Waypoints & Options complètes de la carte.
 */
public class PokeStonksWorldMapScreen extends Screen {

    private enum DrawerMode {
        NONE, WAYPOINTS, WISHLIST, OPTIONS
    }

    private record ButtonHit(String id, int x, int y, int w, int h) {
        boolean contains(int mx, int my) {
            return mx >= x && mx < x + w && my >= y && my < y + h;
        }
    }

    private record SearchResult(
            String kindTag,
            String title,
            String subtitle,
            int color,
            double worldX,
            double worldZ,
            int distMeters,
            ItemStack icon,
            Identifier skinTexture,
            String symbol,
            int sortPriority,
            boolean prefixMatch
    ) {}

    private final Screen parent;
    private double centerX = 0.0;
    private double centerZ = 0.0;
    private float zoom = 1.5f;
    private boolean initializedPos = false;
    private boolean followPlayer = false;

    // État interaction souris
    private boolean dragging = false;
    private boolean dragMoved = false;
    private double lastMouseX;
    private double lastMouseY;
    private long lastClickMs = 0L;
    private int lastClickBtn = -1;

    // Menu contextuel clic-droit
    private boolean contextOpen = false;
    private int contextMenuX = 0;
    private int contextMenuY = 0;
    private int contextWorldX = 0;
    private int contextWorldY = 64;
    private int contextWorldZ = 0;
    private String contextPokemonName = null;
    private boolean contextPokemonWishlisted = false;
    private static final int CTX_W = 156;
    private static final int CTX_ITEM_H = 16;

    // Barre de recherche (Ctrl+F) et ping de localisation
    private boolean searchOpen = false;
    private TextFieldWidget searchField;
    private final List<SearchResult> searchResults = new ArrayList<>();
    private final List<ButtonHit> searchHits = new ArrayList<>();
    private int searchSelectedIdx = 0;
    private int searchBoxBottomY = 0;
    private long lastSearchRefreshAt = 0L;

    private double pingWorldX = 0.0;
    private double pingWorldZ = 0.0;
    private String pingLabel = "";
    private int pingColor = COLOR_GOLD;
    private long pingUntilMs = 0L;

    // Tiroir latéral droit
    private DrawerMode drawerMode = DrawerMode.NONE;
    private boolean showAllDimWaypoints = false;
    private int waypointScroll = 0;
    private boolean confirmClearMap = false;

    // Wishlist Radar
    private TextFieldWidget wishlistField;
    private int wishlistScroll = 0;
    private List<SpeciesEntry> wishlistSuggestions = List.of();

    private final List<ButtonHit> toolbarHits = new ArrayList<>();
    private final List<ButtonHit> drawerHits = new ArrayList<>();
    private final List<Waypoint> displayedDrawerWaypoints = new ArrayList<>();
    private final List<RadarEntity> visEntities = new ArrayList<>(128);
    private float[] visSx = new float[256];
    private float[] visSy = new float[256];
    private float[] visSpriteScale = new float[256];

    public PokeStonksWorldMapScreen(Screen parent) {
        this(parent, false);
    }

    public PokeStonksWorldMapScreen(Screen parent, boolean openWishlistOnInit) {
        super(Text.literal("PokéStonks · Carte du Monde"));
        this.parent = parent;
        if (openWishlistOnInit) {
            this.drawerMode = DrawerMode.WISHLIST;
        }
    }

    public boolean isCaveViewActive() {
        return getViewMode() == MapViewMode.CAVE;
    }

    private MapViewMode getViewMode() {
        GtsConfig cfg = GtsConfig.get();
        cfg.ensureLayoutsInitialized();
        return MapViewMode.fromName(cfg.map.mapViewMode);
    }

    @Override
    protected void init() {
        super.init();
        if (!initializedPos && this.client != null && this.client.player != null) {
            centerX = this.client.player.getX();
            centerZ = this.client.player.getZ();
            initializedPos = true;
        }

        String prevSearch = searchField != null ? searchField.getText() : "";
        searchField = new TextFieldWidget(this.textRenderer, 10, 40, 186, 15, Text.literal("Rechercher"));
        searchField.setMaxLength(40);
        searchField.setPlaceholder(Text.literal("Pokémon, joueur, raid, repère..."));
        searchField.setText(prevSearch);
        searchField.setVisible(searchOpen);
        searchField.setFocused(searchOpen);
        searchField.setChangedListener(s -> {
            searchSelectedIdx = 0;
            rebuildSearchResults();
        });

        String prevWish = wishlistField != null ? wishlistField.getText() : "";
        wishlistField = new TextFieldWidget(this.textRenderer, Math.max(8, this.width - 228 - 6 + 6), 76, 186, 15, Text.literal("Wishlist"));
        wishlistField.setMaxLength(32);
        wishlistField.setPlaceholder(Text.literal("Nom (ex: Évoli, Ditto)..."));
        wishlistField.setText(prevWish);
        wishlistField.setVisible(drawerMode == DrawerMode.WISHLIST);
        wishlistField.setFocused(drawerMode == DrawerMode.WISHLIST && !searchOpen);
        wishlistField.setChangedListener(s -> wishlistSuggestions = PokeStonksWishlistManager.searchSuggestions(s, 5));

        if (searchOpen) {
            rebuildSearchResults();
        }
        if (drawerMode == DrawerMode.WISHLIST && !prevWish.isBlank()) {
            wishlistSuggestions = PokeStonksWishlistManager.searchSuggestions(prevWish, 5);
        }
    }

    @Override
    public void tick() {
        super.tick();
        if (followPlayer && !dragging && this.client != null && this.client.player != null) {
            centerX = this.client.player.getX();
            centerZ = this.client.player.getZ();
        }
    }

    @Override
    public void renderBackground(DrawContext context, int mouseX, int mouseY, float delta) {
    }

    @Override
    public void render(DrawContext context, int mouseX, int mouseY, float delta) {
        MinecraftClient client = this.client != null ? this.client : MinecraftClient.getInstance();
        GtsConfig cfg = GtsConfig.get();
        cfg.ensureLayoutsInitialized();
        GtsConfig.MapSettings mapCfg = cfg.map;
        MapViewMode mode = getViewMode();

        // 1. Fond bleu nuit profond
        context.fill(0, 0, this.width, this.height, 0xFF061326);

        float midX = this.width / 2.0f;
        float midY = this.height / 2.0f;

        // 2. Tuiles de carte (régions 512x512 ou coupe souterraine)
        context.draw();
        PokeStonksMinimapRenderer.renderMapTiles(
                context, client, mode, centerX, centerZ, midX, midY,
                Math.round(this.width * 1.15f), Math.round(this.height * 1.15f), zoom
        );

        // 3. Grille de chunks (16x16) & régions (512x512)
        if (mapCfg.showChunkGrid) {
            renderWorldGrid(context, midX, midY);
        }

        // Variables curseur -> monde
        double cursorWorldX = screenToWorldX(mouseX);
        double cursorWorldZ = screenToWorldZ(mouseY);

        // Objets survolés pour infobulle
        RadarEntity hoveredEntity = null;
        RaidCrystalMarker hoveredRaid = null;
        Waypoint hoveredWaypoint = null;

        // 4. Radar Entités & Pokémon Cobblemon (rendu groupé en 3 passes)
        if (client != null && client.player != null && client.world != null) {
            List<RadarEntity> entities = MapEntityRadar.getEntities(client, mapCfg);
            float pulse = 0.65f + 0.35f * (float) Math.sin((System.currentTimeMillis() % 1200L) / 1200.0 * Math.PI * 2.0);
            int shinyOuterAlpha = Math.round(125 * pulse);
            int shinyInnerAlpha = Math.round(145 * pulse);
            int legGlowAlpha = Math.round(165 * pulse);
            int glintCol = (pulse > 0.82f) ? 0xFFFFFFFF : 0xFFFFE74B;

            visEntities.clear();
            int visCount = 0;
            boolean anyPokemonSprite = false;

            for (RadarEntity ent : entities) {
                float sx = worldToScreenX(ent.x());
                float sy = worldToScreenY(ent.z());
                if (sx < -28 || sx > this.width + 28 || sy < -28 || sy > this.height + 28) continue;

                boolean isPokemon = ent.kind() == EntityKind.POKEMON_NORMAL
                        || ent.kind() == EntityKind.POKEMON_SHINY
                        || ent.kind() == EntityKind.POKEMON_LEGENDARY
                        || ent.kind() == EntityKind.POKEMON_SHINY_LEGENDARY;
                boolean isShiny = ent.kind() == EntityKind.POKEMON_SHINY
                        || ent.kind() == EntityKind.POKEMON_SHINY_LEGENDARY;
                boolean isSpecialPoke = isShiny || ent.kind() == EntityKind.POKEMON_LEGENDARY;
                boolean isHighlightedPoke = isSpecialPoke || ent.wishlisted();
                boolean hasIcon = ent.pokemonIcon() != null && !ent.pokemonIcon().isEmpty();
                boolean drawIcons = isPokemon && hasIcon && (isHighlightedPoke || zoom >= 0.35f);

                float hitRadius = drawIcons ? (isShiny ? 15.0f : (ent.wishlisted() ? 13.5f : 12.0f)) : (ent.kind() == EntityKind.PLAYER ? 9.0f : (isHighlightedPoke ? 8.0f : 4.5f));
                if (!isOverUi(mouseX, mouseY) && Math.hypot(mouseX - sx, mouseY - sy) <= hitRadius) {
                    hoveredEntity = ent;
                }

                float spriteScale = 0.0f;
                if (drawIcons) {
                    if (isShiny) {
                        spriteScale = zoom >= 1.25f ? 1.80f : 1.55f;
                    } else if (ent.kind() == EntityKind.POKEMON_LEGENDARY) {
                        spriteScale = zoom >= 1.25f ? 1.70f : 1.45f;
                    } else if (ent.wishlisted()) {
                        spriteScale = zoom >= 1.25f ? 1.65f : 1.40f;
                    } else {
                        spriteScale = zoom >= 2.5f ? 1.65f : (zoom >= 1.25f ? 1.45f : (zoom >= 0.60f ? 1.25f : 1.05f));
                    }
                    anyPokemonSprite = true;
                }

                if (visCount >= visSx.length) {
                    int newLen = visSx.length * 2;
                    visSx = Arrays.copyOf(visSx, newLen);
                    visSy = Arrays.copyOf(visSy, newLen);
                    visSpriteScale = Arrays.copyOf(visSpriteScale, newLen);
                }
                visSx[visCount] = sx;
                visSy[visCount] = sy;
                visSpriteScale[visCount] = spriteScale;
                visEntities.add(ent);
                visCount++;
            }

            // Passe 1 : tous les halos et disques circulaires des Pokémon en un seul draw call
            if (anyPokemonSprite) {
                context.draw();
                RenderSystem.enableBlend();
                RenderSystem.defaultBlendFunc();
                RenderSystem.disableCull();
                RenderSystem.setShader(GameRenderer::getPositionColorProgram);
                Matrix4f mat = context.getMatrices().peek().getPositionMatrix();
                BufferBuilder bgBuf = Tessellator.getInstance().begin(VertexFormat.DrawMode.TRIANGLES, VertexFormats.POSITION_COLOR);

                for (int i = 0; i < visCount; i++) {
                    float spriteScale = visSpriteScale[i];
                    if (spriteScale <= 0.0f) continue;
                    RadarEntity ent = visEntities.get(i);
                    float sx = visSx[i];
                    float sy = visSy[i];
                    float bgR = 7.4f * spriteScale;

                    if (ent.kind() == EntityKind.POKEMON_SHINY || ent.kind() == EntityKind.POKEMON_SHINY_LEGENDARY) {
                        PokeStonksMinimapRenderer.appendFilledCircle(bgBuf, mat, sx, sy, bgR + 4.0f, (shinyOuterAlpha << 24) | 0xFFE74B, 24);
                        PokeStonksMinimapRenderer.appendFilledCircle(bgBuf, mat, sx, sy, bgR + 0.5f, 0xDD3A2C04, 24);
                        PokeStonksMinimapRenderer.appendFilledCircle(bgBuf, mat, sx, sy, bgR, (shinyInnerAlpha << 24) | 0xFFB800, 24);
                        PokeStonksMinimapRenderer.appendCircleRingAsTriangles(bgBuf, mat, sx, sy, bgR - 0.8f, bgR + 1.0f, 0xFFFFE74B, 24);
                        if (ent.kind() == EntityKind.POKEMON_SHINY_LEGENDARY) {
                            PokeStonksMinimapRenderer.appendCircleRingAsTriangles(bgBuf, mat, sx, sy, bgR + 1.1f, bgR + 2.4f, 0xFFC084FC, 24);
                        }
                    } else if (ent.kind() == EntityKind.POKEMON_LEGENDARY) {
                        PokeStonksMinimapRenderer.appendFilledCircle(bgBuf, mat, sx, sy, bgR + 3.0f, (legGlowAlpha << 24) | 0xC084FC, 24);
                        PokeStonksMinimapRenderer.appendFilledCircle(bgBuf, mat, sx, sy, bgR, 0xCC1E0A38, 24);
                        PokeStonksMinimapRenderer.appendCircleRingAsTriangles(bgBuf, mat, sx, sy, bgR - 0.8f, bgR + 1.0f, 0xFFC084FC, 24);
                    } else if (ent.wishlisted()) {
                        PokeStonksMinimapRenderer.appendFilledCircle(bgBuf, mat, sx, sy, bgR + 3.0f, (legGlowAlpha << 24) | 0xF472B6, 24);
                        PokeStonksMinimapRenderer.appendFilledCircle(bgBuf, mat, sx, sy, bgR, 0xCC330A22, 24);
                        PokeStonksMinimapRenderer.appendCircleRingAsTriangles(bgBuf, mat, sx, sy, bgR - 0.8f, bgR + 1.0f, 0xFFF472B6, 24);
                    } else if (ent.huntTarget()) {
                        PokeStonksMinimapRenderer.appendFilledCircle(bgBuf, mat, sx, sy, bgR + 2.4f, 0x55FB923C, 24);
                        PokeStonksMinimapRenderer.appendFilledCircle(bgBuf, mat, sx, sy, bgR, 0xCC2C1204, 24);
                        PokeStonksMinimapRenderer.appendCircleRingAsTriangles(bgBuf, mat, sx, sy, bgR - 0.7f, bgR + 0.8f, 0xFFFB923C, 24);
                    } else if (mapCfg.highlightUncaughtPokedex && ent.uncaught()) {
                        PokeStonksMinimapRenderer.appendFilledCircle(bgBuf, mat, sx, sy, bgR + 2.4f, 0x5522D3EE, 24);
                        PokeStonksMinimapRenderer.appendFilledCircle(bgBuf, mat, sx, sy, bgR, 0xCC062B38, 24);
                        PokeStonksMinimapRenderer.appendCircleRingAsTriangles(bgBuf, mat, sx, sy, bgR - 0.7f, bgR + 0.8f, 0xFF22D3EE, 24);
                    } else if (mapCfg.highlightLivingDex && ent.livingDexMissing()) {
                        PokeStonksMinimapRenderer.appendFilledCircle(bgBuf, mat, sx, sy, bgR + 2.4f, 0x5522C55E, 24);
                        PokeStonksMinimapRenderer.appendFilledCircle(bgBuf, mat, sx, sy, bgR, 0xCC052E16, 24);
                        PokeStonksMinimapRenderer.appendCircleRingAsTriangles(bgBuf, mat, sx, sy, bgR - 0.7f, bgR + 0.8f, 0xFF22C55E, 24);
                    } else {
                        PokeStonksMinimapRenderer.appendFilledCircle(bgBuf, mat, sx, sy, bgR, 0x99061326, 24);
                        PokeStonksMinimapRenderer.appendCircleRingAsTriangles(bgBuf, mat, sx, sy, bgR - 0.7f, bgR + 0.5f, 0xAA64748B, 24);
                    }
                }
                BuiltBuffer builtBg = bgBuf.endNullable();
                if (builtBg != null) {
                    BufferRenderer.drawWithGlobalProgram(builtBg);
                }
                RenderSystem.enableCull();
            }

            // Passe 2 : sprites Pokémon groupés, têtes de joueurs et points de mobs
            for (int i = 0; i < visCount; i++) {
                RadarEntity ent = visEntities.get(i);
                float sx = visSx[i];
                float sy = visSy[i];
                float spriteScale = visSpriteScale[i];

                if (spriteScale > 0.0f) {
                    float offset = 8.0f * spriteScale;
                    context.getMatrices().push();
                    context.getMatrices().translate(sx - offset, sy - offset, 0.0f);
                    context.getMatrices().scale(spriteScale, spriteScale, 1.0f);
                    context.drawItem(ent.pokemonIcon(), 0, 0);
                    context.getMatrices().pop();
                } else if (ent.kind() == EntityKind.PLAYER) {
                    PokeStonksMinimapRenderer.drawPlayerHeadMarker(context, ent.skinTexture(), sx, sy, 14, 0xFF38BDF8, false, 0.0f);
                } else {
                    int isx = Math.round(sx);
                    int isy = Math.round(sy);
                    boolean isSpecialPoke = ent.kind() == EntityKind.POKEMON_SHINY
                            || ent.kind() == EntityKind.POKEMON_SHINY_LEGENDARY
                            || ent.kind() == EntityKind.POKEMON_LEGENDARY;
                    int r = isSpecialPoke ? 4 : 2;
                    context.fill(isx - r - 1, isy - r - 1, isx + r + 1, isy + r + 1, 0xDD061326);
                    context.fill(isx - r, isy - r, isx + r, isy + r, ent.color());
                }
            }
            context.draw();

            // Passe 3 : étiquettes, éclats Shiny et noms de joueurs au-dessus des sprites
            for (int i = 0; i < visCount; i++) {
                RadarEntity ent = visEntities.get(i);
                float sx = visSx[i];
                float sy = visSy[i];
                float spriteScale = visSpriteScale[i];
                int isx = Math.round(sx);
                int isy = Math.round(sy);

                if (spriteScale > 0.0f) {
                    float bgR = 7.4f * spriteScale;
                    int iBgR = Math.round(bgR);

                    if (ent.kind() == EntityKind.POKEMON_SHINY || ent.kind() == EntityKind.POKEMON_SHINY_LEGENDARY) {
                        context.fill(isx - iBgR - 2, isy - iBgR - 2, isx - iBgR, isy - iBgR, glintCol);
                        context.fill(isx + iBgR, isy - iBgR - 2, isx + iBgR + 2, isy - iBgR, glintCol);
                        context.fill(isx - iBgR - 2, isy + iBgR, isx - iBgR, isy + iBgR + 2, glintCol);
                        context.fill(isx + iBgR, isy + iBgR, isx + iBgR + 2, isy + iBgR + 2, glintCol);

                        drawScaledText(context, this.textRenderer, "✦", sx + bgR - 2.0f, sy - bgR - 4.0f, 0.85f, 0xFFFFE74B, true);

                        if (mapCfg.showSpecialPokemonLabels) {
                            String prefix = ent.kind() == EntityKind.POKEMON_SHINY_LEGENDARY ? "✦★ SHINY LÉG. · " : "✦ SHINY · ";
                            String tag = prefix + ent.name();
                            int tw = Math.round(this.textRenderer.getWidth(tag) * 0.75f);
                            int ly = isy + iBgR + 2;
                            context.fill(isx - tw / 2 - 3, ly, isx + tw / 2 + 3, ly + 10, 0xDD1F1604);
                            drawRectBorder(context, isx - tw / 2 - 3, ly, tw + 6, 10, 0xFFFFE74B);
                            drawScaledText(context, this.textRenderer, tag, sx - tw / 2.0f, ly + 2.0f, 0.75f, 0xFFFFE74B, true);
                        }
                    } else if (ent.kind() == EntityKind.POKEMON_LEGENDARY && mapCfg.showSpecialPokemonLabels) {
                        String tag = "★ " + ent.name();
                        int tw = Math.round(this.textRenderer.getWidth(tag) * 0.75f);
                        int ly = isy + iBgR + 2;
                        context.fill(isx - tw / 2 - 3, ly, isx + tw / 2 + 3, ly + 10, 0xDD1A0830);
                        drawRectBorder(context, isx - tw / 2 - 3, ly, tw + 6, 10, 0xFFC084FC);
                        drawScaledText(context, this.textRenderer, tag, sx - tw / 2.0f, ly + 2.0f, 0.75f, 0xFFC084FC, true);
                    } else if (ent.kind() == EntityKind.POKEMON_NORMAL) {
                        if (ent.wishlisted()) {
                            drawScaledText(context, this.textRenderer, "♥", sx + bgR - 2.0f, sy - bgR - 4.0f, 0.80f, 0xFFF472B6, true);
                            if (mapCfg.showSpecialPokemonLabels || zoom >= 0.45f) {
                                String tag = "♥ " + ent.name();
                                int tw = Math.round(this.textRenderer.getWidth(tag) * 0.72f);
                                int ly = isy + iBgR + 2;
                                context.fill(isx - tw / 2 - 3, ly, isx + tw / 2 + 3, ly + 10, 0xDD330A22);
                                drawRectBorder(context, isx - tw / 2 - 3, ly, tw + 6, 10, 0xFFF472B6);
                                drawScaledText(context, this.textRenderer, tag, sx - tw / 2.0f, ly + 2.0f, 0.72f, 0xFFF472B6, true);
                            }
                        } else if (ent.huntTarget() && zoom >= 0.65f) {
                            String tag = "◆ CHASSE";
                            int tw = Math.round(this.textRenderer.getWidth(tag) * 0.68f);
                            int ly = isy + iBgR + 2;
                            context.fill(isx - tw / 2 - 3, ly, isx + tw / 2 + 3, ly + 9, 0xDD2C1204);
                            drawRectBorder(context, isx - tw / 2 - 3, ly, tw + 6, 9, 0xFFFB923C);
                            drawScaledText(context, this.textRenderer, tag, sx - tw / 2.0f, ly + 1.5f, 0.68f, 0xFFFB923C, true);
                        } else if (mapCfg.highlightUncaughtPokedex && ent.uncaught() && zoom >= 0.75f) {
                            drawScaledText(context, this.textRenderer, "+", sx + bgR - 2.0f, sy - bgR - 3.0f, 0.75f, 0xFF22D3EE, true);
                            String tag = "◎ DEX";
                            int tw = Math.round(this.textRenderer.getWidth(tag) * 0.65f);
                            int ly = isy + iBgR + 2;
                            context.fill(isx - tw / 2 - 2, ly, isx + tw / 2 + 2, ly + 9, 0xDD04202B);
                            drawRectBorder(context, isx - tw / 2 - 2, ly, tw + 4, 9, 0xFF22D3EE);
                            drawScaledText(context, this.textRenderer, tag, sx - tw / 2.0f, ly + 1.5f, 0.65f, 0xFF22D3EE, true);
                        } else if (mapCfg.highlightLivingDex && ent.livingDexMissing() && zoom >= 0.75f) {
                            drawScaledText(context, this.textRenderer, "+", sx + bgR - 2.0f, sy - bgR - 3.0f, 0.75f, 0xFF22C55E, true);
                            String tag = "✚ LIVING";
                            int tw = Math.round(this.textRenderer.getWidth(tag) * 0.65f);
                            int ly = isy + iBgR + 2;
                            context.fill(isx - tw / 2 - 2, ly, isx + tw / 2 + 2, ly + 9, 0xDD052E16);
                            drawRectBorder(context, isx - tw / 2 - 2, ly, tw + 4, 9, 0xFF22C55E);
                            drawScaledText(context, this.textRenderer, tag, sx - tw / 2.0f, ly + 1.5f, 0.65f, 0xFF22C55E, true);
                        }
                    }
                } else if (ent.kind() == EntityKind.PLAYER) {
                    int nw = Math.round(this.textRenderer.getWidth(ent.name()) * 0.74f);
                    context.fill(isx - nw / 2 - 3, isy + 9, isx + nw / 2 + 3, isy + 18, 0xCC061326);
                    drawRectBorder(context, isx - nw / 2 - 3, isy + 9, nw + 6, 9, 0xAA38BDF8);
                    drawScaledText(context, this.textRenderer, ent.name(), sx - nw / 2.0f, isy + 10.5f, 0.74f, ent.color(), true);
                }
            }
            visEntities.clear();
        }

        // 4b. Cristaux d'Antre de Raid (avec badge Tier T1–T7)
        if (client != null && client.player != null && client.world != null && mapCfg.showRaidCrystals) {
            List<RaidCrystalMarker> raids = MapRaidCrystalTracker.getRaidCrystals(client);
            float pulse = 0.65f + 0.35f * (float) Math.sin((System.currentTimeMillis() % 1400L) / 1400.0 * Math.PI * 2.0);
            for (RaidCrystalMarker rc : raids) {
                float sx = worldToScreenX(rc.x() + 0.5);
                float sy = worldToScreenY(rc.z() + 0.5);
                if (sx < -30 || sx > this.width + 30 || sy < -30 || sy > this.height + 30) continue;

                if (!isOverUi(mouseX, mouseY) && Math.hypot(mouseX - sx, mouseY - sy) <= 11.0) {
                    hoveredRaid = rc;
                }

                int isx = Math.round(sx);
                int isy = Math.round(sy);
                int fillCol = rc.active() ? rc.typeColor() : 0xFF475569;
                int borderCol = rc.active() ? rc.tierColor() : 0xFF94A3B8;

                if (rc.tier() >= 5 && rc.active()) {
                    int glowAlpha = Math.round((70 + 70 * pulse));
                    context.fill(isx - 10, isy - 10, isx + 10, isy + 10, (glowAlpha << 24) | (rc.tierColor() & 0x00FFFFFF));
                }

                context.draw();
                PokeStonksMinimapRenderer.drawCrystalDiamond(context, sx, sy, rc.tier() >= 5 ? 8.0f : 6.8f, fillCol, borderCol);

                String badge = (rc.tier() >= 6 ? "★ " : "") + rc.tierLabel() + (rc.atMaxClears() ? " ✓" : "");
                int bw = Math.round(this.textRenderer.getWidth(badge) * 0.72f);
                context.fill(isx - bw / 2 - 3, isy + 7, isx + bw / 2 + 3, isy + 17, 0xCC061326);
                drawRectBorder(context, isx - bw / 2 - 3, isy + 7, bw + 6, 10, borderCol);
                drawScaledText(context, this.textRenderer, badge, sx - bw / 2.0f, isy + 9.0f, 0.72f, borderCol, true);
            }
        }

        // 5. Waypoints de la dimension courante
        if (mapCfg.showWaypoints) {
            List<Waypoint> wps = WaypointManager.getForCurrentDimension();
            for (Waypoint wp : wps) {
                if (!wp.enabled) continue;
                float wx = worldToScreenX(wp.x + 0.5);
                float wy = worldToScreenY(wp.z + 0.5);
                if (wx < -40 || wx > this.width + 40 || wy < -40 || wy > this.height + 40) continue;

                int iwx = Math.round(wx);
                int iwy = Math.round(wy);
                int wpCol = wp.argbColor();

                if (!isOverUi(mouseX, mouseY) && Math.hypot(mouseX - wx, mouseY - wy) <= 9.0) {
                    hoveredWaypoint = wp;
                }

                // Badge GTS de Waypoint
                context.fill(iwx - 6, iwy - 6, iwx + 6, iwy + 6, 0xE6082852);
                PokeStonksInGameHud.drawRectBorder(context, iwx - 6, iwy - 6, 12, 12, wpCol);
                String sym = wp.getIconEnum().symbol;
                int sw = this.textRenderer.getWidth(sym);
                context.drawText(this.textRenderer, sym, iwx - sw / 2, iwy - 4, wpCol, true);

                // Nom sous le badge
                String lbl = wp.name;
                int lw = Math.round(this.textRenderer.getWidth(lbl) * 0.72f);
                context.fill(iwx - lw / 2 - 3, iwy + 7, iwx + lw / 2 + 3, iwy + 16, 0xCC061326);
                drawScaledText(context, this.textRenderer, lbl, wx - lw / 2.0f, iwy + 8.5f, 0.72f, wpCol, true);
            }
        }

        // 6. Joueur (tête du skin + flèche directionnelle) & Ping cible
        if (client != null && client.player != null) {
            float px = worldToScreenX(client.player.getX());
            float py = worldToScreenY(client.player.getZ());
            Identifier selfSkin = client.player.getSkinTextures().texture();
            PokeStonksMinimapRenderer.drawPlayerHeadMarker(
                    context, selfSkin, px, py, 14, 0xFFFFE74B, true,
                    (float) Math.toRadians(client.player.getYaw() - 180.0f)
            );
        }
        renderTargetPing(context);

        // 7. Barres et contrôles GTS superposés
        HudCanvasBridge bridge = PokeStonksInGameHud.getCanvasBridge();
        Object uiCanvas = bridge.isValid() ? bridge.createCanvas(context) : null;

        renderTopAndFilterBars(context, client, bridge, uiCanvas, mode, mapCfg, mouseX, mouseY);
        renderBottomStatusBar(context, client, bridge, uiCanvas, cursorWorldX, cursorWorldZ);

        // 8. Tiroir droit (Gestionnaire de Waypoints, Wishlist ou Options)
        drawerHits.clear();
        if (drawerMode == DrawerMode.WAYPOINTS) {
            renderWaypointsDrawer(context, bridge, uiCanvas, mouseX, mouseY);
        } else if (drawerMode == DrawerMode.WISHLIST) {
            renderWishlistDrawer(context, client, bridge, uiCanvas, mouseX, mouseY);
        } else if (drawerMode == DrawerMode.OPTIONS) {
            renderOptionsDrawer(context, client, bridge, uiCanvas, mouseX, mouseY);
        }

        // 8b. Barre de recherche flottante (Ctrl+F)
        renderSearchOverlay(context, client, bridge, uiCanvas, mouseX, mouseY);

        // 9. Menu contextuel clic-droit
        if (contextOpen) {
            renderContextMenu(context, bridge, uiCanvas, mouseX, mouseY);
        }

        // 10. Infobulle au survol d'un Waypoint, d'un Cristal de Raid ou d'une entité
        if (!contextOpen && !isOverUi(mouseX, mouseY)) {
            if (hoveredWaypoint != null) {
                renderWaypointTooltip(context, client, hoveredWaypoint, mouseX, mouseY);
            } else if (hoveredRaid != null) {
                renderRaidTooltip(context, client, hoveredRaid, mouseX, mouseY);
            } else if (hoveredEntity != null) {
                renderEntityTooltip(context, client, hoveredEntity, mouseX, mouseY);
            }
        }
    }

    private void renderWorldGrid(DrawContext context, float midX, float midY) {
        double halfW = (this.width / 2.0) / zoom;
        double halfH = (this.height / 2.0) / zoom;

        if (zoom >= 0.45f) {
            int minCx = Math.floorDiv((int) Math.floor(centerX - halfW), 16);
            int maxCx = Math.floorDiv((int) Math.ceil(centerX + halfW), 16);
            int minCz = Math.floorDiv((int) Math.floor(centerZ - halfH), 16);
            int maxCz = Math.floorDiv((int) Math.ceil(centerZ + halfH), 16);
            int col = zoom >= 1.2f ? 0x38FFFFFF : 0x20FFFFFF;

            for (int cx = minCx; cx <= maxCx; cx++) {
                int sx = Math.round(worldToScreenX(cx * 16.0));
                context.fill(sx, 0, sx + 1, this.height, (cx & 31) == 0 ? 0x66FFE74B : col);
            }
            for (int cz = minCz; cz <= maxCz; cz++) {
                int sy = Math.round(worldToScreenY(cz * 16.0));
                context.fill(0, sy, this.width, sy + 1, (cz & 31) == 0 ? 0x66FFE74B : col);
            }
        } else {
            // Lignes de régions 512x512 uniquement quand très dézoomé
            int minRx = Math.floorDiv((int) Math.floor(centerX - halfW), WorldMapStore.REGION_SIZE);
            int maxRx = Math.floorDiv((int) Math.ceil(centerX + halfW), WorldMapStore.REGION_SIZE);
            int minRz = Math.floorDiv((int) Math.floor(centerZ - halfH), WorldMapStore.REGION_SIZE);
            int maxRz = Math.floorDiv((int) Math.ceil(centerZ + halfH), WorldMapStore.REGION_SIZE);
            for (int rx = minRx; rx <= maxRx; rx++) {
                int sx = Math.round(worldToScreenX(rx * (double) WorldMapStore.REGION_SIZE));
                context.fill(sx, 0, sx + 1, this.height, 0x55FFE74B);
            }
            for (int rz = minRz; rz <= maxRz; rz++) {
                int sy = Math.round(worldToScreenY(rz * (double) WorldMapStore.REGION_SIZE));
                context.fill(0, sy, this.width, sy + 1, 0x55FFE74B);
            }
        }
    }

    private void renderTopAndFilterBars(
            DrawContext context,
            MinecraftClient client,
            HudCanvasBridge bridge,
            Object uiCanvas,
            MapViewMode mode,
            GtsConfig.MapSettings mapCfg,
            int mx, int my
    ) {
        toolbarHits.clear();

        int wlCount = PokeStonksWishlistManager.count();
        String wlLbl = wlCount > 0 ? ("♥ " + wlCount) : "♥ Wish";

        // Sélecteur de modes de vue + actions en haut à droite
        List<ToolbarSpec> btns = List.of(
                new ToolbarSpec("mode:SURFACE", "Surface", 44, mode == MapViewMode.SURFACE),
                new ToolbarSpec("mode:NIGHT", "Nuit", 30, mode == MapViewMode.NIGHT),
                new ToolbarSpec("mode:CAVE", "Grottes", 42, mode == MapViewMode.CAVE),
                new ToolbarSpec("mode:BIOME", "Biomes", 40, mode == MapViewMode.BIOME),
                new ToolbarSpec("act:SEARCH", "Rech.", 34, searchOpen),
                new ToolbarSpec("act:CENTER", "⌖ Centrer", 50, followPlayer),
                new ToolbarSpec("act:WAYPOINTS", "⚑ Repères", 52, drawerMode == DrawerMode.WAYPOINTS),
                new ToolbarSpec("act:WISHLIST", wlLbl, 42, drawerMode == DrawerMode.WISHLIST),
                new ToolbarSpec("act:NEW_WP", "+ WP", 32, false),
                new ToolbarSpec("act:OPTIONS", "⚙ Options", 50, drawerMode == DrawerMode.OPTIONS),
                new ToolbarSpec("act:CLOSE", "✕", 18, false)
        );

        int gap = 2;
        int totalW = 8;
        for (ToolbarSpec s : btns) totalW += s.w + gap;
        totalW -= gap;

        // Barre supérieure gauche : Titre & infos
        int infoW = Math.max(106, Math.min(158, this.width - totalW - 16));
        int infoH = 26;
        drawGtsWindowPanel(context, bridge, uiCanvas, 6, 6, infoW, infoH, 7.0f);
        drawGtsPill(context, bridge, uiCanvas, 9, 9, infoW - 6, infoH - 6, 5.0f, COLOR_PILL_DARK, COLOR_GOLD);
        drawScaledText(context, this.textRenderer, truncate(this.textRenderer, "✦ POKÉSTONKS · CARTE", infoW - 18), 14, 12, 0.78f, COLOR_GOLD, true);

        String subInfo = WorldMapStore.getCurrentDimensionDisplayName() + " · " + WorldMapStore.getExploredRegionCount() + " rég.";
        drawScaledText(context, this.textRenderer, truncate(this.textRenderer, subInfo, infoW - 18), 14, 21.5f, 0.66f, COLOR_SUBTEXT, true);

        int barX = Math.max(infoW + 10, this.width - 6 - totalW);
        int barY = 6;
        drawGtsWindowPanel(context, bridge, uiCanvas, barX, barY, totalW, 24, 7.0f);

        int bx = barX + 4;
        for (ToolbarSpec s : btns) {
            boolean hov = mx >= bx && mx < bx + s.w && my >= barY + 4 && my < barY + 20;
            boolean primary = "act:NEW_WP".equals(s.id);
            boolean wishPink = "act:WISHLIST".equals(s.id) && wlCount > 0 && !s.active;
            int bg = s.active ? COLOR_GOLD : (wishPink ? 0xFF3A102B : (primary ? 0xFF1760B8 : (hov ? 0xFF1760B8 : COLOR_PILL_DARK)));
            int border = s.active ? COLOR_GOLD_BOTTOM : (wishPink ? 0xFFF472B6 : (primary ? COLOR_GOLD : (hov ? COLOR_GOLD : COLOR_PILL_BORDER)));
            int fg = s.active ? COLOR_GOLD_TEXT_DARK : (wishPink ? 0xFFF9A8D4 : COLOR_WHITE);

            context.fill(bx, barY + 4, bx + s.w, barY + 20, bg);
            drawRectBorder(context, bx, barY + 4, s.w, 16, border);
            int lw = Math.round(this.textRenderer.getWidth(s.label) * 0.74f);
            drawScaledText(context, this.textRenderer, s.label, bx + (s.w - lw) / 2.0f, barY + 9, 0.74f, fg, !s.active);

            toolbarHits.add(new ButtonHit(s.id, bx, barY + 4, s.w, 16));
            bx += s.w + gap;
        }

        // Filtres rapides + contrôles de zoom en bas à gauche (au-dessus de la barre de statut)
        List<ToolbarSpec> filters = List.of(
                new ToolbarSpec("flt:POKEMON", "Pokémon", 48, mapCfg.showPokemon),
                new ToolbarSpec("flt:RAIDS", "Raids", 36, mapCfg.showRaidCrystals),
                new ToolbarSpec("flt:PLAYERS", "Joueurs", 44, mapCfg.showPlayers),
                new ToolbarSpec("flt:HOSTILE", "Hostiles", 44, mapCfg.showHostileMobs),
                new ToolbarSpec("flt:PASSIVE", "Passifs", 42, mapCfg.showPassiveMobs),
                new ToolbarSpec("flt:WAYPOINTS", "Repères", 46, mapCfg.showWaypoints),
                new ToolbarSpec("flt:GRID", "Grille", 36, mapCfg.showChunkGrid),
                new ToolbarSpec("zoom:OUT", "−", 16, false),
                new ToolbarSpec("zoom:LABEL", Math.round(zoom * 100f) + "%", 34, false),
                new ToolbarSpec("zoom:IN", "+", 16, false)
        );

        int fW = 8;
        for (ToolbarSpec s : filters) fW += s.w + 2;
        fW -= 2;

        int fxStart = 6;
        int fy = this.height - 46;
        drawGtsWindowPanel(context, bridge, uiCanvas, fxStart, fy, fW, 20, 6.0f);

        int fx = fxStart + 4;
        for (ToolbarSpec s : filters) {
            if ("zoom:LABEL".equals(s.id)) {
                int lw = Math.round(this.textRenderer.getWidth(s.label) * 0.75f);
                drawScaledText(context, this.textRenderer, s.label, fx + (s.w - lw) / 2.0f, fy + 7, 0.75f, COLOR_GOLD, true);
                fx += s.w + 2;
                continue;
            }
            boolean hov = mx >= fx && mx < fx + s.w && my >= fy + 3 && my < fy + 17;
            boolean isZoom = s.id.startsWith("zoom:");
            boolean isTier = "flt:RAID_TIER".equals(s.id);
            int tierCol = isTier ? MapRaidCrystalTracker.colorForTier(mapCfg.raidMinTier) : COLOR_GREEN;
            int bg = (isZoom || isTier)
                    ? (hov ? 0xFF1760B8 : COLOR_PILL_DARK)
                    : (s.active ? 0xFF145935 : (hov ? 0xFF8C232E : 0xFF4A1822));
            int border = isZoom
                    ? (hov ? COLOR_GOLD : COLOR_PILL_BORDER)
                    : (isTier ? (s.active ? tierCol : (hov ? COLOR_GOLD : COLOR_PILL_BORDER))
                    : (s.active ? COLOR_GREEN : 0xAAFF6464));
            int fg = isZoom
                    ? COLOR_WHITE
                    : (isTier ? (s.active ? tierCol : COLOR_SUBTEXT)
                    : (s.active ? COLOR_GREEN : COLOR_MUTED));

            context.fill(fx, fy + 3, fx + s.w, fy + 17, bg);
            drawRectBorder(context, fx, fy + 3, s.w, 14, border);
            int lw = Math.round(this.textRenderer.getWidth(s.label) * 0.72f);
            drawScaledText(context, this.textRenderer, s.label, fx + (s.w - lw) / 2.0f, fy + 7, 0.72f, fg, true);

            toolbarHits.add(new ButtonHit(s.id, fx, fy + 3, s.w, 14));
            fx += s.w + 2;
        }
    }

    private record ToolbarSpec(String id, String label, int w, boolean active) {}

    private void renderBottomStatusBar(
            DrawContext context,
            MinecraftClient client,
            HudCanvasBridge bridge,
            Object uiCanvas,
            double cursorWorldX,
            double cursorWorldZ
    ) {
        int barH = 18;
        int barY = this.height - barH - 4;
        drawGtsWindowPanel(context, bridge, uiCanvas, 6, barY, this.width - 12, barH, 6.0f);
        drawGtsPill(context, bridge, uiCanvas, 8, barY + 2, this.width - 16, barH - 4, 4.5f, COLOR_PILL_DARK, COLOR_PILL_BORDER);

        int cwx = (int) Math.floor(cursorWorldX);
        int cwz = (int) Math.floor(cursorWorldZ);
        int cwy = WorldMapStore.getHeightAt(cwx, cwz);
        if (cwy == Short.MIN_VALUE) {
            cwy = (client != null && client.player != null) ? (int) Math.floor(client.player.getY()) : 64;
        }
        String cursorBiome = (client != null && client.world != null)
                ? MapColorSampler.getBiomeDisplayName(client.world, cwx, cwy, cwz)
                : "";

        String leftText = "Curseur : " + cwx + ", " + cwy + ", " + cwz + (cursorBiome.isEmpty() ? "" : " · " + cursorBiome);
        if (client != null && client.player != null) {
            double dist = Math.hypot(cursorWorldX - client.player.getX(), cursorWorldZ - client.player.getZ());
            leftText += " (" + Math.round(dist) + "m)";
        }
        drawScaledText(context, this.textRenderer, leftText, 14, barY + 6, 0.74f, COLOR_WHITE, true);

        if (client != null && client.player != null) {
            String pInfo = "Joueur : " + Math.round(client.player.getX()) + ", " + Math.round(client.player.getY())
                    + ", " + Math.round(client.player.getZ()) + " (" + PokeStonksMinimapRenderer.formatCardinalDirection(client.player.getYaw()) + ")";
            int pw = Math.round(this.textRenderer.getWidth(pInfo) * 0.74f);
            if (pw + 260 < this.width) {
                drawScaledText(context, this.textRenderer, pInfo, (this.width - pw) / 2.0f, barY + 6, 0.74f, COLOR_GOLD, true);
            }
        }

        String rightHint = "Ctrl+F : chercher · Clic droit : menu · Double-clic : +WP";
        int rw = Math.round(this.textRenderer.getWidth(rightHint) * 0.68f);
        drawScaledText(context, this.textRenderer, rightHint, this.width - 14 - rw, barY + 6, 0.68f, COLOR_SUBTEXT, true);
    }

    private void renderWaypointsDrawer(
            DrawContext context,
            HudCanvasBridge bridge,
            Object uiCanvas,
            int mx, int my
    ) {
        int dw = 228;
        int dx = this.width - dw - 6;
        int dy = 36;
        int dh = Math.max(120, this.height - 68);

        drawGtsWindowPanel(context, bridge, uiCanvas, dx, dy, dw, dh, 8.5f);
        drawGtsPill(context, bridge, uiCanvas, dx + 4, dy + 4, dw - 8, 16, 5.0f, COLOR_PILL_DARK, COLOR_GOLD);
        drawScaledText(context, this.textRenderer, "⚑ WAYPOINTS", dx + 9, dy + 8.5f, 0.80f, COLOR_GOLD, true);

        // Bouton [+ Nouveau] et filtre dimension
        String dimLabel = showAllDimWaypoints ? "Toutes dims" : "Dim. actuelle";
        drawDrawerBtn(context, "wp:FILTER_DIM", dx + 4, dy + 23, 108, 15, dimLabel, showAllDimWaypoints, mx, my);
        drawDrawerBtn(context, "wp:ADD_NEW", dx + 116, dy + 23, dw - 120, 15, "+ Nouveau", true, mx, my);

        displayedDrawerWaypoints.clear();
        List<Waypoint> source = showAllDimWaypoints ? WaypointManager.getAll() : WaypointManager.getForCurrentDimension();
        displayedDrawerWaypoints.addAll(source);

        int listY = dy + 42;
        int rowH = 22;
        int maxRows = Math.max(1, (dh - 48) / (rowH + 2));
        waypointScroll = Math.max(0, Math.min(Math.max(0, displayedDrawerWaypoints.size() - maxRows), waypointScroll));

        if (displayedDrawerWaypoints.isEmpty()) {
            drawScaledText(context, this.textRenderer, "Aucun waypoint enregistré.", dx + 10, listY + 6, 0.76f, COLOR_SUBTEXT, true);
            return;
        }

        MinecraftClient client = this.client != null ? this.client : MinecraftClient.getInstance();
        double px = (client != null && client.player != null) ? client.player.getX() : 0.0;
        double pz = (client != null && client.player != null) ? client.player.getZ() : 0.0;

        for (int i = waypointScroll; i < displayedDrawerWaypoints.size() && (i - waypointScroll) < maxRows; i++) {
            Waypoint wp = displayedDrawerWaypoints.get(i);
            int ry = listY + (i - waypointScroll) * (rowH + 2);
            drawGtsPill(context, bridge, uiCanvas, dx + 4, ry, dw - 8, rowH, 4.5f, COLOR_PILL_BG,
                    wp.enabled ? wp.argbColor() : COLOR_PILL_BORDER);

            // Clic nom -> centrer sur waypoint
            drawerHits.add(new ButtonHit("wprow:PAN:" + wp.id, dx + 6, ry + 1, dw - 76, rowH - 2));

            String title = wp.getIconEnum().symbol + " " + wp.name;
            drawScaledText(context, this.textRenderer, truncate(this.textRenderer, title, dw - 82),
                    dx + 9, ry + 3.5f, 0.76f, wp.enabled ? wp.argbColor() : COLOR_MUTED, true);

            String sub = wp.formatCoords() + " · " + Math.round(wp.distanceTo(px, pz)) + "m";
            drawScaledText(context, this.textRenderer, sub, dx + 9, ry + 12.5f, 0.64f, COLOR_SUBTEXT, true);

            // Mini boutons à droite : [Vis] [B] [✎] [✕]
            int bX = dx + dw - 68;
            drawSmallSquareBtn(context, "wprow:VIS:" + wp.id, bX, ry + 4, 14, 14,
                    wp.enabled ? "✓" : "○", wp.enabled ? 0xFF145935 : 0xFF4A1822, wp.enabled ? COLOR_GREEN : COLOR_MUTED, mx, my);
            drawSmallSquareBtn(context, "wprow:BCN:" + wp.id, bX + 16, ry + 4, 14, 14,
                    "⚑", wp.showBeacon ? 0xFF1760B8 : COLOR_PILL_DARK, wp.showBeacon ? COLOR_GOLD : COLOR_MUTED, mx, my);
            drawSmallSquareBtn(context, "wprow:EDIT:" + wp.id, bX + 32, ry + 4, 14, 14,
                    "✎", COLOR_PILL_DARK, COLOR_WHITE, mx, my);
            drawSmallSquareBtn(context, "wprow:DEL:" + wp.id, bX + 48, ry + 4, 14, 14,
                    "✕", 0xFF631820, COLOR_RED_URGENT, mx, my);
        }
    }

    private void renderOptionsDrawer(
            DrawContext context,
            MinecraftClient client,
            HudCanvasBridge bridge,
            Object uiCanvas,
            int mx, int my
    ) {
        GtsConfig cfg = GtsConfig.get();
        cfg.ensureLayoutsInitialized();
        GtsConfig.MapSettings mapCfg = cfg.map;

        int dw = 228;
        int dx = this.width - dw - 6;
        int dy = 36;
        int dh = Math.min(Math.max(180, this.height - 68), 256);

        drawGtsWindowPanel(context, bridge, uiCanvas, dx, dy, dw, dh, 8.5f);
        drawGtsPill(context, bridge, uiCanvas, dx + 4, dy + 4, dw - 8, 16, 5.0f, COLOR_PILL_DARK, COLOR_GOLD);
        drawScaledText(context, this.textRenderer, "⚙ OPTIONS DE LA CARTE", dx + 9, dy + 8.5f, 0.78f, COLOR_GOLD, true);

        int ry = dy + 23;
        ry = drawOptionRow(context, "opt:MINIMAP", dx, ry, dw, "Minimap HUD active", cfg.minimapLayout.enabled ? "ON" : "OFF", cfg.minimapLayout.enabled, mx, my);
        ry = drawOptionRow(context, "opt:SHAPE", dx, ry, dw, "Forme de la Minimap", mapCfg.minimapCircle ? "Ronde" : "Carrée", true, mx, my);
        ry = drawOptionRow(context, "opt:ROTATE", dx, ry, dw, "Orientation Minimap", mapCfg.minimapRotateWithPlayer ? "Joueur" : "Nord fixe", true, mx, my);

        // Zoom Minimap [- 1.5x +]
        context.fill(dx + 6, ry, dx + dw - 6, ry + 14, COLOR_PILL_BG);
        drawRectBorder(context, dx + 6, ry, dw - 12, 14, COLOR_PILL_BORDER);
        drawScaledText(context, this.textRenderer, "Zoom Minimap", dx + 11, ry + 4, 0.72f, COLOR_WHITE, true);
        drawSmallSquareBtn(context, "opt:MZ_OUT", dx + dw - 68, ry + 1, 16, 12, "−", COLOR_PILL_DARK, COLOR_WHITE, mx, my);
        String mzTxt = String.format(Locale.ROOT, "%.1fx", mapCfg.minimapZoom);
        drawScaledText(context, this.textRenderer, mzTxt, dx + dw - 48, ry + 4, 0.72f, COLOR_GOLD, true);
        drawSmallSquareBtn(context, "opt:MZ_IN", dx + dw - 24, ry + 1, 16, 12, "+", COLOR_PILL_DARK, COLOR_WHITE, mx, my);
        ry += 15;

        ry = drawOptionRow(context, "opt:UNCAUGHT", dx, ry, dw, "Pokédex manquant", mapCfg.highlightUncaughtPokedex ? "ON" : "OFF", mapCfg.highlightUncaughtPokedex, mx, my);
        ry = drawOptionRow(context, "opt:LIVING_DEX", dx, ry, dw, "Living Dex (Vert)", mapCfg.highlightLivingDex ? "ON" : "OFF", mapCfg.highlightLivingDex, mx, my);
        ry = drawOptionRow(context, "opt:POKELABELS", dx, ry, dw, "Labels Shiny/Légend.", mapCfg.showSpecialPokemonLabels ? "ON" : "OFF", mapCfg.showSpecialPokemonLabels, mx, my);
        ry = drawOptionRow(context, "opt:RAIDS", dx, ry, dw, "Cristaux de Raid", mapCfg.showRaidCrystals ? "ON" : "OFF", mapCfg.showRaidCrystals, mx, my);
        boolean anyAlert = mapCfg.alertShiny || mapCfg.alertLegendary || mapCfg.alertHunt || mapCfg.alertWishlist;
        ry = drawOptionRow(context, "opt:ALERTS", dx, ry, dw, "Alertes Radar", anyAlert ? "ON" : "OFF", anyAlert, mx, my);
        ry = drawOptionRow(context, "opt:ALERT_SOUND", dx, ry, dw, "Son des alertes", mapCfg.alertSound ? "ON" : "OFF", mapCfg.alertSound, mx, my);
        ry = drawOptionRow(context, "opt:BEACONS", dx, ry, dw, "Balises 3D en jeu", mapCfg.showWaypointBeacons ? "ON" : "OFF", mapCfg.showWaypointBeacons, mx, my);
        ry = drawOptionRow(context, "opt:AUTOCAVE", dx, ry, dw, "Auto-Grottes (Nether)", mapCfg.autoCaveMode ? "ON" : "OFF", mapCfg.autoCaveMode, mx, my);
        ry = drawOptionRow(context, "opt:CONTOURS", dx, ry, dw, "Courbes relief (Y)", mapCfg.showTopographyContours ? "ON" : "OFF", mapCfg.showTopographyContours, mx, my);
        ry = drawOptionRow(context, "opt:AUTODEATH", dx, ry, dw, "Waypoint de mort auto", mapCfg.autoDeathWaypoint ? "ON" : "OFF", mapCfg.autoDeathWaypoint, mx, my);

        ry += 3;
        String clearLbl = confirmClearMap ? "⚠ Cliquer pour confirmer !" : "🗑 Effacer la carte de cette dim.";
        int cBg = confirmClearMap ? 0xFF991B1B : 0xFF631820;
        context.fill(dx + 6, ry, dx + dw - 6, ry + 16, cBg);
        drawRectBorder(context, dx + 6, ry, dw - 12, 16, COLOR_RED_URGENT);
        int cw = Math.round(this.textRenderer.getWidth(clearLbl) * 0.72f);
        drawScaledText(context, this.textRenderer, clearLbl, dx + (dw - cw) / 2.0f, ry + 5, 0.72f, COLOR_WHITE, true);
        drawerHits.add(new ButtonHit("opt:CLEAR_MAP", dx + 6, ry, dw - 12, 16));
    }

    private int drawOptionRow(DrawContext context, String id, int dx, int ry, int dw, String label, String val, boolean active, int mx, int my) {
        context.fill(dx + 6, ry, dx + dw - 6, ry + 14, COLOR_PILL_BG);
        drawRectBorder(context, dx + 6, ry, dw - 12, 14, COLOR_PILL_BORDER);
        drawScaledText(context, this.textRenderer, label, dx + 11, ry + 4, 0.72f, COLOR_WHITE, true);

        int pillW = 54;
        int px = dx + dw - 6 - pillW - 2;
        boolean hov = mx >= px && mx < px + pillW && my >= ry + 1 && my < ry + 13;
        int bg = active ? (hov ? 0xFF1D7A4A : 0xFF145935) : (hov ? 0xFF8C232E : 0xFF631820);
        int border = active ? COLOR_GREEN : COLOR_RED_URGENT;
        context.fill(px, ry + 1, px + pillW, ry + 13, bg);
        drawRectBorder(context, px, ry + 1, pillW, 12, border);
        int vw = Math.round(this.textRenderer.getWidth(val) * 0.70f);
        drawScaledText(context, this.textRenderer, val, px + (pillW - vw) / 2.0f, ry + 4, 0.70f, border, true);

        drawerHits.add(new ButtonHit(id, dx + 6, ry, dw - 12, 14));
        return ry + 15;
    }

    private void drawDrawerBtn(DrawContext context, String id, int x, int y, int w, int h, String label, boolean gold, int mx, int my) {
        boolean hov = mx >= x && mx < x + w && my >= y && my < y + h;
        int bg = gold ? (hov ? 0xFFFFF078 : COLOR_GOLD) : (hov ? 0xFF1760B8 : COLOR_PILL_DARK);
        int border = gold ? COLOR_GOLD_BOTTOM : (hov ? COLOR_GOLD : COLOR_PILL_BORDER);
        int fg = gold ? COLOR_GOLD_TEXT_DARK : COLOR_WHITE;
        context.fill(x, y, x + w, y + h, bg);
        drawRectBorder(context, x, y, w, h, border);
        int lw = Math.round(this.textRenderer.getWidth(label) * 0.74f);
        drawScaledText(context, this.textRenderer, label, x + (w - lw) / 2.0f, y + 4.5f, 0.74f, fg, !gold);
        drawerHits.add(new ButtonHit(id, x, y, w, h));
    }

    private void drawSmallSquareBtn(DrawContext context, String id, int x, int y, int w, int h, String label, int bg, int fg, int mx, int my) {
        boolean hov = mx >= x && mx < x + w && my >= y && my < y + h;
        context.fill(x, y, x + w, y + h, bg);
        drawRectBorder(context, x, y, w, h, hov ? COLOR_WHITE : COLOR_PILL_BORDER);
        int lw = Math.round(this.textRenderer.getWidth(label) * 0.75f);
        drawScaledText(context, this.textRenderer, label, x + (w - lw) / 2.0f, y + 4, 0.75f, fg, true);
        drawerHits.add(new ButtonHit(id, x, y, w, h));
    }

    private void renderWishlistDrawer(
            DrawContext context,
            MinecraftClient client,
            HudCanvasBridge bridge,
            Object uiCanvas,
            int mx, int my
    ) {
        GtsConfig cfg = GtsConfig.get();
        cfg.ensureLayoutsInitialized();
        GtsConfig.MapSettings mapCfg = cfg.map;

        int dw = 228;
        int dx = this.width - dw - 6;
        int dy = 36;
        int dh = Math.max(150, this.height - 68);

        drawGtsWindowPanel(context, bridge, uiCanvas, dx, dy, dw, dh, 8.5f);
        drawGtsPill(context, bridge, uiCanvas, dx + 4, dy + 4, dw - 8, 16, 5.0f, COLOR_PILL_DARK, 0xFFF472B6);
        drawScaledText(context, this.textRenderer, "♥ WISHLIST RADAR", dx + 9, dy + 8.5f, 0.78f, 0xFFF472B6, true);

        int count = PokeStonksWishlistManager.count();
        String cntTxt = count + (count > 1 ? " esp." : " esp.");
        int cw = Math.round(this.textRenderer.getWidth(cntTxt) * 0.72f);
        drawScaledText(context, this.textRenderer, cntTxt, dx + dw - 10 - cw, dy + 8.5f, 0.72f, COLOR_GOLD, true);

        int ry = dy + 23;
        ry = drawOptionRow(context, "wl:TOGGLE_ALERT", dx, ry, dw, "Alertes Wishlist", mapCfg.alertWishlist ? "ON" : "OFF", mapCfg.alertWishlist, mx, my);

        // Champ d'ajout + bouton [+]
        if (wishlistField != null) {
            wishlistField.setVisible(true);
            wishlistField.setX(dx + 6);
            wishlistField.setY(ry + 1);
            wishlistField.setWidth(dw - 42);
            wishlistField.render(context, mx, my, 0.0f);
        }
        drawDrawerBtn(context, "wl:ADD", dx + dw - 33, ry + 1, 27, 15, "+", true, mx, my);
        ry += 18;

        // Autocomplétion (jusqu'à 5 suggestions bilingues FR / EN)
        if (wishlistField != null && !wishlistField.getText().isBlank() && !wishlistSuggestions.isEmpty()) {
            int maxSug = Math.min(5, wishlistSuggestions.size());
            for (int i = 0; i < maxSug; i++) {
                SpeciesEntry sug = wishlistSuggestions.get(i);
                boolean hov = mx >= dx + 6 && mx < dx + dw - 6 && my >= ry && my < ry + 15;
                context.fill(dx + 6, ry, dx + dw - 6, ry + 15, hov ? 0xFF1760B8 : 0xEE071E3E);
                drawRectBorder(context, dx + 6, ry, dw - 12, 15, hov ? 0xFFF472B6 : COLOR_PILL_BORDER);

                ItemStack sugIcon = PokeStonksPlayerTracker.resolveSpeciesIcon(sug.speciesKey());
                if (sugIcon != null && !sugIcon.isEmpty()) {
                    context.getMatrices().push();
                    context.getMatrices().translate(dx + 8, ry + 1.5f, 0.0f);
                    context.getMatrices().scale(0.72f, 0.72f, 1.0f);
                    context.drawItem(sugIcon, 0, 0);
                    context.getMatrices().pop();
                }

                String lbl = truncate(this.textRenderer, sug.frenchName(), dw - 86);
                drawScaledText(context, this.textRenderer, lbl, dx + 23, ry + 4.5f, 0.74f, COLOR_WHITE, true);
                String keyHint = "(" + sug.speciesKey() + ")";
                int kw = Math.round(this.textRenderer.getWidth(keyHint) * 0.62f);
                drawScaledText(context, this.textRenderer, keyHint, dx + dw - 10 - kw, ry + 5.0f, 0.62f, COLOR_SUBTEXT, true);

                drawerHits.add(new ButtonHit("wlsug:" + sug.speciesKey(), dx + 6, ry, dw - 12, 15));
                ry += 16;
            }
            ry += 2;
        }

        // Liste des espèces suivies
        List<WishlistDisplayEntry> entries = PokeStonksWishlistManager.getDisplayEntries();
        int rowH = 20;
        int availH = Math.max(24, (dy + dh - 6) - ry);
        int maxRows = Math.max(1, availH / (rowH + 2));
        wishlistScroll = Math.max(0, Math.min(Math.max(0, entries.size() - maxRows), wishlistScroll));

        if (entries.isEmpty()) {
            drawScaledText(context, this.textRenderer, "Aucun Pokémon dans la wishlist.", dx + 10, ry + 6, 0.74f, COLOR_SUBTEXT, true);
            drawScaledText(context, this.textRenderer, "Tapez un nom ou /pokewishlist add", dx + 10, ry + 16, 0.66f, COLOR_MUTED, true);
            return;
        }

        List<RadarEntity> radarEntities = client != null ? MapEntityRadar.getEntities(client, null) : List.of();
        double px = (client != null && client.player != null) ? client.player.getX() : 0.0;
        double pz = (client != null && client.player != null) ? client.player.getZ() : 0.0;

        for (int i = wishlistScroll; i < entries.size() && (i - wishlistScroll) < maxRows; i++) {
            WishlistDisplayEntry entry = entries.get(i);
            int rowY = ry + (i - wishlistScroll) * (rowH + 2);

            RadarEntity closestLive = findClosestLiveWishlistEntity(radarEntities, entry, px, pz);
            boolean isLive = closestLive != null;

            drawGtsPill(context, bridge, uiCanvas, dx + 5, rowY, dw - 10, rowH, 4.5f, COLOR_PILL_BG,
                    isLive ? 0xFFF472B6 : COLOR_PILL_BORDER);

            if (entry.icon() != null && !entry.icon().isEmpty()) {
                context.getMatrices().push();
                context.getMatrices().translate(dx + 8, rowY + 3.0f, 0.0f);
                context.getMatrices().scale(0.80f, 0.80f, 1.0f);
                context.drawItem(entry.icon(), 0, 0);
                context.getMatrices().pop();
            }

            if (isLive) {
                drawerHits.add(new ButtonHit("wlpan:" + entry.speciesKey(), dx + 6, rowY + 1, dw - 30, rowH - 2));
            }

            int dist = isLive ? (int) Math.round(Math.hypot(closestLive.x() - px, closestLive.z() - pz)) : -1;
            String badgeTxt = isLive ? ("● " + dist + "m") : entry.speciesKey();
            int bw = Math.round(this.textRenderer.getWidth(badgeTxt) * 0.66f);

            int maxNameW = dw - 52 - bw;
            drawScaledText(context, this.textRenderer, truncate(this.textRenderer, entry.displayName(), maxNameW),
                    dx + 25, rowY + 6.5f, 0.76f, isLive ? 0xFFF9A8D4 : COLOR_WHITE, true);
            drawScaledText(context, this.textRenderer, badgeTxt,
                    dx + dw - 24 - bw, rowY + 7.0f, 0.66f, isLive ? 0xFFF472B6 : COLOR_SUBTEXT, true);

            drawSmallSquareBtn(context, "wldel:" + entry.speciesKey(), dx + dw - 21, rowY + 3, 14, 14,
                    "✕", 0xFF631820, COLOR_RED_URGENT, mx, my);
        }
    }

    private static RadarEntity findClosestLiveWishlistEntity(List<RadarEntity> entities, WishlistDisplayEntry entry, double px, double pz) {
        RadarEntity best = null;
        double bestD2 = Double.MAX_VALUE;
        for (RadarEntity ent : entities) {
            if (!ent.wishlisted()) continue;
            if (!PokeStonksWishlistManager.matchesWishlistEntry(ent.name(), entry.speciesKey(), entry.displayName())) {
                continue;
            }
            double d2 = (ent.x() - px) * (ent.x() - px) + (ent.z() - pz) * (ent.z() - pz);
            if (d2 < bestD2) {
                bestD2 = d2;
                best = ent;
            }
        }
        return best;
    }

    private void renderTargetPing(DrawContext context) {
        long now = System.currentTimeMillis();
        if (now >= pingUntilMs) {
            return;
        }
        float px = worldToScreenX(pingWorldX);
        float py = worldToScreenY(pingWorldZ);
        float t = (now % 900L) / 900.0f;
        int outerAlpha = Math.max(40, Math.round(230 * (1.0f - t)));
        int outerCol = (outerAlpha << 24) | (pingColor & 0x00FFFFFF);

        context.draw();
        PokeStonksMinimapRenderer.drawCircleRing(context, px, py, 10.0f + t * 18.0f, 12.0f + t * 18.0f, outerCol, 48);
        PokeStonksMinimapRenderer.drawCircleRing(context, px, py, 8.5f, 10.8f, pingColor, 48);
        context.draw();

        if (pingLabel != null && !pingLabel.isEmpty()) {
            String tag = "⌖ " + pingLabel;
            int tw = Math.round(this.textRenderer.getWidth(tag) * 0.78f);
            int ipx = Math.round(px);
            int ipy = Math.round(py) - 24;
            context.fill(ipx - tw / 2 - 4, ipy - 2, ipx + tw / 2 + 4, ipy + 10, 0xEE082852);
            drawRectBorder(context, ipx - tw / 2 - 4, ipy - 2, tw + 8, 12, pingColor);
            drawScaledText(context, this.textRenderer, tag, px - tw / 2.0f, ipy, 0.78f, pingColor, true);
        }
    }

    private void renderSearchOverlay(
            DrawContext context,
            MinecraftClient client,
            HudCanvasBridge bridge,
            Object uiCanvas,
            int mx, int my
    ) {
        searchHits.clear();
        if (!searchOpen) {
            searchBoxBottomY = 0;
            if (searchField != null) {
                searchField.setVisible(false);
            }
            return;
        }

        long now = System.currentTimeMillis();
        if (now - lastSearchRefreshAt > 250L) {
            rebuildSearchResults();
        }

        int sx = 6;
        int sy = 36;
        int sw = 216;
        int rowH = 21;
        String curQ = searchField != null ? searchField.getText() : "";
        int dropH = searchResults.isEmpty()
                ? (curQ.isBlank() ? 20 : 22)
                : (searchResults.size() * rowH + 4);
        int totalH = 23 + dropH;
        searchBoxBottomY = sy + totalH;

        drawGtsWindowPanel(context, bridge, uiCanvas, sx, sy, sw, totalH, 7.5f);

        if (searchField != null) {
            searchField.setVisible(true);
            searchField.setX(sx + 4);
            searchField.setY(sy + 4);
            searchField.setWidth(sw - 26);
            searchField.render(context, mx, my, 0.0f);
        }

        boolean hovClose = mx >= sx + sw - 20 && mx < sx + sw - 4 && my >= sy + 4 && my < sy + 19;
        context.fill(sx + sw - 20, sy + 4, sx + sw - 4, sy + 19, hovClose ? 0xFF8C232E : 0xFF631820);
        drawRectBorder(context, sx + sw - 20, sy + 4, 16, 15, hovClose ? COLOR_WHITE : COLOR_RED_URGENT);
        drawScaledText(context, this.textRenderer, "✕", sx + sw - 14.5f, sy + 7.5f, 0.78f, COLOR_RED_URGENT, true);
        searchHits.add(new ButtonHit("search:CLOSE", sx + sw - 20, sy + 4, 16, 15));

        int ry = sy + 23;
        if (searchResults.isEmpty()) {
            String msg = curQ.isBlank()
                    ? "Aucun élément spécial détecté."
                    : "Aucun résultat pour \"" + truncate(this.textRenderer, curQ, 95) + "\"";
            drawScaledText(context, this.textRenderer, msg, sx + 8, ry + 5, 0.72f, COLOR_SUBTEXT, true);
            return;
        }

        searchSelectedIdx = Math.max(0, Math.min(searchResults.size() - 1, searchSelectedIdx));
        for (int i = 0; i < searchResults.size(); i++) {
            SearchResult res = searchResults.get(i);
            boolean hov = mx >= sx + 4 && mx < sx + sw - 4 && my >= ry && my < ry + rowH - 1;
            boolean sel = (i == searchSelectedIdx);
            int bg = hov ? 0xFF1760B8 : (sel ? 0xFF0E4585 : COLOR_PILL_DARK);
            int border = (hov || sel) ? res.color() : COLOR_PILL_BORDER;

            context.fill(sx + 4, ry, sx + sw - 4, ry + rowH - 1, bg);
            drawRectBorder(context, sx + 4, ry, sw - 8, rowH - 1, border);

            if (res.icon() != null && !res.icon().isEmpty()) {
                context.getMatrices().push();
                context.getMatrices().translate(sx + 7, ry + 3.0f, 0.0f);
                context.getMatrices().scale(0.82f, 0.82f, 1.0f);
                context.drawItem(res.icon(), 0, 0);
                context.getMatrices().pop();
            } else if (res.skinTexture() != null) {
                PokeStonksMinimapRenderer.drawPlayerHeadMarker(context, res.skinTexture(), sx + 14.0f, ry + 10.0f, 11, res.color(), false, 0.0f);
            } else {
                drawScaledText(context, this.textRenderer, res.symbol(), sx + 10.5f, ry + 6.0f, 0.85f, res.color(), true);
            }

            String distStr = res.distMeters() + "m";
            int dw = Math.round(this.textRenderer.getWidth(distStr) * 0.68f);
            int maxTitleW = sw - 34 - dw - 8;
            drawScaledText(context, this.textRenderer, truncate(this.textRenderer, res.title(), maxTitleW),
                    sx + 25, ry + 2.5f, 0.74f, res.color(), true);
            drawScaledText(context, this.textRenderer, distStr,
                    sx + sw - 8 - dw, ry + 3.0f, 0.68f, COLOR_GOLD, true);

            String sub = res.kindTag() + (res.subtitle().isEmpty() ? "" : " · " + res.subtitle());
            drawScaledText(context, this.textRenderer, truncate(this.textRenderer, sub, sw - 34),
                    sx + 25, ry + 11.5f, 0.62f, COLOR_SUBTEXT, true);

            searchHits.add(new ButtonHit("sres:" + i, sx + 4, ry, sw - 8, rowH - 1));
            ry += rowH;
        }
    }

    private void rebuildSearchResults() {
        lastSearchRefreshAt = System.currentTimeMillis();
        searchResults.clear();

        MinecraftClient client = this.client != null ? this.client : MinecraftClient.getInstance();
        if (client == null || client.player == null || client.world == null) {
            return;
        }

        double px = client.player.getX();
        double pz = client.player.getZ();
        String rawQ = searchField != null ? searchField.getText() : "";
        String qNorm = PokeStonksWishlistManager.normalize(rawQ);
        boolean emptyQuery = qNorm.isEmpty();

        GtsConfig cfg = GtsConfig.get();
        cfg.ensureLayoutsInitialized();
        GtsConfig.MapSettings mapCfg = cfg.map;

        for (RadarEntity ent : MapEntityRadar.getEntities(client, null)) {
            boolean isSpecial = ent.kind() == EntityKind.POKEMON_SHINY_LEGENDARY
                    || ent.kind() == EntityKind.POKEMON_SHINY
                    || ent.kind() == EntityKind.POKEMON_LEGENDARY
                    || ent.wishlisted()
                    || ent.huntTarget();
            if (emptyQuery) {
                if (!isSpecial && ent.kind() != EntityKind.PLAYER) continue;
            } else {
                if (ent.kind() == EntityKind.HOSTILE && !mapCfg.showHostileMobs) continue;
                if (ent.kind() == EntityKind.PASSIVE && !mapCfg.showPassiveMobs) continue;
            }

            String nameNorm = PokeStonksWishlistManager.normalize(ent.name());
            String subNorm = PokeStonksWishlistManager.normalize(ent.subtitle());
            if (!emptyQuery && !nameNorm.contains(qNorm) && !subNorm.contains(qNorm)) {
                continue;
            }

            int prio = switch (ent.kind()) {
                case POKEMON_SHINY_LEGENDARY -> 0;
                case POKEMON_SHINY -> 1;
                case POKEMON_LEGENDARY -> 2;
                case PLAYER -> 5;
                case POKEMON_NORMAL -> ent.wishlisted() ? 3 : (ent.huntTarget() ? 4 : 7);
                case HOSTILE, PASSIVE -> 9;
            };
            String tag = switch (ent.kind()) {
                case PLAYER -> "Joueur";
                case POKEMON_SHINY_LEGENDARY -> "Shiny Lég.";
                case POKEMON_SHINY -> "Shiny";
                case POKEMON_LEGENDARY -> "Légendaire";
                case POKEMON_NORMAL -> ent.wishlisted() ? "Wishlist" : (ent.huntTarget() ? "Chasse" : "Pokémon");
                case HOSTILE -> "Hostile";
                case PASSIVE -> "Passif";
            };
            int dist = (int) Math.round(Math.hypot(ent.x() - px, ent.z() - pz));
            boolean pref = !emptyQuery && nameNorm.startsWith(qNorm);
            searchResults.add(new SearchResult(
                    tag, ent.name(), ent.subtitle(), ent.color(),
                    ent.x(), ent.z(), dist, ent.pokemonIcon(), ent.skinTexture(), "●", prio, pref
            ));
        }

        for (RaidCrystalMarker rc : MapRaidCrystalTracker.getRaidCrystals(client)) {
            if (emptyQuery && (rc.tier() < 5 || !rc.active() || rc.atMaxClears())) {
                continue;
            }
            String title = "Raid " + rc.tierLabel() + (!rc.bossName().isEmpty() ? " · " + rc.bossName() : "");
            String typeTxt = rc.raidTypeName().isEmpty() ? "Aléatoire" : rc.raidTypeName();
            String status = !rc.active() ? "Inactif" : (rc.atMaxClears() ? "Terminé" : "Actif");
            String sub = typeTxt + " · " + status;

            String matchBlob = PokeStonksWishlistManager.normalize(
                    "raid" + rc.tierLabel() + "tier" + rc.tier() + typeTxt + rc.bossName() + status);
            if (!emptyQuery && !matchBlob.contains(qNorm)) {
                continue;
            }

            int dist = (int) Math.round(Math.hypot(rc.x() + 0.5 - px, rc.z() + 0.5 - pz));
            boolean pref = !emptyQuery && (PokeStonksWishlistManager.normalize(rc.bossName()).startsWith(qNorm)
                    || PokeStonksWishlistManager.normalize(rc.tierLabel()).equals(qNorm));
            searchResults.add(new SearchResult(
                    "Raid " + rc.tierLabel(), title, sub, rc.active() ? rc.tierColor() : 0xFF94A3B8,
                    rc.x() + 0.5, rc.z() + 0.5, dist, rc.bossIcon(), null, "◆", rc.tier() >= 5 ? 4 : 6, pref
            ));
        }

        for (Waypoint wp : WaypointManager.getForCurrentDimension()) {
            String wpNorm = PokeStonksWishlistManager.normalize(wp.name);
            if (!emptyQuery && !wpNorm.contains(qNorm) && !"repere".contains(qNorm) && !"waypoint".contains(qNorm)) {
                continue;
            }
            int dist = (int) Math.round(wp.distanceTo(px, pz));
            boolean pref = !emptyQuery && wpNorm.startsWith(qNorm);
            searchResults.add(new SearchResult(
                    "Repère", wp.name, wp.formatCoords(), wp.argbColor(),
                    wp.x + 0.5, wp.z + 0.5, dist, ItemStack.EMPTY, null, wp.getIconEnum().symbol, 6, pref
            ));
        }

        searchResults.sort(Comparator
                .comparing(SearchResult::prefixMatch).reversed()
                .thenComparingInt(SearchResult::sortPriority)
                .thenComparingInt(SearchResult::distMeters));
        if (searchResults.size() > 8) {
            searchResults.subList(8, searchResults.size()).clear();
        }
    }

    private void jumpToSearchResult(SearchResult r) {
        if (r == null) return;
        followPlayer = false;
        centerX = r.worldX();
        centerZ = r.worldZ();
        zoom = Math.max(zoom, 1.5f);
        triggerPing(r.worldX(), r.worldZ(), r.title(), r.color());
        closeSearch();
    }

    private void triggerPing(double wx, double wz, String label, int color) {
        this.pingWorldX = wx;
        this.pingWorldZ = wz;
        this.pingLabel = label;
        this.pingColor = color;
        this.pingUntilMs = System.currentTimeMillis() + 2800L;
    }

    private void openSearch() {
        searchOpen = true;
        searchSelectedIdx = 0;
        if (wishlistField != null) {
            wishlistField.setFocused(false);
        }
        if (searchField != null) {
            searchField.setVisible(true);
            searchField.setFocused(true);
        }
        rebuildSearchResults();
    }

    private void closeSearch() {
        searchOpen = false;
        if (searchField != null) {
            searchField.setFocused(false);
            searchField.setVisible(false);
        }
    }

    private void commitWishlistAdd() {
        if (wishlistField == null) return;
        String text = wishlistField.getText().trim();
        if (text.isEmpty() && wishlistSuggestions.isEmpty()) {
            return;
        }
        String target = !wishlistSuggestions.isEmpty() ? wishlistSuggestions.get(0).speciesKey() : text;
        AddResult res = PokeStonksWishlistManager.add(target);
        if (this.client != null && this.client.player != null) {
            if (res.added()) {
                this.client.player.sendMessage(Text.literal("§d[PokéStonks Wishlist] §a+ " + res.displayName() + " ajouté au radar !"), false);
            } else if (!res.displayName().isEmpty()) {
                this.client.player.sendMessage(Text.literal("§d[PokéStonks Wishlist] §e" + res.displayName() + " est déjà suivi."), false);
            }
        }
        wishlistField.setText("");
        wishlistSuggestions = List.of();
    }

    private void renderContextMenu(DrawContext context, HudCanvasBridge bridge, Object uiCanvas, int mx, int my) {
        String wlCtxLabel = contextPokemonWishlisted
                ? "♥ Retirer " + truncate(this.textRenderer, contextPokemonName, 74)
                : "♥ Wishlist " + truncate(this.textRenderer, contextPokemonName, 78);
        String[] items = (contextPokemonName != null)
                ? new String[]{
                "+ Créer un Waypoint ici",
                "📋 Copier coordonnées",
                "💬 Partager dans le chat",
                "⚡ Téléporter (/tp)",
                "⌖ Centrer sur moi",
                wlCtxLabel
        }
                : new String[]{
                "+ Créer un Waypoint ici",
                "📋 Copier coordonnées",
                "💬 Partager dans le chat",
                "⚡ Téléporter (/tp)",
                "⌖ Centrer sur moi"
        };
        int totalH = items.length * CTX_ITEM_H + 8;
        drawGtsWindowPanel(context, bridge, uiCanvas, contextMenuX, contextMenuY, CTX_W, totalH, 6.0f);

        for (int i = 0; i < items.length; i++) {
            int iy = contextMenuY + 4 + i * CTX_ITEM_H;
            boolean hov = mx >= contextMenuX + 4 && mx < contextMenuX + CTX_W - 4 && my >= iy && my < iy + CTX_ITEM_H;
            if (hov) {
                context.fill(contextMenuX + 4, iy, contextMenuX + CTX_W - 4, iy + CTX_ITEM_H, 0xFF1760B8);
            }
            int col = (i == 5) ? 0xFFF472B6 : (hov ? COLOR_GOLD : COLOR_WHITE);
            drawScaledText(context, this.textRenderer, items[i], contextMenuX + 8, iy + 4.5f, 0.74f, col, true);
        }
    }

    private void renderEntityTooltip(DrawContext context, MinecraftClient client, RadarEntity ent, int mx, int my) {
        String distStr = "";
        if (client != null && client.player != null) {
            distStr = " (" + Math.round(Math.hypot(ent.x() - client.player.getX(), ent.z() - client.player.getZ())) + "m)";
        }
        String line1 = ent.name();
        String line2 = ent.subtitle() + distStr;
        String line3 = "Pos : " + Math.round(ent.x()) + ", " + Math.round(ent.y()) + ", " + Math.round(ent.z());

        int bw = Math.max(Math.max(this.textRenderer.getWidth(line1), this.textRenderer.getWidth(line2)), this.textRenderer.getWidth(line3));
        bw = Math.round(bw * 0.80f) + 14;
        int bh = 36;
        int bx = Math.min(this.width - bw - 6, mx + 10);
        int by = Math.min(this.height - bh - 26, my + 10);

        context.fill(bx, by, bx + bw, by + bh, 0xEE082852);
        drawRectBorder(context, bx, by, bw, bh, ent.color());
        drawScaledText(context, this.textRenderer, line1, bx + 6, by + 5, 0.80f, ent.color(), true);
        drawScaledText(context, this.textRenderer, line2, bx + 6, by + 15, 0.72f, COLOR_WHITE, true);
        drawScaledText(context, this.textRenderer, line3, bx + 6, by + 24, 0.68f, COLOR_SUBTEXT, true);
    }

    private void renderWaypointTooltip(DrawContext context, MinecraftClient client, Waypoint wp, int mx, int my) {
        String distStr = (client != null && client.player != null)
                ? " (" + Math.round(wp.distanceTo(client.player.getX(), client.player.getZ())) + "m)"
                : "";
        String line1 = wp.getIconEnum().symbol + " " + wp.name + distStr;
        String line2 = "Coords : " + wp.formatCoords();
        String line3 = "Double-clic : éditer · Clic droit : actions";

        int bw = Math.max(Math.max(this.textRenderer.getWidth(line1), this.textRenderer.getWidth(line2)), this.textRenderer.getWidth(line3));
        bw = Math.round(bw * 0.78f) + 14;
        int bh = 36;
        int bx = Math.min(this.width - bw - 6, mx + 10);
        int by = Math.min(this.height - bh - 26, my + 10);

        context.fill(bx, by, bx + bw, by + bh, 0xEE082852);
        drawRectBorder(context, bx, by, bw, bh, wp.argbColor());
        drawScaledText(context, this.textRenderer, line1, bx + 6, by + 5, 0.78f, wp.argbColor(), true);
        drawScaledText(context, this.textRenderer, line2, bx + 6, by + 15, 0.72f, COLOR_WHITE, true);
        drawScaledText(context, this.textRenderer, line3, bx + 6, by + 24, 0.66f, COLOR_SUBTEXT, true);
    }

    private void renderRaidTooltip(DrawContext context, MinecraftClient client, RaidCrystalMarker rc, int mx, int my) {
        String distStr = (client != null && client.player != null)
                ? " (" + Math.round(Math.hypot(rc.x() + 0.5 - client.player.getX(), rc.z() + 0.5 - client.player.getZ())) + "m)"
                : "";
        String line1 = "◆ Cristal de Raid · Tier " + rc.tier() + " (" + rc.stars() + ")";
        String typeTxt = rc.raidTypeName().isEmpty() ? "Aléatoire" : rc.raidTypeName();
        String line2 = "Type : " + typeTxt + (!rc.bossName().isEmpty() ? " · Boss : " + rc.bossName() : "");

        String status;
        if (!rc.active()) {
            status = "Inactif";
        } else if (rc.atMaxClears()) {
            status = "Terminé (max)";
        } else if (rc.playerCount() > 0) {
            status = "En cours (" + rc.playerCount() + " j.)";
        } else {
            status = "Actif · Disponible";
        }
        String line3 = status + distStr + (rc.inLoadedChunk() ? "" : " [cache]");
        String line4 = "Pos : " + rc.x() + ", " + rc.y() + ", " + rc.z();

        int maxW = Math.max(
                Math.max(this.textRenderer.getWidth(line1), this.textRenderer.getWidth(line2)),
                Math.max(this.textRenderer.getWidth(line3), this.textRenderer.getWidth(line4))
        );
        boolean hasBossIcon = rc.bossIcon() != null && !rc.bossIcon().isEmpty();
        int bw = Math.round(maxW * 0.78f) + (hasBossIcon ? 32 : 14);
        int bh = 46;
        int bx = Math.min(this.width - bw - 6, mx + 10);
        int by = Math.min(this.height - bh - 26, my + 10);

        context.fill(bx, by, bx + bw, by + bh, 0xEE082852);
        drawRectBorder(context, bx, by, bw, bh, rc.tierColor());
        drawScaledText(context, this.textRenderer, line1, bx + 6, by + 5, 0.78f, rc.tierColor(), true);
        drawScaledText(context, this.textRenderer, line2, bx + 6, by + 15, 0.72f, COLOR_WHITE, true);
        drawScaledText(context, this.textRenderer, line3, bx + 6, by + 24, 0.70f, rc.active() ? COLOR_GREEN : COLOR_MUTED, true);
        drawScaledText(context, this.textRenderer, line4, bx + 6, by + 33, 0.68f, COLOR_SUBTEXT, true);

        if (hasBossIcon) {
            context.draw();
            context.drawItem(rc.bossIcon(), bx + bw - 22, by + 15);
            context.draw();
        }
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        int mx = (int) mouseX;
        int my = (int) mouseY;

        // 1. Menu contextuel ouvert
        if (contextOpen) {
            int itemCount = (contextPokemonName != null) ? 6 : 5;
            int totalH = itemCount * CTX_ITEM_H + 8;
            if (mx >= contextMenuX && mx < contextMenuX + CTX_W && my >= contextMenuY && my < contextMenuY + totalH) {
                if (button == 0) {
                    int idx = (my - contextMenuY - 4) / CTX_ITEM_H;
                    handleContextMenuAction(idx);
                }
                contextOpen = false;
                return true;
            }
            contextOpen = false;
        }

        // 1b. Barre de recherche ouverte
        if (searchOpen) {
            if (searchField != null && searchField.mouseClicked(mouseX, mouseY, button)) {
                searchField.setFocused(true);
                if (wishlistField != null) wishlistField.setFocused(false);
                return true;
            }
            if (button == 0) {
                for (ButtonHit hit : searchHits) {
                    if (hit.contains(mx, my)) {
                        if ("search:CLOSE".equals(hit.id())) {
                            closeSearch();
                        } else if (hit.id().startsWith("sres:")) {
                            int idx = Integer.parseInt(hit.id().substring(5));
                            if (idx >= 0 && idx < searchResults.size()) {
                                jumpToSearchResult(searchResults.get(idx));
                            }
                        }
                        return true;
                    }
                }
            }
            if (mx >= 6 && mx <= 222 && my >= 36 && my <= searchBoxBottomY) {
                return true;
            }
        }

        // 1c. Champ Wishlist dans le tiroir droit
        if (drawerMode == DrawerMode.WISHLIST && wishlistField != null
                && wishlistField.mouseClicked(mouseX, mouseY, button)) {
            wishlistField.setFocused(true);
            if (searchField != null) searchField.setFocused(false);
            return true;
        }

        // 2. Boutons toolbar / filtres / tiroir droit
        if (button == 0) {
            for (ButtonHit hit : toolbarHits) {
                if (hit.contains(mx, my)) {
                    handleToolbarAction(hit.id());
                    return true;
                }
            }
            for (ButtonHit hit : drawerHits) {
                if (hit.contains(mx, my)) {
                    handleDrawerAction(hit.id());
                    return true;
                }
            }
        }

        if (isOverUi(mx, my)) {
            return true;
        }

        if (searchField != null) searchField.setFocused(false);
        if (wishlistField != null) wishlistField.setFocused(false);

        // 3. Clic droit -> menu contextuel
        if (button == 1) {
            int wx = (int) Math.floor(screenToWorldX(mouseX));
            int wz = (int) Math.floor(screenToWorldZ(mouseY));
            int wy = WorldMapStore.getHeightAt(wx, wz);
            if (wy == Short.MIN_VALUE) {
                wy = (this.client != null && this.client.player != null) ? (int) Math.floor(this.client.player.getY()) : 64;
            }
            RadarEntity hoveredPoke = findHoveredPokemon(mx, my);
            contextPokemonName = hoveredPoke != null ? hoveredPoke.name() : null;
            contextPokemonWishlisted = hoveredPoke != null && hoveredPoke.wishlisted();
            int itemCount = (contextPokemonName != null) ? 6 : 5;

            contextWorldX = wx;
            contextWorldY = wy;
            contextWorldZ = wz;
            contextMenuX = Math.min(this.width - CTX_W - 6, mx);
            contextMenuY = Math.min(this.height - (itemCount * CTX_ITEM_H + 12) - 24, my);
            contextOpen = true;
            return true;
        }

        // 4. Clic gauche : double-clic (éditer WP survolé ou créer nouveau) ou début de pan
        if (button == 0) {
            long now = System.currentTimeMillis();
            boolean isDoubleClick = (lastClickBtn == 0 && (now - lastClickMs) < 320L);
            lastClickMs = now;
            lastClickBtn = button;

            if (isDoubleClick) {
                Waypoint hoveredWp = findHoveredWaypoint(mx, my);
                if (hoveredWp != null && this.client != null) {
                    this.client.setScreen(new PokeStonksWaypointScreen(this, hoveredWp, hoveredWp.x, hoveredWp.y, hoveredWp.z));
                    return true;
                }
                int wx = (int) Math.floor(screenToWorldX(mouseX));
                int wz = (int) Math.floor(screenToWorldZ(mouseY));
                int wy = WorldMapStore.getHeightAt(wx, wz);
                if (wy == Short.MIN_VALUE) {
                    wy = (this.client != null && this.client.player != null) ? (int) Math.floor(this.client.player.getY()) : 64;
                }
                if (this.client != null) {
                    this.client.setScreen(new PokeStonksWaypointScreen(this, wx, wy, wz));
                }
                return true;
            }

            dragging = true;
            dragMoved = false;
            lastMouseX = mouseX;
            lastMouseY = mouseY;
            return true;
        }

        return super.mouseClicked(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseDragged(double mouseX, double mouseY, int button, double deltaX, double deltaY) {
        if (button == 0 && dragging) {
            double dx = mouseX - lastMouseX;
            double dy = mouseY - lastMouseY;
            lastMouseX = mouseX;
            lastMouseY = mouseY;
            if (Math.abs(dx) > 0.5 || Math.abs(dy) > 0.5) {
                dragMoved = true;
                followPlayer = false;
            }
            centerX -= dx / zoom;
            centerZ -= dy / zoom;
            return true;
        }
        return super.mouseDragged(mouseX, mouseY, button, deltaX, deltaY);
    }

    @Override
    public boolean mouseReleased(double mouseX, double mouseY, int button) {
        if (button == 0 && dragging) {
            dragging = false;
            return true;
        }
        return super.mouseReleased(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double horizontalAmount, double verticalAmount) {
        if (verticalAmount == 0) return false;

        int mx = (int) mouseX;
        int my = (int) mouseY;
        if (searchOpen && mx >= 6 && mx <= 222 && my >= 36 && my <= searchBoxBottomY) {
            if (!searchResults.isEmpty()) {
                int delta = verticalAmount < 0 ? 1 : -1;
                searchSelectedIdx = Math.max(0, Math.min(searchResults.size() - 1, searchSelectedIdx + delta));
            }
            return true;
        }
        if (drawerMode == DrawerMode.WAYPOINTS && mx >= this.width - 234 && my >= 36 && my <= this.height - 30) {
            waypointScroll = Math.max(0, waypointScroll + (verticalAmount < 0 ? 1 : -1));
            return true;
        }
        if (drawerMode == DrawerMode.WISHLIST && mx >= this.width - 234 && my >= 36 && my <= this.height - 30) {
            wishlistScroll = Math.max(0, wishlistScroll + (verticalAmount < 0 ? 1 : -1));
            return true;
        }

        // Zoom fluide centré exactement sous le curseur
        double worldBeforeX = screenToWorldX(mouseX);
        double worldBeforeZ = screenToWorldZ(mouseY);

        float factor = verticalAmount > 0 ? 1.25f : 0.80f;
        zoom = GtsConfig.clamp(zoom * factor, 0.125f, 8.0f);

        if (!followPlayer) {
            double worldAfterX = screenToWorldX(mouseX);
            double worldAfterZ = screenToWorldZ(mouseY);
            centerX += (worldBeforeX - worldAfterX);
            centerZ += (worldBeforeZ - worldAfterZ);
        }
        return true;
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (keyCode == GLFW.GLFW_KEY_F && (modifiers & GLFW.GLFW_MOD_CONTROL) != 0) {
            openSearch();
            return true;
        }
        if (searchOpen && searchField != null && searchField.isFocused()) {
            if (keyCode == GLFW.GLFW_KEY_ESCAPE) {
                closeSearch();
                return true;
            }
            if (keyCode == GLFW.GLFW_KEY_ENTER || keyCode == GLFW.GLFW_KEY_KP_ENTER) {
                if (!searchResults.isEmpty()) {
                    int idx = Math.max(0, Math.min(searchSelectedIdx, searchResults.size() - 1));
                    jumpToSearchResult(searchResults.get(idx));
                }
                return true;
            }
            if (keyCode == GLFW.GLFW_KEY_UP && !searchResults.isEmpty()) {
                searchSelectedIdx = Math.max(0, searchSelectedIdx - 1);
                return true;
            }
            if (keyCode == GLFW.GLFW_KEY_DOWN && !searchResults.isEmpty()) {
                searchSelectedIdx = Math.min(searchResults.size() - 1, searchSelectedIdx + 1);
                return true;
            }
            searchField.keyPressed(keyCode, scanCode, modifiers);
            return true;
        }
        if (drawerMode == DrawerMode.WISHLIST && wishlistField != null && wishlistField.isFocused()) {
            if (keyCode == GLFW.GLFW_KEY_ESCAPE) {
                wishlistField.setFocused(false);
                return true;
            }
            if (keyCode == GLFW.GLFW_KEY_ENTER || keyCode == GLFW.GLFW_KEY_KP_ENTER) {
                commitWishlistAdd();
                return true;
            }
            wishlistField.keyPressed(keyCode, scanCode, modifiers);
            return true;
        }

        if (keyCode == GLFW.GLFW_KEY_ESCAPE) {
            if (contextOpen) {
                contextOpen = false;
                return true;
            }
            if (searchOpen) {
                closeSearch();
                return true;
            }
            if (drawerMode != DrawerMode.NONE) {
                drawerMode = DrawerMode.NONE;
                confirmClearMap = false;
                if (wishlistField != null) wishlistField.setFocused(false);
                return true;
            }
            close();
            return true;
        }
        if (keyCode == GLFW.GLFW_KEY_J || PokeStonksInGameHud.isOpenWorldMapKey(keyCode, scanCode)) {
            close();
            return true;
        }
        if (keyCode == GLFW.GLFW_KEY_C) {
            centerOnPlayer();
            return true;
        }
        if (keyCode == GLFW.GLFW_KEY_EQUAL || keyCode == GLFW.GLFW_KEY_KP_ADD) {
            zoom = GtsConfig.clamp(zoom * 1.25f, 0.125f, 8.0f);
            return true;
        }
        if (keyCode == GLFW.GLFW_KEY_MINUS || keyCode == GLFW.GLFW_KEY_KP_SUBTRACT) {
            zoom = GtsConfig.clamp(zoom * 0.80f, 0.125f, 8.0f);
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    @Override
    public boolean charTyped(char chr, int modifiers) {
        if (searchOpen && searchField != null && searchField.isFocused()) {
            return searchField.charTyped(chr, modifiers);
        }
        if (drawerMode == DrawerMode.WISHLIST && wishlistField != null && wishlistField.isFocused()) {
            return wishlistField.charTyped(chr, modifiers);
        }
        return super.charTyped(chr, modifiers);
    }

    private void handleToolbarAction(String id) {
        GtsConfig cfg = GtsConfig.get();
        cfg.ensureLayoutsInitialized();
        GtsConfig.MapSettings mapCfg = cfg.map;

        if (id.startsWith("mode:")) {
            mapCfg.mapViewMode = id.substring(5);
            GtsConfig.save();
            return;
        }
        switch (id) {
            case "act:SEARCH" -> {
                if (searchOpen) {
                    closeSearch();
                } else {
                    openSearch();
                }
            }
            case "act:CENTER" -> centerOnPlayer();
            case "act:WAYPOINTS" -> {
                drawerMode = (drawerMode == DrawerMode.WAYPOINTS) ? DrawerMode.NONE : DrawerMode.WAYPOINTS;
                confirmClearMap = false;
                if (wishlistField != null) wishlistField.setFocused(false);
            }
            case "act:WISHLIST" -> {
                drawerMode = (drawerMode == DrawerMode.WISHLIST) ? DrawerMode.NONE : DrawerMode.WISHLIST;
                confirmClearMap = false;
                if (wishlistField != null) {
                    boolean open = drawerMode == DrawerMode.WISHLIST;
                    wishlistField.setVisible(open);
                    wishlistField.setFocused(open);
                    if (open && searchField != null) {
                        searchField.setFocused(false);
                    }
                }
            }
            case "act:NEW_WP" -> {
                if (this.client != null && this.client.player != null) {
                    this.client.setScreen(new PokeStonksWaypointScreen(
                            this,
                            (int) Math.floor(this.client.player.getX()),
                            (int) Math.floor(this.client.player.getY()),
                            (int) Math.floor(this.client.player.getZ())
                    ));
                }
            }
            case "act:OPTIONS" -> {
                drawerMode = (drawerMode == DrawerMode.OPTIONS) ? DrawerMode.NONE : DrawerMode.OPTIONS;
                confirmClearMap = false;
                if (wishlistField != null) wishlistField.setFocused(false);
            }
            case "act:CLOSE" -> close();
            case "flt:POKEMON" -> { mapCfg.showPokemon = !mapCfg.showPokemon; GtsConfig.save(); }
            case "flt:RAIDS" -> { mapCfg.showRaidCrystals = !mapCfg.showRaidCrystals; GtsConfig.save(); }
            case "flt:PLAYERS" -> { mapCfg.showPlayers = !mapCfg.showPlayers; GtsConfig.save(); }
            case "flt:HOSTILE" -> { mapCfg.showHostileMobs = !mapCfg.showHostileMobs; GtsConfig.save(); }
            case "flt:PASSIVE" -> { mapCfg.showPassiveMobs = !mapCfg.showPassiveMobs; GtsConfig.save(); }
            case "flt:WAYPOINTS" -> { mapCfg.showWaypoints = !mapCfg.showWaypoints; GtsConfig.save(); }
            case "flt:GRID" -> { mapCfg.showChunkGrid = !mapCfg.showChunkGrid; GtsConfig.save(); }
            case "zoom:IN" -> zoom = GtsConfig.clamp(zoom * 1.25f, 0.125f, 8.0f);
            case "zoom:OUT" -> zoom = GtsConfig.clamp(zoom * 0.80f, 0.125f, 8.0f);
        }
    }

    private void handleDrawerAction(String id) {
        GtsConfig cfg = GtsConfig.get();
        cfg.ensureLayoutsInitialized();
        GtsConfig.MapSettings mapCfg = cfg.map;

        if ("wl:TOGGLE_ALERT".equals(id)) {
            mapCfg.alertWishlist = !mapCfg.alertWishlist;
            GtsConfig.save();
            return;
        }
        if ("wl:ADD".equals(id)) {
            commitWishlistAdd();
            return;
        }
        if (id.startsWith("wlsug:")) {
            String key = id.substring(6);
            AddResult res = PokeStonksWishlistManager.add(key);
            if (this.client != null && this.client.player != null && res.added()) {
                this.client.player.sendMessage(Text.literal("§d[PokéStonks Wishlist] §a+ " + res.displayName() + " ajouté au radar !"), false);
            }
            if (wishlistField != null) {
                wishlistField.setText("");
            }
            wishlistSuggestions = List.of();
            return;
        }
        if (id.startsWith("wldel:")) {
            PokeStonksWishlistManager.remove(id.substring(6));
            return;
        }
        if (id.startsWith("wlpan:")) {
            String key = id.substring(6);
            MinecraftClient client = this.client != null ? this.client : MinecraftClient.getInstance();
            if (client != null && client.player != null) {
                WishlistDisplayEntry targetEntry = new WishlistDisplayEntry(key, PokeStonksPlayerTracker.resolveSpeciesName(key), ItemStack.EMPTY);
                RadarEntity live = findClosestLiveWishlistEntity(
                        MapEntityRadar.getEntities(client, null), targetEntry,
                        client.player.getX(), client.player.getZ());
                if (live != null) {
                    followPlayer = false;
                    centerX = live.x();
                    centerZ = live.z();
                    zoom = Math.max(zoom, 1.5f);
                    triggerPing(live.x(), live.z(), live.name(), 0xFFF472B6);
                }
            }
            return;
        }

        if ("wp:FILTER_DIM".equals(id)) {
            showAllDimWaypoints = !showAllDimWaypoints;
            waypointScroll = 0;
            return;
        }
        if ("wp:ADD_NEW".equals(id) && this.client != null && this.client.player != null) {
            this.client.setScreen(new PokeStonksWaypointScreen(
                    this,
                    (int) Math.floor(this.client.player.getX()),
                    (int) Math.floor(this.client.player.getY()),
                    (int) Math.floor(this.client.player.getZ())
            ));
            return;
        }
        if (id.startsWith("wprow:")) {
            String[] parts = id.split(":", 3);
            if (parts.length == 3) {
                String action = parts[1];
                String wpId = parts[2];
                Waypoint target = findWaypointById(wpId);
                if (target == null) return;
                switch (action) {
                    case "PAN" -> {
                        followPlayer = false;
                        centerX = target.x + 0.5;
                        centerZ = target.z + 0.5;
                    }
                    case "VIS" -> {
                        target.enabled = !target.enabled;
                        WaypointManager.update(target);
                    }
                    case "BCN" -> {
                        target.showBeacon = !target.showBeacon;
                        WaypointManager.update(target);
                    }
                    case "EDIT" -> {
                        if (this.client != null) {
                            this.client.setScreen(new PokeStonksWaypointScreen(this, target, target.x, target.y, target.z));
                        }
                    }
                    case "DEL" -> WaypointManager.remove(target.id);
                }
            }
            return;
        }

        switch (id) {
            case "opt:MINIMAP" -> { cfg.minimapLayout.enabled = !cfg.minimapLayout.enabled; GtsConfig.save(); }
            case "opt:SHAPE" -> { mapCfg.minimapCircle = !mapCfg.minimapCircle; GtsConfig.save(); }
            case "opt:ROTATE" -> { mapCfg.minimapRotateWithPlayer = !mapCfg.minimapRotateWithPlayer; GtsConfig.save(); }
            case "opt:MZ_OUT" -> {
                mapCfg.minimapZoom = GtsConfig.clamp(Math.round((mapCfg.minimapZoom - 0.25f) * 4f) / 4f, 0.5f, 4.0f);
                GtsConfig.save();
            }
            case "opt:MZ_IN" -> {
                mapCfg.minimapZoom = GtsConfig.clamp(Math.round((mapCfg.minimapZoom + 0.25f) * 4f) / 4f, 0.5f, 4.0f);
                GtsConfig.save();
            }
            case "opt:BEACONS" -> { mapCfg.showWaypointBeacons = !mapCfg.showWaypointBeacons; GtsConfig.save(); }
            case "opt:UNCAUGHT" -> { mapCfg.highlightUncaughtPokedex = !mapCfg.highlightUncaughtPokedex; GtsConfig.save(); }
            case "opt:LIVING_DEX" -> { mapCfg.highlightLivingDex = !mapCfg.highlightLivingDex; GtsConfig.save(); }
            case "opt:POKELABELS" -> { mapCfg.showSpecialPokemonLabels = !mapCfg.showSpecialPokemonLabels; GtsConfig.save(); }
            case "opt:RAIDS" -> { mapCfg.showRaidCrystals = !mapCfg.showRaidCrystals; GtsConfig.save(); }
            case "opt:ALERTS" -> {
                boolean enable = !(mapCfg.alertShiny || mapCfg.alertLegendary || mapCfg.alertHunt || mapCfg.alertWishlist);
                mapCfg.alertShiny = enable;
                mapCfg.alertLegendary = enable;
                mapCfg.alertHunt = enable;
                mapCfg.alertWishlist = enable;
                GtsConfig.save();
            }
            case "opt:ALERT_SOUND" -> { mapCfg.alertSound = !mapCfg.alertSound; GtsConfig.save(); }
            case "opt:AUTOCAVE" -> { mapCfg.autoCaveMode = !mapCfg.autoCaveMode; GtsConfig.save(); }
            case "opt:CONTOURS" -> { mapCfg.showTopographyContours = !mapCfg.showTopographyContours; GtsConfig.save(); }
            case "opt:AUTODEATH" -> { mapCfg.autoDeathWaypoint = !mapCfg.autoDeathWaypoint; GtsConfig.save(); }
            case "opt:CLEAR_MAP" -> {
                if (!confirmClearMap) {
                    confirmClearMap = true;
                } else {
                    confirmClearMap = false;
                    WorldMapStore.clearCurrentDimensionMap(this.client);
                }
            }
        }
    }

    private void handleContextMenuAction(int idx) {
        MinecraftClient client = this.client != null ? this.client : MinecraftClient.getInstance();
        switch (idx) {
            case 0 -> {
                if (client != null) {
                    client.setScreen(new PokeStonksWaypointScreen(this, contextWorldX, contextWorldY, contextWorldZ));
                }
            }
            case 1 -> {
                String coords = contextWorldX + " " + contextWorldY + " " + contextWorldZ;
                if (client != null && client.keyboard != null) {
                    client.keyboard.setClipboard(coords);
                }
                if (client != null && client.player != null) {
                    client.player.sendMessage(Text.literal("§6[PokéStonks] §aCoordonnées copiées : §f" + coords), false);
                }
            }
            case 2 -> {
                if (client != null && client.player != null && client.player.networkHandler != null) {
                    String msg = "[PokéStonks] Repère en " + contextWorldX + ", " + contextWorldY + ", " + contextWorldZ
                            + " (" + WorldMapStore.getCurrentDimensionDisplayName() + ")";
                    client.player.networkHandler.sendChatMessage(msg);
                }
            }
            case 3 -> {
                if (client != null && client.player != null && client.player.networkHandler != null) {
                    client.player.networkHandler.sendChatCommand("tp " + contextWorldX + " " + contextWorldY + " " + contextWorldZ);
                }
            }
            case 4 -> centerOnPlayer();
            case 5 -> {
                if (contextPokemonName != null && !contextPokemonName.isBlank()) {
                    if (contextPokemonWishlisted) {
                        PokeStonksWishlistManager.remove(contextPokemonName);
                        if (client != null && client.player != null) {
                            client.player.sendMessage(Text.literal("§d[PokéStonks Wishlist] §eRetiré : §f" + contextPokemonName), false);
                        }
                    } else {
                        AddResult res = PokeStonksWishlistManager.add(contextPokemonName);
                        if (client != null && client.player != null && res.added()) {
                            client.player.sendMessage(Text.literal("§d[PokéStonks Wishlist] §a+ " + res.displayName() + " ajouté au radar !"), false);
                        }
                    }
                }
            }
        }
    }

    private RadarEntity findHoveredPokemon(int mx, int my) {
        MinecraftClient client = this.client != null ? this.client : MinecraftClient.getInstance();
        if (client == null || client.world == null || client.player == null) {
            return null;
        }
        GtsConfig cfg = GtsConfig.get();
        cfg.ensureLayoutsInitialized();
        RadarEntity best = null;
        double bestDist = 16.0;
        for (RadarEntity ent : MapEntityRadar.getEntities(client, cfg.map)) {
            boolean isPoke = ent.kind() == EntityKind.POKEMON_NORMAL
                    || ent.kind() == EntityKind.POKEMON_SHINY
                    || ent.kind() == EntityKind.POKEMON_LEGENDARY
                    || ent.kind() == EntityKind.POKEMON_SHINY_LEGENDARY;
            if (!isPoke) continue;
            double d = Math.hypot(mx - worldToScreenX(ent.x()), my - worldToScreenY(ent.z()));
            if (d <= bestDist) {
                bestDist = d;
                best = ent;
            }
        }
        return best;
    }

    private void centerOnPlayer() {
        if (this.client != null && this.client.player != null) {
            centerX = this.client.player.getX();
            centerZ = this.client.player.getZ();
            followPlayer = true;
        }
    }

    private Waypoint findHoveredWaypoint(int mx, int my) {
        if (!GtsConfig.get().map.showWaypoints) return null;
        for (Waypoint wp : WaypointManager.getForCurrentDimension()) {
            if (!wp.enabled) continue;
            float wx = worldToScreenX(wp.x + 0.5);
            float wy = worldToScreenY(wp.z + 0.5);
            if (Math.hypot(mx - wx, my - wy) <= 9.0) {
                return wp;
            }
        }
        return null;
    }

    private static Waypoint findWaypointById(String id) {
        for (Waypoint wp : WaypointManager.getAll()) {
            if (id.equals(wp.id)) return wp;
        }
        return null;
    }

    private boolean isOverUi(int mx, int my) {
        if (my <= 32 || my >= this.height - 48) return true;
        if (searchOpen && mx >= 6 && mx <= 224 && my >= 34 && my <= searchBoxBottomY) return true;
        if (drawerMode != DrawerMode.NONE && mx >= this.width - 236 && my >= 36) return true;
        return false;
    }

    private float worldToScreenX(double wx) {
        return (this.width / 2.0f) + (float) ((wx - centerX) * zoom);
    }

    private float worldToScreenY(double wz) {
        return (this.height / 2.0f) + (float) ((wz - centerZ) * zoom);
    }

    private double screenToWorldX(double sx) {
        return centerX + (sx - (this.width / 2.0)) / zoom;
    }

    private double screenToWorldZ(double sy) {
        return centerZ + (sy - (this.height / 2.0)) / zoom;
    }

    @Override
    public void close() {
        if (this.client != null) {
            this.client.setScreen(parent);
        }
    }

    @Override
    public boolean shouldPause() {
        return false;
    }
}
