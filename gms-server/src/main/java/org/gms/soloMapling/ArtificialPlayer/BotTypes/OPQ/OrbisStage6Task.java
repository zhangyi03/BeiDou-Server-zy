package org.gms.soloMapling.ArtificialPlayer.BotTypes.OPQ;

import java.awt.Point;
import java.awt.Rectangle;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Future;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;
import org.gms.client.Character;
import org.gms.scripting.event.EventInstanceManager;
import org.gms.scripting.npc.NPCConversationManager;
import org.gms.scripting.npc.NPCScriptManager;
import org.gms.server.life.Monster;
import org.gms.server.maps.MapItem;
import org.gms.server.maps.MapObject;
import org.gms.server.maps.MapObjectType;
import org.gms.server.maps.MapleMap;
import org.gms.server.maps.Portal;
import org.gms.soloMapling.ArtificialPlayer.BotTypes.KerningPQ.KpqStageStandingHold;
import org.gms.server.maps.Reactor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.gms.soloMapling.ArtificialPlayer.BotAttackSystem.BotAttackDriver;
import org.gms.soloMapling.ArtificialPlayer.BotCommandsPack.BotAttack;
import org.gms.soloMapling.ArtificialPlayer.BotCommandsPack.DropCommands;
import org.gms.soloMapling.ArtificialPlayer.BotHelpers;
import org.gms.soloMapling.ArtificialPlayer.BotRuntime.BotLogThrottle;
import org.gms.soloMapling.ArtificialPlayer.BotRuntime.BotMapChangeLifecycle;
import org.gms.soloMapling.ArtificialPlayer.BotRuntime.BotTaskMode;
import org.gms.soloMapling.ArtificialPlayer.BotRuntime.PartyTaskMessage;
import org.gms.soloMapling.ArtificialPlayer.BotTypes.LudiPQ.LudiStageTaskSupport;
import org.gms.soloMapling.ArtificialPlayer.GCMoveSystem.BotMovementState;
import org.gms.soloMapling.ArtificialPlayer.GCMoveSystem.GCMovement;
import org.gms.soloMapling.server.ExecutorServiceManager;

public final class OrbisStage6Task {

    private static final org.slf4j.Logger log = org.slf4j.LoggerFactory.getLogger(OrbisStage6Task.class);


    static void loungePhase(EventInstanceManager eim, Character leader, List<Character> workers,
                                    BotTaskMode.Lease lease, long deadline) throws InterruptedException {
        if (!OrbisPqPlan.LOUNGE_ZONE_MAPS.contains(leader.getMapId())) {
            OrbisPqTask.nap(300L, eim);
            return;
        }
        OrbisPqTask.arm(workers, List.of(OrbisPqPlan.SMALL_FRAG_LOUNGE));
        OrbisPqTask.resetLoungeReturnGate();
        Set<Integer> boxClaims = ConcurrentHashMap.newKeySet();
        Map<Integer, Integer> dropClaims = new ConcurrentHashMap<>();
        Map<Integer, Integer> hallDropClaims = new HashMap<>();
        OrbisReactorLootRunner.RetryPolicy boxRetry = new OrbisReactorLootRunner.RetryPolicy(
                OrbisStage6Plan.LOUNGE_HIDDEN_BOX_LEG_BUDGET_MS, OrbisStage6Plan.LOUNGE_HIDDEN_BOX_GIVE_UP_FAILS,
                OrbisStage6Plan.LOUNGE_HIDDEN_BOX_FINAL_SWEEP_MS,
                new ConcurrentHashMap<>(), ConcurrentHashMap.newKeySet());
        Map<Integer, Integer> boxSiegeRounds = new ConcurrentHashMap<>();
        long nextProgressLog = 0L;
        long nextIdleFollow = 0L;
        try (OrbisLoungeJobs jobs = new OrbisLoungeJobs(
                ExecutorServiceManager.getVirtualThreadExecutorService())) {
            while (canContinueLounge(eim, leader, deadline, lease)) {
                long now = System.currentTimeMillis();
                jobs.reap(now);
                if (jobs.linkageFailure() != null) {
                    log.error("[nvshen] lounge-runtime-incomplete; rebuild and restart required",
                            jobs.linkageFailure());
                    jobs.close();
                    lease.release(workers);
                    return;
                }
                boolean allBack = workers.stream().filter(w -> w != null && w.isAlive())
                        .allMatch(w -> w.getMap() == leader.getMap());
                boolean cleared = OrbisPqRoute.isStageCleared(eim.getIntProperty(OrbisPqPlan.PROP_STG5));
                if ((cleared || leader.getItemQuantity(OrbisPqPlan.SMALL_FRAG_LOUNGE, false)
                        >= OrbisPqPlan.LOUNGE_SMALL_NEEDED) && allBack && jobs.isEmpty()) {
                    if (!cleared) {
                        OrbisPqTask.remindLeader(eim, leader, "s40",
                                "@nvshen 休息室 40 个小碎片已交齐，请队长与易克对话换取第五块雕像碎片！");
                        OrbisPqTask.dispatchLoungeReturnPromptIfPending(eim, leader);
                    }
                    log.info("[nvshen] lounge-done leaderHeld={} allBack=true cleared={}",
                            leader.getItemQuantity(OrbisPqPlan.SMALL_FRAG_LOUNGE, false), cleared);
                    lease.release(workers);
                    return;
                }
                for (Character worker : workers) {
                    if (!loungeWorkerActive(worker, eim, leader, deadline, lease)
                            || !jobs.available(worker.getId(), now)) {
                        continue;
                    }
                    int roomIdx = OrbisStage6Plan.LOUNGE_ROOM_IDS.indexOf(worker.getMapId());
                    boolean holdsFragments =
                            worker.getItemQuantity(OrbisPqPlan.SMALL_FRAG_LOUNGE, false) > 0;
                    if (holdsFragments && worker.getMap() == leader.getMap()) {
                        jobs.submit(worker.getId(), worker.getMapId(), () ->
                                OrbisPqTask.handoffToLeader(leader, worker, worker.getMap(),
                                        OrbisPqPlan.SMALL_FRAG_LOUNGE, deadline, lease));
                    } else if (roomIdx >= 0) {
                        jobs.submit(worker.getId(), worker.getMapId(), () ->
                                returnThroughLoungeAscent(eim, leader, worker, roomIdx, workers,
                                        lease, Math.min(deadline, System.currentTimeMillis() + 100_000L)));
                    } else if (worker.getMapId() == OrbisStage6Plan.MAP_LOUNGE_HIDDEN) {
                        jobs.submit(worker.getId(), OrbisStage6Plan.MAP_LOUNGE_HIDDEN, () ->
                                returnFromLoungeHidden(eim, leader, worker, lease, deadline));
                    }
                }
                dispatchLoungeLeaderChase(eim, leader, workers, lease, deadline, jobs);
                dispatchLoungeRoomClearers(eim, leader, workers, lease, deadline, jobs);
                dispatchLoungeHiddenBoxRunnerIfPending(eim, leader, workers, lease, deadline,
                        jobs, boxClaims, dropClaims, boxRetry);
                dispatchLoungeHiddenBoxSiege(eim, leader, workers, lease, deadline,
                        jobs, boxClaims, dropClaims, boxRetry, boxSiegeRounds);
                for (Character worker : workers) {
                    if (worker != null && worker.isAlive() && worker.getMap() == leader.getMap()
                            && !jobs.busy(worker.getId())) {
                        boolean picking = loungeNeedsLoot(eim, leader, workers)
                                && OrbisPqTask.priorityPickup(worker, leader.getMap(), OrbisPqPlan.SMALL_FRAG_LOUNGE,
                                hallDropClaims, List.of(worker));
                        Point lp = leader.getPosition();
                        Point wp = worker.getPosition();
                        if (!picking && now >= nextIdleFollow && lp != null && wp != null
                                && (Math.abs(lp.x - wp.x) > 80 || Math.abs(lp.y - wp.y) > 40)) {
                            GCMovement.move(worker, lp.x, lp.y);
                        }
                    }
                }
                if (now >= nextIdleFollow) {
                    nextIdleFollow = now + 1_000L;
                }
                if (now >= nextProgressLog) {
                    int held = loungeHeld(eim, leader, workers);
                    log.info("[nvshen] lounge-progress leaderHeld={} totalHeld={} workers={}",
                            leader.getItemQuantity(OrbisPqPlan.SMALL_FRAG_LOUNGE, false),
                            held, workers.stream().map(w ->
                                    w.getId() + ":" + w.getMapId() + ":"
                                            + w.getItemQuantity(OrbisPqPlan.SMALL_FRAG_LOUNGE, false)).toList());
                    MapleMap hidden = eim.getMapInstance(OrbisStage6Plan.MAP_LOUNGE_HIDDEN);
                    boolean emptyRooms = OrbisStage6Plan.LOUNGE_ROOM_IDS.stream()
                            .map(eim::getMapInstance).allMatch(room -> room != null && !loungeRoomPending(room));
                    if (!cleared && jobs.isEmpty() && allBack && held < OrbisPqPlan.LOUNGE_SMALL_NEEDED
                            && emptyRooms && hidden != null
                            && OrbisStage6Task.firstLiveBoxSpot(hidden, boxRetry.abandoned()) == null
                            && siegeExhausted(hidden, boxRetry, boxSiegeRounds)
                            && !hasLoungeDrop(hidden) && !hasLoungeDrop(leader.getMap())) {
                        log.warn("[nvshen] lounge-shortfall totalHeld={} needed={} no-live-sources=true abandonedBoxes={}",
                                held, OrbisPqPlan.LOUNGE_SMALL_NEEDED, boxRetry.abandoned());
                        OrbisPqTask.remindLeader(eim, leader, "lounge-shortfall",
                                loungeShortfallMessage(held, boxRetry.abandoned()));
                    }
                    nextProgressLog = now + 20_000L;
                }
                OrbisPqTask.nap(250L, eim);
            }
        }
    }

