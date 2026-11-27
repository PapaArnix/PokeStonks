package com.pokeisland.gts.hud;

import com.pokeisland.gts.client.GtsConfig;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.entity.Entity;
import net.minecraft.particle.DustParticleEffect;
import net.minecraft.particle.ParticleEffect;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.text.OrderedText;
import net.minecraft.text.Text;
import net.minecraft.util.math.Vec3d;
import org.joml.Vector3f;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Moteur d'effets visuels d'attaques en combat (100% client-side, zéro Mixin) :
 * détecte les attaques, coups critiques et super efficaces dans la file de messages du combat
 * et génère des projectiles, faisceaux, ondes de choc et auras selon le type et la catégorie de l'attaque.
 */
public final class PokeStonksBattleVfxManager {

    private enum Category { PHYSICAL, SPECIAL, STATUS }

    private record MoveMeta(String typeName, int rgb, Category category) {}

    private record ActiveFieldMon(UUID uuid, String name, boolean ally, Vec3d pos) {}

    private static final class ActiveVfx {
        final Vec3d start;
        final Vec3d end;
        final MoveMeta meta;
        final boolean critical;
        final boolean superEffective;
        int age = 0;
        final int maxAge;

        ActiveVfx(Vec3d start, Vec3d end, MoveMeta meta, boolean critical, boolean superEffective, int maxAge) {
            this.start = start;
            this.end = end;
            this.meta = meta;
            this.critical = critical;
            this.superEffective = superEffective;
            this.maxAge = maxAge;
        }
    }

    private static final Pattern USED_FR_1 = Pattern.compile("^(.+?)\\s+(?:a utilis[ée]|utilise)\\s+(.+?)(?:\\s*!)?$");
    private static final Pattern USED_EN = Pattern.compile("^(.+?)\\s+used\\s+(.+?)(?:\\s*!)?$");

    private static final Map<String, MoveMeta> MOVE_CACHE = new HashMap<>();
    private static final Map<Long, DustParticleEffect> DUST_CACHE = new HashMap<>();
    private static boolean moveCacheBuilt = false;

    private static final List<ActiveVfx> ACTIVE_VFX = new ArrayList<>();
    private static UUID lastBattleId = null;
    private static int processedMessageCount = 0;
    private static ActiveFieldMon lastAttacker = null;
    private static ActiveFieldMon lastDefender = null;

    private static boolean reflectionChecked = false;
    private static Object ccInstance;
    private static Method ccGetBattleMethod;
    private static Method battleGetIdMethod;
    private static Method battleGetSide1Method;
    private static Method battleGetSide2Method;
    private static Method battleGetMessagesMethod;
    private static Field queueMessagesField;
    private static Method sideGetActorsMethod;
    private static Method actorGetUuidMethod;
    private static Method actorGetActiveMethod;
    private static Method activeGetBattleMonMethod;
    private static Method monGetUuidMethod;
    private static Method monGetDisplayNameMethod;

    private static Class<?> pokemonEntityClass;
    private static Method entityGetPokemonMethod;
    private static Method pokemonGetUuidMethod;

    private PokeStonksBattleVfxManager() {}

    public static void clear() {
        ACTIVE_VFX.clear();
        lastBattleId = null;
        processedMessageCount = 0;
        lastAttacker = null;
        lastDefender = null;
    }

    public static void tick(MinecraftClient client) {
        if (client == null || client.player == null || client.world == null) {
            clear();
            return;
        }
        GtsConfig cfg = GtsConfig.get();
        if (!cfg.battleAttackAnimations) {
            if (!ACTIVE_VFX.isEmpty()) ACTIVE_VFX.clear();
            return;
        }

        initReflection();
        if (ccInstance == null || ccGetBattleMethod == null) {
            return;
        }

        try {
            Object battle = ccGetBattleMethod.invoke(ccInstance);
            if (battle == null) {
                if (lastBattleId != null) clear();
                return;
            }

            UUID battleId = battleGetIdMethod != null ? (UUID) battleGetIdMethod.invoke(battle) : null;
            if (battleId != null && !battleId.equals(lastBattleId)) {
                clear();
                lastBattleId = battleId;
            }

            processNewMessages(client, battle);
            if (!ACTIVE_VFX.isEmpty()) {
                stepActiveVfx(client.world);
            }
        } catch (Throwable ignored) {
        }
    }

