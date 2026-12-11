package org.gms.soloMapling.ArtificialPlayer.BotTypes.OPQ;

import org.gms.client.Character;
import org.gms.scripting.event.EventInstanceManager;
import org.gms.server.maps.MapleMap;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.gms.soloMapling.ArtificialPlayer.BotHelpers;
import org.gms.soloMapling.ArtificialPlayer.BotRuntime.BotTaskMode;
import org.gms.soloMapling.server.ExecutorServiceManager;

public final class OrbisPqAutoStart {
    private static final Logger log = LoggerFactory.getLogger(OrbisPqAutoStart.class);

    private static final long POLL_MS = 500L;
    private static final long SLEEP_SLICE_MS = 100L;

    static final String STAGE_CLEARED_NOTICE_PROPERTY = "nvshenStageClearedNotice";

    private static final String LAST_MAP_PROPERTY = "nvshenAutoStartLastMap";
    private static final String LAST_AT_PROPERTY = "nvshenAutoStartLastAt";
    private static final long REPLAN_COOLDOWN_MS = 8_000L;
    private static final int START_RETRY_MAX = 3;
    private static final long START_RETRY_INTERVAL_MS = 5_000L;

    private OrbisPqAutoStart() {
    }

    public static void onLeaderChangedMap(EventInstanceManager eim, Character player, int mapId) {
        plan(eim, player, mapId);
    }

    public static void onPlayerEntry(EventInstanceManager eim, Character player) {
        if (player == null) {
            return;
        }
        plan(eim, player, player.getMapId());
    }

    private static void plan(EventInstanceManager eim, Character player, int mapId) {
        try {
            if (eim == null || player == null || eim.isEventDisposed()) {
                return;
            }
            if (BotHelpers.isBot(player) || eim.getLeader() != player) {
                return;
            }
            if (!OrbisPqPlan.isInside(mapId)) {
                return;
            }
            if ("1".equals(eim.getProperty(OrbisPqExitCleanup.PROP_DISBANDED))) {
                // 队伍已解散：队长之后自己走到别的副本图，也不要再把机器人拉回来重跑。
                log.info("[nvshen] auto-start skipped map={} reason=party-disbanded", mapId);
                return;
            }
            if (!silentStartAllowed(mapId)) {
                log.info("[nvshen] auto-start skipped map={}（命令失活图：中央塔 + bonus 子树除奖励房）", mapId);
                return;
            }
            if (isLoungeSubRoom(mapId)) {
                log.info("[nvshen] auto-start skipped map={}（大厅附属房间不触发自动启动）", mapId);
                return;
            }
            if (stageAlreadyCleared(eim, mapId)) {
                String prop = OrbisPqRoute.stageClearPropertyForMap(mapId);
                log.info("[nvshen] auto-start skipped map={} reason=stage-cleared {}={}"
                                + "（本关已通关，不重复执行关卡流程；需重跑请队长显式 @nvshen）",
                        mapId, prop, prop == null ? -1 : eim.getIntProperty(prop));
                eim.setProperty(STAGE_CLEARED_NOTICE_PROPERTY, String.valueOf(mapId));
                return;
            }
            long now = System.currentTimeMillis();
            if (!shouldReplan(parseLong(eim.getProperty(LAST_MAP_PROPERTY)),
                    parseLong(eim.getProperty(LAST_AT_PROPERTY)), mapId, now, REPLAN_COOLDOWN_MS)) {
                return;
            }
            eim.setProperty(LAST_MAP_PROPERTY, String.valueOf(mapId));
            eim.setProperty(LAST_AT_PROPERTY, String.valueOf(now));
            log.info("[nvshen] auto-start planned leader={} map={} delay={}ms",
                    player.getId(), mapId, OrbisPqPlan.AUTO_START_DELAY_MS);
            // 机器人一关跑完就原地待命，不会自己跨图：直接把它们瞬移到队长所在图，
            // 到图后由本图关卡逻辑自动开跑（不再走「跟随队长 + 走传送门」那套）。
            try {
                OrbisPqTask.summonWorkersToLeaderMap(eim, player);
            } catch (Throwable summonError) {
                log.info("[nvshen] summon-workers failed: {}", summonError.toString());
            }
            ExecutorServiceManager.runAsync(() -> autoStart(eim, player, mapId));
        } catch (Throwable ignored) {
        }
    }

