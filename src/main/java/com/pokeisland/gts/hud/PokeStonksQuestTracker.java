package com.pokeisland.gts.hud;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.reflect.TypeToken;
import com.pokeisland.gts.client.GtsConfig;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.text.Text;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.lang.reflect.Method;
import java.lang.reflect.Type;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Tracker unifié des Missions d'Île (MissionTracker) et des Quêtes du Pass (QuestTracker)
 * basé à 100% sur la logique de PokeHUD (fr.geeko.pokehud), enrichi du support natif
 * du nouveau MenuDataStore / MenuVariables de PokeIsland-HUD.
 */
public final class PokeStonksQuestTracker {

    private static final Pattern FORMAT_CODES = Pattern.compile("(?i)[§&].");

    // Regex de catégorisation des Missions d'Île (identiques à fr.geeko.pokehud.MissionTracker)
    private static final Pattern CRAFT_PATTERN = Pattern.compile("craft|fabriqu");
    private static final Pattern CAPTURE_PATTERN = Pattern.compile("captur");
    private static final Pattern MINAGE_PATTERN = Pattern.compile("\\bmin(e|er|ez|age|erai|ing)|pioche|minerai|\\bore\\b");
    private static final Pattern RECOLTE_PATTERN = Pattern.compile("recolt|harvest|baie|plant|cultiv|semer|agricult|peche|pecher|bucheron|\\bbois\\b");
    private static final Pattern COMBAT_PATTERN = Pattern.compile("combat|battle|vainc|battre|\\btue|\\bko\\b|duel|raid|dresseur");
    private static final Pattern XP_PATTERN = Pattern.compile("\\bxp\\b|experience|niveau|level|evolu");

    // Regex des Quêtes du Pass (identiques à fr.geeko.pokehud.QuestTracker)
    private static final Pattern PROGRESS_PATTERN = Pattern.compile("(\\d+)\\s*/\\s*(\\d+)");
    private static final Pattern TIMER_PATTERN = Pattern.compile("(?:(\\d+)\\s*j\\D*)?(?:(\\d+)\\s*h)?\\D*(?:(\\d+)\\s*m)?");
    private static final Pattern PASS_DONE_CHAT = Pattern.compile("^quete du pass terminee\\s*:\\s*(.+?)\\s*\\(\\+?\\s*(\\d+)\\s*xp\\)", Pattern.CASE_INSENSITIVE);

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final Path PASS_QUESTS_FILE = FabricLoader.getInstance().getConfigDir().resolve("pokehud-quetes.json");
    private static final Path MISSIONS_CACHE_FILE = GtsConfig.getConfigDir().resolve("missions-cache.json");

    public static final int PASS_MAX_LEVEL = 50;

    // =========================================================================
    // Modèles Missions d'Île (MissionTracker)
    // =========================================================================

    public enum MissionCategory {
        CRAFT("Craft", 0xFFB98CFF),
        CAPTURE("Capture", 0xFFFF6B6B),
        MINAGE("Minage", 0xFFB8C4CC),
        XP("XP", 0xFF5CFF5A),
        RECOLTE("Récolte", 0xFFFFD34A),
        COMBAT("Combat", 0xFFFF9A3C),
        AUTRE("Autres", 0xFF9AA3B6);

        public final String label;
        public final int color;

        MissionCategory(String label, int color) {
            this.label = label;
            this.color = color;
        }
    }

    public static final MissionCategory[] MAIN_CATEGORIES = new MissionCategory[]{
            MissionCategory.CRAFT,
            MissionCategory.CAPTURE,
            MissionCategory.MINAGE,
            MissionCategory.XP,
            MissionCategory.RECOLTE,
            MissionCategory.COMBAT
    };

    public record MissionObjective(String text, int current, int max) {
        public boolean done() {
            return max > 0 && current >= max;
        }
    }