    static boolean loungeNeedsLoot(EventInstanceManager eim, Character leader, List<Character> workers) {
        return !OrbisPqRoute.isStageCleared(eim.getIntProperty(OrbisPqPlan.PROP_STG5))
                && loungeHeld(eim, leader, workers) < OrbisPqPlan.LOUNGE_SMALL_NEEDED;
    }

    static int loungeHeld(EventInstanceManager eim, Character leader, List<Character> workers) {
        int held = leader.getItemQuantity(OrbisPqPlan.SMALL_FRAG_LOUNGE, false);
        for (Character worker : workers) {
            if (worker != null && worker.getId() != leader.getId() && worker.isAlive()
                    && OrbisPqPlan.LOUNGE_ZONE_MAPS.contains(worker.getMapId())
                    && worker.getMap() == eim.getMapInstance(worker.getMapId())) {
                held += worker.getItemQuantity(OrbisPqPlan.SMALL_FRAG_LOUNGE, false);
            }
        }
        return held;
    }

    static String loungeShortfallMessage(int held, Set<Integer> abandonedBoxes) {
        int stuck = abandonedBoxes == null ? 0 : abandonedBoxes.size();
        if (stuck > 0) {
            return "@nvshen 休息室碎片 " + held + "/" + OrbisPqPlan.LOUNGE_SMALL_NEEDED + "：304号房还有 "
                    + stuck + " 个奖励箱机器人反复够不到（本轮已放弃派工）——请队长进304号房自己打掉这些箱子，"
                    + "机器人会把掉落捡回并交接给队长。";
        }
        return "@nvshen 休息室当前可见怪物、箱子及掉落已清空，但碎片仍不足"
                + OrbisPqPlan.LOUNGE_SMALL_NEEDED + "，请检查队伍库存及掉落。";
    }

    private static boolean canContinueLounge(EventInstanceManager eim, Character leader,
                                             long deadline, BotTaskMode.Lease lease) {
        return !Thread.currentThread().isInterrupted() && OrbisPqTask.canContinue(eim, leader, deadline, lease)
                && OrbisPqPlan.LOUNGE_ZONE_MAPS.contains(leader.getMapId())
                && leader.getMap() == eim.getMapInstance(leader.getMapId());
    }

    private static boolean loungeWorkerActive(Character worker, EventInstanceManager eim,
                                                Character leader, long deadline, BotTaskMode.Lease lease) {
        return canContinueLounge(eim, leader, deadline, lease) && worker != null && worker.isAlive()
                && OrbisPqPlan.LOUNGE_ZONE_MAPS.contains(worker.getMapId())
                && worker.getMap() == eim.getMapInstance(worker.getMapId());
    }

    private static void dispatchLoungeLeaderChase(EventInstanceManager eim, Character leader,
                                                  List<Character> workers, BotTaskMode.Lease lease,
                                                  long deadline, OrbisLoungeJobs jobs) {
        MapleMap leaderMap = leader == null ? null : leader.getMap();
        if (leaderMap == null || !OrbisStage6Plan.LOUNGE_ROOM_IDS.contains(leaderMap.getId())) {
            return;
        }
        long now = System.currentTimeMillis();
        for (Character worker : workers) {
            if (!loungeWorkerActive(worker, eim, leader, deadline, lease)
                    || !jobs.available(worker.getId(), now)
                    || worker.getMap() == leaderMap
                    || worker.getItemQuantity(OrbisPqPlan.SMALL_FRAG_LOUNGE, false) <= 0) {
                continue;
            }
            jobs.submit(worker.getId(), worker.getMapId(), () ->
                    deliverFragmentsToLeaderInLounge(eim, leader, worker, workers, lease, deadline));
        }
    }

    private static boolean deliverFragmentsToLeaderInLounge(EventInstanceManager eim, Character leader,
                                                            Character worker, List<Character> workers,
                                                            BotTaskMode.Lease lease, long deadline) {
        long legDeadline = Math.min(deadline, System.currentTimeMillis()
                + OrbisStage6Plan.LOUNGE_LEADER_CHASE_LEG_BUDGET_MS);
        while (loungeWorkerActive(worker, eim, leader, deadline, lease)
                && worker.getItemQuantity(OrbisPqPlan.SMALL_FRAG_LOUNGE, false) > 0
                && System.currentTimeMillis() < legDeadline) {
            MapleMap leaderMap = leader.getMap();
            if (leaderMap != null && worker.getMap() == leaderMap) {
                OrbisPqTask.handoffToLeader(leader, worker, leaderMap, OrbisPqPlan.SMALL_FRAG_LOUNGE,
                        legDeadline, lease);
                return worker.getItemQuantity(OrbisPqPlan.SMALL_FRAG_LOUNGE, false) == 0;
            }
            int leaderRoomIdx = OrbisStage6Plan.LOUNGE_ROOM_IDS.indexOf(
                    leaderMap == null ? -1 : leaderMap.getId());
            if (leaderRoomIdx < 0) {
                return false;
            }
            int myRoomIdx = OrbisStage6Plan.LOUNGE_ROOM_IDS.indexOf(worker.getMapId());
            if (myRoomIdx >= 0) {
                if (!returnThroughLoungeAscent(eim, leader, worker, myRoomIdx, workers, lease, legDeadline)) {
                    return false;
                }
                continue;
            }
            if (worker.getMapId() != OrbisPqPlan.MAP_LOUNGE) {
                return false;
            }
            int leaderRoomId = OrbisStage6Plan.LOUNGE_ROOM_IDS.get(leaderRoomIdx);
            Point inDoor = OrbisStage6Plan.LOUNGE_ROOM_IN_PORTALS.get(leaderRoomIdx);
            if (!waitRoomDoorArrive(worker, inDoor, legDeadline)) {
                log.info("[nvshen] lounge-chase-door-failed bot={} room={} door={} pos={}",
                        worker.getId(), leaderRoomId, inDoor, worker.getPosition());
                return false;
            }
            Portal in = OrbisPqTask.findPortalAt(worker.getMap(), inDoor);
            if (in == null || !loungeWorkerActive(worker, eim, leader, deadline, lease)) {
                return false;
            }
            final Portal inPortal = in;
            changeMapAcrossTask(worker, eim, leaderRoomId,
                    () -> GCMovement.enterPortal(worker, inPortal));
            if (worker.getMapId() != leaderRoomId) {
                log.info("[nvshen] lounge-chase-no-enter bot={} room={} map={}",
                        worker.getId(), leaderRoomId, worker.getMapId());
                return false;
            }
            log.info("[nvshen] lounge-chase-enter bot={} room={} held={}",
                    worker.getId(), leaderRoomId,
                    worker.getItemQuantity(OrbisPqPlan.SMALL_FRAG_LOUNGE, false));
        }
        return false;
    }

