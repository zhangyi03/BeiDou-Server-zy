package org.gms.soloMapling.ArtificialPlayer.BotTypes.HPQ;

import java.util.ArrayList;
import java.util.List;

import org.gms.client.Character;
import org.gms.scripting.event.EventInstanceManager;
import org.gms.server.maps.MapleMap;
import org.gms.soloMapling.BotRegistry;
import org.gms.soloMapling.ArtificialPlayer.BotHelpers;
import org.gms.soloMapling.ArtificialPlayer.BotRuntime.BotTaskMode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public final class HenesysPqExitCleanup {

    private static final Logger log = LoggerFactory.getLogger(HenesysPqExitCleanup.class);
    private static final ThreadLocal<Boolean> CLEANING = ThreadLocal.withInitial(() -> Boolean.FALSE);

    private HenesysPqExitCleanup() {
    }

    public static void cleanupParticipant(EventInstanceManager eim, Character participant) {
        if (!belongsTo(eim, participant)) {
            return;
        }
        if (!BotHelpers.isBot(participant)) {
            return;
        }
        BotTaskMode.abortForEventExit(participant);
    }

    public static void cleanupEvent(EventInstanceManager eim) {
        if (eim == null) {
            return;
        }
        // 送回招募图时会 unregisterPlayer，脚本的 playerUnregistered 又会回调 cleanupEvent，这里挡住重入。
        if (Boolean.TRUE.equals(CLEANING.get())) {
            return;
        }
        CLEANING.set(Boolean.TRUE);
        try {
            HenesysPqTask.abortForEventExit(eim);
            List<Character> participants = eim.getPlayers();
            if (participants != null) {
                for (Character participant : participants) {
                    cleanupParticipant(eim, participant);
                }
            }
            returnStrays(eim);
        } finally {
            CLEANING.remove();
        }
    }

    private static void returnStrays(EventInstanceManager eim) {
        List<Character> strays = new ArrayList<>();
        try {
            // 全服扫描：覆盖「end(eim) 的 playerExit 又把人拉回 910010300 退出图」、
            // 以及「activeRun 已结束、机器人仍挂在事件实例/事件地图上」这些兜底场景。
            for (Character bot : BotRegistry.all()) {
                if (bot == null || !BotHelpers.isBot(bot)) {
                    continue;
                }
                if (bot.getMapId() == HenesysPqPlan.RECRUIT_MAP_ID) {
                    continue;
                }
                MapleMap map = bot.getMap();
                boolean inEvent = bot.getEventInstance() == eim
                        || (map != null && map.getEventInstance() == eim)
                        || (bot.getMapId() >= HenesysPqPlan.EVENT_MAP_MIN_ID
                                && bot.getMapId() <= HenesysPqPlan.EVENT_MAP_MAX_ID);
                if (inEvent && !strays.contains(bot)) {
                    strays.add(bot);
                }
            }
        } catch (RuntimeException e) {
            log.warn("[yuemiao] exit-sweep registry-failed err={}", e.toString());
        }
        try {
            MapleMap map = eim.getMapInstance(HenesysPqPlan.MAP_ID);
            if (map != null) {
                for (Character chr : map.getAllPlayers()) {
                    if (chr != null && BotHelpers.isBot(chr) && !strays.contains(chr)) {
                        strays.add(chr);
                    }
                }
            }
        } catch (RuntimeException e) {
            log.warn("[yuemiao] exit-sweep map-failed err={}", e.toString());
        }
        List<Character> participants = eim.getPlayers();
        if (participants != null) {
            for (Character participant : participants) {
                if (participant != null && BotHelpers.isBot(participant)
                        && !strays.contains(participant)) {
                    strays.add(participant);
                }
            }
        }
        if (!strays.isEmpty()) {
            log.info("[yuemiao] exit-sweep strays={} ids={}",
                    strays.size(), strays.stream().map(Character::getId).toList());
            HenesysPqTask.returnBotsToRecruit(eim, strays);
        }
    }

    private static boolean belongsTo(EventInstanceManager eim, Character participant) {
        if (eim == null || participant == null) {
            return false;
        }
        EventInstanceManager current = participant.getEventInstance();
        return current == eim
                || (current == null && eim.getPlayerById(participant.getId()) == participant);
    }
}
