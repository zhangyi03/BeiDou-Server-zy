package org.gms.soloMapling.ArtificialPlayer.BotTypes.HPQ;

import org.gms.client.Character;
import org.gms.scripting.event.EventInstanceManager;
import org.gms.server.maps.MapleMap;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.gms.soloMapling.ArtificialPlayer.BotHelpers;
import org.gms.soloMapling.ArtificialPlayer.BotRuntime.BotTaskMode;
import org.gms.soloMapling.server.ExecutorServiceManager;

public final class HenesysPqAutoStart {
    private static final Logger log = LoggerFactory.getLogger(HenesysPqAutoStart.class);

    private static final long POLL_MS = 500L;
    private static final long SLEEP_SLICE_MS = 100L;
    private static final int MIN_WORKERS = 1;
    private static final String PLANNED_PROPERTY = "yuemiaoAutoStartPlanned";

    private HenesysPqAutoStart() {
    }

    public static void onPlayerEntry(EventInstanceManager eim, Character player) {
        try {
            if (eim == null || player == null || eim.isEventDisposed()) {
                return;
            }
            if (BotHelpers.isBot(player) || eim.getLeader() != player) {
                return;
            }
            if (eim.getProperty(PLANNED_PROPERTY) != null) {
                return;
            }
            eim.setProperty(PLANNED_PROPERTY, "1");
            log.info("[yuemiao] auto-start planned leader={} delay={}ms",
                    player.getId(), HenesysPqPlan.AUTO_START_DELAY_MS);
            ExecutorServiceManager.runAsync(() -> autoStart(eim));
        } catch (Throwable ignored) {
        }
    }

    private static void autoStart(EventInstanceManager eim) {
        if (!sleepIfAlive(eim, HenesysPqPlan.AUTO_START_DELAY_MS)) {
            return;
        }
        long waitDeadline = System.currentTimeMillis() + HenesysPqPlan.AUTO_START_WORKER_WAIT_MS;
        int bots = workersOnEntryMap(eim);
        while (bots < MIN_WORKERS && System.currentTimeMillis() < waitDeadline) {
            if (!sleepIfAlive(eim, POLL_MS)) {
                return;
            }
            bots = workersOnEntryMap(eim);
        }
        Character leader = leaderOnEntryMap(eim);
        if (leader == null) {
            log.info("[yuemiao] auto-start skipped: 队长已不在迎月花山丘");
            return;
        }
        if (bots < MIN_WORKERS) {
            log.info("[yuemiao] auto-start skipped: 机器人未到齐 bots={} wanted>={}",
                    bots, MIN_WORKERS);
            return;
        }
        log.info("[yuemiao] auto-start bots={} workers={} leader={}",
                bots, Math.min(bots, HenesysPqTask.MAX_WORKERS), leader.getId());
        HenesysPqTask.startSilently(leader);
    }

    private static int workersOnEntryMap(EventInstanceManager eim) {
        MapleMap map = eim.getMapInstance(HenesysPqPlan.MAP_ID);
        if (map == null) {
            return 0;
        }
        int count = 0;
        for (Character chr : map.getAllPlayers()) {
            if (chr != null && BotHelpers.isBot(chr) && chr.isAlive() && !BotTaskMode.isActive(chr)) {
                count++;
            }
        }
        return count;
    }

    private static Character leaderOnEntryMap(EventInstanceManager eim) {
        MapleMap map = eim.getMapInstance(HenesysPqPlan.MAP_ID);
        Character leader = eim.getLeader();
        if (map == null || leader == null || BotHelpers.isBot(leader) || !leader.isAlive()) {
            return null;
        }
        return leader.getMap() == map ? leader : null;
    }

    private static boolean sleepIfAlive(EventInstanceManager eim, long ms) {
        long deadline = System.currentTimeMillis() + ms;
        while (System.currentTimeMillis() < deadline) {
            if (eim.isEventDisposed()) {
                return false;
            }
            try {
                Thread.sleep(SLEEP_SLICE_MS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return false;
            }
        }
        return !eim.isEventDisposed();
    }
}
