package org.gms.soloMapling.ArtificialPlayer.BotTypes.HPQ;

import java.awt.Point;
import java.awt.Rectangle;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicIntegerArray;
import java.util.concurrent.atomic.AtomicReference;

import org.gms.soloMapling.ArtificialPlayer.BotRuntime.BotTaskMode;
import org.gms.soloMapling.ArtificialPlayer.BotRuntime.PartyTaskMessage;
import org.gms.client.Character;
import org.gms.client.inventory.Inventory;
import org.gms.client.inventory.InventoryType;
import org.gms.client.inventory.manipulator.InventoryManipulator;
import org.gms.scripting.event.EventInstanceManager;
import org.gms.server.maps.MapItem;
import org.gms.server.maps.MapleMap;
import org.gms.server.maps.MapObject;
import org.gms.server.maps.MapObjectType;
import org.gms.server.maps.Reactor;
import org.gms.server.life.Monster;
import org.gms.util.PacketCreator;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.gms.soloMapling.ArtificialPlayer.BotAttackSystem.BotAttackDriver;
import org.gms.soloMapling.ArtificialPlayer.BotGeneration;
import org.gms.soloMapling.ArtificialPlayer.BotCommandsPack.BotAttack;
import org.gms.soloMapling.ArtificialPlayer.BotHelpers;
import org.gms.soloMapling.ArtificialPlayer.GCMoveSystem.GCMovement;
import org.gms.soloMapling.server.ExecutorServiceManager;

public final class HenesysPqTask {

    private static final Logger log = LoggerFactory.getLogger(HenesysPqTask.class);
    private static final long TOTAL_TIMEOUT_MS = HenesysPqPlan.TOTAL_TIMEOUT_MS;
    static final int MAX_WORKERS = 5;
    private static final AtomicBoolean RUNNING = new AtomicBoolean();
    private static volatile ActiveRun activeRun;

    private static final long HIT_PAUSE_MS = 80L;
    private static final long DROP_READY_MS = 500L;
    private static final int ARRIVE_X = 30;
    private static final int ARRIVE_Y = 40;
    private static final long GUARD_HOLD_MS = 4_000L;
    private static final long HANDOFF_RETRY_MS = 5_000L;
    private static final long CAKE_CHASE_MS = 8_000L;
    private static final long GUARD_HIT_LOG_INTERVAL_MS = 2_000L;

    private static CakeRun guardPhase(EventInstanceManager eim, Character leader, List<Character> workers,
                                      MapleMap map, long deadline, BotTaskMode.Lease lease) {
        AtomicReference<Character> cakeReminderBot = new AtomicReference<>();
        boolean cakeReminderSaid = false;
        boolean collectionDoneLogged = false;
        int cakesPickedThisRun = 0;
        AtomicInteger cakesHandedThisRun = new AtomicInteger();

        long guardDeadline = Math.min(deadline, System.currentTimeMillis() + (TOTAL_TIMEOUT_MS / 2));
        Map<Integer, Integer> patrolIndex = new HashMap<>();
        Map<Integer, Long> patrolArrivedAt = new HashMap<>();
        long stuckSince = 0L;
        long threatHoldUntil = 0L;
        boolean wasGuarding = false;
        AtomicBoolean handoffInFlight = new AtomicBoolean(false);
        AtomicInteger handoffBotId = new AtomicInteger(-1);
        Map<Integer, Long> handoffAttemptAt = new HashMap<>();
        Map<Integer, Long> cakeChaseSince = new HashMap<>();
        Map<Integer, Integer> guardChaseTarget = new HashMap<>();
        Map<Integer, Long> guardHitLogAt = new HashMap<>();

        while (System.currentTimeMillis() < guardDeadline) {
            if (!canContinue(eim, leader, map, guardDeadline, lease)) {
                return new CakeRun(cakesPickedThisRun, cakesHandedThisRun.get());
            }
            long now = System.currentTimeMillis();
            List<Monster> threats = hostileThreats(map);
            boolean threat = !threats.isEmpty();
            if (threat) {
                threatHoldUntil = now + GUARD_HOLD_MS;
            }
            boolean guarding = threat || now < threatHoldUntil;
            if (guarding != wasGuarding) {
                log.info("[yuemiao] guard-state {} active={} pos={}", guarding ? "HOLD" : "PATROL",
                        workers.size(), workers.stream().map(Character::getPosition).toList());
                wasGuarding = guarding;
            }

            List<Character> active = activeOnMap(workers, map);
            int handingOff = handoffInFlight.get() ? handoffBotId.get() : -1;

            Character cakeBot = pickCakeHandoffBot(leader, active, map, handingOff,
                    handoffAttemptAt, now);
            if (cakeBot != null && handoffInFlight.compareAndSet(false, true)) {
                int botId = cakeBot.getId();
                handoffBotId.set(botId);
                handoffAttemptAt.put(botId, now);
                handingOff = botId;
                log.info("[yuemiao] cake-handoff-start bot={} cakes={} leaderCakes={}", botId,
                        cakeBot.getItemQuantity(HenesysPqPlan.RICE_CAKE, false),
                        leader.getItemQuantity(HenesysPqPlan.RICE_CAKE, false));
                ExecutorServiceManager.getVirtualThreadExecutorService().submit(() -> {
                    try {
                        int handed = handoffCake(leader, cakeBot);
                        if (handed > 0) {
                            cakesHandedThisRun.addAndGet(handed);
                        }
                    } catch (RuntimeException e) {
                        log.warn("[yuemiao] cake-handoff error bot={} err={}", botId, e.toString());
                    } finally {
                        handoffBotId.set(-1);
                        handoffInFlight.set(false);
                    }
                });
            }

            if (guarding) {
                for (Character worker : active) {
                    if (worker.getId() == handingOff) {
                        continue;
                    }
                    Monster target = nearestThreat(worker, threats);
                    if (target != null) {
                        guardEngage(worker, target, guardChaseTarget, guardHitLogAt, now);
                        continue;
                    }
                    guardChaseTarget.remove(worker.getId());
                    Point stand = HenesysPqPlan.PATROL_POINTS.get(guardStationFor(worker, active, patrolIndex));
                    if (nearPoint(worker, stand)) {
                        GCMovement.stop(worker);
                    } else if (GCMovement.isClimbing(worker)) {
                        GCMovement.dismountRope(worker, 0);
                    } else {
                        GCMovement.move(worker, stand.x, stand.y);
                    }
                    BotAttackDriver.botAttackCommandMode(worker);
                }
                patrolIndex.clear();
                patrolArrivedAt.clear();
                stuckSince = 0L;
            } else {
                List<Integer> stations = patrolStations(active, patrolIndex);
                boolean allReady = !active.isEmpty();
                for (int i = 0; i < active.size() && allReady; i++) {
                    Character worker = active.get(i);
                    if (worker.getId() == handingOff) {
                        allReady = false;
                        break;
                    }
                    Long arrivedAt = patrolArrivedAt.get(worker.getId());
                    if (stations.get(i) < 0 || arrivedAt == null
                            || now - arrivedAt < HenesysPqPlan.PATROL_DWELL_MS
                            || HenesysPqPlan.stationIndexAt(worker.getPosition()) != stations.get(i)) {
                        allReady = false;
                    }
                }
                if (!allReady) {
                    if (stuckSince == 0L) {
                        stuckSince = now;
                    } else if (now - stuckSince > HenesysPqPlan.PATROL_ADVANCE_BUDGET_MS) {
                        log.info("[yuemiao] patrol-reseat budget-exceeded active={}", active.size());
                        patrolIndex.clear();
                        patrolArrivedAt.clear();
                        stations = patrolStations(active, patrolIndex);
                        stuckSince = now;
                    }
                } else {
                    stuckSince = 0L;
                }
                for (int i = 0; i < active.size(); i++) {
                    Character worker = active.get(i);
                    if (worker.getId() == handingOff) {
                        continue;
                    }
                    int station = stations.get(i);
                    if (station < 0) {
                        continue;
                    }
                    int dest = allReady ? HenesysPqPlan.nextStation(station) : station;
                    if (dest != station) {
                        patrolArrivedAt.remove(worker.getId());
                    }
                    patrolIndex.put(worker.getId(), dest);
                    patrolStep(worker, dest, patrolArrivedAt, now);
                }
                if (allReady) {
                    log.info("[yuemiao] patrol-advance active={} stations={}", active.size(), stations);
                }
                for (Character worker : active) {
                    if (worker.getId() != handingOff) {
                        BotAttackDriver.botAttackCommandMode(worker);
                    }
                }
            }

            cakesPickedThisRun += pickupCakes(workers, map, handingOff, cakeChaseSince, now);
            int leaderCakes = leader.getItemQuantity(HenesysPqPlan.RICE_CAKE, false);
            boolean cakesReady = HenesysPqPlan.riceCakesReadyToSubmit(
                    eim.getIntProperty("bunnyCake"), cakesPickedThisRun, leaderCakes);
            if (!cakeReminderSaid && cakesReady && leader.isAlive() && leader.getMap() != null
                    && leader.getMap().equals(map)) {
                if (cakeReminderBot.get() == null) {
                    for (Character worker : workers) {
                        if (worker.isAlive() && worker.getMap() != null
                                && worker.getMap().equals(map)) {
                            cakeReminderBot.set(worker);
                            break;
                        }
                    }
                }
                if (cakeReminderBot.get() != null && cakeReminderBot.get().isAlive()
                        && cakeReminderBot.get().getMap() != null
                        && cakeReminderBot.get().getMap().equals(map)) {
                    cakeReminderBot.get().getMap().broadcastBotMessage(cakeReminderBot.get(),
                            PacketCreator.getChatText(cakeReminderBot.get().getId(),
                                    HenesysPqPlan.RICE_CAKE_REMINDER,
                                    cakeReminderBot.get().isGM(), (byte) 0), true);
                    cakeReminderSaid = true;
                    log.info("[yuemiao] cake-reminder bot={} bunnyCake={} pickedThisRun={} leaderCakes={}",
                            cakeReminderBot.get().getId(),
                            eim.getIntProperty("bunnyCake"), cakesPickedThisRun, leaderCakes);
                }
            }
            if (!collectionDoneLogged && cakesReady) {
                collectionDoneLogged = true;
                log.info("[yuemiao] cake-collection complete bunnyCake={} pickedThisRun={} "
                                + "leaderCakes={} (guard continues until deadline)",
                        eim.getIntProperty("bunnyCake"), cakesPickedThisRun, leaderCakes);
            }
            if (!sleepQuiet(250L)) {
                return new CakeRun(cakesPickedThisRun, cakesHandedThisRun.get());
            }
        }
        return new CakeRun(cakesPickedThisRun, cakesHandedThisRun.get());
    }