    public record MissionEntry(
            String id,
            String title,
            MissionCategory category,
            int current,
            int max,
            List<MissionObjective> objectives
    ) {
        public float percent() {
            if (max > 0) {
                return Math.min(1.0f, (float) current / (float) max);
            }
            if (objectives != null && !objectives.isEmpty()) {
                float sum = 0f;
                int count = 0;
                for (MissionObjective o : objectives) {
                    if (o.max() > 0) {
                        sum += Math.min(1.0f, (float) o.current() / (float) o.max());
                        count++;
                    }
                }
                if (count > 0) {
                    return sum / count;
                }
            }
            return 0.0f;
        }

        public boolean done() {
            if (max > 0) {
                return current >= max;
            }
            if (objectives != null && !objectives.isEmpty()) {
                for (MissionObjective o : objectives) {
                    if (!o.done()) return false;
                }
                return true;
            }
            return false;
        }
    }

    // =========================================================================
    // Modèles Quêtes du Pass (QuestTracker)
    // =========================================================================

    public static class PassQuest {
        public String title = "";
        public int current;
        public int max;
        public float percent;
        public String xp = "";
        public long doneAt;

        public PassQuest() {}

        public PassQuest(String title, int current, int max, float percent, String xp) {
            this.title = title;
            this.current = current;
            this.max = max;
            this.percent = percent;
            this.xp = xp;
        }

        public boolean done() {
            return (max > 0 && current >= max) || percent >= 99.9f;
        }

        public boolean visible() {
            return true;
        }
    }

    public static class PassSnapshot {
        public List<PassQuest> quests = new ArrayList<>();
        public long resetAt = 0L;
        public int passLevel = -1;
    }

    // =========================================================================
    // État interne
    // =========================================================================

    private static PassSnapshot passData = new PassSnapshot();
    private static List<MissionEntry> liveMissionsCache = Collections.emptyList();
    private static List<MissionEntry> persistedMissionsCache = Collections.emptyList();
    private static long lastMissionReadAt = 0L;
    private static boolean liveQuestManagerResponded = false;
    private static boolean everSawLiveMissions = false;
    private static final long FIRST_SYNC_AT_MS = System.currentTimeMillis();

    // Alertes de complétion de quête
    private static String alertTitle = null;
    private static String alertText = null;
    private static long alertAt = -1L;
    private static long alertDuration = 0L;

    // Réflexion QuestManager (Missions d'île)
    private static boolean questManagerChecked = false;
    private static Method qmGetInstance;
    private static Method qmGetDisplayed;
    private static Method dqGetQuest;

    // Réflexion Variables (MenuDataStore, MenuVariables, FancyMenu VariableHandler)
    private static boolean varProvidersChecked = false;
    private static Object menuDataStoreInstance;
    private static Method menuDataStoreFindMethod;
    private static Method menuVariablesRawMethod;
    private static Method fancyMenuGetVariableMethod;
    private static Method fancyMenuGetValueMethod;

    // Zones cliquables des onglets de Missions (quand le chat est ouvert)
    private static final List<int[]> tabHitBoxes = new ArrayList<>();

    private static int tickCounter = 0;

    private PokeStonksQuestTracker() {}

    public static void init() {
        loadPassQuests();
        loadPersistedMissions();
    }

    // =========================================================================
    // Chargement & Sauvegarde
    // =========================================================================

    public static void loadPassQuests() {
        if (!Files.exists(PASS_QUESTS_FILE)) {
            return;
        }
        try (BufferedReader reader = Files.newBufferedReader(PASS_QUESTS_FILE, StandardCharsets.UTF_8)) {
            PassSnapshot loaded = GSON.fromJson(reader, PassSnapshot.class);
            if (loaded != null && loaded.quests != null) {
                passData = loaded;
            }
        } catch (Exception ignored) {
        }
    }

    private static void savePassQuests() {
        try (BufferedWriter writer = Files.newBufferedWriter(PASS_QUESTS_FILE, StandardCharsets.UTF_8)) {
            GSON.toJson(passData, writer);
        } catch (Exception ignored) {
        }
    }