    static boolean silentStartAllowed(int mapId) {
        return !OrbisPqPlan.isCommandDisabledMap(mapId);
    }

    static boolean isLoungeSubRoom(int mapId) {
        return mapId != OrbisPqPlan.MAP_LOUNGE && OrbisPqPlan.LOUNGE_ZONE_MAPS.contains(mapId);
    }

    static boolean stageAlreadyCleared(EventInstanceManager eim, int mapId) {
        String property = OrbisPqRoute.stageClearPropertyForMap(mapId);
        if (property == null) {
            return false;
        }
        return OrbisPqRoute.isStageCleared(property, eim.getIntProperty(property));
    }

    static boolean shouldReplan(Long lastMapId, Long lastPlannedAt, int mapId, long now, long cooldownMs) {
        if (lastMapId == null || lastMapId != mapId) {
            return true;
        }
        return lastPlannedAt == null || now - lastPlannedAt >= cooldownMs;
    }

    private static void releasePlan(EventInstanceManager eim, int mapId) {
        try {
            Long last = parseLong(eim.getProperty(LAST_MAP_PROPERTY));
            if (last != null && last == mapId) {
                eim.setProperty(LAST_MAP_PROPERTY, "-1");
                eim.setProperty(LAST_AT_PROPERTY, "0");
                // 本关放弃自动启动，别让机器人还挂着「跟随队长」在副本里白跑。
                OrbisPqTask.releaseSummonedFollows(eim);
            }
        } catch (Throwable ignored) {
        }
    }

    private static Long parseLong(String raw) {
        if (raw == null || raw.isEmpty()) {
            return null;
        }
        try {
            return Long.parseLong(raw.trim());
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static void autoStart(EventInstanceManager eim, Character leader, int mapId) {
        if (!sleepIfAlive(eim, OrbisPqPlan.AUTO_START_DELAY_MS)) {
            return;
        }
        long waitDeadline = System.currentTimeMillis() + OrbisPqPlan.AUTO_START_WORKER_WAIT_MS;
        int summonTick = 0;
        while (workersOnLeaderMap(eim) == 0 && System.currentTimeMillis() < waitDeadline) {
            // 每 2 秒补一次瞬移（幂等）：队长可能刚好又换了一张图，或首轮瞬移时有台机器人在忙。
            if (summonTick++ % 4 == 0) {
                OrbisPqTask.summonWorkersToLeaderMap(eim, leader);
            }
            if (!sleepIfAlive(eim, POLL_MS)) {
                return;
            }
        }
        if (leader == null || leader.getMap() == null || !OrbisPqPlan.isInside(leader.getMap().getId())) {
            log.info("[nvshen] auto-start skipped: 队长已不在副本主图");
            releasePlan(eim, mapId);
            return;
        }
        int bots = workersOnLeaderMap(eim);
        if (bots == 0) {
            // 机器人可能还在跟着队长赶路（跨图走传送门），交给 startSilently 内部再兜一次：
            // 它会补发召唤，并在机器人到图后自动接上开局流程。
            log.info("[nvshen] auto-start no-worker-yet map={} -> 交由 startSilently 兜底（机器人跟随赶路中）", mapId);
        } else {
            log.info("[nvshen] auto-start bots={} leader={} map={}", bots, leader.getId(), mapId);
        }
        for (int attempt = 1; attempt <= START_RETRY_MAX; attempt++) {
            if (OrbisPqTask.startSilently(leader)) {
                return;
            }
            log.info("[nvshen] auto-start deferred attempt={}/{} leader={} map={}",
                    attempt, START_RETRY_MAX, leader.getId(), mapId);
            if (attempt < START_RETRY_MAX && !sleepIfAlive(eim, START_RETRY_INTERVAL_MS)) {
                return;
            }
            if (leader.getMap() == null || !OrbisPqPlan.isInside(leader.getMap().getId())) {
                releasePlan(eim, mapId);
                return;
            }
        }
        log.info("[nvshen] auto-start gave up leader={} map={}（可手动 @nvshen 兜底）", leader.getId(), mapId);
        releasePlan(eim, mapId);
    }

    private static int workersOnLeaderMap(EventInstanceManager eim) {
        Character leader = eim.getLeader();
        MapleMap map = leader != null ? leader.getMap() : null;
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
