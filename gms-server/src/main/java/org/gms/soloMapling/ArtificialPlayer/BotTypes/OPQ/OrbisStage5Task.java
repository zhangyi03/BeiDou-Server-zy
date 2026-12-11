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

public final class OrbisStage5Task {

    private static final org.slf4j.Logger log = org.slf4j.LoggerFactory.getLogger(OrbisStage5Task.class);


    private static final AtomicBoolean STONE4_FETCH_IN_PROGRESS = new AtomicBoolean(false);

    static void sealedPhase(EventInstanceManager eim, Character leader, List<Character> workers,
                                    BotTaskMode.Lease lease, long deadline) throws InterruptedException {
        MapleMap map = leader.getMap();
        OrbisReturnGate.clearAll();
        OrbisPqTask.arm(workers, List.of(OrbisStage5Plan.FRAG_4));
        Map<Integer, Integer> dropClaims = new HashMap<>();
        while (OrbisPqTask.canContinueHere(eim, leader, map, deadline, lease)
                && leader.getMapId() == OrbisPqPlan.MAP_SEALED) {
            OrbisPqTask.fragmentSweep(workers, map, dropClaims);
            if (eim.getIntProperty(OrbisStage5Plan.PROP_STG4) == 1) {
                dispatchSealedReturnPromptIfPending(eim, leader,
                        () -> dispatchStone4FetcherIfPending(eim, leader, workers, map, dropClaims, deadline, lease));
                OrbisPqTask.nap(800L, eim);
                continue;
            }
            int[] targets = new int[OrbisStage5Plan.SEALED_AREA_COUNT];
            boolean preGenerated = preGenerateSealedCombo(eim, leader);
            boolean configured = readSealedTargets(eim, targets);
            if (!configured) {
                OrbisPqTask.noticeLeader(leader, "[女神之塔] 第5关·封印房：正在准备，请稍候。");
                OrbisPqTask.nap(1_000L, eim);
                continue;
            }
            if (preGenerated) {
                int preLockQuota = targetsNeeded(targets);
                int preLocked = 0;
                for (Character w : OrbisPqTask.aliveOnMap(workers, map)) {
                    if (preLocked >= preLockQuota) {
                        // 超额台不发任何走位，还要把「跟队长过来」的跟随摘掉，
                        // 否则 GCFollow 一直拽，人会被带到溜槽口/平台上。
                        GCMovement.cancelFollow(w);
                        GCMovement.stop(w);
                        continue;
                    }
                    Point p = w.getPosition();
                    if (p != null && p.y > OrbisStage5Plan.SEALED_CLIMB_WAYPOINT.y
                            + OrbisPqPlan.ARRIVE_Y * 3) {
                        GCMovement.move(w, OrbisStage5Plan.SEALED_CLIMB_WAYPOINT.x,
                                OrbisStage5Plan.SEALED_CLIMB_WAYPOINT.y);
                        preLocked++;
                    }
                }
                log.info("[nvshen] sealed-waypoint-pre-locked bots={} quota={} configured={} waypoint=({},{})",
                        preLocked, preLockQuota, true, OrbisStage5Plan.SEALED_CLIMB_WAYPOINT.x,
                        OrbisStage5Plan.SEALED_CLIMB_WAYPOINT.y);
                OrbisPqTask.nap(1_000L, eim);
                continue;
            }
            List<Rectangle> areas = map.getAreas();
            if (areas.size() < targets.length) {
                OrbisPqTask.remindLeader(eim, leader, "sealed-noarea",
                        "@nvshen 无法读取封印房平台区域，请队长自行按组合站好（机器人待命）。");
                OrbisPqTask.nap(1_000L, eim);
                continue;
            }
            List<Character> pool = OrbisPqTask.aliveOnMap(workers, map);
            boolean allStanding = pool.size() >= targetsNeeded(targets);
            List<Integer> platformPlan = OrbisStage5Plan.sealedPlatformPlan(targets, pool.size());
            List<Character> assignedBots = new ArrayList<>();
            List<Rectangle> assignedAreas = new ArrayList<>();
            List<Point> assignedStands = new ArrayList<>();
            List<Integer> assignedWzAreas = new ArrayList<>();
            for (int j = 0; j < platformPlan.size(); j++) {
                int wzArea = platformPlan.get(j);
                Rectangle area = areas.get(wzArea);
                assignedBots.add(pool.get(j));
                assignedAreas.add(area);
                assignedStands.add(sealedStandPoint(map, area, wzArea));
                assignedWzAreas.add(wzArea);
            }
            // 封印房只认「座位数」（组合合计 = 3）个人站平台：多出来的那几台先摘跟随、
            // 站在区域外待命，否则它们贴着队长挤上平台，sealedPlacementMatches 的
            // count == need 就永远不成立，门永远不开。
            releaseSealedFollows(pool);
            parkSealedExtras(map, pool, assignedBots, areas, targetsNeeded(targets));
            long settleDeadline = Math.min(deadline, System.currentTimeMillis()
                    + OrbisStage5Plan.SEALED_SETTLE_BUDGET_MS);
            List<Character> settleBots = new ArrayList<>();
            List<Integer> settleSlots = new ArrayList<>();
            List<Future<Boolean>> settleFutures = new ArrayList<>();
            for (int j = 0; j < assignedBots.size(); j++) {
                final Character bot = assignedBots.get(j);
                final Rectangle area = assignedAreas.get(j);
                final Point stand = assignedStands.get(j);
                final int wzArea = assignedWzAreas.get(j);
                settleBots.add(bot);
                settleSlots.add(j);
                settleFutures.add(ExecutorServiceManager.getVirtualThreadExecutorService()
                        .submit(() -> settleSealedBot(eim, bot, map, area, stand, wzArea,
                                settleDeadline, lease)));
            }
            for (Future<Boolean> future : settleFutures) {
                try {
                    if (!future.get()) {
                        allStanding = false;
                    }
                } catch (ExecutionException ex) {
                    log.warn("[nvshen] sealed-settle failed err={}", ex.getCause());
                    allStanding = false;
                }
            }
            if (allStanding || !assignedBots.isEmpty()) {
                if (!OrbisReturnGate.tapGateOpen(leader, "sealed-check")) {
                    OrbisPqTask.nap(500L, eim);
                    continue;
                }
                boolean held = KpqStageStandingHold.await(leader, "nvshen-sealed",
                        settleBots, settleSlots,
                        () -> OrbisPqTask.canContinueHere(eim, leader, map, deadline, lease)
                                && leader.getMapId() == OrbisPqPlan.MAP_SEALED,
                        (bot, slot) -> OrbisPqTask.insideArea(bot, assignedAreas.get(slot))
                                && onSealedSurface(bot, assignedAreas.get(slot), assignedStands.get(slot))
                                && GCMovement.isStableForAttack(bot),
                        () -> sealedPlacementMatches(map, areas, targets),
                        (bot, slot) -> {
                            try {
                                settleSealedBot(eim, bot, map, assignedAreas.get(slot),
                                        assignedStands.get(slot), assignedWzAreas.get(slot), deadline, lease);
                            } catch (RuntimeException ex) {
                                log.warn("[nvshen] sealed-repair failed bot={} area={} err={}",
                                        bot == null ? -1 : bot.getId(),
                                        slot < assignedWzAreas.size() ? assignedWzAreas.get(slot) : slot,
                                        ex.toString());
                            }
                        },
                        "机器人已全部站到正确点位上，站位已确认，正在开启传送门…"
                                + "等待机器人打箱子获取第四块碎片。");
                if (held) {
                    OrbisPqTask.triggerEventNpcSilent(leader, OrbisPqPlan.MAP_SEALED, "sealed-check", "sealed");
                    OrbisPqTask.noticeLeader(leader, "[女神之塔] 第5关·封印房：组合正确，宝箱已出现。");
                } else {
                    OrbisPqTask.remindLeader(eim, leader, "sealed-moving",
                            "@nvshen 机器人未能稳定站上组合平台——请检查后重试（不假报通关）。");
                }
                OrbisPqTask.nap(1_000L, eim);
                continue;
            }
            if (insideAnySealedArea(leader == null ? null : leader.getPosition(), areas)) {
                // 校验按区域数人头（含真人），队长自己站在平台上会把 count 顶成 need+1，门永远不开。
                OrbisPqTask.remindLeader(eim, leader, "sealed-leader-on-platform",
                        "@nvshen 队长正站在封印平台上——平台人数必须恰好等于组合要求，"
                                + "请先走下平台，机器人才能占位校验。");
            } else {
                OrbisPqTask.remindLeader(eim, leader, "sealed-moving",
                        "@nvshen 机器人正在按组合走到位——请稍候再与易克对话校验。");
            }
            OrbisPqTask.nap(1_000L, eim);
        }
    }