    private static void loadPersistedMissions() {
        if (!Files.exists(MISSIONS_CACHE_FILE)) {
            return;
        }
        try (BufferedReader reader = Files.newBufferedReader(MISSIONS_CACHE_FILE, StandardCharsets.UTF_8)) {
            Type type = new TypeToken<ArrayList<MissionEntry>>() {}.getType();
            List<MissionEntry> loaded = GSON.fromJson(reader, type);
            if (loaded != null && !loaded.isEmpty()) {
                persistedMissionsCache = loaded;
            }
        } catch (Exception ignored) {
        }
    }

    private static void savePersistedMissions(List<MissionEntry> missions) {
        try {
            if (!Files.exists(GtsConfig.getConfigDir())) {
                Files.createDirectories(GtsConfig.getConfigDir());
            }
            try (BufferedWriter writer = Files.newBufferedWriter(MISSIONS_CACHE_FILE, StandardCharsets.UTF_8)) {
                GSON.toJson(missions, writer);
            }
        } catch (Exception ignored) {
        }
    }

    // =========================================================================
    // Lecture des Missions d'Île (QuestManager de PokeIsland)
    // =========================================================================

    public static List<MissionEntry> allMissions() {
        long now = System.currentTimeMillis();
        if (now - lastMissionReadAt > 500L) {
            lastMissionReadAt = now;
            List<MissionEntry> fresh = readMissionsFromQuestManager();
            if (fresh != null) {
                liveQuestManagerResponded = true;
                if (!fresh.isEmpty()) {
                    everSawLiveMissions = true;
                }
                liveMissionsCache = fresh;
                boolean canClearPersisted = everSawLiveMissions || (now - FIRST_SYNC_AT_MS) > 4_000L;
                if ((!fresh.isEmpty() || canClearPersisted) && !fresh.equals(persistedMissionsCache)) {
                    persistedMissionsCache = fresh;
                    savePersistedMissions(fresh);
                }
            }
        }
        if (liveQuestManagerResponded && (everSawLiveMissions || !liveMissionsCache.isEmpty() || (now - FIRST_SYNC_AT_MS) > 4_000L)) {
            return liveMissionsCache;
        }
        if (!liveMissionsCache.isEmpty()) {
            return liveMissionsCache;
        }
        return persistedMissionsCache;
    }

    public static boolean isShowingCachedMissions() {
        return !liveQuestManagerResponded && !persistedMissionsCache.isEmpty();
    }

    public static List<MissionCategory> availableTabs() {
        List<MissionCategory> list = new ArrayList<>();
        list.add(null); // "Tout"
        Collections.addAll(list, MAIN_CATEGORIES);
        if (countMissions(MissionCategory.AUTRE) > 0) {
            list.add(MissionCategory.AUTRE);
        }
        return list;
    }

    public static MissionCategory selectedCategory() {
        int idx = GtsConfig.get().missionsTab;
        MissionCategory[] vals = MissionCategory.values();
        return (idx < 0 || idx >= vals.length) ? null : vals[idx];
    }

    public static void selectCategory(MissionCategory cat) {
        GtsConfig.get().missionsTab = (cat == null) ? -1 : cat.ordinal();
        GtsConfig.save();
    }

    public static void nextMissionTab() {
        List<MissionCategory> tabs = availableTabs();
        int curIdx = tabs.indexOf(selectedCategory());
        for (int i = 1; i <= tabs.size(); i++) {
            MissionCategory cand = tabs.get((curIdx + i) % tabs.size());
            if (cand == null || countMissions(cand) > 0) {
                selectCategory(cand);
                return;
            }
        }
    }

    public static List<MissionEntry> shownMissions() {
        MissionCategory sel = selectedCategory();
        List<MissionEntry> all = allMissions();
        if (sel == null) {
            return all;
        }
        List<MissionEntry> filtered = new ArrayList<>();
        for (MissionEntry m : all) {
            if (m.category() == sel) {
                filtered.add(m);
            }
        }
        return filtered;
    }