    private static void processNewMessages(MinecraftClient client, Object battle) {
        if (battleGetMessagesMethod == null || queueMessagesField == null) return;
        try {
            Object queue = battleGetMessagesMethod.invoke(battle);
            Object listObj = queue != null ? queueMessagesField.get(queue) : null;
            if (!(listObj instanceof List<?> rawList)) return;

            int size = rawList.size();
            if (size < processedMessageCount) {
                processedMessageCount = 0;
            }
            if (size == processedMessageCount) {
                return;
            }

            List<ActiveFieldMon> fieldMons = collectFieldMons(client);
            for (int i = processedMessageCount; i < size; i++) {
                String line = extractPlainLine(rawList.get(i));
                if (!line.isEmpty()) {
                    handleBattleLine(client.world, line, fieldMons);
                }
            }
            processedMessageCount = size;
        } catch (Throwable ignored) {
        }
    }

    private static void handleBattleLine(ClientWorld world, String line, List<ActiveFieldMon> fieldMons) {
        String lower = line.toLowerCase(Locale.ROOT);

        // Coup critique ou super efficace : onde de choc supplémentaire sur le défenseur
        if (lower.contains("coup critique") || lower.contains("critical hit")) {
            if (lastDefender != null) {
                ACTIVE_VFX.add(new ActiveVfx(lastDefender.pos(), lastDefender.pos(),
                        new MoveMeta("normal", 0xFFE74B, Category.PHYSICAL), true, false, 8));
            }
            return;
        }
        if (lower.contains("super efficace") || lower.contains("super effective")) {
            if (lastDefender != null) {
                ACTIVE_VFX.add(new ActiveVfx(lastDefender.pos(), lastDefender.pos(),
                        new MoveMeta("fire", 0xFF5A36, Category.PHYSICAL), false, true, 10));
            }
            return;
        }

        Matcher m = USED_FR_1.matcher(line);
        if (!m.matches()) {
            m = USED_EN.matcher(line);
        }
        if (!m.matches()) {
            return;
        }

        String actorName = m.group(1).trim();
        String moveName = m.group(2).trim();
        MoveMeta meta = lookupMove(moveName);

        ActiveFieldMon attacker = findByName(fieldMons, actorName);
        if (attacker == null && !fieldMons.isEmpty()) {
            attacker = fieldMons.get(0);
        }
        if (attacker == null) return;

        ActiveFieldMon defender = findOpponent(fieldMons, attacker);
        if (defender == null) {
            defender = attacker;
        }
        lastAttacker = attacker;
        lastDefender = defender;

        int maxAge = switch (meta.category()) {
            case SPECIAL -> 12;
            case PHYSICAL -> 9;
            case STATUS -> 14;
        };
        ACTIVE_VFX.add(new ActiveVfx(attacker.pos(), defender.pos(), meta, false, false, maxAge));
    }

    private static void stepActiveVfx(ClientWorld world) {
        Iterator<ActiveVfx> it = ACTIVE_VFX.iterator();
        while (it.hasNext()) {
            ActiveVfx v = it.next();
            if (v.critical || v.superEffective) {
                spawnImpactRing(world, v.end, v.meta.rgb(), v.age / (float) v.maxAge, v.critical);
            } else {
                switch (v.meta.category()) {
                    case SPECIAL -> spawnBeamStep(world, v);
                    case PHYSICAL -> spawnPhysicalStep(world, v);
                    case STATUS -> spawnStatusAuraStep(world, v);
                }
            }
            v.age++;
            if (v.age >= v.maxAge) {
                it.remove();
            }
        }
    }

    private static void spawnBeamStep(ClientWorld world, ActiveVfx v) {
        float t = Math.min(1.0f, (v.age + 1) / 8.0f);
        Vec3d cur = v.start.lerp(v.end, t);
        ParticleEffect typeParticle = particleForType(v.meta.typeName());
        DustParticleEffect dust = dustOf(v.meta.rgb(), 1.35f);

        for (int k = 0; k < 4; k++) {
            double jx = (Math.random() - 0.5) * 0.25;
            double jy = (Math.random() - 0.5) * 0.25;
            double jz = (Math.random() - 0.5) * 0.25;
            world.addParticle(dust, cur.x + jx, cur.y + jy, cur.z + jz, 0.0, 0.02, 0.0);
            if (typeParticle != null && k % 2 == 0) {
                world.addParticle(typeParticle, cur.x + jx, cur.y + jy, cur.z + jz, 0.0, 0.03, 0.0);
            }
        }

        if (v.age == 7 || v.age == 9) {
            spawnBurst(world, v.end, v.meta.rgb(), typeParticle, 12);
        }
    }