    private static Character pickCakeHandoffBot(Character leader, List<Character> active, MapleMap map,
                                                int handingOff, Map<Integer, Long> attemptAt, long now) {
        if (active.isEmpty() || leader == null || !leader.isAlive()
                || leader.getMap() == null || !leader.getMap().equals(map)) {
            return null;
        }
        Point leaderPos = leader.getPosition();
        Character best = null;
        double bestDistSq = Double.MAX_VALUE;
        for (Character worker : active) {
            if (worker.getId() == handingOff) {
                continue;
            }
            int cakes = worker.getItemQuantity(HenesysPqPlan.RICE_CAKE, false);
            if (!HenesysPqPlan.shouldHandOffCakes(cakes)) {
                continue;
            }
            Long last = attemptAt.get(worker.getId());
            if (last != null && now - last < HANDOFF_RETRY_MS) {
                continue;
            }
            Point wp = worker.getPosition();
            double distSq = (leaderPos == null || wp == null)
                    ? Double.MAX_VALUE : wp.distanceSq(leaderPos);
            if (best == null || distSq < bestDistSq) {
                bestDistSq = distSq;
                best = worker;
            }
        }
        return best;
    }

    private static List<Character> activeOnMap(List<Character> workers, MapleMap map) {
        List<Character> active = new ArrayList<>();
        for (Character worker : workers) {
            if (worker != null && worker.isAlive() && worker.getMap() != null && worker.getMap().equals(map)) {
                active.add(worker);
            }
        }
        return active;
    }

    private static List<Integer> patrolStations(List<Character> active, Map<Integer, Integer> patrolIndex) {
        int[] spread = HenesysPqPlan.assignPatrolStations(active.size());
        Integer[] order = new Integer[active.size()];
        for (int i = 0; i < active.size(); i++) {
            order[i] = i;
        }
        final Map<Integer, Integer> held = patrolIndex;
        Arrays.sort(order, Comparator
                .comparingInt((Integer i) -> {
                    Integer s = held.get(active.get(i).getId());
                    return s == null ? Integer.MAX_VALUE : s;
                })
                .thenComparingDouble(i -> HenesysPqPlan.clockwiseRank(active.get(i).getPosition())));
        List<Integer> result = new ArrayList<>(Collections.nCopies(active.size(), -1));
        for (int k = 0; k < active.size(); k++) {
            result.set(order[k], spread[k]);
        }
        return result;
    }

    private static int guardStationFor(Character worker, List<Character> active,
                                       Map<Integer, Integer> patrolIndex) {
        Set<Integer> taken = new HashSet<>();
        for (Character other : active) {
            if (other == worker) {
                continue;
            }
            int on = HenesysPqPlan.stationIndexAt(other.getPosition());
            if (on >= 0) {
                taken.add(on);
            }
        }
        int on = HenesysPqPlan.stationIndexAt(worker.getPosition());
        if (on >= 0 && !taken.contains(on)) {
            return on;
        }
        Integer held = patrolIndex.get(worker.getId());
        if (held != null && held >= 0 && !taken.contains(held)) {
            return held;
        }
        int free = HenesysPqPlan.nearestFreeStation(worker.getPosition(), taken);
        return free >= 0 ? free : (held != null && held >= 0 ? held : 0);
    }

    private static boolean hostileThreatPresent(MapleMap map) {
        return !hostileThreats(map).isEmpty();
    }

    private static List<Monster> hostileThreats(MapleMap map) {
        List<Monster> result = new ArrayList<>();
        if (map == null) {
            return result;
        }
        long scan = (long) HenesysPqPlan.PROTECT_RADIUS + HenesysPqPlan.THREAT_SCAN_MARGIN;
        long scanSq = scan * scan;
        try {
            Point center = moonBunnyLocation(map);
            for (Monster mob : map.getAllMonsters()) {
                if (mob == null || !mob.isAlive() || mob.getStats() == null
                        || !HenesysPqPlan.GUARD_MONSTER_IDS.contains(mob.getId())) {
                    continue;
                }
                Point p = mob.getPosition();
                if (p == null) {
                    continue;
                }
                long dx = p.x - center.x;
                long dy = p.y - center.y;
                if (dx * dx + dy * dy <= scanSq) {
                    result.add(mob);
                }
            }
        } catch (RuntimeException e) {
            log.warn("[yuemiao] threat-scan failed: {}", e.toString());
        }
        return result;
    }

