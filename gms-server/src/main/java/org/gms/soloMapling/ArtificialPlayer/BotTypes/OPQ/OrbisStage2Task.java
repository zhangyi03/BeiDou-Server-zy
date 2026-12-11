package org.gms.soloMapling.ArtificialPlayer.BotTypes.OPQ;

import java.awt.Point;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Future;

import org.gms.client.Character;
import org.gms.scripting.event.EventInstanceManager;
import org.gms.server.life.Monster;
import org.gms.server.maps.MapItem;
import org.gms.server.maps.MapObject;
import org.gms.server.maps.MapObjectType;
import org.gms.server.maps.MapleMap;
import org.gms.server.maps.Portal;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.gms.soloMapling.ArtificialPlayer.BotRuntime.BotMapChangeLifecycle;
import org.gms.soloMapling.ArtificialPlayer.BotRuntime.BotTaskMode;
import org.gms.soloMapling.ArtificialPlayer.BotTypes.LudiPQ.LudiStageTaskSupport;
import org.gms.soloMapling.ArtificialPlayer.GCMoveSystem.GCMovement;
import org.gms.soloMapling.server.ExecutorServiceManager;

public final class OrbisStage2Task {

    private static final Logger log = LoggerFactory.getLogger(OrbisStage2Task.class);

    private static final String DONE_REMINDER =
            "@nvshen 走道 30 个小碎片已凑齐——请队长与易克对话换取第一块雕像碎片！";
    private static final String TAG = "s30";

    private OrbisStage2Task() {
    }

    public static void run(EventInstanceManager eim, Character leader, List<Character> workers,
                           BotTaskMode.Lease lease, long deadline) throws InterruptedException {
        OrbisReturnGate.clear(OrbisReturnGate.WALK_RETURN);
        collectSmallFrags(eim, leader, workers, lease, deadline, OrbisStage2Plan.MAP_ID,
                OrbisPqPlan.SMALL_FRAG_WALK, OrbisStage2Plan.WALK_SMALL_NEEDED,
                OrbisPqPlan.WALK_OUT_PORTAL, TAG, DONE_REMINDER);
    }