    private static void spawnPhysicalStep(ClientWorld world, ActiveVfx v) {
        if (v.age < 4) {
            float t = (v.age + 1) / 4.0f;
            Vec3d cur = v.start.lerp(v.end, t);
            DustParticleEffect dust = dustOf(v.meta.rgb(), 1.1f);
            world.addParticle(dust, cur.x, cur.y, cur.z, 0.0, 0.04, 0.0);
        } else if (v.age == 4) {
            ParticleEffect tp = particleForType(v.meta.typeName());
            spawnBurst(world, v.end, v.meta.rgb(), tp != null ? tp : ParticleTypes.CRIT, 16);
        } else {
            spawnImpactRing(world, v.end, v.meta.rgb(), (v.age - 4) / 5.0f, false);
        }
    }

    private static void spawnStatusAuraStep(ClientWorld world, ActiveVfx v) {
        double angle = v.age * 0.85;
        double radius = 0.75;
        double px = v.start.x + Math.cos(angle) * radius;
        double py = v.start.y - 0.3 + v.age * 0.09;
        double pz = v.start.z + Math.sin(angle) * radius;
        world.addParticle(dustOf(v.meta.rgb(), 1.25f), px, py, pz, 0.0, 0.04, 0.0);
        world.addParticle(ParticleTypes.END_ROD, px, py, pz, 0.0, 0.03, 0.0);
    }

    private static void spawnBurst(ClientWorld world, Vec3d center, int rgb, ParticleEffect extra, int count) {
        DustParticleEffect dust = dustOf(rgb, 1.45f);
        for (int i = 0; i < count; i++) {
            double vx = (Math.random() - 0.5) * 0.28;
            double vy = Math.random() * 0.22;
            double vz = (Math.random() - 0.5) * 0.28;
            world.addParticle(dust, center.x, center.y, center.z, vx, vy, vz);
            if (extra != null && i % 2 == 0) {
                world.addParticle(extra, center.x, center.y, center.z, vx * 0.8, vy * 0.8, vz * 0.8);
            }
        }
    }

    private static void spawnImpactRing(ClientWorld world, Vec3d center, int rgb, float progress, boolean crit) {
        double radius = 0.4 + progress * 1.5;
        DustParticleEffect dust = dustOf(rgb, 1.4f);
        int pts = 12;
        for (int i = 0; i < pts; i++) {
            double a = (Math.PI * 2.0 * i) / pts;
            double px = center.x + Math.cos(a) * radius;
            double pz = center.z + Math.sin(a) * radius;
            world.addParticle(dust, px, center.y - 0.3, pz, 0.0, 0.04, 0.0);
            if (crit && i % 3 == 0) {
                world.addParticle(ParticleTypes.CRIT, px, center.y, pz, 0.0, 0.08, 0.0);
            }
        }
    }

    private static DustParticleEffect dustOf(int rgb, float scale) {
        long key = (((long) (rgb & 0x00FFFFFF)) << 16) | (Math.round(scale * 100.0f) & 0xFFFFL);
        DustParticleEffect cached = DUST_CACHE.get(key);
        if (cached != null) return cached;
        if (DUST_CACHE.size() > 128) DUST_CACHE.clear();
        float r = ((rgb >> 16) & 0xFF) / 255.0f;
        float g = ((rgb >> 8) & 0xFF) / 255.0f;
        float b = (rgb & 0xFF) / 255.0f;
        DustParticleEffect created = new DustParticleEffect(new Vector3f(r, g, b), scale);
        DUST_CACHE.put(key, created);
        return created;
    }

    private static ParticleEffect particleForType(String type) {
        return switch (type.toLowerCase(Locale.ROOT)) {
            case "fire" -> ParticleTypes.FLAME;
            case "water" -> ParticleTypes.SPLASH;
            case "electric" -> ParticleTypes.ELECTRIC_SPARK;
            case "ice" -> ParticleTypes.SNOWFLAKE;
            case "grass" -> ParticleTypes.HAPPY_VILLAGER;
            case "psychic", "fairy" -> ParticleTypes.END_ROD;
            case "ghost", "dark" -> ParticleTypes.PORTAL;
            case "dragon" -> ParticleTypes.DRAGON_BREATH;
            case "poison" -> ParticleTypes.WITCH;
            case "fighting", "rock", "ground", "steel" -> ParticleTypes.CRIT;
            default -> ParticleTypes.CLOUD;
        };
    }

