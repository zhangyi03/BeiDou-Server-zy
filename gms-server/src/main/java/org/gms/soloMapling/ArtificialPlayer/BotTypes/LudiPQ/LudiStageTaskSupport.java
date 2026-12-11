package org.gms.soloMapling.ArtificialPlayer.BotTypes.LudiPQ;

import org.gms.client.Character;
import org.gms.client.inventory.Inventory;
import org.gms.client.inventory.InventoryType;
import org.gms.client.inventory.Item;
import org.gms.client.inventory.manipulator.InventoryManipulator;
import org.gms.scripting.event.EventInstanceManager;
import org.gms.server.life.Monster;
import org.gms.server.maps.MapItem;
import org.gms.server.maps.MapleMap;
import org.gms.server.maps.Portal;
import org.gms.server.maps.Rope;
import org.gms.server.maps.Reactor;
import org.gms.util.PacketCreator;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.gms.soloMapling.ArtificialPlayer.BotRuntime.BotLogPartyScope;
import org.gms.soloMapling.ArtificialPlayer.BotRuntime.BotLogThrottle;
import org.gms.soloMapling.ArtificialPlayer.BotRuntime.BotMapChangeLifecycle;
import org.gms.soloMapling.ArtificialPlayer.BotRuntime.BotTaskMode;
import org.gms.soloMapling.ArtificialPlayer.BotRuntime.PartyTaskMessage;
import org.gms.soloMapling.ArtificialPlayer.BotRuntime.PartyTaskWorkers;
import org.gms.soloMapling.ArtificialPlayer.BotAttackSystem.BotAttackDriver;
import org.gms.soloMapling.ArtificialPlayer.BotCommandsPack.BotAttack;
import org.gms.soloMapling.ArtificialPlayer.GCMoveSystem.GCMovement;
import org.gms.soloMapling.ArtificialPlayer.GCMoveSystem.BotMovementState;
import org.gms.soloMapling.MapVFX.CustomReactor;
import org.gms.soloMapling.server.ExecutorServiceManager;
import java.awt.Point;
import java.awt.Rectangle;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Future;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.IntSupplier;

public final class LudiStageTaskSupport {
    private static final Logger log = LoggerFactory.getLogger(LudiStageTaskSupport.class);

    public enum HandoffApproachMode {
        ROPE_ASSISTED,
        NATURAL_ONLY
    }

    public static final int PASS_ITEM_ID = 4001022;
    public static final int ALISHAR_PASS_ITEM_ID = 4001023;
    private static final int NEAR_X = 35;
    private static final int NEAR_Y = 100;
    private static final int PRECISE_X = 10;
    private static final int PRECISE_Y = 10;
    private static final int LEDGE_FALL_THRESHOLD_PX = 300;
    private static final int LEDGE_FALL_X_TOLERANCE = 40;
    private static final int TOP_START_Y_TOLERANCE = NEAR_Y;
    private static final int HANDOFF_X = 30;
    private static final int HANDOFF_Y = 40;
    private static final long HANDOFF_APPROACH_TIMEOUT_MS = 30_000L;
    private static final long NATURAL_APPROACH_TIMEOUT_MS = 60_000L;
    private static final long NATURAL_APPROACH_INTERVAL_MS = 800L;
    private static final long NATURAL_NO_PROGRESS_MS = 20_000L;
    private static final int NATURAL_PROGRESS_PX = 30;
    private static final long PORTAL_SETTLE_MS = 1_500L;
    private static final int HANDOFF_RETRY_MAX = 2;
    private static final long MAIN_STAGE_HANDOFF_FREEZE_MS = 1_000L;
    private static final long POLL_MS = 250L;
    private static final long BOX_HIT_PAUSE_MS = 80L;
    private static final long STAGE_BOX_SPAWN_GRACE_MS = 2_000L;
    private static final long PASS_DROP_READY_MS = 400L;
    private static final long DEFAULT_MONSTER_PASS_DROP_GRACE_MS = 1_500L;
    private static final long DOOR_ENTER_DWELL_MS = 350L;
    private static final int DOOR_WALK_NO_PROGRESS_DELTA = 5;
    private static final long DOOR_WALK_NO_PROGRESS_TIMEOUT_MS = 12_000L;
    private static final long DOOR_POLL_MS = 150L;
    private static final int DOOR_REGRESS_DELTA_PX = 120;
    private static final int DOOR_REGRESS_RESET_PX = 32;
    private static final long DOOR_REGRESS_WINDOW_MS = 2_000L;
    private static final long STAGE3_MONSTER_PASS_DROP_GRACE_MS = STAGE_BOX_SPAWN_GRACE_MS;
    private static final long BOT_DEATH_WAIT_MS = 30_000L;
    private static final long NO_PROGRESS_MS = 5_000L;
    private static final long NET_STALL_TIMEOUT_MS = 20_000L;
    public static final long NATURAL_RETURN_TIMEOUT_MS = 20_000L;
    private static final int MAX_BOX_HITS = 4;
    public static final int ACT_STAND_STILL_MS = 1_000;
    private static final int ACT_STAND_STILL_SLACK_MS = 800;
    private static final int ACT_STAND_STILL_PX = 2;
    private static final long BAG_CLEAN_MIN_MS = 120_000L;
    private static final long BAG_CLEAN_MAX_MS = 300_000L;
    private static final ConcurrentHashMap<Integer, Long> NEXT_BAG_CLEAN_AT = new ConcurrentHashMap<>();
    private static final ConcurrentHashMap<Integer, PassPickupPriority> PASS_PICKUP_PRIORITIES = new ConcurrentHashMap<>();
    private static final ConcurrentHashMap<Integer, StageThreeCombatAssignment> STAGE3_COMBAT_ASSIGNMENTS =
            new ConcurrentHashMap<>();
    private static final ConcurrentHashMap<String, Long> HANDOFF_DIAGNOSTIC_AT = new ConcurrentHashMap<>();
    private static final String[] HANDOFF_OPENERS = {
            "队长，", "队长请收下，", "队长我到了，", "队长辛苦了，", "队长接好，",
            "队长，物资送到，", "队长，任务进度到了，", "队长，我来交接，", "队长，收获在这，", "队长，马上交给你，"
    };
    private static final String[] HANDOFF_CLOSERS = {
            "任务物品已经备齐。", "这一份由我来交付。", "请查收这次的收获。", "东西都在这里了。", "交接完成后继续听令。",
            "请确认一下背包。", "这一趟没有漏下。", "我把物资带回来了。", "请收好任务道具。", "这份进度交给你保管。"
    };

    public static void reportMissingRuntimeClass(Logger taskLog, Character leader, String task,
                                                 LinkageError error) {
        String missingClass = error.getMessage() == null ? error.getClass().getName() : error.getMessage();
        taskLog.error("[{}] task-abort reason=missing-runtime-class class={} leader={} map={}",
                task, missingClass, leader == null ? -1 : leader.getId(),
                leader == null ? -1 : leader.getMapId(), error);
        if (leader != null) {
            PartyTaskMessage.publish(leader, task, "@" + task + " 运行文件不完整（缺少 " + missingClass
                    + "），已停止。请完整编译并重启服务后重试。");
        }
    }

    public enum MoveResult {
        ARRIVED,
        UNREACHABLE,
        WRONG_MAP,
        CANCELLED,
        TIMEOUT,
        STUCK
    }

    private LudiStageTaskSupport() {
    }

    public static List<Character> eventBots(EventInstanceManager eim) {
        return PartyTaskWorkers.eventBots(eim);
    }

    public static List<Character> eventBotsOnMap(EventInstanceManager eim, MapleMap map) {
        return PartyTaskWorkers.eventBotsOnMap(eim, map);
    }

    private static final long GATHER_WAIT_MS = 2_000L;

    public static List<Character> gatherEventBotsToLeader(EventInstanceManager eim, Character leader) {
        if (eim == null || leader == null || leader.getMap() == null) {
            return eventBotsOnMap(eim, leader == null ? null : leader.getMap());
        }
        MapleMap targetMap = leader.getMap();
        List<Character> all = PartyTaskWorkers.eventBots(eim);
        List<Character> onTarget = new ArrayList<>();
        List<Character> offTarget = new ArrayList<>();
        for (Character bot : all) {
            if (bot != null && bot.getMap() == targetMap) {
                onTarget.add(bot);
            } else {
                offTarget.add(bot);
            }
        }
        List<Character> gathered = new ArrayList<>();
        for (Character bot : offTarget) {
            if (bot == null || !bot.isLoggedInWorld()) {
                continue;
            }
            if (betterGatherOne(eim, bot, targetMap, leader.getPosition())) {
                gathered.add(bot);
            }
        }
        if (!gathered.isEmpty()) {
            try {
                Thread.sleep(GATHER_WAIT_MS);
            } catch (InterruptedException ie) {
                Thread.currentThread().interrupt();
            }
        }
        return eventBotsOnMap(eim, targetMap);
    }

    private static final long GATHER_FREEZE_MS = 1_000L;

    private static boolean betterGatherOne(EventInstanceManager eim, Character bot, MapleMap targetMap, Point target) {
        if (bot == null || targetMap == null || !bot.isLoggedInWorld() || BotTaskMode.isActive(bot)) {
            return false;
        }
        MapleMap currentMap = bot.getMap();
        int currentMapId = bot.getMapId();
        if (currentMap == null || currentMap.getId() != currentMapId
                || currentMapId == targetMap.getId()) {
            return false;
        }
        BotTaskMode.Lease lease = BotTaskMode.tryAcquireRecovery(bot);
        if (lease == null) {
            return false;
        }
        try {
            if (!lease.isActive() || bot.getMap() != currentMap || bot.getMapId() != currentMapId
                    || currentMap.getId() == targetMap.getId()) {
                return false;
            }
            GCMovement.stop(bot);
            boolean changed = false;
            if (bot.getEventInstance() == eim) {
                MapleMap finalTargetMap = targetMap;
                Runnable warp = target == null
                        ? () -> bot.changeMap(finalTargetMap)
                        : () -> bot.changeMap(finalTargetMap, target);
                changed = BotMapChangeLifecycle.changeMapWithinTask(bot, eim, finalTargetMap, warp);
            } else if (target != null) {
                bot.changeMap(targetMap, target);
                changed = bot.getMap() == targetMap;
            }
            if (changed) {
                GCMovement.freezeMovement(bot, GATHER_FREEZE_MS);
                return true;
            }
            return false;
        } catch (Throwable t) {
            return false;
        } finally {
            if (lease != null) {
                lease.release(bot);
            }
        }
    }

    public static Map<Integer, Integer> passBaselines(List<Character> bots) {
        return passBaselines(bots, PASS_ITEM_ID);
    }

    public static Map<Integer, Integer> passBaselines(List<Character> bots, int itemId) {
        Map<Integer, Integer> baselines = new LinkedHashMap<>();
        for (Character bot : bots) {
            baselines.put(bot.getId(), bot.getItemQuantity(itemId, false));
        }
        return Map.copyOf(baselines);
    }

    public static void beginPassPickupPriority(List<Character> workers, Map<Integer, Integer> baselines,
                                               int requiredPasses) {
        if (workers == null || baselines == null || requiredPasses < 1) {
            return;
        }
        PassPickupPriority priority = new PassPickupPriority(baselines, requiredPasses);
        for (Character worker : workers) {
            if (worker != null) {
                PASS_PICKUP_PRIORITIES.put(worker.getId(), priority);
            }
        }
    }

    public static void endPassPickupPriority(List<Character> workers) {
        if (workers == null) {
            return;
        }
        for (Character worker : workers) {
            if (worker == null) {
                continue;
            }
            PassPickupPriority priority = PASS_PICKUP_PRIORITIES.get(worker.getId());
            if (priority != null) {
                PASS_PICKUP_PRIORITIES.remove(worker.getId(), priority);
            }
        }
    }

    public static int collectedPassesFor(Character worker) {
        if (worker == null) {
            return 0;
        }
        PassPickupPriority priority = PASS_PICKUP_PRIORITIES.get(worker.getId());
        return priority == null ? 0 : priority.collected();
    }

    public static int collectedPassesForWorkers(List<Character> workers) {
        if (workers == null) {
            return 0;
        }
        java.util.Set<PassPickupPriority> seen = java.util.Collections.newSetFromMap(
                new java.util.IdentityHashMap<>());
        int total = 0;
        for (Character worker : workers) {
            if (worker == null) {
                continue;
            }
            PassPickupPriority priority = PASS_PICKUP_PRIORITIES.get(worker.getId());
            if (priority != null && seen.add(priority)) {
                total += priority.collected();
            }
        }
        return total;
    }

    public static void recordPassPickup(Character bot, int gained) {
        if (bot == null || gained <= 0) {
            return;
        }
        PassPickupPriority priority = PASS_PICKUP_PRIORITIES.get(bot.getId());
        if (priority != null) {
            priority.collected.addAndGet(gained);
        }
    }

    public static MapItem nextPriorityPassDrop(Character bot, MapleMap map) {
        return priorityPassDrop(bot, map);
    }

    public static boolean pickupPriorityPassDrop(Character bot, MapleMap map, MapItem drop) {
        return pickupPriorityPass(bot, map, drop);
    }

    public static boolean moveTo(Character bot, MapleMap expectedMap, Point target, long deadline,
                                  BotTaskMode.Lease lease) {
        return moveTo(bot, expectedMap, target, deadline, lease, false);
    }

    public static boolean moveTo(Character bot, MapleMap expectedMap, Point target, long deadline,
                                  BotTaskMode.Lease lease, boolean optimalRoute) {
        if (target == null) {
            return false;
        }
        int mapId = bot.getMapId();
        while (active(bot, expectedMap, deadline, lease)) {
            MapItem priorityDrop = priorityPassDrop(bot, expectedMap);
            Point movementTarget = priorityDrop == null ? target : priorityDrop.getPosition();
            Point current = bot.getPosition();
            if (current != null && LudiDeadFloorTable.atDeadFloor(mapId, current.y)) {
                GCMovement.stop(bot);
                return false;
            }
            if (priorityDrop != null && current != null && near(current, movementTarget)) {
                GCMovement.stop(bot);
                if (!pickupPriorityPass(bot, expectedMap, priorityDrop) && !pause()) {
                    return false;
                }
                continue;
            }
            if (current != null && near(current, target)) {
                GCMovement.stop(bot);
                return true;
            }
            if (wasTaskMoveAbandoned(bot, expectedMap, movementTarget)) {
                GCMovement.stop(bot);
                return false;
            }
            if (optimalRoute) {
                GCMovement.moveOptimal(bot, movementTarget.x, movementTarget.y);
            } else {
                GCMovement.move(bot, movementTarget.x, movementTarget.y);
            }
            if (!pause()) {
                return false;
            }
        }
        return false;
    }

    public static boolean moveInto(Character bot, MapleMap expectedMap, Rectangle area, Point target,
                                   long deadline, BotTaskMode.Lease lease) {
        while (active(bot, expectedMap, deadline, lease)) {
            MapItem priorityDrop = priorityPassDrop(bot, expectedMap);
            Point movementTarget = priorityDrop == null ? target : priorityDrop.getPosition();
            Point current = bot.getPosition();
            if (priorityDrop != null && current != null && near(current, movementTarget)) {
                GCMovement.stop(bot);
                if (!pickupPriorityPass(bot, expectedMap, priorityDrop) && !pause()) {
                    return false;
                }
                continue;
            }
            if (area.contains(bot.getPosition())) {
                GCMovement.stop(bot);
                return true;
            }
            if (wasTaskMoveAbandoned(bot, expectedMap, movementTarget)) {
                GCMovement.stop(bot);
                return false;
            }
            GCMovement.move(bot, movementTarget.x, movementTarget.y);
            if (!pause()) {
                return false;
            }
        }
        return false;
    }

    public static boolean wasTaskMoveAbandoned(Character bot, MapleMap expectedMap, Point target) {
        return bot != null && expectedMap != null && bot.getMap() == expectedMap
                && isDrivenPartyQuestTaskMap(expectedMap.getId())
                && GCMovement.wasPreciseMoveAbandoned(bot, target);
    }

    private static boolean isToyTower101TaskMap(int mapId) {
        return mapId >= 922010100 && mapId <= 922011100;
    }

    private static boolean isDrivenPartyQuestTaskMap(int mapId) {
        return org.gms.soloMapling.ArtificialPlayer.BotRuntime.BotRuntimeConstants
                .isDrivenPartyQuestTaskMap(mapId);
    }

    public static MoveResult moveToStableSurfaceResult(EventInstanceManager eim, Character bot, MapleMap expectedMap,
                                                       Point target, long deadline, BotTaskMode.Lease lease) {
        return moveToStableSurfaceResult(eim, bot, expectedMap, target, deadline, lease, false);
    }