    private static Point moonBunnyLocation(MapleMap map) {
        try {
            for (Monster mob : map.getAllMonsters()) {
                if (mob != null && mob.isAlive() && mob.getId() == HenesysPqPlan.MOON_BUNNY_MOB_ID) {
                    Point p = mob.getPosition();
                    if (p != null) {
                        return p;
                    }
                }
            }
        } catch (RuntimeException e) {
            log.warn("[yuemiao] bunny-locate failed: {}", e.toString());
        }
        return HenesysPqPlan.MOON_BUNNY_SPAWN_POSITION;
    }

    private static Monster nearestThreat(Character worker, List<Monster> threats) {
        if (worker == null || threats == null || threats.isEmpty()) {
            return null;
        }
        Point wp = worker.getPosition();
        Monster best = null;
        long bestSq = Long.MAX_VALUE;
        for (Monster mob : threats) {
            if (mob == null || !mob.isAlive()) {
                continue;
            }
            Point mp = mob.getPosition();
            if (mp == null) {
                continue;
            }
            if (wp == null) {
                return mob;
            }
            long dx = (long) mp.x - wp.x;
            long dy = (long) mp.y - wp.y;
            long distSq = dx * dx + dy * dy;
            if (distSq < bestSq) {
                bestSq = distSq;
                best = mob;
            }
        }
        return best;
    }

    private static void guardEngage(Character worker, Monster mob, Map<Integer, Integer> chaseTarget,
                                    Map<Integer, Long> hitLogAt, long now) {
        int mobOid = mob.getObjectId();
        Integer prev = chaseTarget.put(worker.getId(), mobOid);
        if (prev == null || prev != mobOid) {
            log.info("[yuemiao] guard-chase bot={} mob={} oid={} mobPos={} botPos={}",
                    worker.getId(), mob.getId(), mobOid, mob.getPosition(), worker.getPosition());
        }
        Point mp = mob.getPosition();
        Point wp = worker.getPosition();
        if (mp == null) {
            return;
        }
        int reachX = BotAttackDriver.attackReachX(worker);
        int reachY = BotAttackDriver.attackReachY(worker);
        if (reachX <= 0) {
            reachX = 120;
        }
        if (reachY <= 0) {
            reachY = 120;
        }
        boolean inReach = wp != null
                && Math.abs(mp.x - wp.x) <= reachX
                && Math.abs(mp.y - wp.y) <= reachY;
        if (inReach) {
            GCMovement.stop(worker);
            BotAttackDriver.AttackResult result = BotAttackDriver.botAttackCommandMode(worker);
            if (result != null && result.hit()) {
                Long last = hitLogAt.get(worker.getId());
                if (last == null || now - last >= GUARD_HIT_LOG_INTERVAL_MS) {
                    hitLogAt.put(worker.getId(), now);
                    log.info("[yuemiao] guard-hit bot={} mob={} dmg={}",
                            worker.getId(), mob.getId(), result.damage());
                }
            }
        } else if (GCMovement.isClimbing(worker)) {
            GCMovement.dismountRope(worker, 0);
        } else {
            GCMovement.move(worker, mp.x, mp.y);
        }
    }

    private static void patrolStep(Character worker, int station, Map<Integer, Long> patrolArrivedAt, long now) {
        if (worker == null || station < 0 || station >= HenesysPqPlan.PATROL_POINTS.size()) {
            return;
        }
        int id = worker.getId();
        Point target = HenesysPqPlan.PATROL_POINTS.get(station);
        if (nearPoint(worker, target)) {
            GCMovement.stop(worker);
            if (patrolArrivedAt.get(id) == null) {
                patrolArrivedAt.put(id, now);
            }
            return;
        }
        GCMovement.move(worker, target.x, target.y);
        patrolArrivedAt.remove(id);
    }

    private record ActiveRun(EventInstanceManager eim, Character leader, List<Character> workers,
                             BotTaskMode.Lease lease) {
    }

    private record CakeRun(int pickedThisRun, int handedThisRun) {
    }

    private HenesysPqTask() {
    }

    public static void start(Character leader) {
        start(leader, false);
    }

    public static void startSilently(Character leader) {
        start(leader, true);
    }

    private static void start(Character leader, boolean silent) {
        if (leader == null) {
            return;
        }
        if (leader.getMapId() != HenesysPqPlan.MAP_ID || leader.getEventInstance() == null
                || leader.getEventInstance().isEventDisposed() || !leader.getEventInstance().isEventLeader(leader)) {
            startRefused(leader, silent, "@yuemiao 需要由有效月妙组队任务的队长在迎月花山丘(910010000)执行。");
            return;
        }
        EventInstanceManager eim = leader.getEventInstance();
        if (eim.getProperty("1stageclear") != null) {
            startRefused(leader, silent, "月妙组队任务已经完成。");
            return;
        }
        MapleMap map = eim.getMapInstance(HenesysPqPlan.MAP_ID);
        if (map == null) {
            startRefused(leader, silent, "@yuemiao 无法获得任务地图实例。");
            return;
        }
        List<Character> bots = eventBotsOnMap(map);
        if (bots.isEmpty()) {
            startRefused(leader, silent, "@yuemiao 需要至少一名在线机器人参与。");
            return;
        }
        List<Character> workers = List.copyOf(bots.subList(0, Math.min(bots.size(), MAX_WORKERS)));
        BotTaskMode.Lease lease = BotTaskMode.tryAcquire(workers);
        if (lease == null || !RUNNING.compareAndSet(false, true)) {
            if (lease != null) {
                lease.release(workers);
            }
            startRefused(leader, silent, "@yuemiao 正在执行，或机器人被其他任务占用。");
            return;
        }
        ActiveRun taskRun = new ActiveRun(eim, leader, workers, lease);
        activeRun = taskRun;
        PartyTaskMessage.markStageStarted(leader, "yuemiao");
        PartyTaskMessage.botsAcknowledge(workers, "@yuemiao");
        if (silent) {
            log.info("[yuemiao] auto-start silent workers={} leader={}", workers.size(), leader.getId());
        } else {
            message(leader, "@yuemiao 已启动：" + workers.size() + " 台机器人收集种子并种花召唤月妙。");
        }
        ExecutorServiceManager.runAsync(() -> run(eim, leader, workers, map, lease, taskRun));
    }

    private static void startRefused(Character leader, boolean silent, String text) {
        if (silent) {
            log.info("[yuemiao] auto-start refused: {}", text);
            return;
        }
        message(leader, text);
    }

    public static void abortForEventExit(EventInstanceManager eim) {
        ActiveRun taskRun = activeRun;
        if (taskRun != null && taskRun.eim() == eim && activeRun == taskRun) {
            taskRun.lease().release(taskRun.workers());
            activeRun = null;
            RUNNING.set(false);
            log.info("[yuemiao] abort-for-event-exit workers={}",
                    taskRun.workers().stream().map(Character::getId).toList());
            returnBotsToRecruit(eim, taskRun.workers());
        }
    }