    private static boolean loungeRoomPending(MapleMap room) {
        return room != null && (room.getAllMonsters().stream().anyMatch(Monster::isAlive)
                || hasLoungeDrop(room));
    }

    private static boolean hasLoungeDrop(MapleMap map) {
        return map.getMapObjectsInRange(new Point(0, 0), Double.POSITIVE_INFINITY,
                List.of(MapObjectType.ITEM)).stream().anyMatch(o -> o instanceof MapItem item
                && item.getItem() != null && item.getItem().getItemId() == OrbisPqPlan.SMALL_FRAG_LOUNGE);
    }

    private static boolean isRangedJob(Character bot) {
        org.gms.client.Job job = bot == null ? null : bot.getJob();
        if (job == null) {
            return false;
        }
        return job.isA(org.gms.client.Job.BOWMAN)
                || job.isA(org.gms.client.Job.GUNSLINGER)
                || job.isA(org.gms.client.Job.ASSASSIN)
                || job.isA(org.gms.client.Job.HERMIT)
                || job.isA(org.gms.client.Job.NIGHTLORD)
                || job.isA(org.gms.client.Job.MAGICIAN);
    }

    private static void applyLoungeJumpBoost(List<Character> workers) {
        int applied = 0;
        for (Character worker : workers) {
            if (worker == null || !worker.isAlive()
                    || worker.getMapId() != OrbisPqPlan.MAP_LOUNGE) {
                continue;
            }
            GCMovement.boostJump(worker, OrbisPqPlan.MAP_LOUNGE,
                    OrbisStage6Plan.LOUNGE_JUMP_BOOST_STAT);
            applied++;
        }
        if (applied > 0 && BotLogThrottle.due("lounge-jump-boost")) {
            log.info("[nvshen] lounge-jump-boost applied={} stat={}（仅抬跳跃，不提速）",
                    applied, OrbisStage6Plan.LOUNGE_JUMP_BOOST_STAT);
        }
    }

    private static void dispatchLoungeRoomClearers(EventInstanceManager eim, Character leader,
                                                   List<Character> workers,
                                                   BotTaskMode.Lease lease, long deadline,
                                                   OrbisLoungeJobs jobs) {
        if (!canContinueLounge(eim, leader, deadline, lease)
                || !loungeNeedsLoot(eim, leader, workers)) {
            return;
        }
        List<Character> candidates = loungeCandidates(workers, jobs);
        for (int roomIdx : List.of(2, 0, 1)) {
            int roomId = OrbisStage6Plan.LOUNGE_ROOM_IDS.get(roomIdx);
            if (candidates.isEmpty() || jobs.targets(roomId)
                    || !loungeRoomPending(eim.getMapInstance(roomId))) {
                continue;
            }
            Character worker = roomIdx == 2
                    ? candidates.stream().filter(OrbisStage6Task::isRangedJob).findFirst().orElse(candidates.get(0))
                    : candidates.get(0);
            candidates.remove(worker);
            applyLoungeJumpBoost(List.of(worker));
            jobs.submit(worker.getId(), roomId, () -> runLoungeRoomWorker(eim, leader, worker,
                    roomIdx, workers, lease, Math.min(deadline, System.currentTimeMillis() + 360_000L)));
            eim.setProperty("loungeRoomPlan" + roomId, Integer.toString(worker.getId()));
            log.info("[nvshen] lounge-room-plan room={} bot={} ranged={} attempt={}",
                    roomId, worker.getId(), isRangedJob(worker), jobs.attempts(worker.getId()));
        }
    }

    private static List<Character> loungeCandidates(List<Character> workers,
                                                      OrbisLoungeJobs jobs) {
        long now = System.currentTimeMillis();
        return new ArrayList<>(workers.stream().filter(w -> w != null && w.isAlive()
                        && w.getMapId() == OrbisPqPlan.MAP_LOUNGE && jobs.available(w.getId(), now)
                        && w.getItemQuantity(OrbisPqPlan.SMALL_FRAG_LOUNGE, false) == 0)
                .sorted(java.util.Comparator.comparingInt(w -> jobs.attempts(w.getId()))).toList());
    }

    private static boolean changeMapAcrossTask(Character bot, EventInstanceManager eim, int targetMapId,
                                               Runnable mapChange) {
        MapleMap target = eim == null ? null : eim.getMapInstance(targetMapId);
        if (target == null) {
            return false;
        }
        return BotMapChangeLifecycle.changeMapWithinTask(bot, eim, target, mapChange);
    }

    private static List<Point> roomDescentLinks(int roomIdx) {
        return switch (roomIdx) {
            case 0 -> OrbisStage6Plan.LOUNGE_R1_DESCENT;
            case 1 -> OrbisStage6Plan.LOUNGE_R2_DESCENT;
            default -> OrbisStage6Plan.LOUNGE_R3_DESCENT;
        };
    }

    private static List<Point> roomAscentLinks(int roomIdx) {
        return switch (roomIdx) {
            case 0 -> OrbisStage6Plan.LOUNGE_R1_ASCENT;
            case 1 -> OrbisStage6Plan.LOUNGE_R2_ASCENT;
            default -> OrbisStage6Plan.LOUNGE_R3_ASCENT;
        };
    }

    private static boolean loungeFloorMob(MapleMap room, int floorY) {
        for (Monster mob : room.getAllMonsters()) {
            if (mob == null || !mob.isAlive() || mob.getPosition() == null) {
                continue;
            }
            if (Math.abs(mob.getPosition().y - floorY) <= OrbisStage6Plan.LOUNGE_FLOOR_TOL_Y) {
                return true;
            }
        }
        return false;
    }

    private static Monster loungeFloorTarget(Character worker, MapleMap room, int floorY) {
        Point wp = worker.getPosition();
        if (wp == null) {
            return null;
        }
        Monster best = null;
        int bestDist = Integer.MAX_VALUE;
        for (Monster mob : room.getAllMonsters()) {
            if (mob == null || !mob.isAlive() || mob.getPosition() == null) {
                continue;
            }
            Point p = mob.getPosition();
            if (Math.abs(p.y - floorY) > OrbisStage6Plan.LOUNGE_FLOOR_TOL_Y) {
                continue;
            }
            int dist = Math.abs(p.x - wp.x) + Math.abs(p.y - wp.y);
            if (dist < bestDist) {
                bestDist = dist;
                best = mob;
            }
        }
        return best;
    }

    private static boolean loungeFloorHasDrop(MapleMap room, int floorY) {
        return firstLoungeFloorDrop(room, floorY) != null;
    }

    private static Point firstLoungeFloorDrop(MapleMap room, int floorY) {
        for (MapObject object : room.getItems()) {
            if (!(object instanceof MapItem item)) {
                continue;
            }
            Point p = item.getPosition();
            if (!item.isPickedUp()
                    && item.getItemId() == OrbisPqPlan.SMALL_FRAG_LOUNGE
                    && p != null
                    && Math.abs(p.y - floorY) <= OrbisStage6Plan.LOUNGE_FLOOR_TOL_Y) {
                return p;
            }
        }
        return null;
    }