    public static MoveResult moveToStableSurfaceResult(EventInstanceManager eim, Character bot, MapleMap expectedMap,
                                                       Point target, long deadline, BotTaskMode.Lease lease,
                                                       boolean requirePreciseSurface) {
        if (target == null) {
            return MoveResult.CANCELLED;
        }
        if (expectedMap != null && bot.getMap() != expectedMap) {
            return MoveResult.WRONG_MAP;
        }
        Point lastPosition = bot.getPosition();
        long noProgressSince = System.currentTimeMillis();
        int mapId = bot.getMapId();
        int peakY = lastPosition == null ? Integer.MAX_VALUE : lastPosition.y;
        double bestDistSq = target.distanceSq(lastPosition == null ? target : lastPosition);
        long lastNetProgressSince = System.currentTimeMillis();
        while (eim == null
                ? active(bot, expectedMap, deadline, lease)
                : active(eim, bot, expectedMap, deadline, lease)) {
            if (GCMovement.isMovementFrozen(bot)) {
                if (!pause()) {
                    return MoveResult.CANCELLED;
                }
                continue;
            }
            Point current = bot.getPosition();
            if (current == null) {
                return MoveResult.CANCELLED;
            }
            if (GCMovement.isStandingStable(bot)) {
                peakY = Math.min(peakY, current.y);
            }
            MapItem priorityDrop = priorityPassDrop(bot, expectedMap);
            Point movementTarget = priorityDrop == null ? target : priorityDrop.getPosition();
            if (priorityDrop != null && near(current, movementTarget)) {
                GCMovement.stop(bot);
                if (!pickupPriorityPass(bot, expectedMap, priorityDrop) && !pause()) {
                    return MoveResult.CANCELLED;
                }
                continue;
            }
            if (LudiDeadFloorTable.atDeadFloor(mapId, current.y)) {
                GCMovement.stop(bot);
                return MoveResult.UNREACHABLE;
            }
            Integer clampFloorY = LudiFloorClampTable.floorClampY(mapId);
            if (near(current, target)) {
                if (!requirePreciseSurface || preciseSurfaceReached(current, target)) {
                    GCMovement.stop(bot);
                    return MoveResult.ARRIVED;
                }
            }
            if (wasTaskMoveAbandoned(bot, expectedMap, movementTarget)) {
                log.info("[ludi-task] move-abandoned botId={} mapId={} current={} target={}",
                        bot.getId(), mapId, current, movementTarget);
                GCMovement.stop(bot);
                if (GCMovement.recover(bot)) {
                    log.info("[ludi-task] dead-end-recovery botId={} mapId={} pos={}",
                            bot.getId(), mapId, bot.getPosition());
                    if (!pause(2_000L)) {
                        return MoveResult.CANCELLED;
                    }
                }
                return MoveResult.UNREACHABLE;
            }
            if (mapId == LudiStage1Plan.MAP_ID && clampFloorY != null
                    && current.y - peakY > LEDGE_FALL_THRESHOLD_PX
                    && movementTarget.y <= current.y + NEAR_Y
                    && Math.abs(current.x - lastPosition.x) <= LEDGE_FALL_X_TOLERANCE) {
                log.info("[ludi-task] move-ledge-fall botId={} mapId={} peakY={} current=({},{}) target=({},{})",
                        bot.getId(), mapId, peakY, current.x, current.y, movementTarget.x, movementTarget.y);
                GCMovement.stop(bot);
                return MoveResult.UNREACHABLE;
            }
            boolean ludiUpperToFloor = mapId == LudiStage3Plan.MAP_ID && clampFloorY != null
                    && current.y < clampFloorY && movementTarget.y >= clampFloorY - NEAR_Y;
            boolean stalled = ludiUpperToFloor
                    ? (lastPosition == null
                            || Math.abs(current.y - clampFloorY) >= Math.abs(lastPosition.y - clampFloorY) - 2)
                    : (lastPosition == null || current.distanceSq(lastPosition) <= 1.0);
            if (stalled) {
                if (System.currentTimeMillis() - noProgressSince >= NO_PROGRESS_MS) {
                    if (!teleportAllowed()) {
                        GCMovement.stop(bot);
                        return MoveResult.UNREACHABLE;
                    }
                    if (mapId == LudiStage3Plan.MAP_ID && clampFloorY != null
                            && current.y < clampFloorY && movementTarget.y >= clampFloorY - NEAR_Y) {
                        Point ground = GCMovement.groundPointBelow(expectedMap, movementTarget.x, movementTarget.y);
                        if (ground == null) {
                            ground = new Point(movementTarget.x, movementTarget.y);
                        }
                        GCMovement.forceTeleportAndFreeze(bot, ground.x, ground.y, MAIN_STAGE_HANDOFF_FREEZE_MS);
                        lastPosition = bot.getPosition();
                        noProgressSince = System.currentTimeMillis();
                        if (!pause()) {
                            return MoveResult.CANCELLED;
                        }
                        continue;
                    }
                    if (mapId == LudiStage3Plan.MAP_ID && clampFloorY != null
                            && current.y < clampFloorY && movementTarget.y < clampFloorY - NEAR_Y) {
                        GCMovement.stop(bot);
                        return MoveResult.UNREACHABLE;
                    }
                    GCMovement.stop(bot);
                    return MoveResult.UNREACHABLE;
                }
            } else {
                lastPosition = current;
                noProgressSince = System.currentTimeMillis();
                double distSq = movementTarget.distanceSq(current);
                if (distSq < bestDistSq - 25.0) {
                    bestDistSq = distSq;
                    lastNetProgressSince = System.currentTimeMillis();
                } else if (System.currentTimeMillis() - lastNetProgressSince >= NET_STALL_TIMEOUT_MS) {
                    GCMovement.stop(bot);
                    log.info("[ludi-task] move-net-stall botId={} mapId={} current=({},{}) target=({},{}) "
                                    + "bestDistSq={} noProgressMs={}",
                            bot.getId(), mapId, current.x, current.y, movementTarget.x, movementTarget.y,
                            (long) bestDistSq, System.currentTimeMillis() - lastNetProgressSince);
                    return MoveResult.UNREACHABLE;
                }
            }
            GCMovement.move(bot, movementTarget.x, movementTarget.y);
            if (!pause()) {
                return MoveResult.CANCELLED;
            }
        }
        if (expectedMap != null && bot.getMap() != expectedMap) {
            return MoveResult.WRONG_MAP;
        }
        if (System.currentTimeMillis() > deadline) {
            return MoveResult.TIMEOUT;
        }
        return MoveResult.CANCELLED;
    }

    public static boolean awaitStandStillBeforeHit(Character bot, MapleMap map, long deadline,
                                                  BotTaskMode.Lease lease) {
        if (bot == null) {
            return false;
        }
        long budgetEnd = Math.min(deadline, System.currentTimeMillis()
                + ACT_STAND_STILL_MS + ACT_STAND_STILL_SLACK_MS);
        long standSince = 0L;
        Point anchor = null;
        while (System.currentTimeMillis() < budgetEnd) {
            if (map != null && !active(bot, map, deadline, lease)) {
                return false;
            }
            Point now = bot.getPosition();
            boolean still = now != null && GCMovement.isStableForAttack(bot)
                    && (anchor == null
                    || (Math.abs(now.x - anchor.x) <= ACT_STAND_STILL_PX
                    && Math.abs(now.y - anchor.y) <= ACT_STAND_STILL_PX));
            if (!still) {
                standSince = 0L;
                anchor = now;
            } else {
                if (anchor == null) {
                    anchor = now;
                }
                long nowMs = System.currentTimeMillis();
                if (standSince == 0L) {
                    standSince = nowMs;
                } else if (nowMs - standSince >= ACT_STAND_STILL_MS) {
                    return true;
                }
            }
            if (!pause(POLL_MS)) {
                return false;
            }
        }
        return false;
    }

    public static boolean enterRoom(EventInstanceManager eim, Character bot, MapleMap stageMap,
                                    MapleMap roomMap, String portalName, long deadline,
                                    BotTaskMode.Lease lease) {
        if (!inEvent(eim, bot) || !active(bot, null, deadline, lease) || stageMap == null || roomMap == null) {
            return false;
        }
        if (bot.getMap() == roomMap) {
            return true;
        }
        if (bot.getMap() != stageMap) {
            return false;
        }
        Portal portal = stageMap.getPortal(portalName);
        if (!targets(portal, roomMap) || eim.getMapInstance(roomMap.getId()) != roomMap) {
            return false;
        }
        if (moveTo(bot, stageMap, portal.getPosition(), deadline, lease)
                && BotMapChangeLifecycle.changeMapWithinTask(bot, eim, roomMap,
                () -> GCMovement.enterPortal(bot, portal)) && bot.getMap() == roomMap) {
            return true;
        }
        if (!inEvent(eim, bot) || bot.getMap() != stageMap || !lease.isActive()) {
            return false;
        }
        Portal landing = roomMap.getPortal("st00");
        if (landing == null) {
            landing = roomMap.getPortal(0);
        }
        if (landing == null || !lease.isActive()) {
            return false;
        }
        Portal targetLanding = landing;
        return BotMapChangeLifecycle.changeMapWithinTask(bot, eim, roomMap,
                () -> bot.changeMap(roomMap, targetLanding));
    }

    public static boolean returnToStage(EventInstanceManager eim, Character bot, MapleMap roomMap, MapleMap stageMap,
                                        long deadline, BotTaskMode.Lease lease) {
        if (returnToStageThroughPortal(eim, bot, roomMap, stageMap, deadline, lease)) {
            return true;
        }
        if (!inEvent(eim, bot) || !active(bot, null, deadline, lease) || roomMap == null || stageMap == null
                || bot.getMap() != roomMap || eim.getMapInstance(stageMap.getId()) != stageMap) {
            return false;
        }
        Portal landing = stageMap.getPortal("st00");
        if (landing == null) {
            return false;
        }
        return BotMapChangeLifecycle.changeMapWithinTask(bot, eim, stageMap,
                () -> bot.changeMap(stageMap, landing));
    }

    public static boolean returnToStageThroughPortal(EventInstanceManager eim, Character bot, MapleMap roomMap,
                                                     MapleMap stageMap, long deadline, BotTaskMode.Lease lease) {
        return returnToStageThroughPortal(eim, bot, roomMap, stageMap, deadline, lease, null);
    }

    public static boolean returnToStageThroughPortal(EventInstanceManager eim, Character bot, MapleMap roomMap,
                                                     MapleMap stageMap, long deadline, BotTaskMode.Lease lease,
                                                     Point destinationLanding) {
        if (!inEvent(eim, bot) || !active(bot, null, deadline, lease)) {
            return false;
        }
        if (bot.getMap() == stageMap) {
            return true;
        }
        if (roomMap == null || stageMap == null || bot.getMap() != roomMap) {
            return false;
        }
        Portal exit = roomMap.getPortals().stream()
                .filter(portal -> targets(portal, stageMap)).findFirst().orElse(null);
        Point landing = destinationLanding == null ? null : new Point(destinationLanding);
        if (exit != null
                && moveTo(bot, roomMap, exit.getPosition(), deadline, lease)
                && BotMapChangeLifecycle.changeMapWithinTask(bot, eim, stageMap,
                () -> {
                    if (landing != null) {
                        bot.changeMap(stageMap, landing);
                    } else {
                        GCMovement.enterPortal(bot, exit);
                    }
                }) && bot.getMap() == stageMap) {
            return true;
        }
        return false;
    }

    public static boolean activateAllReactors(Character bot, MapleMap roomMap, long deadline,
                                              BotTaskMode.Lease lease) {
        return activateReactors(bot, roomMap, roomMap.getAllReactors(), deadline, lease);
    }

    public static boolean activateReactorsById(Character bot, MapleMap roomMap, int reactorId, long deadline,
                                               BotTaskMode.Lease lease) {
        return activateReactors(bot, roomMap, roomMap.getAllReactors().stream()
                .filter(reactor -> reactor.getId() == reactorId).toList(), deadline, lease);
    }

    public static boolean activateReactorsFor(Character bot, MapleMap roomMap, List<Reactor> reactors,
                                              long deadline, BotTaskMode.Lease lease) {
        return activateReactors(bot, roomMap, reactors, deadline, lease);
    }

    public static boolean breakReactorsWithDrops(Character bot, MapleMap roomMap, List<Reactor> reactors,
                                                 int dropItemId, long deadline, BotTaskMode.Lease lease) {
        if (reactors.isEmpty()) {
            return false;
        }
        for (Reactor reactor : reactorsForTopDownStart(bot, reactors)) {
            if (!active(bot, roomMap, deadline, lease)) {
                return false;
            }
            if (!reactor.isActive()) {
                continue;
            }
            MoveResult moveResult = moveToStableSurfaceResult(null, bot, roomMap,
                    reactor.getPosition(), deadline, lease);
            if (moveResult != MoveResult.ARRIVED) {
                return false;
            }
            if (!awaitStandStillBeforeHit(bot, roomMap, deadline, lease)) {
                log.info("[ludi-box] hit-stand-still-not-reached botId={} reactorId={} pos={}",
                        bot.getId(), reactor.getObjectId(), bot.getPosition());
                return false;
            }
            int hits = 0;
            while (reactor.isActive() && reactor.getState() < MAX_BOX_HITS && hits < MAX_BOX_HITS) {
                CustomReactor.hitReactor(roomMap, reactor.getObjectId());
                hits++;
                if (!pause(BOX_HIT_PAUSE_MS)) {
                    return false;
                }
            }
            if (reactor.isActive()) {
                return false;
            }
            if (!CustomReactor.dropItemAtReactor(roomMap, reactor.getObjectId(), dropItemId, bot)) {
                return false;
            }
            if (!pause()) {
                return false;
            }
        }
        return true;
    }

    public static boolean breakReactorsAndCollectOwnedDrops(Character bot, MapleMap roomMap, List<Reactor> reactors,
                                                            int dropItemId, long deadline, BotTaskMode.Lease lease) {
        if (reactors.isEmpty()) {
            return false;
        }
        int entryPassBaseline = bot.getItemQuantity(dropItemId, false);
        boolean allBroken = true;
        for (Reactor reactor : reactorsForTopDownStart(bot, reactors)) {
            if (!active(bot, roomMap, deadline, lease)) {
                return false;
            }
            if (!reactor.isActive()) {
                continue;
            }
            MoveResult moveResult = moveToStableSurfaceResult(null, bot, roomMap, reactor.getPosition(), deadline, lease);
            if (moveResult != MoveResult.ARRIVED) {
                log.info("[wanju2] box-flow-failed phase=move botId={} reactorId={} target={} result={} pos={}",
                        bot.getId(), reactor.getObjectId(), reactor.getPosition(), moveResult, bot.getPosition());
                allBroken = false;
                continue;
            }

            BotMovementState entry = GCMovement.getState(bot);
            if (entry != null && (entry.inAir || entry.climbing)) {
                long stableDeadline = System.currentTimeMillis() + 1_000L;
                while (System.currentTimeMillis() < stableDeadline
                        && (entry.inAir || entry.climbing)
                        && active(bot, roomMap, deadline, lease)) {
                    if (!pause(POLL_MS)) {
                        return false;
                    }
                }
                if (entry.inAir || entry.climbing) {
                    if (entry.climbing) {
                        GCMovement.dismountRope(bot, 0);
                        long landingDeadline = System.currentTimeMillis() + 1_000L;
                        while (System.currentTimeMillis() < landingDeadline
                                && (entry.inAir || entry.climbing)
                                && active(bot, roomMap, deadline, lease)) {
                            if (!pause(POLL_MS)) {
                                return false;
                            }
                        }
                    }
                    if (entry.inAir || entry.climbing) {
                        if (BotLogPartyScope.allows(bot)) {
                            log.warn("[ludi-box] attack-unstable botId={} reactorId={} inAir={} climbing={} pos={}",
                                    bot.getId(), reactor.getObjectId(), entry.inAir, entry.climbing, bot.getPosition());
                        }
                        if (moveToStableSurfaceResult(null, bot, roomMap, reactor.getPosition(), deadline, lease)
                                != MoveResult.ARRIVED) {
                            return false;
                        }
                        entry = GCMovement.getState(bot);
                        if (entry != null && (entry.inAir || entry.climbing)) {
                            return false;
                        }
                    }
                }
            }

            if (!awaitStandStillBeforeHit(bot, roomMap, deadline, lease)) {
                log.info("[wanju2] box-flow-failed phase=stand-still botId={} reactorId={} pos={}",
                        bot.getId(), reactor.getObjectId(), bot.getPosition());
                allBroken = false;
                continue;
            }
            int hits = 0;
            while (reactor.isActive() && reactor.getState() < MAX_BOX_HITS && hits < MAX_BOX_HITS + 1) {
                BotAttack.basicSwing(bot);
                reactor.hitReactor(bot.getClient());
                hits++;
                if (!pause(BOX_HIT_PAUSE_MS)) {
                    return false;
                }
            }
            if (reactor.isActive() && reactor.getState() < MAX_BOX_HITS) {
                log.info("[wanju2] box-flow-failed phase=hit-limit botId={} reactorId={} hits={} state={} pos={}",
                        bot.getId(), reactor.getObjectId(), hits, reactor.getState(), bot.getPosition());
                allBroken = false;
                continue;
            }
            log.info("[ludi-box] box-broken botId={} reactorId={} hits={} state={} pos={}",
                    bot.getId(), reactor.getObjectId(), hits, reactor.getState(), bot.getPosition());
            GCMovement.stop(bot);
            int baseline = bot.getItemQuantity(dropItemId, false);
            if (!CustomReactor.dropItemAtReactor(roomMap, reactor.getObjectId(), dropItemId, bot)) {
                log.info("[wanju2] box-flow-failed phase=manual-drop botId={} reactorId={} itemId={} pos={}",
                        bot.getId(), reactor.getObjectId(), dropItemId, bot.getPosition());
                return false;
            }
            if (!searchForOwnedPassAfterBox(bot, roomMap, baseline, deadline, lease)) {
                log.warn("[ludi-box] box-pass-search-fail botId={} reactorId={} baseline={} passes={} pos={}",
                        bot.getId(), reactor.getObjectId(), baseline,
                        bot.getItemQuantity(dropItemId, false), bot.getPosition());
                return false;
            }
            log.info("[ludi-box] box-pass-search-ok botId={} reactorId={} graceMs={} passes={} pos={}",
                    bot.getId(), reactor.getObjectId(), stageBoxSpawnGraceMs(roomMap.getId()),
                    bot.getItemQuantity(dropItemId, false), bot.getPosition());
            log.info("[ludi-box] box-owned-pickup-ok botId={} reactorId={} passes={} pos={}",
                    bot.getId(), reactor.getObjectId(),
                    bot.getItemQuantity(dropItemId, false), bot.getPosition());
        }
        int gained = Math.max(0, bot.getItemQuantity(dropItemId, false) - entryPassBaseline);
        return allBroken || gained >= reactors.size();
    }

    public static boolean breakReactorsWithSpawn(Character bot, MapleMap roomMap, List<Reactor> reactors,
                                                long deadline, BotTaskMode.Lease lease) {
        if (reactors.isEmpty()) {
            return false;
        }
        boolean allBroken = true;
        for (Reactor reactor : reactorsForTopDownStart(bot, reactors)) {
            if (!active(bot, roomMap, deadline, lease)) {
                return false;
            }
            if (!reactor.isActive()) {
                continue;
            }
            MoveResult moveResult = moveToStableSurfaceResult(null, bot, roomMap,
                    reactor.getPosition(), deadline, lease);
            if (moveResult != MoveResult.ARRIVED) {
                log.warn("[ludi-task] breakReactorsWithSpawn move-failed botId={} reactorId={} pos={} target={} result={}",
                        bot.getId(), reactor.getObjectId(), bot.getPosition(), reactor.getPosition(), moveResult);
                allBroken = false;
                continue;
            }
            if (!awaitStandStillBeforeHit(bot, roomMap, deadline, lease)) {
                log.info("[ludi-task] breakReactorsWithSpawn stand-still-not-reached botId={} reactorId={} pos={}",
                        bot.getId(), reactor.getObjectId(), bot.getPosition());
                allBroken = false;
                continue;
            }
            int hits = 0;
            while (reactor.isActive() && hits < MAX_BOX_HITS) {
                reactor.hitReactor(bot.getClient());
                hits++;
                if (!pause()) {
                    return false;
                }
            }
            if (reactor.isActive()) {
                log.warn("[ludi-task] breakReactorsWithSpawn hit-limit-reached botId={} reactorId={} hits={} pos={}",
                        bot.getId(), reactor.getObjectId(), hits, bot.getPosition());
                allBroken = false;
            }
        }
        return allBroken;
    }

    public static boolean basicAttackReactorsWithSpawn(Character bot, MapleMap roomMap, List<Reactor> reactors,
                                                       long deadline, BotTaskMode.Lease lease) {
        if (reactors.isEmpty()) {
            return false;
        }
        boolean allBroken = true;
        for (Reactor reactor : reactorsForTopDownStart(bot, reactors)) {
            if (!active(bot, roomMap, deadline, lease)) {
                return false;
            }
            if (!reactor.isActive()) {
                continue;
            }
            MoveResult moveResult = moveToStableSurfaceResult(null, bot, roomMap,
                    reactor.getPosition(), deadline, lease);
            if (moveResult != MoveResult.ARRIVED) {
                log.warn("[ludi-task] basicAttackReactorsWithSpawn move-failed botId={} reactorId={} pos={} target={} result={}",
                        bot.getId(), reactor.getObjectId(), bot.getPosition(), reactor.getPosition(), moveResult);
                allBroken = false;
                continue;
            }
            if (!awaitStandStillBeforeHit(bot, roomMap, deadline, lease)) {
                log.info("[ludi-task] basicAttackReactorsWithSpawn stand-still-not-reached botId={} reactorId={} pos={}",
                        bot.getId(), reactor.getObjectId(), bot.getPosition());
                allBroken = false;
                continue;
            }
            long boxDeadline = System.currentTimeMillis() + boxBasicAttackDurationMs();
            int hits = 0;
            while (reactor.isActive() && System.currentTimeMillis() < boxDeadline
                    && active(bot, roomMap, deadline, lease)) {
                try {
                    BotAttack.basicSwing(bot);
                } catch (Throwable t) {
                    log.warn("[ludi-task] basicAttackReactorsWithSpawn swing-failed botId={} reactorId={} err={}",
                            bot.getId(), reactor.getObjectId(), t.toString());
                }
                reactor.hitReactor(bot.getClient());
                hits++;
                if (!pause(BOX_HIT_PAUSE_MS)) {
                    return false;
                }
            }
            if (reactor.isActive()) {
                log.warn("[ludi-task] basicAttackReactorsWithSpawn hit-timeout botId={} reactorId={} hits={} pos={}",
                        bot.getId(), reactor.getObjectId(), hits, bot.getPosition());
                allBroken = false;
            } else {
                log.info("[ludi-box] box-broken botId={} reactorId={} hits={} state={} pos={}",
                        bot.getId(), reactor.getObjectId(), hits, reactor.getState(), bot.getPosition());
                if (!activelyFarmStageThreeBoxSpawn(bot, roomMap, deadline, lease)) {
                    log.warn("[ludi-box] box-wait-register-fail botId={} reactorId={} pos={}",
                            bot.getId(), reactor.getObjectId(), bot.getPosition());
                    return false;
                }
                log.info("[ludi-box] box-wait-register-ok botId={} reactorId={} graceMs={} pos={}",
                        bot.getId(), reactor.getObjectId(), stageBoxSpawnGraceMs(roomMap.getId()), bot.getPosition());
            }
        }
        return allBroken;
    }