    /**
     * 把仍在副本里的月妙任务机器人送回招募地图（射手村 100000200）。
     * 已在招募图的跳过；仍在事件实例里的先从 eim 注销，再停止移动并换图。
     */
    static int returnBotsToRecruit(EventInstanceManager eim, List<Character> bots) {
        if (bots == null || bots.isEmpty()) {
            return 0;
        }
        int returned = 0;
        for (Character bot : bots) {
            if (bot == null || !BotHelpers.isBot(bot)) {
                continue;
            }
            try {
                if (bot.getMapId() == HenesysPqPlan.RECRUIT_MAP_ID) {
                    continue;
                }
                if (eim != null && bot.getEventInstance() == eim) {
                    eim.unregisterPlayer(bot);
                }
                MapleMap from = bot.getMap();
                MapleMap recruit = from == null ? null
                        : from.getChannelServer().getMapFactory().getMap(HenesysPqPlan.RECRUIT_MAP_ID);
                if (recruit == null) {
                    log.warn("[yuemiao] return-recruit-skip bot={} reason=no-recruit-map", bot.getId());
                    continue;
                }
                GCMovement.cancelFollow(bot);
                GCMovement.stop(bot);
                Point onlinePos = BotGeneration.getOnlineSpawnPosition(bot.getId(), HenesysPqPlan.RECRUIT_MAP_ID);
                if (from != recruit) {
                    bot.changeMap(recruit, 0);
                }
                if (onlinePos != null && bot.getMapId() == HenesysPqPlan.RECRUIT_MAP_ID) {
                    // 回到机器人上线时站的落点，而不是默认传送门 0。
                    BotGeneration.warpBotToLocation(bot, recruit, onlinePos);
                }
                if (bot.getMapId() == HenesysPqPlan.RECRUIT_MAP_ID) {
                    returned++;
                    log.info("[yuemiao] return-recruit bot={} n={} pos=({}, {})",
                            bot.getId(), returned, bot.getPosition().x, bot.getPosition().y);
                } else {
                    log.warn("[yuemiao] return-recruit-unfinished bot={} map={}",
                            bot.getId(), bot.getMapId());
                }
            } catch (RuntimeException ex) {
                log.warn("[yuemiao] return-recruit failed bot={} err={}", bot.getId(), ex.toString());
            }
        }
        if (returned > 0) {
            log.info("[yuemiao] return-recruit total={} map={}", returned, HenesysPqPlan.RECRUIT_MAP_ID);
        }
        return returned;
    }

    private static List<Character> eventBotsOnMap(MapleMap map) {
        List<Character> result = new ArrayList<>();
        if (map == null) {
            return result;
        }
        for (Character chr : map.getAllPlayers()) {
            if (chr == null || !BotHelpers.isBot(chr)) {
                continue;
            }
            if (chr.isAlive() && !BotTaskMode.isActive(chr)) {
                result.add(chr);
            }
        }
        return result;
    }

    private static void run(EventInstanceManager eim, Character leader, List<Character> workers,
                            MapleMap map, BotTaskMode.Lease lease, ActiveRun taskRun) {
        long deadline = System.currentTimeMillis() + TOTAL_TIMEOUT_MS;
        AtomicBoolean stageCompleted = new AtomicBoolean(false);
        try {
            if (!canContinue(eim, leader, map, deadline, lease) || !lease.takeOver(workers)) {
                message(leader, "@yuemiao 未能接管机器人，未开启任何流程。");
                return;
            }
            if (!plantPhase(eim, leader, workers, map, deadline, lease)) {
                message(leader, "@yuemiao 种花阶段未能完成（花台未全部种上，已种好 "
                        + activatedFlowerCount(map) + "/" + HenesysPqPlan.FLOWER_REACTOR_IDS.size() + "），任务中止。");
                return;
            }
            CakeRun cakeRun = guardPhase(eim, leader, workers, map, deadline, lease);

            int cakes = leader.getItemQuantity(HenesysPqPlan.RICE_CAKE, false);
            int bunnyCakes = eim.getIntProperty("bunnyCake");
            String progress = "本轮月妙捣出 " + bunnyCakes + " 份、机器人拾取 " + cakeRun.pickedThisRun()
                    + " 个、已交给队长 " + cakeRun.handedThisRun() + " 个、队长背包 " + cakes + " 个";
            if (HenesysPqPlan.riceCakesReadyToSubmit(bunnyCakes, cakeRun.pickedThisRun(), cakes)) {
                message(leader, "@yuemiao 已收集齐 10 个月妙年糕（" + progress
                        + "），请与守护者(1012114)对话提交完成通关。");
                PartyTaskMessage.publish(leader, "yuemiao",
                        "@yuemiao 已收集齐 10 个月妙年糕，请队长点击守护者完成结算！");
            } else if (eim.getProperty("1stageclear") != null) {
                message(leader, "@yuemiao 队长已向守护者(1012114)提交 10 个月妙年糕，副本已通关（"
                        + progress + "）。");
            } else {
                message(leader, "@yuemiao 未能在时限内集满 10 个月妙年糕，任务未完成（" + progress + "）。");
            }
        } catch (RuntimeException ex) {
            log.error("[yuemiao] run failed", ex);
            message(leader, "@yuemiao 执行异常：" + ex.getMessage());
        } finally {
            if (activeRun != null && activeRun == taskRun) {
                activeRun = null;
                RUNNING.set(false);
            }
            if (lease != null) {
                lease.release(workers);
            }
        }
    }

    private enum PlantOutcome {
        OK,
        NO_SEED,
        NOT_AT_FLOWER,
        DROP_FAILED
    }

    private static boolean plantPhase(EventInstanceManager eim, Character leader, List<Character> workers,
                                      MapleMap map, long deadline, BotTaskMode.Lease lease) {
        long phaseDeadline = Math.min(deadline, System.currentTimeMillis() + HenesysPqPlan.PLANT_PHASE_BUDGET_MS);
        Set<Integer> claimed = ConcurrentHashMap.newKeySet();
        AtomicIntegerArray failures = new AtomicIntegerArray(HenesysPqPlan.FLOWER_REACTOR_IDS.size());
        log.info("[yuemiao] plant-phase start workers={} states={} stage={}",
                workers.size(), flowerStates(map), stageOf(map));

        List<Future<?>> futures = new ArrayList<>();
        for (Character worker : workers) {
            if (worker == null) {
                continue;
            }
            futures.add(ExecutorServiceManager.getVirtualThreadExecutorService().submit(
                    () -> plantWorkerLoop(eim, worker, map, phaseDeadline, lease, claimed, failures)));
        }
        for (Future<?> future : futures) {
            try {
                long remaining = phaseDeadline - System.currentTimeMillis();
                if (remaining > 0) {
                    future.get(remaining, TimeUnit.MILLISECONDS);
                } else {
                    future.cancel(true);
                }
            } catch (TimeoutException e) {
                log.warn("[yuemiao] plant-worker timeout states={} stage={}", flowerStates(map), stageOf(map));
                future.cancel(true);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                break;
            } catch (ExecutionException e) {
                log.warn("[yuemiao] plant-worker fail", e.getCause());
            }
        }
        return finishPlantPhase(map, failures, phaseDeadline);
    }