    private static void sweepLoungeFloorDrops(Character worker, MapleMap room, int floorY,
                                              Map<Integer, Integer> claims, List<Character> workers,
                                              int roomId, EventInstanceManager eim,
                                              Character leader, long deadline,
                                              BotTaskMode.Lease lease) {
        int itemId = OrbisPqPlan.SMALL_FRAG_LOUNGE;
        int held = worker.getItemQuantity(itemId, false);
        long sweepDeadline = Math.min(deadline,
                System.currentTimeMillis() + OrbisStage6Plan.LOUNGE_FLOOR_SWEEP_MS);
        long quietSince = System.currentTimeMillis();
        OrbisPqPlan.PlatformLeash floor = new OrbisPqPlan.PlatformLeash(-1, Integer.MIN_VALUE,
                Integer.MAX_VALUE, floorY, OrbisStage6Plan.LOUNGE_FLOOR_TOL_Y);
        Point bounceAt = null;
        while (System.currentTimeMillis() < sweepDeadline
                && loungeWorkerActive(worker, eim, leader, deadline, lease)
                && loungeNeedsLoot(eim, leader, workers)
                && worker.getMapId() == roomId) {
            Point beforePickup = worker.getPosition();
            OrbisPqTask.priorityPickup(worker, room, itemId, claims, List.of(worker), floor);
            int heldNow = worker.getItemQuantity(itemId, false);
            boolean dropLeft = loungeFloorHasDrop(room, floorY);
            if (bounceAt == null) {
                bounceAt = portalBounce(worker, beforePickup, room, floorY);
            }
            if (heldNow != held) {
                held = heldNow;
                quietSince = System.currentTimeMillis();
            } else if (!dropLeft
                    && System.currentTimeMillis() - quietSince >= OrbisStage6Plan.LOUNGE_FLOOR_SWEEP_QUIET_MS) {
                return;
            }
            if (!OrbisPqTask.sleepQuiet(120L)) {
                return;
            }
        }
        Point leftDrop = firstLoungeFloorDrop(room, floorY);
        if (leftDrop != null) {
            List<Point> doors = OrbisPqTask.sameMapDoorPositions(room);
            Point door = OrbisPqPlan.portalTriggerOn(doors, leftDrop);
            if (door != null) {
                log.info("[nvshen] lounge-floor-sweep-left bot={} room={} floor={} held={} drop={}"
                                + "（{}ms 收尾窗结束，本层仍有小碎片没进包；该掉落落在**同图门触发窗**内："
                                + "door={}，机器人走到跟前会被门顺路送走。走位钳点={}）",
                        worker.getId(), roomId, floorY, held, leftDrop,
                        OrbisStage6Plan.LOUNGE_FLOOR_SWEEP_MS, door,
                        OrbisPqPlan.avoidPortalTriggerOn(doors, leftDrop, worker.getPosition()));
            } else {
                log.info("[nvshen] lounge-floor-sweep-left bot={} room={} floor={} held={} drop={}"
                                + "（{}ms 收尾窗结束，本层仍有小碎片没进包；未落在同图门触发窗内，"
                                + "排查围栏 y 容差与走位可达性）",
                        worker.getId(), roomId, floorY, held, leftDrop, OrbisStage6Plan.LOUNGE_FLOOR_SWEEP_MS);
            }
        }
        if (bounceAt != null) {
            log.info("[nvshen] lounge-floor-sweep-portal-bounce bot={} room={} floor={} held={} at={}"
                            + "（收尾窗内被同图门送走（横向跳变 + 离开本层）：走位钳点仍被门截胡，"
                            + "检查 PORTAL_TRIGGER_RADIUS_X 是否小于移动层 EDGE_READY_X_TOLERANCE）",
                    worker.getId(), roomId, floorY, held, bounceAt);
        }
    }

    private static Point portalBounce(Character worker, Point before, MapleMap room, int floorY) {
        if (before == null || worker.getMapId() != room.getId()) {
            return null;
        }
        Point after = worker.getPosition();
        if (after == null
                || Math.abs(after.x - before.x) < OrbisStage6Plan.LOUNGE_PORTAL_BOUNCE_MIN_DX_PX) {
            return null;
        }
        return Math.abs(after.y - floorY) > OrbisStage6Plan.LOUNGE_FLOOR_TOL_Y ? after : null;
    }

    private static boolean stealthMobSettled(Character worker, Monster mob, long deadline) {
        if (mob == null || mob.getId() != OrbisStage6Plan.LOUNGE_STEALTH_MOB) {
            return true;
        }
        while (System.currentTimeMillis() < deadline && mob.isAlive() && worker.isAlive()) {
            Point first = mob.getPosition();
            if (first == null) {
                return false;
            }
            if (!OrbisPqTask.sleepQuiet(OrbisStage6Plan.LOUNGE_STEALTH_SAMPLE_MS)) {
                return false;
            }
            Point second = mob.getPosition();
            if (second == null) {
                return false;
            }
            if (Math.abs(second.x - first.x) <= OrbisStage6Plan.LOUNGE_STEALTH_MOVE_TOL_PX
                    && Math.abs(second.y - first.y) <= OrbisStage6Plan.LOUNGE_STEALTH_MOVE_TOL_PX) {
                return true;
            }
        }
        return false;
    }

    private static boolean waitRoomDoorArrive(Character bot, Point doorPos, long deadline) {
        boolean arrived = OrbisPqTask.waitArrive(bot, doorPos, deadline,
                OrbisPqPlan.ARRIVE_DOOR_X, OrbisPqPlan.ARRIVE_DOOR_Y,
                OrbisStage6Plan.LOUNGE_ROOM_DOOR_BRANCH_ATTEMPTS, true);
        if (arrived && OrbisPqTask.awaitStableGround(bot, Math.min(deadline,
                System.currentTimeMillis() + OrbisPqPlan.ACT_STABLE_BUDGET_MS))) {
            return true;
        }
        if (OrbisPqTask.insideDoorCorridor(bot, doorPos)) {
            if (BotLogThrottle.due("lounge-door-corridor-enter-" + bot.getId())) {
                log.info("[nvshen] lounge-door-corridor-enter bot={} door={} pos={}"
                                + "（驱动放弃/未站稳，但已在门同一竖向走廊内 → 按就近到位放行，交给 enterPortal）",
                        bot.getId(), doorPos, bot.getPosition());
            }
            GCMovement.stop(bot);
            return true;
        }
        return false;
    }