    private static boolean onSealedSurface(Character bot, Rectangle area, Point stand) {
        Point p = bot == null ? null : bot.getPosition();
        if (area == null || stand == null || p == null || !area.contains(p)) {
            return false;
        }
        return Math.abs(p.y - stand.y) <= OrbisStage5Plan.SEALED_SURFACE_TOLERANCE_Y;
    }

    private static boolean sealedPlacementMatches(MapleMap map, List<Rectangle> areas, int[] targets) {
        for (int i = 0; i < targets.length; i++) {
            int need = Math.max(0, targets[i]);
            Rectangle area = areas.get(i);
            int count = 0;
            for (Character member : map.getCharacters()) {
                if (member != null && member.getPosition() != null && area.contains(member.getPosition())) {
                    count++;
                }
            }
            if (count != need) {
                return false;
            }
        }
        return true;
    }


    private static boolean preGenerateSealedCombo(EventInstanceManager eim, Character leader) {
        if (eim.getIntProperty(OrbisStage5Plan.PROP_STG4) != -1) {
            return false;
        }
        int[] combo = OrbisStage5Plan.randomSealedCombo();
        for (int i = 0; i < combo.length; i++) {
            eim.setProperty(OrbisStage5Plan.PROP_SEALED_PREFIX + i, String.valueOf(combo[i]));
        }
        eim.setProperty(OrbisStage5Plan.PROP_STG4, "0");
        StringBuilder shown = new StringBuilder();
        for (int i = 0; i < combo.length; i++) {
            if (i > 0) {
                shown.append('/');
            }
            shown.append(combo[i]);
        }
        log.info("[nvshen] sealed-combo-pregen combo=({}) leader={}（静默预生成，开场不再弹易克窗）",
                shown, leader == null ? -1 : leader.getId());
        OrbisPqTask.noticeLeader(leader, "[女神之塔] 第5关·封印房：正在准备，请稍候。");
        return true;
    }

    private static boolean readSealedTargets(EventInstanceManager eim, int[] targets) {
        if (eim.getIntProperty(OrbisStage5Plan.PROP_STG4) != 0) {
            return false;
        }
        int total = 0;
        for (int i = 0; i < targets.length; i++) {
            targets[i] = eim.getIntProperty(OrbisStage5Plan.PROP_SEALED_PREFIX + i);
            total += Math.max(0, targets[i]);
        }
        return total > 0;
    }