    private static void collectSmallFrags(EventInstanceManager eim, Character leader, List<Character> workers,
                                          BotTaskMode.Lease lease, long deadline, int zoneMapId, int itemId,
                                          int needed, Point outPortal, String tag, String reminder)
            throws InterruptedException {
        MapleMap map = leader.getMap();
        OrbisPqTask.arm(workers, List.of(itemId));
        Map<Integer, Integer> dropClaims = new HashMap<>();
        Set<Integer> delivering = new HashSet<>();
        Map<Integer, OrbisStage2Plan.WalkStation> stations = assignWalkPortals(workers, map);
        Map<Integer, Integer> mobBind = bindMobsByPortalRegion(workers, map, stations);
        Map<Integer, OrbisPqPlan.PlatformLeash> stationLeashes = new HashMap<>();
        stations.forEach((botId, station) -> {
            OrbisPqPlan.PlatformLeash leash = platformLeash(map, station);
            if (leash != null) {
                stationLeashes.put(botId, leash);
            }
        });
        OrbisStage2Plan.WalkStation playerStation;
        OrbisPqPlan.PlatformLeash playerLeash;
        Point playerTrg = OrbisStage2Plan.WALK_PORTALS.get(OrbisStage2Plan.WALK_PORTAL_PLAYER_INDEX);
        Point playerLand = walkPortalLanding(map, OrbisPqTask.findPortalAt(map, playerTrg));
        int playerRegion = playerLand == null ? -1 : GCMovement.regionIdAt(map, playerLand.x, playerLand.y);
        playerStation = new OrbisStage2Plan.WalkStation(playerTrg, playerLand, playerRegion);
        playerLeash = platformLeash(map, playerStation);
        Set<Integer> takeoverBots = new HashSet<>();
        Point takeoverTrg = OrbisStage2Plan.WALK_PORTALS_FOR_BOTS.get(OrbisStage2Plan.WALK_TAKEOVER_SLOT_INDEX);
        stations.forEach((botId, st) -> {
            if (st != null && st.trigger() != null && st.trigger().equals(takeoverTrg)) {
                takeoverBots.add(botId);
            }
        });
        log.info("[nvshen] walk-takeover-plan slot={} takeoverTrg=({},{}) bots={} playerTrg=({},{}) "
                        + "playerLand=({},{}) playerRegion={} playerLeash={}",
                OrbisStage2Plan.WALK_TAKEOVER_SLOT_INDEX, takeoverTrg.x, takeoverTrg.y, takeoverBots,
                playerTrg.x, playerTrg.y, playerLand == null ? -1 : playerLand.x,
                playerLand == null ? -1 : playerLand.y, playerRegion,
                playerLeash == null ? null : playerLeash.regionId());
        Map<Integer, Integer> walkTakeoverFails = new HashMap<>();
        Set<Integer> walkTakeoverSkipped = new HashSet<>();
        long takeoverBlockedAt = 0L;
        int[] platformExpected = new int[workers.size()];
        for (Integer owner : mobBind.values()) {
            if (owner != null && owner >= 0 && owner < platformExpected.length) {
                platformExpected[owner]++;
            }
        }
        if (!workers.isEmpty()) {
            StringBuilder planSb = new StringBuilder();
            int plannedMobs = 0;
            for (int wi = 0; wi < workers.size(); wi++) {
                OrbisStage2Plan.WalkStation st = stations.get(workers.get(wi).getId());
                plannedMobs += platformExpected[wi];
                planSb.append(workers.get(wi).getId()).append(':').append(platformExpected[wi]).append(',');
                log.info("[nvshen] walk-platform-plan bot={} region={} mobs={} trigger={}",
                        workers.get(wi).getId(), st == null ? -1 : st.regionId(),
                        platformExpected[wi], st == null ? null : st.trigger());
                if (st != null && platformExpected[wi] == 0) {
                    log.warn("[nvshen] walk-platform-nospawn bot={} region={} — 本平台没刷出怪"
                                    + "（少刷？该平台不派机器人也会在清空判定里如实标 0）",
                            workers.get(wi).getId(), st.regionId());
                }
            }
            eim.setProperty("walkPlatformPlan", planSb.toString());
            log.info("[nvshen] walk-platform-plan-total bots={} mobs={} playerPlatformPortal={}",
                    workers.size(), plannedMobs, playerTrg);
        }
        Map<Integer, Future<Boolean>> portalFlights = new HashMap<>();
        Set<Integer> everOnStation = new HashSet<>();
        Set<Integer> clearedLogged = new HashSet<>();
        boolean bindLogged = false;
        boolean shortfallLogged = false;
        Set<Integer> shortfallOffloaded = new HashSet<>();
        Set<Integer> leashTakenOver = new HashSet<>();
        boolean walkNpcTriggered = false;
        while (OrbisPqTask.canContinueHere(eim, leader, map, deadline, lease)
                && leader.getMapId() == zoneMapId) {
            int leaderHeld = leader.getItemQuantity(itemId, false);
            if (leaderHeld >= needed) {
                OrbisPqTask.remindLeader(eim, leader, tag, reminder);
                if (!walkNpcTriggered) {
                    walkNpcTriggered = true;
                    OrbisPqTask.triggerEventNpcSilent(leader, OrbisStage2Plan.MAP_ID, "walk-reward", "walk");
                    OrbisPqTask.noticeLeader(leader, "[女神之塔] 第2关·走道：已取得第一块雕像碎片。");
                    OrbisPqTask.autoReturnOnce(eim, leader, OrbisReturnGate.WALK_RETURN,
                            OrbisStage2Plan.MAP_ID, OrbisPqPlan.FRAG_1);
                }
                log.info("[nvshen] {}-done leaderHeld>={} -> 结束任务租约与任务态", tag, needed);
                lease.release(workers);
                return;
            }
            int botsHeld = OrbisPqTask.botsHeld(workers, map, itemId);
            boolean poolOverflow = botsHeld >= needed;
            if (!walkTakeoverSkipped.isEmpty() && playerLeash != null
                    && liveMobsOnLeash(map, playerLeash) > 0
                    && botsHeld + leaderHeld < needed) {
                if (takeoverBlockedAt == 0L) {
                    takeoverBlockedAt = System.currentTimeMillis();
                    log.warn("[nvshen] walk-takeover-blocked map={} playerRegion={} playerMobsLeft={} "
                                    + "leaderHeld={} botsHeld={} needed={} graceMs={} -> "
                                    + "接管台已放弃、玩家平台机器人不可达；等待队长人工清理",
                            map.getId(), playerLeash.regionId(), liveMobsOnLeash(map, playerLeash),
                            leaderHeld, botsHeld, needed,
                            OrbisStage2Plan.WALK_TAKEOVER_BLOCKED_GRACE_MS);
                    OrbisPqTask.message(leader, "@nvshen 机器人够不到最后一块平台（下跳接管失败）——"
                            + "请队长手动清掉平台上剩余的怪；"
                            + OrbisStage2Plan.WALK_TAKEOVER_BLOCKED_GRACE_MS / 1000 + " 秒后仍未凑齐将收队。");
                } else if (System.currentTimeMillis() - takeoverBlockedAt
                        >= OrbisStage2Plan.WALK_TAKEOVER_BLOCKED_GRACE_MS) {
                    log.warn("[nvshen] walk-takeover-blocked-timeout map={} leaderHeld={} botsHeld={} "
                                    + "needed={} -> 有界宽限到期，收束本关（不再占住租约）",
                            map.getId(), leaderHeld, botsHeld, needed);
                    OrbisPqTask.message(leader, "@nvshen 等待超时，本关收队；补齐后再 @nvshen 继续。");
                    lease.release(workers);
                    return;
                }
            } else {
                takeoverBlockedAt = 0L;
            }
            if (!bindLogged) {
                StringBuilder quotaSb = new StringBuilder();
                for (int i = 0; i < workers.size(); i++) {
                    quotaSb.append(workers.get(i).getId()).append(':')
                            .append(OrbisStage2Plan.walkFragQuotaFor(workers.size(), needed, i)).append(',');
                }
                eim.setProperty("walkFragQuota", quotaSb.toString());
                log.info("[nvshen] walk-bind mobs={} bind={} quota={}", mobBind.size(), mobBind, quotaSb);
                bindLogged = true;
            }
            boolean anyWork = false;
            for (int wi = 0; wi < workers.size(); wi++) {
                Character worker = workers.get(wi);
                if (!worker.isAlive() || worker.getMap() != map || delivering.contains(worker.getId())) {
                    continue;
                }
                int held = worker.getItemQuantity(itemId, false);
                int quota = OrbisStage2Plan.walkFragQuotaFor(workers.size(), needed, wi);
                OrbisStage2Plan.WalkStation station = stations.get(worker.getId());
                boolean hasGroundDrops;
                if (leashTakenOver.contains(worker.getId())) {
                    hasGroundDrops = false;
                    for (MapObject o : map.getMapObjectsInRange(new Point(0, 0), Double.POSITIVE_INFINITY,
                            List.of(MapObjectType.ITEM))) {
                        if (o instanceof MapItem item && item.getItem() != null
                                && item.getItem().getItemId() == itemId
                                && !OrbisPqTask.isReactorDeliveryDrop(map, item.getPosition(), itemId)) {
                            hasGroundDrops = true;
                            break;
                        }
                    }
                } else {
                    OrbisPqPlan.PlatformLeash curLeash = stationLeashes.get(worker.getId());
                    hasGroundDrops = countDropsOnLeash(map, itemId, curLeash) > 0;
                }
                if (hasGroundDrops) {
                    shortfallOffloaded.remove(worker.getId());
                }
                boolean nothingElseToDo = (station != null
                        && (clearedLogged.contains(worker.getId()) || noLiveBoundMobs(map, mobBind, wi)))
                        && !hasGroundDrops;
                boolean shortfallOffload = nothingElseToDo && held > 0
                        && !shortfallOffloaded.contains(worker.getId());
                boolean playerPlatformDone = playerLeash == null
                        || (liveMobsOnLeash(map, playerLeash) == 0
                        && countDropsOnLeash(map, itemId, playerLeash) == 0);
                boolean takeoverReady = !playerPlatformDone
                        && takeoverBots.contains(worker.getId())
                        && !walkTakeoverSkipped.contains(worker.getId());
                if (takeoverReady) {
                    boolean ownDone = station != null
                            && (clearedLogged.contains(worker.getId()) || noLiveBoundMobs(map, mobBind, wi));
                    OrbisPqPlan.PlatformLeash ownLeashNow = station == null ? null : stationLeashes.get(worker.getId());
                    takeoverReady = ownDone
                            && (ownLeashNow == null || countDropsOnLeash(map, itemId, ownLeashNow) == 0);
                }
                boolean deferTakeoverHandoff = takeoverReady
                        || (leashTakenOver.contains(worker.getId())
                        && !walkTakeoverSkipped.contains(worker.getId())
                        && !playerPlatformDone);
                if (((held >= quota || (poolOverflow && held > 0) || shortfallOffload)
                        && !deferTakeoverHandoff)
                        && delivering.add(worker.getId())) {
                    anyWork = true;
                    final Character w = worker;
                    final boolean shortfallRun = shortfallOffload;
                    ExecutorServiceManager.runAsync(() -> {
                        try {
                            int before = w.getItemQuantity(itemId, false);
                            if (shortfallRun && before > 0) {
                                log.info("[nvshen] walk-shortfall-offload bot={} held={} quota={} "
                                                + "leaderHeld={} -> 台上已无可做之事，把手里的货交回队长"
                                                + "（份额是均分上限，N 台分 23 只怪时拿不满）",
                                        w.getId(), before, quota,
                                        leader.getItemQuantity(itemId, false));
                            }
                            OrbisPqTask.handoffToLeader(leader, w, map, itemId, deadline, lease);
                            if (w.getItemQuantity(itemId, false) > 0
                                    && w.getMap() == map && leader.getMap() == map) {
                                log.info("[nvshen] walk-return-portal-fallback bot={} held={} -> "
                                                + "直接寻路未达队长，改走同图传送门回归腿",
                                        w.getId(), w.getItemQuantity(itemId, false));
                                LudiStageTaskSupport.walkReturnLegThroughPortals(eim, w, leader, map,
                                        deadline, lease, OrbisStage2Plan.WALK_RETURN_PORTAL_MAX_STEPS);
                                OrbisPqTask.handoffToLeader(leader, w, map, itemId, deadline, lease);
                            }
                            if (shortfallRun && w.getItemQuantity(itemId, false) <= 0) {
                                shortfallOffloaded.add(w.getId());
                            }
                        } finally {
                            delivering.remove(w.getId());
                        }
                    });
                    continue;
                }
                if (station != null && !onWalkStation(worker, map, station)) {
                    anyWork = true;
                    Future<Boolean> flight = portalFlights.get(worker.getId());
                    if (flight == null) {
                        if (everOnStation.remove(worker.getId())) {
                            log.info("[nvshen] walk-platform-recall bot={} region={} pos={} "
                                            + "-> 重新走门口回台（掉台兜底）",
                                    worker.getId(), station.regionId(), worker.getPosition());
                        }
                        final Character w = worker;
                        final Point pt = station.trigger();
                        portalFlights.put(worker.getId(), ExecutorServiceManager
                                .getVirtualThreadExecutorService()
                                .submit(() -> goThroughWalkPortal(eim, w, map, pt, deadline, lease)));
                    } else if (flight.isDone()) {
                        portalFlights.remove(worker.getId());
                        boolean up = false;
                        try {
                            up = flight.get();
                        } catch (ExecutionException ex) {
                            log.warn("[nvshen] walk-portal-flight failed bot={} err={}",
                                    worker.getId(), ex.toString());
                        }
                        if (up) {
                            everOnStation.add(worker.getId());
                            log.info("[nvshen] walk-platform-on bot={} region={} pos={}",
                                    worker.getId(), station.regionId(), worker.getPosition());
                        }
                    }
                    continue;
                }
                OrbisPqPlan.PlatformLeash leash = station == null ? null : stationLeashes.get(worker.getId());
                boolean platformCleared = false;
                if (station != null) {
                    if (!clearedLogged.contains(worker.getId()) && noLiveBoundMobs(map, mobBind, wi)) {
                        clearedLogged.add(worker.getId());
                        log.info("[nvshen] walk-platform-clear bot={} region={} expected={} alive=0 "
                                        + "-> 本台被分配的平台已清空（不在平台上转悠，只收本台掉落）",
                                worker.getId(), station.regionId(), platformExpected[wi]);
                    }
                    platformCleared = clearedLogged.contains(worker.getId());
                }
                if (takeoverBots.contains(worker.getId())
                        && !leashTakenOver.contains(worker.getId())
                        && !walkTakeoverSkipped.contains(worker.getId())
                        && !playerPlatformDone
                        && platformCleared && countDropsOnLeash(map, itemId, leash) == 0) {
                    boolean onPlayer = onWalkStation(worker, map, playerStation);
                    boolean arrived = onPlayer
                            || walkDownJumpToPlayerPlatform(worker, map, playerStation, deadline, lease);
                    if (arrived) {
                        leashTakenOver.add(worker.getId());
                        stations.put(worker.getId(), playerStation);
                        if (playerLeash != null) {
                            stationLeashes.put(worker.getId(), playerLeash);
                        }
                        walkTakeoverFails.remove(worker.getId());
                        log.info("[nvshen] walk-takeover-arrive bot={} playerRegion={} pos={} "
                                        + "-> 已{}原玩家平台，接管其清怪拾取（两平台都清完才交接）",
                                worker.getId(),
                                playerStation == null ? -1 : playerStation.regionId(),
                                worker.getPosition(), onPlayer ? "站在" : "下跳到");
                    } else {
                        int fails = walkTakeoverFails.merge(worker.getId(), 1, Integer::sum);
                        if (fails >= OrbisStage2Plan.WALK_TAKEOVER_GIVEUP_FAILS) {
                            walkTakeoverSkipped.add(worker.getId());
                            log.info("[nvshen] walk-takeover-giveup bot={} region={} fails={} — "
                                            + "下跳连续失败 {} 次，放弃接管玩家平台（改走本台先满先交，"
                                            + "玩家平台转由队长的有界宽限窗口处理）",
                                    worker.getId(), station == null ? -1 : station.regionId(), fails,
                                    OrbisStage2Plan.WALK_TAKEOVER_GIVEUP_FAILS);
                        }
                    }
                    anyWork = true;
                    OrbisPqTask.nap(600L, eim);
                    continue;
                }
                if (OrbisPqTask.priorityPickup(worker, map, itemId, dropClaims, workers, leash)) {
                    anyWork = true;
                    if (worker.getItemQuantity(itemId, false) >= quota) {
                        break;
                    }
                    continue;
                }
                Monster target = boundMob(worker, map, mobBind, wi);
                if (target == null) {
                    if (leashTakenOver.contains(worker.getId())) {
                        target = station != null
                                ? OrbisPqTask.nearestHostileOnSameLedge(worker, map)
                                : OrbisPqTask.nearestHostile(worker, map);
                    } else if (!platformCleared) {
                        target = station != null
                                ? OrbisPqTask.nearestHostileOnSameLedge(worker, map)
                                : OrbisPqTask.nearestHostile(worker, map);
                    }
                }
                if (target != null && (leash == null || leash.covers(target.getPosition()))) {
                    anyWork = true;
                    OrbisPqTask.fight(worker, target);
                }
            }
            if (!anyWork) {
                if (botsHeld + leaderHeld < needed && map.countMonsters() == 0 && !shortfallLogged) {
                    shortfallLogged = true;
                    log.warn("[nvshen] {}-shortfall held={}+{} needed={} — 请队长人工检查", tag, leaderHeld,
                            botsHeld, needed);
                }
                OrbisPqTask.nap(600L, eim);
            }
        }
    }

