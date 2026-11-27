package com.pokeisland.gts.ui;

import com.pokeisland.gts.ui.PokeStonksInGameHud.HudCanvasBridge;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.fabricmc.fabric.api.client.screen.v1.ScreenMouseEvents;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.sound.PositionedSoundInstance;
import net.minecraft.sound.SoundEvents;

import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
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

    private static SortCriterion criterion = SortCriterion.POKEDEX;
    private static boolean ascending = true;
    private static boolean entirePc = false;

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
    private static Method storageGetBoxMethod;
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

        ScreenEvents.afterRender(pcScreen).register((scr, context, mouseX, mouseY, delta) ->
                renderPanel(client, scr, context, mouseX, mouseY));

        ScreenMouseEvents.allowMouseClick(pcScreen).register((scr, mouseX, mouseY, button) ->
                handleMouseClick(client, scr, (int) mouseX, (int) mouseY, button));

        ScreenEvents.remove(pcScreen).register(scr -> {
            if (activePcScreen == scr) {
                desiredOrder = null;
                activePcScreen = null;
                activePc = null;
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
        tickCooldown = 2; // 1 opération toutes les 2 ticks (~10/s) pour respecter le serveur

        try {
            for (int i = 0; i < desiredOrder.size(); i++) {
                SortTarget target = desiredOrder.get(i);
                Object targetPos = pcPositionCtor.newInstance(target.box(), target.slot());
                Object liveAtTarget = pcGetMethod.invoke(activePc, targetPos);

                if (target.pokemon() == null) {
                    continue;
                }
                UUID liveUuid = readUuid(liveAtTarget);
                if (target.uuid().equals(liveUuid)) {
                    continue;
                }

                Object curPos = pcGetPositionMethod.invoke(activePc, target.pokemon());
                if (curPos == null) {
                    cancelSort("Pokémon déplacé manuellement, tri annulé.", COLOR_RED_URGENT);
                    return;
                }

                if (target.uuid().equals(lastMovedUuid)) {
                    stuckTicks++;
                    if (stuckTicks > 8) {
                        cancelSort("Serveur occupé, tri interrompu.", COLOR_RED_URGENT);
                        return;
                    }
                    return;
                }
                lastMovedUuid = target.uuid();
                stuckTicks = 0;

                if (liveAtTarget == null) {
                    Object pkt = movePacketCtor.newInstance(target.uuid(), curPos, targetPos);
                    movePacketSendMethod.invoke(pkt);
                } else {
                    UUID occUuid = readUuid(liveAtTarget);
                    if (occUuid == null) {
                        cancelSort("Erreur lecture slot PC.", COLOR_RED_URGENT);
                        return;
                    }
                    Object pkt = swapPacketCtor.newInstance(target.uuid(), curPos, occUuid, targetPos);
                    swapPacketSendMethod.invoke(pkt);
                }
                completedSteps++;
                lastMovedUuid = null;
                return;
            }

            // Tous les slots correspondent !
            desiredOrder = null;
            setStatus("✓ Tri du PC terminé !", COLOR_GREEN);
            if (client.getSoundManager() != null) {
                client.getSoundManager().play(PositionedSoundInstance.master(SoundEvents.ENTITY_EXPERIENCE_ORB_PICKUP, 1.2f, 0.5f));
            }
        } catch (Throwable t) {
            cancelSort("Erreur pendant le tri.", COLOR_RED_URGENT);
        }
    }

    private static int[] getPanelRect(Screen scr) {
        int pw = 128;
        int ph = 114;
        int pcLeft = (scr.width - 349) / 2;
        int px = Math.max(4, pcLeft - pw - 6);
        int py = Math.max(6, (scr.height - ph) / 2 - 20);
        return new int[]{px, py, pw, ph};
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
        drawScaledText(context, tr, "⇅ TRI DU PC", px + 9, py + 8, 0.80f, theme.accent, true);

        // Critère
        drawSortBtn(context, tr, px + 6, py + 22, pw - 12, 15, "Critère: " + criterion.label, mouseX, mouseY, false);
        // Sens
        drawSortBtn(context, tr, px + 6, py + 40, pw - 12, 15, ascending ? "Sens: ▲ Croissant" : "Sens: ▼ Décroissant", mouseX, mouseY, false);
        // Portée
        drawSortBtn(context, tr, px + 6, py + 58, pw - 12, 15, entirePc ? "Portée: Tout le PC" : "Portée: Boîte actuelle", mouseX, mouseY, false);

        // Bouton principal Trier / Annuler
        boolean sorting = desiredOrder != null;
        String actionLbl = sorting ? "✕ Annuler (" + completedSteps + ")" : "⇅ Lancer le tri";
        drawSortBtn(context, tr, px + 6, py + 77, pw - 12, 17, actionLbl, mouseX, mouseY, !sorting);

        // Statut
        if (sorting && totalSteps > 0) {
            float prog = Math.min(1.0f, (float) completedSteps / Math.max(1, totalSteps));
            drawProgressBar(context, px + 6, py + 98, pw - 12, 4, prog, COLOR_GREEN);
        } else if (!statusMsg.isEmpty() && (System.currentTimeMillis() - statusAt) < 5000L) {
            drawScaledText(context, tr, truncate(tr, statusMsg, pw - 12), px + 6, py + 98, 0.70f, statusColor, true);
        } else {
            drawScaledText(context, tr, "Tri sécurisé anti-spam", px + 6, py + 98, 0.68f, theme.subtext, true);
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
            return true;
        }
        if (button != 0) {
            return false;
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
            if (my >= py + 77 && my <= py + 94) {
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
                Object storage = pcguiGetStorageMethod.invoke(pcScreen);
                int curBox = (storage != null && storageGetBoxMethod != null && storageGetBoxMethod.invoke(storage) instanceof Number n)
                        ? n.intValue() : 0;
                startBox = Math.max(0, Math.min(boxes.size() - 1, curBox));
                endBox = startBox;
            }

            List<Object> mons = new ArrayList<>();
            List<int[]> slots = new ArrayList<>();
            for (int b = startBox; b <= endBox; b++) {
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
            Object txt = pokeGetDisplayNameMethod.invoke(mon);
            if (txt != null) {
                Method gs = txt.getClass().getMethod("getString");
                Object s = gs.invoke(txt);
                if (s != null) return s.toString().trim();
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

            Class<?> clientPcClass = Class.forName("com.cobblemon.mod.common.client.storage.ClientPC");
            pcGetBoxesMethod = clientPcClass.getMethod("getBoxes");

            Class<?> pcPosClass = Class.forName("com.cobblemon.mod.common.api.storage.pc.PCPosition");
            pcPositionCtor = pcPosClass.getConstructor(int.class, int.class);
            posGetBoxMethod = pcPosClass.getMethod("getBox");
            posGetSlotMethod = pcPosClass.getMethod("getSlot");
            pcGetMethod = clientPcClass.getMethod("get", pcPosClass);

            Class<?> pokeClass = Class.forName("com.cobblemon.mod.common.pokemon.Pokemon");
            pcGetPositionMethod = clientPcClass.getMethod("getPosition", pokeClass);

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
            pokeGetDisplayNameMethod = pokeClass.getMethod("getDisplayName");

            Class<?> speciesClass = Class.forName("com.cobblemon.mod.common.pokemon.Species");
            speciesGetDexMethod = speciesClass.getMethod("getNationalPokedexNumber");
            speciesGetPrimaryTypeMethod = speciesClass.getMethod("getPrimaryType");

            Class<?> typeClass = Class.forName("com.cobblemon.mod.common.api.types.ElementalType");
            typeGetNameMethod = typeClass.getMethod("getName");
        } catch (Throwable ignored) {
        }
    }
}