    private static void dispatchSealedReturnPromptIfPending(EventInstanceManager eim, Character leader,
                                                            Runnable stone4Fetcher) {
        if (leader == null || leader.getMapId() != OrbisPqPlan.MAP_SEALED
                || eim.getIntProperty(OrbisStage5Plan.PROP_STG4) != 1) {
            return;
        }
        if (leader.getItemQuantity(OrbisStage5Plan.FRAG_4, false) <= 0) {
            stone4Fetcher.run();
            return;
        }
        OrbisPqTask.autoReturnOnce(eim, leader, OrbisReturnGate.SEALED_RETURN,
                OrbisPqPlan.MAP_SEALED, OrbisStage5Plan.FRAG_4);
    }

    private static void dispatchStone4FetcherIfPending(EventInstanceManager eim, Character leader,
                                                       List<Character> workers, MapleMap map,
                                                       Map<Integer, Integer> dropClaims,
                                                       long deadline, BotTaskMode.Lease lease) {
        if (leader == null || leader.getMap() != map) {
            return;
        }
        if (leader.getItemQuantity(OrbisStage5Plan.FRAG_4, false) > 0) {
            return;
        }
        if (STONE4_FETCH_IN_PROGRESS.get()) {
            return;
        }
        if (!STONE4_FETCH_IN_PROGRESS.compareAndSet(false, true)) {
            return;
        }
        if (!fetchStone4Fragment(eim, leader, workers, map, dropClaims, deadline, lease)) {
            STONE4_FETCH_IN_PROGRESS.set(false);
        }
    }

    private static boolean fetchStone4Fragment(EventInstanceManager eim, Character leader,
                                               List<Character> workers, MapleMap map,
                                               Map<Integer, Integer> dropClaims,
                                               long deadline, BotTaskMode.Lease lease) {
        Character fetcher = null;
        for (Character worker : workers) {
            if (worker != null && worker.isAlive() && worker.getMap() == map) {
                fetcher = worker;
                break;
            }
        }
        if (fetcher == null) {
            return false;
        }
        final Character bot = fetcher;
        ExecutorServiceManager.runAsync(() -> {
            try {
                runStone4Fetch(eim, leader, bot, map, dropClaims, workers, deadline, lease);
            } finally {
                STONE4_FETCH_IN_PROGRESS.set(false);
            }
        });
        return true;
    }

    private static boolean useSealedChutePortal(EventInstanceManager eim, Character bot, MapleMap map,
                                                long deadline, BotTaskMode.Lease lease) {
        if (bot == null || !bot.isAlive() || bot.getMap() != map) {
            return false;
        }
        Point before = bot.getPosition();
        if (before != null && before.y <= OrbisStage5Plan.SEALED_CHUTE_PASSED_Y) {
            return true;
        }
        Portal portal = map.getPortal(OrbisStage5Plan.SEALED_CHUTE_PORTAL_NAME);
        if (portal == null || portal.getPosition() == null) {
            log.info("[nvshen] stone4-chute-portal-missing name={} map={}",
                    OrbisStage5Plan.SEALED_CHUTE_PORTAL_NAME, map.getId());
            return false;
        }
        long portalDeadline = Math.min(deadline, System.currentTimeMillis()
                + OrbisStage5Plan.SEALED_CHUTE_APPROACH_BUDGET_MS);
        boolean entered = false;
        boolean moved = false;
        for (int attempt = 1; attempt <= OrbisStage5Plan.SEALED_CHUTE_PRECISE_ATTEMPTS; attempt++) {
            if (!isOnSealedChutePortal(bot, portal.getPosition())) {
                LudiStageTaskSupport.MoveResult approach = LudiStageTaskSupport.moveToStableSurfaceResult(
                        null, bot, map, portal.getPosition(), portalDeadline, lease, true);
                if (approach != LudiStageTaskSupport.MoveResult.ARRIVED) {
                    log.info("[nvshen] stone4-chute-approach-failed bot={} portal={} result={} attempt={}/{} pos={}",
                            bot.getId(), portal.getPosition(), approach, attempt,
                            OrbisStage5Plan.SEALED_CHUTE_PRECISE_ATTEMPTS, bot.getPosition());
                    break;
                }
            }
            if (!standOnSealedChutePortal(bot, map, portal.getPosition(), portalDeadline)) {
                log.info("[nvshen] stone4-chute-approach-off bot={} portal={} attempt={}/{} pos={}",
                        bot.getId(), portal.getPosition(), attempt,
                        OrbisStage5Plan.SEALED_CHUTE_PRECISE_ATTEMPTS, bot.getPosition());
                continue;
            }
            if (!OrbisPqTask.sleepQuiet(OrbisStage5Plan.SEALED_CHUTE_SETTLE_MS)) {
                return false;
            }
            final Portal picked = portal;
            entered = BotMapChangeLifecycle.changeMapWithinTask(bot, eim, map,
                    () -> GCMovement.enterPortal(bot, picked));
            Point after = bot.getPosition();
            moved = entered && after != null && after.y <= OrbisStage5Plan.SEALED_CHUTE_PASSED_Y;
            if (moved) {
                break;
            }
            log.info("[nvshen] stone4-chute-portal-no-move bot={} portal={} attempt={} pos={}",
                    bot.getId(), picked.getName(), attempt, after);
        }
        Point after = bot.getPosition();
        log.info("[nvshen] stone4-chute-portal bot={} portal={} from={} to={} attempts<={} moved={}",
                bot.getId(), portal.getName(), before, after,
                OrbisStage5Plan.SEALED_CHUTE_PRECISE_ATTEMPTS, moved);
        return moved;
    }