    private static boolean walkDownJumpToPlayerPlatform(Character bot, MapleMap map,
                                                        OrbisStage2Plan.WalkStation playerStation,
                                                        long deadline, BotTaskMode.Lease lease) {
        if (bot == null || !bot.isAlive() || bot.getMap() != map || playerStation == null) {
            return false;
        }
        Point stand = playerStation.landing();
        Point pos = bot.getPosition();
        if (stand == null || pos == null) {
            return false;
        }
        if (stand.y <= pos.y) {
            return false;
        }
        Point under = map.getPointBelow(new Point(stand.x, pos.y - 1));
        if (under == null || Math.abs(under.y - pos.y) > OrbisStage2Plan.WALK_TAKEOVER_ANCHOR_Y_TOL) {
            log.info("[nvshen] walk-downjump-no-anchor bot={} stand=({},{}) pos={} under={}",
                    bot.getId(), stand.x, stand.y, pos, under);
            return false;
        }
        if (Math.abs(pos.x - stand.x) > OrbisPqPlan.ARRIVE_X) {
            long alignDeadline = Math.min(deadline, System.currentTimeMillis()
                    + OrbisStage2Plan.WALK_TAKEOVER_ALIGN_BUDGET_MS);
            LudiStageTaskSupport.MoveResult align = LudiStageTaskSupport.moveToStableSurfaceResult(
                    null, bot, map, new Point(stand.x, pos.y), alignDeadline, lease);
            if (align != LudiStageTaskSupport.MoveResult.ARRIVED) {
                log.info("[nvshen] walk-downjump-align-failed bot={} standX={} result={} pos={}",
                        bot.getId(), stand.x, align, bot.getPosition());
                return false;
            }
        }
        for (int attempt = 1; attempt <= OrbisStage2Plan.WALK_TAKEOVER_DROP_ATTEMPTS; attempt++) {
            if (!bot.isAlive() || bot.getMap() != map) {
                return false;
            }
            if (!GCMovement.dropThroughFloor(bot)) {
                log.info("[nvshen] walk-downjump-rejected bot={} attempt={} pos={}",
                        bot.getId(), attempt, bot.getPosition());
                return false;
            }
            if (!OrbisPqTask.sleepQuiet(OrbisStage2Plan.WALK_TAKEOVER_LAND_MS)) {
                return false;
            }
            boolean landed = onWalkStation(bot, map, playerStation);
            log.info("[nvshen] walk-downjump bot={} attempt={} stand=({},{}) pos={} landed={}",
                    bot.getId(), attempt, stand.x, stand.y, bot.getPosition(), landed);
            if (landed) {
                return true;
            }
        }
        return false;
    }