    private static boolean finishPlantPhase(MapleMap map, AtomicIntegerArray failures, long phaseDeadline) {
        int total = HenesysPqPlan.FLOWER_REACTOR_IDS.size();
        List<Integer> pending = pendingFlowers(map);
        int stage = stageOf(map);
        if (pending.isEmpty() && stage >= total) {
            log.info("[yuemiao] plant-phase done states={} stage={}", flowerStates(map), stage);
            return true;
        }
        if (pending.isEmpty()) {
            // 6 个花台都种上了但脚本 stage 还没追平，等一小会儿再看
            long lagDeadline = Math.min(phaseDeadline, System.currentTimeMillis() + 5_000L);
            while (System.currentTimeMillis() < lagDeadline && stageOf(map) < total) {
                if (!sleepQuiet(200L)) {
                    break;
                }
            }
            stage = stageOf(map);
            if (stage >= total) {
                log.info("[yuemiao] plant-phase done after stage-lag states={} stage={}", flowerStates(map), stage);
                return true;
            }
            log.warn("[yuemiao] plant-stage-lag states={} stage={} failures={}",
                    flowerStates(map), stage, failureList(failures));
            return false;
        }
        log.warn("[yuemiao] plant-phase failed pending={} states={} stage={} failures={}",
                pending, flowerStates(map), stage, failureList(failures));
        return false;
    }

    private static void plantWorkerLoop(EventInstanceManager eim, Character worker, MapleMap map,
                                        long deadline, BotTaskMode.Lease lease, Set<Integer> claimed,
                                        AtomicIntegerArray failures) {
        if (!lease.awaitInitialCommandStart(worker)) {
            log.warn("[yuemiao] plant-worker not-ready bot={}", worker.getId());
            return;
        }
        while (System.currentTimeMillis() < deadline) {
            if (!canContinue(eim, null, map, deadline, lease) || !worker.isAlive()
                    || worker.getMap() == null || !worker.getMap().equals(map)) {
                return;
            }
            List<Integer> pending = pendingFlowers(map);
            if (pending.isEmpty()) {
                return;
            }
            boolean anyClaimable = false;
            for (int idx : pending) {
                if (failures.get(idx) < HenesysPqPlan.PLANT_FLOWER_MAX_FAILURES && !claimed.contains(idx)) {
                    anyClaimable = true;
                    break;
                }
            }
            if (!anyClaimable) {
                if (claimed.isEmpty()) {
                    return; // 剩余花台都超过失败上限，交给主流程判定失败
                }
                if (!sleepQuiet(150L)) {
                    return;
                }
                continue;
            }
            Integer flowerIndex = claimNextFlower(worker, map, claimed, failures);
            if (flowerIndex == null) {
                if (!sleepQuiet(100L)) {
                    return;
                }
                continue;
            }
            try {
                int seedItemId = HenesysPqPlan.FLOWER_SEED_BY_INDEX.get(flowerIndex);
                PlantOutcome outcome = plantOne(eim, worker, flowerIndex, seedItemId, map, deadline, lease);
                if (outcome == PlantOutcome.OK) {
                    failures.set(flowerIndex, 0);
                    log.info("[yuemiao] plant-ok bot={} flower={} states={} stage={}",
                            worker.getId(), flowerIndex, flowerStates(map), stageOf(map));
                } else {
                    int fails = failures.incrementAndGet(flowerIndex);
                    log.warn("[yuemiao] plant-miss bot={} flower={} outcome={} fails={} states={}",
                            worker.getId(), flowerIndex, outcome, fails, flowerStates(map));
                    if (fails < HenesysPqPlan.PLANT_FLOWER_MAX_FAILURES
                            && !sleepQuiet(HenesysPqPlan.PLANT_RETRY_WAIT_MS)) {
                        return;
                    }
                }
            } catch (RuntimeException e) {
                int fails = failures.incrementAndGet(flowerIndex);
                log.warn("[yuemiao] plant-error bot={} flower={} fails={} err={}",
                        worker.getId(), flowerIndex, fails, e.toString());
            } finally {
                claimed.remove(flowerIndex);
            }
        }
    }

    private static Integer claimNextFlower(Character worker, MapleMap map, Set<Integer> claimed,
                                           AtomicIntegerArray failures) {
        List<Integer> pending = pendingFlowers(map);
        List<Integer> candidates = new ArrayList<>();
        for (int idx : pending) {
            if (failures.get(idx) < HenesysPqPlan.PLANT_FLOWER_MAX_FAILURES && !claimed.contains(idx)) {
                candidates.add(idx);
            }
        }
        candidates.sort(Comparator.comparingLong((Integer idx) -> {
            Reactor flower = findFlower(map, idx);
            Point p = flower != null && flower.getPosition() != null
                    ? flower.getPosition() : HenesysPqPlan.FLOWER_POSITION.get(idx);
            Point wp = worker.getPosition();
            if (p == null || wp == null) {
                return Long.MAX_VALUE;
            }
            long dx = (long) p.x - wp.x;
            long dy = (long) p.y - wp.y;
            return dx * dx + dy * dy;
        }));
        for (int idx : candidates) {
            if (claimed.add(idx)) {
                return idx;
            }
        }
        return null;
    }

    private static List<Integer> pendingFlowers(MapleMap map) {
        List<Integer> pending = new ArrayList<>();
        for (int i = 0; i < HenesysPqPlan.FLOWER_REACTOR_IDS.size(); i++) {
            Reactor flower = findFlower(map, i);
            if (flower != null && flower.getState() == HenesysPqPlan.FLOWER_STATE_EMPTY) {
                pending.add(i);
            }
        }
        return pending;
    }

    private static List<Integer> flowerStates(MapleMap map) {
        List<Integer> states = new ArrayList<>();
        for (int i = 0; i < HenesysPqPlan.FLOWER_REACTOR_IDS.size(); i++) {
            Reactor flower = findFlower(map, i);
            states.add(flower == null ? -1 : (int) flower.getState());
        }
        return states;
    }

    private static int activatedFlowerCount(MapleMap map) {
        int count = 0;
        for (int i = 0; i < HenesysPqPlan.FLOWER_REACTOR_IDS.size(); i++) {
            Reactor flower = findFlower(map, i);
            if (flower != null && flower.getState() != HenesysPqPlan.FLOWER_STATE_EMPTY) {
                count++;
            }
        }
        return count;
    }

    private static List<Integer> failureList(AtomicIntegerArray failures) {
        List<Integer> list = new ArrayList<>();
        for (int i = 0; i < failures.length(); i++) {
            list.add(failures.get(i));
        }
        return list;
    }

    private static PlantOutcome plantOne(EventInstanceManager eim, Character worker,
                                         int flowerIndex, int seedItemId, MapleMap map, long deadline,
                                         BotTaskMode.Lease lease) {
        if (!canContinue(eim, null, map, deadline, lease) || !worker.isAlive()) {
            return PlantOutcome.NOT_AT_FLOWER;
        }
        Reactor flower = findFlower(map, flowerIndex);
        if (flower == null) {
            log.warn("[yuemiao] flower-not-found idx={}", flowerIndex);
            return PlantOutcome.NOT_AT_FLOWER;
        }
        if (flower.getState() != HenesysPqPlan.FLOWER_STATE_EMPTY) {
            log.info("[yuemiao] flower-already-planted bot={} idx={} state={}",
                    worker.getId(), flowerIndex, flower.getState());
            return PlantOutcome.OK;
        }
        if (!gatherSeed(worker, seedItemId, map, deadline)) {
            log.warn("[yuemiao] gather-seed fail bot={} seed={} flower={}", worker.getId(), seedItemId, flowerIndex);
            return PlantOutcome.NO_SEED;
        }
        return plantFlower(worker, flowerIndex, seedItemId, map, deadline);
    }