    private static boolean isOnSealedChutePortal(Character bot, Point portalPos) {
        Point pos = bot == null ? null : bot.getPosition();
        return pos != null && portalPos != null
                && Math.abs(pos.x - portalPos.x) <= OrbisStage5Plan.SEALED_CHUTE_ON_TOL_X
                && Math.abs(pos.y - portalPos.y) <= OrbisStage5Plan.SEALED_CHUTE_ON_TOL_Y
                && GCMovement.isStandingStable(bot);
    }

    private static boolean standOnSealedChutePortal(Character bot, MapleMap map, Point portalPos, long deadline) {
        if (!awaitSealedChuteStand(bot, map, portalPos, OrbisStage5Plan.SEALED_CHUTE_HOLD_MS, deadline)) {
            BotMovementState diagSt = GCMovement.getState(bot);
            log.info("[nvshen] stone4-chute-stand-not-reached bot={} portal={} inAir={} climbing={} velY={} pos={}",
                    bot.getId(), portalPos, isSealedChuteAirborne(bot),
                    diagSt != null && diagSt.climbing, GCMovement.velYOf(bot),
                    bot.getPosition());
            return false;
        }
        long standDeadline = Math.min(deadline, System.currentTimeMillis()
                + OrbisStage5Plan.SEALED_CHUTE_HOLD_MS + OrbisStage5Plan.SEALED_CHUTE_HOLD_SLACK_MS);
        long holdSince = 0L;
        while (System.currentTimeMillis() < standDeadline && bot.isAlive() && bot.getMap() == map) {
            if (isOnSealedChutePortal(bot, portalPos)) {
                if (holdSince == 0L) {
                    holdSince = System.currentTimeMillis();
                } else if (System.currentTimeMillis() - holdSince
                        >= OrbisStage5Plan.SEALED_CHUTE_HOLD_MS) {
                    log.info("[nvshen] stone4-chute-portal-stand-ok bot={} portal={} hold={}ms pos={}",
                            bot.getId(), portalPos, OrbisStage5Plan.SEALED_CHUTE_HOLD_MS, bot.getPosition());
                    return true;
                }
            } else {
                if (holdSince != 0L) {
                    log.info("[nvshen] stone4-chute-portal-stand-interrupted bot={} portal={} pos={}",
                            bot.getId(), portalPos, bot.getPosition());
                }
                holdSince = 0L;
            }
            long poll = Math.min(OrbisPqPlan.CLOUD_LOOT_POLL_MS,
                    Math.max(1L, OrbisStage5Plan.SEALED_CHUTE_HOLD_MS));
            if (!OrbisPqTask.sleepQuiet(poll)) {
                return false;
            }
        }
        return false;
    }

    private static boolean awaitSealedChuteStand(Character bot, MapleMap map, Point portalPos,
                                                 long holdMs, long deadline) {
        long standDeadline = Math.min(deadline,
                System.currentTimeMillis() + holdMs + OrbisStage5Plan.SEALED_CHUTE_HOLD_SLACK_MS);
        long stableSince = 0L;
        while (System.currentTimeMillis() < standDeadline && bot.isAlive() && bot.getMap() == map) {
            if (isOnSealedChutePortal(bot, portalPos)) {
                if (stableSince == 0L) {
                    stableSince = System.currentTimeMillis();
                } else if (System.currentTimeMillis() - stableSince >= holdMs) {
                    return true;
                }
            } else {
                stableSince = 0L;
            }
            long poll = Math.min(OrbisPqPlan.CLOUD_LOOT_POLL_MS, Math.max(1L, holdMs));
            if (!OrbisPqTask.sleepQuiet(poll)) {
                return false;
            }
        }
        return false;
    }

    private static boolean isSealedChuteAirborne(Character bot) {
        BotMovementState state = GCMovement.getState(bot);
        return state != null && (state.inAir || state.climbing);
    }