    private static boolean goThroughWalkPortal(EventInstanceManager eim, Character bot, MapleMap map,
                                              Point portalPos, long deadline, BotTaskMode.Lease lease) {
        if (bot == null || !bot.isAlive() || bot.getMap() != map) {
            return false;
        }
        Point before = bot.getPosition();
        Portal portal = OrbisPqTask.findPortalAt(map, portalPos);
        if (portal == null || portal.getPosition() == null) {
            log.info("[nvshen] walk-portal-missing bot={} pos={} map={}", bot.getId(), portalPos, map.getId());
            return false;
        }
        Point triggerPos = portal.getPosition();
        Point landing = walkPortalLanding(map, portal);
        int landingRegion = landing == null ? -1 : GCMovement.regionIdAt(map, landing.x, landing.y);
        if (alreadyOnLandingSide(map, before, triggerPos, landing, landingRegion)) {
            return true;
        }
        long approachDeadline = Math.min(deadline, System.currentTimeMillis()
                + OrbisStage2Plan.WALK_PORTAL_APPROACH_BUDGET_MS);
        LudiStageTaskSupport.MoveResult approach = LudiStageTaskSupport.moveToStableSurfaceResult(
                null, bot, map, triggerPos, approachDeadline, lease);
        if (approach != LudiStageTaskSupport.MoveResult.ARRIVED) {
            log.info("[nvshen] walk-portal-approach-failed bot={} portal={} result={} pos={}",
                    bot.getId(), triggerPos, approach, bot.getPosition());
            return false;
        }
        if (!OrbisPqTask.sleepQuiet(OrbisStage2Plan.WALK_PORTAL_SETTLE_MS)) {
            return false;
        }
        final Portal picked = portal;
        boolean entered = BotMapChangeLifecycle.changeMapWithinTask(bot, eim, map,
                () -> GCMovement.enterPortal(bot, picked));
        Point after = bot.getPosition();
        boolean moved = entered && after != null
                && (landing != null
                        ? alreadyOnLandingSide(map, after, triggerPos, landing, landingRegion)
                        : after.distanceSq(triggerPos) > 100);
        log.info("[nvshen] walk-portal bot={} portal={} from={} to={} landing={} moved={}",
                bot.getId(), picked.getName(), before, after, landing, moved);
        return moved;
    }