    public static int countMissions(MissionCategory cat) {
        List<MissionEntry> all = allMissions();
        if (cat == null) {
            return all.size();
        }
        int c = 0;
        for (MissionEntry m : all) {
            if (m.category() == cat) {
                c++;
            }
        }
        return c;
    }

    public static List<MissionObjective> visibleObjectives(MissionEntry m) {
        if (m.objectives() == null || m.objectives().isEmpty()) {
            return Collections.emptyList();
        }
        if (m.objectives().size() > 1) {
            return m.objectives();
        }
        MissionObjective single = m.objectives().get(0);
        if (!single.text().equalsIgnoreCase(m.title())) {
            return m.objectives();
        }
        return Collections.emptyList();
    }

    public static void clearTabHitBoxes() {
        tabHitBoxes.clear();
    }

    public static void registerTabHitBox(int x1, int y1, int x2, int y2, int tabIndex) {
        tabHitBoxes.add(new int[]{x1, y1, x2, y2, tabIndex});
    }

    public static boolean handleMouseClick(double mouseX, double mouseY) {
        GtsConfig cfg = GtsConfig.get();
        cfg.ensureLayoutsInitialized();
        if (!cfg.missionsLayout.enabled) {
            return false;
        }
        List<MissionCategory> tabs = availableTabs();
        for (int[] box : tabHitBoxes) {
            if (mouseX >= box[0] && mouseX < box[2] && mouseY >= box[1] && mouseY < box[3]) {
                int idx = box[4];
                if (idx >= 0 && idx < tabs.size()) {
                    selectCategory(tabs.get(idx));
                    return true;
                }
            }
        }
        return false;
    }

    private static List<MissionEntry> readMissionsFromQuestManager() {
        if (!questManagerChecked) {
            questManagerChecked = true;
            try {
                Class<?> qmClass = Class.forName("fr.pokeisland.client.hud.quest.QuestManager");
                qmGetInstance = qmClass.getMethod("getInstance");
                qmGetDisplayed = qmClass.getMethod("getDisplayedQuests");
                Class<?> dqClass = Class.forName("fr.pokeisland.client.hud.quest.DisplayedQuest");
                dqGetQuest = dqClass.getMethod("getQuest");
            } catch (Throwable t) {
                qmGetInstance = null;
            }
        }
        if (qmGetInstance == null) {
            return null;
        }
        try {
            Object manager = qmGetInstance.invoke(null);
            if (manager == null) {
                return null;
            }
            List<?> displayed = (List<?>) qmGetDisplayed.invoke(manager);
            if (displayed == null) {
                return null;
            }
            if (displayed.isEmpty()) {
                return Collections.emptyList();
            }
            List<MissionEntry> result = new ArrayList<>();
            for (Object dq : List.copyOf(displayed)) {
                if (dq == null) continue;
                Object quest = dqGetQuest.invoke(dq);
                if (quest != null) {
                    MissionEntry entry = toMission(quest);
                    if (!entry.done()) {
                        result.add(entry);
                    }
                }
            }
            return result;
        } catch (Throwable t) {
            return null;
        }
    }

    private static MissionEntry toMission(Object questObj) throws ReflectiveOperationException {
        String id = callStr(questObj, "questId");
        String title = callStr(questObj, "displayName");
        String desc = callStr(questObj, "description");
        String iconId = callStr(questObj, "iconId");

        List<MissionObjective> objectives = new ArrayList<>();
        Object rawObjs = callMethod(questObj, "objectives");

        StringBuilder fullText = new StringBuilder(id).append(' ').append(title).append(' ').append(desc);
        if (rawObjs instanceof List<?> list) {
            for (Object ro : list) {
                if (ro == null) continue;
                String name = callStr(ro, "name");
                String oDesc = callStr(ro, "description");
                String label = !oDesc.isBlank() ? oDesc : name;
                int cur = ((Integer) callMethod(ro, "currentProgress"));
                int max = ((Integer) callMethod(ro, "maxProgress"));
                objectives.add(new MissionObjective(label, cur, max));
                fullText.append(' ').append(name).append(' ').append(oDesc);
            }
        }

        if (title.isBlank()) {
            title = !desc.isBlank() ? desc : id;
        }

        MissionCategory cat = categorize(iconId, fullText.toString());
        int current = ((Integer) callMethod(questObj, "currentProgress"));
        int max = ((Integer) callMethod(questObj, "maxProgress"));

        return new MissionEntry(id, title, cat, current, max, objectives);
    }