    private static void speakHandoff(Character bot, String text) {
        if (bot == null || bot.getMap() == null) {
            return;
        }
        bot.getMap().broadcastBotMessage(bot,
                PacketCreator.getChatText(bot.getId(), text, bot.isGM(), (byte) 0), true);
    }

    private static boolean approachLeaderForHandoff(Character leader, Character worker, long deadline) {
        if (leader == null || worker == null || !worker.isAlive() || !leader.isAlive()) {
            return false;
        }
        long approachDeadline = Math.min(deadline,
                System.currentTimeMillis() + HenesysPqPlan.HANDOFF_APPROACH_MS);
        Point last = worker.getPosition();
        long lastSampleAt = System.currentTimeMillis();
        while (System.currentTimeMillis() < approachDeadline) {
            if (!worker.isAlive() || worker.getMap() == null
                    || !worker.getMap().equals(leader.getMap())) {
                return false;
            }
            Point bp = worker.getPosition();
            Point lp = leader.getPosition();
            if (bp == null || lp == null) {
                return false;
            }
            if (HenesysPqPlan.nearLeader(bp, lp)) {
                GCMovement.stop(worker);
                return true;
            }
            long nowSample = System.currentTimeMillis();
            if (last != null && nowSample - lastSampleAt >= 100L) {
                int jumpX = Math.abs(bp.x - last.x);
                int jumpY = Math.abs(bp.y - last.y);
                if (jumpX > HenesysPqPlan.HANDOFF_JUMP_TRIPWIRE_PX
                        || jumpY > HenesysPqPlan.HANDOFF_JUMP_TRIPWIRE_PX) {
                    log.warn("[yuemiao] handoff-jump bot={} from=({},{}) to=({},{}) dx={} dy={} dt={}ms "
                                    + "leader=({},{}) climbing={} —— 交接接近期间的非物理跳变",
                            worker.getId(), last.x, last.y, bp.x, bp.y, jumpX, jumpY,
                            nowSample - lastSampleAt, lp.x, lp.y, GCMovement.isClimbing(worker));
                }
                last = bp;
                lastSampleAt = nowSample;
            }
            Point leg = HenesysPqPlan.approachLegTarget(bp, lp, HenesysPqPlan.HANDOFF_LEG_PX);
            if (leg == null) {
                return false;
            }
            GCMovement.move(worker, leg.x, leg.y);
            if (!sleepQuiet(HenesysPqPlan.HANDOFF_LEG_BUDGET_MS)) {
                return false;
            }
        }
        return false;
    }

    private static PlantOutcome plantFlower(Character worker, int flowerIndex, int seedItemId,
                                            MapleMap map, long deadline) {
        Reactor flower = findFlower(map, flowerIndex);
        if (flower == null) {
            log.warn("[yuemiao] flower-not-found idx={}", flowerIndex);
            return PlantOutcome.NOT_AT_FLOWER;
        }
        if (flower.getState() != HenesysPqPlan.FLOWER_STATE_EMPTY) {
            return PlantOutcome.OK;
        }
        Rectangle area = flowerArea(flower);
        if (area == null) {
            log.warn("[yuemiao] flower-no-area idx={} oid={}", flowerIndex, flower.getObjectId());
            return PlantOutcome.NOT_AT_FLOWER;
        }
        Point target = new Point(area.x + area.width / 2, area.y + area.height / 2);
        if (!waitArrive(worker, target,
                Math.min(deadline, System.currentTimeMillis() + HenesysPqPlan.PLANT_MOVE_BUDGET_MS))) {
            log.warn("[yuemiao] move-to-flower fail bot={} idx={} pos={} target={}",
                    worker.getId(), flowerIndex, worker.getPosition(), target);
            return PlantOutcome.NOT_AT_FLOWER;
        }
        for (int attempt = 0; attempt < 2; attempt++) {
            Reactor live = findFlower(map, flowerIndex);
            if (live == null) {
                log.warn("[yuemiao] flower-gone-before-drop idx={}", flowerIndex);
                return PlantOutcome.NOT_AT_FLOWER;
            }
            if (live.getState() != HenesysPqPlan.FLOWER_STATE_EMPTY) {
                log.info("[yuemiao] flower-already-planted bot={} idx={} state={}",
                        worker.getId(), flowerIndex, live.getState());
                return PlantOutcome.OK;
            }
            if (worker.getItemQuantity(seedItemId, false) <= 0) {
                log.warn("[yuemiao] seed-gone-before-drop bot={} seed={} flower={}",
                        worker.getId(), seedItemId, flowerIndex);
                if (!gatherSeed(worker, seedItemId, map, deadline)) {
                    return PlantOutcome.NO_SEED;
                }
                if (!waitArrive(worker, target, Math.min(deadline,
                        System.currentTimeMillis() + HenesysPqPlan.PLANT_MOVE_BUDGET_MS))) {
                    return PlantOutcome.NOT_AT_FLOWER;
                }
            }
            if (HenesysFlowerSeeder.dropSeedAtFlower(worker, map, live, seedItemId)) {
                return PlantOutcome.OK;
            }
        }
        return PlantOutcome.DROP_FAILED;
    }

    private static Rectangle flowerArea(Reactor reactor) {
        return HenesysFlowerSeeder.flowerArea(reactor);
    }

    private static boolean gatherSeed(Character worker, int seedItemId, MapleMap map, long deadline) {
        return gatherSeed(worker, seedItemId, map, deadline, null);
    }