    private static boolean runLoungeRoomWorker(EventInstanceManager eim, Character leader,
                                               Character worker, int roomIdx, List<Character> workers,
                                               BotTaskMode.Lease lease, long deadline) {
        try {
            if (!loungeWorkerActive(worker, eim, leader, deadline, lease)) {
                return false;
            }
            MapleMap lounge = worker.getMap();
            int roomId = OrbisStage6Plan.LOUNGE_ROOM_IDS.get(roomIdx);
            Point inDoor = OrbisStage6Plan.LOUNGE_ROOM_IN_PORTALS.get(roomIdx);
            boolean reachedRoomDoor = waitRoomDoorArrive(worker, inDoor,
                    Math.min(deadline, System.currentTimeMillis() + 120_000L));
            if (!reachedRoomDoor) {
                log.info("[nvshen] lounge-room-approach-failed bot={} room={} pos={}",
                        worker.getId(), roomId, worker.getPosition());
                return false;
            }
            Portal in = OrbisPqTask.findPortalAt(lounge, inDoor);
            if (in == null || !loungeWorkerActive(worker, eim, leader, deadline, lease)) {
                log.warn("[nvshen] lounge-room-portal-missing room={} door={}", roomId, inDoor);
                return false;
            }
            final Portal inPortal = in;
            changeMapAcrossTask(worker, eim, roomId,
                    () -> GCMovement.enterPortal(worker, inPortal));
            if (worker.getMapId() != roomId) {
                log.info("[nvshen] lounge-room-no-move bot={} room={} map={}",
                        worker.getId(), roomId, worker.getMapId());
                return false;
            }
            MapleMap room = worker.getMap();
            log.info("[nvshen] lounge-room-enter bot={} room={}", worker.getId(), roomId);
            List<Point> descent = roomDescentLinks(roomIdx);
            for (int layer = 0; layer < descent.size(); layer++) {
                if (!loungeWorkerActive(worker, eim, leader, deadline, lease) || worker.getMapId() != roomId) {
                    return false;
                }
                if (!loungeNeedsLoot(eim, leader, workers)
                        || System.currentTimeMillis() >= deadline - 90_000L) {
                    break;
                }
                int floorY = OrbisStage6Plan.LOUNGE_ROOM_MOB_FLOORS.get(layer);
                Point door = descent.get(layer);
                if (!waitRoomDoorArrive(worker, door,
                        Math.min(deadline, System.currentTimeMillis()
                                + OrbisStage6Plan.LOUNGE_ROOM_DOOR_BUDGET_MS))) {
                    log.info("[nvshen] lounge-room-door-failed bot={} room={} layer={} door={}",
                            worker.getId(), roomId, layer, door);
                } else {
                    final Portal link = OrbisPqTask.findPortalAt(room, door);
                    if (link != null && loungeWorkerActive(worker, eim, leader, deadline, lease)) {
                        final MapleMap roomMap = room;
                        BotMapChangeLifecycle.changeMapWithinTask(worker, eim, roomMap,
                                () -> GCMovement.enterPortal(worker, link));
                        if (worker.getMapId() != roomId) {
                            return false;
                        }
                    }
                }
                Point floorPos = worker.getPosition();
                if (floorPos == null
                        || Math.abs(floorPos.y - floorY) > OrbisStage6Plan.LOUNGE_FLOOR_TOL_Y) {
                    log.info("[nvshen] lounge-room-floor-skip bot={} room={} layer={} floor={} pos={}",
                            worker.getId(), roomId, layer, floorY, floorPos);
                    break;
                }
                Map<Integer, Integer> claims = new HashMap<>();
                long layerDeadline = Math.min(deadline - 90_000L, System.currentTimeMillis() + 120_000L);
                int held = worker.getItemQuantity(OrbisPqPlan.SMALL_FRAG_LOUNGE, false);
                while (loungeWorkerActive(worker, eim, leader, deadline, lease)
                        && worker.getMapId() == roomId
                        && System.currentTimeMillis() < layerDeadline
                        && loungeNeedsLoot(eim, leader, workers)
                        && loungeFloorMob(room, floorY)) {
                    OrbisPqTask.priorityPickup(worker, room, OrbisPqPlan.SMALL_FRAG_LOUNGE, claims,
                            List.of(worker), new OrbisPqPlan.PlatformLeash(-1, Integer.MIN_VALUE, Integer.MAX_VALUE,
                                    floorY, OrbisStage6Plan.LOUNGE_FLOOR_TOL_Y));
                    int heldNow = worker.getItemQuantity(OrbisPqPlan.SMALL_FRAG_LOUNGE, false);
                    if (heldNow != held) {
                        held = heldNow;
                        if (!OrbisPqTask.sleepQuiet(120L)) {
                            return false;
                        }
                        continue;
                    }
                    Monster target = loungeFloorTarget(worker, room, floorY);
                    if (target == null) {
                        break;
                    }
                    if (stealthMobSettled(worker, target, layerDeadline)
                            && loungeWorkerActive(worker, eim, leader, deadline, lease)) {
                        OrbisPqTask.fight(worker, target);
                    }
                    if (!OrbisPqTask.sleepQuiet(120L)) {
                        return false;
                    }
                }
                sweepLoungeFloorDrops(worker, room, floorY, claims, workers, roomId,
                        eim, leader, deadline, lease);
                log.info("[nvshen] lounge-room-layer bot={} room={} layer={} floor={} held={}",
                        worker.getId(), roomId, layer, floorY,
                        worker.getItemQuantity(OrbisPqPlan.SMALL_FRAG_LOUNGE, false));
                if (worker.getItemQuantity(OrbisPqPlan.SMALL_FRAG_LOUNGE, false)
                        >= OrbisStage6Plan.LOUNGE_ROOM_DELIVER_THRESHOLD) {
                    break;
                }
            }
            return returnThroughLoungeAscent(eim, leader, worker, roomIdx, workers, lease, deadline);
        } catch (RuntimeException legError) {
            log.warn("[nvshen] lounge-room-leg failed bot={} room={} err={}",
                    worker.getId(), OrbisStage6Plan.LOUNGE_ROOM_IDS.get(roomIdx), legError.toString());
            return false;
        }
    }

    private static boolean returnThroughLoungeAscent(EventInstanceManager eim, Character leader,
                                                     Character worker, int roomIdx,
                                                     List<Character> workers,
                                                     BotTaskMode.Lease lease, long deadline) {
        int roomId = OrbisStage6Plan.LOUNGE_ROOM_IDS.get(roomIdx);
        List<Integer> landings = OrbisStage6Plan.LOUNGE_ROOM_ASCENT_LANDINGS;
        int topFloorY = landings.get(landings.size() - 1);
        List<Point> ascent = roomAscentLinks(roomIdx);
        int hops = 0;
        while (loungeWorkerActive(worker, eim, leader, deadline, lease)
                && worker.getMapId() == roomId) {
            Point pos = worker.getPosition();
            if (pos == null) {
                return false;
            }
            if (Math.abs(pos.y - topFloorY) <= OrbisStage6Plan.LOUNGE_FLOOR_TOL_Y) {
                break;
            }
            if (++hops > ascent.size() + 1) {
                log.warn("[nvshen] lounge-ascent-no-progress bot={} room={} pos={}",
                        worker.getId(), roomId, pos);
                return false;
            }
            Point door = null;
            for (Point candidate : ascent) {
                if (Math.abs(candidate.y - pos.y) <= OrbisStage6Plan.LOUNGE_FLOOR_TOL_Y) {
                    door = candidate;
                    break;
                }
            }
            if (door == null) {
                log.warn("[nvshen] lounge-ascent-stuck bot={} room={} pos={} — 本层没有上行门",
                        worker.getId(), roomId, pos);
                return false;
            }
            if (!waitRoomDoorArrive(worker, door,
                    Math.min(deadline, System.currentTimeMillis()
                            + OrbisStage6Plan.LOUNGE_ROOM_DOOR_BUDGET_MS))) {
                log.info("[nvshen] lounge-ascent-door-failed bot={} room={} door={}",
                        worker.getId(), roomId, door);
                return false;
            }
            Portal link = OrbisPqTask.findPortalAt(worker.getMap(), door);
            if (link == null || !loungeWorkerActive(worker, eim, leader, deadline, lease)) {
                return false;
            }
            final Portal linkPortal = link;
            final MapleMap room = worker.getMap();
            BotMapChangeLifecycle.changeMapWithinTask(worker, eim, room,
                    () -> GCMovement.enterPortal(worker, linkPortal));
        }
        if (!loungeWorkerActive(worker, eim, leader, deadline, lease) || worker.getMapId() != roomId) {
            log.info("[nvshen] lounge-ascent-left bot={} room={} map={}",
                    worker.getId(), roomId, worker.getMapId());
            return false;
        }
        if (!waitRoomDoorArrive(worker, OrbisStage6Plan.LOUNGE_ROOM_OUT_PORTAL,
                Math.min(deadline, System.currentTimeMillis()
                        + OrbisStage6Plan.LOUNGE_ROOM_DOOR_BUDGET_MS))) {
            log.info("[nvshen] lounge-ascent-out-failed bot={} room={} pos={}",
                    worker.getId(), roomId, worker.getPosition());
            return false;
        }
        Portal out = OrbisPqTask.findPortalAt(worker.getMap(), OrbisStage6Plan.LOUNGE_ROOM_OUT_PORTAL);
        if (out == null || !loungeWorkerActive(worker, eim, leader, deadline, lease)) {
            return false;
        }
        final Portal outPortal = out;
        changeMapAcrossTask(worker, eim, OrbisPqPlan.MAP_LOUNGE,
                () -> GCMovement.enterPortal(worker, outPortal));
        if (worker.getMapId() != OrbisPqPlan.MAP_LOUNGE) {
            log.info("[nvshen] lounge-ascent-no-return bot={} room={} map={}",
                    worker.getId(), roomId, worker.getMapId());
            return false;
        }
        log.info("[nvshen] lounge-room-back bot={} room={} held={}",
                worker.getId(), roomId, worker.getItemQuantity(OrbisPqPlan.SMALL_FRAG_LOUNGE, false));
        if (loungeWorkerActive(worker, eim, leader, deadline, lease)
                && worker.getMap() == leader.getMap()
                && worker.getItemQuantity(OrbisPqPlan.SMALL_FRAG_LOUNGE, false) > 0) {
            OrbisPqTask.handoffToLeader(leader, worker, worker.getMap(), OrbisPqPlan.SMALL_FRAG_LOUNGE,
                    deadline, lease);
        }
        return true;
    }