    private static boolean alreadyOnLandingSide(MapleMap map, Point at, Point triggerPos,
                                                Point landing, int landingRegion) {
        if (at == null || landing == null || landingRegion < 0) {
            return false;
        }
        if (GCMovement.regionIdAt(map, at.x, at.y) != landingRegion) {
            return false;
        }
        return at.distance(landing) < at.distance(triggerPos);
    }

    private static Point walkPortalLanding(MapleMap map, Portal portal) {
        if (portal == null || portal.getTarget() == null || portal.getTarget().isEmpty()) {
            return null;
        }
        Portal target = map.getPortal(portal.getTarget());
        return target == null ? null : target.getPosition();
    }

    private static Map<Integer, OrbisStage2Plan.WalkStation> assignWalkPortals(List<Character> workers, MapleMap map) {
        Map<Integer, OrbisStage2Plan.WalkStation> assign = new HashMap<>();
        List<Character> bots = new ArrayList<>();
        for (Character worker : workers) {
            if (worker != null && worker.isAlive() && worker.getMap() == map) {
                bots.add(worker);
            }
        }
        int slots = Math.min(OrbisStage2Plan.WALK_PORTAL_BOTS,
                Math.min(bots.size(), OrbisStage2Plan.WALK_PORTALS_FOR_BOTS.size()));
        for (int i = 0; i < slots; i++) {
            Point triggerPt = OrbisStage2Plan.WALK_PORTALS_FOR_BOTS.get(i);
            Point landing = walkPortalLanding(map, OrbisPqTask.findPortalAt(map, triggerPt));
            int region = landing == null ? -1 : GCMovement.regionIdAt(map, landing.x, landing.y);
            assign.put(bots.get(i).getId(), new OrbisStage2Plan.WalkStation(triggerPt, landing, region));
        }
        StringBuilder sb = new StringBuilder();
        assign.forEach((botId, st) -> sb.append(botId).append("→(").append(st.trigger().x)
                .append(',').append(st.trigger().y).append(")@r").append(st.regionId()).append(' '));
        log.info("[nvshen] walk-portal-assign bots={} slots={} {}", bots.size(), slots, sb);
        return assign;
    }