    private static boolean waitForStageBoxSpawnRegistration(Character bot, MapleMap roomMap,
                                                            long deadline, BotTaskMode.Lease lease) {
        long graceMs = stageBoxSpawnGraceMs(roomMap.getId());
        if (graceMs == 0L) {
            return true;
        }
        long waitUntil = Math.min(deadline, System.currentTimeMillis() + graceMs);
        while (System.currentTimeMillis() < waitUntil) {
            if (!active(bot, roomMap, deadline, lease)) {
                return false;
            }
            long remaining = waitUntil - System.currentTimeMillis();
            if (remaining <= 0) {
                break;
            }
            if (!pause(Math.min(POLL_MS, remaining))) {
                return false;
            }
        }
        return active(bot, roomMap, deadline, lease);
    }

    public static void clearBotRuntimeState(Character bot) {
        if (bot == null) {
            return;
        }
        int botId = bot.getId();
        PassPickupPriority priority = PASS_PICKUP_PRIORITIES.remove(botId);
        if (priority != null) {
            priority.stickyMonsters.remove(botId);
        }
        NEXT_BAG_CLEAN_AT.remove(botId);
        STAGE3_COMBAT_ASSIGNMENTS.remove(botId);
    }

    public static void beginStageThreeCombat(Character bot, int workerIndex, int workerCount) {
        if (bot == null) {
            return;
        }
        int station = LudiStage3Plan.initialCombatStation(workerIndex, workerCount);
        int laneX = LudiStage3Plan.floorLaneX(workerIndex, workerCount);
        STAGE3_COMBAT_ASSIGNMENTS.put(bot.getId(),
                new StageThreeCombatAssignment(laneX));
        log.info("[wanju3] combat-assign botId={} station={} laneX={} workers={}",
                bot.getId(), station, laneX, workerCount);
    }

    public static void clearStageThreeCombat(Character bot) {
        if (bot != null) {
            STAGE3_COMBAT_ASSIGNMENTS.remove(bot.getId());
        }
    }

    private static boolean activelyFarmStageThreeBoxSpawn(Character bot, MapleMap roomMap,
                                                           long deadline, BotTaskMode.Lease lease) {
        if (roomMap.getId() != LudiStage3Plan.MAP_ID) {
            return waitForStageBoxSpawnRegistration(bot, roomMap, deadline, lease);
        }
        long searchUntil = Math.min(deadline,
                System.currentTimeMillis() + stageBoxSpawnGraceMs(roomMap.getId()));
        int baseline = bot.getItemQuantity(PASS_ITEM_ID, false);
        MoveResult result = farmPasses(bot, roomMap, List.of(LudiStage3Plan.MONSTER_ID), baseline,
                Integer.MAX_VALUE, searchUntil, lease, new java.util.HashSet<>());
        int gained = Math.max(0, bot.getItemQuantity(PASS_ITEM_ID, false) - baseline);
        log.info("[ludi-box] box-spawn-farm botId={} windowMs={} result={} baseline={} gained={} "
                        + "pickupConfirmed={} pos={}",
                bot.getId(), stageBoxSpawnGraceMs(roomMap.getId()), result, baseline, gained,
                gained > 0, bot.getPosition());
        return active(bot, roomMap, deadline, lease);
    }

    private static boolean searchForOwnedPassAfterBox(Character bot, MapleMap roomMap, int baseline,
                                                      long deadline, BotTaskMode.Lease lease) {
        long searchUntil = Math.min(deadline,
                System.currentTimeMillis() + stageBoxSpawnGraceMs(roomMap.getId()));
        while (active(bot, roomMap, deadline, lease) && System.currentTimeMillis() < searchUntil) {
            MapItem drop = nearestPickupReady(bot, ownedPassDrops(bot, roomMap));
            if (drop != null) {
                if (moveToStableSurfaceResult(null, bot, roomMap, drop.getPosition(), searchUntil, lease)
                        != MoveResult.ARRIVED) {
                    return false;
                }
                pickupPriorityPass(bot, roomMap, drop);
            }
            long remaining = searchUntil - System.currentTimeMillis();
            if (remaining > 0 && !pause(Math.min(POLL_MS, remaining))) {
                return false;
            }
        }
        return active(bot, roomMap, deadline, lease)
                && bot.getItemQuantity(PASS_ITEM_ID, false) > baseline;
    }

    private static boolean activateReactors(Character bot, MapleMap roomMap, List<Reactor> reactors,
                                            long deadline, BotTaskMode.Lease lease) {
        if (reactors.isEmpty()) {
            return false;
        }
        for (Reactor reactor : reactorsForTopDownStart(bot, reactors)) {
            if (!active(bot, roomMap, deadline, lease)) {
                return false;
            }
            if (!moveTo(bot, roomMap, reactor.getPosition(), deadline, lease)) {
                return false;
            }
            if (!awaitStandStillBeforeHit(bot, roomMap, deadline, lease)) {
                log.info("[ludi-task] activateReactors stand-still-not-reached botId={} reactorId={} pos={}",
                        bot.getId(), reactor.getObjectId(), bot.getPosition());
                return false;
            }
            reactor.hitReactor(bot.getClient());
            if (!pause()) {
                return false;
            }
        }
        return true;
    }

    public static boolean collectPasses(Character bot, MapleMap map, int expectedPasses,
                                        long deadline, BotTaskMode.Lease lease) {
        if (expectedPasses < 1) {
            return false;
        }
        int baseline = bot.getItemQuantity(PASS_ITEM_ID, false);
        return collectPassesFromBaseline(bot, map, baseline, expectedPasses, deadline, lease);
    }

    public static boolean collectPassesFromBaseline(Character bot, MapleMap map, int baseline, int requiredPasses,
                                                    long deadline, BotTaskMode.Lease lease) {
        return collectPassesFromBaseline(bot, map, baseline, requiredPasses, deadline, lease, false);
    }

    public static boolean collectOwnedPassesFromBaseline(Character bot, MapleMap map, int baseline,
                                                         int requiredPasses, long deadline, BotTaskMode.Lease lease) {
        return collectPassesFromBaseline(bot, map, baseline, requiredPasses, deadline, lease, true);
    }

    private static boolean collectPassesFromBaseline(Character bot, MapleMap map, int baseline, int requiredPasses,
                                                      long deadline, BotTaskMode.Lease lease, boolean ownDropsOnly) {
        if (requiredPasses < 1) {
            return false;
        }
        Point lastPosition = bot.getPosition();
        int lastPasses = bot.getItemQuantity(PASS_ITEM_ID, false);
        long noProgressSince = System.currentTimeMillis();
        long noProgressMs = Math.max(POLL_MS, (long) stuckRoundLimit() * POLL_MS);
        while (active(bot, map, deadline, lease)) {
            if (bot.getItemQuantity(PASS_ITEM_ID, false) - baseline >= requiredPasses) {
                return true;
            }
            if (GCMovement.isMovementFrozen(bot)) {
                if (!pause()) {
                    return false;
                }
                continue;
            }
            List<MapItem> drops = ownDropsOnly ? ownedPassDrops(bot, map) : passDrops(map);
            if (drops.isEmpty()) {
                Point current = bot.getPosition();
                int currentPasses = bot.getItemQuantity(PASS_ITEM_ID, false);
                if ((current != null && lastPosition != null && current.distanceSq(lastPosition) > 1.0)
                        || currentPasses != lastPasses) {
                    lastPosition = current;
                    lastPasses = currentPasses;
                    noProgressSince = System.currentTimeMillis();
                } else if (System.currentTimeMillis() - noProgressSince >= noProgressMs) {
                    GCMovement.stop(bot);
                    return false;
                }
                if (!pause()) {
                    return false;
                }
                continue;
            }
            MapItem drop = nearestPickupReady(bot, drops);
            if (drop == null) {
                if (!pause()) {
                    return false;
                }
                continue;
            }
            if (moveToStableSurfaceResult(null, bot, map, drop.getPosition(), deadline, lease)
                    != MoveResult.ARRIVED) {
                return false;
            }
            if (!pickupPriorityPass(bot, map, drop) && !pause()) {
                return false;
            }
            lastPosition = bot.getPosition();
            lastPasses = bot.getItemQuantity(PASS_ITEM_ID, false);
            noProgressSince = System.currentTimeMillis();
        }
        return false;
    }

    public static boolean clearAllMonsters(Character bot, MapleMap map, long deadline, BotTaskMode.Lease lease) {
        return clearMonsters(bot, map, map.getAllMonsters().stream().map(Monster::getId).toList(), deadline, lease, null);
    }

    public static boolean clearMonstersById(Character bot, MapleMap map, List<Integer> monsterIds,
                                            long deadline, BotTaskMode.Lease lease) {
        return clearMonsters(bot, map, monsterIds, deadline, lease, null);
    }

    public static boolean clearMonstersById(Character bot, MapleMap map, List<Integer> monsterIds,
                                            long deadline, BotTaskMode.Lease lease,
                                            java.util.Set<Integer> unreachableMonsterIds) {
        return clearMonsters(bot, map, monsterIds, deadline, lease, unreachableMonsterIds);
    }

    public static boolean clearMonstersAtInwardStandoff(Character bot, MapleMap map, int monsterId,
                                                        long deadline, BotTaskMode.Lease lease) {
        while (active(bot, map, deadline, lease)) {
            List<Monster> targets = map.getAllMonsters().stream()
                    .filter(monster -> monster.getId() == monsterId && monster.isAlive()).toList();
            if (targets.isEmpty()) {
                return true;
            }
            Monster target = nearestMonsterForStage(bot, targets, map.getId());
            if (target == null || target.getPosition() == null) {
                return false;
            }
            Point standoff = LudiStage3Plan.inwardStandoff(target.getPosition());
            Point position = bot.getPosition();
            if (position == null || !GCMovement.attackSurfaceCompatible(map, position.x, position.y,
                    target.getPosition().x, target.getPosition().y)
                    || Math.abs(position.x - standoff.x) > NEAR_X
                    || Math.abs(position.y - standoff.y) > NEAR_Y) {
                if (!moveTo(bot, map, standoff, deadline, lease)) {
                    return false;
                }
            }
            BotAttackDriver.botAttackCommandMode(bot);
            if (!pause()) {
                return false;
            }
        }
        return false;
    }

    public static MoveResult farmPasses(Character bot, MapleMap map, List<Integer> monsterIds, int requiredPasses,
                                        long deadline, BotTaskMode.Lease lease) {
        if (requiredPasses < 1) {
            return MoveResult.CANCELLED;
        }
        return farmPasses(bot, map, monsterIds, bot.getItemQuantity(PASS_ITEM_ID, false), requiredPasses,
                deadline, lease);
    }

    public static MoveResult farmPasses(Character bot, MapleMap map, List<Integer> monsterIds, int baseline,
                                        int requiredPasses, long deadline, BotTaskMode.Lease lease) {
        return farmPassesImpl(bot, map, monsterIds, baseline, requiredPasses, deadline, lease, null);
    }

    public static MoveResult farmPasses(Character bot, MapleMap map, List<Integer> monsterIds, int baseline,
                                        int requiredPasses, long deadline, BotTaskMode.Lease lease,
                                        java.util.Set<Integer> unreachableMonsterIds) {
        return farmPassesImpl(bot, map, monsterIds, baseline, requiredPasses, deadline, lease,
                unreachableMonsterIds);
    }

    private static MoveResult farmPassesImpl(Character bot, MapleMap map, List<Integer> monsterIds, int baseline,
                                             int requiredPasses, long deadline, BotTaskMode.Lease lease,
                                             java.util.Set<Integer> unreachableMonsterIds) {
        if (requiredPasses < 1) {
            return MoveResult.CANCELLED;
        }
        int stuckRounds = 0;
        int noTargetRounds = 0;
        int stanceRounds = 0;
        boolean stanceExhausted = false;
        Point lastPos = bot.getPosition();
        int lastPasses = baseline;
        int lastKills = countAliveTargets(map, monsterIds);
        int stuckLimit = stuckRoundLimit();
        int mapId = map.getId();
        long dropGraceUntilMs = 0L;
        while (activeExceptAlive(bot, map, deadline, lease)) {
            if (!bot.isAlive()) {
                if (!awaitBotRevival(bot, map, deadline, lease)) {
                    return MoveResult.CANCELLED;
                }
                stuckRounds = 0;
                lastPos = bot.getPosition();
                lastPasses = bot.getItemQuantity(PASS_ITEM_ID, false);
                lastKills = countAliveTargets(map, monsterIds);
            }
            if (GCMovement.isMovementFrozen(bot)) {
                if (!pause()) {
                    return MoveResult.CANCELLED;
                }
                continue;
            }
            Point botPos = bot.getPosition();
            if (botPos != null && LudiDeadFloorTable.atDeadFloor(mapId, botPos.y)) {
                GCMovement.stop(bot);
                return MoveResult.STUCK;
            }
            int currentPasses = bot.getItemQuantity(PASS_ITEM_ID, false);
            if (currentPasses - baseline >= requiredPasses) {
                return MoveResult.ARRIVED;
            }
            List<MapItem> drops = passDrops(map);
            if (!drops.isEmpty()) {
                MapItem drop = nearestPickupReady(bot, drops);
                if (drop == null) {
                    if (!pause()) {
                        return MoveResult.CANCELLED;
                    }
                    continue;
                }
                MoveResult moveResult = moveToStableSurfaceResult(null, bot, map, drop.getPosition(), deadline, lease);
                if (moveResult == MoveResult.UNREACHABLE) {
                    return MoveResult.STUCK;
                }
                if (moveResult != MoveResult.ARRIVED) {
                    return MoveResult.CANCELLED;
                }
                if (!pickupPriorityPass(bot, map, drop) && !pause()) {
                    return MoveResult.CANCELLED;
                }
                continue;
            }
            if (System.currentTimeMillis() < dropGraceUntilMs) {
                if (!pause()) {
                    return MoveResult.CANCELLED;
                }
                continue;
            }
            List<Monster> targets = map.getAllMonsters().stream()
                    .filter(monster -> monsterIds.contains(monster.getId()) && monster.isAlive())
                    .filter(monster -> monster.getPosition() == null
                            || !LudiDeadFloorTable.atDeadFloor(mapId, monster.getPosition().y))
                    .filter(monster -> unreachableMonsterIds == null
                            || !unreachableMonsterIds.contains(monster.getObjectId()))
                    .toList();
            if (targets.isEmpty()) {
                noTargetRounds++;
                if (mapId == LudiStage3Plan.MAP_ID && noTargetRounds == 1) {
                    log.info("[wanju3] farm-no-live-targets botId={} botPos={} passes={} baseline={} required={}",
                            bot.getId(), bot.getPosition(), currentPasses, baseline, requiredPasses);
                }
                if (noTargetRounds == 1) {
                    log.info("[ludi-task] farm-no-live-targets botId={} mapId={} botPos={} passes={} baseline={} required={}",
                            bot.getId(), mapId, bot.getPosition(), currentPasses, baseline, requiredPasses);
                }
                if (noTargetRounds >= stuckLimit) {
                    GCMovement.stop(bot);
                    return MoveResult.STUCK;
                }
                if (!pause()) {
                    return MoveResult.CANCELLED;
                }
                continue;
            }
            noTargetRounds = 0;
            if (mapId == LudiStage3Plan.MAP_ID) {
                List<Monster> surfaceTargets = stageThreeSurfaceTargets(bot, targets);
                if (surfaceTargets.isEmpty()) {
                    MoveResult patrolResult = moveStageThreeFloorPatrol(bot, map, deadline, lease);
                    if (patrolResult == MoveResult.UNREACHABLE) {
                        GCMovement.stop(bot);
                        return MoveResult.STUCK;
                    }
                    if (patrolResult != MoveResult.ARRIVED) {
                        return MoveResult.CANCELLED;
                    }
                    noTargetRounds++;
                    if (noTargetRounds == 1) {
                        log.info("[wanju3] farm-no-reachable-surface botId={} botPos={} candidates={}",
                                bot.getId(), bot.getPosition(), targets.size());
                    }
                    if (noTargetRounds >= stuckLimit) {
                        GCMovement.stop(bot);
                        return MoveResult.STUCK;
                    }
                    if (!pause()) {
                        return MoveResult.CANCELLED;
                    }
                    continue;
                }
                targets = surfaceTargets;
            }
            noTargetRounds = 0;
            Monster target = nearestMonsterForStage(bot, targets, mapId);
            if (target == null || target.getPosition() == null) {
                if (mapId == LudiStage3Plan.MAP_ID) {
                    MoveResult patrolResult = moveStageThreeFloorPatrol(bot, map, deadline, lease);
                    if (patrolResult == MoveResult.UNREACHABLE) {
                        GCMovement.stop(bot);
                        return MoveResult.STUCK;
                    }
                    if (patrolResult != MoveResult.ARRIVED) {
                        return MoveResult.CANCELLED;
                    }
                }
                noTargetRounds++;
                if (noTargetRounds >= stuckLimit) {
                    GCMovement.stop(bot);
                    return MoveResult.STUCK;
                }
                if (!pause()) {
                    return MoveResult.CANCELLED;
                }
                continue;
            }
            Point position = bot.getPosition();
            Point targetPos = target.getPosition();
            int reachX = Math.max(120, BotAttackDriver.attackReachX(bot));
            int reachY = Math.max(80, BotAttackDriver.attackReachY(bot));
            int selectionReachY = reachY + (mapId == LudiStage3Plan.MAP_ID
                    ? LudiStage3Plan.FLOAT_TOLERANCE_Y : 0);
            Integer clampFloorY = LudiFloorClampTable.floorClampY(mapId);
            boolean inReach = position != null
                    && Math.abs(position.x - targetPos.x) <= reachX
                    && Math.abs(position.y - targetPos.y) <= reachY;
            if (mapId == LudiStage3Plan.MAP_ID && clampFloorY != null
                    && position != null && position.y < clampFloorY
                    && targetPos.y < clampFloorY && !inReach
                    && targetPos.y < LudiStage3Plan.ENTRY_SPAWN_Y
                    && targetPos.y < position.y
                    && Math.abs(position.y - targetPos.y) > selectionReachY) {
                log.info("[wanju3] farm-target-unreachable branch=upper-platform botId={} botPos={} "
                                + "targetId={} targetPos={} clampFloorY={} reachX={} reachY={}",
                        bot.getId(), position, target.getObjectId(), targetPos, clampFloorY, reachX, reachY);
                GCMovement.stop(bot);
                return MoveResult.STUCK;
            }
            boolean ropeStance = isToyTower101TaskMap(mapId) && inReach && GCMovement.isClimbing(bot);
            if (!ropeStance) {
                stanceRounds = 0;
                stanceExhausted = false;
            } else if (!stanceExhausted) {
                if (++stanceRounds > stuckLimit) {
                    stanceExhausted = true;
                    log.info("[ludi-task] rope-stance-timeout botId={} mapId={} pos={} target={} rounds={}",
                            bot.getId(), mapId, position, targetPos, stanceRounds);
                } else {
                    if (stanceRounds == 1) {
                        log.info("[ludi-task] rope-stance-advance botId={} mapId={} pos={} target={}",
                                bot.getId(), mapId, position, targetPos);
                    }
                    Point footing = GCMovement.groundPointBelow(map, targetPos.x, targetPos.y);
                    Point stanceTarget = footing == null ? targetPos : footing;
                    GCMovement.move(bot, stanceTarget.x, stanceTarget.y);
                    if (!pause()) {
                        return MoveResult.CANCELLED;
                    }
                    continue;
                }
            }
            boolean crossLedge = mapId == LudiStage1Plan.MAP_ID && position != null
                    && !LudiStage1Plan.withinSameAttackBand(position, targetPos);
            if (!inReach || crossLedge) {
                Point movementTarget = crossLedge
                        ? LudiStage1Plan.standPoint(targetPos)
                        : stageThreeFloorProjectedTarget(position, targetPos, clampFloorY, mapId,
                        selectionReachY);
                MoveResult moveResult = crossLedge
                        ? moveToStableSurfaceResult(null, bot, map, movementTarget, deadline, lease, true)
                        : moveToStableSurfaceResult(null, bot, map, movementTarget, deadline, lease);
                if (moveResult == MoveResult.UNREACHABLE) {
                    if (unreachableMonsterIds != null && target != null) {
                        unreachableMonsterIds.add(target.getObjectId());
                        clearStageThreeTarget(bot, target.getObjectId());
                        log.info("[ludi-task] target-unreachable-skipped botId={} mapId={} targetId={} "
                                        + "targetPos={} unreachableTotal={}",
                                bot.getId(), mapId, target.getObjectId(), targetPos, unreachableMonsterIds.size());
                        continue;
                    }
                    return MoveResult.STUCK;
                }
                if (moveResult != MoveResult.ARRIVED) {
                    return MoveResult.CANCELLED;
                }
            }
            position = bot.getPosition();
            targetPos = target.getPosition();
            boolean withinActualAttackReach = position != null && targetPos != null
                    && Math.abs(position.x - targetPos.x) <= reachX
                    && Math.abs(position.y - targetPos.y) <= reachY;
            if (mapId == LudiStage3Plan.MAP_ID && !withinActualAttackReach) {
                if (!pause()) {
                    return MoveResult.CANCELLED;
                }
                continue;
            }
            boolean crossLedgeNow = mapId == LudiStage1Plan.MAP_ID && position != null && targetPos != null
                    && !LudiStage1Plan.withinSameAttackBand(position, targetPos);
            if (!crossLedgeNow) {
                BotAttackDriver.botAttackCommandMode(bot);
            }
            if (!pause()) {
                return MoveResult.CANCELLED;
            }
            if (mapId == LudiStage3Plan.MAP_ID && !target.isAlive()) {
                dropGraceUntilMs = Math.max(dropGraceUntilMs,
                        System.currentTimeMillis() + stageMonsterPassDropGraceMs(mapId));
            }
            Point curPos = bot.getPosition();
            int curPasses = bot.getItemQuantity(PASS_ITEM_ID, false);
            int curKills = countAliveTargets(map, monsterIds);
            if (curKills < lastKills) {
                dropGraceUntilMs = Math.max(dropGraceUntilMs,
                        System.currentTimeMillis() + stageMonsterPassDropGraceMs(mapId));
            }
            boolean progressed = (curPos != null && lastPos != null && curPos.distanceSq(lastPos) > 1.0)
                    || curPasses != lastPasses;
            if (progressed) {
                stuckRounds = 0;
                lastPos = curPos;
                lastPasses = curPasses;
                lastKills = curKills;
            } else {
                stuckRounds++;
                if (stuckRounds >= stuckLimit) {
                    if (mapId == LudiStage3Plan.MAP_ID) {
                        log.info("[wanju3] farm-attack-no-progress botId={} botPos={} targetId={} targetPos={} "
                                        + "passes={} baseline={} required={} rounds={}",
                                bot.getId(), curPos, target.getObjectId(), target.getPosition(), curPasses,
                                baseline, requiredPasses, stuckRounds);
                    }
                    log.info("[ludi-task] farm-attack-no-progress botId={} mapId={} botPos={} targetId={} targetPos={} "
                                    + "passes={} baseline={} required={} rounds={}",
                            bot.getId(), mapId, curPos, target.getObjectId(), target.getPosition(), curPasses,
                            baseline, requiredPasses, stuckRounds);
                    GCMovement.stop(bot);
                    return MoveResult.STUCK;
                }
            }
        }
        return MoveResult.CANCELLED;
    }