    private static void dispatchLoungeHiddenBoxRunnerIfPending(EventInstanceManager eim, Character leader,
                                                               List<Character> workers,
                                                               BotTaskMode.Lease lease, long deadline,
                                                               OrbisLoungeJobs jobs, Set<Integer> boxClaims,
                                                               Map<Integer, Integer> dropClaims,
                                                               OrbisReactorLootRunner.RetryPolicy boxRetry) {
        if (!canContinueLounge(eim, leader, deadline, lease)
                || !loungeNeedsLoot(eim, leader, workers)) {
            return;
        }
        MapleMap hidden = eim.getMapInstance(OrbisStage6Plan.MAP_LOUNGE_HIDDEN);
        if (hidden == null) {
            return;
        }
        int liveBoxes = liveBoxSpots(hidden, boxRetry.abandoned()).size();
        boolean hasDrop = hasLoungeDrop(hidden);
        if (liveBoxes == 0 && !hasDrop) {
            return;
        }
        int squadLimit = Math.max(1, Math.min(OrbisStage6Plan.LOUNGE_HIDDEN_SQUAD_SIZE, liveBoxes));
        List<Character> squad = loungeCandidates(workers, jobs).stream()
                .limit(squadLimit).toList();
        for (Character boxer : squad) {
            applyLoungeJumpBoost(List.of(boxer));
            jobs.submit(boxer.getId(), OrbisStage6Plan.MAP_LOUNGE_HIDDEN, () ->
                    runLoungeMultiBoxRunnerLeg(eim, leader, boxer, squad, workers, boxClaims,
                            dropClaims, boxRetry, lease,
                            Math.min(deadline, System.currentTimeMillis() + 180_000L)));
            if (BotLogThrottle.due("lounge-hidden-multi-squad-" + boxer.getId())) {
                log.info("[nvshen] lounge-hidden-multi-squad boxer={} attempt={} liveBoxes={} abandoned={}",
                        boxer.getId(), jobs.attempts(boxer.getId()), liveBoxes, boxRetry.abandoned().size());
            }
        }
    }

    private static void dispatchLoungeHiddenBoxSiege(EventInstanceManager eim, Character leader,
                                                    List<Character> workers,
                                                    BotTaskMode.Lease lease, long deadline,
                                                    OrbisLoungeJobs jobs, Set<Integer> boxClaims,
                                                    Map<Integer, Integer> dropClaims,
                                                    OrbisReactorLootRunner.RetryPolicy boxRetry,
                                                    Map<Integer, Integer> siegeRounds) {
        if (!canContinueLounge(eim, leader, deadline, lease)
                || !loungeNeedsLoot(eim, leader, workers)) {
            return;
        }
        MapleMap hidden = eim.getMapInstance(OrbisStage6Plan.MAP_LOUNGE_HIDDEN);
        if (hidden == null) {
            return;
        }
        if (!liveBoxSpots(hidden, boxRetry.abandoned()).isEmpty()) {
            return;
        }
        List<Integer> siegeTargets = liveBoxObjectIds(hidden, boxRetry.abandoned());
        if (siegeTargets.isEmpty()) {
            return;
        }
        List<Integer> eligible = siegeTargets.stream()
                .filter(id -> siegeRounds.getOrDefault(id, 0) < OrbisStage6Plan.LOUNGE_HIDDEN_BOX_SIEGE_ROUNDS)
                .toList();
        if (eligible.isEmpty()) {
            return;
        }
        List<Character> candidates = loungeCandidates(workers, jobs);
        if (candidates.isEmpty()) {
            return;
        }
        Character boxer = candidates.get(0);
        for (int boxId : eligible) {
            siegeRounds.merge(boxId, 1, Integer::sum);
        }
        OrbisReactorLootRunner.RetryPolicy siegeRetry = new OrbisReactorLootRunner.RetryPolicy(
                OrbisStage6Plan.LOUNGE_HIDDEN_BOX_SIEGE_LEG_BUDGET_MS,
                OrbisStage6Plan.LOUNGE_HIDDEN_BOX_GIVE_UP_FAILS,
                OrbisStage6Plan.LOUNGE_HIDDEN_BOX_FINAL_SWEEP_MS,
                new ConcurrentHashMap<>(), ConcurrentHashMap.newKeySet());
        applyLoungeJumpBoost(List.of(boxer));
        List<Character> squad = List.of(boxer);
        jobs.submit(boxer.getId(), OrbisStage6Plan.MAP_LOUNGE_HIDDEN, () ->
                runLoungeMultiBoxRunnerLeg(eim, leader, boxer, squad, workers, boxClaims,
                        dropClaims, siegeRetry, lease,
                        Math.min(deadline, System.currentTimeMillis() + 180_000L)));
        log.info("[nvshen] lounge-hidden-box-siege bot={} targets={} rounds={} legBudget={}ms"
                        + "（拉黑箱位换台加长腿预算重攻）",
                boxer.getId(), eligible, eligible.stream()
                        .map(id -> siegeRounds.getOrDefault(id, 0)).toList(),
                OrbisStage6Plan.LOUNGE_HIDDEN_BOX_SIEGE_LEG_BUDGET_MS);
    }

    private static void runLoungeMultiBoxRunnerLeg(EventInstanceManager eim, Character leader,
                                                   Character boxer, List<Character> squad,
                                                   List<Character> workers, Set<Integer> boxClaims,
                                                   Map<Integer, Integer> sharedDropClaims,
                                                   OrbisReactorLootRunner.RetryPolicy boxRetry,
                                                   BotTaskMode.Lease lease, long deadline) {
        try {
            if (!loungeWorkerActive(boxer, eim, leader, deadline, lease)
                    || boxer.getMapId() != OrbisPqPlan.MAP_LOUNGE) {
                return;
            }
            if (!waitRoomDoorArrive(boxer, OrbisStage6Plan.LOUNGE_HIDDEN_IN_PORTAL,
                    Math.min(deadline, System.currentTimeMillis() + 60_000L))) {
                if (BotLogThrottle.due("lounge-hidden-multi-in-failed-" + boxer.getId())) {
                    log.info("[nvshen] lounge-hidden-multi-in-failed bot={} pos={}",
                            boxer.getId(), boxer.getPosition());
                }
                return;
            }
            Portal in = OrbisPqTask.findPortalAt(boxer.getMap(), OrbisStage6Plan.LOUNGE_HIDDEN_IN_PORTAL);
            if (in == null || !loungeWorkerActive(boxer, eim, leader, deadline, lease)) {
                return;
            }
            final Portal inPortal = in;
            changeMapAcrossTask(boxer, eim, OrbisStage6Plan.MAP_LOUNGE_HIDDEN,
                    () -> GCMovement.enterPortal(boxer, inPortal));
            if (boxer.getMapId() != OrbisStage6Plan.MAP_LOUNGE_HIDDEN) {
                log.info("[nvshen] lounge-hidden-multi-no-move bot={} map={}",
                        boxer.getId(), boxer.getMapId());
                return;
            }
            MapleMap hidden = boxer.getMap();
            OrbisReactorLootRunner.Config cfg = new OrbisReactorLootRunner.Config(
                    OrbisStage6Plan.LOUNGE_HIDDEN_BOX_REACTOR, OrbisStage6Plan.LOUNGE_HIDDEN_BOX_COUNT,
                    OrbisStage6Plan.LOUNGE_HIDDEN_BOX_TERMINAL_STATE, OrbisStage6Plan.LOUNGE_HIDDEN_BOX_MAX_HITS,
                    OrbisPqPlan.SMALL_FRAG_LOUNGE, OrbisPqPlan.LOUNGE_SMALL_NEEDED,
                    () -> loungeNeedsLoot(eim, leader, workers),
                    OrbisStage6Plan.LOUNGE_HIDDEN_RETURN_PORTAL, boxClaims, boxRetry);
            OrbisReactorLootRunner.HandoffCallback noopHandoff = (l, w, m, i) -> { };
            OrbisReactorLootRunner.AnnounceCallback noopAnnounce = text -> { };
            OrbisReactorLootRunner.SweepCallback sweep =
                    (worker, map, claims, all, itemId) ->
                            loungeWorkerActive(worker, eim, leader, deadline, lease)
                                    && OrbisPqTask.priorityPickup(worker, map, itemId, claims, List.of(worker));
            OrbisReactorLootRunner.HitCallback hit =
                    (worker, map, reactor) -> {
                        if (!OrbisPqTask.awaitStandStill(worker, OrbisPqPlan.ACT_STAND_STILL_MS,
                                Math.min(deadline, System.currentTimeMillis() + 5_000L))) {
                            log.info("[nvshen] lounge-hidden-box-standstill-failed bot={} reactor={}",
                                    worker.getId(), reactor.getId());
                            return;
                        }
                        if (!loungeWorkerActive(worker, eim, leader, deadline, lease)) {
                            return;
                        }
                        OrbisPqTask.hitReactorUntilDead(worker, map, reactor,
                                OrbisStage6Plan.LOUNGE_HIDDEN_BOX_TERMINAL_STATE,
                                OrbisStage6Plan.LOUNGE_HIDDEN_BOX_MAX_HITS,
                                () -> loungeWorkerActive(worker, eim, leader, deadline, lease)
                                        && loungeNeedsLoot(eim, leader, workers));
                    };
            OrbisReactorLootRunner.EventInstanceBridge bridge =
                    () -> canContinueLounge(eim, leader, deadline, lease);
            OrbisReactorLootRunner.run(boxer, hidden, leader, workers, sharedDropClaims, cfg,
                    "", noopHandoff, noopAnnounce, sweep, hit, bridge, lease, deadline - 40_000L);
            returnFromLoungeHidden(eim, leader, boxer, lease, deadline);
        } catch (RuntimeException error) {
            log.warn("[nvshen] lounge-hidden-multi-leg failed bot={} err={}",
                    boxer == null ? -1 : boxer.getId(), error.toString());
        } finally {
            if (boxer != null) {
                sharedDropClaims.entrySet().removeIf(entry -> entry.getValue() == boxer.getId());
            }
        }
    }

