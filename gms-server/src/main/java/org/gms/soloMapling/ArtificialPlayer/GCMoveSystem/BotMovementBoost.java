package org.gms.soloMapling.ArtificialPlayer.GCMoveSystem;

import org.gms.client.Character;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

final class BotMovementBoost {

    private record Boost(int mapId, double multiplier) {
    }

    private record JumpBoost(int mapId, int jumpStat) {
    }

    private static final Map<Integer, Boost> BOOSTS = new ConcurrentHashMap<>();
    private static final Map<Integer, JumpBoost> JUMP_BOOSTS = new ConcurrentHashMap<>();
    private static final Map<Integer, Integer> MOVEMENTSKILLS_EXEMPTS = new ConcurrentHashMap<>();

    private BotMovementBoost() {
    }

    static void register(Character bot, int mapId, double multiplier) {
        if (bot == null || multiplier <= 1.0) {
            return;
        }
        BOOSTS.put(bot.getId(), new Boost(mapId, multiplier));
    }

    static void clear(Character bot) {
        if (bot != null) {
            BOOSTS.remove(bot.getId());
        }
    }

    static boolean hasSpeed(Character bot) {
        return bot != null && BOOSTS.containsKey(bot.getId());
    }

    static double multiplierFor(Character bot) {
        if (bot == null) {
            return 1.0;
        }
        Boost boost = BOOSTS.get(bot.getId());
        if (boost == null || bot.getMap() == null || bot.getMapId() != boost.mapId()) {
            return 1.0;
        }
        return boost.multiplier();
    }

    static int boostedSpeedStat(Character bot, int totalSpeed) {
        double multiplier = multiplierFor(bot);
        return multiplier == 1.0 ? totalSpeed : (int) Math.round(totalSpeed * multiplier);
    }

    static void registerJump(Character bot, int mapId, int jumpStat) {
        if (bot == null || jumpStat <= 0 || jumpStat > BotMovementProfile.MAX_JUMP_OVERRIDE_STAT) {
            return;
        }
        JUMP_BOOSTS.put(bot.getId(), new JumpBoost(mapId, jumpStat));
    }

    static void clearJump(Character bot) {
        if (bot != null) {
            JUMP_BOOSTS.remove(bot.getId());
        }
    }

    static boolean hasJump(Character bot) {
        return bot != null && JUMP_BOOSTS.containsKey(bot.getId());
    }

    static int jumpStatFor(Character bot, int current) {
        if (bot == null) {
            return current;
        }
        JumpBoost boost = JUMP_BOOSTS.get(bot.getId());
        if (boost == null || bot.getMap() == null || bot.getMapId() != boost.mapId()) {
            return current;
        }
        return boost.jumpStat();
    }


    static boolean movementSkillsExemptFor(Character bot) {
        if (bot == null) {
            return false;
        }
        Integer mapId = MOVEMENTSKILLS_EXEMPTS.get(bot.getId());
        return mapId != null && bot.getMap() != null && bot.getMapId() == mapId;
    }

    static void registerMovementSkillsExempt(Character bot, int mapId) {
        if (bot == null) {
            return;
        }
        MOVEMENTSKILLS_EXEMPTS.put(bot.getId(), mapId);
    }

    static void clearMovementSkillsExempt(Character bot) {
        if (bot != null) {
            MOVEMENTSKILLS_EXEMPTS.remove(bot.getId());
        }
    }

    static boolean hasMovementSkillsExempt(Character bot) {
        return bot != null && MOVEMENTSKILLS_EXEMPTS.containsKey(bot.getId());
    }
}