    private static List<ActiveFieldMon> collectFieldMons(MinecraftClient client) {
        List<ActiveFieldMon> out = new ArrayList<>();
        if (client.world == null || client.player == null || battleGetSide1Method == null || sideGetActorsMethod == null) {
            return out;
        }
        Map<UUID, Vec3d> entityPositions = new HashMap<>();
        if (pokemonEntityClass != null && entityGetPokemonMethod != null && pokemonGetUuidMethod != null) {
            for (Entity ent : client.world.getEntities()) {
                if (pokemonEntityClass.isInstance(ent)) {
                    try {
                        Object poke = entityGetPokemonMethod.invoke(ent);
                        if (poke != null && pokemonGetUuidMethod.invoke(poke) instanceof UUID id) {
                            entityPositions.put(id, ent.getPos().add(0.0, ent.getHeight() * 0.55, 0.0));
                        }
                    } catch (Throwable ignored) {
                    }
                }
            }
        }

        try {
            Object battle = ccGetBattleMethod.invoke(ccInstance);
            if (battle == null) return out;
            Object s1 = battleGetSide1Method.invoke(battle);
            Object s2 = battleGetSide2Method.invoke(battle);
            UUID pUuid = client.player.getUuid();
            boolean s2IsAlly = sideContainsPlayer(s2, pUuid) && !sideContainsPlayer(s1, pUuid);
            collectSideMons(s2IsAlly ? s2 : s1, true, entityPositions, out);
            collectSideMons(s2IsAlly ? s1 : s2, false, entityPositions, out);
        } catch (Throwable ignored) {
        }
        return out;
    }

    private static boolean sideContainsPlayer(Object side, UUID pUuid) {
        if (side == null || pUuid == null || sideGetActorsMethod == null || actorGetUuidMethod == null) return false;
        try {
            if (sideGetActorsMethod.invoke(side) instanceof List<?> actors) {
                for (Object a : actors) {
                    if (a != null && pUuid.equals(actorGetUuidMethod.invoke(a))) return true;
                }
            }
        } catch (Throwable ignored) {
        }
        return false;
    }

    private static void collectSideMons(Object side, boolean ally, Map<UUID, Vec3d> entityPositions, List<ActiveFieldMon> out) {
        if (side == null || sideGetActorsMethod == null || actorGetActiveMethod == null) return;
        try {
            if (!(sideGetActorsMethod.invoke(side) instanceof List<?> actors)) return;
            for (Object actor : actors) {
                if (actor == null || !(actorGetActiveMethod.invoke(actor) instanceof List<?> actList)) continue;
                for (Object act : actList) {
                    if (act == null || activeGetBattleMonMethod == null) continue;
                    Object mon = activeGetBattleMonMethod.invoke(act);
                    if (mon == null) continue;
                    UUID id = monGetUuidMethod != null ? (UUID) monGetUuidMethod.invoke(mon) : null;
                    String name = "";
                    if (monGetDisplayNameMethod != null && monGetDisplayNameMethod.invoke(mon) instanceof Text txt) {
                        name = txt.getString().trim();
                    }
                    Vec3d pos = id != null ? entityPositions.get(id) : null;
                    if (pos != null) {
                        out.add(new ActiveFieldMon(id, name, ally, pos));
                    }
                }
            }
        } catch (Throwable ignored) {
        }
    }

    private static ActiveFieldMon findByName(List<ActiveFieldMon> list, String actorName) {
        if (actorName == null || actorName.isEmpty()) return null;
        String low = actorName.toLowerCase(Locale.ROOT);
        for (ActiveFieldMon m : list) {
            if (!m.name().isEmpty() && (m.name().equalsIgnoreCase(actorName) || low.contains(m.name().toLowerCase(Locale.ROOT)))) {
                return m;
            }
        }
        return null;
    }

    private static ActiveFieldMon findOpponent(List<ActiveFieldMon> list, ActiveFieldMon attacker) {
        for (ActiveFieldMon m : list) {
            if (m.ally() != attacker.ally()) return m;
        }
        return null;
    }

    private static MoveMeta lookupMove(String rawName) {
        ensureMoveCache();
        if (rawName != null) {
            MoveMeta found = MOVE_CACHE.get(rawName.trim().toLowerCase(Locale.ROOT));
            if (found != null) return found;
        }
        return new MoveMeta("normal", 0xFFE74B, Category.PHYSICAL);
    }