    private static void returnFromLoungeHidden(EventInstanceManager eim, Character leader,
                                                Character worker, BotTaskMode.Lease lease, long deadline) {
        if (!loungeWorkerActive(worker, eim, leader, deadline, lease)
                || worker.getMapId() != OrbisStage6Plan.MAP_LOUNGE_HIDDEN) {
            return;
        }
        Portal back = OrbisPqTask.findPortalAt(worker.getMap(), OrbisStage6Plan.LOUNGE_HIDDEN_RETURN_PORTAL);
        if (back == null || !waitRoomDoorArrive(worker, OrbisStage6Plan.LOUNGE_HIDDEN_RETURN_PORTAL,
                Math.min(deadline, System.currentTimeMillis() + 25_000L))
                || !loungeWorkerActive(worker, eim, leader, deadline, lease)) {
            log.info("[nvshen] lounge-hidden-return-retry bot={} pos={}", worker.getId(), worker.getPosition());
            return;
        }
        changeMapAcrossTask(worker, eim, OrbisPqPlan.MAP_LOUNGE,
                () -> GCMovement.enterPortal(worker, back));
        if (loungeWorkerActive(worker, eim, leader, deadline, lease)
                && worker.getMap() == leader.getMap()) {
            log.info("[nvshen] lounge-hidden-back bot={} held={}", worker.getId(),
                    worker.getItemQuantity(OrbisPqPlan.SMALL_FRAG_LOUNGE, false));
            if (worker.getItemQuantity(OrbisPqPlan.SMALL_FRAG_LOUNGE, false) > 0) {
                OrbisPqTask.handoffToLeader(leader, worker, worker.getMap(), OrbisPqPlan.SMALL_FRAG_LOUNGE, deadline, lease);
            }
        }
    }

    private static void runLoungeRunnerLeg(EventInstanceManager eim, Character leader,
                                           Character runner, List<Character> squad,
                                           List<Character> workers,
                                           BotTaskMode.Lease lease, long deadline) {
        MapleMap lounge = leader.getMap();
        List<java.util.concurrent.CompletableFuture<Void>> walkLegs = new ArrayList<>();
        for (Character member : squad) {
            final Character m = member;
            walkLegs.add(java.util.concurrent.CompletableFuture.runAsync(() -> {
                if (!OrbisPqTask.waitArrive(m, OrbisStage6Plan.LOUNGE_HIDDEN_IN_PORTAL,
                        Math.min(deadline, System.currentTimeMillis() + 12_000L))) {
                    log.info("[nvshen] lounge-hidden-in-failed bot={} role={} pos={}",
                            m.getId(), m == runner ? "runner" : "escort", m.getPosition());
                }
            }, java.util.concurrent.Executors.newVirtualThreadPerTaskExecutor()));
        }
        for (java.util.concurrent.CompletableFuture<Void> leg : walkLegs) {
            try {
                leg.get(15, java.util.concurrent.TimeUnit.SECONDS);
            } catch (Exception legError) {
                log.warn("[nvshen] lounge-hidden-walk-leg err={}", legError.toString());
            }
        }
        Portal in = OrbisPqTask.findPortalAt(lounge, OrbisStage6Plan.LOUNGE_HIDDEN_IN_PORTAL);
        if (in == null) {
            log.warn("[nvshen] lounge-hidden-portal-missing map={} pos={}",
                    lounge.getId(), OrbisStage6Plan.LOUNGE_HIDDEN_IN_PORTAL);
            return;
        }
        final Portal inPortal = in;
        changeMapAcrossTask(runner, eim, OrbisStage6Plan.MAP_LOUNGE_HIDDEN,
                () -> GCMovement.enterPortal(runner, inPortal));
        if (runner.getMapId() != OrbisStage6Plan.MAP_LOUNGE_HIDDEN) {
            log.info("[nvshen] lounge-hidden-no-move bot={} map={}",
                    runner.getId(), runner.getMapId());
            return;
        }
        java.util.concurrent.SynchronousQueue<Point> targetSpot = new java.util.concurrent.SynchronousQueue<>();
        ExecutorServiceManager.runAsync(() ->
                runLoungeEscortLegs(eim, leader, runner, squad, targetSpot, deadline, lease));
        MapleMap hidden = runner.getMap();
        Map<Integer, Integer> dropClaims = new HashMap<>();
        OrbisReactorLootRunner.Config cfg = new OrbisReactorLootRunner.Config(
                OrbisStage6Plan.LOUNGE_HIDDEN_BOX_REACTOR, OrbisStage6Plan.LOUNGE_HIDDEN_BOX_COUNT,
                OrbisStage6Plan.LOUNGE_HIDDEN_BOX_TERMINAL_STATE, OrbisStage6Plan.LOUNGE_HIDDEN_BOX_MAX_HITS,
                OrbisPqPlan.SMALL_FRAG_LOUNGE, OrbisPqPlan.LOUNGE_SMALL_NEEDED,
                () -> loungeNeedsLoot(eim, leader, workers),
                OrbisStage6Plan.LOUNGE_HIDDEN_RETURN_PORTAL, null, OrbisReactorLootRunner.LEGACY_RETRY);
        OrbisReactorLootRunner.HandoffCallback handoff =
                (leader2, worker, map, itemId) -> OrbisPqTask.handoffToLeader(leader2, worker, map, itemId,
                        deadline, lease);
        OrbisReactorLootRunner.AnnounceCallback announce =
                text -> OrbisPqTask.remindLeader(eim, leader, "lounge-hidden-box", text);
        OrbisReactorLootRunner.SweepCallback sweep =
                (worker, map, claims, all, itemId) -> OrbisPqTask.priorityPickup(worker, map, itemId, claims, all);
        OrbisReactorLootRunner.HitCallback hit =
                (worker, map, reactor) -> {
                    if (!OrbisPqTask.awaitStandStill(worker, OrbisPqPlan.ACT_STAND_STILL_MS,
                            Math.min(deadline, System.currentTimeMillis() + 5_000L))) {
                        log.info("[nvshen] lounge-hidden-box-standstill-failed bot={} reactor={}",
                                worker.getId(), reactor.getId());
                        return;
                    }
                    OrbisPqTask.hitReactorUntilDead(worker, map, reactor,
                            OrbisStage6Plan.LOUNGE_HIDDEN_BOX_TERMINAL_STATE,
                            OrbisStage6Plan.LOUNGE_HIDDEN_BOX_MAX_HITS);
                };
        OrbisReactorLootRunner.EventInstanceBridge bridge =
                () -> OrbisPqTask.canContinue(eim, leader, deadline, lease);
        Point firstTarget = OrbisStage6Task.firstLiveBoxSpot(hidden);
        if (firstTarget != null) {
            targetSpot.offer(firstTarget);
        }
        OrbisReactorLootRunner.run(runner, hidden, leader, workers, dropClaims, cfg,
                "@nvshen 休息室小碎片已凑齐——请队长与易克对话换取第五块雕像碎片！",
                handoff, announce, sweep, hit, bridge, lease, deadline);
        if (runner.getMapId() == OrbisStage6Plan.MAP_LOUNGE_HIDDEN) {
            MapleMap backMap = runner.getMap();
            Portal back = OrbisPqTask.findPortalAt(backMap, OrbisStage6Plan.LOUNGE_HIDDEN_RETURN_PORTAL);
            if (back != null && OrbisPqTask.waitArrive(runner, OrbisStage6Plan.LOUNGE_HIDDEN_RETURN_PORTAL,
                    Math.min(deadline, System.currentTimeMillis() + 12_000L))) {
                final Portal backPortal = back;
                changeMapAcrossTask(runner, eim, OrbisPqPlan.MAP_LOUNGE,
                        () -> GCMovement.enterPortal(runner, backPortal));
            }
            if (runner.getMapId() == OrbisPqPlan.MAP_LOUNGE
                    && runner.getItemQuantity(OrbisPqPlan.SMALL_FRAG_LOUNGE, false) > 0) {
                OrbisPqTask.handoffToLeader(leader, runner, leader.getMap(), OrbisPqPlan.SMALL_FRAG_LOUNGE,
                        deadline, lease);
            }
            if (runner.getMapId() == OrbisPqPlan.MAP_LOUNGE) {
                OrbisPqTask.followLeaderEscortLeg(runner, leader, leader.getMap(), deadline, lease,
                        "lounge-hidden-runner");
            }
        }
    }

