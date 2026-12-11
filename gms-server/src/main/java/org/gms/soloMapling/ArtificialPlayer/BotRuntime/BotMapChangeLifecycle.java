package org.gms.soloMapling.ArtificialPlayer.BotRuntime;

import org.gms.client.Character;
import org.gms.scripting.event.EventInstanceManager;
import org.gms.server.maps.MapleMap;
import org.gms.soloMapling.BotRegistry;
import org.gms.soloMapling.ArtificialPlayer.BotRuntime.BotTaskMode;
import org.gms.soloMapling.ArtificialPlayer.GCMoveSystem.GCMovement;

public final class BotMapChangeLifecycle {
    private static final ThreadLocal<ExpectedTaskMapChange> EXPECTED_TASK_MAP_CHANGE = new ThreadLocal<>();

    private BotMapChangeLifecycle() {
    }

    public static boolean changeMapWithinTask(Character bot, EventInstanceManager eim, MapleMap targetMap,
                                              Runnable mapChange) {
        if (bot == null || eim == null || targetMap == null || mapChange == null
                || bot.getEventInstance() != eim || eim.getMapInstance(targetMap.getId()) != targetMap) {
            return false;
        }
        EXPECTED_TASK_MAP_CHANGE.set(new ExpectedTaskMapChange(bot.getId(), eim, targetMap));
        try {
            mapChange.run();
            return bot.getMap() == targetMap && bot.getEventInstance() == eim;
        } finally {
            EXPECTED_TASK_MAP_CHANGE.remove();
        }
    }

    public static boolean resetIfBot(Character chr) {
        if (chr == null || !BotRegistry.isBot(chr.getId())) {
            return false;
        }
        ExpectedTaskMapChange expected = EXPECTED_TASK_MAP_CHANGE.get();
        if (expected != null && expected.matches(chr)) {
            return true;
        }
        try {
            BotTaskMode.releaseForMapChange(chr);
            BotBossEncounterRegistry.clearBotBossCombat(chr.getId());
            BotBossEncounterRegistry.clearBossMode(chr.getId());
            GCMovement.stop(chr);
            GCMovement.recover(chr);
            return true;
        } catch (Throwable ignored) {
            return false;
        }
    }

    private record ExpectedTaskMapChange(int botId, EventInstanceManager eim, MapleMap targetMap) {
        private boolean matches(Character bot) {
            return bot.getId() == botId && bot.getEventInstance() == eim && bot.getMap() == targetMap;
        }
    }
}