    private static void runStone4Fetch(EventInstanceManager eim, Character leader, Character fetcher,
                                       MapleMap map, Map<Integer, Integer> dropClaims,
                                       List<Character> workers,
                                       long deadline, BotTaskMode.Lease lease) {
        try {
            if (!useSealedChutePortal(eim, fetcher, map, deadline, lease)) {
                log.info("[nvshen] stone4-route-aborted bot={} reason=chute-portal pos={}",
                        fetcher.getId(), fetcher.getPosition());
                return;
            }
            for (Point waypoint : OrbisStage5Plan.SEALED_STONE4_ROUTE) {
                long segDeadline = Math.min(deadline, System.currentTimeMillis()
                        + OrbisStage5Plan.SEALED_WAYPOINT_BUDGET_MS);
                LudiStageTaskSupport.MoveResult seg = LudiStageTaskSupport.moveToStableSurfaceResult(
                        null, fetcher, map, waypoint, segDeadline, lease);
                if (seg != LudiStageTaskSupport.MoveResult.ARRIVED) {
                    log.info("[nvshen] stone4-route-failed bot={} waypoint={} result={} pos={}",
                            fetcher.getId(), waypoint, seg, fetcher.getPosition());
                    return;
                }
            }
            long standDeadline = Math.min(deadline, System.currentTimeMillis()
                    + OrbisStage5Plan.SEALED_SETTLE_BUDGET_MS);
            LudiStageTaskSupport.MoveResult arrive = LudiStageTaskSupport.moveToStableSurfaceResult(
                    null, fetcher, map, OrbisStage5Plan.SEALED_STONE4_STAND, standDeadline, lease);
            if (arrive != LudiStageTaskSupport.MoveResult.ARRIVED) {
                log.info("[nvshen] stone4-stand-failed bot={} result={} pos={}",
                        fetcher.getId(), arrive, fetcher.getPosition());
                return;
            }
            Reactor stone4 = map.getReactorByName("stone4");
            if (stone4 != null && stone4.getState() < OrbisPqPlan.STONE4_TERMINAL_STATE) {
                OrbisPqTask.hitReactorUntilDead(fetcher, map, stone4,
                        OrbisPqPlan.STONE4_TERMINAL_STATE, OrbisPqPlan.STONE4_MAX_HITS);
            }
            long pickupDeadline = Math.min(deadline, System.currentTimeMillis() + 20_000L);
            while (System.currentTimeMillis() < pickupDeadline
                    && OrbisPqTask.canContinue(eim, leader, deadline, lease)
                    && fetcher.getMap() == map) {
                if (fetcher.getItemQuantity(OrbisStage5Plan.FRAG_4, false) > 0) {
                    OrbisPqTask.handoffToLeader(leader, fetcher, map, OrbisStage5Plan.FRAG_4, deadline, lease);
                    return;
                }
                fragmentSweepOne(fetcher, map, dropClaims, workers, OrbisStage5Plan.FRAG_4);
                if (!OrbisPqTask.sleepQuiet(OrbisPqPlan.CLOUD_LOOT_POLL_MS)) {
                    return;
                }
            }
            log.info("[nvshen] stone4-pickup-timeout bot={} held={}",
                    fetcher.getId(), fetcher.getItemQuantity(OrbisStage5Plan.FRAG_4, false));
        } catch (RuntimeException error) {
            log.warn("[nvshen] stone4-fetch failed bot={} err={}",
                    fetcher.getId(), error.toString());
        }
    }

    private static boolean fragmentSweepOne(Character worker, MapleMap map,
                                            Map<Integer, Integer> dropClaims,
                                            List<Character> workers, int itemId) {
        return OrbisPqTask.priorityPickup(worker, map, itemId, dropClaims, workers);
    }

    private static Point sealedStandPoint(MapleMap map, Rectangle area, int areaIndex) {
        int midX = area.x + area.width / 2;
        Integer lowestFootY = null;
        for (int y = area.y; y <= area.y + area.height; y += 8) {
            Point foot = map.getPointBelow(new Point(midX, y));
            if (foot != null && foot.x >= area.x && foot.x <= area.x + area.width
                    && foot.y >= area.y && foot.y <= area.y + area.height) {
                if (lowestFootY == null || foot.y >= lowestFootY) {
                    lowestFootY = foot.y;
                }
            }
        }
        if (lowestFootY != null) {
            return new Point(midX, lowestFootY);
        }
        List<Point> baseline = OrbisStage5Plan.SEALED_STAND_POINTS;
        if (areaIndex >= 0 && areaIndex < baseline.size()) {
            return baseline.get(areaIndex);
        }
        return new Point(midX, area.y + area.height / 2);
    }

    private static boolean settleSealedBot(EventInstanceManager eim, Character bot, MapleMap map, Rectangle area,
                                           Point stand, int areaIndex, long deadline, BotTaskMode.Lease lease) {
        if (bot == null || !bot.isAlive() || bot.getMap() != map) {
            return false;
        }
        if (OrbisPqTask.near(bot, stand.x, stand.y, OrbisPqPlan.ARRIVE_X, OrbisPqPlan.ARRIVE_Y)
                && OrbisPqTask.insideArea(bot, area) && GCMovement.isStableForAttack(bot)) {
            return true;
        }
        Point pos = bot.getPosition();
        if (pos == null || pos.y > OrbisStage5Plan.SEALED_CLIMB_WAYPOINT.y + OrbisPqPlan.ARRIVE_Y * 3) {
            long wpDeadline = Math.min(deadline, System.currentTimeMillis()
                    + OrbisStage5Plan.SEALED_WAYPOINT_BUDGET_MS);
            LudiStageTaskSupport.MoveResult wpMove = LudiStageTaskSupport.moveToStableSurfaceResult(
                    null, bot, map, OrbisStage5Plan.SEALED_CLIMB_WAYPOINT, wpDeadline, lease);
            if (wpMove != LudiStageTaskSupport.MoveResult.ARRIVED) {
                log.info("[nvshen] sealed-waypoint-failed bot={} waypoint={} result={} pos={}",
                        bot.getId(), OrbisStage5Plan.SEALED_CLIMB_WAYPOINT, wpMove, bot.getPosition());
                return false;
            }
            log.info("[nvshen] sealed-waypoint-reached bot={} pos={}", bot.getId(), bot.getPosition());
        }
        boolean throughPortal = useSealedChutePortal(eim, bot, map, deadline, lease);
        if (!throughPortal) {
            log.info("[nvshen] sealed-chute-portal-blocked bot={} area={} pos={}",
                    bot.getId(), areaIndex, bot.getPosition());
        } else if (areaIndex == OrbisStage5Plan.SEALED_MIDDLE_AREA_INDEX) {
            return jumpToSealedMiddleFromUpperStep(bot, map, area, stand, deadline, lease);
        } else {
            long descendDeadline = Math.min(deadline, System.currentTimeMillis()
                    + OrbisStage5Plan.SEALED_DESCEND_BUDGET_MS);
            LudiStageTaskSupport.MoveResult down = LudiStageTaskSupport.moveToStableSurfaceResult(
                    null, bot, map, stand, descendDeadline, lease);
            boolean landed = down == LudiStageTaskSupport.MoveResult.ARRIVED
                    && OrbisPqTask.near(bot, stand.x, stand.y, OrbisPqPlan.ARRIVE_X, OrbisPqPlan.ARRIVE_Y)
                    && OrbisPqTask.insideArea(bot, area) && onSealedSurface(bot, area, stand)
                    && GCMovement.isStableForAttack(bot);
            log.info("[nvshen] sealed-descend bot={} area={} stand=({},{}) result={} pos={} landed={}",
                    bot.getId(), areaIndex, stand.x, stand.y, down, bot.getPosition(), landed);
            if (landed) {
                return true;
            }
            if (dropDownFromUpperStep(bot, map, area, stand, deadline, lease)) {
                return true;
            }
        }
        if (areaIndex == OrbisStage5Plan.SEALED_MIDDLE_AREA_INDEX) {
            return hopToSealedMiddlePlatform(eim, bot, map, area, stand, deadline, lease);
        }
        long standDeadline = Math.min(deadline, System.currentTimeMillis()
                + OrbisStage5Plan.SEALED_SETTLE_BUDGET_MS);
        LudiStageTaskSupport.MoveResult move = LudiStageTaskSupport.moveToStableSurfaceResult(
                null, bot, map, stand, standDeadline, lease);
        if (move != LudiStageTaskSupport.MoveResult.ARRIVED) {
            log.info("[nvshen] sealed-stand-failed bot={} stand=({},{}) result={} pos={}",
                    bot.getId(), stand.x, stand.y, move, bot.getPosition());
            return false;
        }
        return OrbisPqTask.near(bot, stand.x, stand.y, OrbisPqPlan.ARRIVE_X, OrbisPqPlan.ARRIVE_Y)
                && OrbisPqTask.insideArea(bot, area) && GCMovement.isStableForAttack(bot);
    }