    private static void runLoungeEscortLegs(EventInstanceManager eim, Character leader,
                                            Character runner, List<Character> squad,
                                            java.util.concurrent.SynchronousQueue<Point> targetSpot,
                                            long deadline, BotTaskMode.Lease lease) {
        Point spot = null;
        try {
            spot = targetSpot.poll(10, java.util.concurrent.TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        final Point correctSpot = spot != null ? spot : OrbisStage6Plan.LOUNGE_HIDDEN_IN_PORTAL;
        log.info("[nvshen] lounge-hidden-escort-go spot={} escorts={}",
                correctSpot, squad.size() - 1);
        MapleMap lounge = leader.getMap();
        for (Character member : squad) {
            if (member == null || member == runner || !member.isAlive()
                    || member.getMap() != lounge) {
                continue;
            }
            final Character escort = member;
            final MapleMap loungeMap = lounge;
            ExecutorServiceManager.runAsync(() -> {
                try {
                    Portal in = OrbisPqTask.findPortalAt(loungeMap, OrbisStage6Plan.LOUNGE_HIDDEN_IN_PORTAL);
                    if (in == null) {
                        return;
                    }
                    final Portal inPortal = in;
                    changeMapAcrossTask(escort, eim, OrbisStage6Plan.MAP_LOUNGE_HIDDEN,
                            () -> GCMovement.enterPortal(escort, inPortal));
                    if (escort.getMapId() != OrbisStage6Plan.MAP_LOUNGE_HIDDEN) {
                        return;
                    }
                    OrbisPqTask.waitArrive(escort, correctSpot,
                            Math.min(deadline, System.currentTimeMillis() + 15_000L));
                    if (escort.getMapId() == OrbisStage6Plan.MAP_LOUNGE_HIDDEN) {
                        MapleMap hiddenMap = escort.getMap();
                        Portal back = OrbisPqTask.findPortalAt(hiddenMap, OrbisStage6Plan.LOUNGE_HIDDEN_RETURN_PORTAL);
                        if (back != null && OrbisPqTask.waitArrive(escort, OrbisStage6Plan.LOUNGE_HIDDEN_RETURN_PORTAL,
                                Math.min(deadline, System.currentTimeMillis() + 12_000L))) {
                            final Portal backPortal = back;
                            changeMapAcrossTask(escort, eim, OrbisPqPlan.MAP_LOUNGE,
                                    () -> GCMovement.enterPortal(escort, backPortal));
                        }
                    }
                    log.info("[nvshen] lounge-hidden-escort-back bot={} map={}",
                            escort.getId(), escort.getMapId());
                    if (escort.getMapId() == loungeMap.getId()) {
                        OrbisPqTask.followLeaderEscortLeg(escort, leader, loungeMap, deadline, lease,
                                "lounge-hidden-escort");
                    }
                } catch (RuntimeException escortError) {
                    log.warn("[nvshen] lounge-hidden-escort failed bot={} err={}",
                            escort.getId(), escortError.toString());
                }
            });
        }
    }

    static boolean siegeExhausted(MapleMap hidden, OrbisReactorLootRunner.RetryPolicy boxRetry,
                                  Map<Integer, Integer> siegeRounds) {
        List<Integer> targets = liveBoxObjectIds(hidden, boxRetry == null ? null : boxRetry.abandoned());
        if (targets.isEmpty()) {
            return true;
        }
        return targets.stream().allMatch(id -> siegeRounds != null
                && siegeRounds.getOrDefault(id, 0) >= OrbisStage6Plan.LOUNGE_HIDDEN_BOX_SIEGE_ROUNDS);
    }

    static Point firstLiveBoxSpot(MapleMap hidden) {
        return firstLiveBoxSpot(hidden, null);
    }

    static List<Integer> liveBoxObjectIds(MapleMap hidden, Set<Integer> onlyInBoxes) {
        List<Integer> ids = new ArrayList<>();
        if (hidden == null || onlyInBoxes == null || onlyInBoxes.isEmpty()) {
            return ids;
        }
        for (MapObject o : hidden.getMapObjectsInRange(new Point(0, 0), Double.POSITIVE_INFINITY,
                List.of(MapObjectType.REACTOR))) {
            Reactor r = (Reactor) o;
            if (r.getId() != OrbisStage6Plan.LOUNGE_HIDDEN_BOX_REACTOR || !r.isActive()
                    || r.getState() >= OrbisStage6Plan.LOUNGE_HIDDEN_BOX_TERMINAL_STATE) {
                continue;
            }
            if (onlyInBoxes.contains(r.getObjectId())) {
                ids.add(r.getObjectId());
            }
        }
        return ids;
    }

    static Point firstLiveBoxSpot(MapleMap hidden, Set<Integer> abandonedBoxes) {
        List<Point> spots = liveBoxSpots(hidden, abandonedBoxes);
        return spots.isEmpty() ? null : spots.get(0);
    }

    static List<Point> liveBoxSpots(MapleMap hidden, Set<Integer> abandonedBoxes) {
        List<Point> spots = new ArrayList<>();
        if (hidden == null) {
            return spots;
        }
        for (MapObject o : hidden.getMapObjectsInRange(new Point(0, 0), Double.POSITIVE_INFINITY,
                List.of(MapObjectType.REACTOR))) {
            Reactor r = (Reactor) o;
            if (r.getId() != OrbisStage6Plan.LOUNGE_HIDDEN_BOX_REACTOR || !r.isActive()
                    || r.getState() >= OrbisStage6Plan.LOUNGE_HIDDEN_BOX_TERMINAL_STATE) {
                continue;
            }
            if (abandonedBoxes != null && abandonedBoxes.contains(r.getObjectId())) {
                continue;
            }
            Point p = r.getPosition();
            if (p != null) {
                spots.add(p);
            }
        }
        spots.sort(Comparator.comparingInt(p ->
                Math.abs(p.x - OrbisStage6Plan.LOUNGE_HIDDEN_IN_PORTAL.x)
                        + Math.abs(p.y - OrbisStage6Plan.LOUNGE_HIDDEN_IN_PORTAL.y)));
        return spots;
    }}