    private static void ensureMoveCache() {
        if (moveCacheBuilt) return;
        moveCacheBuilt = true;
        try {
            Class<?> movesClass = Class.forName("com.cobblemon.mod.common.api.moves.Moves");
            Method allMethod = movesClass.getMethod("all");
            Object listObj = allMethod.invoke(null);
            if (!(listObj instanceof List<?> list)) return;

            Class<?> mtClass = Class.forName("com.cobblemon.mod.common.api.moves.MoveTemplate");
            Method getNameM = mtClass.getMethod("getName");
            Method getDispM = mtClass.getMethod("getDisplayName");
            Method getTypeM = mtClass.getMethod("getElementalType");
            Method getCatM = mtClass.getMethod("getDamageCategory");

            Class<?> typeClass = Class.forName("com.cobblemon.mod.common.api.types.ElementalType");
            Method typeNameM = typeClass.getMethod("getName");
            Method typeHueM = typeClass.getMethod("getHue");

            for (Object tpl : list) {
                if (tpl == null) continue;
                Object elType = getTypeM.invoke(tpl);
                String tName = elType != null ? String.valueOf(typeNameM.invoke(elType)) : "normal";
                int rgb = (elType != null && typeHueM.invoke(elType) instanceof Number n) ? (n.intValue() & 0x00FFFFFF) : 0xFFE74B;
                Object catObj = getCatM.invoke(tpl);
                String cs = catObj != null ? catObj.toString().toUpperCase(Locale.ROOT) : "";
                Category cat = cs.contains("SPEC") ? Category.SPECIAL : (cs.contains("STAT") ? Category.STATUS : Category.PHYSICAL);
                MoveMeta meta = new MoveMeta(tName, rgb, cat);

                Object internal = getNameM.invoke(tpl);
                if (internal != null) MOVE_CACHE.put(internal.toString().toLowerCase(Locale.ROOT), meta);
                if (getDispM.invoke(tpl) instanceof Text txt) {
                    String disp = txt.getString().trim().toLowerCase(Locale.ROOT);
                    if (!disp.isEmpty()) MOVE_CACHE.put(disp, meta);
                }
            }
        } catch (Throwable ignored) {
        }
    }

    private static String extractPlainLine(Object item) {
        if (item instanceof OrderedText ot) {
            StringBuilder sb = new StringBuilder();
            ot.accept((idx, style, cp) -> {
                sb.appendCodePoint(cp);
                return true;
            });
            return sb.toString().replaceAll("(?i)[§&][0-9A-FK-OR]", "").trim();
        }
        return "";
    }

    private static void initReflection() {
        if (reflectionChecked) return;
        reflectionChecked = true;
        try {
            Class<?> ccClass = Class.forName("com.cobblemon.mod.common.client.CobblemonClient");
            ccInstance = ccClass.getField("INSTANCE").get(null);
            ccGetBattleMethod = ccClass.getMethod("getBattle");

            Class<?> battleClass = Class.forName("com.cobblemon.mod.common.client.battle.ClientBattle");
            battleGetIdMethod = battleClass.getMethod("getBattleId");
            battleGetSide1Method = battleClass.getMethod("getSide1");
            battleGetSide2Method = battleClass.getMethod("getSide2");
            battleGetMessagesMethod = battleClass.getMethod("getMessages");

            Class<?> queueClass = Class.forName("com.cobblemon.mod.common.client.battle.ClientBattleMessageQueue");
            queueMessagesField = queueClass.getDeclaredField("messages");
            queueMessagesField.setAccessible(true);

            Class<?> sideClass = Class.forName("com.cobblemon.mod.common.client.battle.ClientBattleSide");
            sideGetActorsMethod = sideClass.getMethod("getActors");

            Class<?> actorClass = Class.forName("com.cobblemon.mod.common.client.battle.ClientBattleActor");
            actorGetUuidMethod = actorClass.getMethod("getUuid");
            actorGetActiveMethod = actorClass.getMethod("getActivePokemon");

            Class<?> actClass = Class.forName("com.cobblemon.mod.common.client.battle.ActiveClientBattlePokemon");
            activeGetBattleMonMethod = actClass.getMethod("getBattlePokemon");

            Class<?> monClass = Class.forName("com.cobblemon.mod.common.client.battle.ClientBattlePokemon");
            monGetUuidMethod = monClass.getMethod("getUuid");
            monGetDisplayNameMethod = monClass.getMethod("getDisplayName");

            pokemonEntityClass = Class.forName("com.cobblemon.mod.common.entity.pokemon.PokemonEntity");
            entityGetPokemonMethod = pokemonEntityClass.getMethod("getPokemon");
            Class<?> pokeClass = Class.forName("com.cobblemon.mod.common.pokemon.Pokemon");
            pokemonGetUuidMethod = pokeClass.getMethod("getUuid");
        } catch (Throwable ignored) {
        }
    }
}