    private static boolean dropDownFromUpperStep(Character bot, MapleMap map, Rectangle area, Point stand,
                                                 long deadline, BotTaskMode.Lease lease) {
        if (bot == null || !bot.isAlive() || bot.getMap() != map) {
            return false;
        }
        Point pos = bot.getPosition();
        if (pos == null || stand.y <= pos.y) {
            return false;
        }
        Point under = map.getPointBelow(new Point(stand.x, pos.y - 1));
        if (under == null || Math.abs(under.y - pos.y) > OrbisPqPlan.ARRIVE_Y) {
            return false;
        }
        if (Math.abs(pos.x - stand.x) > OrbisPqPlan.ARRIVE_X) {
            long alignDeadline = Math.min(deadline, System.currentTimeMillis()
                    + OrbisStage5Plan.SEALED_DESCEND_ALIGN_BUDGET_MS);
            LudiStageTaskSupport.MoveResult align = LudiStageTaskSupport.moveToStableSurfaceResult(
                    null, bot, map, new Point(stand.x, pos.y), alignDeadline, lease);
            if (align != LudiStageTaskSupport.MoveResult.ARRIVED) {
                log.info("[nvshen] sealed-descend-align-failed bot={} stand=({},{}) result={} pos={}",
                        bot.getId(), stand.x, stand.y, align, bot.getPosition());
                return false;
            }
        }
        for (int attempt = 1; attempt <= OrbisStage5Plan.SEALED_DESCEND_DROP_ATTEMPTS; attempt++) {
            if (!bot.isAlive() || bot.getMap() != map) {
                return false;
            }
            if (!GCMovement.dropThroughFloor(bot)) {
                break;
            }
            if (!OrbisPqTask.sleepQuiet(OrbisStage5Plan.SEALED_DESCEND_LAND_MS)) {
                return false;
            }
            boolean landed = OrbisPqTask.insideArea(bot, area) && onSealedSurface(bot, area, stand)
                    && GCMovement.isStableForAttack(bot);
            log.info("[nvshen] sealed-descend-drop bot={} attempt={} stand=({},{}) pos={} landed={}",
                    bot.getId(), attempt, stand.x, stand.y, bot.getPosition(), landed);
            if (landed) {
                return true;
            }
        }
        return false;
    }

    private static boolean inSealedUpperBand(Character bot) {
        Point p = bot == null ? null : bot.getPosition();
        return p != null && Math.abs(p.y - OrbisStage5Plan.SEALED_UPPER_STEP_POINT.y)
                <= OrbisStage5Plan.SEALED_UPPER_STEP_ALIGN_BAND_Y;
    }

    private static boolean onSealedUpperStep(Character bot) {
        Point p = bot == null ? null : bot.getPosition();
        return p != null
                && Math.abs(p.y - OrbisStage5Plan.SEALED_UPPER_STEP_POINT.y)
                        <= OrbisStage5Plan.SEALED_UPPER_STEP_ALIGN_TOL_Y
                && p.x >= OrbisStage5Plan.SEALED_UPPER_STEP_EDGE_X - OrbisPqPlan.ARRIVE_X
                && p.x <= OrbisStage5Plan.SEALED_UPPER_STEP_RIGHT_X;
    }