    private static boolean gatherSeed(Character worker, int seedItemId, MapleMap map, long deadline,
                                      Integer onlyReactorId) {
        long seedDeadline = Math.min(deadline, System.currentTimeMillis() + 180_000L);
        long waitStartedAt = -1L;
        long waitLogAt = 0L;
        while (System.currentTimeMillis() < seedDeadline) {
            if (!worker.isAlive() || worker.getMap() == null || !worker.getMap().equals(map)) {
                return false;
            }
            if (worker.getItemQuantity(seedItemId, false) > 0) {
                log.info("[yuemiao] seed-got bot={} seed={}", worker.getId(), seedItemId);
                return true;
            }
            if (pickupSeedDrops(worker, map, seedItemId)) {
                continue;
            }
            Reactor target = nearestSeedReactor(worker, map, seedItemId, onlyReactorId);
            if (target == null) {
                boolean noSource = !seedSourceRemains(map, seedItemId, onlyReactorId);
                if (noSource && !seedDropPresent(map, seedItemId)) {
                    // 种子堆被打碎后要过一段时间（约 20 秒）才重生，且每个堆掉种子的概率只有 1/3；
                    // 两堆同时空手很常见，不能立刻放弃，原地轮询等重生后再打，直到 seedDeadline。
                    long now = System.currentTimeMillis();
                    if (waitStartedAt < 0L) {
                        waitStartedAt = now;
                        waitLogAt = 0L;
                    }
                    if (now - waitLogAt >= SEED_WAIT_LOG_INTERVAL_MS) {
                        waitLogAt = now;
                        log.info("[yuemiao] seed-source-waiting bot={} seed={} waitedMs={}",
                                worker.getId(), seedItemId, now - waitStartedAt);
                    }
                    if (!sleepQuiet(SEED_REGEN_POLL_MS)) {
                        return false;
                    }
                    continue;
                }
                if (!sleepQuiet(300L)) {
                    return false;
                }
                continue;
            }
            waitStartedAt = -1L;
            waitLogAt = 0L;
            int oid = target.getObjectId();
            Point p = new Point(target.getPosition().x, target.getPosition().y);
            GCMovement.move(worker, p.x, p.y);
            waitArrive(worker, p, Math.min(seedDeadline, System.currentTimeMillis() + 15_000L));

            long boxDeadline = Math.min(seedDeadline, System.currentTimeMillis() + 20_000L);
            int hits = 0;
            Reactor live = map.getReactorByOid(oid);
            while (live != null && live.isActive() && System.currentTimeMillis() < boxDeadline
                    && worker.isAlive() && worker.getMap().equals(map)) {
                try {
                    BotAttack.basicSwing(worker);
                } catch (Throwable t) {
                    log.warn("[yuemiao] swing-failed bot={} reactorId={} err={}",
                            worker.getId(), oid, t.toString());
                }
                try {
                    live.hitReactor(worker.getClient());
                } catch (Throwable t) {
                    log.warn("[yuemiao] hit-failed bot={} reactorId={} err={}",
                            worker.getId(), oid, t.toString());
                }
                hits++;
                if (!sleepQuiet(HIT_PAUSE_MS)) {
                    return false;
                }
            }
            log.info("[yuemiao] seed-reactor-broken bot={} reactorId={} hits={} active={}",
                    worker.getId(), target.getObjectId(), hits, live != null && live.isActive());
            sleepQuiet(DROP_READY_MS);
            pickupSeedDrops(worker, map, seedItemId);
            if (worker.getItemQuantity(seedItemId, false) > 0) {
                log.info("[yuemiao] seed-got bot={} seed={}", worker.getId(), seedItemId);
                return true;
            }
        }
        log.warn("[yuemiao] seed-source-exhausted bot={} seed={} waitedMs={}", worker.getId(), seedItemId,
                waitStartedAt < 0L ? 0L : System.currentTimeMillis() - waitStartedAt);
        return false;
    }

    private static final long SEED_REGEN_POLL_MS = 1_000L;

    private static final long SEED_WAIT_LOG_INTERVAL_MS = 5_000L;

    private static final int SEED_PICKUP_REACH = 60;

    private static final long PICKUP_STABLE_WAIT_MS = 3_000L;

    private static final long PICKUP_STABLE_HOLD_MS = 400L;

    private static boolean pickupSeedDrops(Character worker, MapleMap map, int seedItemId) {
        boolean picked = false;
        for (MapObject o : map.getMapObjectsInRange(new Point(0, 0), Double.POSITIVE_INFINITY,
                Arrays.asList(MapObjectType.ITEM))) {
            if (!(o instanceof MapItem mi) || mi.getItem() == null
                    || mi.getItem().getItemId() != seedItemId || mi.isPickedUp()) {
                continue;
            }
            int dx = Math.abs(worker.getPosition().x - mi.getPosition().x);
            int dy = Math.abs(worker.getPosition().y - mi.getPosition().y);
            if (dx > SEED_PICKUP_REACH || dy > SEED_PICKUP_REACH) {
                GCMovement.move(worker, mi.getPosition().x, mi.getPosition().y);
                if (!waitArrive(worker, mi.getPosition(), System.currentTimeMillis() + 8_000L)) {
                    continue;
                }
            }
            long stableDeadline = System.currentTimeMillis() + PICKUP_STABLE_WAIT_MS;
            long stableSince = -1L;
            while (true) {
                if (GCMovement.isStableForAttack(worker)) {
                    if (stableSince < 0L) {
                        stableSince = System.currentTimeMillis();
                    }
                    if (System.currentTimeMillis() - stableSince >= PICKUP_STABLE_HOLD_MS) {
                        break;
                    }
                } else {
                    stableSince = -1L;
                }
                if (System.currentTimeMillis() >= stableDeadline) {
                    break;
                }
                if (!sleepQuiet(50L)) {
                    return picked;
                }
            }
            if (!GCMovement.isStableForAttack(worker)) {
                continue;
            }
            int before = worker.getItemQuantity(seedItemId, false);
            try {
                worker.pickupItem(mi);
            } catch (Throwable t) {
                log.warn("[yuemiao] seed-pickup-failed bot={} item={} err={}",
                        worker.getId(), seedItemId, t.toString());
            }
            if (worker.getItemQuantity(seedItemId, false) > before) {
                log.info("[yuemiao] seed-picked bot={} seed={} pos={}",
                        worker.getId(), seedItemId, mi.getPosition());
                picked = true;
            }
        }
        return picked;
    }

    private static Reactor nearestSeedReactor(Character worker, MapleMap map, int seedItemId,
                                              Integer onlyReactorId) {
        int colorIndex = HenesysPqPlan.FLOWER_SEED_BY_INDEX.indexOf(seedItemId);
        Integer colorReactorId = colorIndex >= 0 && colorIndex < HenesysPqPlan.SEED_REACTOR_IDS.size()
                ? HenesysPqPlan.SEED_REACTOR_IDS.get(colorIndex) : null;
        Reactor best = null;
        int bestDist = Integer.MAX_VALUE;
        for (MapObject o : map.getMapObjectsInRange(new Point(0, 0), Double.POSITIVE_INFINITY,
                Arrays.asList(MapObjectType.REACTOR))) {
            Reactor reactor = (Reactor) o;
            if (!HenesysPqPlan.SEED_REACTOR_IDS.contains(reactor.getId())) {
                continue;
            }
            if (colorReactorId != null && reactor.getId() != colorReactorId) {
                continue;
            }
            if (onlyReactorId != null && reactor.getId() != onlyReactorId) {
                continue;
            }
            if (reactor.getState() != 0) {
                continue;
            }
            int dx = reactor.getPosition().x - worker.getPosition().x;
            int dy = reactor.getPosition().y - worker.getPosition().y;
            int dist = dx * dx + dy * dy;
            if (dist < bestDist) {
                bestDist = dist;
                best = reactor;
            }
        }
        return best;
    }

    private static boolean seedSourceRemains(MapleMap map, int seedItemId, Integer onlyReactorId) {
        Integer reactorId = onlyReactorId;
        if (reactorId == null) {
            int colorIndex = HenesysPqPlan.FLOWER_SEED_BY_INDEX.indexOf(seedItemId);
            if (colorIndex >= 0 && colorIndex < HenesysPqPlan.SEED_REACTOR_IDS.size()) {
                reactorId = HenesysPqPlan.SEED_REACTOR_IDS.get(colorIndex);
            }
        }
        if (reactorId == null) {
            return true;
        }
        for (MapObject o : map.getMapObjectsInRange(new Point(0, 0), Double.POSITIVE_INFINITY,
                Arrays.asList(MapObjectType.REACTOR))) {
            Reactor reactor = (Reactor) o;
            if (reactor.getId() == reactorId && reactor.isActive()) {
                return true;
            }
        }
        return false;
    }

    private static boolean seedDropPresent(MapleMap map, int seedItemId) {
        for (MapObject o : map.getMapObjectsInRange(new Point(0, 0), Double.POSITIVE_INFINITY,
                Arrays.asList(MapObjectType.ITEM))) {
            if (o instanceof MapItem mi && mi.getItem() != null
                    && mi.getItem().getItemId() == seedItemId && !mi.isPickedUp()) {
                return true;
            }
        }
        return false;
    }

