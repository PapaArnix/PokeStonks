package com.pokeisland.gts.ui;

import com.mojang.brigadier.arguments.StringArgumentType;
import com.pokeisland.gts.client.GtsConfig;
import com.pokeisland.gts.client.GtsConfig.HudLayout;
import com.pokeisland.gts.client.GtsTrackerClient;
import com.pokeisland.gts.hud.PokeStonksBattleTracker;
import com.pokeisland.gts.hud.PokeStonksBattleVfxManager;
import com.pokeisland.gts.hud.PokeStonksBattleTracker.BattleMonEntry;
import com.pokeisland.gts.hud.PokeStonksBattleTracker.BattleSnapshot;
import com.pokeisland.gts.hud.PokeStonksBattleTracker.StatBoostBadge;
import com.pokeisland.gts.hud.PokeStonksEggTracker;
import com.pokeisland.gts.hud.PokeStonksEggTracker.EggEntry;
import com.pokeisland.gts.hud.PokeStonksEvolutionTracker;
import com.pokeisland.gts.hud.PokeStonksEvolutionTracker.ReadyEvolution;
import com.pokeisland.gts.hud.PokeStonksLegendTracker;
import com.pokeisland.gts.hud.PokeStonksLegendTracker.LegendEntry;
import com.pokeisland.gts.hud.PokeStonksPartyTracker;
import com.pokeisland.gts.hud.PokeStonksPartyTracker.PartyMember;
import com.pokeisland.gts.hud.PokeStonksPartyTracker.PartySnapshot;
import com.pokeisland.gts.hud.PokeStonksPlayerTracker;
import com.pokeisland.gts.hud.PokeStonksPlayerTracker.EquipmentInfo;
import com.pokeisland.gts.hud.PokeStonksPlayerTracker.HuntEntry;
import com.pokeisland.gts.hud.PokeStonksPlayerTracker.HuntInfo;
import com.pokeisland.gts.hud.PokeStonksPlayerTracker.MoneyInfo;
import com.pokeisland.gts.hud.PokeStonksPlayerTracker.PokedexInfo;
import com.pokeisland.gts.hud.PokeStonksPlayerTracker.SlotDurabilityEntry;
import com.pokeisland.gts.hud.PokeStonksPlayerTracker.TrainerXpInfo;
import com.pokeisland.gts.hud.PokeStonksPlayerTracker.XpState;
import com.pokeisland.gts.hud.PokeStonksGtsAlertManager;
import com.pokeisland.gts.hud.PokeStonksGtsAlertManager.GtsDealHit;
import com.pokeisland.gts.hud.PokeStonksPmManager;
import com.pokeisland.gts.hud.PokeStonksPmManager.PmConversation;
import com.pokeisland.gts.hud.PokeStonksPmManager.PmMessage;
import com.pokeisland.gts.hud.PokeStonksPmManager.PmPopup;
import com.pokeisland.gts.hud.PokeStonksUpdateChecker;
import com.pokeisland.gts.hud.PokeStonksWarpManager;
import com.pokeisland.gts.hud.PokeStonksQuestTracker;
import com.pokeisland.gts.hud.PokeStonksQuestTracker.MissionCategory;
import com.pokeisland.gts.hud.PokeStonksQuestTracker.MissionEntry;
import com.pokeisland.gts.hud.PokeStonksQuestTracker.MissionObjective;
import com.pokeisland.gts.hud.PokeStonksQuestTracker.PassQuest;
import com.pokeisland.gts.hud.PokeStonksRadarAlertTracker;
import com.pokeisland.gts.hud.PokeStonksRadarAlertTracker.ActiveRadarAlert;
import com.pokeisland.gts.hud.PokeStonksRadarAlertTracker.AlertType;
import com.pokeisland.gts.hud.PokeStonksRaidAlertTracker;
import com.pokeisland.gts.hud.PokeStonksRaidAlertTracker.ActiveRaidAlert;
import com.pokeisland.gts.map.MapRaidCrystalTracker;
import com.pokeisland.gts.map.MapRaidCrystalTracker.RaidCrystalMarker;
import com.pokeisland.gts.map.PokeStonksMinimapRenderer;
import com.pokeisland.gts.map.PokeStonksWaypointScreen;
import com.pokeisland.gts.map.PokeStonksWishlistManager;
import com.pokeisland.gts.map.PokeStonksWishlistManager.AddResult;
import com.pokeisland.gts.map.PokeStonksWishlistManager.WishlistDisplayEntry;
import com.pokeisland.gts.map.PokeStonksWorldMapScreen;
import com.pokeisland.gts.map.WaypointManager;
import com.pokeisland.gts.map.WaypointWorldRenderer;
import com.pokeisland.gts.map.WorldMapStore;
import net.minecraft.text.Text;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandManager;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents;
import net.fabricmc.fabric.api.client.message.v1.ClientSendMessageEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.rendering.v1.HudRenderCallback;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.fabricmc.fabric.api.client.screen.v1.ScreenMouseEvents;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.ChatScreen;
import net.minecraft.client.gui.screen.ingame.GenericContainerScreen;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.client.render.RenderTickCounter;
import net.minecraft.client.util.InputUtil;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import org.lwjgl.glfw.GLFW;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;

/**
 * HUDs en jeu de PokéStonks 2.0.0 au style visuel GTS de PokeIsland,
 * 100% déplaçables, redimensionnables et activables/désactivables individuellement :
 *
 * 1. TIMER        : Timer Légendaire (★ Légendaire XXm XXs + barre de progression horaire)
 * 2. LEGENDS      : Légendaires du Biome actuel (barres de probabilité % + chance globale)
 * 3. BIG_TIMER    : Chrono Géant 60s (SPAWN LÉGENDAIRE 0:XX dans la dernière minute)
 * 4. MISSIONS     : Missions d'Île avec onglets par catégorie (Tout, Craft, Capture, Minage, XP, Récolte, Combat)
 * 5. PASS_QUESTS  : Quêtes du Pass & Palier BattlePass (Palier X/50 + 6 quêtes quotidiennes)
 * 6. QUEST_ALERT  : Alerte de complétion de quête
 * 7. EQUIPMENT    : Armure équipée & Outil en main (avec durabilité restante affichée en chiffres)
 * 8. TRAINER_XP   : Barre d'EXP de Dresseur (Niveau X/100, progression XP du niveau actuel et XP totale)
 * 9. POKEDEX      : Pourcentage & progression du Pokédex du Serveur (XX.X% + Capturés / Total)
 */
public final class PokeStonksInGameHud {

    public static final int MARGIN = 6;

    // Palette officielle GTS PokeIsland (extraite de assets/pokeisland_hud/styles/gts.json)
    public static final int COLOR_OUTER_TOP = 0xEA6AB3F2;
    public static final int COLOR_OUTER_BOTTOM = 0xEA4A9ADF;
    public static final int COLOR_INNER_TOP = 0xE82E84E0;
    public static final int COLOR_INNER_BOTTOM = 0xE81F72C9;

    public static final int COLOR_PILL_BG = 0xEB0D4A90;
    public static final int COLOR_PILL_DARK = 0xEB083366;
    public static final int COLOR_PILL_BORDER = 0xFF3D83C2;

    public static final int COLOR_GOLD = 0xFFFFE74B;
    public static final int COLOR_GOLD_BOTTOM = 0xFFEAC823;
    public static final int COLOR_GOLD_TEXT_DARK = 0xFF142238;
    public static final int COLOR_GREEN = 0xFF4ADE80;
    public static final int COLOR_RED_URGENT = 0xFFFF6464;
    public static final int COLOR_WHITE = 0xFFFFFFFF;
    public static final int COLOR_SUBTEXT = 0xFFD4EAFF;
    public static final int COLOR_MUTED = 0xFF9AC5F0;

    // Données d'aperçu pour l'éditeur de HUDs quand un HUD est vide en jeu
    private static final List<LegendEntry> SAMPLE_LEGENDS = List.of(
            new LegendEntry("Kyogre", 40.0f),
            new LegendEntry("Suicune", 32.0f),
            new LegendEntry("Serpente-Eau", 16.0f),
            new LegendEntry("Palkia", 4.0f)
    );

    private static final List<MissionEntry> SAMPLE_MISSIONS = List.of(
            new MissionEntry("s1", "Craft Pokéball épique", MissionCategory.CRAFT, 5, 8,
                    List.of(new MissionObjective("Craftez 8 Pokéballs", 5, 8))),
            new MissionEntry("s2", "Capture niveau 35+", MissionCategory.CAPTURE, 1, 3,
                    List.of(new MissionObjective("Capturez 3 Pokémon niv. 35+", 1, 3))),
            new MissionEntry("s3", "Mineur du dimanche", MissionCategory.MINAGE, 40, 64,
                    List.of(new MissionObjective("Minez 64 blocs de charbon", 40, 64)))
    );

    private static final List<PassQuest> SAMPLE_PASS_QUESTS = List.of(
            new PassQuest("Tuer 30 Pokémon", 18, 30, 60.0f, "+ 275 XP"),
            new PassQuest("Capturer 10 Pokémon", 10, 10, 100.0f, "+ 150 XP"),
            new PassQuest("Gagner 3 combats", 2, 3, 66.6f, "+ 125 XP"),
            new PassQuest("Faire éclore 5 œufs", 2, 5, 40.0f, "+ 200 XP")
    );

    public enum HudType {
        TIMER("Timer Légendaire", false),
        LEGENDS("Légendaires Biome", false),
        BIG_TIMER("Chrono Géant 60s", false),
        MISSIONS("Missions d'Île", false),
        PASS_QUESTS("Quêtes du Pass", false),
        QUEST_ALERT("Alerte Quête", false),
        EQUIPMENT("Armure & Outil", false),
        TRAINER_XP("Barre EXP Dresseur", false),
        POKEDEX("Pokédex Serveur %", false),
        POKE_HUNT("Chasse Pokémon", false),
        FPS_CPS("FPS & CPS", false),
        MINIMAP("Minimap (Carte)", false),
        EGG_HATCH("Éclosion d'Œufs", false),
        RADAR_ALERT("Alerte Shiny/Lég/Chasse", false),
        RAID_ALERT("Alerte Cristaux Raid", false),
        EVO_ALERT("Évolution prête", false),
        MONEY("Argent Serveur", false),
        PARTY_SELECTOR("Sélecteur Équipe", false),
        PRIVATE_MESSAGES("Messagerie MP", false),
        PM_ALERT("Notif MP reçu", false),
        GTS_ALERTS("Alertes Prix GTS", false),
        UPDATE_ALERT("Notif Mise à jour", false),
        BATTLE_ALLY("Combat · Alliés", true),
        BATTLE_ENEMY("Combat · Adversaires", true),
        BATTLE_LOG("Combat · Journal", true),
        BATTLE_MENU("Combat · Actions", true);

        public final String displayName;
        public final boolean combatOnly;

        HudType(String displayName, boolean combatOnly) {
            this.displayName = displayName;
            this.combatOnly = combatOnly;
        }
    }

    private static volatile HudCanvasBridge CANVAS_BRIDGE;
    private static volatile ActiveLegendaryBridge ACTIVE_LEG_BRIDGE;

    private static KeyBinding openEditorKey;
    private static KeyBinding nextMissionTabKey;
    private static KeyBinding openWorldMapKey;
    private static KeyBinding newWaypointKey;
    private static KeyBinding minimapZoomInKey;
    private static KeyBinding minimapZoomOutKey;
    private static KeyBinding openPmKey;
    private static KeyBinding openWarpsKey;
    private static boolean openEditorPending = false;
    private static boolean openWorldMapPending = false;
    private static boolean openWaypointPending = false;
    private static boolean openWishlistPending = false;
    private static boolean openPmPending = false;
    private static boolean openWarpsPending = false;

    // Zones cliquables des boutons rapides dans le ChatScreen
    private static int chatBtnX1 = -1;
    private static int chatBtnY1 = -1;
    private static int chatBtnX2 = -1;
    private static int chatBtnY2 = -1;
    private static int chatMapBtnX1 = -1;
    private static int chatMapBtnY1 = -1;
    private static int chatMapBtnX2 = -1;
    private static int chatMapBtnY2 = -1;
    private static int chatPmBtnX1 = -1;
    private static int chatPmBtnY1 = -1;
    private static int chatPmBtnX2 = -1;
    private static int chatPmBtnY2 = -1;
    private static int chatGtsBtnX1 = -1;
    private static int chatGtsBtnY1 = -1;
    private static int chatGtsBtnX2 = -1;
    private static int chatGtsBtnY2 = -1;
    private static int chatWarpBtnX1 = -1;
    private static int chatWarpBtnY1 = -1;
    private static int chatWarpBtnX2 = -1;
    private static int chatWarpBtnY2 = -1;
    private static int chatTeamBtnX1 = -1;
    private static int chatTeamBtnY1 = -1;
    private static int chatTeamBtnX2 = -1;
    private static int chatTeamBtnY2 = -1;
    private static boolean openTeamBuilderPending = false;

    public static boolean isOpenWorldMapKey(int keyCode, int scanCode) {
        return openWorldMapKey != null && openWorldMapKey.matchesKey(keyCode, scanCode);
    }

    private PokeStonksInGameHud() {}