    private static int countAliveTargets(MapleMap map, List<Integer> monsterIds) {
        return (int) map.getAllMonsters().stream()
                .filter(monster -> monsterIds.contains(monster.getId()) && monster.isAlive())
                .count();
    }

    public static Point stableLandingAboveDeadFloor(MapleMap map, int x, int deadFloorY) {
        if (map == null || deadFloorY <= 0) {
            return null;
        }
        for (int probeY = deadFloorY - 20; probeY > deadFloorY - 2000; probeY -= 40) {
            Point ground = map.getGroundBelow(new Point(x, probeY));
            if (ground != null && ground.y < deadFloorY) {
                return ground;
            }
        }
        return null;
    }

    public static int stuckRoundLimit() {
        return configInt("BOT_LUDI_STUCK_ROUNDS", 40);
    }

    public static int returnTriesLimit() {
        return configInt("BOT_LUDI_RETURN_TRIES", 5);
    }

    private static int configInt(String key, int defaultVal) {
        try {
            int v = org.gms.config.GameConfig.getServerInt(key);
            return v > 0 ? v : defaultVal;
        } catch (Exception e) {
            return defaultVal;
        }
    }

    public static boolean teleportAllowed() {
        try {
            return org.gms.config.GameConfig.getServerInt("BOT_LUDI_ALLOW_TELEPORT") != 0;
        } catch (Exception e) {
            return false;
        }
    }

    static long boxBasicAttackDurationMs() {
        try {
            int v = org.gms.config.GameConfig.getServerInt("BOT_LUDI_BOX_ATTACK_MS");
            return v > 0 ? v : 5_000L;
        } catch (Exception e) {
            return 5_000L;
        }
    }

    static long stageBoxSpawnGraceMs(int mapId) {
        boolean stage5Room = mapId >= LudiStage5Plan.ROOMS.get(0).mapId()
                && mapId <= LudiStage5Plan.ROOMS.get(LudiStage5Plan.ROOMS.size() - 1).mapId();
        return mapId == LudiStage2Plan.MAP_ID || mapId == LudiStage2Plan.HIDDEN_MAP_ID
                || mapId == LudiStage3Plan.MAP_ID || stage5Room
                ? STAGE_BOX_SPAWN_GRACE_MS : 0L;
    }

    static long stageMonsterPassDropGraceMs(int mapId) {
        return mapId == LudiStage3Plan.MAP_ID
                ? STAGE3_MONSTER_PASS_DROP_GRACE_MS : DEFAULT_MONSTER_PASS_DROP_GRACE_MS;
    }

    public static boolean naturalReturnTo(Character worker, MapleMap expectedMap, Point landing, long timeoutMs) {
        if (worker == null || expectedMap == null || landing == null) {
            return false;
        }
        GCMovement.stop(worker);
        long deadline = System.currentTimeMillis() + timeoutMs;
        Point lastPos = worker.getPosition();
        long noProgressSince = System.currentTimeMillis();
        while (worker.getMap() == expectedMap && worker.isAlive() && System.currentTimeMillis() < deadline) {
            if (GCMovement.isMovementFrozen(worker)) {
                if (!pause()) {
                    return false;
                }
                continue;
            }
            Point cur = worker.getPosition();
            if (cur == null) {
                return false;
            }
            if (Math.abs(cur.x - landing.x) <= NEAR_X && Math.abs(cur.y - landing.y) <= NEAR_Y) {
                GCMovement.stop(worker);
                return true;
            }
            if (lastPos == null || cur.distanceSq(lastPos) <= 1.0) {
                if (System.currentTimeMillis() - noProgressSince >= NO_PROGRESS_MS) {
                    GCMovement.stop(worker);
                    return false;
                }
            } else {
                lastPos = cur;
                noProgressSince = System.currentTimeMillis();
            }
            if (wasTaskMoveAbandoned(worker, expectedMap, landing)) {
                GCMovement.stop(worker);
                return false;
            }
            GCMovement.move(worker, landing.x, landing.y);
            if (!pause()) {
                return false;
            }
        }
        GCMovement.stop(worker);
        return worker.getMap() == expectedMap;
    }

    private static boolean clearMonsters(Character bot, MapleMap map, List<Integer> monsterIds,
                                         long deadline, BotTaskMode.Lease lease,
                                         java.util.Set<Integer> unreachableMonsterIds) {
        while (active(bot, map, deadline, lease)) {
            List<Monster> liveTargets = map.getAllMonsters().stream()
                    .filter(monster -> monsterIds.contains(monster.getId()) && monster.isAlive()).toList();
            if (liveTargets.isEmpty()) {
                return true;
            }
            List<Monster> targets = liveTargets.stream()
                    .filter(monster -> unreachableMonsterIds == null
                            || !unreachableMonsterIds.contains(monster.getObjectId()))
                    .toList();
            if (targets.isEmpty()) {
                return false;
            }
            Monster target = nearestMonsterForStage(bot, targets, map.getId());
            if (target == null || target.getPosition() == null) {
                return false;
            }
            Point position = bot.getPosition();
            Point targetPos = target.getPosition();
            int reachX = Math.max(120, BotAttackDriver.attackReachX(bot));
            int reachY = Math.max(80, BotAttackDriver.attackReachY(bot));
            boolean inReach = position != null
                    && Math.abs(position.x - targetPos.x) <= reachX
                    && Math.abs(position.y - targetPos.y) <= reachY;
            if (!inReach) {
                MoveResult moveResult = moveToStableSurfaceResult(null, bot, map, targetPos, deadline, lease);
                if (moveResult == MoveResult.UNREACHABLE && unreachableMonsterIds != null) {
                    unreachableMonsterIds.add(target.getObjectId());
                    log.info("[ludi-task] target-unreachable-skipped botId={} mapId={} targetId={} "
                                    + "targetPos={} unreachableTotal={}",
                            bot.getId(), map.getId(), target.getObjectId(), targetPos, unreachableMonsterIds.size());
                    continue;
                }
                if (moveResult != MoveResult.ARRIVED) {
                    return false;
                }
            }
            BotAttackDriver.botAttackCommandMode(bot);
            if (!pause()) {
                return false;
            }
        }
        return false;
    }

    public static boolean handoffNewPasses(Character leader, List<Character> bots,
                                           Map<Integer, Integer> baselines) {
        for (Character bot : bots) {
            int baseline = baselines.getOrDefault(bot.getId(), bot.getItemQuantity(PASS_ITEM_ID, false));
            int quantity = Math.max(0, bot.getItemQuantity(PASS_ITEM_ID, false) - baseline);
            if (quantity == 0) {
                continue;
            }
            Inventory source = bot.getInventory(InventoryType.ETC);
            Inventory destination = leader.getInventory(InventoryType.ETC);
            if (source == null || destination == null || !InventoryManipulator.checkSpace(
                    leader.getClient(), PASS_ITEM_ID, quantity, "")) {
                return false;
            }
            destination.lockInventory();
            source.lockInventory();
            try {
                int sourceBefore = bot.getItemQuantity(PASS_ITEM_ID, false);
                try {
                    InventoryManipulator.removeById(bot.getClient(), InventoryType.ETC, PASS_ITEM_ID,
                            quantity, false, false);
                } catch (RuntimeException ignored) {
                }
                int removed = sourceBefore - bot.getItemQuantity(PASS_ITEM_ID, false);
                if (removed != quantity) {
                    if (removed > 0) {
                        InventoryManipulator.addById(bot.getClient(), PASS_ITEM_ID, (short) removed);
                    }
                    return false;
                }
                int leaderBefore = leader.getItemQuantity(PASS_ITEM_ID, false);
                try {
                    InventoryManipulator.addById(leader.getClient(), PASS_ITEM_ID, (short) removed);
                } catch (RuntimeException ignored) {
                }
                int credited = Math.max(0, leader.getItemQuantity(PASS_ITEM_ID, false) - leaderBefore);
                if (credited != removed) {
                    InventoryManipulator.addById(bot.getClient(), PASS_ITEM_ID, (short) (removed - credited));
                    return false;
                }
            } finally {
                source.unlockInventory();
                destination.unlockInventory();
            }
        }
        return true;
    }

    public static boolean handoffNewPassesAtLeader(Character leader, List<Character> bots,
                                                   Map<Integer, Integer> baselines, MapleMap stageMap,
                                                   long deadline, BotTaskMode.Lease lease) {
        HandoffOutcome outcome = handoffNewPassesAtLeaderResult(leader, bots, baselines, stageMap, deadline, lease);
        return outcome == HandoffOutcome.HANDED_OFF;
    }

    public static HandoffOutcome handoffNewPassesAtLeaderResult(Character leader, List<Character> bots,
                                                                Map<Integer, Integer> baselines, MapleMap stageMap,
                                                                long deadline, BotTaskMode.Lease lease) {
        return handoffNewPassesAtLeaderResult(leader, bots, baselines, stageMap, deadline, lease,
                FinalAnnounceMode.LEGACY_THRESHOLD);
    }

    public static HandoffOutcome handoffNewPassesAtLeaderResult(Character leader, List<Character> bots,
                                                                Map<Integer, Integer> baselines, MapleMap stageMap,
                                                                long deadline, BotTaskMode.Lease lease,
                                                                FinalAnnounceMode announceMode) {
        return handoffNewPassesAtLeaderResult(leader, bots, baselines, stageMap, deadline, lease, announceMode,
                PASS_ITEM_ID);
    }

    public static HandoffOutcome handoffNewPassesAtLeaderResult(Character leader, List<Character> bots,
                                                                Map<Integer, Integer> baselines, MapleMap stageMap,
                                                                long deadline, BotTaskMode.Lease lease,
                                                                FinalAnnounceMode announceMode, int itemId) {
        return handoffNewPassesAtLeaderDetailed(leader, bots, baselines, stageMap, deadline, lease,
                announceMode, itemId).aggregate();
    }

    public static HandoffBatchResult handoffNewPassesAtLeaderDetailed(Character leader, List<Character> bots,
                                                                      Map<Integer, Integer> baselines,
                                                                      MapleMap stageMap, long deadline,
                                                                      BotTaskMode.Lease lease) {
        return handoffNewPassesAtLeaderDetailed(leader, bots, baselines, stageMap, deadline, lease,
                FinalAnnounceMode.LEGACY_THRESHOLD);
    }

    public static HandoffBatchResult handoffNewPassesAtLeaderDetailed(Character leader, List<Character> bots,
                                                                      Map<Integer, Integer> baselines,
                                                                      MapleMap stageMap, long deadline,
                                                                      BotTaskMode.Lease lease,
                                                                      FinalAnnounceMode announceMode) {
        return handoffNewPassesAtLeaderDetailed(leader, bots, baselines, stageMap, deadline, lease,
                announceMode, PASS_ITEM_ID);
    }

    public static HandoffBatchResult handoffNewPassesAtLeaderDetailed(Character leader, List<Character> bots,
                                                                      Map<Integer, Integer> baselines,
                                                                      MapleMap stageMap, long deadline,
                                                                      BotTaskMode.Lease lease,
                                                                      FinalAnnounceMode announceMode,
                                                                      int itemId) {
        return handoffNewPassesAtLeaderDetailed(leader, bots, baselines, stageMap, deadline, lease,
                announceMode, itemId, HandoffApproachMode.ROPE_ASSISTED);
    }

    public static HandoffBatchResult handoffNewPassesAtLeaderDetailed(Character leader, List<Character> bots,
                                                                      Map<Integer, Integer> baselines,
                                                                      MapleMap stageMap, long deadline,
                                                                      BotTaskMode.Lease lease,
                                                                      FinalAnnounceMode announceMode,
                                                                      int itemId,
                                                                      HandoffApproachMode approachMode) {
        Map<Integer, Integer> outstanding = new LinkedHashMap<>();
        Map<Integer, HandoffBotOutcome> outcomes = new LinkedHashMap<>();
        Map<Integer, Integer> attempts = new LinkedHashMap<>();
        if (bots != null) {
            for (Character bot : bots) {
                if (bot == null) {
                    continue;
                }
                int baseline = baselines == null
                        ? bot.getItemQuantity(itemId, false)
                        : baselines.getOrDefault(bot.getId(), bot.getItemQuantity(itemId, false));
                int quantity = Math.max(0, bot.getItemQuantity(itemId, false) - baseline);
                outstanding.put(bot.getId(), quantity);
                outcomes.put(bot.getId(), HandoffBotOutcome.NO_PENDING);
                attempts.put(bot.getId(), 0);
            }
        }

        if (bots == null || leader == null || stageMap == null || lease == null || !lease.isActive()) {
            for (Map.Entry<Integer, Integer> entry : outstanding.entrySet()) {
                if (entry.getValue() > 0) {
                    outcomes.put(entry.getKey(), HandoffBotOutcome.INVALID);
                }
            }
            return logHandoffBatch(new HandoffBatchResult(HandoffOutcome.FAILED, outstanding, outcomes, attempts),
                    leader, stageMap);
        }
        if (leader.getMap() != stageMap) {
            for (Map.Entry<Integer, Integer> entry : outstanding.entrySet()) {
                if (entry.getValue() > 0) {
                    outcomes.put(entry.getKey(), HandoffBotOutcome.LEADER_OFF_STAGE);
                }
            }
            return logHandoffBatch(new HandoffBatchResult(HandoffOutcome.LEADER_OFF_STAGE, outstanding, outcomes,
                    attempts), leader, stageMap);
        }
        List<Character> pending = new ArrayList<>();
        for (Character bot : bots) {
            if (bot == null) {
                continue;
            }
            int quantity = outstanding.getOrDefault(bot.getId(), 0);
            if (quantity > 0) {
                pending.add(bot);
            }
        }

        Map<Integer, Boolean> prepared = prepareHandoffsInParallel(leader, pending, stageMap, deadline, lease,
                approachMode);
        boolean leaderOffStage = false;
        for (Character bot : pending) {
            int botId = bot.getId();
            int baseline = baselines == null
                    ? bot.getItemQuantity(itemId, false)
                    : baselines.getOrDefault(botId, bot.getItemQuantity(itemId, false));
            if (!prepared.getOrDefault(botId, false)) {
                outcomes.put(botId, HandoffBotOutcome.PREPARE_FAILED);
                outstanding.put(botId, Math.max(0, bot.getItemQuantity(itemId, false) - baseline));
                continue;
            }
            if (leader.getMap() != stageMap) {
                leaderOffStage = true;
                outcomes.put(botId, HandoffBotOutcome.LEADER_OFF_STAGE);
                outstanding.put(botId, Math.max(0, bot.getItemQuantity(itemId, false) - baseline));
                continue;
            }
            int quantity = Math.max(0, bot.getItemQuantity(itemId, false) - baseline);
            if (quantity <= 0) {
                outcomes.put(botId, HandoffBotOutcome.HANDED_OFF);
                outstanding.put(botId, 0);
                continue;
            }
            AtomicInteger handoffAttempts = new AtomicInteger();
            boolean handedOff = handoffOnceWithRetry(leader, bot, itemId, quantity, stageMap, deadline, lease,
                    handoffAttempts, announceMode);
            attempts.put(botId, handoffAttempts.get());
            int remaining = Math.max(0, bot.getItemQuantity(itemId, false) - baseline);
            outstanding.put(botId, remaining);
            if (handedOff && remaining == 0) {
                outcomes.put(botId, HandoffBotOutcome.HANDED_OFF);
            } else if (leader.getMap() != stageMap) {
                leaderOffStage = true;
                outcomes.put(botId, HandoffBotOutcome.LEADER_OFF_STAGE);
            } else {
                outcomes.put(botId, HandoffBotOutcome.COMMIT_FAILED);
            }
        }

        boolean hasOutstanding = outstanding.values().stream().anyMatch(quantity -> quantity > 0);
        boolean hasFailure = outcomes.entrySet().stream().anyMatch(entry -> {
            HandoffBotOutcome outcome = entry.getValue();
            return outstanding.getOrDefault(entry.getKey(), 0) > 0
                    && (outcome == HandoffBotOutcome.INVALID
                    || outcome == HandoffBotOutcome.PREPARE_FAILED
                    || outcome == HandoffBotOutcome.COMMIT_FAILED);
        });
        HandoffOutcome aggregate = !hasOutstanding && !hasFailure
                ? HandoffOutcome.HANDED_OFF
                : (leaderOffStage || leader.getMap() != stageMap)
                ? HandoffOutcome.LEADER_OFF_STAGE
                : HandoffOutcome.FAILED;
        return logHandoffBatch(new HandoffBatchResult(aggregate, outstanding, outcomes, attempts), leader, stageMap);
    }