    private static Reactor findFlower(MapleMap map, int index) {
        int id = HenesysPqPlan.FLOWER_REACTOR_IDS.get(index);
        for (MapObject o : map.getMapObjectsInRange(new Point(0, 0), Double.POSITIVE_INFINITY,
                Arrays.asList(MapObjectType.REACTOR))) {
            Reactor reactor = (Reactor) o;
            if (reactor.getId() == id) {
                return reactor;
            }
        }
        return null;
    }

    private static boolean waitArrive(Character worker, Point target, long deadline) {
        while (System.currentTimeMillis() < deadline) {
            if (!worker.isAlive() || worker.getMap() == null) {
                return false;
            }
            int dx = Math.abs(worker.getPosition().x - target.x);
            int dy = Math.abs(worker.getPosition().y - target.y);
            if (dx <= ARRIVE_X && dy <= ARRIVE_Y) {
                GCMovement.stop(worker);
                return true;
            }
            GCMovement.move(worker, target.x, target.y);
            if (!sleepQuiet(120L)) {
                return false;
            }
        }
        return false;
    }

    private static boolean sleepQuiet(long ms) {
        try {
            Thread.sleep(ms);
            return true;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        }
    }


    private static boolean nearPoint(Character worker, Point target) {
        if (worker == null || target == null || worker.getPosition() == null) {
            return false;
        }
        return Math.abs(worker.getPosition().x - target.x) <= ARRIVE_X
                && Math.abs(worker.getPosition().y - target.y) <= ARRIVE_Y;
    }

    private static int pickupCakes(List<Character> workers, MapleMap map, int handingOff,
                                   Map<Integer, Long> chaseSince, long now) {
        List<Character> candidates = new ArrayList<>();
        List<Point> candidatePositions = new ArrayList<>();
        for (Character worker : workers) {
            if (worker == null || !worker.isAlive() || worker.getMap() == null
                    || !worker.getMap().equals(map) || worker.getId() == handingOff) {
                continue;
            }
            Point wp = worker.getPosition();
            if (wp != null) {
                candidates.add(worker);
                candidatePositions.add(wp);
            }
        }
        int pickedFromBunny = 0;
        Set<Integer> chasing = new HashSet<>();
        for (MapObject o : map.getMapObjectsInRange(new Point(0, 0), Double.POSITIVE_INFINITY,
                Arrays.asList(MapObjectType.ITEM))) {
            if (!(o instanceof MapItem cake) || cake.getItem() == null
                    || cake.getItem().getItemId() != HenesysPqPlan.RICE_CAKE) {
                continue;
            }
            Point cp = cake.getPosition();
            if (cp == null) {
                continue;
            }
            int pick = HenesysPqPlan.nearestIndexTo(candidatePositions, cp);
            if (pick < 0) {
                continue;
            }
            Character worker = candidates.get(pick);
            Point wp = candidatePositions.get(pick);
            int dx = Math.abs(wp.x - cp.x);
            int dy = Math.abs(wp.y - cp.y);
            if (dx <= HenesysPqPlan.CAKE_PICKUP_RANGE && dy <= HenesysPqPlan.CAKE_PICKUP_RANGE) {
                int before = worker.getItemQuantity(HenesysPqPlan.RICE_CAKE, false);
                try {
                    worker.pickupItem(cake);
                } catch (Throwable t) {
                    log.warn("[yuemiao] cake-pickup-failed bot={} err={}", worker.getId(), t.toString());
                }
                if (worker.getItemQuantity(HenesysPqPlan.RICE_CAKE, false) > before) {
                    log.info("[yuemiao] cake-picked bot={} pos={} fromBunny={}",
                            worker.getId(), cp, !cake.isPlayerDrop());
                    chaseSince.remove(worker.getId());
                    if (!cake.isPlayerDrop()) {
                        pickedFromBunny++;
                    }
                }
                continue;
            }
            Long since = chaseSince.get(worker.getId());
            if (since == null) {
                chaseSince.put(worker.getId(), now);
                since = now;
            }
            if (now - since > CAKE_CHASE_MS) {
                continue;
            }
            if (!chasing.add(worker.getId())) {
                continue;
            }
            GCMovement.move(worker, cp.x, cp.y);
        }
        return pickedFromBunny;
    }

    private static int handoffCake(Character leader, Character worker) {
        if (leader == null || worker == null || !worker.isAlive() || !leader.isAlive()) {
            return 0;
        }
        if (leader.getMap() == null || !leader.getMap().equals(worker.getMap())) {
            return 0;
        }
        Point lp = leader.getPosition();
        if (lp == null) {
            return 0;
        }
        if (!approachLeaderForHandoff(leader, worker,
                System.currentTimeMillis() + HenesysPqPlan.HANDOFF_APPROACH_MS)) {
            return 0;
        }
        int give = worker.getItemQuantity(HenesysPqPlan.RICE_CAKE, false);
        if (give <= 0) {
            return 0;
        }
        Inventory source = worker.getInventory(InventoryType.ETC);
        Inventory destination = leader.getInventory(InventoryType.ETC);
        if (source == null || destination == null || !InventoryManipulator.checkSpace(
                leader.getClient(), HenesysPqPlan.RICE_CAKE, give, "")) {
            return 0;
        }
        destination.lockInventory();
        source.lockInventory();
        try {
            int before = worker.getItemQuantity(HenesysPqPlan.RICE_CAKE, false);
            InventoryManipulator.removeById(worker.getClient(), InventoryType.ETC,
                    HenesysPqPlan.RICE_CAKE, give, false, false);
            int removed = before - worker.getItemQuantity(HenesysPqPlan.RICE_CAKE, false);
            if (removed > 0) {
                InventoryManipulator.addById(leader.getClient(), HenesysPqPlan.RICE_CAKE, (short) removed);
                int gained = leader.getItemQuantity(HenesysPqPlan.RICE_CAKE, false);
                speakHandoff(worker, "队长，我已经把" + removed + "个月妙年糕放到你的背包里了！");
                PartyTaskMessage.publish(leader, "yuemiao",
                        "机器人 " + worker.getName() + " 已将 " + removed + " 个月妙年糕放入你的背包。");
                log.info("[yuemiao] cake-handoff bot={} gave={} leaderCakes={}",
                        worker.getId(), removed, gained);
                return removed;
            }
            return 0;
        } finally {
            source.unlockInventory();
            destination.unlockInventory();
        }
    }

    private static boolean canContinue(EventInstanceManager eim, Character leader, MapleMap map,
                                       long deadline, BotTaskMode.Lease lease) {
        if (eim != null && eim.isEventDisposed()) {
            return false;
        }
        if (map == null || (leader != null && (leader.getMap() == null || !leader.getMap().equals(map)))) {
            return false;
        }
        if (System.currentTimeMillis() >= deadline) {
            return false;
        }
        return lease == null || lease.isActive();
    }

    private static int stageOf(MapleMap map) {
        if (map == null) {
            return 0;
        }
        EventInstanceManager eim = map.getEventInstance();
        if (eim == null) {
            return 0;
        }
        String stage = eim.getProperty("stage");
        if (stage == null) {
            return 0;
        }
        try {
            return Integer.parseInt(stage);
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    private static void message(Character leader, String text) {
        PartyTaskMessage.publish(leader, "yuemiao", text);
    }
}