    private static MissionCategory categorize(String iconId, String text) {
        String norm = normalize(text);
        if (CRAFT_PATTERN.matcher(norm).find()) return MissionCategory.CRAFT;
        if (CAPTURE_PATTERN.matcher(norm).find()) return MissionCategory.CAPTURE;
        if (MINAGE_PATTERN.matcher(norm).find()) return MissionCategory.MINAGE;
        if (RECOLTE_PATTERN.matcher(norm).find()) return MissionCategory.RECOLTE;
        if (COMBAT_PATTERN.matcher(norm).find()) return MissionCategory.COMBAT;
        if (XP_PATTERN.matcher(norm).find()) return MissionCategory.XP;

        String normIcon = normalize(iconId);
        return switch (normIcon) {
            case "pokeball" -> MissionCategory.CAPTURE;
            case "battle" -> MissionCategory.COMBAT;
            case "level", "evolution" -> MissionCategory.XP;
            default -> MissionCategory.AUTRE;
        };
    }

    private static Object callMethod(Object target, String methodName) throws ReflectiveOperationException {
        return target.getClass().getMethod(methodName).invoke(target);
    }

    private static String callStr(Object target, String methodName) throws ReflectiveOperationException {
        Object val = callMethod(target, methodName);
        if (val == null) return "";
        return FORMAT_CODES.matcher(val.toString()).replaceAll("").trim();
    }

    // =========================================================================
    // Lecture des Quêtes du Pass (BattlePass /pass)
    // =========================================================================

    public static List<PassQuest> passQuests() {
        return passData.quests != null ? passData.quests : Collections.emptyList();
    }

    public static int passLevel() {
        return passData.passLevel;
    }

    public static long passResetAt() {
        return passData.resetAt;
    }

    public static boolean passExpired() {
        return passData.resetAt > 0L && System.currentTimeMillis() > passData.resetAt;
    }

    public static boolean allPassQuestsDone() {
        List<PassQuest> qList = passQuests();
        if (qList.isEmpty()) return false;
        for (PassQuest q : qList) {
            if (!q.done()) return false;
        }
        return true;
    }

    public static String formatPassResetCountdown() {
        long r = passResetAt();
        if (r <= 0L) return null;
        long minsLeft = (r - System.currentTimeMillis()) / 60000L;
        if (minsLeft < 0L) return null;
        if (minsLeft >= 60L) {
            return (minsLeft / 60L) + "h" + String.format("%02d", minsLeft % 60L);
        }
        return minsLeft + "m";
    }

    public static void tick() {
        if (++tickCounter % 20 != 0) {
            return;
        }
        readPassLevel();

        String title1 = readVariable("quest_title_1");
        if (title1 == null || title1.isBlank()) {
            return;
        }

        List<PassQuest> fresh = new ArrayList<>();
        for (int i = 1; i <= 6; i++) {
            String title = readVariable("quest_title_" + i);
            if (title == null || title.isBlank()) {
                continue;
            }
            int cur = 0;
            int max = 0;
            String progStr = nz(readVariable("quest_progress_" + i));
            Matcher m = PROGRESS_PATTERN.matcher(progStr);
            if (m.find()) {
                cur = Integer.parseInt(m.group(1));
                max = Integer.parseInt(m.group(2));
            }
            float pct = parsePercent(readVariable("quest_progressbar_" + i), cur, max);
            String xp = nz(readVariable("quest_xp_" + i)).trim();
            fresh.add(new PassQuest(title.trim(), cur, max, pct, xp));
        }

        boolean changed = !samePassQuests(fresh, passData.quests);
        long parsedTimer = parseTimer(readVariable("quest_timer"));
        if (parsedTimer > 0L) {
            if (passData.resetAt <= 0L || Math.abs(parsedTimer - passData.resetAt) > 90000L) {
                passData.resetAt = parsedTimer;
                changed = true;
            }
        }

        if (changed && !fresh.isEmpty()) {
            List<PassQuest> newlyCompleted = new ArrayList<>();
            for (PassQuest fq : fresh) {
                for (PassQuest old : passData.quests) {
                    if (!old.title.equals(fq.title)) continue;
                    if (old.done()) {
                        fq.doneAt = old.doneAt;
                    } else if (fq.done()) {
                        fq.doneAt = System.currentTimeMillis();
                        newlyCompleted.add(fq);
                    }
                }
            }
            passData.quests = fresh;
            savePassQuests();
            for (PassQuest doneQ : newlyCompleted) {
                onQuestJustCompleted(doneQ);
            }
        }
    }