    private static boolean onWalkStation(Character worker, MapleMap map, OrbisStage2Plan.WalkStation station) {
        Point pos = worker.getPosition();
        if (pos == null || station == null) {
            return false;
        }
        if (station.regionId() >= 0) {
            return GCMovement.regionIdAt(map, pos.x, pos.y) == station.regionId();
        }
        return station.landing() != null
                && pos.distance(station.landing()) <= OrbisStage2Plan.WALK_PORTAL_LANDING_RADIUS;
    }

    private static OrbisPqPlan.PlatformLeash platformLeash(MapleMap map, OrbisStage2Plan.WalkStation station) {
        if (station == null || station.regionId() < 0) {
            return null;
        }
        for (GCMovement.Ledge ledge : GCMovement.walkableLedges(map)) {
            if (ledge.regionId() == station.regionId()) {
                return new OrbisPqPlan.PlatformLeash(station.regionId(), ledge.minX(), ledge.maxX(), ledge.centerY());
            }
        }
        return null;
    }

    private static boolean noLiveBoundMobs(MapleMap map, Map<Integer, Integer> mobBind, int workerIndex) {
        for (Monster mob : map.getAllMonsters()) {
            if (mob != null && mob.isAlive()
                    && mobBind.getOrDefault(mob.getObjectId(), -1) == workerIndex) {
                return false;
            }
        }
        return true;
    }