    private static HandoffBatchResult logHandoffBatch(HandoffBatchResult result, Character leader, MapleMap stageMap) {
        int leaderId = leader == null ? -1 : leader.getId();
        String key = leaderId + ":" + (stageMap == null ? -1 : stageMap.getId());
        long now = System.currentTimeMillis();
        Long previous = HANDOFF_DIAGNOSTIC_AT.put(key, now);
        if (result.aggregate() != HandoffOutcome.LEADER_OFF_STAGE
                || previous == null || now - previous >= 2_000L) {
            log.info("[ludi-handoff] batch aggregate={} leader={} leaderMap={} stageMap={} outstanding={} outcomes={} attempts={}",
                    result.aggregate(), leaderId,
                    leader == null || leader.getMap() == null ? -1 : leader.getMap().getId(),
                    stageMap == null ? -1 : stageMap.getId(), result.outstandingByBot(),
                    result.outcomeByBot(), result.attemptsByBot());
        }
        return result;
    }

    private static Map<Integer, Boolean> prepareHandoffsInParallel(Character leader, List<Character> bots,
                                                                   MapleMap stageMap, long deadline,
                                                                   BotTaskMode.Lease lease,
                                                                   HandoffApproachMode approachMode) {
        Map<Integer, Boolean> prepared = new LinkedHashMap<>();
        List<Future<Boolean>> preparations = new ArrayList<>();
        for (Character bot : bots) {
            preparations.add(ExecutorServiceManager.getVirtualThreadExecutorService().submit(
                    () -> approachLeaderByMode(bot, leader, stageMap, deadline, lease, approachMode)));
        }
        for (int index = 0; index < preparations.size(); index++) {
            Character bot = bots.get(index);
            Future<Boolean> preparation = preparations.get(index);
            boolean ready = false;
            try {
                long remaining = deadline - System.currentTimeMillis();
                ready = remaining > 0 && preparation.get(remaining, TimeUnit.MILLISECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                log.warn("[ludi-handoff] parallel approach interrupted bot={}", bot.getId());
            } catch (ExecutionException e) {
                log.warn("[ludi-handoff] parallel approach failed bot={}", bot.getId(), e.getCause());
            } catch (TimeoutException e) {
                log.warn("[ludi-handoff] parallel approach timed out bot={} deadline={}", bot.getId(), deadline);
            }
            prepared.put(bot.getId(), ready);
        }
        for (Character bot : bots) {
            if (Boolean.TRUE.equals(prepared.get(bot.getId()))) {
                continue;
            }
            if (System.currentTimeMillis() >= deadline || (lease != null && !lease.isActive())) {
                break;
            }
            boolean ready = approachLeaderByMode(bot, leader, stageMap, deadline, lease, approachMode);
            prepared.put(bot.getId(), ready);
            if (BotLogThrottle.due("prepare-retry-" + bot.getId())) {
                log.info("[ludi-handoff] prepare-retry bot={} ready={} pos={}",
                        bot.getId(), ready, bot.getPosition());
            }
        }
        return prepared;
    }

    public static final long LEADER_RETURN_WAIT_MS = 8_000L;

    public static HandoffOutcome handoffWaitForLeaderOnStage(Character leader, List<Character> bots,
                                                             Map<Integer, Integer> baselines, MapleMap stageMap,
                                                             long deadline, BotTaskMode.Lease lease) {
        return handoffWaitForLeaderOnStageDetailed(leader, bots, baselines, stageMap, deadline, lease).aggregate();
    }

    public static HandoffBatchResult handoffWaitForLeaderOnStageDetailed(Character leader, List<Character> bots,
                                                                         Map<Integer, Integer> baselines,
                                                                         MapleMap stageMap, long deadline,
                                                                         BotTaskMode.Lease lease) {
        return handoffWaitForLeaderOnStageDetailed(leader, bots, baselines, stageMap, deadline, lease,
                FinalAnnounceMode.LEGACY_THRESHOLD);
    }

    public static HandoffBatchResult handoffWaitForLeaderOnStageDetailed(Character leader, List<Character> bots,
                                                                         Map<Integer, Integer> baselines,
                                                                         MapleMap stageMap, long deadline,
                                                                         BotTaskMode.Lease lease,
                                                                         FinalAnnounceMode announceMode) {
        return handoffWaitForLeaderOnStageDetailed(leader, bots, baselines, stageMap, deadline, lease,
                announceMode, PASS_ITEM_ID);
    }

    public static HandoffBatchResult handoffWaitForLeaderOnStageDetailed(Character leader, List<Character> bots,
                                                                         Map<Integer, Integer> baselines,
                                                                         MapleMap stageMap, long deadline,
                                                                         BotTaskMode.Lease lease,
                                                                         FinalAnnounceMode announceMode,
                                                                         int itemId) {
        if (leader == null || stageMap == null || lease == null || !lease.isActive()) {
            return handoffNewPassesAtLeaderDetailed(leader, bots, baselines, stageMap, deadline, lease,
                    announceMode, itemId);
        }
        long waitUntil = Math.min(deadline, System.currentTimeMillis() + LEADER_RETURN_WAIT_MS);
        boolean guidedToSpawn = false;
        int failedBatchRetries = 0;
        while (true) {
            HandoffBatchResult batch = handoffNewPassesAtLeaderDetailed(leader, bots, baselines, stageMap,
                    deadline, lease, announceMode, itemId);
            if (batch.aggregate() == HandoffOutcome.HANDED_OFF) {
                return batch;
            }
            if (batch.aggregate() == HandoffOutcome.FAILED) {
                if (++failedBatchRetries > HANDOFF_RETRY_MAX || System.currentTimeMillis() >= waitUntil) {
                    return batch;
                }
                if (!pause(POLL_MS)) {
                    return batch;
                }
                continue;
            }
            if (leaderAdvancedBeyondStage(leader, stageMap.getId())) {
                log.info("[ludi-handoff] leader-advanced-beyond-stage leaderMap={} stageMap={} → 结束等待，交由跨关补齐",
                        leader.getMapId(), stageMap.getId());
                return batch;
            }
            if (!guidedToSpawn) {
                guideWorkersToStageSpawn(bots, baselines, stageMap, lease, itemId);
                guidedToSpawn = true;
            }
            if (!lease.isActive() || System.currentTimeMillis() >= waitUntil) {
                return batch;
            }
            if (!pause(Math.min(POLL_MS, waitUntil - System.currentTimeMillis()))) {
                return batch;
            }
        }
    }

    public static Point stageSpawnPoint(MapleMap stageMap) {
        if (stageMap == null) {
            return null;
        }
        Portal spawn = stageMap.getPortal("sp");
        if (spawn == null) {
            spawn = stageMap.getPortal(0);
        }
        return spawn == null ? null : spawn.getPosition();
    }

    public static void guideWorkersToStageSpawn(List<Character> bots, Map<Integer, Integer> baselines,
                                                MapleMap stageMap, BotTaskMode.Lease lease) {
        guideWorkersToStageSpawn(bots, baselines, stageMap, lease, PASS_ITEM_ID);
    }

    public static void guideWorkersToStageSpawn(List<Character> bots, Map<Integer, Integer> baselines,
                                                MapleMap stageMap, BotTaskMode.Lease lease, int itemId) {
        if (bots == null || stageMap == null || lease == null || !lease.isActive()) {
            return;
        }
        Point spawn = stageSpawnPoint(stageMap);
        if (spawn == null) {
            return;
        }
        for (Character bot : bots) {
            if (bot == null || !bot.isLoggedInWorld() || bot.getMap() != stageMap || !lease.isActive()) {
                continue;
            }
            int baseline = baselines.getOrDefault(bot.getId(), bot.getItemQuantity(itemId, false));
            if (bot.getItemQuantity(itemId, false) - baseline <= 0) {
                continue;
            }
            Point pos = bot.getPosition();
            if (pos == null) {
                continue;
            }
            if (Math.abs(pos.x - spawn.x) <= NEAR_X && Math.abs(pos.y - spawn.y) <= NEAR_Y) {
                GCMovement.stop(bot);
                log.info("[ludi-handoff] worker-at-spawn bot={} spawn=({},{}) waiting-leader-return",
                        bot.getId(), spawn.x, spawn.y);
                continue;
            }
            GCMovement.move(bot, spawn.x, spawn.y);
            log.info("[ludi-handoff] worker-guided-to-spawn bot={} pos=({},{}) spawn=({},{}) waiting-leader-return",
                    bot.getId(), pos.x, pos.y, spawn.x, spawn.y);
        }
    }

    public static boolean handoffRequiredItemAtLeader(Character leader, List<Character> bots, int itemId,
                                                      int requiredCount, MapleMap stageMap, long deadline,
                                                      BotTaskMode.Lease lease) {
        if (leader == null || stageMap == null || leader.getMap() != stageMap || !lease.isActive()) {
            return false;
        }
        int missing = Math.max(0, requiredCount - leader.getItemQuantity(itemId, false));
        boolean allCommitted = true;
        for (Character bot : bots) {
            if (missing == 0) {
                return true;
            }
            int quantity = Math.min(missing, bot.getItemQuantity(itemId, false));
            if (quantity == 0) {
                continue;
            }
            if (!handoffOnceWithRetry(leader, bot, itemId, quantity, stageMap, deadline, lease)) {
                allCommitted = false;
                continue;
            }
            missing = Math.max(0, requiredCount - leader.getItemQuantity(itemId, false));
        }
        return allCommitted && missing == 0;
    }

    public static boolean handoffAllItemAtLeader(Character leader, List<Character> bots, int itemId,
                                                 MapleMap stageMap, long deadline, BotTaskMode.Lease lease) {
        if (leader == null || stageMap == null || leader.getMap() != stageMap || !lease.isActive()) {
            return false;
        }
        boolean allCommitted = true;
        for (Character bot : bots) {
            int quantity = bot == null ? 0 : bot.getItemQuantity(itemId, false);
            if (quantity <= 0) {
                continue;
            }
            if (!handoffOnceWithRetry(leader, bot, itemId, quantity, stageMap, deadline, lease)
                    || bot.getItemQuantity(itemId, false) > 0) {
                allCommitted = false;
            }
        }
        return allCommitted;
    }

    public static boolean finishPassStage(EventInstanceManager eim, Character leader, int stage,
                                          int mapId, int requiredPasses) {
        Inventory etc = leader.getInventory(InventoryType.ETC);
        if (etc == null || leader.getItemQuantity(PASS_ITEM_ID, false) < requiredPasses) {
            return false;
        }
        etc.lockInventory();
        try {
            int before = leader.getItemQuantity(PASS_ITEM_ID, false);
            try {
                InventoryManipulator.removeById(leader.getClient(), InventoryType.ETC, PASS_ITEM_ID,
                        requiredPasses, false, false);
            } catch (RuntimeException ignored) {
            }
            int removed = before - leader.getItemQuantity(PASS_ITEM_ID, false);
            if (removed != requiredPasses) {
                if (removed > 0) {
                    InventoryManipulator.addById(leader.getClient(), PASS_ITEM_ID, (short) removed);
                }
                return false;
            }
            eim.setProperty("statusStg" + stage, "1");
            eim.setProperty(stage + "stageclear", "true");
            eim.showClearEffect(true);
            eim.linkToNextStage(stage, "lpq", mapId);
            return true;
        } finally {
            etc.unlockInventory();
        }
    }

    public static boolean active(Character bot, MapleMap expectedMap, long deadline, BotTaskMode.Lease lease) {
        return (lease == null || lease.isActive()) && bot != null && bot.isAlive() && bot.isLoggedInWorld()
                && System.currentTimeMillis() <= deadline && (expectedMap == null || bot.getMap() == expectedMap);
    }

    private static boolean activeExceptAlive(Character bot, MapleMap expectedMap, long deadline, BotTaskMode.Lease lease) {
        return lease.isActive() && bot != null && bot.isLoggedInWorld()
                && System.currentTimeMillis() <= deadline && (expectedMap == null || bot.getMap() == expectedMap);
    }

    private static boolean awaitBotRevival(Character bot, MapleMap map, long deadline, BotTaskMode.Lease lease) {
        long waitUntil = Math.min(deadline, System.currentTimeMillis() + BOT_DEATH_WAIT_MS);
        while (System.currentTimeMillis() < waitUntil) {
            if (!lease.isActive() || bot == null || !bot.isLoggedInWorld() || bot.getMap() != map) {
                return false;
            }
            if (bot.isAlive()) {
                return true;
            }
            if (!pause()) {
                return false;
            }
        }
        return false;
    }

    public static boolean active(EventInstanceManager eim, Character bot, MapleMap expectedMap,
                                 long deadline, BotTaskMode.Lease lease) {
        return inEvent(eim, bot) && !Thread.currentThread().isInterrupted()
                && active(bot, expectedMap, deadline, lease);
    }

    private static List<MapItem> passDrops(MapleMap map) {
        return map.getItems().stream().filter(MapItem.class::isInstance).map(MapItem.class::cast)
                .filter(item -> !item.isPickedUp() && item.getItemId() == PASS_ITEM_ID).toList();
    }

    private static MapItem priorityPassDrop(Character bot, MapleMap map) {
        if (bot == null || map == null || !isLudi101TaskMap(map.getId())) {
            return null;
        }
        PassPickupPriority priority = PASS_PICKUP_PRIORITIES.get(bot.getId());
        if (priority == null && !hiddenStagePickupExempt(map)) {
            return null;
        }
        return nearestPickupReady(bot, passDrops(map).stream()
                .filter(drop -> priority == null || priority.eligible(bot, drop)).toList());
    }

    private static boolean pickupPriorityPass(Character bot, MapleMap map, MapItem drop) {
        PassPickupPriority priority = bot == null ? null : PASS_PICKUP_PRIORITIES.get(bot.getId());
        if (bot == null || map == null || drop == null) {
            return false;
        }
        if (priority == null || hiddenStagePickupExempt(map)) {
            int before = bot.getItemQuantity(PASS_ITEM_ID, false);
            bot.pickupItem(drop);
            return bot.getItemQuantity(PASS_ITEM_ID, false) > before;
        }
        synchronized (drop) {
            boolean present = !drop.isPickedUp() && map.getMapObject(drop.getObjectId()) == drop;
            if (!present) {
                priority.yield(drop, bot, map, "PICKED_BY_OTHER");
                return true;
            }
            if (!priority.reserve()) {
                priority.yield(drop, bot, map, "PICKED_BY_OTHER");
                return true;
            }
            int before = bot.getItemQuantity(PASS_ITEM_ID, false);
            bot.pickupItem(drop);
            int gained = Math.max(0, bot.getItemQuantity(PASS_ITEM_ID, false) - before);
            if (gained > 0) {
                priority.recordPickup(drop, bot, map, gained);
                return true;
            }
            priority.releaseReservation();
            boolean stillPresent = !drop.isPickedUp() && map.getMapObject(drop.getObjectId()) == drop;
            if (stillPresent && priority.retry(drop) == 1) {
                log.info("[wanju-pickup] outcome=RETRY itemId={} mapId={} worker={} retry=1 collected={}/{}",
                        drop.getItemId(), map.getId(), bot.getId(), priority.collected(), priority.requiredPasses);
                return false;
            }
            priority.yield(drop, bot, map, stillPresent ? "INELIGIBLE" : "PICKED_BY_OTHER");
            return true;
        }
    }

    private static boolean isLudi101TaskMap(int mapId) {
        return mapId >= 922010100 && mapId <= 922010899;
    }

    private static boolean hiddenStagePickupExempt(MapleMap map) {
        return map != null && map.getId() == LudiStage2Plan.HIDDEN_MAP_ID;
    }

    private static boolean pickupQuotaReached(Character bot) {
        PassPickupPriority priority = bot == null ? null : PASS_PICKUP_PRIORITIES.get(bot.getId());
        return priority != null && priority.quotaUnavailable();
    }

    private static boolean near(Point current, Point target) {
        return target != null && Math.abs(current.x - target.x) <= NEAR_X
                && Math.abs(current.y - target.y) <= NEAR_Y;
    }

    private static boolean preciseSurfaceReached(Point current, Point target) {
        return current != null && target != null
                && Math.abs(current.x - target.x) <= PRECISE_X
                && Math.abs(current.y - target.y) <= PRECISE_Y;
    }

    private static final class PassPickupPriority {
        private final Map<Integer, Integer> baselines;
        private final int requiredPasses;
        private final AtomicInteger collected = new AtomicInteger();
        private final AtomicInteger reservations = new AtomicInteger();
        private final ConcurrentHashMap<Integer, AtomicInteger> retries = new ConcurrentHashMap<>();
        private final java.util.Set<Integer> yieldedDrops = ConcurrentHashMap.newKeySet();
        private final ConcurrentHashMap<Integer, StickyMonster> stickyMonsters = new ConcurrentHashMap<>();

        private PassPickupPriority(Map<Integer, Integer> baselines, int requiredPasses) {
            this.baselines = Map.copyOf(baselines);
            this.requiredPasses = requiredPasses;
        }

        private boolean quotaReached() {
            return collected.get() >= requiredPasses;
        }

        private boolean quotaUnavailable() {
            return collected.get() + reservations.get() >= requiredPasses;
        }

        private boolean reserve() {
            while (true) {
                int currentReservations = reservations.get();
                if (reservations.compareAndSet(currentReservations, currentReservations + 1)) {
                    return true;
                }
            }
        }

        private void releaseReservation() {
            reservations.decrementAndGet();
        }

        private boolean eligible(Character bot, MapItem drop) {
            return drop != null && !yieldedDrops.contains(drop.getObjectId())
                    && (drop.getOwnerId() <= 0 || drop.getOwnerId() == bot.getId());
        }

        private int retry(MapItem drop) {
            return retries.computeIfAbsent(drop.getObjectId(), ignored -> new AtomicInteger()).incrementAndGet();
        }

        private void recordPickup(MapItem drop, Character bot, MapleMap map, int gained) {
            releaseReservation();
            int total = collected.addAndGet(gained);
            log.info("[wanju-pickup] outcome=PICKED_SELF itemId={} mapId={} worker={} baseline={} collected={}/{} quotaReached={}",
                    drop.getItemId(), map.getId(), bot.getId(), baselines.getOrDefault(bot.getId(), 0), total,
                    requiredPasses, total >= requiredPasses);
        }

        private void yield(MapItem drop, Character bot, MapleMap map, String outcome) {
            yieldedDrops.add(drop.getObjectId());
            log.info("[wanju-pickup] outcome={} itemId={} mapId={} worker={} retry={} collected={}/{} quotaReached={}",
                    outcome, drop.getItemId(), map.getId(), bot.getId(),
                    retries.getOrDefault(drop.getObjectId(), new AtomicInteger()).get(), collected(), requiredPasses,
                    quotaReached());
        }

        private int collected() {
            return collected.get();
        }
    }

    static List<MapItem> ownedPassDrops(Character bot, MapleMap map) {
        if (bot == null) {
            return List.of();
        }
        return passDrops(map).stream().filter(item -> item.getOwnerId() == bot.getId()).toList();
    }

    private static MapItem nearestPickupReady(Character bot, List<MapItem> drops) {
        return nearest(bot, drops.stream().filter(LudiStageTaskSupport::isPickupReady).toList());
    }

    static boolean isPickupReady(MapItem drop) {
        return drop != null && !drop.isPickedUp()
                && System.currentTimeMillis() - drop.getDropTime() >= PASS_DROP_READY_MS;
    }

    private static MapItem nearest(Character bot, List<MapItem> drops) {
        if (drops.isEmpty()) {
            return null;
        }
        Point point = bot.getPosition();
        return point == null ? drops.getFirst() : drops.stream().filter(drop -> drop.getPosition() != null)
                .min(Comparator.comparingDouble(drop -> point.distanceSq(drop.getPosition()))).orElse(null);
    }

    private static Monster nearestMonster(Character bot, List<Monster> monsters) {
        Point point = bot.getPosition();
        return point == null ? monsters.getFirst() : monsters.stream().filter(monster -> monster.getPosition() != null)
                .min(Comparator.comparingDouble(monster -> point.distanceSq(monster.getPosition()))).orElse(null);
    }

    private static List<Reactor> reactorsForTopDownStart(Character bot, List<Reactor> reactors) {
        List<Reactor> ordered = reactors.stream().filter(reactor -> reactor != null).toList();
        if (!startsAtTopOfTargets(bot == null ? null : bot.getPosition(),
                ordered.stream().map(Reactor::getPosition).toList())) {
            return ordered;
        }
        return ordered.stream()
                .sorted(Comparator.comparingInt(reactor -> reactor.getPosition().y))
                .toList();
    }

    private static boolean startsAtTopOfTargets(Point start, List<Point> targetPositions) {
        if (start == null) {
            return false;
        }
        return targetPositions.stream()
                .filter(position -> position != null)
                .mapToInt(position -> position.y)
                .min()
                .stream()
                .anyMatch(topY -> start.y <= topY + TOP_START_Y_TOLERANCE);
    }

    static List<Monster> stageThreeSurfaceTargets(Character bot, List<Monster> targets) {
        Point botPos = bot.getPosition();
        if (botPos == null || targets.isEmpty()) {
            return List.of();
        }
        int reachY = Math.max(80, BotAttackDriver.attackReachY(bot)) + LudiStage3Plan.FLOAT_TOLERANCE_Y;
        return targets.stream()
                .filter(monster -> {
                    Point mp = monster.getPosition();
                    if (mp == null) {
                        return false;
                    }
                    return LudiStage3Plan.belowEntrySpawn(mp) || mp.y >= botPos.y - reachY;
                })
                .toList();
    }

    static Point stageThreeFloorProjectedTarget(Point botPos, Point targetPos, Integer floorY, int mapId,
                                                int maxAbovePx) {
        if (mapId == LudiStage3Plan.MAP_ID && botPos != null && targetPos != null && floorY != null
                && botPos.y >= floorY - NEAR_Y && targetPos.y < floorY
                && floorY - targetPos.y <= maxAbovePx) {
            return new Point(targetPos.x, floorY);
        }
        return targetPos;
    }

    public static Monster nearestMonsterForStage(Character bot, List<Monster> monsters, int mapId) {
        if (monsters == null || monsters.isEmpty()) {
            return null;
        }
        Point point = bot.getPosition();
        if (point == null) {
            return rememberStickyTarget(bot, mapId, monsters.getFirst());
        }
        if (mapId == LudiStage3Plan.MAP_ID && STAGE3_COMBAT_ASSIGNMENTS.containsKey(bot.getId())) {
            return stageThreeAssignedMonster(bot, monsters);
        }
        Monster sticky = stickyMonster(bot, monsters, mapId);
        if (sticky != null) {
            return sticky;
        }
        if (mapId == LudiStage3Plan.MAP_ID) {
            int reachY = Math.max(80, BotAttackDriver.attackReachY(bot)) + LudiStage3Plan.FLOAT_TOLERANCE_Y;
            List<Monster> sameLevelMonsters = monsters.stream()
                    .filter(m -> m.getPosition() != null && Math.abs(point.y - m.getPosition().y) <= reachY)
                    .toList();
            if (!sameLevelMonsters.isEmpty()) {
                return rememberStickyTarget(bot, mapId, nearestMonster(bot, sameLevelMonsters));
            }
        }
        if (startsAtTopOfTargets(point, monsters.stream().map(Monster::getPosition).toList())) {
            return rememberStickyTarget(bot, mapId, monsters.stream()
                    .filter(monster -> monster.getPosition() != null)
                    .min(Comparator.<Monster>comparingInt(monster -> monster.getPosition().y)
                            .thenComparingDouble(monster -> point.distanceSq(monster.getPosition())))
                    .orElse(null));
        }
        return rememberStickyTarget(bot, mapId, nearestMonster(bot, monsters));
    }

    private static final int FACE_MONSTER_PX = 260;
    private static final double STICKY_SWITCH_RATIO = 1.5;
    private static final int STICKY_SWITCH_SLACK_PX = 120;

    private static Monster stickyMonster(Character bot, List<Monster> monsters, int mapId) {
        PassPickupPriority priority = PASS_PICKUP_PRIORITIES.get(bot.getId());
        if (priority == null) {
            return null;
        }
        StickyMonster sticky = priority.stickyMonsters.get(bot.getId());
        if (sticky == null || sticky.mapId() != mapId || sticky.objectId() < 0) {
            return null;
        }
        Monster stickyMonster = null;
        for (Monster monster : monsters) {
            if (monster != null && monster.getObjectId() == sticky.objectId()) {
                stickyMonster = monster;
                break;
            }
        }
        if (stickyMonster == null) {
            return null;
        }
        Point botPos = bot.getPosition();
        Point stickyPos = stickyMonster.getPosition();
        Monster nearest = nearestMonster(bot, monsters);
        Point nearestPos = nearest == null ? null : nearest.getPosition();
        if (botPos == null || stickyPos == null || nearestPos == null) {
            return stickyMonster;
        }
        double nearestDist = botPos.distance(nearestPos);
        if (nearestDist <= FACE_MONSTER_PX) {
            return nearest;
        }
        double stickyDist = botPos.distance(stickyPos);
        return stickyDist <= nearestDist * STICKY_SWITCH_RATIO + STICKY_SWITCH_SLACK_PX
                ? stickyMonster : null;
    }

    private static Monster rememberStickyTarget(Character bot, int mapId, Monster chosen) {
        PassPickupPriority priority = PASS_PICKUP_PRIORITIES.get(bot.getId());
        if (chosen != null && priority != null && LudiStageRoute.stageOwningMap(mapId) != null) {
            priority.stickyMonsters.put(bot.getId(), new StickyMonster(mapId, chosen.getObjectId()));
        }
        return chosen;
    }

    private record StickyMonster(int mapId, int objectId) {
    }

    private static Monster stageThreeAssignedMonster(Character bot, List<Monster> monsters) {
        StageThreeCombatAssignment assignment = STAGE3_COMBAT_ASSIGNMENTS.get(bot.getId());
        if (assignment == null) {
            return null;
        }
        List<Monster> positioned = monsters.stream()
                .filter(monster -> monster != null && monster.getPosition() != null)
                .toList();
        if (positioned.isEmpty()) {
            return null;
        }
        Monster sticky = positioned.stream()
                .filter(monster -> monster.getObjectId() == assignment.stickyTargetId)
                .findFirst().orElse(null);
        if (sticky != null) {
            return sticky;
        }
        List<Monster> spawnLineTargets = positioned.stream()
                .filter(monster -> LudiStage3Plan.belowEntrySpawn(monster.getPosition()))
                .toList();
        List<Monster> pool = spawnLineTargets.isEmpty()
                ? positioned.stream()
                .filter(monster -> !LudiStage3Plan.belowEntrySpawn(monster.getPosition()))
                .toList()
                : spawnLineTargets;
        if (pool.isEmpty()) {
            return null;
        }
        boolean allOnCombatFloor = pool.stream().allMatch(monster ->
                LudiStage3Plan.combatStationForY(monster.getPosition().y)
                        == LudiStage3Plan.COMBAT_FLOOR_STATION);
        List<Monster> laneTargets = allOnCombatFloor
                ? pool.stream()
                .filter(monster -> Math.abs(monster.getPosition().x - assignment.laneX)
                        <= LudiStage3Plan.FLOOR_LANE_RADIUS_X)
                .toList()
                : List.of();
        Monster chosen = nearestMonster(bot, laneTargets.isEmpty() ? pool : laneTargets);
        if (chosen != null) {
            assignment.stickyTargetId = chosen.getObjectId();
        }
        return chosen;
    }

    private static MoveResult moveStageThreeFloorPatrol(Character bot, MapleMap map,
                                                        long deadline, BotTaskMode.Lease lease) {
        Integer floorY = LudiFloorClampTable.floorClampY(map.getId());
        if (floorY == null) {
            return MoveResult.ARRIVED;
        }
        StageThreeCombatAssignment assignment = STAGE3_COMBAT_ASSIGNMENTS.get(bot.getId());
        int laneX = assignment == null ? 0 : assignment.laneX;
        int direction = assignment == null ? 1 : assignment.patrolDirection;
        int patrolX = laneX + direction * LudiStage3Plan.FLOOR_PATROL_RADIUS_X;
        Point position = bot.getPosition();
        if (position != null && Math.abs(position.x - patrolX) <= NEAR_X) {
            direction = -direction;
            if (assignment != null) {
                assignment.patrolDirection = direction;
            }
            patrolX = laneX + direction * LudiStage3Plan.FLOOR_PATROL_RADIUS_X;
        }
        return moveToStableSurfaceResult(null, bot, map, new Point(patrolX, floorY), deadline, lease);
    }

    private static void clearStageThreeTarget(Character bot, int monsterObjectId) {
        if (bot == null) {
            return;
        }
        StageThreeCombatAssignment assignment = STAGE3_COMBAT_ASSIGNMENTS.get(bot.getId());
        if (assignment != null && assignment.stickyTargetId == monsterObjectId) {
            assignment.stickyTargetId = -1;
        }
    }

    private static final class StageThreeCombatAssignment {
        private final int laneX;
        private int stickyTargetId = -1;
        private int patrolDirection = 1;

        private StageThreeCombatAssignment(int laneX) {
            this.laneX = laneX;
        }
    }

    private static boolean inEvent(EventInstanceManager eim, Character bot) {
        return eim != null && !eim.isEventDisposed() && bot != null && bot.getEventInstance() == eim;
    }

    private static boolean targets(Portal portal, MapleMap targetMap) {
        return portal != null && targetMap != null && portal.getTargetMapId() == targetMap.getId();
    }

    private static boolean pause() {
        return pause(POLL_MS);
    }

    private static boolean pause(long sleepMs) {
        try {
            Thread.sleep(sleepMs);
            return true;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        }
    }

    public static boolean walkReturnLegThroughPortals(EventInstanceManager eim, Character bot, Character leader,
                                                      MapleMap map, long deadline, BotTaskMode.Lease lease,
                                                      int maxSteps) {
        if (bot == null || leader == null || map == null || bot.getMap() != map
                || leader.getMap() != map || maxSteps <= 0) {
            return false;
        }
        boolean advanced = false;
        int failedAttempts = 0;
        for (int step = 0; step < maxSteps; step++) {
            if (isHandoffClose(bot, leader)) {
                break;
            }
            if (!active(bot, map, deadline, lease) || !leader.isLoggedInWorld()
                    || leader.getMap() != map) {
                break;
            }
            if (!needsPortalReturnLeg(bot, leader, map)) {
                log.info("[ludi-handoff] return-same-region bot={} pos={} leader={} -> 同区域直走，不触发传送点",
                        bot.getId(), bot.getPosition(), leader.getPosition());
                break;
            }
            if (walkReturnStepThroughSameMapPortal(eim, bot, leader, map, deadline, lease)) {
                advanced = true;
            } else {
                failedAttempts++;
                if (failedAttempts >= 2) {
                    break;
                }
            }
            if (!pause(200L)) {
                break;
            }
        }
        return advanced;
    }

    static boolean needsPortalReturnLeg(Character bot, Character leader, MapleMap map) {
        if (bot == null || leader == null || map == null
                || bot.getMap() != map || leader.getMap() != map) {
            return true;
        }
        Point botPos = bot.getPosition();
        Point leaderPos = leader.getPosition();
        if (botPos == null || leaderPos == null) {
            return true;
        }
        int botRegion = GCMovement.regionIdAt(map, botPos.x, botPos.y);
        int leaderRegion = GCMovement.regionIdAt(map, leaderPos.x, leaderPos.y);
        return botRegion < 0 || leaderRegion < 0 || botRegion != leaderRegion;
    }

    static boolean portalStandableAtRuntime(int mapId, Point portalPos) {
        if (portalPos == null) {
            return false;
        }
        Integer minX = LudiFloorClampTable.minX(mapId);
        Integer maxX = LudiFloorClampTable.maxX(mapId);
        Integer floorY = LudiFloorClampTable.floorClampY(mapId);
        if (minX != null && portalPos.x < minX) {
            return false;
        }
        if (maxX != null && portalPos.x > maxX) {
            return false;
        }
        return floorY == null || portalPos.y <= floorY;
    }

    private static boolean walkReturnStepThroughSameMapPortal(EventInstanceManager eim, Character bot,
                                                              Character leader, MapleMap map, long deadline,
                                                              BotTaskMode.Lease lease) {
        if (!active(bot, map, deadline, lease) || bot.getPosition() == null || leader.getPosition() == null) {
            return false;
        }
        Point before = bot.getPosition();
        Portal best = null;
        int bestDistance = levelFavoringDistance(before, leader.getPosition());
        int unstandable = 0;
        for (Portal portal : map.getPortals()) {
            Portal landing = sameMapPortalLanding(map, portal);
            if (landing == null || landing.getPosition() == null) {
                continue;
            }
            if (!portalStandableAtRuntime(map.getId(), portal.getPosition())) {
                unstandable++;
                continue;
            }
            int distance = levelFavoringDistance(landing.getPosition(), leader.getPosition());
            if (distance < bestDistance) {
                best = portal;
                bestDistance = distance;
            }
        }
        if (best == null) {
            if (unstandable > 0) {
                if (BotLogThrottle.due("return-portal-none-standable-" + bot.getId() + "-" + map.getId())) {
                    log.info("[ludi-handoff] return-portal-none-standable bot={} map={} skipped={}"
                                    + "（候选同图门均在 clamp 之外，改走自然回归）",
                            bot.getId(), map.getId(), unstandable);
                }
            }
            return false;
        }
        final Portal picked = best;
        long approachDeadline = Math.min(deadline, System.currentTimeMillis() + HANDOFF_APPROACH_TIMEOUT_MS);
        MoveResult approach = moveToStableSurfaceResult(null, bot, map, picked.getPosition(),
                approachDeadline, lease);
        if (approach != MoveResult.ARRIVED) {
            log.info("[ludi-handoff] return-portal-approach-failed bot={} portal={} pos={} result={}",
                    bot.getId(), picked.getName(), bot.getPosition(), approach);
            return false;
        }
        if (!pause(PORTAL_SETTLE_MS)) {
            return false;
        }
        boolean entered = BotMapChangeLifecycle.changeMapWithinTask(bot, eim, map,
                () -> GCMovement.enterPortal(bot, picked));
        Point after = bot.getPosition();
        boolean moved = entered && after != null && before.distance(after) > HANDOFF_X;
        log.info("[ludi-handoff] return-portal bot={} portal={} from={} to={} moved={}",
                bot.getId(), picked.getName(), before, after, moved);
        return moved;
    }

    private static Portal sameMapPortalLanding(MapleMap map, Portal portal) {
        if (map == null || portal == null || portal.getTarget() == null
                || portal.getTarget().isEmpty() || portal.getTargetMapId() != map.getId()) {
            return null;
        }
        Portal landing = map.getPortal(portal.getTarget());
        return landing != null && landing != portal ? landing : null;
    }

    private static boolean approachLeader(Character bot, Character leader, MapleMap stageMap, long deadline,
                                          BotTaskMode.Lease lease) {
        return approachLeader(bot, leader, stageMap, deadline, lease, NO_PROGRESS_MS);
    }

    private static boolean approachLeaderByMode(Character bot, Character leader, MapleMap stageMap, long deadline,
                                                BotTaskMode.Lease lease, HandoffApproachMode approachMode) {
        return approachMode == HandoffApproachMode.NATURAL_ONLY
                ? approachLeaderNatural(bot, leader, stageMap, deadline, lease)
                : approachLeader(bot, leader, stageMap, deadline, lease);
    }

    static boolean approachLeaderNatural(Character bot, Character leader, MapleMap stageMap, long deadline,
                                         BotTaskMode.Lease lease) {
        if (bot == null || leader == null || stageMap == null) {
            return false;
        }
        long approachDeadline = Math.min(deadline,
                System.currentTimeMillis() + NATURAL_APPROACH_TIMEOUT_MS);
        Point issuedTarget = null;
        long nextIssueAt = 0L;
        long noProgressSince = System.currentTimeMillis();
        double bestDistanceSq = Double.MAX_VALUE;
        Point lastProgressPoint = bot.getPosition();
        boolean recoveryAttempted = false;
        while (active(bot, stageMap, approachDeadline, lease) && leader.isLoggedInWorld()
                && leader.getMap() == stageMap) {
            Point botPoint = bot.getPosition();
            Point leaderPoint = leader.getPosition();
            if (botPoint == null || leaderPoint == null) {
                return false;
            }
            if (isHandoffClose(bot, leader)) {
                GCMovement.stop(bot);
                return true;
            }

            double distanceSq = botPoint.distanceSq(leaderPoint);
            double progressFloor = Math.max(0.0,
                    bestDistanceSq - (double) NATURAL_PROGRESS_PX * NATURAL_PROGRESS_PX);
            boolean moved = lastProgressPoint == null
                    || botPoint.distanceSq(lastProgressPoint)
                    >= (double) NATURAL_PROGRESS_PX * NATURAL_PROGRESS_PX;
            if (distanceSq < progressFloor || moved) {
                bestDistanceSq = distanceSq;
                lastProgressPoint = botPoint;
                noProgressSince = System.currentTimeMillis();
                recoveryAttempted = false;
            }

            long now = System.currentTimeMillis();
            boolean abandoned = issuedTarget != null
                    && wasTaskMoveAbandoned(bot, stageMap, issuedTarget);
            if (abandoned || now - noProgressSince >= NATURAL_NO_PROGRESS_MS) {
                EventInstanceManager eim = bot.getEventInstance();
                if (!recoveryAttempted && eim != null
                        && walkReturnLegThroughPortals(eim, bot, leader, stageMap,
                        approachDeadline, lease, 2)) {
                    log.info("[ludi-handoff] natural-return-portal bot={} from={} leader={} abandoned={}",
                            bot.getId(), botPoint, leaderPoint, abandoned);
                    noProgressSince = System.currentTimeMillis();
                    bestDistanceSq = Double.MAX_VALUE;
                    issuedTarget = null;
                    nextIssueAt = 0L;
                    continue;
                }
                if (!recoveryAttempted) {
                    recoveryAttempted = true;
                    GCMovement.recover(bot, false);
                    if (BotLogThrottle.due("natural-return-selfrescue-" + bot.getId())) {
                        log.info("[ludi-handoff] natural-return-selfrescue bot={} pos={} leader={} abandoned={}",
                                bot.getId(), botPoint, leaderPoint, abandoned);
                    }
                    noProgressSince = System.currentTimeMillis();
                    issuedTarget = null;
                    nextIssueAt = 0L;
                    continue;
                }
                if (BotLogThrottle.due("natural-return-stalled-" + bot.getId())) {
                    log.info("[ludi-handoff] natural-return-stalled bot={} pos={} leader={} abandoned={}",
                            bot.getId(), botPoint, leaderPoint, abandoned);
                }
                GCMovement.stop(bot);
                return false;
            }

            if (now >= nextIssueAt) {
                issuedTarget = new Point(leaderPoint);
                GCMovement.move(bot, issuedTarget.x, issuedTarget.y);
                nextIssueAt = now + NATURAL_APPROACH_INTERVAL_MS;
            }
            if (!pause()) {
                return false;
            }
        }
        GCMovement.stop(bot);
        return false;
    }

    private static final int HANDOFF_ROPE_ROUTE_MAX = 2;
    private static final int FALLEN_ROPE_ROUTE_MAX = 6;
    private static final int FALLEN_Y_GAP_PX = 200;
    private static final int ROPE_NO_JUMP_SLACK_PX = 24;
    private static final int ROPE_JUMP_PENALTY = 600;
    private static final int DESCENT_Y_GAP_PX = 200;
    private static final int DESCENT_ROPE_ROUTE_MAX = 6;
    private static final int ROPE_DESCENT_MIN_DROP_PX = 32;
    private static final double HANDOFF_PROGRESS_EPS_SQ = 64.0;

    static Point nearestRopeWaypoint(Character bot, Character leader, MapleMap stageMap) {
        return leader == null ? null : nearestRopeWaypointTo(bot, leader.getPosition(), stageMap);
    }

    static Point nearestRopeWaypointTo(Character bot, Point targetPoint, MapleMap stageMap) {
        if (bot == null || targetPoint == null || stageMap == null) {
            return null;
        }
        Point botPoint = bot.getPosition();
        Point leaderPoint = targetPoint;
        if (botPoint == null) {
            return null;
        }
        int highY = Math.min(botPoint.y, leaderPoint.y);
        int lowY = Math.max(botPoint.y, leaderPoint.y);
        boolean goingDown = leaderPoint.y > botPoint.y + NEAR_Y;
        if (stageMap.getId() == LudiStage1Plan.MAP_ID && goingDown) {
            return LudiStage1Plan.descentRopeLeg(botPoint, leaderPoint);
        }
        Point best = null;
        int bestScore = Integer.MAX_VALUE;
        Point levelBest = null;
        int levelBestScore = Integer.MAX_VALUE;
        for (Rope rope : stageMap.getRopes()) {
            if (rope == null) {
                continue;
            }
            if (goingDown) {
                if (rope.topY() > botPoint.y + ROPE_NO_JUMP_SLACK_PX
                        || rope.bottomY() < botPoint.y + ROPE_DESCENT_MIN_DROP_PX) {
                    continue;
                }
                int descentY = Math.max(rope.topY(), Math.min(rope.bottomY(), leaderPoint.y));
                if (descentY < botPoint.y + ROPE_DESCENT_MIN_DROP_PX) {
                    continue;
                }
                int descentScore = Math.abs(rope.x() - botPoint.x) * 2
                        + Math.abs(descentY - leaderPoint.y);
                if (descentScore < bestScore) {
                    bestScore = descentScore;
                    best = new Point(rope.x(), descentY);
                }
                continue;
            }
            boolean coversLeaderSpan = !(rope.bottomY() < highY || rope.topY() > lowY);
            boolean passesMyLevel = rope.topY() <= botPoint.y && rope.bottomY() >= botPoint.y;
            if (!coversLeaderSpan && !passesMyLevel) {
                continue;
            }
            boolean needsJumpUp = rope.bottomY() < botPoint.y - ROPE_NO_JUMP_SLACK_PX;
            int nearEndY = Math.abs(botPoint.y - rope.bottomY()) <= Math.abs(botPoint.y - rope.topY())
                    ? rope.bottomY() : rope.topY();
            int score = Math.abs(rope.x() - botPoint.x) * 2
                    + Math.abs(nearEndY - botPoint.y) / 4
                    + (needsJumpUp ? ROPE_JUMP_PENALTY : 0);
            if (coversLeaderSpan && score < bestScore) {
                bestScore = score;
                best = new Point(rope.x(), nearEndY);
            }
            if (passesMyLevel && score < levelBestScore) {
                levelBestScore = score;
                levelBest = new Point(rope.x(), nearEndY);
            }
        }
        return best != null ? best : levelBest;
    }

    private static boolean descendOneLevelStep(Character bot, MapleMap stageMap, Point target,
                                               int[] routesUsed, String tag) {
        if (bot == null || stageMap == null || target == null || routesUsed == null
                || routesUsed[0] >= DESCENT_ROPE_ROUTE_MAX) {
            return false;
        }
        Point botPoint = bot.getPosition();
        if (botPoint == null || target.y <= botPoint.y + DESCENT_Y_GAP_PX) {
            return false;
        }
        if (bot.getMap() != stageMap) {
            return false;
        }
        Point waypoint = nearestRopeWaypointTo(bot, target, stageMap);
        if (waypoint == null) {
            return false;
        }
        routesUsed[0]++;
        if (BotLogThrottle.due("descend-rope-route-" + bot.getId())) {
            log.info("[ludi-handoff] descend-rope-route bot={} from={} waypoint={} target={} attempt={}/{} tag={}",
                    bot.getId(), botPoint, waypoint, target, routesUsed[0], DESCENT_ROPE_ROUTE_MAX,
                    tag == null ? "-" : tag);
        }
        GCMovement.move(bot, waypoint.x, waypoint.y);
        return true;
    }

    public static int descendToLevelByRope(Character bot, MapleMap map, Point target, long timeoutMs) {
        if (bot == null || map == null || target == null) {
            return 0;
        }
        long deadline = System.currentTimeMillis() + Math.max(0L, timeoutMs);
        int[] steps = new int[1];
        while (steps[0] < DESCENT_ROPE_ROUTE_MAX && bot.isAlive() && bot.getMap() == map
                && System.currentTimeMillis() < deadline) {
            if (!descendOneLevelStep(bot, map, target, steps, "return")) {
                break;
            }
            if (!pause()) {
                break;
            }
        }
        return steps[0];
    }

    private static int levelFavoringDistance(Point pos, Point target) {
        return Math.abs(pos.y - target.y) * 1000 + Math.abs(pos.x - target.x);
    }


    static boolean approachLeader(Character bot, Character leader, MapleMap stageMap, long deadline,
                                  BotTaskMode.Lease lease, long noProgressMs) {
        long approachDeadline = Math.min(deadline, System.currentTimeMillis() + HANDOFF_APPROACH_TIMEOUT_MS);
        Point lastPosition = bot.getPosition();
        long noProgressSince = System.currentTimeMillis();
        double bestLeaderDistSq = Double.MAX_VALUE;
        int ropeRoutes = 0;
        int fallenRopeRoutes = 0;
        int[] descentRopeRoutes = new int[1];
        while (active(bot, stageMap, approachDeadline, lease) && leader.isLoggedInWorld()
                && leader.getMap() == stageMap) {
            Point botPoint = bot.getPosition();
            Point leaderPoint = leader.getPosition();
            if (botPoint == null || leaderPoint == null) {
                return false;
            }
            if (isHandoffClose(bot, leader)) {
                GCMovement.stop(bot);
                return true;
            }
            double leaderDistSq = botPoint.distanceSq(leaderPoint);
            if (descendOneLevelStep(bot, stageMap, leaderPoint, descentRopeRoutes, "handoff")) {
                lastPosition = botPoint;
                noProgressSince = System.currentTimeMillis();
                if (!pause()) {
                    return false;
                }
                continue;
            }
            if (botPoint.y > leaderPoint.y + FALLEN_Y_GAP_PX
                    && fallenRopeRoutes < FALLEN_ROPE_ROUTE_MAX) {
                Point fallenWaypoint = nearestRopeWaypoint(bot, leader, stageMap);
                if (fallenWaypoint != null) {
                    fallenRopeRoutes++;
                    log.info("[ludi-handoff] fallen-rope-route bot={} from={} waypoint={} leader={} attempt={}/{}",
                            bot.getId(), botPoint, fallenWaypoint, leaderPoint, fallenRopeRoutes,
                            FALLEN_ROPE_ROUTE_MAX);
                    GCMovement.move(bot, fallenWaypoint.x, fallenWaypoint.y);
                    lastPosition = botPoint;
                    noProgressSince = System.currentTimeMillis();
                    if (!pause()) {
                        return false;
                    }
                    continue;
                }
            }
            boolean closingIn = leaderDistSq < bestLeaderDistSq - HANDOFF_PROGRESS_EPS_SQ;
            if (!closingIn) {
                if (System.currentTimeMillis() - noProgressSince >= noProgressMs) {
                    if (ropeRoutes < HANDOFF_ROPE_ROUTE_MAX) {
                        Point ropeWaypoint = nearestRopeWaypoint(bot, leader, stageMap);
                        if (ropeWaypoint != null) {
                            ropeRoutes++;
                            log.info("[ludi-handoff] rope-route bot={} from={} ropeWaypoint={} leader={} attempt={}/{}",
                                    bot.getId(), botPoint, ropeWaypoint, leaderPoint, ropeRoutes,
                                    HANDOFF_ROPE_ROUTE_MAX);
                            GCMovement.move(bot, ropeWaypoint.x, ropeWaypoint.y);
                            lastPosition = botPoint;
                            noProgressSince = System.currentTimeMillis();
                            if (!pause()) {
                                return false;
                            }
                            continue;
                        }
                    }
                    log.info("[ludi-handoff] rope-route-unavailable bot={} from={} leader={} attempts={} "
                                    + "—— 当前台阶没有通往队长那层的可达绳/梯，如实失败（券留在背包由收尾补交）",
                            bot.getId(), botPoint, leaderPoint, ropeRoutes);
                    GCMovement.stop(bot);
                    return false;
                }
            } else {
                bestLeaderDistSq = leaderDistSq;
                lastPosition = botPoint;
                noProgressSince = System.currentTimeMillis();
            }
            if (wasTaskMoveAbandoned(bot, bot.getMap(), leaderPoint)) {
                GCMovement.stop(bot);
                return false;
            }
            GCMovement.move(bot, leaderPoint.x, leaderPoint.y);
            if (!pause()) {
                return false;
            }
        }
        GCMovement.stop(bot);
        return false;
    }

    static boolean handoffOnceWithRetry(Character leader, Character bot, int itemId, int quantity,
                                        MapleMap stageMap, long deadline, BotTaskMode.Lease lease) {
        return handoffOnceWithRetry(leader, bot, itemId, quantity, stageMap, deadline, lease, null,
                FinalAnnounceMode.LEGACY_THRESHOLD);
    }

    private static boolean handoffOnceWithRetry(Character leader, Character bot, int itemId, int quantity,
                                               MapleMap stageMap, long deadline, BotTaskMode.Lease lease,
                                               AtomicInteger attemptCounter) {
        return handoffOnceWithRetry(leader, bot, itemId, quantity, stageMap, deadline, lease, attemptCounter,
                FinalAnnounceMode.LEGACY_THRESHOLD);
    }

    private static boolean handoffOnceWithRetry(Character leader, Character bot, int itemId, int quantity,
                                               MapleMap stageMap, long deadline, BotTaskMode.Lease lease,
                                               AtomicInteger attemptCounter, FinalAnnounceMode announceMode) {
        quantity = Math.max(0, quantity);
        if (quantity == 0) {
            return true;
        }
        int retries = HANDOFF_RETRY_MAX;
        for (int attempt = 0; attempt <= retries; attempt++) {
            if (attemptCounter != null) {
                attemptCounter.incrementAndGet();
            }
            if (!active(bot, stageMap, deadline, lease) || !leader.isLoggedInWorld()
                    || leader.getMap() != stageMap) {
                return false;
            }
            boolean close = isHandoffClose(bot, leader);
            if (!close) {
                close = approachLeader(bot, leader, stageMap, deadline, lease)
                        && isHandoffClose(bot, leader);
            }
            if (!close) {
                if (leader.getMap() != stageMap || attempt >= retries || !pause()) {
                    return false;
                }
                continue;
            }
            int toTransfer = Math.min(quantity, bot.getItemQuantity(itemId, false));
            if (toTransfer <= 0) {
                return false;
            }
            ItemTransfer transfer = transferItem(leader, bot, itemId, toTransfer);
            if (transfer.completed()) {
                announceHandoffAfterTransfer(bot, toTransfer, itemId, stageMap, transfer, announceMode);
                publishWanjuHandoff(leader, bot, itemId, toTransfer, stageMap);
                return true;
            }
            if (attempt >= retries || !pause()) {
                return false;
            }
        }
        return false;
    }

    private static void announceHandoffAfterTransfer(Character bot, int toTransfer, int itemId, MapleMap stageMap,
                                                     ItemTransfer transfer, FinalAnnounceMode announceMode) {
        if (announceMode == FinalAnnounceMode.ALWAYS) {
            speakFinalPassHandoff(bot, toTransfer, taskItemName(itemId));
            return;
        }
        if (announceMode == FinalAnnounceMode.NEVER) {
            speakHandoff(bot);
            return;
        }
        if (announceMode == FinalAnnounceMode.IF_LEADER_RECEIVED) {
            if (transfer.leaderAfter() - transfer.leaderBefore() <= 0) {
                log.warn("[ludi-handoff] speak-suppressed reason=leader-not-received bot={} item={} "
                                + "leaderBefore={} leaderAfter={} toTransfer={}",
                        bot == null ? -1 : bot.getId(), itemId, transfer.leaderBefore(),
                        transfer.leaderAfter(), toTransfer);
                return;
            }
            log.info("[ludi-handoff] verified-speech bot={} item={} leaderBefore={} leaderAfter={}",
                    bot.getId(), itemId, transfer.leaderBefore(), transfer.leaderAfter());
            speakHandoff(bot);
            return;
        }
        int requiredPasses = requiredPassesFor(stageMap, itemId);
        if (requiredPasses > 0 && transfer.leaderBefore() < requiredPasses
                && transfer.leaderAfter() >= requiredPasses) {
            speakFinalPassHandoff(bot, toTransfer, taskItemName(itemId));
        } else {
            speakHandoff(bot);
        }
    }

    static String taskItemName(int itemId) {
        return switch (itemId) {
            case PASS_ITEM_ID, ALISHAR_PASS_ITEM_ID -> "次元通行证";
            default -> "任务道具（itemId=" + itemId + "）";
        };
    }

    private static void publishWanjuHandoff(Character leader, Character bot, int itemId, int quantity,
                                            MapleMap stageMap) {
        String task = wanjuTaskName(stageMap);
        if (task == null) {
            return;
        }
        String item = itemId == PASS_ITEM_ID
                ? quantity + " 张次元通行证"
                : quantity + " 个任务道具（itemId=" + itemId + "）";
        PartyTaskMessage.publish(leader, task, "机器人 " + bot.getName() + " 已将 " + item + "放入你的背包。");
    }

    private static String wanjuTaskName(MapleMap stageMap) {
        if (stageMap == null) {
            return null;
        }
        if (LudiStage5Plan.ROOMS.stream().anyMatch(room -> room.mapId() == stageMap.getId())) {
            return "wanju5";
        }
        return switch (stageMap.getId()) {
            case LudiStage1Plan.MAP_ID -> "wanju1";
            case LudiStage2Plan.MAP_ID -> "wanju2";
            case LudiStage3Plan.MAP_ID -> "wanju3";
            case LudiStage5Plan.MAP_ID -> "wanju5";
            case LudiStage7Plan.MAP_ID -> "wanju7";
            case 922010900 -> "wanju9";
            default -> null;
        };
    }

    private static ItemTransfer transferItem(Character leader, Character bot, int itemId, int quantity) {
        quantity = Math.max(0, quantity);
        if (quantity == 0) {
            int held = leader.getItemQuantity(itemId, false);
            return new ItemTransfer(true, held, held);
        }
        Inventory source = bot.getInventory(InventoryType.ETC);
        Inventory destination = leader.getInventory(InventoryType.ETC);
        if (source == null || destination == null || !InventoryManipulator.checkSpace(
                leader.getClient(), itemId, quantity, "")) {
            return ItemTransfer.failed(leader, itemId);
        }
        destination.lockInventory();
        source.lockInventory();
        try {
            if (!isHandoffClose(bot, leader)) {
                return ItemTransfer.failed(leader, itemId);
            }
            int sourceBefore = bot.getItemQuantity(itemId, false);
            try {
                InventoryManipulator.removeById(bot.getClient(), InventoryType.ETC, itemId,
                        quantity, false, false);
            } catch (RuntimeException ignored) {
            }
            int removed = sourceBefore - bot.getItemQuantity(itemId, false);
            if (removed != quantity) {
                if (removed > 0) {
                    InventoryManipulator.addById(bot.getClient(), itemId, (short) removed);
                }
                return ItemTransfer.failed(leader, itemId);
            }
            int leaderBefore = leader.getItemQuantity(itemId, false);
            try {
                InventoryManipulator.addById(leader.getClient(), itemId, (short) removed);
            } catch (RuntimeException ignored) {
            }
            int credited = Math.max(0, leader.getItemQuantity(itemId, false) - leaderBefore);
            if (credited != removed) {
                InventoryManipulator.addById(bot.getClient(), itemId, (short) (removed - credited));
                return ItemTransfer.failed(leader, itemId);
            }
            return new ItemTransfer(true, leaderBefore, leaderBefore + credited);
        } finally {
            source.unlockInventory();
            destination.unlockInventory();
        }
    }

    static boolean isHandoffClose(Character bot, Character leader) {
        if (bot == null || leader == null || bot.getMap() == null || bot.getMap() != leader.getMap()) {
            return false;
        }
        Point botPoint = bot.getPosition();
        Point leaderPoint = leader.getPosition();
        return botPoint != null && leaderPoint != null
                && Math.abs(botPoint.x - leaderPoint.x) <= HANDOFF_X
                && Math.abs(botPoint.y - leaderPoint.y) <= HANDOFF_Y;
    }

    public static boolean returnToLeaderLevel(Character bot, Character leader, MapleMap stageMap,
                                              long deadline, BotTaskMode.Lease lease) {
        return returnToLeaderLevel(bot, leader, stageMap, deadline, lease,
                HandoffApproachMode.ROPE_ASSISTED);
    }

    public static boolean returnToLeaderLevel(Character bot, Character leader, MapleMap stageMap,
                                              long deadline, BotTaskMode.Lease lease,
                                              HandoffApproachMode approachMode) {
        if (bot == null || leader == null || stageMap == null) {
            return false;
        }
        if (bot.getMap() != stageMap || leader.getMap() != stageMap || isHandoffClose(bot, leader)) {
            return isHandoffClose(bot, leader);
        }
        log.info("[ludi-handoff] return-to-leader-level bot={} from={} leader={} mode={} —— 任务收尾归队",
                bot.getId(), bot.getPosition(), leader.getPosition(), approachMode);
        return approachLeaderByMode(bot, leader, stageMap, deadline, lease, approachMode);
    }

    static int handoffPhraseCount() {
        return HANDOFF_OPENERS.length * HANDOFF_CLOSERS.length;
    }

    static String randomHandoffText() {
        return HANDOFF_OPENERS[ThreadLocalRandom.current().nextInt(HANDOFF_OPENERS.length)]
                + HANDOFF_CLOSERS[ThreadLocalRandom.current().nextInt(HANDOFF_CLOSERS.length)];
    }

    private static void speakHandoff(Character bot) {
        bot.getMap().broadcastBotMessage(bot,
                PacketCreator.getChatText(bot.getId(), randomHandoffText(), bot.isGM(), (byte) 0), true);
    }

    public static void maybeCleanBags(EventInstanceManager eim) {
        if (eim == null || eim.isEventDisposed()) {
            return;
        }
        long now = System.currentTimeMillis();
        for (Character bot : eventBots(eim)) {
            Long nextClean = NEXT_BAG_CLEAN_AT.get(bot.getId());
            if (nextClean != null && now < nextClean) {
                continue;
            }
            cleanBagIfFull(bot);
            NEXT_BAG_CLEAN_AT.put(bot.getId(), now + randomBagCleanDelay());
        }
    }

    public static void clearEventPasses(Character bot) {
        if (bot == null) {
            return;
        }
        for (int itemId : new int[]{PASS_ITEM_ID, ALISHAR_PASS_ITEM_ID}) {
            int quantity = bot.getItemQuantity(itemId, false);
            if (quantity > 0) {
                InventoryManipulator.removeById(bot.getClient(), InventoryType.ETC, itemId, quantity, false, false);
            }
        }
    }

    private static boolean cleanBagIfFull(Character bot) {
        Inventory etc = bot.getInventory(InventoryType.ETC);
        if (etc == null || !etc.isFull()) {
            return false;
        }
        List<Item> removable = new ArrayList<>();
        etc.lockInventory();
        try {
            for (Item item : etc.list()) {
                if (item == null || item.getItemId() == PASS_ITEM_ID
                        || item.getItemId() == ALISHAR_PASS_ITEM_ID) {
                    continue;
                }
                removable.add(item);
            }
            if (removable.isEmpty()) {
                return false;
            }
            for (Item item : removable) {
                InventoryManipulator.removeById(bot.getClient(), InventoryType.ETC,
                        item.getItemId(), item.getQuantity(), false, false);
            }
            return true;
        } finally {
            etc.unlockInventory();
        }
    }

    private static long randomBagCleanDelay() {
        return ThreadLocalRandom.current().nextLong(BAG_CLEAN_MIN_MS, BAG_CLEAN_MAX_MS + 1);
    }

    public enum FinalAnnounceMode {
        LEGACY_THRESHOLD,
        ALWAYS,
        NEVER,
        IF_LEADER_RECEIVED
    }

    public enum HandoffOutcome {
        HANDED_OFF,
        LEADER_OFF_STAGE,
        FAILED
    }

    private record ItemTransfer(boolean completed, int leaderBefore, int leaderAfter) {
        private static ItemTransfer failed(Character leader, int itemId) {
            int held = leader == null ? 0 : leader.getItemQuantity(itemId, false);
            return new ItemTransfer(false, held, held);
        }
    }

    public static void speakFinalPassHandoff(Character bot, int quantity) {
        speakFinalPassHandoff(bot, quantity, null);
    }

    public static void speakFinalPassHandoff(Character bot, int quantity, String itemName) {
        if (bot == null || bot.getMap() == null || quantity <= 0) {
            return;
        }
        String text = finalHandoffSpeech(quantity, itemName);
        log.info("[ludi-handoff] final-speech bot={} botName={} map={} quantity={} text={}",
                bot.getId(), bot.getName(), bot.getMapId(), quantity, text);
        bot.getMap().broadcastBotMessage(bot,
                PacketCreator.getChatText(bot.getId(), text, bot.isGM(), (byte) 0), true);
    }

    static String finalHandoffSpeech(int quantity, String itemName) {
        if (itemName == null || itemName.isBlank()) {
            return "队长，我已经取得次元通行证，马上把这" + quantity
                    + "张放入你的背包，通行证已经集齐，可以进入下一关。";
        }
        return "队长，我已经取得" + itemName + "，马上把这" + quantity
                + "张放入你的背包，" + itemName + "已经集齐，可以进入下一关。";
    }

    public static boolean speakTextOnlyIfLeaderReceived(Character leader, Character bot, int leaderBaseline,
                                                        int itemId, String text) {
        if (leader == null || bot == null || text == null || text.isBlank()) {
            return false;
        }
        int gained = Math.max(0, leader.getItemQuantity(itemId, false) - leaderBaseline);
        if (gained <= 0) {
            log.warn("[ludi-handoff] speak-suppressed reason=leader-not-received bot={} item={} "
                            + "leader={} baseline={} leaderNow={}",
                    bot.getId(), itemId, leader.getId(), leaderBaseline,
                    leader.getItemQuantity(itemId, false));
            return false;
        }
        if (bot.getMap() == null) {
            return false;
        }
        log.info("[ludi-handoff] verified-speech bot={} item={} leaderGained={} text={}",
                bot.getId(), itemId, gained, text);
        bot.getMap().broadcastBotMessage(bot,
                PacketCreator.getChatText(bot.getId(), text, bot.isGM(), (byte) 0), true);
        return true;
    }

    public static boolean speakFinalHandoffOnlyIfLeaderReceived(Character leader, Character bot,
                                                               int leaderBaseline, int itemId,
                                                               int quantity, String itemName) {
        return speakTextOnlyIfLeaderReceived(leader, bot, leaderBaseline, itemId,
                finalHandoffSpeech(quantity, itemName));
    }
    public static boolean tryTriggerEarlyCompletion(Character leader, Character worker, int required,
                                                    String task, String stageName,
                                                    AtomicBoolean stageCompleted, IntSupplier delivered) {
        return tryTriggerEarlyCompletion(leader, worker, required, task, null, stageName + "气球",
                stageCompleted, delivered);
    }

    public static boolean tryTriggerEarlyCompletion(Character leader, Character worker, int required,
                                                    String task, String itemName, String settlementHint,
                                                    AtomicBoolean stageCompleted, IntSupplier delivered) {
        if (stageCompleted == null || stageCompleted.get() || leader == null || worker == null) {
            return false;
        }
        int count = Math.max(0, Math.min(delivered.getAsInt(), required));
        if (count < required) {
            return false;
        }
        if (!stageCompleted.compareAndSet(false, true)) {
            return false;
        }
        log.info("[{}] early-completion delivered={} required={} bot={} pos={}",
                task, count, required, worker.getId(), worker.getPosition());
        speakFinalPassHandoff(worker, count, itemName);
        PartyTaskMessage.publish(leader, task,
                "@" + task + " 已把 " + count + " 张" + (itemName == null || itemName.isBlank()
                        ? "通行证" : itemName) + "交给队长，请队长点击" + settlementHint + "完成结算！");
        return true;
    }

    public static String stageBalloonName(String task) {
        return switch (task) {
            case "wanju1" -> "第一关";
            case "wanju2" -> "第二关";
            case "wanju3" -> "第三关";
            case "wanju4" -> "第四关";
            case "wanju5" -> "第五关";
            case "wanju7" -> "第七关";
            default -> task;
        };
    }

    public static void scheduleStageExitRecovery(EventInstanceManager eim, Character leader, Character bot) {
        if (bot == null) {
            return;
        }
        ExecutorServiceManager.getScheduledExecutorService().schedule(() -> {
            if (bot.getEventInstance() == eim && !eim.isEventDisposed() && !BotTaskMode.isActive(bot)) {
                GCMovement.resumeFollowAfterMapChange(bot, leader);
                GCMovement.recover(bot, false);
            }
        }, 2, TimeUnit.SECONDS);
    }

    public static boolean walkStageDoorAfterClear(EventInstanceManager eim, Character leader, Character bot,
                                                  int doorMapId, String clearKey, int destMapId,
                                                  long deadline, BotTaskMode.Lease lease) {
        if (eim == null || bot == null || lease == null || !lease.isActive() || !bot.isAlive()
                || !bot.isLoggedInWorld() || bot.getEventInstance() != eim) {
            return false;
        }
        MapleMap doorMap = eim.getMapInstance(doorMapId);
        MapleMap destMap = eim.getMapInstance(destMapId);
        if (doorMap == null || destMap == null || bot.getMap() != doorMap) {
            return false;
        }
        Portal door = doorMap.getPortal("next00");
        if (door == null) {
            return false;
        }
        Point target = door.getPosition();
        if (target == null) {
            return false;
        }
        boolean doorSeenOpen = eim.getProperty(clearKey) != null;
        log.info("[ludi-stage-door] door-walk-start bot={} doorMap={} door={} target={} pos={} open={}",
                bot.getId(), doorMapId, door.getName(), target, bot.getPosition(), doorSeenOpen);
        int[] doorDescentSteps = new int[1];
        if (!descendOneLevelStep(bot, doorMap, target, doorDescentSteps, "door")) {
            GCMovement.move(bot, target.x, target.y);
        }
        long dwellSinceMs = 0L;
        long lastDiagAt = System.currentTimeMillis();
        Point lastProgressPos = bot.getPosition();
        long noProgressSince = System.currentTimeMillis();
        int bestDoorDist = Integer.MAX_VALUE;
        long regressSinceMs = 0L;
        while (System.currentTimeMillis() < deadline) {
            if (!lease.isActive() || !bot.isAlive() || !bot.isLoggedInWorld()) {
                String why = !lease.isActive() ? "lease-inactive"
                        : (!bot.isAlive() ? "bot-dead" : "bot-away");
                log.info("[ludi-stage-door] door-walk-abort bot={} reason={} owner={} active={} budgetLeftMs={}",
                        bot.getId(), why, BotTaskMode.ownerType(bot.getId()), BotTaskMode.isActive(bot),
                        deadline - System.currentTimeMillis());
                return false;
            }
            if (bot.getMap() != doorMap) {
                boolean onDest = bot.getMapId() == destMapId;
                log.info("[ludi-stage-door] door-walk-map-changed bot={} map={} dest={}",
                        bot.getId(), bot.getMapId(), onDest);
                return onDest;
            }
            if (!doorSeenOpen) {
                doorSeenOpen = eim.getProperty(clearKey) != null;
            }
            boolean leaderAdvanced = leader != null && leader.getMap() != null
                    && leader.getMapId() != doorMapId;
            Point pos = bot.getPosition();
            boolean nearDoor = pos != null && Math.abs(pos.x - target.x) <= NEAR_X
                    && Math.abs(pos.y - target.y) <= NEAR_Y;
            if (leaderAdvanced && !nearDoor) {
                log.info("[ludi-stage-door] door-walk-abort bot={} reason=leader-advanced map={} pos={} target={}",
                        bot.getId(), leader.getMapId(), pos, target);
                return false;
            }
            int doorDist = pos == null ? Integer.MAX_VALUE : levelFavoringDistance(pos, target);
            if (doorDist < bestDoorDist - DOOR_REGRESS_RESET_PX) {
                bestDoorDist = doorDist;
                regressSinceMs = 0L;
            } else if (doorDist > bestDoorDist + DOOR_REGRESS_DELTA_PX) {
                if (regressSinceMs == 0L) {
                    regressSinceMs = System.currentTimeMillis();
                } else if (System.currentTimeMillis() - regressSinceMs >= DOOR_REGRESS_WINDOW_MS) {
                    log.warn("[ludi-stage-door] door-walk-reversing bot={} target={} pos={} bestDist={} dist={} open={} —— 正在远离门口，放弃走门交由跨关补齐",
                            bot.getId(), target, pos, bestDoorDist, doorDist, doorSeenOpen);
                    return false;
                }
            }
            if (nearDoor && !doorSeenOpen && !leaderAdvanced) {
            } else if (nearDoor && (doorSeenOpen || leaderAdvanced)) {
                if (dwellSinceMs == 0L) {
                    GCMovement.stop(bot);
                    dwellSinceMs = System.currentTimeMillis();
                } else if (System.currentTimeMillis() - dwellSinceMs >= DOOR_ENTER_DWELL_MS) {
                    Portal st00 = destMap.getPortal("st00");
                    Runnable warp = st00 == null
                            ? () -> bot.changeMap(destMap)
                            : () -> bot.changeMap(destMap, st00);
                    boolean changed = BotMapChangeLifecycle.changeMapWithinTask(bot, eim, destMap, warp);
                    log.info("[ludi-stage-door] door-enter bot={} dest={} changed={} pos={}",
                            bot.getId(), destMapId, changed, bot.getPosition());
                    return changed && bot.getMapId() == destMapId;
                }
            } else {
                dwellSinceMs = 0L;
                if (!nearDoor && !GCMovement.isMoving(bot)) {
                    if (!descendOneLevelStep(bot, doorMap, target, doorDescentSteps, "door")) {
                        GCMovement.move(bot, target.x, target.y);
                    }
                }
            }
            if (!nearDoor && pos != null) {
                if (lastProgressPos == null
                        || Math.abs(pos.x - lastProgressPos.x) >= DOOR_WALK_NO_PROGRESS_DELTA
                        || Math.abs(pos.y - lastProgressPos.y) >= DOOR_WALK_NO_PROGRESS_DELTA) {
                    lastProgressPos = pos;
                    noProgressSince = System.currentTimeMillis();
                } else if (System.currentTimeMillis() - noProgressSince >= DOOR_WALK_NO_PROGRESS_TIMEOUT_MS) {
                    log.warn("[ludi-stage-door] door-walk-no-progress bot={} target={} pos={}",
                            bot.getId(), target, pos);
                    return false;
                }
            }
            if (System.currentTimeMillis() - lastDiagAt >= 10_000L) {
                lastDiagAt = System.currentTimeMillis();
                log.info("[ludi-stage-door] door-walk-progress bot={} target={} pos={} moving={} open={}",
                        bot.getId(), target, bot.getPosition(), GCMovement.isMoving(bot), doorSeenOpen);
            }
            try {
                Thread.sleep(DOOR_POLL_MS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return false;
            }
        }
        log.warn("[ludi-stage-door] door-walk-deadline bot={} target={} pos={} open={}",
                bot.getId(), target, bot.getPosition(), doorSeenOpen);
        return false;
    }

    public static boolean advanceToNextStage(EventInstanceManager eim, Character bot, int destMapId, String tag) {
        if (!stageAdvanceTargetValid(eim, bot, destMapId)) {
            log.info("[ludi-stage-advance] tag={} bot={} name={} from={} dest={} skipped=invalid-target",
                    tagLabel(tag), botId(bot), botName(bot), mapId(bot), destMapId);
            return false;
        }
        if (bot.getMapId() == destMapId) {
            return true;
        }
        if (BotTaskMode.isActive(bot)) {
            log.info("[ludi-stage-advance] tag={} bot={} name={} from={} dest={} skipped=task-lease",
                    tagLabel(tag), bot.getId(), botName(bot), bot.getMapId(), destMapId);
            return false;
        }
        List<Character> single = List.of(bot);
        BotTaskMode.Lease lease = BotTaskMode.tryAcquire(single);
        if (lease == null) {
            log.info("[ludi-stage-advance] tag={} bot={} name={} from={} dest={} skipped=lease-busy",
                    tagLabel(tag), bot.getId(), botName(bot), bot.getMapId(), destMapId);
            return false;
        }
        try {
            if (!lease.takeOver(single)) {
                log.info("[ludi-stage-advance] tag={} bot={} name={} from={} dest={} skipped=takeover-failed",
                        tagLabel(tag), bot.getId(), botName(bot), bot.getMapId(), destMapId);
                return false;
            }
            return changeStageWithinTask(eim, bot, destMapId, tag);
        } finally {
            lease.release(single);
        }
    }

    private static String tagLabel(String tag) {
        return tag == null ? "-" : tag;
    }

    private static int botId(Character bot) {
        return bot == null ? -1 : bot.getId();
    }

    private static String botName(Character bot) {
        return bot == null || bot.getName() == null ? "-" : bot.getName();
    }

    private static int mapId(Character bot) {
        return bot == null ? -1 : bot.getMapId();
    }

    public static boolean advanceToNextStageWithLease(EventInstanceManager eim, Character bot, int destMapId,
                                                      String tag, BotTaskMode.Lease lease) {
        if (lease == null || !lease.isActive() || !stageAdvanceTargetValid(eim, bot, destMapId)) {
            return false;
        }
        if (bot.getMapId() == destMapId) {
            return true;
        }
        return changeStageWithinTask(eim, bot, destMapId, tag);
    }

    private static boolean stageAdvanceTargetValid(EventInstanceManager eim, Character bot, int destMapId) {
        if (eim == null || bot == null || destMapId <= 0 || eim.isEventDisposed()) {
            return false;
        }
        if (!bot.isLoggedInWorld() || !bot.isAlive() || bot.getEventInstance() != eim) {
            return false;
        }
        return eim.getMapInstance(destMapId) != null;
    }

    private static boolean changeStageWithinTask(EventInstanceManager eim, Character bot, int destMapId, String tag) {
        MapleMap destMap = eim.getMapInstance(destMapId);
        if (destMap == null) {
            return false;
        }
        try {
            int fromMapId = bot.getMapId();
            Portal st00 = destMap.getPortal("st00");
            Runnable warp = st00 == null
                    ? () -> bot.changeMap(destMap)
                    : () -> bot.changeMap(destMap, st00);
            boolean changed = BotMapChangeLifecycle.changeMapWithinTask(bot, eim, destMap, warp);
            boolean arrived = changed && bot.getMapId() == destMapId;
            log.info("[ludi-stage-advance] tag={} bot={} from={} dest={} arrived={} pos={}",
                    tag == null ? "-" : tag, bot.getId(), fromMapId, destMapId, arrived, bot.getPosition());
            return arrived;
        } catch (Throwable t) {
            log.warn("[ludi-stage-advance] tag={} bot={} dest={} failed={}",
                    tag == null ? "-" : tag, bot.getId(), destMapId, t.toString());
            return false;
        }
    }

    public static long stageAdvanceDelayMs() {
        return configInt("BOT_LUDI_STAGE_ADVANCE_DELAY_MS", 2_500);
    }

    public static boolean leaderAdvancedBeyondStage(Character leader, int stageMapId) {
        return leader != null && LudiStageRoute.leaderAdvancedBeyond(leader.getMapId(), stageMapId);
    }

    private static int requiredPassesFor(MapleMap stageMap, int itemId) {
        if (itemId != PASS_ITEM_ID || stageMap == null) {
            return 0;
        }
        if (LudiStage5Plan.ROOMS.stream().anyMatch(room -> room.mapId() == stageMap.getId())) {
            return LudiStage5Plan.REQUIRED_PASSES;
        }
        return switch (stageMap.getId()) {
            case LudiStage1Plan.MAP_ID -> LudiStage1Plan.REQUIRED_PASSES;
            case LudiStage2Plan.MAP_ID -> LudiStage2Plan.REQUIRED_PASSES;
            case LudiStage3Plan.MAP_ID -> LudiStage3Plan.REQUIRED_PASSES;
            case LudiStage4Plan.STAGE4_MAP_ID -> LudiStage4Plan.REQUIRED_PASS_COUNT;
            case LudiStage5Plan.MAP_ID -> LudiStage5Plan.REQUIRED_PASSES;
            case LudiStage7Plan.MAP_ID -> LudiStage7Plan.REQUIRED_PASSES;
            default -> 0;
        };
    }

    public enum HandoffBotOutcome {
        NO_PENDING,
        HANDED_OFF,
        LEADER_OFF_STAGE,
        PREPARE_FAILED,
        COMMIT_FAILED,
        INVALID
    }

    public record HandoffBatchResult(HandoffOutcome aggregate,
                                     Map<Integer, Integer> outstandingByBot,
                                     Map<Integer, HandoffBotOutcome> outcomeByBot,
                                     Map<Integer, Integer> attemptsByBot) {
        public HandoffBatchResult {
            aggregate = aggregate == null ? HandoffOutcome.FAILED : aggregate;
            outstandingByBot = Map.copyOf(outstandingByBot == null ? Map.of() : outstandingByBot);
            outcomeByBot = Map.copyOf(outcomeByBot == null ? Map.of() : outcomeByBot);
            attemptsByBot = Map.copyOf(attemptsByBot == null ? Map.of() : attemptsByBot);
        }

        public boolean hasOutstanding() {
            return outstandingByBot.values().stream().anyMatch(quantity -> quantity > 0);
        }
    }
}