    private static void readPassLevel() {
        String raw = readVariable("battlepass_level");
        if (raw == null || raw.isBlank()) {
            return;
        }
        try {
            int lvl = (int) Math.floor(Double.parseDouble(raw.trim().replace(',', '.')));
            if (lvl >= 0 && lvl != passData.passLevel) {
                passData.passLevel = lvl;
                savePassQuests();
            }
        } catch (NumberFormatException ignored) {
        }
    }

    public static void onSystemMessage(Text message) {
        String clean = FORMAT_CODES.matcher(message.getString()).replaceAll("").trim();
        Matcher m = PASS_DONE_CHAT.matcher(normalize(clean));
        if (!m.find()) {
            return;
        }
        String questNameNorm = normalize(m.group(1));
        for (PassQuest q : passQuests()) {
            if (normalize(q.title).equals(questNameNorm) && !q.done()) {
                q.current = Math.max(q.current, q.max);
                q.percent = 100.0f;
                q.doneAt = System.currentTimeMillis();
                savePassQuests();
                onQuestJustCompleted(q);
                return;
            }
        }
    }

    private static void onQuestJustCompleted(PassQuest q) {
        if (allPassQuestsDone()) {
            String sub = passData.passLevel >= 0 ? ("Palier " + passData.passLevel + " / " + PASS_MAX_LEVEL) : "Bravo !";
            triggerAlert("Quêtes du jour terminées !", sub, 8000L);
        } else {
            String xpSuffix = (q.xp == null || q.xp.isBlank()) ? "" : ("  " + q.xp);
            triggerAlert("Quête terminée !", q.title + xpSuffix, 4000L);
        }
    }

    public static void triggerAlert(String title, String text, long durationMs) {
        alertTitle = title;
        alertText = text;
        alertAt = System.currentTimeMillis();
        alertDuration = durationMs;
    }

    public static long alertAge() {
        if (alertAt < 0L) return -1L;
        long age = System.currentTimeMillis() - alertAt;
        return age < alertDuration ? age : -1L;
    }

    public static long alertDuration() {
        return alertDuration;
    }

    public static String alertTitle() {
        return alertTitle;
    }

    public static String alertText() {
        return alertText;
    }