    private static int countDropsOnLeash(MapleMap map, int itemId, OrbisPqPlan.PlatformLeash leash) {
        int count = 0;
        for (MapObject o : map.getMapObjectsInRange(new Point(0, 0), Double.POSITIVE_INFINITY,
                List.of(MapObjectType.ITEM))) {
            if (o instanceof MapItem item && item.getItem() != null
                    && item.getItem().getItemId() == itemId) {
                Point p = item.getPosition();
                if (p == null || OrbisPqTask.isReactorDeliveryDrop(map, p, itemId)) {
                    continue;
                }
                if (leash == null || leash.covers(p)) {
                    count++;
                }
            }
        }
        return count;
    }

    private static int liveMobsOnLeash(MapleMap map, OrbisPqPlan.PlatformLeash leash) {
        if (leash == null) {
            return 0;
        }
        int count = 0;
        for (Monster mob : map.getAllMonsters()) {
            if (mob != null && mob.isAlive() && mob.getPosition() != null
                    && leash.covers(mob.getPosition())) {
                count++;
            }
        }
        return count;
    }

    private static Map<Integer, Integer> bindMobsByPortalRegion(List<Character> workers, MapleMap map,
                                                                Map<Integer, OrbisStage2Plan.WalkStation> stations) {
        Map<Integer, Integer> workerByRegion = new HashMap<>();
        for (int wi = 0; wi < workers.size(); wi++) {
            Character worker = workers.get(wi);
            if (worker == null) {
                continue;
            }
            OrbisStage2Plan.WalkStation station = stations.get(worker.getId());
            if (station != null && station.regionId() >= 0) {
                workerByRegion.put(station.regionId(), wi);
            }
        }
        Map<Integer, Integer> bind = new HashMap<>();
        for (Monster mob : map.getAllMonsters()) {
            if (mob == null || !mob.isAlive() || mob.getPosition() == null) {
                continue;
            }
            Point p = mob.getPosition();
            Integer wi = workerByRegion.get(GCMovement.regionIdAt(map, p.x, p.y));
            if (wi != null) {
                bind.put(mob.getObjectId(), wi);
            }
        }
        return bind;
    }

    private static Monster boundMob(Character worker, MapleMap map, Map<Integer, Integer> mobBind, int workerIndex) {
        Point wp = worker.getPosition();
        if (wp == null) {
            return null;
        }
        Monster best = null;
        int bestDist = Integer.MAX_VALUE;
        for (Monster mob : map.getAllMonsters()) {
            if (mob == null || !mob.isAlive()) {
                continue;
            }
            Integer owner = mobBind.get(mob.getObjectId());
            if (owner == null || owner != workerIndex) {
                continue;
            }
            Point p = mob.getPosition();
            if (p == null) {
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
}