    private static boolean hopToSealedMiddlePlatform(EventInstanceManager eim, Character bot, MapleMap map,
                                                     Rectangle area, Point stand, long deadline,
                                                     BotTaskMode.Lease lease) {
        if (bot == null || !bot.isAlive() || bot.getMap() != map) {
            return false;
        }
        Point start = bot.getPosition();
        if (start == null || start.y > OrbisStage5Plan.SEALED_CLIMB_WAYPOINT.y + OrbisPqPlan.ARRIVE_Y * 3) {
            long wpDeadline = Math.min(deadline, System.currentTimeMillis()
                    + OrbisStage5Plan.SEALED_WAYPOINT_BUDGET_MS);
            LudiStageTaskSupport.MoveResult wpMove = LudiStageTaskSupport.moveToStableSurfaceResult(
                    null, bot, map, OrbisStage5Plan.SEALED_CLIMB_WAYPOINT, wpDeadline, lease);
            if (wpMove != LudiStageTaskSupport.MoveResult.ARRIVED) {
                log.info("[nvshen] sealed-mid-climb-failed bot={} waypoint={} result={} pos={}",
                        bot.getId(), OrbisStage5Plan.SEALED_CLIMB_WAYPOINT, wpMove, bot.getPosition());
                return false;
            }
            log.info("[nvshen] sealed-waypoint-reached bot={} pos={}", bot.getId(), bot.getPosition());
        }
        if (!useSealedChutePortal(eim, bot, map, deadline, lease)) {
            log.info("[nvshen] sealed-chute-portal-blocked bot={} area={} pos={}",
                    bot.getId(), OrbisStage5Plan.SEALED_MIDDLE_AREA_INDEX, bot.getPosition());
            return false;
        }
        return jumpToSealedMiddleFromUpperStep(bot, map, area, stand, deadline, lease);
    }

    private static boolean jumpToSealedMiddleFromUpperStep(Character bot, MapleMap map, Rectangle area,
                                                           Point stand, long deadline,
                                                           BotTaskMode.Lease lease) {
        if (bot == null || !bot.isAlive() || bot.getMap() != map) {
            return false;
        }
        if (!inSealedUpperBand(bot)) {
            if (BotLogThrottle.due("sealed-upperstep-off-step-" + bot.getId())) {
                log.info("[nvshen] sealed-upperstep-off-step bot={} pos={}", bot.getId(), bot.getPosition());
            }
            return false;
        }
        for (int launchX : OrbisStage5Plan.SEALED_MIDDLE_LAUNCH_X) {
            if (!onSealedUpperStep(bot) && !recoverToSealedUpperStep(bot, map, area, stand, deadline, lease)) {
                return false;
            }
            if (!alignOnSealedUpperStep(bot, map, launchX, deadline, lease)) {
                return false;
            }
            for (int attempt = 1; attempt <= OrbisStage5Plan.SEALED_MIDDLE_JUMP_ATTEMPTS; attempt++) {
                if (!bot.isAlive() || bot.getMap() != map) {
                    return false;
                }
                if (!onSealedUpperStep(bot)) {
                    break;
                }
                GCMovement.jumpToward(bot, -1);
                if (!OrbisPqTask.sleepQuiet(OrbisStage5Plan.SEALED_MIDDLE_LAND_MS)) {
                    return false;
                }
                boolean landedOnMiddle = OrbisPqTask.insideArea(bot, area) && onSealedSurface(bot, area, stand);
                log.info("[nvshen] sealed-upperstep-jump bot={} launchX={} attempt={} pos={} landed={}",
                        bot.getId(), launchX, attempt, bot.getPosition(), landedOnMiddle);
                if (landedOnMiddle) {
                    return true;
                }
                if (!inSealedUpperBand(bot)) {
                    return false;
                }
            }
        }
        return false;
    }

    private static boolean recoverToSealedUpperStep(Character bot, MapleMap map, Rectangle area, Point stand,
                                                    long deadline, BotTaskMode.Lease lease) {
        long recoverDeadline = Math.min(deadline, System.currentTimeMillis()
                + OrbisStage5Plan.SEALED_MIDDLE_LAUNCH_BUDGET_MS);
        while (System.currentTimeMillis() < recoverDeadline && bot.isAlive() && bot.getMap() == map) {
            Point p = bot.getPosition();
            if (p == null) {
                return false;
            }
            if (onSealedUpperStep(bot)) {
                GCMovement.stop(bot);
                log.info("[nvshen] sealed-upperstep-recovered bot={} pos={}", bot.getId(), p);
                return true;
            }
            if (OrbisPqTask.insideArea(bot, area) && onSealedSurface(bot, area, stand)) {
                GCMovement.stop(bot);
                log.info("[nvshen] sealed-upperstep-recovered bot={} via=middle pos={}", bot.getId(), p);
                return true;
            }
            if (!inSealedUpperBand(bot)) {
                return false;
            }
            GCMovement.move(bot, OrbisStage5Plan.SEALED_UPPER_STEP_RIGHT_X, p.y);
            if (!OrbisPqTask.sleepQuiet(OrbisPqPlan.CLOUD_LOOT_POLL_MS)) {
                return false;
            }
        }
        return false;
    }