    /**
     * Lit une variable depuis MenuDataStore (PokeIsland-HUD), MenuVariables.raw (PokeIsland-Mod)
     * ou VariableHandler (FancyMenu).
     */
    private static String readVariable(String name) {
        if (!varProvidersChecked) {
            varProvidersChecked = true;
            try {
                Class<?> mdsClass = Class.forName("fr.pokeisland.client.menu.MenuDataStore");
                menuDataStoreInstance = mdsClass.getMethod("getInstance").invoke(null);
                menuDataStoreFindMethod = mdsClass.getMethod("find", String.class);
            } catch (Throwable ignored) {
            }
            try {
                Class<?> mvClass = Class.forName("fr.pokeisland.client.fancymenu.MenuVariables");
                menuVariablesRawMethod = mvClass.getMethod("raw", String.class);
            } catch (Throwable ignored) {
            }
            try {
                Class<?> vhClass = Class.forName("de.keksuccino.fancymenu.customization.variables.VariableHandler");
                fancyMenuGetVariableMethod = vhClass.getMethod("getVariable", String.class);
                Class<?> varClass = Class.forName("de.keksuccino.fancymenu.customization.variables.Variable");
                fancyMenuGetValueMethod = varClass.getMethod("getValue");
            } catch (Throwable ignored) {
            }
        }

        // 1. MenuDataStore (PokeIsland-HUD)
        if (menuDataStoreInstance != null && menuDataStoreFindMethod != null) {
            try {
                Object optObj = menuDataStoreFindMethod.invoke(menuDataStoreInstance, name);
                if (optObj instanceof Optional<?> opt && opt.isPresent()) {
                    String val = opt.get().toString();
                    if (!val.isBlank()) {
                        return FORMAT_CODES.matcher(val).replaceAll("");
                    }
                }
            } catch (Throwable ignored) {
            }
        }

        // 2. MenuVariables.raw (PokeIsland-Mod)
        if (menuVariablesRawMethod != null) {
            try {
                Object rawObj = menuVariablesRawMethod.invoke(null, name);
                if (rawObj != null) {
                    String val = rawObj.toString();
                    if (!val.isBlank()) {
                        return FORMAT_CODES.matcher(val).replaceAll("");
                    }
                }
            } catch (Throwable ignored) {
            }
        }

        // 3. FancyMenu VariableHandler
        if (fancyMenuGetVariableMethod != null && fancyMenuGetValueMethod != null) {
            try {
                Object varObj = fancyMenuGetVariableMethod.invoke(null, name);
                if (varObj != null) {
                    Object valObj = fancyMenuGetValueMethod.invoke(varObj);
                    if (valObj != null) {
                        return FORMAT_CODES.matcher(valObj.toString()).replaceAll("");
                    }
                }
            } catch (Throwable ignored) {
            }
        }

        return null;
    }

    private static float parsePercent(String s, int cur, int max) {
        if (s != null && !s.isBlank()) {
            try {
                float val = Float.parseFloat(s.replace('%', ' ').replace(',', '.').trim());
                return Math.max(0.0f, Math.min(100.0f, val));
            } catch (NumberFormatException ignored) {
            }
        }
        if (max > 0) {
            return Math.max(0.0f, Math.min(100.0f, (100.0f * cur) / max));
        }
        return 0.0f;
    }

    private static long parseTimer(String s) {
        if (s == null || s.isBlank()) return -1L;
        Matcher m = TIMER_PATTERN.matcher(s.toLowerCase(Locale.ROOT));
        if (!m.find() || (m.group(1) == null && m.group(2) == null && m.group(3) == null)) {
            return -1L;
        }
        long d = m.group(1) != null ? Long.parseLong(m.group(1)) : 0L;
        long h = m.group(2) != null ? Long.parseLong(m.group(2)) : 0L;
        long min = m.group(3) != null ? Long.parseLong(m.group(3)) : 0L;
        return System.currentTimeMillis() + (((d * 24L + h) * 60L + min) * 60000L);
    }

    private static boolean samePassQuests(List<PassQuest> a, List<PassQuest> b) {
        if (a == null || b == null || a.size() != b.size()) return false;
        for (int i = 0; i < a.size(); i++) {
            PassQuest qa = a.get(i);
            PassQuest qb = b.get(i);
            if (!qa.title.equals(qb.title)
                    || qa.current != qb.current
                    || qa.max != qb.max
                    || Math.abs(qa.percent - qb.percent) > 0.01f) {
                return false;
            }
        }
        return true;
    }

    private static String nz(String s) {
        return s == null ? "" : s;
    }

    private static String normalize(String s) {
        if (s == null) return "";
        return Normalizer.normalize(s, Normalizer.Form.NFD)
                .replaceAll("\\p{M}", "")
                .toLowerCase(Locale.ROOT)
                .trim();
    }
}