    public static void register() {
        PokeStonksLegendTracker.init();
        PokeStonksQuestTracker.init();
        PokeStonksPlayerTracker.init();
        PokeStonksUpdateChecker.init();
        WorldMapStore.register();
        WaypointManager.load();
        WaypointWorldRenderer.register();

        openEditorKey = KeyBindingHelper.registerKeyBinding(new KeyBinding(
                "key.pokestonks.open_hud_editor",
                InputUtil.Type.KEYSYM,
                GLFW.GLFW_KEY_O,
                "category.pokestonks"
        ));

        nextMissionTabKey = KeyBindingHelper.registerKeyBinding(new KeyBinding(
                "key.pokestonks.next_mission_tab",
                InputUtil.Type.KEYSYM,
                GLFW.GLFW_KEY_UNKNOWN,
                "category.pokestonks"
        ));

        openWorldMapKey = KeyBindingHelper.registerKeyBinding(new KeyBinding(
                "key.pokestonks.open_world_map",
                InputUtil.Type.KEYSYM,
                GLFW.GLFW_KEY_J,
                "category.pokestonks"
        ));

        newWaypointKey = KeyBindingHelper.registerKeyBinding(new KeyBinding(
                "key.pokestonks.new_waypoint",
                InputUtil.Type.KEYSYM,
                GLFW.GLFW_KEY_B,
                "category.pokestonks"
        ));

        minimapZoomInKey = KeyBindingHelper.registerKeyBinding(new KeyBinding(
                "key.pokestonks.minimap_zoom_in",
                InputUtil.Type.KEYSYM,
                GLFW.GLFW_KEY_RIGHT_BRACKET,
                "category.pokestonks"
        ));

        minimapZoomOutKey = KeyBindingHelper.registerKeyBinding(new KeyBinding(
                "key.pokestonks.minimap_zoom_out",
                InputUtil.Type.KEYSYM,
                GLFW.GLFW_KEY_LEFT_BRACKET,
                "category.pokestonks"
        ));

        openPmKey = KeyBindingHelper.registerKeyBinding(new KeyBinding(
                "key.pokestonks.open_pm",
                InputUtil.Type.KEYSYM,
                GLFW.GLFW_KEY_M,
                "category.pokestonks"
        ));

        openWarpsKey = KeyBindingHelper.registerKeyBinding(new KeyBinding(
                "key.pokestonks.open_warps",
                InputUtil.Type.KEYSYM,
                GLFW.GLFW_KEY_K,
                "category.pokestonks"
        ));

        // Commandes client /pokestonks, /pokehud, /pokemap, /carte, /pokewaypoint, /pokemsg
        ClientCommandRegistrationCallback.EVENT.register((dispatcher, registryAccess) -> {
            dispatcher.register(ClientCommandManager.literal("pokemsg").executes(ctx -> {
                openPmPending = true;
                return 1;
            }));
            dispatcher.register(ClientCommandManager.literal("pokemp").executes(ctx -> {
                openPmPending = true;
                return 1;
            }));
            dispatcher.register(ClientCommandManager.literal("messagerie").executes(ctx -> {
                openPmPending = true;
                return 1;
            }));
            dispatcher.register(ClientCommandManager.literal("pokewarps").executes(ctx -> {
                openWarpsPending = true;
                return 1;
            }));
            dispatcher.register(ClientCommandManager.literal("pokewarp").executes(ctx -> {
                openWarpsPending = true;
                return 1;
            }));
            dispatcher.register(ClientCommandManager.literal("poketeam").executes(ctx -> {
                openTeamBuilderPending = true;
                return 1;
            }));
            dispatcher.register(ClientCommandManager.literal("pokestonks").executes(ctx -> {
                openEditorPending = true;
                return 1;
            }));
            dispatcher.register(ClientCommandManager.literal("pokehud").executes(ctx -> {
                openEditorPending = true;
                return 1;
            }));
            dispatcher.register(ClientCommandManager.literal("pokemap").executes(ctx -> {
                openWorldMapPending = true;
                return 1;
            }));
            dispatcher.register(ClientCommandManager.literal("carte").executes(ctx -> {
                openWorldMapPending = true;
                return 1;
            }));
            dispatcher.register(ClientCommandManager.literal("pokewaypoint").executes(ctx -> {
                openWaypointPending = true;
                return 1;
            }));
            dispatcher.register(ClientCommandManager.literal("pokewishlist")
                    .executes(ctx -> {
                        openWishlistPending = true;
                        return 1;
                    })
                    .then(ClientCommandManager.literal("add")
                            .then(ClientCommandManager.argument("pokemon", StringArgumentType.greedyString())
                                    .executes(ctx -> {
                                        String arg = StringArgumentType.getString(ctx, "pokemon");
                                        AddResult res = PokeStonksWishlistManager.add(arg);
                                        if (res.added()) {
                                            ctx.getSource().sendFeedback(Text.literal("§d[PokéStonks Wishlist] §a+ " + res.displayName() + " ajouté au radar !"));
                                        } else if (!res.displayName().isEmpty()) {
                                            ctx.getSource().sendFeedback(Text.literal("§d[PokéStonks Wishlist] §e" + res.displayName() + " est déjà dans la wishlist."));
                                        } else {
                                            ctx.getSource().sendFeedback(Text.literal("§d[PokéStonks Wishlist] §cEspèce invalide."));
                                        }
                                        return 1;
                                    })))
                    .then(ClientCommandManager.literal("remove")
                            .then(ClientCommandManager.argument("pokemon", StringArgumentType.greedyString())
                                    .executes(ctx -> {
                                        String arg = StringArgumentType.getString(ctx, "pokemon");
                                        if (PokeStonksWishlistManager.remove(arg)) {
                                            ctx.getSource().sendFeedback(Text.literal("§d[PokéStonks Wishlist] §aSupprimé : §f" + arg));
                                        } else {
                                            ctx.getSource().sendFeedback(Text.literal("§d[PokéStonks Wishlist] §cIntrouvable dans la wishlist : §f" + arg));
                                        }
                                        return 1;
                                    })))
                    .then(ClientCommandManager.literal("list")
                            .executes(ctx -> {
                                List<WishlistDisplayEntry> entries = PokeStonksWishlistManager.getDisplayEntries();
                                if (entries.isEmpty()) {
                                    ctx.getSource().sendFeedback(Text.literal("§d[PokéStonks Wishlist] §7Wishlist vide. Utilisez §f/pokewishlist add <nom> §7ou §fJ §7-> §d♥ Wish§7."));
                                } else {
                                    StringBuilder sb = new StringBuilder("§d[PokéStonks Wishlist] §f(").append(entries.size()).append(") : ");
                                    for (int i = 0; i < entries.size(); i++) {
                                        if (i > 0) sb.append("§7, §f");
                                        sb.append(entries.get(i).displayName());
                                    }
                                    ctx.getSource().sendFeedback(Text.literal(sb.toString()));
                                }
                                return 1;
                            }))
                    .then(ClientCommandManager.literal("clear")
                            .executes(ctx -> {
                                PokeStonksWishlistManager.clear();
                                ctx.getSource().sendFeedback(Text.literal("§d[PokéStonks Wishlist] §eWishlist vidée."));
                                return 1;
                            })));
        });

        HudRenderCallback.EVENT.register(PokeStonksInGameHud::onHudRender);

        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            if (openEditorPending) {
                openEditorPending = false;
                client.setScreen(new PokeStonksHudEditorScreen(null));
            }
            if (openWorldMapPending) {
                openWorldMapPending = false;
                client.setScreen(new PokeStonksWorldMapScreen(null));
            }
            if (openWaypointPending) {
                openWaypointPending = false;
                openQuickWaypointScreen(client);
            }
            if (openWishlistPending) {
                openWishlistPending = false;
                client.setScreen(new PokeStonksWorldMapScreen(null, true));
            }
            if (openPmPending) {
                openPmPending = false;
                client.setScreen(new PokeStonksPmScreen(null));
            }
            if (openWarpsPending) {
                openWarpsPending = false;
                client.setScreen(new PokeStonksWarpScreen(null));
            }
            if (openTeamBuilderPending) {
                openTeamBuilderPending = false;
                client.setScreen(new PokeStonksTeamBuilderScreen(null));
            }
            while (openEditorKey.wasPressed()) {
                client.setScreen(new PokeStonksHudEditorScreen(null));
            }
            while (openWorldMapKey.wasPressed()) {
                client.setScreen(new PokeStonksWorldMapScreen(null));
            }
            while (openPmKey.wasPressed()) {
                client.setScreen(new PokeStonksPmScreen(null));
            }
            while (openWarpsKey.wasPressed()) {
                client.setScreen(new PokeStonksWarpScreen(null));
            }
            while (newWaypointKey.wasPressed()) {
                openQuickWaypointScreen(client);
            }
            while (minimapZoomInKey.wasPressed()) {
                adjustMinimapZoom(1.25f);
            }
            while (minimapZoomOutKey.wasPressed()) {
                adjustMinimapZoom(1.0f / 1.25f);
            }
            while (nextMissionTabKey.wasPressed()) {
                PokeStonksQuestTracker.nextMissionTab();
            }
            PokeStonksLegendTracker.tick(client);
            PokeStonksQuestTracker.tick();
            WorldMapStore.tick(client);
            WaypointManager.tick(client);
            PokeStonksRadarAlertTracker.tick(client);
            PokeStonksRaidAlertTracker.tick(client);
            PokeStonksEvolutionTracker.tick(client);
            PokeStonksUpdateChecker.tick(client);
            PokeStonksPartyTracker.syncVanillaPartyVisibility();
            PokeStonksBattleTracker.syncVanillaBattleOverlayVisibility();
            PokeStonksBattleTracker.tickAnimations();
            PokeStonksBattleVfxManager.tick(client);
            PokeStonksPcSortOverlay.tick(client);
        });

        ClientReceiveMessageEvents.ALLOW_GAME.register((message, overlay) -> {
            if (overlay) {
                return true;
            }
            String raw = message.getString();
            PokeStonksPvSwitchOverlay.onSystemMessage(raw);
            PokeStonksPmManager.onSystemOrChatMessage(raw);
            PokeStonksGtsAlertManager.onSystemMessage(raw);
            PokeStonksWarpManager.onSystemMessage(raw);
            PokeStonksQuestTracker.onSystemMessage(message);
            return PokeStonksLegendTracker.onSystemMessage(message);
        });
        ClientReceiveMessageEvents.CHAT.register((message, signedMessage, sender, params, receptionTimestamp) -> {
            if (message != null) {
                PokeStonksPmManager.onSystemOrChatMessage(message.getString());
            }
        });
        ClientSendMessageEvents.COMMAND.register(command -> {
            PokeStonksPmManager.onOutgoingCommand(command);
            PokeStonksWarpManager.onOutgoingCommand(command);
        });

        ClientPlayConnectionEvents.JOIN.register((handler, sender, client) -> {
            PokeStonksLegendTracker.reset();
            PokeStonksRadarAlertTracker.clear();
            PokeStonksRaidAlertTracker.clear();
            PokeStonksEvolutionTracker.clear();
            PokeStonksBattleVfxManager.clear();
            PokeStonksPartyTracker.resetVisibilityCache();
            PokeStonksBattleTracker.resetVisibilityCache();
            PokeStonksUpdateChecker.onWorldJoin();
        });
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> {
            PokeStonksLegendTracker.reset();
            PokeStonksRadarAlertTracker.clear();
            PokeStonksRaidAlertTracker.clear();
            PokeStonksEvolutionTracker.clear();
            PokeStonksBattleVfxManager.clear();
            PokeStonksPartyTracker.resetVisibilityCache();
            PokeStonksBattleTracker.resetVisibilityCache();
            PokeStonksUpdateChecker.onWorldJoin();
        });

        ScreenEvents.AFTER_INIT.register((client, screen, scaledWidth, scaledHeight) -> {
            if (screen.getClass().getName().endsWith("BattleGUI")) {
                PokeStonksBattleGuiOverlay.attach(client, screen);
                return;
            }
            if (screen.getClass().getName().equals("com.cobblemon.mod.common.client.gui.pc.PCGUI")) {
                if (PokeStonksCustomPastureScreen.isPasturePcGui(screen)) {
                    if (GtsConfig.get().customPastureHud) {
                        PokeStonksCustomPastureScreen.tryOpenCustomPasture(client, screen);
                    }
                    return;
                }
                if (GtsConfig.get().customPcHud && PokeStonksPcSortOverlay.tryOpenCustomPc(client, screen)) {
                    return;
                }
                PokeStonksPcSortOverlay.attach(client, screen);
                return;
            }
            if (screen instanceof GenericContainerScreen containerScreen) {
                PokeStonksPvSwitchOverlay.attachIfPrivateChest(client, containerScreen);
                PokeStonksWarpManager.inspectWarpChestIfApplicable(containerScreen);
                return;
            }
            if (screen instanceof ChatScreen) {
                ScreenMouseEvents.allowMouseClick(screen).register((scr, mouseX, mouseY, button) -> {
                    if (button == 0) {
                        if (mouseX >= chatBtnX1 && mouseX <= chatBtnX2 && mouseY >= chatBtnY1 && mouseY <= chatBtnY2) {
                            client.setScreen(new PokeStonksHudEditorScreen(scr));
                            return false;
                        }
                        if (mouseX >= chatMapBtnX1 && mouseX <= chatMapBtnX2 && mouseY >= chatMapBtnY1 && mouseY <= chatMapBtnY2) {
                            client.setScreen(new PokeStonksWorldMapScreen(scr));
                            return false;
                        }
                        if (mouseX >= chatPmBtnX1 && mouseX <= chatPmBtnX2 && mouseY >= chatPmBtnY1 && mouseY <= chatPmBtnY2) {
                            client.setScreen(new PokeStonksPmScreen(scr));
                            return false;
                        }
                        if (mouseX >= chatGtsBtnX1 && mouseX <= chatGtsBtnX2 && mouseY >= chatGtsBtnY1 && mouseY <= chatGtsBtnY2) {
                            client.setScreen(new PokeStonksGtsManagerScreen(scr));
                            return false;
                        }
                        if (mouseX >= chatWarpBtnX1 && mouseX <= chatWarpBtnX2 && mouseY >= chatWarpBtnY1 && mouseY <= chatWarpBtnY2) {
                            client.setScreen(new PokeStonksWarpScreen(scr));
                            return false;
                        }
                        if (mouseX >= chatTeamBtnX1 && mouseX <= chatTeamBtnX2 && mouseY >= chatTeamBtnY1 && mouseY <= chatTeamBtnY2) {
                            client.setScreen(new PokeStonksTeamBuilderScreen(scr));
                            return false;
                        }
                        if (PokeStonksQuestTracker.handleMouseClick(mouseX, mouseY)) {
                            return false;
                        }
                    }
                    return true;
                });
            }
        });

        GtsTrackerClient.LOGGER.info("[PokéStonks] 15 HUDs en jeu déplaçables et carte complète initialisés (/pokestonks ou O, /pokemap ou J, /pokewishlist).");
    }

    private static void openQuickWaypointScreen(MinecraftClient client) {
        if (client == null || client.player == null) {
            return;
        }
        int px = (int) Math.floor(client.player.getX());
        int py = (int) Math.floor(client.player.getY());
        int pz = (int) Math.floor(client.player.getZ());
        client.setScreen(new PokeStonksWaypointScreen(null, px, py, pz));
    }

    private static void adjustMinimapZoom(float factor) {
        GtsConfig cfg = GtsConfig.get();
        cfg.ensureLayoutsInitialized();
        cfg.map.minimapZoom = GtsConfig.clamp(cfg.map.minimapZoom * factor, 0.5f, 4.0f);
        GtsConfig.save();
    }

    public static HudLayout getLayout(HudType type) {
        GtsConfig cfg = GtsConfig.get();
        cfg.ensureLayoutsInitialized();
        return switch (type) {
            case TIMER -> cfg.timerLayout;
            case LEGENDS -> cfg.legendsLayout;
            case BIG_TIMER -> cfg.bigTimerLayout;
            case MISSIONS -> cfg.missionsLayout;
            case PASS_QUESTS -> cfg.passQuestsLayout;
            case QUEST_ALERT -> cfg.questAlertLayout;
            case EQUIPMENT -> cfg.equipmentLayout;
            case TRAINER_XP -> cfg.trainerXpLayout;
            case POKEDEX -> cfg.pokedexLayout;
            case POKE_HUNT -> cfg.pokeHuntLayout;
            case FPS_CPS -> cfg.fpsCpsLayout;
            case MINIMAP -> cfg.minimapLayout;
            case EGG_HATCH -> cfg.eggHatchLayout;
            case RADAR_ALERT -> cfg.radarAlertLayout;
            case RAID_ALERT -> cfg.raidAlertLayout;
            case EVO_ALERT -> cfg.evoAlertLayout;
            case MONEY -> cfg.moneyLayout;
            case PARTY_SELECTOR -> cfg.partySelectorLayout;
            case PRIVATE_MESSAGES -> cfg.pmLayout;
            case PM_ALERT -> cfg.pmAlertLayout;
            case GTS_ALERTS -> cfg.gtsAlertsLayout;
            case UPDATE_ALERT -> cfg.updateAlertLayout;
            case BATTLE_ALLY -> cfg.battleAllyLayout;
            case BATTLE_ENEMY -> cfg.battleEnemyLayout;
            case BATTLE_LOG -> cfg.battleLogLayout;
            case BATTLE_MENU -> cfg.battleMenuLayout;
        };
    }

    public static boolean hasContent(HudType type, boolean preview) {
        if (preview) {
            return true;
        }
        return switch (type) {
            case TIMER -> true;
            case LEGENDS -> {
                ActiveSpawnedLegendary active = getActiveLegBridge().readActiveSpawnedLegendary();
                yield (active != null && active.active()) || !PokeStonksLegendTracker.entries().isEmpty();
            }
            case BIG_TIMER -> {
                long ms = PokeStonksLegendTracker.msLeft();
                yield ms >= -2500L && ms <= 60000L;
            }
            case MISSIONS -> true;
            case PASS_QUESTS -> !PokeStonksQuestTracker.passQuests().isEmpty() || PokeStonksQuestTracker.passLevel() >= 0;
            case QUEST_ALERT -> PokeStonksQuestTracker.alertAge() >= 0L;
            case EQUIPMENT -> PokeStonksPlayerTracker.getEquipmentInfo().hasAnyEquipment();
            case TRAINER_XP -> PokeStonksPlayerTracker.getTrainerXpInfo(false) != null;
            case POKEDEX -> true;
            case POKE_HUNT -> !PokeStonksPlayerTracker.getHuntInfo(false).entries().isEmpty();
            case FPS_CPS -> true;
            case MINIMAP -> true;
            case EGG_HATCH -> !PokeStonksEggTracker.getEggs(false).isEmpty();
            case RADAR_ALERT -> !PokeStonksRadarAlertTracker.getActiveAlerts().isEmpty();
            case RAID_ALERT -> !PokeStonksRaidAlertTracker.getActiveAlerts().isEmpty();
            case EVO_ALERT -> !PokeStonksEvolutionTracker.getReadyEvolutions(false).isEmpty();
            case MONEY -> PokeStonksPlayerTracker.getMoneyInfo(false).hasData();
            case PARTY_SELECTOR -> !PokeStonksPartyTracker.getSnapshot(false).members().isEmpty();
            case PRIVATE_MESSAGES -> !PokeStonksPmManager.getConversationsSorted().isEmpty();
            case PM_ALERT -> !PokeStonksPmManager.getActivePopups().isEmpty();
            case GTS_ALERTS -> !PokeStonksGtsAlertManager.getActiveDealPopups().isEmpty();
            case UPDATE_ALERT -> PokeStonksUpdateChecker.isPopupActive();
            case BATTLE_ALLY -> {
                BattleSnapshot snap = PokeStonksBattleTracker.getSnapshot(false);
                yield snap.inBattle() && !snap.allyActive().isEmpty();
            }
            case BATTLE_ENEMY -> {
                BattleSnapshot snap = PokeStonksBattleTracker.getSnapshot(false);
                yield snap.inBattle() && !snap.enemyActive().isEmpty();
            }
            case BATTLE_LOG -> PokeStonksBattleTracker.getSnapshot(false).inBattle();
            case BATTLE_MENU -> false; // Rendu directement dans BattleGUI via PokeStonksBattleGuiOverlay
        };
    }

    public static int[] computeUnscaledSize(HudType type, TextRenderer tr, boolean preview) {
        return switch (type) {
            case TIMER -> new int[]{166, 26};
            case LEGENDS -> computeLegendsSize(preview);
            case BIG_TIMER -> new int[]{132, 36};
            case MISSIONS -> computeMissionsSize(preview);
            case PASS_QUESTS -> computePassQuestsSize(preview);
            case QUEST_ALERT -> computeQuestAlertSize(tr, preview);
            case EQUIPMENT -> new int[]{166, 52};
            case TRAINER_XP -> new int[]{162, 34};
            case POKEDEX -> new int[]{162, 34};
            case POKE_HUNT -> new int[]{168, 58};
            case FPS_CPS -> new int[]{136, 22};
            case MINIMAP -> new int[]{PokeStonksMinimapRenderer.PANEL_W, PokeStonksMinimapRenderer.PANEL_H};
            case EGG_HATCH -> computeEggHatchSize(preview);
            case RADAR_ALERT -> computeRadarAlertSize(preview);
            case RAID_ALERT -> computeRaidAlertSize(preview);
            case EVO_ALERT -> computeEvoAlertSize(preview);
            case MONEY -> computeMoneySize(preview);
            case PARTY_SELECTOR -> computePartySelectorSize(preview);
            case PRIVATE_MESSAGES -> computePmHudSize(preview);
            case PM_ALERT -> computePmAlertSize(preview);
            case GTS_ALERTS -> computeGtsAlertsSize(preview);
            case UPDATE_ALERT -> computeUpdateAlertSize();
            case BATTLE_ALLY -> computeBattleSideSize(true, preview);
            case BATTLE_ENEMY -> computeBattleSideSize(false, preview);
            case BATTLE_LOG -> computeBattleLogSize(preview);
            case BATTLE_MENU -> new int[]{198, 72};
        };
    }

    /**
     * Calcule la boîte englobante à l'écran [screenX, screenY, scaledW, scaledH, unscaledW, unscaledH, scale] d'un HUD.
     */
    public static float[] computeScreenBounds(HudType type, TextRenderer tr, int screenW, int screenH, boolean preview) {
        HudLayout layout = getLayout(type);
        int[] size = computeUnscaledSize(type, tr, preview);
        float scale = GtsConfig.clamp(layout.scale, 0.5f, 1.75f);
        float scaledW = size[0] * scale;
        float scaledH = size[1] * scale;

        float availW = Math.max(1.0f, screenW - 2 * MARGIN - scaledW);
        float availH = Math.max(1.0f, screenH - 2 * MARGIN - scaledH);
        float sx = MARGIN + availW * GtsConfig.clamp(layout.x, 0.0f, 1.0f);
        float sy = MARGIN + availH * GtsConfig.clamp(layout.y, 0.0f, 1.0f);
        return new float[]{sx, sy, scaledW, scaledH, size[0], size[1], scale};
    }

    private static void onHudRender(DrawContext context, RenderTickCounter tickCounter) {
        PokeStonksPlayerTracker.pollCps();
        MinecraftClient client = MinecraftClient.getInstance();
        if (client == null || client.player == null || client.world == null || client.options.hudHidden) {
            return;
        }
        if (client.getDebugHud().shouldShowDebugHud()) {
            return;
        }
        if (client.currentScreen instanceof PokeStonksHudEditorScreen) {
            return;
        }
        if (client.currentScreen != null && !(client.currentScreen instanceof ChatScreen)) {
            return;
        }

        GtsConfig cfg = GtsConfig.get();
        cfg.ensureLayoutsInitialized();

        ActiveLegendaryBridge legBridge = getActiveLegBridge();
        if (cfg.replaceDefaultPokeIslandHuds) {
            boolean anyLegEnabled = cfg.timerLayout.enabled || cfg.legendsLayout.enabled;
            boolean anyQuestEnabled = cfg.missionsLayout.enabled || cfg.passQuestsLayout.enabled;
            legBridge.suppressDefaultDuplicateHuds(anyLegEnabled, anyQuestEnabled);
        }

        int screenW = client.getWindow().getScaledWidth();
        int screenH = client.getWindow().getScaledHeight();
        TextRenderer tr = client.textRenderer;

        WaypointWorldRenderer.renderHudWaypointLabels(context, tr, screenW, screenH);

        boolean inBattle = PokeStonksBattleTracker.getSnapshot(false).inBattle();
        for (HudType type : HudType.values()) {
            if (inBattle && !type.combatOnly && cfg.hideNonCombatHudsInBattle) {
                continue;
            }
            HudLayout layout = getLayout(type);
            if ((!layout.enabled && type != HudType.UPDATE_ALERT) || !hasContent(type, false)) {
                continue;
            }
            renderSingleHud(context, tr, type, screenW, screenH, false, 1.0f);
        }

        // Quand le chat est ouvert, affiche les boutons GTS rapides (Éditeur HUDs & Carte)
        if (client.currentScreen instanceof ChatScreen) {
            renderChatEditorShortcutButton(context, tr, screenW, screenH);
        } else {
            chatBtnX1 = chatBtnY1 = chatBtnX2 = chatBtnY2 = -1;
            chatMapBtnX1 = chatMapBtnY1 = chatMapBtnX2 = chatMapBtnY2 = -1;
            chatPmBtnX1 = chatPmBtnY1 = chatPmBtnX2 = chatPmBtnY2 = -1;
            chatGtsBtnX1 = chatGtsBtnY1 = chatGtsBtnX2 = chatGtsBtnY2 = -1;
            chatWarpBtnX1 = chatWarpBtnY1 = chatWarpBtnX2 = chatWarpBtnY2 = -1;
            chatTeamBtnX1 = chatTeamBtnY1 = chatTeamBtnX2 = chatTeamBtnY2 = -1;
        }
    }

    private static void renderChatEditorShortcutButton(DrawContext context, TextRenderer tr, int screenW, int screenH) {
        String label = "⚙ Éditer les HUDs PokéStonks";
        int btnW = tr.getWidth(label) + 16;
        int btnH = 18;
        int bx = 6;
        int by = screenH - 38;

        chatBtnX1 = bx;
        chatBtnY1 = by;
        chatBtnX2 = bx + btnW;
        chatBtnY2 = by + btnH;

        HudCanvasBridge canvasBridge = getCanvasBridge();
        Object uiCanvas = canvasBridge.isValid() ? canvasBridge.createCanvas(context) : null;
        drawGtsWindowPanel(context, canvasBridge, uiCanvas, bx, by, btnW, btnH, 6.0f);
        drawGtsPill(context, canvasBridge, uiCanvas, bx + 2, by + 2, btnW - 4, btnH - 4, 4.5f, COLOR_PILL_DARK, COLOR_GOLD);
        context.drawText(tr, label, bx + 8, by + 5, COLOR_GOLD, true);

        String mapLabel = "🗺 Carte [J]";
        int mapBtnW = tr.getWidth(mapLabel) + 16;
        int mapBx = bx + btnW + 6;

        chatMapBtnX1 = mapBx;
        chatMapBtnY1 = by;
        chatMapBtnX2 = mapBx + mapBtnW;
        chatMapBtnY2 = by + btnH;

        drawGtsWindowPanel(context, canvasBridge, uiCanvas, mapBx, by, mapBtnW, btnH, 6.0f);
        drawGtsPill(context, canvasBridge, uiCanvas, mapBx + 2, by + 2, mapBtnW - 4, btnH - 4, 4.5f, COLOR_PILL_DARK, COLOR_GOLD);
        context.drawText(tr, mapLabel, mapBx + 8, by + 5, COLOR_GOLD, true);

        int unread = PokeStonksPmManager.getTotalUnreadCount();
        String pmLabel = unread > 0 ? ("✉ MP (" + unread + ") [M]") : "✉ Messagerie [M]";
        int pmBtnW = tr.getWidth(pmLabel) + 16;
        int pmBx = mapBx + mapBtnW + 6;
        chatPmBtnX1 = pmBx;
        chatPmBtnY1 = by;
        chatPmBtnX2 = pmBx + pmBtnW;
        chatPmBtnY2 = by + btnH;

        drawGtsWindowPanel(context, canvasBridge, uiCanvas, pmBx, by, pmBtnW, btnH, 6.0f);
        drawGtsPill(context, canvasBridge, uiCanvas, pmBx + 2, by + 2, pmBtnW - 4, btnH - 4, 4.5f, COLOR_PILL_DARK,
                unread > 0 ? COLOR_GREEN : COLOR_GOLD);
        context.drawText(tr, pmLabel, pmBx + 8, by + 5, unread > 0 ? COLOR_GREEN : COLOR_GOLD, true);

        String gtsLabel = "★ GTS";
        int gtsBtnW = tr.getWidth(gtsLabel) + 16;
        int gtsBx = pmBx + pmBtnW + 6;
        chatGtsBtnX1 = gtsBx;
        chatGtsBtnY1 = by;
        chatGtsBtnX2 = gtsBx + gtsBtnW;
        chatGtsBtnY2 = by + btnH;

        drawGtsWindowPanel(context, canvasBridge, uiCanvas, gtsBx, by, gtsBtnW, btnH, 6.0f);
        drawGtsPill(context, canvasBridge, uiCanvas, gtsBx + 2, by + 2, gtsBtnW - 4, btnH - 4, 4.5f, COLOR_PILL_DARK, COLOR_GOLD);
        context.drawText(tr, gtsLabel, gtsBx + 8, by + 5, COLOR_GOLD, true);

        String warpLabel = "✦ Warps [K]";
        int warpBtnW = tr.getWidth(warpLabel) + 16;
        int warpBx = gtsBx + gtsBtnW + 6;
        chatWarpBtnX1 = warpBx;
        chatWarpBtnY1 = by;
        chatWarpBtnX2 = warpBx + warpBtnW;
        chatWarpBtnY2 = by + btnH;

        drawGtsWindowPanel(context, canvasBridge, uiCanvas, warpBx, by, warpBtnW, btnH, 6.0f);
        drawGtsPill(context, canvasBridge, uiCanvas, warpBx + 2, by + 2, warpBtnW - 4, btnH - 4, 4.5f, COLOR_PILL_DARK, COLOR_GOLD);
        context.drawText(tr, warpLabel, warpBx + 8, by + 5, COLOR_GOLD, true);

        String teamLabel = "✦ Team IA";
        int teamBtnW = tr.getWidth(teamLabel) + 16;
        int teamBx = warpBx + warpBtnW + 6;
        chatTeamBtnX1 = teamBx;
        chatTeamBtnY1 = by;
        chatTeamBtnX2 = teamBx + teamBtnW;
        chatTeamBtnY2 = by + btnH;

        drawGtsWindowPanel(context, canvasBridge, uiCanvas, teamBx, by, teamBtnW, btnH, 6.0f);
        drawGtsPill(context, canvasBridge, uiCanvas, teamBx + 2, by + 2, teamBtnW - 4, btnH - 4, 4.5f, COLOR_PILL_DARK, COLOR_GREEN);
        context.drawText(tr, teamLabel, teamBx + 8, by + 5, COLOR_GREEN, true);
    }

    /**
     * Rend un module HUD donné à sa position et son échelle configurées.
     */
    public static void renderSingleHud(
            DrawContext context,
            TextRenderer tr,
            HudType type,
            int screenW,
            int screenH,
            boolean preview,
            float opacity
    ) {
        float[] bounds = computeScreenBounds(type, tr, screenW, screenH, preview);
        float sx = bounds[0];
        float sy = bounds[1];
        float scale = bounds[6];

        HudCanvasBridge canvasBridge = getCanvasBridge();
        Object uiCanvas = canvasBridge.isValid() ? canvasBridge.createCanvas(context) : null;
        if (uiCanvas != null && opacity < 0.99f) {
            canvasBridge.setOpacity(uiCanvas, opacity);
        }

        context.getMatrices().push();
        context.getMatrices().translate(sx, sy, 0.0f);
        context.getMatrices().scale(scale, scale, 1.0f);

        switch (type) {
            case TIMER -> drawTimerModule(context, tr, canvasBridge, uiCanvas, preview);
            case LEGENDS -> drawLegendsModule(context, tr, canvasBridge, uiCanvas, preview);
            case BIG_TIMER -> drawBigTimerModule(context, tr, canvasBridge, uiCanvas, preview);
            case MISSIONS -> drawMissionsModule(context, tr, canvasBridge, uiCanvas, sx, sy, scale, preview);
            case PASS_QUESTS -> drawPassQuestsModule(context, tr, canvasBridge, uiCanvas, preview);
            case QUEST_ALERT -> drawQuestAlertModule(context, tr, canvasBridge, uiCanvas, preview);
            case EQUIPMENT -> drawEquipmentModule(context, tr, canvasBridge, uiCanvas, preview);
            case TRAINER_XP -> drawTrainerXpModule(context, tr, canvasBridge, uiCanvas, preview);
            case POKEDEX -> drawPokedexModule(context, tr, canvasBridge, uiCanvas, preview);
            case POKE_HUNT -> drawPokeHuntModule(context, tr, canvasBridge, uiCanvas, sx, sy, scale, preview);
            case FPS_CPS -> drawFpsCpsModule(context, tr, canvasBridge, uiCanvas, preview);
            case MINIMAP -> PokeStonksMinimapRenderer.drawMinimapModule(context, tr, canvasBridge, uiCanvas, sx, sy, scale, preview);
            case EGG_HATCH -> drawEggHatchModule(context, tr, canvasBridge, uiCanvas, preview);
            case RADAR_ALERT -> drawRadarAlertModule(context, tr, canvasBridge, uiCanvas, preview);
            case RAID_ALERT -> drawRaidAlertModule(context, tr, canvasBridge, uiCanvas, preview);
            case EVO_ALERT -> drawEvoAlertModule(context, tr, canvasBridge, uiCanvas, preview);
            case MONEY -> drawMoneyModule(context, tr, canvasBridge, uiCanvas, preview);
            case PARTY_SELECTOR -> drawPartySelectorModule(context, tr, canvasBridge, uiCanvas, preview);
            case PRIVATE_MESSAGES -> drawPmHudModule(context, tr, canvasBridge, uiCanvas, preview);
            case PM_ALERT -> drawPmAlertModule(context, tr, canvasBridge, uiCanvas, preview);
            case GTS_ALERTS -> drawGtsAlertsModule(context, tr, canvasBridge, uiCanvas, preview);
            case UPDATE_ALERT -> drawUpdateAlertModule(context, tr, canvasBridge, uiCanvas, preview);
            case BATTLE_ALLY -> drawBattleSideModule(context, tr, canvasBridge, uiCanvas, true, preview);
            case BATTLE_ENEMY -> drawBattleSideModule(context, tr, canvasBridge, uiCanvas, false, preview);
            case BATTLE_LOG -> drawBattleLogModule(context, tr, canvasBridge, uiCanvas, preview);
            case BATTLE_MENU -> drawBattleMenuPreview(context, tr, canvasBridge, uiCanvas);
        }

        context.getMatrices().pop();
    }

    // =========================================================================
    // Module 1 : Timer Légendaire (TIMER)
    // =========================================================================

    private static void drawTimerModule(
            DrawContext context,
            TextRenderer tr,
            HudCanvasBridge canvasBridge,
            Object uiCanvas,
            boolean preview
    ) {
        int panelW = 166;
        int panelH = 26;

        long secsLeft = PokeStonksLegendTracker.secondsLeft();
        boolean estimated = PokeStonksLegendTracker.checkEstimated();
        boolean urgent = !preview && secsLeft <= 60L;
        String timeStr = (estimated ? "~" : "") + PokeStonksLegendTracker.formatCountdown(secsLeft);

        drawGtsWindowPanel(context, canvasBridge, uiCanvas, 0, 0, panelW, panelH, 8.5f);
        int pillBorder = urgent ? COLOR_RED_URGENT : COLOR_GOLD;
        drawGtsPill(context, canvasBridge, uiCanvas, 4, 4, panelW - 8, 18, 6.0f, COLOR_PILL_DARK, pillBorder);

        context.drawText(tr, "★ Légendaire", 9, 7, COLOR_GOLD, true);
        int tw = tr.getWidth(timeStr);
        context.drawText(tr, timeStr, panelW - 9 - tw, 7, urgent ? COLOR_RED_URGENT : COLOR_WHITE, true);

        float hourProgress = Math.max(0.0f, Math.min(1.0f, 1.0f - (secsLeft / 3600.0f)));
        drawProgressBar(context, 9, 17, panelW - 18, 2, hourProgress, urgent ? COLOR_RED_URGENT : COLOR_GOLD);
    }

    // =========================================================================
    // Module 2 : Légendaires du Biome actuel (LEGENDS)
    // =========================================================================

    private static int[] computeLegendsSize(boolean preview) {
        int panelW = 166;
        ActiveSpawnedLegendary activeSpawn = getActiveLegBridge().readActiveSpawnedLegendary();
        List<LegendEntry> entries = PokeStonksLegendTracker.entries();
        if (entries.isEmpty() && preview) {
            entries = SAMPLE_LEGENDS;
        }
        float globalChance = PokeStonksLegendTracker.globalChance();
        if (entries.isEmpty() && (activeSpawn == null || !activeSpawn.active())) {
            return new int[]{panelW, 30};
        }

        int totalH = 8;
        if (activeSpawn != null && activeSpawn.active()) {
            totalH += 36;
        }
        if (!entries.isEmpty()) {
            int shownCount = Math.min(7, entries.size());
            totalH += 16 + shownCount * 11;
            if (globalChance >= 0.0f || preview) {
                totalH += 12;
            }
        }
        return new int[]{panelW, totalH};
    }

    private static void drawLegendsModule(
            DrawContext context,
            TextRenderer tr,
            HudCanvasBridge canvasBridge,
            Object uiCanvas,
            boolean preview
    ) {
        int[] size = computeLegendsSize(preview);
        int panelW = size[0];
        int totalH = size[1];

        ActiveSpawnedLegendary activeSpawn = getActiveLegBridge().readActiveSpawnedLegendary();
        List<LegendEntry> biomeEntries = PokeStonksLegendTracker.entries();
        boolean usingSample = false;
        if (biomeEntries.isEmpty() && preview) {
            biomeEntries = SAMPLE_LEGENDS;
            usingSample = true;
        }

        float globalChance = usingSample ? 25.0f : PokeStonksLegendTracker.globalChance();
        int players = usingSample ? 36 : PokeStonksLegendTracker.players();

        drawGtsWindowPanel(context, canvasBridge, uiCanvas, 0, 0, panelW, totalH, 9.0f);

        int cy = 4;

        if (activeSpawn != null && activeSpawn.active()) {
            drawGtsPill(context, canvasBridge, uiCanvas, 4, cy, panelW - 8, 33, 6.0f, COLOR_PILL_BG, COLOR_RED_URGENT);
            String legName = activeSpawn.name() != null && !activeSpawn.name().isBlank() ? activeSpawn.name() : "Légendaire actif";
            context.drawText(tr, "⚡ " + truncate(tr, legName, 92), 8, cy + 3, COLOR_GOLD, true);
            if (activeSpawn.despawnTime() != null && !activeSpawn.despawnTime().isBlank()) {
                int dw = tr.getWidth(activeSpawn.despawnTime());
                context.drawText(tr, activeSpawn.despawnTime(), panelW - 9 - dw, cy + 3, COLOR_RED_URGENT, true);
            }
            String region = activeSpawn.region() != null && !activeSpawn.region().isBlank() ? activeSpawn.region() : "En monde";
            context.drawText(tr, truncate(tr, region, panelW - 20), 8, cy + 14, COLOR_SUBTEXT, true);
            drawProgressBar(context, 8, cy + 26, panelW - 16, 3, activeSpawn.hpPercent(), COLOR_GREEN);
            cy += 36;
        }

        if (!biomeEntries.isEmpty()) {
            String biomeTitle = usingSample ? "Océan" : PokeStonksLegendTracker.formattedBiomeName();
            drawGtsPill(context, canvasBridge, uiCanvas, 4, cy, panelW - 8, 14, 4.5f, COLOR_PILL_BG, COLOR_PILL_BORDER);
            drawScaledText(context, tr, "BIOME : " + biomeTitle.toUpperCase(), 8, cy + 4, 0.78f, COLOR_GOLD, true);
            cy += 16;

            float maxPct = 1.0f;
            for (LegendEntry e : biomeEntries) {
                if (e.percent() > maxPct) {
                    maxPct = e.percent();
                }
            }

            int shownCount = Math.min(7, biomeEntries.size());
            for (int i = 0; i < shownCount; i++) {
                LegendEntry entry = biomeEntries.get(i);
                int rarityCol = entry.percent() >= 30.0f ? COLOR_GOLD : (entry.percent() >= 10.0f ? COLOR_WHITE : COLOR_MUTED);
                String pctStr = PokeStonksLegendTracker.formatPercent(entry.percent());
                int pctW = Math.round(tr.getWidth(pctStr) * 0.85f);

                int barW = 28;
                int barX = panelW - 8 - pctW - 4 - barW;
                int maxNameW = barX - 8 - 4;

                drawScaledText(context, tr, truncate(tr, entry.name(), maxNameW), 8, cy + 1, 0.85f, rarityCol, true);
                drawProgressBar(context, barX, cy + 3, barW, 3, entry.percent() / maxPct, rarityCol);
                drawScaledText(context, tr, pctStr, panelW - 8 - pctW, cy + 1, 0.85f, rarityCol, true);
                cy += 11;
            }

            if (globalChance >= 0.0f) {
                String globStr = "Global : " + PokeStonksLegendTracker.formatPercent(globalChance)
                        + (players >= 0 ? " (" + players + " joueurs)" : "");
                drawScaledText(context, tr, globStr, 8, cy + 2, 0.75f, COLOR_SUBTEXT, true);
            }
        }
    }

    // =========================================================================
    // Module 3 : Chrono Géant 60s (BIG_TIMER)
    // =========================================================================

    private static void drawBigTimerModule(
            DrawContext context,
            TextRenderer tr,
            HudCanvasBridge canvasBridge,
            Object uiCanvas,
            boolean preview
    ) {
        long msLeft = preview ? 42000L : PokeStonksLegendTracker.msLeft();
        long secs = Math.max(0L, (long) Math.ceil(msLeft / 1000.0));
        boolean urgent = !preview && secs <= 10L;

        int boxW = 132;
        int boxH = 36;

        drawGtsWindowPanel(context, canvasBridge, uiCanvas, 0, 0, boxW, boxH, 9.0f);
        drawGtsPill(context, canvasBridge, uiCanvas, 4, 4, boxW - 8, boxH - 8, 6.0f, COLOR_PILL_DARK, urgent ? COLOR_RED_URGENT : COLOR_GOLD);

        String caption = "SPAWN LÉGENDAIRE";
        int capW = Math.round(tr.getWidth(caption) * 0.85f);
        drawScaledText(context, tr, caption, (boxW - capW) / 2.0f, 7, 0.85f, COLOR_GOLD, true);

        String chrono = msLeft <= 0L ? "MAINTENANT !" : String.format("%d:%02d", secs / 60L, secs % 60L);
        float scale = msLeft <= 0L ? 1.15f : 1.55f;
        int chW = Math.round(tr.getWidth(chrono) * scale);
        drawScaledText(context, tr, chrono, (boxW - chW) / 2.0f, 17, scale, urgent ? COLOR_RED_URGENT : COLOR_WHITE, true);
    }

    // =========================================================================
    // Module 4 : Missions d'Île (MISSIONS)
    // =========================================================================

    private static List<MissionEntry> getShownMissions(boolean preview) {
        List<MissionEntry> shown = PokeStonksQuestTracker.shownMissions();
        if (shown.isEmpty() && preview && PokeStonksQuestTracker.allMissions().isEmpty()) {
            return SAMPLE_MISSIONS;
        }
        return shown;
    }

    private static List<MissionEntry> getAllMissions(boolean preview) {
        List<MissionEntry> all = PokeStonksQuestTracker.allMissions();
        if (all.isEmpty() && preview) {
            return SAMPLE_MISSIONS;
        }
        return all;
    }

    private static int[] computeMissionsSize(boolean preview) {
        int panelW = 186;
        List<MissionEntry> shown = getShownMissions(preview);
        int maxShown = Math.min(6, shown.size());
        int rowsH = 0;
        if (shown.isEmpty()) {
            rowsH = 20;
        } else {
            for (int i = 0; i < maxShown; i++) {
                rowsH += calculateMissionCardHeight(shown.get(i)) + 3;
            }
            if (shown.size() > maxShown) {
                rowsH += 10;
            }
        }
        int totalH = 38 + rowsH + 4;
        return new int[]{panelW, totalH};
    }

    private static void drawMissionsModule(
            DrawContext context,
            TextRenderer tr,
            HudCanvasBridge canvasBridge,
            Object uiCanvas,
            float screenX,
            float screenY,
            float hudScale,
            boolean preview
    ) {
        int[] size = computeMissionsSize(preview);
        int panelW = size[0];
        int totalH = size[1];

        List<MissionEntry> all = getAllMissions(preview);
        List<MissionEntry> shown = getShownMissions(preview);
        int doneCount = 0;
        for (MissionEntry m : all) {
            if (m.done()) doneCount++;
        }

        drawGtsWindowPanel(context, canvasBridge, uiCanvas, 0, 0, panelW, totalH, 9.0f);

        drawGtsPill(context, canvasBridge, uiCanvas, 4, 4, panelW - 8, 16, 5.5f, COLOR_PILL_BG, COLOR_PILL_BORDER);
        context.drawText(tr, "✦ MISSIONS", 9, 8, COLOR_GOLD, true);

        String countBadge = doneCount + "/" + all.size();
        int cbW = tr.getWidth(countBadge);
        int cbColor = (!all.isEmpty() && doneCount == all.size()) ? COLOR_GREEN : COLOR_WHITE;
        context.drawText(tr, countBadge, panelW - 9 - cbW, 8, cbColor, true);

        renderMissionCategoryTabs(context, tr, 0, 22, panelW, screenX, screenY, hudScale, preview);

        int cy = 36;
        if (shown.isEmpty()) {
            drawGtsPill(context, canvasBridge, uiCanvas, 4, cy, panelW - 8, 18, 5.0f, COLOR_PILL_DARK, COLOR_PILL_BORDER);
            String emptyMsg = all.isEmpty() ? "Aucune mission active" : "Aucune mission dans cet onglet";
            drawScaledText(context, tr, emptyMsg, 9, cy + 5, 0.85f, COLOR_SUBTEXT, true);
            return;
        }

        int maxShown = Math.min(6, shown.size());
        for (int i = 0; i < maxShown; i++) {
            MissionEntry m = shown.get(i);
            int cardH = calculateMissionCardHeight(m);
            drawMissionCard(context, tr, canvasBridge, uiCanvas, m, 4, cy, panelW - 8, cardH);
            cy += cardH + 3;
        }

        if (shown.size() > maxShown) {
            String more = "+" + (shown.size() - maxShown) + " autres missions...";
            drawScaledText(context, tr, more, 8, cy + 1, 0.75f, COLOR_SUBTEXT, true);
        }
    }

    private static void renderMissionCategoryTabs(
            DrawContext context,
            TextRenderer tr,
            int panelX,
            int tabY,
            int panelW,
            float screenX,
            float screenY,
            float hudScale,
            boolean preview
    ) {
        List<MissionCategory> tabs = PokeStonksQuestTracker.availableTabs();
        MissionCategory selected = PokeStonksQuestTracker.selectedCategory();
        if (!preview) {
            PokeStonksQuestTracker.clearTabHitBoxes();
        }

        float scale = 0.62f;
        String[] labels = new String[tabs.size()];
        int totalLabelW = 0;
        for (int i = 0; i < tabs.size(); i++) {
            MissionCategory cat = tabs.get(i);
            int cnt = PokeStonksQuestTracker.countMissions(cat);
            String base = (cat == null) ? "Tout" : cat.label;
            labels[i] = cnt > 0 ? (base + " " + cnt) : base;
            totalLabelW += Math.round(tr.getWidth(labels[i]) * scale) + 6;
        }

        int availW = panelW - 10;
        int extraPerTab = Math.max(0, (availW - totalLabelW - (tabs.size() - 1) * 2) / Math.max(1, tabs.size()));

        int tx = panelX + 5;
        int tabH = 11;
        for (int i = 0; i < tabs.size(); i++) {
            MissionCategory cat = tabs.get(i);
            int textW = Math.round(tr.getWidth(labels[i]) * scale);
            int tabW = textW + 6 + extraPerTab;
            boolean isSel = (cat == selected);
            boolean isEmpty = (cat != null && PokeStonksQuestTracker.countMissions(cat) == 0);

            int bg = isSel ? COLOR_GOLD : COLOR_PILL_DARK;
            int border = isSel ? COLOR_GOLD_BOTTOM : (cat != null ? (cat.color & 0x00FFFFFF) | 0xAA000000 : COLOR_PILL_BORDER);
            context.fill(tx, tabY, tx + tabW, tabY + tabH, bg);
            context.fill(tx, tabY + tabH - 1, tx + tabW, tabY + tabH, border);

            int fg = isSel ? COLOR_GOLD_TEXT_DARK : (isEmpty ? COLOR_MUTED : COLOR_WHITE);
            float textX = tx + (tabW - textW) / 2.0f;
            drawScaledText(context, tr, labels[i], textX, tabY + 2.5f, scale, fg, !isSel);

            if (!preview) {
                int sx1 = Math.round(screenX + tx * hudScale);
                int sy1 = Math.round(screenY + tabY * hudScale);
                int sx2 = Math.round(screenX + (tx + tabW) * hudScale);
                int sy2 = Math.round(screenY + (tabY + tabH) * hudScale);
                PokeStonksQuestTracker.registerTabHitBox(sx1, sy1, sx2, sy2, i);
            }
            tx += tabW + 2;
        }
    }

    private static int calculateMissionCardHeight(MissionEntry m) {
        List<MissionObjective> details = PokeStonksQuestTracker.visibleObjectives(m);
        return 19 + details.size() * 8;
    }

    private static void drawMissionCard(
            DrawContext context,
            TextRenderer tr,
            HudCanvasBridge canvasBridge,
            Object uiCanvas,
            MissionEntry m,
            int x,
            int y,
            int w,
            int h
    ) {
        boolean done = m.done();
        int borderCol = done ? COLOR_GREEN : COLOR_PILL_BORDER;
        drawGtsPill(context, canvasBridge, uiCanvas, x, y, w, h, 5.5f, COLOR_PILL_BG, borderCol);

        int catCol = m.category() != null ? m.category().color : COLOR_GOLD;
        context.fill(x + 4, y + 4, x + 7, y + 11, catCol);

        String rightText = done ? "✓" : (m.max() > 0 ? (m.current() + "/" + m.max()) : Math.round(m.percent() * 100f) + "%");
        int rightW = Math.round(tr.getWidth(rightText) * 0.85f);

        int maxTitleW = w - 16 - rightW - 6;
        drawScaledText(context, tr, truncate(tr, m.title(), maxTitleW), x + 10, y + 4, 0.85f, done ? COLOR_GREEN : COLOR_WHITE, true);
        drawScaledText(context, tr, rightText, x + w - 5 - rightW, y + 4, 0.85f, done ? COLOR_GREEN : COLOR_GOLD, true);

        int oy = y + 13;
        List<MissionObjective> details = PokeStonksQuestTracker.visibleObjectives(m);
        for (MissionObjective obj : details) {
            boolean objDone = obj.done();
            String prefix = objDone ? "✓ " : "• ";
            String objRight = (obj.max() > 0 && details.size() > 1) ? (obj.current() + "/" + obj.max()) : "";
            int objRightW = objRight.isEmpty() ? 0 : Math.round(tr.getWidth(objRight) * 0.72f);

            int maxObjW = w - 16 - objRightW - 4;
            int col = objDone ? COLOR_GREEN : COLOR_SUBTEXT;
            drawScaledText(context, tr, truncate(tr, prefix + obj.text(), maxObjW), x + 10, oy, 0.72f, col, true);
            if (!objRight.isEmpty()) {
                drawScaledText(context, tr, objRight, x + w - 5 - objRightW, oy, 0.72f, col, true);
            }
            oy += 8;
        }

        drawProgressBar(context, x + 6, y + h - 4, w - 12, 2, m.percent(), done ? COLOR_GREEN : COLOR_GOLD);
    }

    // =========================================================================
    // Module 5 : Quêtes du Pass & Palier BattlePass (PASS_QUESTS)
    // =========================================================================

    private static List<PassQuest> getPassQuests(boolean preview) {
        List<PassQuest> q = PokeStonksQuestTracker.passQuests();
        if (q.isEmpty() && preview) {
            return SAMPLE_PASS_QUESTS;
        }
        return q;
    }

    private static List<PassQuest> getActivePassQuests(List<PassQuest> all) {
        List<PassQuest> active = new ArrayList<>();
        for (PassQuest q : all) {
            if (!q.done()) {
                active.add(q);
            }
        }
        return active;
    }

    private static int[] computePassQuestsSize(boolean preview) {
        int panelW = 162;
        List<PassQuest> allQuests = getPassQuests(preview);
        List<PassQuest> activeQuests = getActivePassQuests(allQuests);
        int passLevel = PokeStonksQuestTracker.passLevel();
        if (passLevel < 0 && preview) {
            passLevel = 20;
        }
        boolean expired = !preview && PokeStonksQuestTracker.passExpired();

        int totalH = 24;
        if (passLevel >= 0) {
            totalH += 13;
        }
        if (expired) {
            totalH += 14;
        }
        if (!allQuests.isEmpty() && activeQuests.isEmpty()) {
            totalH += 17;
        } else {
            totalH += activeQuests.size() * 17;
        }
        totalH += 4;
        return new int[]{panelW, totalH};
    }

    private static void drawPassQuestsModule(
            DrawContext context,
            TextRenderer tr,
            HudCanvasBridge canvasBridge,
            Object uiCanvas,
            boolean preview
    ) {
        int[] size = computePassQuestsSize(preview);
        int panelW = size[0];
        int totalH = size[1];

        List<PassQuest> allQuests = getPassQuests(preview);
        List<PassQuest> activeQuests = getActivePassQuests(allQuests);
        int passLevel = PokeStonksQuestTracker.passLevel();
        if (passLevel < 0 && preview) {
            passLevel = 20;
        }
        boolean expired = !preview && PokeStonksQuestTracker.passExpired();

        int doneCount = allQuests.size() - activeQuests.size();
        boolean allDone = !allQuests.isEmpty() && activeQuests.isEmpty();

        drawGtsWindowPanel(context, canvasBridge, uiCanvas, 0, 0, panelW, totalH, 9.0f);

        drawGtsPill(context, canvasBridge, uiCanvas, 4, 4, panelW - 8, 16, 5.5f, COLOR_PILL_BG, allDone ? COLOR_GREEN : COLOR_PILL_BORDER);
        context.drawText(tr, "★ PASS", 8, 8, COLOR_GOLD, true);

        String countStr = doneCount + "/" + allQuests.size();
        int countW = tr.getWidth(countStr);
        context.drawText(tr, countStr, panelW - 8 - countW, 8, allDone ? COLOR_GREEN : COLOR_WHITE, true);

        String resetText = PokeStonksQuestTracker.formatPassResetCountdown();
        if (resetText != null) {
            int rw = Math.round(tr.getWidth(resetText) * 0.75f);
            drawScaledText(context, tr, resetText, panelW - 12 - countW - rw, 9, 0.75f, COLOR_SUBTEXT, true);
        }

        int cy = 22;

        if (passLevel >= 0) {
            int maxLvl = PokeStonksQuestTracker.PASS_MAX_LEVEL;
            int clampedLvl = Math.min(passLevel, maxLvl);
            String tierLabel = "Palier " + clampedLvl + " / " + maxLvl;
            int tlW = Math.round(tr.getWidth(tierLabel) * 0.75f);
            int tierCol = passLevel >= maxLvl ? COLOR_GREEN : COLOR_GOLD;
            drawScaledText(context, tr, tierLabel, 7, cy + 1, 0.75f, tierCol, true);

            int barX = 7 + tlW + 5;
            int barW = panelW - 14 - tlW - 5;
            float tierRatio = Math.min(1.0f, (float) clampedLvl / (float) maxLvl);
            drawProgressBar(context, barX, cy + 3, barW, 3, tierRatio, tierCol);
            cy += 12;
        }

        if (expired) {
            drawGtsPill(context, canvasBridge, uiCanvas, 4, cy, panelW - 8, 12, 4.0f, COLOR_PILL_DARK, COLOR_GOLD);
            drawScaledText(context, tr, "⟳ Nouvelles quêtes : ouvre /pass", 8, cy + 3, 0.72f, COLOR_GOLD, true);
            cy += 14;
        }

        if (allDone) {
            drawGtsPill(context, canvasBridge, uiCanvas, 4, cy, panelW - 8, 15, 4.5f, COLOR_PILL_DARK, COLOR_GREEN);
            drawScaledText(context, tr, "✓ Toutes les quêtes terminées !", 9, cy + 4, 0.76f, COLOR_GREEN, true);
            return;
        }

        for (PassQuest q : activeQuests) {
            drawGtsPill(context, canvasBridge, uiCanvas, 4, cy, panelW - 8, 15, 4.5f, COLOR_PILL_BG, COLOR_PILL_BORDER);

            String rightStr = q.max > 0 ? (q.current + "/" + q.max) : (Math.round(q.percent) + "%");
            int rightW = Math.round(tr.getWidth(rightStr) * 0.78f);

            int maxTitleW = panelW - 20 - rightW - 4;
            drawScaledText(context, tr, truncate(tr, "• " + q.title, maxTitleW), 8, cy + 2, 0.78f, COLOR_WHITE, true);
            drawScaledText(context, tr, rightStr, panelW - 8 - rightW, cy + 2, 0.78f, COLOR_GOLD, true);

            drawProgressBar(context, 8, cy + 11, panelW - 16, 2, q.percent / 100.0f, COLOR_GOLD);
            cy += 17;
        }
    }

    // =========================================================================
    // Module 6 : Alerte Quête Terminée (QUEST_ALERT)
    // =========================================================================

    private static int[] computeQuestAlertSize(TextRenderer tr, boolean preview) {
        String title = preview && PokeStonksQuestTracker.alertAge() < 0L ? "Quête terminée !" : PokeStonksQuestTracker.alertTitle();
        String text = preview && PokeStonksQuestTracker.alertAge() < 0L ? "Capturer 10 Pokémon  +150 XP" : PokeStonksQuestTracker.alertText();
        if (title == null) title = "Quête terminée !";
        if (text == null) text = "+150 XP";
        int w = Math.max(150, Math.max(tr.getWidth(title), tr.getWidth(text)) + 24);
        return new int[]{w, 30};
    }

    private static void drawQuestAlertModule(
            DrawContext context,
            TextRenderer tr,
            HudCanvasBridge canvasBridge,
            Object uiCanvas,
            boolean preview
    ) {
        String title = preview && PokeStonksQuestTracker.alertAge() < 0L ? "Quête terminée !" : PokeStonksQuestTracker.alertTitle();
        String text = preview && PokeStonksQuestTracker.alertAge() < 0L ? "Capturer 10 Pokémon  +150 XP" : PokeStonksQuestTracker.alertText();
        if (title == null || text == null) {
            return;
        }

        int[] size = computeQuestAlertSize(tr, preview);
        int w = size[0];
        int h = size[1];

        drawGtsWindowPanel(context, canvasBridge, uiCanvas, 0, 0, w, h, 8.0f);
        drawGtsPill(context, canvasBridge, uiCanvas, 3, 3, w - 6, h - 6, 5.5f, COLOR_PILL_DARK, COLOR_GREEN);

        int tw = tr.getWidth(title);
        context.drawText(tr, title, (w - tw) / 2, 6, COLOR_GREEN, true);
        int subW = Math.round(tr.getWidth(text) * 0.85f);
        drawScaledText(context, tr, text, (w - subW) / 2.0f, 17, 0.85f, COLOR_WHITE, true);
    }

    // =========================================================================
    // Module 7 : Armure équipée & Outil en main avec Durabilité en chiffre (EQUIPMENT)
    // =========================================================================

    private static void drawEquipmentModule(
            DrawContext context,
            TextRenderer tr,
            HudCanvasBridge canvasBridge,
            Object uiCanvas,
            boolean preview
    ) {
        int panelW = 166;
        int panelH = 52;

        EquipmentInfo eq = PokeStonksPlayerTracker.getEquipmentInfo();
        boolean useSample = preview && !eq.hasAnyEquipment();

        drawGtsWindowPanel(context, canvasBridge, uiCanvas, 0, 0, panelW, panelH, 8.5f);

        // --- Ligne 1 : Les 4 pièces d'Armure (Casque, Plastron, Jambières, Bottes) ---
        ItemStack[] sampleArmors = new ItemStack[]{
                new ItemStack(Items.DIAMOND_HELMET),
                new ItemStack(Items.DIAMOND_CHESTPLATE),
                new ItemStack(Items.DIAMOND_LEGGINGS),
                new ItemStack(Items.DIAMOND_BOOTS)
        };
        int[] sampleArmorDura = new int[]{342, 510, 475, 410};
        int[] sampleArmorMax = new int[]{363, 528, 495, 429};
        String[] emptyLabels = new String[]{"Casq.", "Plast.", "Jamb.", "Bott."};

        int cellW = 38;
        int cellH = 21;
        for (int i = 0; i < 4; i++) {
            int cx = 4 + i * (cellW + 2);
            int cy = 4;

            SlotDurabilityEntry slot = (eq.armorSlots().size() > i) ? eq.armorSlots().get(i) : null;
            ItemStack stack = (slot != null) ? slot.stack() : ItemStack.EMPTY;
            boolean damageable = slot != null && slot.damageable();
            int rem = slot != null ? slot.remainingDurability() : 0;
            int max = slot != null ? slot.maxDurability() : 1;
            float ratio = slot != null ? slot.durabilityRatio() : 0.0f;

            if (useSample) {
                stack = sampleArmors[i];
                damageable = true;
                rem = sampleArmorDura[i];
                max = sampleArmorMax[i];
                ratio = (float) rem / (float) max;
            }

            int durColor = getDurabilityColor(ratio);
            int borderCol = stack.isEmpty() ? COLOR_PILL_BORDER : (damageable && ratio < 0.2f ? COLOR_RED_URGENT : COLOR_PILL_BORDER);
            drawGtsPill(context, canvasBridge, uiCanvas, cx, cy, cellW, cellH, 4.5f, COLOR_PILL_DARK, borderCol);

            if (!stack.isEmpty()) {
                drawScaledItem(context, stack, cx + 2, cy + 2, 0.75f);
                String numStr = damageable ? String.valueOf(rem) : "∞";
                int nw = Math.round(tr.getWidth(numStr) * 0.72f);
                drawScaledText(context, tr, numStr, cx + cellW - 3 - nw, cy + 5, 0.72f, damageable ? durColor : COLOR_GOLD, true);
                if (damageable) {
                    drawProgressBar(context, cx + 3, cy + cellH - 4, cellW - 6, 2, ratio, durColor);
                }
            } else {
                int lw = Math.round(tr.getWidth(emptyLabels[i]) * 0.65f);
                drawScaledText(context, tr, emptyLabels[i], cx + (cellW - lw) / 2.0f, cy + 7, 0.65f, 0x779AC5F0, false);
            }
        }

        // --- Ligne 2 : Outil / Objet en main principale (avec durabilité restante en chiffre) ---
        int toolY = 27;
        int toolW = panelW - 8;
        int toolH = 21;

        SlotDurabilityEntry mainSlot = eq.mainHand();
        ItemStack mainStack = (mainSlot != null) ? mainSlot.stack() : ItemStack.EMPTY;
        boolean mainDamageable = mainSlot != null && mainSlot.damageable();
        int mainRem = mainSlot != null ? mainSlot.remainingDurability() : 0;
        int mainMax = mainSlot != null ? mainSlot.maxDurability() : 1;
        float mainRatio = mainSlot != null ? mainSlot.durabilityRatio() : 1.0f;

        if (useSample || (preview && mainStack.isEmpty())) {
            mainStack = new ItemStack(Items.DIAMOND_PICKAXE);
            mainDamageable = true;
            mainRem = 1420;
            mainMax = 1561;
            mainRatio = (float) mainRem / (float) mainMax;
        }

        int toolColor = mainDamageable ? getDurabilityColor(mainRatio) : COLOR_GOLD;
        int toolBorder = (!mainStack.isEmpty() && mainDamageable && mainRatio < 0.2f) ? COLOR_RED_URGENT : COLOR_GOLD;
        drawGtsPill(context, canvasBridge, uiCanvas, 4, toolY, toolW, toolH, 5.5f, COLOR_PILL_BG, toolBorder);

        if (!mainStack.isEmpty()) {
            drawScaledItem(context, mainStack, 7, toolY + 2, 0.85f);

            String itemName = mainStack.getName().getString().replaceAll("(?i)[§&][0-9A-FK-OR]", "").trim();
            String rightDuraStr;
            if (mainDamageable) {
                rightDuraStr = PokeStonksPlayerTracker.formatGroupedNumber(mainRem) + " / " + PokeStonksPlayerTracker.formatGroupedNumber(mainMax);
            } else if (mainStack.getCount() > 1) {
                rightDuraStr = "x" + mainStack.getCount();
            } else {
                rightDuraStr = "En main";
            }

            int rightW = Math.round(tr.getWidth(rightDuraStr) * 0.82f);
            int maxNameW = toolW - 24 - rightW - 8;

            drawScaledText(context, tr, truncate(tr, itemName, maxNameW), 23, toolY + 4, 0.80f, COLOR_WHITE, true);
            drawScaledText(context, tr, rightDuraStr, 4 + toolW - 6 - rightW, toolY + 4, 0.82f, toolColor, true);

            if (mainDamageable) {
                drawProgressBar(context, 23, toolY + toolH - 5, toolW - 29, 2, mainRatio, toolColor);
            } else {
                drawProgressBar(context, 23, toolY + toolH - 5, toolW - 29, 2, 1.0f, COLOR_PILL_BORDER);
            }
        } else {
            drawScaledText(context, tr, "Main principale : Aucun outil", 10, toolY + 7, 0.80f, COLOR_SUBTEXT, true);
        }
    }

    private static int getDurabilityColor(float ratio) {
        if (ratio > 0.50f) return COLOR_GREEN;
        if (ratio > 0.20f) return COLOR_GOLD;
        return COLOR_RED_URGENT;
    }

    private static void drawScaledItem(DrawContext context, ItemStack stack, float x, float y, float scale) {
        context.getMatrices().push();
        context.getMatrices().translate(x, y, 0.0f);
        context.getMatrices().scale(scale, scale, 1.0f);
        context.drawItem(stack, 0, 0);
        context.getMatrices().pop();
    }

    // =========================================================================
    // Module 8 : Barre d'EXP de Dresseur (TRAINER_XP)
    // =========================================================================

    private static void drawTrainerXpModule(
            DrawContext context,
            TextRenderer tr,
            HudCanvasBridge canvasBridge,
            Object uiCanvas,
            boolean preview
    ) {
        int panelW = 162;
        int panelH = 34;

        TrainerXpInfo info = PokeStonksPlayerTracker.getTrainerXpInfo(preview);
        if (info == null) {
            return;
        }

        drawGtsWindowPanel(context, canvasBridge, uiCanvas, 0, 0, panelW, panelH, 8.5f);
        int borderCol = info.isMaxLevel() ? COLOR_GREEN : COLOR_GOLD;
        drawGtsPill(context, canvasBridge, uiCanvas, 4, 4, panelW - 8, panelH - 8, 5.5f, COLOR_PILL_DARK, borderCol);

        // Ligne 1 : ★ Niveau X / 100 (+ Prestige) et % exact du serveur (Niveau / 100 = X%) à droite
        String title = "★ NIV. " + info.level() + " / " + PokeStonksPlayerTracker.TRAINER_MAX_LEVEL;
        if (info.prestige() > 0) {
            title += " [P" + info.prestige() + "]";
        }
        drawScaledText(context, tr, title, 8, 7, 0.78f, COLOR_GOLD, true);

        int clampedPct = Math.max(0, Math.min(100, info.level()));
        String pctText = info.isMaxLevel() ? "100%" : (clampedPct + "%");
        int pw = Math.round(tr.getWidth(pctText) * 0.80f);
        drawScaledText(context, tr, pctText, panelW - 8 - pw, 7, 0.80f, info.isMaxLevel() ? COLOR_GREEN : COLOR_WHITE, true);

        // Ligne 2 : Barre de progression GTS (identique à niveaudresseur.json du serveur : level / 100)
        int barColor = info.isMaxLevel() ? COLOR_GREEN : COLOR_GOLD;
        drawProgressBar(context, 8, 16, panelW - 16, 4, info.globalProgress(), barColor);

        // Ligne 3 : Expérience totale du serveur (${pokeisland_trainer_xp}) + progression sous-niveau
        String detailLeft = "XP : " + PokeStonksPlayerTracker.formatGroupedNumber(info.totalXp());
        drawScaledText(context, tr, detailLeft, 8, 22, 0.68f, COLOR_WHITE, true);

        if (info.isMaxLevel()) {
            String maxRight = "Niveau MAX";
            int mrW = Math.round(tr.getWidth(maxRight) * 0.65f);
            drawScaledText(context, tr, maxRight, panelW - 8 - mrW, 22.5f, 0.65f, COLOR_GREEN, true);
        } else if (info.xpNeededForLevel() > 0L) {
            String nextRight = "Suiv: " + PokeStonksPlayerTracker.formatGroupedNumber(info.xpIntoLevel())
                    + "/" + PokeStonksPlayerTracker.formatGroupedNumber(info.xpNeededForLevel());
            int nrW = Math.round(tr.getWidth(nextRight) * 0.64f);
            drawScaledText(context, tr, nextRight, panelW - 8 - nrW, 22.5f, 0.64f, COLOR_SUBTEXT, true);
        }
    }

    // =========================================================================
    // Module 9 : Pourcentage du Pokédex du Serveur (POKEDEX)
    // =========================================================================

    private static void drawPokedexModule(
            DrawContext context,
            TextRenderer tr,
            HudCanvasBridge canvasBridge,
            Object uiCanvas,
            boolean preview
    ) {
        int panelW = 162;
        int panelH = 34;

        PokedexInfo dex = PokeStonksPlayerTracker.getPokedexInfo(preview);
        boolean completed = dex.percent() >= 99.95;

        drawGtsWindowPanel(context, canvasBridge, uiCanvas, 0, 0, panelW, panelH, 8.5f);
        drawGtsPill(context, canvasBridge, uiCanvas, 4, 4, panelW - 8, panelH - 8, 5.5f, COLOR_PILL_DARK, completed ? COLOR_GREEN : COLOR_PILL_BORDER);

        // Ligne 1 : ✦ POKÉDEX SERVEUR et Pourcentage exact du serveur (${pokeisland_pokedex_percent}%) à droite
        drawScaledText(context, tr, "✦ POKÉDEX SERVEUR", 8, 7, 0.78f, COLOR_GOLD, true);

        String pctStr = dex.formattedPercent();
        int pw = Math.round(tr.getWidth(pctStr) * 0.82f);
        drawScaledText(context, tr, pctStr, panelW - 8 - pw, 7, 0.82f, completed ? COLOR_GREEN : COLOR_GOLD, true);

        // Ligne 2 : Barre de progression GTS (basée sur SyncedPlayerData.pokedexPercent())
        drawProgressBar(context, 8, 16, panelW - 16, 4, (float) (dex.percent() / 100.0), completed ? COLOR_GREEN : COLOR_GOLD);

        // Ligne 3 : Capturés : XXX / Total serveur & Restants : YYY
        String caughtStr = "Capturés : " + dex.caughtCount() + " / " + dex.totalCount();
        drawScaledText(context, tr, caughtStr, 8, 22, 0.68f, COLOR_WHITE, true);

        int remaining = Math.max(0, dex.totalCount() - dex.caughtCount());
        String remStr = "Reste : " + remaining;
        int rw = Math.round(tr.getWidth(remStr) * 0.68f);
        drawScaledText(context, tr, remStr, panelW - 8 - rw, 22, 0.68f, COLOR_SUBTEXT, true);
    }

    // =========================================================================
    // Module 10 : Chasse aux Pokémon avec encadrés qui défilent (POKE_HUNT)
    // =========================================================================

    private static void drawPokeHuntModule(
            DrawContext context,
            TextRenderer tr,
            HudCanvasBridge canvasBridge,
            Object uiCanvas,
            float screenX,
            float screenY,
            float hudScale,
            boolean preview
    ) {
        int panelW = 168;
        int panelH = 58;

        HuntInfo hunt = PokeStonksPlayerTracker.getHuntInfo(preview);
        List<HuntEntry> entries = hunt.entries();

        drawGtsWindowPanel(context, canvasBridge, uiCanvas, 0, 0, panelW, panelH, 8.5f);

        // En-tête GTS : ✦ CHASSE POKÉMON + Timer de reset à droite
        drawGtsPill(context, canvasBridge, uiCanvas, 4, 4, panelW - 8, 14, 5.0f, COLOR_PILL_BG, COLOR_PILL_BORDER);
        drawScaledText(context, tr, "✦ CHASSE POKÉMON", 8, 7.5f, 0.76f, COLOR_GOLD, true);

        if (hunt.resetTimer() != null && !hunt.resetTimer().isEmpty()) {
            String tStr = hunt.resetTimer();
            int tw = Math.round(tr.getWidth(tStr) * 0.72f);
            drawScaledText(context, tr, tStr, panelW - 8 - tw, 7.5f, 0.72f, COLOR_SUBTEXT, true);
        }

        if (entries.isEmpty()) {
            drawGtsPill(context, canvasBridge, uiCanvas, 4, 20, panelW - 8, 34, 5.0f, COLOR_PILL_DARK, COLOR_PILL_BORDER);
            drawScaledText(context, tr, "Aucune chasse active", 10, 33, 0.78f, COLOR_SUBTEXT, true);
            return;
        }

        // Zone de défilement horizontale avec scissor clipping
        int viewX = 4;
        int viewY = 20;
        int viewW = panelW - 8;
        int viewH = 34;

        int clipX1 = Math.round(screenX + viewX * hudScale);
        int clipY1 = Math.round(screenY + viewY * hudScale);
        int clipX2 = Math.round(screenX + (viewX + viewW) * hudScale);
        int clipY2 = Math.round(screenY + (viewY + viewH) * hudScale);

        int cardW = 52;
        int cardH = 33;
        int gap = 3;
        int stride = cardW + gap;
        int totalLoopW = entries.size() * stride;

        boolean shouldScroll = totalLoopW > viewW;
        float scrollOffset = shouldScroll
                ? (((System.currentTimeMillis() % 600000L) / 1000.0f) * 20.0f) % totalLoopW
                : 0.0f;

        context.enableScissor(clipX1, clipY1, clipX2, clipY2);

        int passes = shouldScroll ? 2 : 1;
        for (int pass = 0; pass < passes; pass++) {
            for (int i = 0; i < entries.size(); i++) {
                float fx = viewX + i * stride - scrollOffset + pass * totalLoopW;
                if (fx + cardW < viewX - 2 || fx > viewX + viewW + 2) {
                    continue;
                }
                int cx = Math.round(fx);
                int cy = viewY;
                HuntEntry entry = entries.get(i);

                drawGtsPill(context, canvasBridge, uiCanvas, cx, cy, cardW, cardH, 4.5f, COLOR_PILL_DARK, entry.rarityColor());

                // Sprite du Pokémon centré en haut de l'encadré
                if (entry.icon() != null && !entry.icon().isEmpty()) {
                    drawScaledItem(context, entry.icon(), cx + (cardW - 14.0f) / 2.0f, cy + 1.5f, 0.85f);
                }

                // Nom du Pokémon centré
                String name = truncate(tr, entry.displayName(), cardW - 4);
                int nw = Math.round(tr.getWidth(name) * 0.64f);
                drawScaledText(context, tr, name, cx + (cardW - nw) / 2.0f, cy + 17.5f, 0.64f, COLOR_WHITE, true);

                // Rareté centrée en bas
                String rar = truncate(tr, entry.rarity(), cardW - 4);
                int rw = Math.round(tr.getWidth(rar) * 0.56f);
                drawScaledText(context, tr, rar, cx + (cardW - rw) / 2.0f, cy + 25.0f, 0.56f, entry.rarityColor(), true);
            }
        }

        context.disableScissor();
    }

    // =========================================================================
    // Module 11 : FPS & CPS (FPS_CPS)
    // =========================================================================

    private static void drawFpsCpsModule(
            DrawContext context,
            TextRenderer tr,
            HudCanvasBridge canvasBridge,
            Object uiCanvas,
            boolean preview
    ) {
        int panelW = 136;
        int panelH = 22;

        int fps = PokeStonksPlayerTracker.getFps();
        int lmb = preview ? 8 : PokeStonksPlayerTracker.getLeftCps();
        int rmb = preview ? 4 : PokeStonksPlayerTracker.getRightCps();

        drawGtsWindowPanel(context, canvasBridge, uiCanvas, 0, 0, panelW, panelH, 7.0f);
        drawGtsPill(context, canvasBridge, uiCanvas, 3, 3, panelW - 6, panelH - 6, 4.5f, COLOR_PILL_DARK, COLOR_PILL_BORDER);

        int fpsCol = fps >= 60 ? COLOR_GREEN : (fps >= 30 ? COLOR_GOLD : COLOR_RED_URGENT);
        String fpsLabel = "FPS ";
        String fpsVal = String.valueOf(fps);
        drawScaledText(context, tr, fpsLabel, 8, 7.5f, 0.78f, COLOR_SUBTEXT, true);
        int flW = Math.round(tr.getWidth(fpsLabel) * 0.78f);
        drawScaledText(context, tr, fpsVal, 8 + flW, 7.5f, 0.80f, fpsCol, true);

        // Séparateur vertical subtil
        int sepX = 62;
        context.fill(sepX, 6, sepX + 1, panelH - 6, COLOR_PILL_BORDER);

        // CPS (Clic Gauche | Clic Droit)
        String cpsLabel = "CPS ";
        String cpsVal = lmb + " | " + rmb;
        drawScaledText(context, tr, cpsLabel, sepX + 6, 7.5f, 0.78f, COLOR_SUBTEXT, true);
        int clW = Math.round(tr.getWidth(cpsLabel) * 0.78f);
        drawScaledText(context, tr, cpsVal, sepX + 6 + clW, 7.5f, 0.80f, COLOR_GOLD, true);
    }

    // =========================================================================
    // Module 13 : Suivi Éclosion d'Œufs Cobbreeding (EGG_HATCH)
    // =========================================================================

    private static int[] computeEggHatchSize(boolean preview) {
        List<EggEntry> eggs = PokeStonksEggTracker.getEggs(preview);
        int count = Math.max(1, Math.min(6, eggs.size()));
        return new int[]{168, 22 + count * 21};
    }

    private static void drawEggHatchModule(
            DrawContext context,
            TextRenderer tr,
            HudCanvasBridge canvasBridge,
            Object uiCanvas,
            boolean preview
    ) {
        List<EggEntry> eggs = PokeStonksEggTracker.getEggs(preview);
        int count = Math.min(6, eggs.size());
        if (count == 0) {
            return;
        }
        int panelW = 168;
        int panelH = 22 + count * 21;

        drawGtsWindowPanel(context, canvasBridge, uiCanvas, 0, 0, panelW, panelH, 8.5f);
        drawGtsPill(context, canvasBridge, uiCanvas, 4, 4, panelW - 8, 15, 5.0f, COLOR_PILL_BG, COLOR_GOLD);

        context.getMatrices().push();
        context.getMatrices().translate(7.5f, 6.0f, 0.0f);
        context.getMatrices().scale(0.68f, 0.68f, 1.0f);
        context.drawItem(new ItemStack(Items.EGG), 0, 0);
        context.getMatrices().pop();

        drawScaledText(context, tr, "ÉCLOSION D'ŒUFS", 20, 8, 0.78f, COLOR_GOLD, true);
        String countStr = eggs.size() + (eggs.size() > 1 ? " œufs" : " œuf");
        int cw = Math.round(tr.getWidth(countStr) * 0.72f);
        drawScaledText(context, tr, countStr, panelW - 8 - cw, 8.5f, 0.72f, COLOR_WHITE, true);

        int ry = 21;
        for (int i = 0; i < count; i++) {
            EggEntry egg = eggs.get(i);
            int borderCol = egg.ready() ? COLOR_GREEN : (egg.progress() >= 0.85f ? COLOR_GOLD : COLOR_PILL_BORDER);
            drawGtsPill(context, canvasBridge, uiCanvas, 4, ry, panelW - 8, 19, 4.5f, COLOR_PILL_DARK, borderCol);

            context.getMatrices().push();
            context.getMatrices().translate(7.0f, ry + 2.5f, 0.0f);
            context.getMatrices().scale(0.78f, 0.78f, 1.0f);
            context.drawItem(egg.icon(), 0, 0);
            context.getMatrices().pop();

            String rightTxt = egg.progressText() + " · " + egg.percentText();
            int rw = Math.round(tr.getWidth(rightTxt) * 0.68f);
            int nameMaxW = panelW - 24 - rw - 8;
            String name = truncate(tr, egg.displayName(), nameMaxW);
            drawScaledText(context, tr, name, 22, ry + 3.5f, 0.75f, egg.ready() ? COLOR_GREEN : COLOR_WHITE, true);
            drawScaledText(context, tr, rightTxt, panelW - 8 - rw, ry + 4.0f, 0.68f, egg.ready() ? COLOR_GREEN : COLOR_GOLD, true);

            int barCol = egg.ready() || egg.progress() >= 0.90f ? COLOR_GREEN : COLOR_GOLD;
            drawProgressBar(context, 22, ry + 13, panelW - 30, 3, egg.progress(), barCol);
            ry += 21;
        }
    }

    // =========================================================================
    // Module 14 : Détecteur Alerte Shiny / Légendaire / Chasse (RADAR_ALERT)
    // =========================================================================

    private static int[] computeRadarAlertSize(boolean preview) {
        List<ActiveRadarAlert> alerts = PokeStonksRadarAlertTracker.getActiveAlerts();
        int count = (!alerts.isEmpty()) ? Math.min(3, alerts.size()) : (preview ? 1 : 0);
        if (count <= 0) {
            return new int[]{196, 34};
        }
        return new int[]{196, count * 34 + (count - 1) * 3};
    }

    private static void drawRadarAlertModule(
            DrawContext context,
            TextRenderer tr,
            HudCanvasBridge canvasBridge,
            Object uiCanvas,
            boolean preview
    ) {
        List<ActiveRadarAlert> alerts = PokeStonksRadarAlertTracker.getActiveAlerts();
        boolean useSample = alerts.isEmpty() && preview;
        int count = useSample ? 1 : Math.min(3, alerts.size());
        if (count == 0) {
            return;
        }

        MinecraftClient client = MinecraftClient.getInstance();
        float pulse = 0.65f + 0.35f * (float) Math.sin((System.currentTimeMillis() % 1000L) / 1000.0 * Math.PI * 2.0);
        int panelW = 196;
        int cardH = 34;

        for (int i = 0; i < count; i++) {
            ActiveRadarAlert al = useSample
                    ? new ActiveRadarAlert(
                    null, AlertType.SHINY, "✦ SHINY DÉTECTÉ !", "Dracaufeu",
                    "✦ SHINY · Niv. 45", 0xFFFFE74B,
                    PokeStonksPlayerTracker.resolveSpeciesIcon("charizard"),
                    124.0, 68.0, -210.0, System.currentTimeMillis(), System.currentTimeMillis())
                    : alerts.get(i);

            int yOff = i * (cardH + 3);
            int accent = al.accentColor();
            int pulseAlpha = 140 + Math.round(115 * pulse);
            int pulseBorder = (pulseAlpha << 24) | (accent & 0x00FFFFFF);

            drawGtsWindowPanel(context, canvasBridge, uiCanvas, 0, yOff, panelW, cardH, 8.0f);
            drawGtsPill(context, canvasBridge, uiCanvas, 3, yOff + 3, panelW - 6, cardH - 6, 5.5f, COLOR_PILL_DARK, pulseBorder);

            // Cadre sprite à gauche
            int glowBg = (Math.round(70 * pulse) << 24) | (accent & 0x00FFFFFF);
            context.fill(6, yOff + 6, 28, yOff + 28, 0xCC061326);
            context.fill(6, yOff + 6, 28, yOff + 28, glowBg);
            drawRectBorder(context, 6, yOff + 6, 22, 22, accent);

            if (al.icon() != null && !al.icon().isEmpty()) {
                context.getMatrices().push();
                context.getMatrices().translate(7.5f, yOff + 7.5f, 0.0f);
                context.getMatrices().scale(1.18f, 1.18f, 1.0f);
                context.drawItem(al.icon(), 0, 0);
                context.getMatrices().pop();
            }

            // Calcul distance & direction par rapport au joueur
            String dirDist = "";
            if (useSample) {
                dirDist = "NE · 38m";
            } else if (client != null && client.player != null) {
                double dx = al.x() - client.player.getX();
                double dz = al.z() - client.player.getZ();
                int dist = (int) Math.round(Math.hypot(dx, dz));
                dirDist = PokeStonksRadarAlertTracker.formatRelativeDirection(dx, dz) + " · " + dist + "m";
            }

            int ddw = Math.round(tr.getWidth(dirDist) * 0.74f);
            drawScaledText(context, tr, dirDist, panelW - 8 - ddw, yOff + 7, 0.74f, COLOR_GOLD, true);
            drawScaledText(context, tr, truncate(tr, al.header(), panelW - 44 - ddw), 32, yOff + 7, 0.76f, accent, true);

            String posStr = Math.round(al.x()) + ", " + Math.round(al.y()) + ", " + Math.round(al.z());
            int pw = Math.round(tr.getWidth(posStr) * 0.68f);
            drawScaledText(context, tr, posStr, panelW - 8 - pw, yOff + 19, 0.68f, COLOR_SUBTEXT, true);
            drawScaledText(context, tr, truncate(tr, al.name(), panelW - 44 - pw), 32, yOff + 18, 0.80f, COLOR_WHITE, true);
        }
    }

    // =========================================================================
    // Module 14b : Alerte Cristaux de Raid (RAID_ALERT)
    // =========================================================================

    private static int[] computeRaidAlertSize(boolean preview) {
        List<ActiveRaidAlert> alerts = PokeStonksRaidAlertTracker.getActiveAlerts();
        int count = (!alerts.isEmpty()) ? Math.min(3, alerts.size()) : (preview ? 1 : 0);
        if (count <= 0) {
            return new int[]{214, 42};
        }
        return new int[]{214, count * 42 + (count - 1) * 3};
    }

    private static void drawRaidAlertModule(
            DrawContext context,
            TextRenderer tr,
            HudCanvasBridge canvasBridge,
            Object uiCanvas,
            boolean preview
    ) {
        List<ActiveRaidAlert> alerts = PokeStonksRaidAlertTracker.getActiveAlerts();
        boolean useSample = alerts.isEmpty() && preview;
        int count = useSample ? 1 : Math.min(3, alerts.size());
        if (count == 0) {
            return;
        }

        MinecraftClient client = MinecraftClient.getInstance();
        float pulse = 0.65f + 0.35f * (float) Math.sin((System.currentTimeMillis() % 1000L) / 1000.0 * Math.PI * 2.0);
        int panelW = 214;
        int cardH = 42;

        for (int i = 0; i < count; i++) {
            RaidCrystalMarker rc = useSample
                    ? new RaidCrystalMarker(
                    124, 68, -210, 5, "T5", "★★★★★",
                    "Feu", 0xFFFB923C, MapRaidCrystalTracker.colorForTier(5),
                    true, false, 1, "Dracaufeu",
                    PokeStonksPlayerTracker.resolveSpeciesIcon("charizard"), true)
                    : alerts.get(i).marker();

            int yOff = i * (cardH + 3);
            boolean priority = PokeStonksRaidAlertTracker.isPriorityBossRaid(rc);
            int accent = priority
                    ? (((System.currentTimeMillis() / 320L) % 2L == 0L) ? 0xFFFFD700 : 0xFFE879F9)
                    : rc.tierColor();
            int pulseAlpha = 140 + Math.round(115 * pulse);
            int pulseBorder = (pulseAlpha << 24) | (accent & 0x00FFFFFF);

            drawGtsWindowPanel(context, canvasBridge, uiCanvas, 0, yOff, panelW, cardH, 8.0f);
            drawGtsPill(context, canvasBridge, uiCanvas, 3, yOff + 3, panelW - 6, cardH - 6, 5.5f, COLOR_PILL_DARK, pulseBorder);

            // Cadre sprite du Boss (ou cristal améthyste par défaut)
            int glowBg = (Math.round(70 * pulse) << 24) | (accent & 0x00FFFFFF);
            context.fill(6, yOff + 8, 32, yOff + 34, 0xCC061326);
            context.fill(6, yOff + 8, 32, yOff + 34, glowBg);
            drawRectBorder(context, 6, yOff + 8, 26, 26, accent);

            ItemStack icon = (rc.bossIcon() != null && !rc.bossIcon().isEmpty())
                    ? rc.bossIcon()
                    : new ItemStack(Items.AMETHYST_SHARD);
            context.getMatrices().push();
            context.getMatrices().translate(8.5f, yOff + 10.5f, 0.0f);
            context.getMatrices().scale(1.30f, 1.30f, 1.0f);
            context.drawItem(icon, 0, 0);
            context.getMatrices().pop();

            // Direction et distance temps réel
            String dirDist = "";
            if (useSample) {
                dirDist = "NE · 42m";
            } else if (client != null && client.player != null) {
                double dx = (rc.x() + 0.5) - client.player.getX();
                double dz = (rc.z() + 0.5) - client.player.getZ();
                int dist = (int) Math.round(Math.hypot(dx, dz));
                dirDist = PokeStonksRadarAlertTracker.formatRelativeDirection(dx, dz) + " · " + dist + "m";
            }

            // Ligne 1 : Tier + Étoiles à gauche, Direction · Distance à droite
            String header = (priority ? "★ RAID " : "◆ RAID ") + rc.tierLabel() + (priority ? " PRIORITAIRE" : " " + rc.stars());
            int ddw = Math.round(tr.getWidth(dirDist) * 0.74f);
            drawScaledText(context, tr, dirDist, panelW - 8 - ddw, yOff + 6, 0.74f, COLOR_GOLD, true);
            drawScaledText(context, tr, truncate(tr, header, panelW - 46 - ddw), 36, yOff + 6, 0.75f, accent, true);

            // Ligne 2 : Nom du Pokémon Boss + Coordonnées
            String bossLabel = (rc.bossName() != null && !rc.bossName().isBlank())
                    ? rc.bossName()
                    : "Cristal de Raid";
            String posStr = rc.x() + ", " + rc.y() + ", " + rc.z();
            int pw = Math.round(tr.getWidth(posStr) * 0.66f);
            drawScaledText(context, tr, posStr, panelW - 8 - pw, yOff + 18, 0.66f, COLOR_SUBTEXT, true);
            drawScaledText(context, tr, truncate(tr, bossLabel, panelW - 46 - pw), 36, yOff + 17, 0.80f, COLOR_WHITE, true);

            // Ligne 3 : Type élémentaire · Statut · Joueurs
            String statusTxt = rc.atMaxClears() ? "Complet" : (rc.active() ? "Actif" : "Inactif");
            StringBuilder details = new StringBuilder();
            if (rc.raidTypeName() != null && !rc.raidTypeName().isBlank()) {
                details.append("Type: ").append(rc.raidTypeName()).append(" · ");
            }
            details.append(statusTxt);
            if (rc.playerCount() > 0) {
                details.append(" · ").append(rc.playerCount()).append(rc.playerCount() > 1 ? " joueurs" : " joueur");
            }
            int detailColor = rc.atMaxClears() ? COLOR_RED_URGENT
                    : (rc.raidTypeName() != null && !rc.raidTypeName().isBlank() ? rc.typeColor() : COLOR_SUBTEXT);
            drawScaledText(context, tr, truncate(tr, details.toString(), panelW - 44), 36, yOff + 29, 0.70f, detailColor, true);
        }
    }

    // =========================================================================
    // Module 15 : Alerte Évolution prête (EVO_ALERT)
    // =========================================================================

    private static int[] computeEvoAlertSize(boolean preview) {
        List<ReadyEvolution> list = PokeStonksEvolutionTracker.getReadyEvolutions(preview);
        int count = Math.max(1, Math.min(3, list.size()));
        return new int[]{192, 22 + count * 22};
    }

    private static void drawEvoAlertModule(
            DrawContext context,
            TextRenderer tr,
            HudCanvasBridge canvasBridge,
            Object uiCanvas,
            boolean preview
    ) {
        List<ReadyEvolution> list = PokeStonksEvolutionTracker.getReadyEvolutions(preview);
        int count = Math.min(3, list.size());
        if (count == 0) {
            return;
        }

        int panelW = 192;
        int panelH = 22 + count * 22;
        float pulse = 0.65f + 0.35f * (float) Math.sin((System.currentTimeMillis() % 1000L) / 1000.0 * Math.PI * 2.0);
        int pulseAlpha = 140 + Math.round(115 * pulse);
        int pulseGreen = (pulseAlpha << 24) | (COLOR_GREEN & 0x00FFFFFF);

        drawGtsWindowPanel(context, canvasBridge, uiCanvas, 0, 0, panelW, panelH, 8.5f);
        drawGtsPill(context, canvasBridge, uiCanvas, 4, 4, panelW - 8, 15, 5.0f, COLOR_PILL_BG, pulseGreen);

        drawScaledText(context, tr, "▲ ÉVOLUTION PRÊTE !", 8, 8, 0.78f, COLOR_GREEN, true);
        String countStr = list.size() + (list.size() > 1 ? " prêtes" : " prête");
        int cw = Math.round(tr.getWidth(countStr) * 0.72f);
        drawScaledText(context, tr, countStr, panelW - 8 - cw, 8.5f, 0.72f, COLOR_GOLD, true);

        int ry = 21;
        for (int i = 0; i < count; i++) {
            ReadyEvolution evo = list.get(i);
            drawGtsPill(context, canvasBridge, uiCanvas, 4, ry, panelW - 8, 20, 4.5f, COLOR_PILL_DARK, pulseGreen);

            if (evo.currentIcon() != null && !evo.currentIcon().isEmpty()) {
                drawScaledItem(context, evo.currentIcon(), 7.0f, ry + 3.0f, 0.82f);
            }

            int curCol = evo.shiny() ? COLOR_GOLD : COLOR_WHITE;
            String curTxt = truncate(tr, evo.currentName(), 68);
            drawScaledText(context, tr, curTxt, 23, ry + 7.0f, 0.72f, curCol, true);

            drawScaledText(context, tr, "→", 79, ry + 6.5f, 0.80f, COLOR_GREEN, true);

            if (evo.targetIcon() != null && !evo.targetIcon().isEmpty()) {
                drawScaledItem(context, evo.targetIcon(), 88.0f, ry + 3.0f, 0.82f);
            }

            String tgtBase = evo.targetName() + (evo.optionCount() > 1 ? " (+" + (evo.optionCount() - 1) + ")" : "");
            String tgtTxt = truncate(tr, tgtBase, panelW - 110);
            drawScaledText(context, tr, tgtTxt, 105, ry + 7.0f, 0.72f, COLOR_GREEN, true);

            ry += 22;
        }
    }

    // =========================================================================
    // Module 16 : Argent du Serveur (MONEY)
    // =========================================================================

    private static int[] computeMoneySize(boolean preview) {
        MoneyInfo info = PokeStonksPlayerTracker.getMoneyInfo(preview);
        return new int[]{info.gemsBalance() > 0.5 ? 162 : 140, 24};
    }

    private static void drawMoneyModule(
            DrawContext context,
            TextRenderer tr,
            HudCanvasBridge canvasBridge,
            Object uiCanvas,
            boolean preview
    ) {
        MoneyInfo info = PokeStonksPlayerTracker.getMoneyInfo(preview);
        boolean showGems = info.gemsBalance() > 0.5;
        int panelW = showGems ? 162 : 140;
        int panelH = 24;

        drawGtsWindowPanel(context, canvasBridge, uiCanvas, 0, 0, panelW, panelH, 7.5f);
        drawGtsPill(context, canvasBridge, uiCanvas, 3, 3, panelW - 6, panelH - 6, 5.0f, COLOR_PILL_DARK, COLOR_GOLD);

        drawScaledItem(context, new ItemStack(Items.GOLD_INGOT), 6.0f, 5.0f, 0.80f);

        String balStr = info.formattedBalance();
        if (showGems) {
            String gemsStr = "◆ " + PokeStonksPlayerTracker.formatGroupedNumber(Math.round(info.gemsBalance()));
            int gw = Math.round(tr.getWidth(gemsStr) * 0.72f);
            drawScaledText(context, tr, gemsStr, panelW - 8 - gw, 8.5f, 0.72f, 0xFF38BDF8, true);
            drawScaledText(context, tr, truncate(tr, balStr, panelW - 32 - gw), 22, 8.0f, 0.80f, COLOR_GOLD, true);
        } else {
            drawScaledText(context, tr, truncate(tr, balStr, panelW - 28), 22, 8.0f, 0.82f, COLOR_GOLD, true);
        }
    }

    // =========================================================================
    // Module 17 : Sélecteur d'équipe Pokémon GTS (PARTY_SELECTOR)
    // =========================================================================

    private static int[] computePartySelectorSize(boolean preview) {
        PartySnapshot snap = PokeStonksPartyTracker.getSnapshot(preview);
        int count = Math.max(1, Math.min(6, snap.members().size()));
        if (GtsConfig.get().partySelectorHorizontal) {
            return new int[]{8 + count * 54 + (count - 1) * 2, 50};
        }
        return new int[]{134, 8 + count * 25 + (count - 1) * 2};
    }

    private static void drawPartySelectorModule(
            DrawContext context,
            TextRenderer tr,
            HudCanvasBridge canvasBridge,
            Object uiCanvas,
            boolean preview
    ) {
        PartySnapshot snap = PokeStonksPartyTracker.getSnapshot(preview);
        List<PartyMember> members = snap.members();
        if (members.isEmpty()) {
            return;
        }
        int count = Math.min(6, members.size());
        boolean horizontal = GtsConfig.get().partySelectorHorizontal;
        int[] size = computePartySelectorSize(preview);
        int panelW = size[0];
        int panelH = size[1];

        drawGtsWindowPanel(context, canvasBridge, uiCanvas, 0, 0, panelW, panelH, 8.5f);

        for (int i = 0; i < count; i++) {
            PartyMember m = members.get(i);
            boolean selected = (m.slotIndex() == snap.selectedSlot());

            int borderCol = selected
                    ? COLOR_GOLD
                    : (m.fainted() ? COLOR_RED_URGENT : (m.sentOut() ? COLOR_GREEN : COLOR_PILL_BORDER));
            int bgCol = selected ? 0xEB15549E : COLOR_PILL_DARK;

            if (horizontal) {
                int cx = 4 + i * 56;
                int cy = 4;
                int cw = 54;
                int ch = 42;
                drawGtsPill(context, canvasBridge, uiCanvas, cx, cy, cw, ch, 5.0f, bgCol, borderCol);

                if (selected) {
                    context.fill(cx + 3, cy + 2, cx + cw - 3, cy + 3, COLOR_GOLD);
                }

                if (m.icon() != null && !m.icon().isEmpty()) {
                    drawScaledItem(context, m.icon(), cx + (cw - 14.4f) / 2.0f, cy + 3.5f, 0.90f);
                }

                if (m.shiny()) {
                    drawScaledText(context, tr, "✦", cx + 4, cy + 4, 0.65f, COLOR_GOLD, true);
                }
                if (m.sentOut()) {
                    drawScaledText(context, tr, "★", cx + cw - 9, cy + 4, 0.65f, COLOR_GREEN, true);
                } else if (!m.statusTag().isEmpty()) {
                    drawScaledText(context, tr, m.statusTag(), cx + cw - 15, cy + 4, 0.56f, m.statusColor(), true);
                }

                String lvlStr = "N." + m.level();
                int lw = Math.round(tr.getWidth(lvlStr) * 0.60f);
                drawScaledText(context, tr, lvlStr, cx + cw - 3 - lw, cy + 16.5f, 0.60f, COLOR_GOLD, true);

                String nm = truncate(tr, m.name(), cw - 8);
                int nw = Math.round(tr.getWidth(nm) * 0.65f);
                drawScaledText(context, tr, nm, cx + (cw - nw) / 2.0f, cy + 24.5f, 0.65f, m.fainted() ? COLOR_RED_URGENT : COLOR_WHITE, true);

                int hpCol = m.fainted() ? COLOR_RED_URGENT : getDurabilityColor(m.hpRatio());
                drawProgressBar(context, cx + 4, cy + ch - 6, cw - 8, 3, m.hpRatio(), hpCol);
            } else {
                int cx = 4;
                int cy = 4 + i * 27;
                int cw = panelW - 8;
                int ch = 25;
                drawGtsPill(context, canvasBridge, uiCanvas, cx, cy, cw, ch, 5.0f, bgCol, borderCol);

                if (selected) {
                    context.fill(cx + 2, cy + 4, cx + 4, cy + ch - 4, COLOR_GOLD);
                }

                if (m.icon() != null && !m.icon().isEmpty()) {
                    drawScaledItem(context, m.icon(), cx + 5.5f, cy + 4.5f, 0.92f);
                }

                String lvlTxt = "Nv." + m.level();
                int lw = Math.round(tr.getWidth(lvlTxt) * 0.68f);
                drawScaledText(context, tr, lvlTxt, cx + cw - 4 - lw, cy + 4.0f, 0.68f, COLOR_GOLD, true);

                String prefix = m.shiny() ? "✦ " : "";
                int nameMaxW = cw - 30 - lw - 12;
                String nm = truncate(tr, prefix + m.name(), nameMaxW);
                int nameCol = m.fainted() ? COLOR_RED_URGENT : (m.shiny() ? COLOR_GOLD : COLOR_WHITE);
                drawScaledText(context, tr, nm, cx + 23, cy + 4.0f, 0.74f, nameCol, true);

                if (!m.genderSymbol().isEmpty()) {
                    int nw = Math.round(tr.getWidth(nm) * 0.74f);
                    drawScaledText(context, tr, m.genderSymbol(), cx + 25 + nw, cy + 4.0f, 0.70f, m.genderColor(), true);
                }

                int hpCol = m.fainted() ? COLOR_RED_URGENT : getDurabilityColor(m.hpRatio());
                String hpTxt = m.fainted() ? "K.O." : (m.hp() + "/" + m.maxHp());
                int hw = Math.round(tr.getWidth(hpTxt) * 0.62f);
                drawScaledText(context, tr, hpTxt, cx + cw - 4 - hw, cy + 14.0f, 0.62f, hpCol, true);

                int barRightPad = hw + 8;
                if (!m.statusTag().isEmpty()) {
                    int sw = Math.round(tr.getWidth(m.statusTag()) * 0.58f);
                    drawScaledText(context, tr, m.statusTag(), cx + cw - 4 - hw - 4 - sw, cy + 14.0f, 0.58f, m.statusColor(), true);
                    barRightPad += sw + 5;
                } else if (m.sentOut()) {
                    drawScaledText(context, tr, "★", cx + cw - 4 - hw - 9, cy + 13.5f, 0.62f, COLOR_GREEN, true);
                    barRightPad += 9;
                }
                drawProgressBar(context, cx + 23, cy + 16, Math.max(18, cw - 25 - barRightPad), 3, m.hpRatio(), hpCol);
            }
        }
    }

    // =========================================================================
    // Module 17b : Messagerie Privée (PRIVATE_MESSAGES)
    // =========================================================================

    private static int[] computePmHudSize(boolean preview) {
        List<PmConversation> convs = PokeStonksPmManager.getConversationsSorted();
        int count = !convs.isEmpty() ? Math.min(3, convs.size()) : (preview ? 2 : 0);
        if (count <= 0) return new int[]{186, 28};
        return new int[]{186, 22 + count * 22 + (count - 1) * 2};
    }

    private static void drawPmHudModule(
            DrawContext context,
            TextRenderer tr,
            HudCanvasBridge canvasBridge,
            Object uiCanvas,
            boolean preview
    ) {
        List<PmConversation> convs = PokeStonksPmManager.getConversationsSorted();
        boolean useSample = convs.isEmpty() && preview;
        int count = useSample ? 2 : Math.min(3, convs.size());
        if (count == 0) return;

        int panelW = 186;
        int panelH = 22 + count * 22 + (count - 1) * 2;
        int unread = useSample ? 1 : PokeStonksPmManager.getTotalUnreadCount();

        drawGtsWindowPanel(context, canvasBridge, uiCanvas, 0, 0, panelW, panelH, 8.0f);
        drawGtsPill(context, canvasBridge, uiCanvas, 4, 4, panelW - 8, 14, 4.5f, COLOR_PILL_BG,
                unread > 0 ? COLOR_GREEN : COLOR_GOLD);

        drawScaledText(context, tr, "✉ MESSAGERIE", 8, 7.5f, 0.74f, COLOR_GOLD, true);
        String rightHeader = unread > 0 ? (unread + " non lu" + (unread > 1 ? "s" : "") + " · [M]") : "[M] Ouvrir";
        int rhw = Math.round(tr.getWidth(rightHeader) * 0.66f);
        drawScaledText(context, tr, rightHeader, panelW - 8 - rhw, 8.0f, 0.66f,
                unread > 0 ? COLOR_GREEN : COLOR_SUBTEXT, true);

        int ry = 20;
        for (int i = 0; i < count; i++) {
            String peer;
            String msg;
            String time;
            boolean isUnread;
            boolean outgoing;
            if (useSample) {
                peer = i == 0 ? "TontonPanda" : "DarkShifter";
                msg = i == 0 ? "Tu es dispo pour trade ?" : "Merci pour la Master Ball !";
                time = i == 0 ? "17:18" : "17:12";
                isUnread = i == 0;
                outgoing = i != 0;
            } else {
                PmConversation c = convs.get(i);
                PmMessage last = c.getLastMessage();
                peer = c.peerName;
                msg = last != null ? last.text() : "";
                time = last != null ? last.timeLabel() : "";
                isUnread = c.unreadCount > 0;
                outgoing = last != null && last.outgoing();
            }

            drawGtsPill(context, canvasBridge, uiCanvas, 4, ry, panelW - 8, 22, 4.5f,
                    COLOR_PILL_DARK, isUnread ? COLOR_GREEN : COLOR_PILL_BORDER);

            int tw = Math.round(tr.getWidth(time) * 0.62f);
            drawScaledText(context, tr, time, panelW - 8 - tw, ry + 3.5f, 0.62f, COLOR_MUTED, true);
            String title = (isUnread ? "● " : "") + peer;
            drawScaledText(context, tr, truncate(tr, title, panelW - 18 - tw),
                    8, ry + 3.0f, 0.74f, isUnread ? COLOR_GREEN : COLOR_WHITE, true);

            String line = (outgoing ? "Moi: " : "") + msg;
            drawScaledText(context, tr, truncate(tr, line, panelW - 16),
                    8, ry + 12.5f, 0.66f, COLOR_SUBTEXT, true);
            ry += 24;
        }
    }

    private static int[] computePmAlertSize(boolean preview) {
        List<PmPopup> popups = PokeStonksPmManager.getActivePopups();
        int count = !popups.isEmpty() ? popups.size() : (preview ? 1 : 0);
        if (count <= 0) return new int[]{246, 26};
        return new int[]{246, count * 26 + (count - 1) * 4};
    }

    private static void drawPmAlertModule(
            DrawContext context,
            TextRenderer tr,
            HudCanvasBridge canvasBridge,
            Object uiCanvas,
            boolean preview
    ) {
        List<PmPopup> popups = PokeStonksPmManager.getActivePopups();
        boolean useSample = popups.isEmpty() && preview;
        int count = useSample ? 1 : popups.size();
        if (count == 0) return;

        int panelW = 246;
        long now = System.currentTimeMillis();
        int border = ((now / 380L) % 2L == 0L) ? COLOR_GREEN : COLOR_GOLD;
        for (int i = 0; i < count; i++) {
            String peer;
            long remainingMs;
            if (useSample) {
                peer = "nohaiko";
                remainingMs = 15_000L;
            } else {
                PmPopup p = popups.get(i);
                peer = p.peerName();
                remainingMs = PokeStonksPmManager.POPUP_DURATION_MS - Math.max(0L, now - p.createdAtMs());
                if (remainingMs <= 0L) continue;
            }

            int ry = i * 30;
            drawGtsWindowPanel(context, canvasBridge, uiCanvas, 0, ry, panelW, 26, 7.0f);
            drawGtsPill(context, canvasBridge, uiCanvas, 4, ry + 4, panelW - 8, 15, 4.5f, COLOR_PILL_BG, border);

            int remSec = (int) Math.ceil(remainingMs / 1000.0);
            String right = remSec + "s · [M]";
            int rw = Math.round(tr.getWidth(right) * 0.64f);
            drawScaledText(context, tr, right, panelW - 8 - rw, ry + 8.5f, 0.64f, COLOR_GOLD, true);

            String msg = "✉ " + peer + " vous a envoyé un nouveau message";
            drawScaledText(context, tr, truncate(tr, msg, panelW - 18 - rw),
                    8, ry + 8.0f, 0.72f, COLOR_WHITE, true);

            float ratio = Math.max(0.0f, Math.min(1.0f, remainingMs / (float) PokeStonksPmManager.POPUP_DURATION_MS));
            int barW = Math.max(2, Math.round((panelW - 12) * ratio));
            context.fill(6, ry + 21, panelW - 6, ry + 23, 0xFF1A2230);
            context.fill(6, ry + 21, 6 + barW, ry + 23, border);
        }
    }

    private static int[] computeGtsAlertsSize(boolean preview) {
        List<GtsDealHit> deals = PokeStonksGtsAlertManager.getActiveDealPopups();
        int count = !deals.isEmpty() ? deals.size() : (preview ? 1 : 0);
        if (count <= 0) return new int[]{240, 26};
        return new int[]{240, count * 26 + (count - 1) * 4};
    }

    private static void drawGtsAlertsModule(
            DrawContext context,
            TextRenderer tr,
            HudCanvasBridge canvasBridge,
            Object uiCanvas,
            boolean preview
    ) {
        List<GtsDealHit> deals = PokeStonksGtsAlertManager.getActiveDealPopups();
        boolean useSample = deals.isEmpty() && preview;
        int count = useSample ? 1 : deals.size();
        if (count == 0) return;

        int panelW = 240;
        long now = System.currentTimeMillis();
        int border = ((now / 360L) % 2L == 0L) ? COLOR_GREEN : COLOR_GOLD;
        for (int i = 0; i < count; i++) {
            String name;
            double unitPrice;
            int qty;
            long remainingMs;
            if (useSample) {
                name = "Master Ball";
                unitPrice = 42000;
                qty = 1;
                remainingMs = 15_000L;
            } else {
                GtsDealHit d = deals.get(i);
                name = d.displayName();
                unitPrice = d.unitPrice();
                qty = d.quantity();
                remainingMs = PokeStonksGtsAlertManager.DEAL_POPUP_DURATION_MS - Math.max(0L, now - d.foundAtMs());
                if (remainingMs <= 0L) continue;
            }

            int ry = i * 30;
            drawGtsWindowPanel(context, canvasBridge, uiCanvas, 0, ry, panelW, 26, 7.0f);
            drawGtsPill(context, canvasBridge, uiCanvas, 4, ry + 4, panelW - 8, 15, 4.5f, COLOR_PILL_BG, border);

            String right = PokeStonksGtsAlertManager.formatMoney(unitPrice) + "/u";
            int rw = Math.round(tr.getWidth(right) * 0.68f);
            drawScaledText(context, tr, right, panelW - 8 - rw, ry + 8.0f, 0.68f, COLOR_GREEN, true);

            String left = "★ ALERTE GTS · " + name + (qty > 1 ? " x" + qty : "");
            drawScaledText(context, tr, truncate(tr, left, panelW - 18 - rw),
                    8, ry + 8.0f, 0.70f, COLOR_GOLD, true);

            float ratio = Math.max(0.0f, Math.min(1.0f, remainingMs / (float) PokeStonksGtsAlertManager.DEAL_POPUP_DURATION_MS));
            int barW = Math.max(2, Math.round((panelW - 12) * ratio));
            context.fill(6, ry + 21, panelW - 6, ry + 23, 0xFF1A2230);
            context.fill(6, ry + 21, 6 + barW, ry + 23, border);
        }
    }

    private static int[] computeUpdateAlertSize() {
        return new int[]{244, 28};
    }

    private static void drawUpdateAlertModule(
            DrawContext context,
            TextRenderer tr,
            HudCanvasBridge canvasBridge,
            Object uiCanvas,
            boolean preview
    ) {
        boolean active = PokeStonksUpdateChecker.isPopupActive();
        if (!active && !preview) return;

        int panelW = 244;
        long now = System.currentTimeMillis();
        int border = ((now / 420L) % 2L == 0L) ? COLOR_GREEN : COLOR_GOLD;
        String latest = active ? PokeStonksUpdateChecker.getLatestVersion() : "4.16.0";
        String installed = active ? PokeStonksUpdateChecker.getInstalledVersion() : "4.15.3";
        long remMs = active ? PokeStonksUpdateChecker.getPopupRemainingMs() : 10_000L;

        drawGtsWindowPanel(context, canvasBridge, uiCanvas, 0, 0, panelW, 28, 7.0f);
        drawGtsPill(context, canvasBridge, uiCanvas, 4, 4, panelW - 8, 17, 4.5f, COLOR_PILL_BG, border);

        String title = "★ Mise à jour PokéStonks v" + latest + " disponible !";
        drawScaledText(context, tr, truncate(tr, title, panelW - 56), 8, 7.5f, 0.70f, COLOR_GOLD, true);

        String sub = "Installée: v" + installed + " · Lien dans le chat";
        drawScaledText(context, tr, truncate(tr, sub, panelW - 18), 8, 14.5f, 0.58f, COLOR_SUBTEXT, true);

        int remSec = (int) Math.ceil(remMs / 1000.0);
        String rStr = remSec + "s";
        int rw = Math.round(tr.getWidth(rStr) * 0.62f);
        drawScaledText(context, tr, rStr, panelW - 8 - rw, 7.5f, 0.62f, COLOR_GREEN, true);

        float ratio = Math.max(0.0f, Math.min(1.0f, remMs / (float) PokeStonksUpdateChecker.POPUP_DURATION_MS));
        int barW = Math.max(2, Math.round((panelW - 12) * ratio));
        context.fill(6, 23, panelW - 6, 25, 0xFF1A2230);
        context.fill(6, 23, 6 + barW, 25, border);
    }

    // =========================================================================
    // Modules 18 & 19 : HUDs de Combat GTS (BATTLE_ALLY & BATTLE_ENEMY)
    // =========================================================================

    private static int[] computeBattleSideSize(boolean allySide, boolean preview) {
        BattleSnapshot snap = PokeStonksBattleTracker.getSnapshot(preview);
        List<BattleMonEntry> list = allySide ? snap.allyActive() : snap.enemyActive();
        int count = Math.max(1, Math.min(3, list.size()));
        int cardsH = 0;
        for (int i = 0; i < count; i++) {
            BattleMonEntry mon = i < list.size() ? list.get(i) : null;
            boolean hasBoosts = mon != null && !mon.boosts().isEmpty();
            boolean hasStats = mon != null && mon.statHp() > 0;
            boolean hasMeta = mon != null && (!mon.abilityName().isEmpty() || !mon.heldItemName().isEmpty() || !mon.speedRange().isEmpty());
            int h = 34 + (hasStats ? 19 : 0) + (hasMeta ? 9 : 0) + (hasBoosts ? 10 : 0);
            cardsH += h + (i > 0 ? 2 : 0);
        }
        return new int[]{218, 22 + cardsH};
    }

    private static void drawBattleSideModule(
            DrawContext context,
            TextRenderer tr,
            HudCanvasBridge canvasBridge,
            Object uiCanvas,
            boolean allySide,
            boolean preview
    ) {
        BattleSnapshot snap = PokeStonksBattleTracker.getSnapshot(preview);
        List<BattleMonEntry> list = allySide ? snap.allyActive() : snap.enemyActive();
        if (list.isEmpty()) {
            return;
        }

        int panelW = 218;
        int[] size = computeBattleSideSize(allySide, preview);
        int panelH = size[1];
        int headerAccent = allySide ? COLOR_GREEN : COLOR_RED_URGENT;

        drawGtsWindowPanel(context, canvasBridge, uiCanvas, 0, 0, panelW, panelH, 8.5f);
        drawGtsPill(context, canvasBridge, uiCanvas, 4, 4, panelW - 8, 14, 5.0f, COLOR_PILL_BG, headerAccent);

        String trainerTitle = allySide ? snap.allyTrainerName() : snap.enemyTrainerName();
        int totalP = allySide ? snap.allyTotalCount() : snap.enemyTotalCount();
        int aliveP = allySide ? snap.allyAliveCount() : snap.enemyAliveCount();

        // Pastilles d'équipe (● vivants, ○ KO) à droite de l'en-tête
        int ballsW = totalP > 1 ? Math.min(6, totalP) * 6 : 0;
        if (totalP > 1) {
            int shown = Math.min(6, totalP);
            int startBx = panelW - 8 - shown * 6;
            for (int b = 0; b < shown; b++) {
                int bx = startBx + b * 6;
                int bCol = b < aliveP ? headerAccent : 0xFF475569;
                context.fill(bx, 9, bx + 4, 13, bCol);
            }
        }

        String sideTag = allySide ? "⚔ " : (snap.wildBattle() ? "✦ " : "⚔ ");
        drawScaledText(context, tr, truncate(tr, sideTag + trainerTitle, panelW - 18 - ballsW),
                8, 7.5f, 0.74f, headerAccent, true);

        int ry = 20;
        int count = Math.min(3, list.size());
        for (int i = 0; i < count; i++) {
            BattleMonEntry mon = list.get(i);
            boolean hasBoosts = !mon.boosts().isEmpty();
            boolean hasStats = mon.statHp() > 0;
            boolean hasMeta = !mon.abilityName().isEmpty() || !mon.heldItemName().isEmpty() || !mon.speedRange().isEmpty();
            int cardH = 34 + (hasStats ? 19 : 0) + (hasMeta ? 9 : 0) + (hasBoosts ? 10 : 0);

            int cardBorder = mon.fainted() ? COLOR_RED_URGENT : (mon.shiny() ? COLOR_GOLD : (mon.wishlisted() ? 0xFFF472B6 : COLOR_PILL_BORDER));
            drawGtsPill(context, canvasBridge, uiCanvas, 4, ry, panelW - 8, cardH, 5.0f, COLOR_PILL_DARK, cardBorder);

            if (mon.icon() != null && !mon.icon().isEmpty()) {
                drawScaledItem(context, mon.icon(), 7.0f, ry + 5.0f, 1.05f);
            }

            // Ligne 1 : Nom + Shiny + Genre + Niveau (+ Pokédex/Wishlist si sauvage)
            String lvlStr = "Nv." + mon.level();
            int lw = Math.round(tr.getWidth(lvlStr) * 0.70f);
            String badgeRight = "";
            int badgeCol = COLOR_GOLD;
            if (mon.wishlisted()) {
                badgeRight = "♥ ";
                badgeCol = 0xFFF472B6;
            } else if (mon.uncaught()) {
                badgeRight = "◎ ";
                badgeCol = 0xFF22D3EE;
            }
            int brw = badgeRight.isEmpty() ? 0 : Math.round(tr.getWidth(badgeRight) * 0.70f);

            String prefix = mon.shiny() ? "✦ " : "";
            int nameMaxW = panelW - 34 - lw - brw - 14;
            String nm = truncate(tr, prefix + mon.name(), nameMaxW);
            int nameCol = mon.fainted() ? COLOR_RED_URGENT : (mon.shiny() ? COLOR_GOLD : COLOR_WHITE);
            drawScaledText(context, tr, nm, 26, ry + 4.0f, 0.78f, nameCol, true);

            if (!mon.genderSymbol().isEmpty()) {
                int nw = Math.round(tr.getWidth(nm) * 0.78f);
                drawScaledText(context, tr, mon.genderSymbol(), 28 + nw, ry + 4.0f, 0.74f, mon.genderColor(), true);
            }

            if (!badgeRight.isEmpty()) {
                drawScaledText(context, tr, badgeRight, panelW - 8 - lw - brw, ry + 4.0f, 0.70f, badgeCol, true);
            }
            drawScaledText(context, tr, lvlStr, panelW - 8 - lw, ry + 4.0f, 0.70f, COLOR_GOLD, true);

            // Ligne 2 : Types élémentaires + Statut
            int tx = 26;
            if (!mon.type1Name().isEmpty()) {
                int tw1 = Math.round(tr.getWidth(mon.type1Name()) * 0.58f) + 6;
                context.fill(tx, ry + 13, tx + tw1, ry + 20, 0xCC061326);
                drawRectBorder(context, tx, ry + 13, tw1, 7, mon.type1Color());
                drawScaledText(context, tr, mon.type1Name(), tx + 3, ry + 14.2f, 0.58f, mon.type1Color(), true);
                tx += tw1 + 2;
            }
            if (!mon.type2Name().isEmpty()) {
                int tw2 = Math.round(tr.getWidth(mon.type2Name()) * 0.58f) + 6;
                context.fill(tx, ry + 13, tx + tw2, ry + 20, 0xCC061326);
                drawRectBorder(context, tx, ry + 13, tw2, 7, mon.type2Color());
                drawScaledText(context, tr, mon.type2Name(), tx + 3, ry + 14.2f, 0.58f, mon.type2Color(), true);
            }
            if (!mon.statusTag().isEmpty()) {
                int sw = Math.round(tr.getWidth(mon.statusTag()) * 0.62f) + 6;
                int sx = panelW - 8 - sw;
                context.fill(sx, ry + 13, sx + sw, ry + 20, 0xDD061326);
                drawRectBorder(context, sx, ry + 13, sw, 7, mon.statusColor());
                drawScaledText(context, tr, mon.statusTag(), sx + 3, ry + 14.2f, 0.62f, mon.statusColor(), true);
            }

            // Ligne 3 : Barre de PV + PV exacts ou %
            int hpCol = mon.fainted() ? COLOR_RED_URGENT : getDurabilityColor(mon.hpRatio());
            String hpTxt = mon.fainted()
                    ? "K.O."
                    : (mon.hpFlat()
                    ? (Math.round(mon.hpValue()) + "/" + Math.round(mon.maxHp()))
                    : (Math.round(mon.hpRatio() * 100.0f) + "%"));
            int hw = Math.round(tr.getWidth(hpTxt) * 0.68f);
            drawProgressBar(context, 26, ry + 24, Math.max(24, panelW - 36 - hw - 4), 4, mon.hpRatio(), hpCol);
            drawScaledText(context, tr, hpTxt, panelW - 8 - hw, ry + 23.0f, 0.68f, hpCol, true);

            int curY = ry + 32;

            // Ligne 4-5 : Toutes les stats sur 2 lignes lisibles (PV, ATQ, DEF / SPA, SPD, VIT)
            if (hasStats) {
                String prefixStat = mon.statsAreBase() ? "Base " : "";
                int statColor = mon.statsAreBase() ? COLOR_SUBTEXT : COLOR_WHITE;
                int col1X = 8;
                int col2X = 76;
                int col3X = 144;
                drawScaledText(context, tr, prefixStat + "PV: " + mon.statHp(), col1X, curY + 1.0f, 0.66f, statColor, true);
                drawScaledText(context, tr, "ATQ: " + mon.statAtk(), col2X, curY + 1.0f, 0.66f, statColor, true);
                drawScaledText(context, tr, "DEF: " + mon.statDef(), col3X, curY + 1.0f, 0.66f, statColor, true);
                curY += 9;
                drawScaledText(context, tr, prefixStat + "SPA: " + mon.statSpa(), col1X, curY + 1.0f, 0.66f, statColor, true);
                drawScaledText(context, tr, "SPD: " + mon.statSpd(), col2X, curY + 1.0f, 0.66f, statColor, true);
                drawScaledText(context, tr, "VIT: " + mon.statSpe(), col3X, curY + 1.0f, 0.66f, statColor, true);
                curY += 10;
            }

            // Ligne 5 : Talent / Nature / Objet (allié) ou Vitesse estimée (adversaire)
            if (hasMeta) {
                StringBuilder meta = new StringBuilder();
                if (!mon.abilityName().isEmpty()) {
                    meta.append("Talent: ").append(mon.abilityName());
                }
                if (!mon.natureName().isEmpty()) {
                    if (meta.length() > 0) meta.append(" · ");
                    meta.append(mon.natureName());
                }
                if (!mon.heldItemName().isEmpty()) {
                    if (meta.length() > 0) meta.append(" · ");
                    meta.append("Objet: ").append(mon.heldItemName());
                }
                if (!mon.speedRange().isEmpty()) {
                    if (meta.length() > 0) meta.append(" · ");
                    meta.append("Vit.est: ").append(mon.speedRange());
                }
                drawScaledText(context, tr, truncate(tr, meta.toString(), panelW - 14),
                        8, curY + 0.5f, 0.60f, COLOR_GOLD, true);
                curY += 9;
            }

            // Ligne 6 optionnelle : Boosts / Malus de stats en combat
            if (hasBoosts) {
                int bx = 8;
                for (StatBoostBadge b : mon.boosts()) {
                    int bCol = b.stage() > 0 ? COLOR_GREEN : COLOR_RED_URGENT;
                    int bw = Math.round(tr.getWidth(b.label()) * 0.56f) + 5;
                    if (bx + bw > panelW - 8) break;
                    context.fill(bx, curY, bx + bw, curY + 7, 0xCC061326);
                    drawRectBorder(context, bx, curY, bw, 7, bCol);
                    drawScaledText(context, tr, b.label(), bx + 2.5f, curY + 1.2f, 0.56f, bCol, true);
                    bx += bw + 2;
                }
            }

            ry += cardH + 2;
        }
    }

    private static int[] computeBattleLogSize(boolean preview) {
        BattleSnapshot snap = PokeStonksBattleTracker.getSnapshot(preview);
        int lines = Math.max(1, Math.min(4, snap.recentMessages().size()));
        return new int[]{208, 24 + lines * 11};
    }

    private static void drawBattleLogModule(
            DrawContext context,
            TextRenderer tr,
            HudCanvasBridge canvasBridge,
            Object uiCanvas,
            boolean preview
    ) {
        BattleSnapshot snap = PokeStonksBattleTracker.getSnapshot(preview);
        if (!snap.inBattle()) {
            return;
        }
        List<String> msgs = snap.recentMessages();
        int lines = Math.max(1, Math.min(4, msgs.size()));
        int panelW = 208;
        int panelH = 24 + lines * 11;

        drawGtsWindowPanel(context, canvasBridge, uiCanvas, 0, 0, panelW, panelH, 8.5f);
        drawGtsPill(context, canvasBridge, uiCanvas, 4, 4, panelW - 8, 14, 5.0f, COLOR_PILL_BG,
                snap.mustChoose() ? COLOR_GOLD : COLOR_PILL_BORDER);

        drawScaledText(context, tr, "⚔ JOURNAL DE COMBAT", 8, 7.5f, 0.72f, COLOR_GOLD, true);

        String stateTag = snap.mustChoose() ? "● Action prête" : "En cours...";
        int stCol = snap.mustChoose() ? COLOR_GREEN : COLOR_SUBTEXT;
        int sw = Math.round(tr.getWidth(stateTag) * 0.65f);
        drawScaledText(context, tr, stateTag, panelW - 8 - sw, 8.0f, 0.65f, stCol, true);

        drawGtsPill(context, canvasBridge, uiCanvas, 4, 20, panelW - 8, panelH - 24, 5.0f, COLOR_PILL_DARK, COLOR_PILL_BORDER);

        if (msgs.isEmpty()) {
            drawScaledText(context, tr, "En attente d'actions...", 9, 24, 0.70f, COLOR_SUBTEXT, true);
            return;
        }

        int ly = 23;
        int start = Math.max(0, msgs.size() - 4);
        for (int i = start; i < msgs.size(); i++) {
            boolean latest = (i == msgs.size() - 1);
            String line = truncate(tr, "• " + msgs.get(i), panelW + 40);
            drawScaledText(context, tr, line, 8, ly, 0.68f, latest ? COLOR_WHITE : COLOR_SUBTEXT, true);
            ly += 11;
        }
    }

    private static void drawBattleMenuPreview(
            DrawContext context,
            TextRenderer tr,
            HudCanvasBridge canvasBridge,
            Object uiCanvas
    ) {
        int panelW = 198;
        int panelH = 72;
        drawGtsWindowPanel(context, canvasBridge, uiCanvas, 0, 0, panelW, panelH, 8.5f);
        drawGtsPill(context, canvasBridge, uiCanvas, 4, 4, panelW - 8, 14, 4.5f, COLOR_PILL_BG, COLOR_GOLD);
        drawScaledText(context, tr, "⚔ ACTION DE COMBAT", 9, 7.5f, 0.72f, COLOR_GOLD, true);

        String[] labels = {"⚔ Attaque", "⇄ Équipe", "◎ Capturer", "» Fuite"};
        int[] cols = {COLOR_RED_URGENT, COLOR_GREEN, COLOR_GOLD, 0xFF38BDF8};
        int btnW = 92;
        int btnH = 22;
        for (int i = 0; i < 4; i++) {
            int bx = 5 + (i % 2) * (btnW + 4);
            int by = 21 + (i / 2) * (btnH + 4);
            drawGtsPill(context, canvasBridge, uiCanvas, bx, by, btnW, btnH, 5.0f, COLOR_PILL_DARK, cols[i]);
            int lw = Math.round(tr.getWidth(labels[i]) * 0.80f);
            drawScaledText(context, tr, labels[i], bx + (btnW - lw) / 2.0f, by + 7.5f, 0.80f, cols[i], true);
        }
    }

    // =========================================================================
    // Primitives graphiques GTS publiques (partagées avec l'éditeur de HUD)
    // =========================================================================

    public static void drawGtsWindowPanel(
            DrawContext context,
            HudCanvasBridge bridge,
            Object uiCanvas,
            int x,
            int y,
            int w,
            int h,
            float radius
    ) {
        PokeStonksTheme theme = PokeStonksTheme.current();
        float r = Math.max(0.0f, radius * theme.radiusScale);
        if (uiCanvas != null) {
            bridge.drawPanel(uiCanvas, x, y, w, h, r, theme.outerTop, theme.outerBottom);
            bridge.drawPanel(uiCanvas, x + 2f, y + 2f, w - 4f, h - 4f, Math.max(0f, r - 2f), theme.innerTop, theme.innerBottom);
            bridge.flush(uiCanvas);
        } else {
            context.fill(x, y, x + w, y + h, theme.innerBottom);
            drawRectBorder(context, x, y, w, h, theme.outerTop);
        }
        drawWindowOrnaments(context, theme, x, y, w, h);
    }

    public static void drawGtsPill(
            DrawContext context,
            HudCanvasBridge bridge,
            Object uiCanvas,
            int x,
            int y,
            int w,
            int h,
            float radius,
            int bgColor,
            int borderColor
    ) {
        PokeStonksTheme theme = PokeStonksTheme.current();
        float r = Math.max(0.0f, radius * theme.radiusScale);
        int bg = theme.remapColor(bgColor);
        int border = theme.remapColor(borderColor);
        if (uiCanvas != null) {
            bridge.drawPanel(uiCanvas, x, y, w, h, r, bg, bg);
            bridge.drawBorder(uiCanvas, x, y, w, h, r, 1.2f, border);
            bridge.flush(uiCanvas);
        } else {
            context.fill(x, y, x + w, y + h, bg);
            drawRectBorder(context, x, y, w, h, border);
        }
        drawPillOrnaments(context, theme, x, y, w, h, border);
    }

    private static void drawWindowOrnaments(DrawContext context, PokeStonksTheme theme, int x, int y, int w, int h) {
        if (w < 20 || h < 14) return;
        int acc = theme.accent;
        switch (theme.ornamentStyle) {
            case GTS_ROUNDED -> {
                // Style GTS classique sans surcharge
            }
            case CYBER_CHAMFER -> {
                // Équerres néon épaisses (2px) aux 4 coins + barre de scan supérieure
                int len = Math.min(11, Math.min(w, h) / 3);
                context.fill(x - 1, y - 1, x + len, y + 1, acc);
                context.fill(x - 1, y - 1, x + 1, y + len, acc);
                context.fill(x + w - len, y - 1, x + w + 1, y + 1, acc);
                context.fill(x + w - 1, y - 1, x + w + 1, y + len, acc);
                context.fill(x - 1, y + h - 1, x + len, y + h + 1, acc);
                context.fill(x - 1, y + h - len, x + 1, y + h + 1, acc);
                context.fill(x + w - len, y + h - 1, x + w + 1, y + h + 1, acc);
                context.fill(x + w - 1, y + h - len, x + w + 1, y + h + 1, acc);
                int barW = Math.min(36, w / 3);
                context.fill(x + (w - barW) / 2, y - 1, x + (w + barW) / 2, y + 1, acc);
            }
            case LEAF_CRYSTAL -> {
                // Gros cristaux facettés 7x7px aux 4 coins + liserés latéraux
                drawDiamondGem(context, x + 3, y + 3, acc, 0xFF10B981);
                drawDiamondGem(context, x + w - 4, y + 3, acc, 0xFF10B981);
                drawDiamondGem(context, x + 3, y + h - 4, acc, 0xFF10B981);
                drawDiamondGem(context, x + w - 4, y + h - 4, acc, 0xFF10B981);
                int leafW = Math.min(20, w / 4);
                context.fill(x + (w - leafW) / 2, y, x + (w + leafW) / 2, y + 2, acc);
                context.fill(x + (w - leafW) / 2, y + h - 2, x + (w + leafW) / 2, y + h, acc);
            }
            case POKEBALL_TECH -> {
                // Mini-Pokéballs 7x7px dans les coins supérieurs + encoches latérales marquées
                drawMiniPokeball(context, x + 1, y + 1);
                drawMiniPokeball(context, x + w - 8, y + 1);
                int midY = y + h / 2;
                context.fill(x - 1, midY - 4, x + 2, midY + 4, 0xFFFFFFFF);
                context.fill(x - 1, midY - 1, x + 2, midY + 1, 0xFF1E293B);
                context.fill(x + w - 2, midY - 4, x + w + 1, midY + 4, 0xFFFFFFFF);
                context.fill(x + w - 2, midY - 1, x + w + 1, midY + 1, 0xFF1E293B);
            }
            case ROYAL_FILIGREE -> {
                // Grands fleurons royaux 9x9px (2px d'épaisseur) aux 4 coins + joyaux sertis
                int len = Math.min(9, Math.min(w, h) / 3);
                // Haut-gauche
                context.fill(x - 1, y - 1, x + len, y + 1, acc);
                context.fill(x - 1, y - 1, x + 1, y + len, acc);
                context.fill(x + 2, y + 2, x + 5, y + 5, acc);
                // Haut-droite
                context.fill(x + w - len, y - 1, x + w + 1, y + 1, acc);
                context.fill(x + w - 1, y - 1, x + w + 1, y + len, acc);
                context.fill(x + w - 5, y + 2, x + w - 2, y + 5, acc);
                // Bas-gauche
                context.fill(x - 1, y + h - 1, x + len, y + h + 1, acc);
                context.fill(x - 1, y + h - len, x + 1, y + h + 1, acc);
                context.fill(x + 2, y + h - 5, x + 5, y + h - 2, acc);
                // Bas-droite
                context.fill(x + w - len, y + h - 1, x + w + 1, y + h + 1, acc);
                context.fill(x + w - 1, y + h - len, x + w + 1, y + h + 1, acc);
                context.fill(x + w - 5, y + h - 5, x + w - 2, y + h - 2, acc);

                drawDiamondGem(context, x + w / 2, y + 1, acc, theme.accentBottom);
                drawDiamondGem(context, x + w / 2, y + h - 2, acc, theme.accentBottom);
            }
            case AMETHYST_RUNE -> {
                // Chevrons/runes d'améthyste aux 4 coins + joyaux violets
                drawDiamondGem(context, x + 3, y + 3, acc, 0xFFA855F7);
                drawDiamondGem(context, x + w - 4, y + 3, acc, 0xFFA855F7);
                drawDiamondGem(context, x + 3, y + h - 4, acc, 0xFFA855F7);
                drawDiamondGem(context, x + w - 4, y + h - 4, acc, 0xFFA855F7);
                context.fill(x + 8, y, x + 18, y + 2, 0xFFD946EF);
                context.fill(x + w - 18, y, x + w - 8, y + 2, 0xFFD946EF);
                context.fill(x + 8, y + h - 2, x + 18, y + h, 0xFFD946EF);
                context.fill(x + w - 18, y + h - 2, x + w - 8, y + h, 0xFFD946EF);
            }
            case FROST_CRYSTAL -> {
                // Flocons / pointes de glace 7x7px aux 4 coins + barres givrées
                drawSnowflakeCorner(context, x + 3, y + 3, acc);
                drawSnowflakeCorner(context, x + w - 4, y + 3, acc);
                drawSnowflakeCorner(context, x + 3, y + h - 4, acc);
                drawSnowflakeCorner(context, x + w - 4, y + h - 4, acc);
                context.fill(x + 10, y, x + w - 10, y + 1, 0xFFE0F2FE);
            }
            case MAGMA_CLAW -> {
                // Griffes/braises de magma 2px aux 4 coins + points ardents
                int len = Math.min(10, Math.min(w, h) / 3);
                int ember = 0xFFEF4444;
                context.fill(x - 1, y - 1, x + len, y + 1, acc);
                context.fill(x - 1, y - 1, x + 1, y + len, acc);
                context.fill(x + 3, y + 3, x + 6, y + 6, ember);

                context.fill(x + w - len, y - 1, x + w + 1, y + 1, acc);
                context.fill(x + w - 1, y - 1, x + w + 1, y + len, acc);
                context.fill(x + w - 6, y + 3, x + w - 3, y + 6, ember);

                context.fill(x - 1, y + h - 1, x + len, y + h + 1, acc);
                context.fill(x - 1, y + h - len, x + 1, y + h + 1, acc);
                context.fill(x + 3, y + h - 6, x + 6, y + h - 3, ember);

                context.fill(x + w - len, y + h - 1, x + w + 1, y + h + 1, acc);
                context.fill(x + w - 1, y + h - len, x + w + 1, y + h + 1, acc);
                context.fill(x + w - 6, y + h - 6, x + w - 3, y + h - 3, ember);
            }
        }
    }

    private static void drawPillOrnaments(DrawContext context, PokeStonksTheme theme, int x, int y, int w, int h, int border) {
        if (w < 16 || h < 10) return;
        switch (theme.ornamentStyle) {
            case CYBER_CHAMFER, MAGMA_CLAW -> {
                context.fill(x, y, x + 5, y + 1, border);
                context.fill(x, y, x + 1, y + 4, border);
                context.fill(x + w - 5, y + h - 1, x + w, y + h, border);
                context.fill(x + w - 1, y + h - 4, x + w, y + h, border);
            }
            case ROYAL_FILIGREE, AMETHYST_RUNE -> {
                context.fill(x + 1, y + h / 2 - 2, x + 3, y + h / 2 + 2, theme.accent);
                context.fill(x + w - 3, y + h / 2 - 2, x + w - 1, y + h / 2 + 2, theme.accent);
            }
            case POKEBALL_TECH -> {
                context.fill(x + 1, y + 1, x + 3, y + 4, 0xFFEF4444);
                context.fill(x + 1, y + 4, x + 3, y + 7, 0xFFFFFFFF);
                context.fill(x + w - 3, y + 1, x + w - 1, y + 4, 0xFFEF4444);
                context.fill(x + w - 3, y + 4, x + w - 1, y + 7, 0xFFFFFFFF);
            }
            case LEAF_CRYSTAL, FROST_CRYSTAL -> {
                context.fill(x + 1, y + 1, x + 3, y + 3, theme.accent);
                context.fill(x + w - 3, y + 1, x + w - 1, y + 3, theme.accent);
                context.fill(x + 1, y + h - 3, x + 3, y + h - 1, theme.accent);
                context.fill(x + w - 3, y + h - 3, x + w - 1, y + h - 1, theme.accent);
            }
            default -> {
            }
        }
    }

    private static void drawDiamondGem(DrawContext context, int cx, int cy, int outerColor, int coreColor) {
        context.fill(cx, cy - 3, cx + 1, cy + 4, outerColor);
        context.fill(cx - 3, cy, cx + 4, cy + 1, outerColor);
        context.fill(cx - 2, cy - 1, cx + 3, cy + 2, outerColor);
        context.fill(cx - 1, cy - 2, cx + 2, cy + 3, outerColor);
        context.fill(cx - 1, cy - 1, cx + 2, cy + 2, coreColor);
    }

    private static void drawMiniPokeball(DrawContext context, int x, int y) {
        int red = 0xFFEF4444;
        int dark = 0xFF0F172A;
        int white = 0xFFFFFFFF;
        context.fill(x + 1, y, x + 6, y + 3, red);
        context.fill(x, y + 1, x + 7, y + 3, red);
        context.fill(x, y + 3, x + 7, y + 4, dark);
        context.fill(x + 1, y + 4, x + 6, y + 7, white);
        context.fill(x, y + 4, x + 7, y + 6, white);
        context.fill(x + 2, y + 2, x + 5, y + 5, dark);
        context.fill(x + 3, y + 3, x + 4, y + 4, white);
    }

    private static void drawSnowflakeCorner(DrawContext context, int cx, int cy, int color) {
        context.fill(cx, cy - 3, cx + 1, cy + 4, color);
        context.fill(cx - 3, cy, cx + 4, cy + 1, color);
        context.fill(cx - 2, cy - 2, cx - 1, cy - 1, color);
        context.fill(cx + 2, cy - 2, cx + 3, cy - 1, color);
        context.fill(cx - 2, cy + 2, cx - 1, cy + 3, color);
        context.fill(cx + 2, cy + 2, cx + 3, cy + 3, color);
    }

    public static void drawProgressBar(DrawContext context, int x, int y, int w, int h, float progress, int fillColor) {
        float clamped = Math.max(0.0f, Math.min(1.0f, progress));
        context.fill(x, y, x + w, y + h, 0xFF062347);
        int fillW = Math.round(w * clamped);
        if (fillW > 0) {
            context.fill(x, y, x + fillW, y + h, fillColor);
        }
    }

    public static void drawScaledText(
            DrawContext context,
            TextRenderer tr,
            String text,
            float x,
            float y,
            float scale,
            int color,
            boolean shadow
    ) {
        context.getMatrices().push();
        context.getMatrices().translate(x, y, 0.0f);
        context.getMatrices().scale(scale, scale, 1.0f);
        context.drawText(tr, text, 0, 0, color, shadow);
        context.getMatrices().pop();
    }

    public static String truncate(TextRenderer tr, String text, int maxWidthPx) {
        if (text == null) return "";
        if (tr.getWidth(text) <= maxWidthPx || maxWidthPx <= 10) {
            return text;
        }
        return tr.trimToWidth(text, Math.max(6, maxWidthPx - tr.getWidth(".."))) + "..";
    }

    public static void drawRectBorder(DrawContext context, int x, int y, int w, int h, int color) {
        context.fill(x, y, x + w, y + 1, color);
        context.fill(x, y + h - 1, x + w, y + h, color);
        context.fill(x, y + 1, x + 1, y + h - 1, color);
        context.fill(x + w - 1, y + 1, x + w, y + h - 1, color);
    }

    public static HudCanvasBridge getCanvasBridge() {
        if (CANVAS_BRIDGE == null) {
            synchronized (PokeStonksInGameHud.class) {
                if (CANVAS_BRIDGE == null) {
                    CANVAS_BRIDGE = new HudCanvasBridge();
                }
            }
        }
        return CANVAS_BRIDGE;
    }

    private static ActiveLegendaryBridge getActiveLegBridge() {
        if (ACTIVE_LEG_BRIDGE == null) {
            synchronized (PokeStonksInGameHud.class) {
                if (ACTIVE_LEG_BRIDGE == null) {
                    ACTIVE_LEG_BRIDGE = new ActiveLegendaryBridge();
                }
            }
        }
        return ACTIVE_LEG_BRIDGE;
    }

    private record ActiveSpawnedLegendary(boolean active, String name, String region, String despawnTime, float hpPercent) {}

    private static class ActiveLegendaryBridge {
        private Object syncDataManager;
        private Method getCurrentDataMethod;
        private Method hasLegendaryMethod;
        private Method legNameMethod;
        private Method legRegionMethod;
        private Method legTimeMethod;
        private Method legHpMethod;

        private Object hudManager;
        private Field hudElementsField;
        private boolean defaultHudsRemoved = false;

        ActiveLegendaryBridge() {
            try {
                Class<?> sdmClass = Class.forName("fr.pokeisland.client.sync.SyncDataManager");
                this.syncDataManager = sdmClass.getMethod("getInstance").invoke(null);
                this.getCurrentDataMethod = sdmClass.getMethod("getCurrentData");

                Class<?> spdClass = Class.forName("fr.pokeisland.common.sync.SyncedPlayerData");
                this.hasLegendaryMethod = spdClass.getMethod("hasLegendaryPokemon");
                this.legNameMethod = spdClass.getMethod("legendaryPokemonName");
                this.legRegionMethod = spdClass.getMethod("legendaryPokemonRegion");
                this.legTimeMethod = spdClass.getMethod("getFormattedLegendaryDespawnTime");
                this.legHpMethod = spdClass.getMethod("legendaryPokemonHealthPercent");
            } catch (Exception ignored) {
            }

            try {
                Class<?> hmClass = Class.forName("fr.pokeisland.client.hud.HudManager");
                this.hudManager = hmClass.getMethod("getInstance").invoke(null);
                this.hudElementsField = hmClass.getDeclaredField("elements");
                this.hudElementsField.setAccessible(true);
            } catch (Exception ignored) {
            }
        }

        void suppressDefaultDuplicateHuds(boolean replaceLegendary, boolean replaceQuests) {
            if (defaultHudsRemoved || hudManager == null || hudElementsField == null) {
                return;
            }
            try {
                List<?> elements = (List<?>) hudElementsField.get(hudManager);
                if (elements != null && !elements.isEmpty()) {
                    Iterator<?> it = elements.iterator();
                    while (it.hasNext()) {
                        Object el = it.next();
                        if (el == null) continue;
                        String cn = el.getClass().getName();
                        if (replaceLegendary && cn.endsWith("LegendaryPokemonHud")) {
                            it.remove();
                        } else if (replaceQuests && cn.endsWith("QuestHud")) {
                            it.remove();
                        }
                    }
                    defaultHudsRemoved = true;
                }
            } catch (Exception ignored) {
            }
        }

        ActiveSpawnedLegendary readActiveSpawnedLegendary() {
            if (syncDataManager == null || getCurrentDataMethod == null) {
                return null;
            }
            try {
                Object data = getCurrentDataMethod.invoke(syncDataManager);
                if (data != null && (boolean) hasLegendaryMethod.invoke(data)) {
                    String name = stripCodes((String) legNameMethod.invoke(data));
                    String region = stripCodes((String) legRegionMethod.invoke(data));
                    String time = stripCodes((String) legTimeMethod.invoke(data));
                    float hp = (float) legHpMethod.invoke(data);
                    return new ActiveSpawnedLegendary(true, name, region, time, hp);
                }
            } catch (Exception ignored) {
            }
            return null;
        }

        private static String stripCodes(String s) {
            return s == null ? "" : s.replaceAll("(?i)[§&][0-9A-FK-OR]", "").trim();
        }
    }

    public static class HudCanvasBridge {
        private final boolean valid;
        private final Constructor<?> canvasConstructor;
        private final Method panelMethod;
        private final Method borderMethod;
        private final Method flushMethod;
        private final Method setOpacityMethod;

        HudCanvasBridge() {
            Constructor<?> cCtor = null;
            Method panelM = null;
            Method borderM = null;
            Method flushM = null;
            Method opacityM = null;
            boolean ok = false;

            try {
                Class<?> canvasClass = Class.forName("fr.pokeisland.hud.draw.UiCanvas");
                cCtor = canvasClass.getConstructor(DrawContext.class, double.class);
                panelM = canvasClass.getMethod("panel", float.class, float.class, float.class, float.class, float.class, int.class, int.class, float.class);
                borderM = canvasClass.getMethod("border", float.class, float.class, float.class, float.class, float.class, float.class, int.class);
                flushM = canvasClass.getMethod("flush");
                opacityM = canvasClass.getMethod("setOpacity", float.class);
                ok = true;
            } catch (Exception ignored) {
            }

            this.canvasConstructor = cCtor;
            this.panelMethod = panelM;
            this.borderMethod = borderM;
            this.flushMethod = flushM;
            this.setOpacityMethod = opacityM;
            this.valid = ok;
        }

        public boolean isValid() {
            return valid;
        }

        public Object createCanvas(DrawContext context) {
            try {
                double scale = MinecraftClient.getInstance().getWindow().getScaleFactor();
                return canvasConstructor.newInstance(context, scale);
            } catch (Exception e) {
                return null;
            }
        }

        public void setOpacity(Object canvas, float opacity) {
            if (setOpacityMethod != null && canvas != null) {
                try {
                    setOpacityMethod.invoke(canvas, opacity);
                } catch (Exception ignored) {
                }
            }
        }

        public void drawPanel(Object canvas, float x, float y, float w, float h, float radius, int topColor, int bottomColor) {
            try {
                panelMethod.invoke(canvas, x, y, w, h, radius, topColor, bottomColor, 0.0f);
            } catch (Exception ignored) {
            }
        }

        public void drawBorder(Object canvas, float x, float y, float w, float h, float radius, float thickness, int color) {
            try {
                borderMethod.invoke(canvas, x, y, w, h, radius, thickness, color);
            } catch (Exception ignored) {
            }
        }

        public void flush(Object canvas) {
            try {
                flushMethod.invoke(canvas);
            } catch (Exception ignored) {
            }
        }
    }
}