    private static boolean alignOnSealedUpperStep(Character bot, MapleMap map, int launchX,
                                                  long deadline, BotTaskMode.Lease lease) {
        long alignDeadline = Math.min(deadline, System.currentTimeMillis()
                + OrbisStage5Plan.SEALED_MIDDLE_LAUNCH_BUDGET_MS);
        int bestX = Integer.MAX_VALUE;
        int stalledTicks = 0;
        while (System.currentTimeMillis() < alignDeadline && bot.isAlive() && bot.getMap() == map) {
            Point p = bot.getPosition();
            if (p == null) {
                return false;
            }
            if (!inSealedUpperBand(bot)) {
                log.info("[nvshen] sealed-upperstep-align-fell bot={} launchX={} pos={}",
                        bot.getId(), launchX, p);
                GCMovement.stop(bot);
                return false;
            }
            if (onSealedUpperStep(bot)
                    && Math.abs(p.x - launchX) <= OrbisStage5Plan.SEALED_UPPER_STEP_ALIGN_TOL_X) {
                GCMovement.stop(bot);
                log.info("[nvshen] sealed-mid-align bot={} launchX={} x={} pos={}",
                        bot.getId(), launchX, p.x, p);
                return true;
            }
            if (p.x < bestX) {
                bestX = p.x;
                stalledTicks = 0;
            } else {
                stalledTicks++;
            }
            if (stalledTicks >= OrbisStage5Plan.SEALED_UPPER_STEP_ALIGN_STALL_TICKS
                    && onSealedUpperStep(bot)
                    && p.x <= launchX + OrbisStage5Plan.SEALED_UPPER_STEP_ALIGN_TOL_X) {
                GCMovement.stop(bot);
                log.info("[nvshen] sealed-mid-align-edge bot={} launchX={} x={} pos={}",
                        bot.getId(), launchX, p.x, p);
                return true;
            }
            GCMovement.move(bot, launchX, OrbisStage5Plan.SEALED_UPPER_STEP_POINT.y);
            if (!OrbisPqTask.sleepQuiet(OrbisPqPlan.CLOUD_LOOT_POLL_MS)) {
                return false;
            }
        }
        return false;
    }

    /**
     * 把「跟着队长进房」的跟随会话全部摘掉。
     *
     * <p>{@link GCMovement#stop} 在任务租约内不会取消跟随（给跨图赶路留的口子），
     * 而封印房要的是精确站位，跟着队长走只会把人拖到平台上、把人数校验顶掉。
     * 幂等：只有在跟随中才调取消，每轮循环都可以无脑调一次。
     */
    private static void releaseSealedFollows(List<Character> pool) {
        if (pool == null) {
            return;
        }
        for (Character bot : pool) {
            if (bot != null && GCMovement.isFollowing(bot)) {
                GCMovement.cancelFollow(bot);
            }
        }
    }

    /**
     * 没有座位的机器人：赶出所有平台区域，挪到下层待命点。
     *
     * <p>还留在房内（而不是赶回上一张图）是有意为之——座位台上的机器人万一掉线/阵亡，
     * 下一轮 {@code sealedPlatformPlan} 会直接把它顶上；队长换图时也会被
     * {@code ensureWorkersOnLeaderMap} 一起搬走。
     */
    private static void parkSealedExtras(MapleMap map, List<Character> pool, List<Character> assigned,
                                         List<Rectangle> areas, int quota) {
        if (map == null || pool == null || pool.isEmpty()) {
            return;
        }
        Set<Integer> seated = new HashSet<>();
        if (assigned != null) {
            for (Character bot : assigned) {
                if (bot != null) {
                    seated.add(bot.getId());
                }
            }
        }
        Point park = sealedParkPoint(map, areas);
        int extras = 0;
        int insideAreas = 0;
        int moved = 0;
        for (Character bot : pool) {
            if (bot == null || seated.contains(bot.getId())) {
                continue;
            }
            extras++;
            Point pos = bot.getPosition();
            if (pos == null) {
                continue;
            }
            if (insideAnySealedArea(pos, areas)) {
                insideAreas++;
                GCMovement.move(bot, park.x, park.y);
                moved++;
                continue;
            }
            if (Math.abs(pos.x - park.x) <= OrbisPqPlan.ARRIVE_X
                    && Math.abs(pos.y - park.y) <= OrbisPqPlan.ARRIVE_Y * 2) {
                GCMovement.stop(bot);
            }
        }
        if ((moved > 0 || insideAreas > 0) && BotLogThrottle.due("sealed-extras-" + map.getId())) {
            log.info("[nvshen] sealed-extras quota={} seats={} extras={} insideAreas={} movedToPark={} "
                            + "park=({},{})",
                    quota, seated.size(), extras, insideAreas, moved, park.x, park.y);
        }
    }

    /**
     * 平台外的待命点：优先用下层集结点（溜槽口下方），它落在任何平台区域里时退到地图出生传送门，
     * 两者都不行就退回集结点（至少不会主动把人往平台里赶）。
     */
    private static Point sealedParkPoint(MapleMap map, List<Rectangle> areas) {
        Point waypoint = OrbisStage5Plan.SEALED_CLIMB_WAYPOINT;
        if (!insideAnySealedArea(waypoint, areas)) {
            return waypoint;
        }
        Portal spawn = map == null ? null : map.getPortal(0);
        Point spawnPos = spawn == null ? null : spawn.getPosition();
        if (spawnPos != null && !insideAnySealedArea(spawnPos, areas)) {
            log.info("[nvshen] sealed-park-point fallback=spawn pos={}（集结点在平台区域内）", spawnPos);
            return spawnPos;
        }
        log.info("[nvshen] sealed-park-point fallback=waypoint pos={}（集结点与出生点都在平台区域内）",
                waypoint);
        return waypoint;
    }

    private static boolean insideAnySealedArea(Point p, List<Rectangle> areas) {
        if (p == null || areas == null) {
            return false;
        }
        for (Rectangle area : areas) {
            if (area != null && area.contains(p)) {
                return true;
            }
        }
        return false;
    }

    private static int targetsNeeded(int[] targets) {
        int total = 0;
        for (int t : targets) {
            total += Math.max(0, t);
        }
        return total;
    }}
