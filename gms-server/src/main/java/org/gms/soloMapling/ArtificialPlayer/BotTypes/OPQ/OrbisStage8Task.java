package org.gms.soloMapling.ArtificialPlayer.BotTypes.OPQ;

import java.awt.Point;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;

import org.gms.client.Character;
import org.gms.scripting.event.EventInstanceManager;
import org.gms.server.life.Monster;
import org.gms.server.maps.MapItem;
import org.gms.server.maps.MapObject;
import org.gms.server.maps.MapObjectType;
import org.gms.server.maps.MapleMap;
import org.gms.server.maps.Reactor;
import org.gms.soloMapling.ArtificialPlayer.BotRuntime.BotLogThrottle;
import org.gms.soloMapling.ArtificialPlayer.BotRuntime.BotTaskMode;
import org.gms.soloMapling.ArtificialPlayer.GCMoveSystem.GCMovement;
import org.gms.soloMapling.server.ExecutorServiceManager;

public final class OrbisStage8Task {

    private static final org.slf4j.Logger log = org.slf4j.LoggerFactory.getLogger(OrbisStage8Task.class);

    static void gardenPhase(EventInstanceManager eim, Character leader, List<Character> workers,
                            BotTaskMode.Lease lease, long deadline) throws InterruptedException {
        MapleMap map = leader.getMap();
        OrbisPqTask.arm(workers, List.of(OrbisStage8Plan.SEED_FLOWER, OrbisPqPlan.CHAIN_ITEM,
                OrbisStage8Plan.SEED_LIFE, OrbisPqPlan.LIFE_GRASS));
        Map<Integer, Integer> chainFails = new ConcurrentHashMap<>();
        Set<Integer> busyTargets = ConcurrentHashMap.newKeySet();
        AtomicBoolean summonInflight = new AtomicBoolean(false);
        Map<Integer, Integer> dropClaims = new ConcurrentHashMap<>();
        Map<Integer, Future<Boolean>> inflight = new ConcurrentHashMap<>();
        List<Reactor> allPots = OrbisStage8Plan.stableFlowerPots(map);
        StringBuilder lastPlanSignature = new StringBuilder();
        log.info("[nvshen] garden-pots expected={} seen={} flowerPotOpen={} summonPotsLeft={}",
                OrbisStage8Plan.GARDEN_FLOWER_POT_EXPECTED, allPots.size(),
                OrbisStage8Plan.flowerPotOpen(map), countSummonPots(map));
        String lastProgress = "";
        long lastProgressAt = System.currentTimeMillis();
        int lostItemTries = 0;
        String lastSpiritKey = "";
        int spiritsRespawned = 0;
        int reopenCount = 0;
        long spiritSeenAt = 0L;
        while (OrbisPqTask.canContinueHere(eim, leader, map, deadline, lease)
                && leader.getMapId() == OrbisPqPlan.MAP_GARDEN) {
            if (eim.getIntProperty(OrbisPqPlan.PROP_STG7) == 1) {
                Character holder = OrbisPqTask.firstWithItems(workers, map, OrbisPqPlan.LIFE_GRASS, 1);
                if (holder != null) {
                    OrbisPqTask.handoffToLeader(leader, holder, map, OrbisPqPlan.LIFE_GRASS, deadline, lease);
                }
                if (OrbisPqTask.firstWithItems(workers, map, OrbisPqPlan.LIFE_GRASS, 1) == null
                        && countGroundItem(map, OrbisPqPlan.LIFE_GRASS) > 0) {
                    for (Character picker : OrbisPqTask.aliveOnMap(workers, map)) {
                        if (OrbisPqTask.priorityPickup(picker, map, OrbisPqPlan.LIFE_GRASS,
                                dropClaims, workers, null)) {
                            log.info("[nvshen] garden-grass-collect bot={}", picker.getId());
                            break;
                        }
                    }
                    OrbisPqTask.nap(200L, eim);
                    continue;
                }
                OrbisPqTask.remindLeader(eim, leader, "garden-ready",
                        "@nvshen 生命草已到手——请队长持生命草走进花园出口传送门，全队回中央塔救女神！");
                OrbisPqTask.approachAll(map, workers, OrbisStage8Plan.GARDEN_OUT_PORTAL);
                OrbisPqTask.nap(800L, eim);
                continue;
            }
            int worked = pumpGardenRound(eim, leader, workers, lease, map, deadline, chainFails,
                    busyTargets, summonInflight, allPots, lastPlanSignature, dropClaims, inflight);

            String progress = progressSignature(eim, map, workers);
            long now = System.currentTimeMillis();
            boolean spiritOnField = OrbisStage8Plan.mapHasMonster(map, OrbisStage8Plan.MOB_ANCIENT_SPIRIT);
            if (spiritOnField) {
                if (spiritSeenAt == 0L) {
                    spiritSeenAt = now;
                } else if (now - spiritSeenAt >= OrbisStage8Plan.GARDEN_ANCIENT_SPIRIT_BUDGET_MS) {
                    spiritSeenAt = now;
                    OrbisPqTask.remindLeader(eim, leader, "garden-spirit-slow",
                            "@nvshen 远古精灵久攻不下（全队打了 "
                                    + (OrbisStage8Plan.GARDEN_ANCIENT_SPIRIT_BUDGET_MS / 1000)
                                    + " 秒还没死）——请队长帮忙一起打，或确认机器人伤害是否正常。");
                }
                String spiritKey = spiritOidKey(map);
                if (!spiritKey.isEmpty() && !spiritKey.equals(lastSpiritKey)) {
                    lastSpiritKey = spiritKey;
                    spiritsRespawned++;
                    reopenCount = Math.max(0, spiritsRespawned - 1);
                }
                if (!progress.equals(lastProgress)) {
                    log.info("[nvshen] garden-progress from=[{}] to=[{}] worked={} reopenTries={} lostItemTries={}",
                            lastProgress, progress, worked, reopenCount, lostItemTries);
                    lastProgress = progress;
                }
                lastProgressAt = now;
            } else {
                spiritSeenAt = 0L;
                if (!progress.equals(lastProgress)) {
                    log.info("[nvshen] garden-progress from=[{}] to=[{}] worked={} reopenTries={} lostItemTries={}",
                            lastProgress, progress, worked, reopenCount, lostItemTries);
                    lastProgress = progress;
                    lastProgressAt = now;
                    lostItemTries = 0;
                } else if (now - lastProgressAt >= OrbisStage8Plan.GARDEN_CHAIN_WATCHDOG_MS) {
                    lastProgressAt = now;
                    if (OrbisStage8Plan.respawnLimitReached(spiritsRespawned)) {
                        lostItemTries++;
                        stallRecovery(eim, leader, map, workers, progress, true, lostItemTries);
                    } else {
                        stallRecovery(eim, leader, map, workers, progress, false, lostItemTries);
                        reopenCount = Math.max(reopenCount, spiritsRespawned);
                    }
                }
            }
            OrbisPqTask.nap(worked > 0 ? OrbisStage8Plan.GARDEN_ROUND_WORK_SLEEP_MS
                    : OrbisStage8Plan.GARDEN_ROUND_IDLE_SLEEP_MS, eim);
        }
    }

    private static String spiritOidKey(MapleMap map) {
        StringBuilder sb = new StringBuilder();
        for (Monster mob : map.getAllMonsters()) {
            if (mob != null && mob.isAlive() && mob.getId() == OrbisStage8Plan.MOB_ANCIENT_SPIRIT) {
                sb.append(mob.getObjectId()).append(',');
            }
        }
        return sb.toString();
    }

    private static String progressSignature(EventInstanceManager eim, MapleMap map, List<Character> workers) {
        int potsDone = 0;
        int summonDone = 0;
        int lifePotState = 0;
        for (MapObject o : map.getMapObjectsInRange(new Point(0, 0), Double.POSITIVE_INFINITY,
                List.of(MapObjectType.REACTOR))) {
            if (o instanceof Reactor r) {
                if (OrbisStage8Plan.GARDEN_FLOWER_POT_IDS.contains(r.getId()) && r.getState() != 0) {
                    potsDone++;
                } else if (r.getId() == OrbisStage8Plan.GARDEN_SUMMON_POT_ID && r.getState() != 0) {
                    summonDone++;
                } else if (r.getId() == OrbisStage8Plan.REACTOR_LIFE_POT) {
                    lifePotState = r.getState();
                }
            }
        }
        List<String> mobIds = new ArrayList<>();
        for (Monster mob : map.getAllMonsters()) {
            if (mob != null && mob.isAlive()) {
                mobIds.add(String.valueOf(mob.getId()));
            }
        }
        mobIds.sort(null);
        int seed = 0;
        int chain = 0;
        int life = 0;
        int grass = 0;
        for (Character w : workers) {
            if (w == null || !w.isAlive() || w.getMap() != map) {
                continue;
            }
            seed += w.getItemQuantity(OrbisStage8Plan.SEED_FLOWER, false);
            chain += w.getItemQuantity(OrbisPqPlan.CHAIN_ITEM, false);
            life += w.getItemQuantity(OrbisStage8Plan.SEED_LIFE, false);
            grass += w.getItemQuantity(OrbisPqPlan.LIFE_GRASS, false);
        }
        int grassOnGround = countGroundItem(map, OrbisPqPlan.LIFE_GRASS);
        return "pots=" + potsDone + " summon=" + summonDone + " mobs=" + mobIds
                + " seed=" + seed + " chain=" + chain + " lifeSeed=" + life + " grass=" + grass
                + " grassGround=" + grassOnGround
                + " lifePot=" + lifePotState
                + " stg7=" + eim.getIntProperty(OrbisPqPlan.PROP_STG7);
    }

    private static void stallRecovery(EventInstanceManager eim, Character leader, MapleMap map,
                                      List<Character> workers, String progress, boolean reopenExhausted,
                                      int lostItemTries) {
        boolean chainItemHeld = OrbisPqTask.firstWithItems(workers, map, OrbisPqPlan.CHAIN_ITEM, 1) != null;
        Reactor lifePot = findLifePot(map);
        boolean lifePotInFlight = lifePot != null && lifePot.getState() > 0
                && lifePot.getState() < OrbisStage8Plan.LIFE_POT_TERMINAL_STATE;
        if (!reopenExhausted && !chainItemHeld && !lifePotInFlight) {
            map.allowSummonState(true);
            log.warn("[nvshen] garden-chain-stall reopen-pots progress=[{}]"
                            + "（全链 {}ms 无进展 → 重开花盆闸门 allowSummonState(true)，"
                            + "给「黑暗食人花 50% 没掉 4001074」这一半概率补一次机会）",
                    progress, OrbisStage8Plan.GARDEN_CHAIN_WATCHDOG_MS);
            OrbisPqTask.remindLeader(eim, leader, "garden-stall-reopen",
                    "@nvshen 花园进度停滞，已自动重开花盆——机器人会再打一轮食人花。");
            return;
        }
        String missing = lifePotInFlight
                ? "生命草盆已在途（state=" + lifePot.getState() + "），正在补刀到终态"
                : (chainItemHeld ? "已持有透明物品、正尝试投召唤盆"
                : (countGroundItem(map, OrbisPqPlan.CHAIN_ITEM) > 0
                ? "透明物品在地上、机器人正在去捡"
                : "透明物品 4001074 全图已无来源（黑暗食人花没掉 / 已丢失）"));
        log.warn("[nvshen] garden-chain-stall escalate progress=[{}] ttl={} heldChainItem={} missing={}",
                progress, lostItemTries, chainItemHeld, missing);
        OrbisPqTask.remindLeader(eim, leader, "garden-stall-escalate",
                "@nvshen 花园链条已卡死（" + missing + "）——请队长手动把生命草盆打到碎、"
                        + "或手动击杀食人花补种子 / 把透明物品(4001074)丢进召唤盆。");
    }

    private static int countGroundItem(MapleMap map, int itemId) {
        int count = 0;
        for (MapObject o : map.getMapObjectsInRange(new Point(0, 0), Double.POSITIVE_INFINITY,
                List.of(MapObjectType.ITEM))) {
            if (o instanceof MapItem item && item.getItem() != null
                    && item.getItem().getItemId() == itemId) {
                count++;
            }
        }
        return count;
    }

    private static int pumpGardenRound(EventInstanceManager eim, Character leader, List<Character> workers,
                                       BotTaskMode.Lease lease, MapleMap map, long deadline,
                                       Map<Integer, Integer> chainFails, Set<Integer> busyTargets,
                                       AtomicBoolean summonInflight, List<Reactor> allPots,
                                       StringBuilder lastPlanSignature, Map<Integer, Integer> dropClaims,
                                       Map<Integer, Future<Boolean>> inflight) throws InterruptedException {
        List<Character> pool = OrbisPqTask.aliveOnMap(workers, map);
        if (pool.isEmpty()) {
            return 0;
        }
        List<String> planLines = new ArrayList<>();
        int worked = 0;
        for (int index = 0; index < pool.size(); index++) {
            Character worker = pool.get(index);
            List<Reactor> bound = OrbisStage8Plan.bindFlowerPots(allPots, index, pool.size());
            List<Integer> boundIds = new ArrayList<>();
            for (Reactor r : bound) {
                boundIds.add(r.getObjectId());
            }
            planLines.add("bot=" + worker.getId() + " index=" + (index + 1) + "/" + pool.size()
                    + " boundPots=" + boundIds);
            Future<Boolean> inflightFuture = inflight.get(worker.getId());
            if (inflightFuture != null) {
                if (!inflightFuture.isDone()) {
                    continue;
                }
                inflight.remove(worker.getId());
                try {
                    if (inflightFuture.get()) {
                        worked++;
                    }
                } catch (ExecutionException e) {
                    if (BotLogThrottle.due("garden-worker-failed-" + worker.getId())) {
                        log.warn("[nvshen] garden-worker failed bot={} err={}", worker.getId(), e.getCause());
                    }
                }
            }
            inflight.put(worker.getId(), ExecutorServiceManager.getVirtualThreadExecutorService()
                    .submit(() -> gardenWorker(eim, leader, worker, map, workers, deadline, lease,
                            chainFails, dropClaims, busyTargets, summonInflight, boundIds)));
        }
        String planSignature = String.join(" | ", planLines);
        if (!planSignature.contentEquals(lastPlanSignature)) {
            lastPlanSignature.setLength(0);
            lastPlanSignature.append(planSignature);
            for (String line : planLines) {
                log.info("[nvshen] garden-plan {}", line);
            }
        }
        return worked;
    }

    private static boolean gardenWorker(EventInstanceManager eim, Character leader, Character worker,
                                        MapleMap map, List<Character> allWorkers, long deadline,
                                        BotTaskMode.Lease lease, Map<Integer, Integer> chainFails,
                                        Map<Integer, Integer> dropClaims, Set<Integer> busyTargets,
                                        AtomicBoolean summonInflight, List<Integer> boundPots) {
        long tickDeadline = System.currentTimeMillis() + OrbisStage8Plan.GARDEN_WORKER_ROUND_BUDGET_MS;
        String reason = "idle";
        Set<String> stageSeen = new HashSet<>();
        int tick = 0;
        while (System.currentTimeMillis() < tickDeadline) {
            tick++;
            if (!worker.isAlive() || worker.getMap() != map
                    || eim.getIntProperty(OrbisPqPlan.PROP_STG7) == 1) {
                return false;
            }
            int chainHeld = worker.getItemQuantity(OrbisPqPlan.CHAIN_ITEM, false);
            if (chainHeld > 0) {
                logStageOnce(stageSeen, worker.getId(), "drop-summon", tick,
                        "held=" + chainHeld + " chainItem=" + OrbisPqPlan.CHAIN_ITEM);
                if (tryChainDropFor(eim, leader, worker, map, OrbisPqPlan.CHAIN_ITEM,
                        List.of(OrbisStage8Plan.GARDEN_SUMMON_POT_ID), null, dropDeadline(deadline), chainFails,
                        busyTargets, null, summonInflight)) {
                    log.info("[nvshen] garden-stage-done bot={} stage=drop-summon", worker.getId());
                    return true;
                }
                reason = "drop-summon-blocked";
            }
            int lifeHeld = worker.getItemQuantity(OrbisStage8Plan.SEED_LIFE, false);
            if (lifeHeld > 0) {
                logStageOnce(stageSeen, worker.getId(), "drop-life", tick,
                        "held=" + lifeHeld + " lifeSeed=" + OrbisStage8Plan.SEED_LIFE);
                if (sowLifePot(eim, leader, worker, map, dropClaims, allWorkers, dropDeadline(deadline))) {
                    log.info("[nvshen] garden-stage-done bot={} stage=drop-life", worker.getId());
                    return true;
                }
                reason = "drop-life-blocked";
            }
            Monster darkFlower = findMonster(map, OrbisStage8Plan.MOB_DARK_FLOWER);
            if (darkFlower != null) {
                reason = "kill-dark-flower";
                OrbisPqTask.fight(worker, darkFlower);
                return true;
            }
            if (!OrbisStage8Plan.flowerPotOpen(map) && eim.getIntProperty(OrbisPqPlan.PROP_STG7) != 1
                    && OrbisPqTask.firstWithItems(allWorkers, map, OrbisPqPlan.CHAIN_ITEM, 1) == null) {
                if (OrbisPqTask.priorityPickup(worker, map, OrbisPqPlan.CHAIN_ITEM, dropClaims,
                        allWorkers, null)) {
                    log.info("[nvshen] garden-stage-done bot={} stage=retrieve-chain-item", worker.getId());
                    return true;
                }
                reason = "chain-item-lost";
            }
            if (eim.getIntProperty(OrbisPqPlan.PROP_STG7) != 1
                    && OrbisPqTask.firstWithItems(allWorkers, map, OrbisStage8Plan.SEED_LIFE, 1) == null) {
                Monster spirit = findMonster(map, OrbisStage8Plan.MOB_ANCIENT_SPIRIT);
                if (spirit != null) {
                    reason = "kill-ancient-spirit";
                    OrbisPqTask.fight(worker, spirit);
                    return true;
                }
                if (!OrbisStage8Plan.flowerPotOpen(map)) {
                    reason = "ancient-spirit-missing";
                }
            }
            Reactor lifePot = findLifePot(map);
            if (lifePot != null && lifePot.getState() > 0
                    && lifePot.getState() < OrbisStage8Plan.LIFE_POT_TERMINAL_STATE) {
                reason = "hit-life-pot";
                Point stand = OrbisPqTask.cloudStandTarget(map, lifePot);
                if (stand != null
                        && OrbisPqTask.waitArrive(worker, stand, OrbisPqTask.boundedArriveDeadline(deadline))
                        && OrbisPqTask.awaitStableGround(worker, deadline)) {
                    logStageOnce(stageSeen, worker.getId(), "hit-life-pot", tick,
                            "state=" + lifePot.getState());
                    OrbisPqTask.hitReactorUntilDead(worker, map, lifePot,
                            OrbisStage8Plan.LIFE_POT_TERMINAL_STATE, OrbisStage8Plan.LIFE_POT_MAX_HITS);
                }
                return true;
            }
            int seedHeld = worker.getItemQuantity(OrbisStage8Plan.SEED_FLOWER, false);
            if (OrbisStage8Plan.flowerPotOpen(map) && seedHeld > 0) {
                logStageOnce(stageSeen, worker.getId(), "sow-seed", tick,
                        "held=" + seedHeld + " seed=" + OrbisStage8Plan.SEED_FLOWER);
                List<Integer> sowPots = boundFinished(map, boundPots) ? null : boundPots;
                if (tryChainDropFor(eim, leader, worker, map, OrbisStage8Plan.SEED_FLOWER,
                        OrbisStage8Plan.GARDEN_FLOWER_POT_IDS, null, dropDeadline(deadline), chainFails, busyTargets,
                        sowPots, null)) {
                    log.info("[nvshen] garden-stage-done bot={} stage=sow-seed", worker.getId());
                    return true;
                }
                reason = "sow-seed-blocked";
            }
            for (int itemId : List.of(OrbisPqPlan.CHAIN_ITEM, OrbisStage8Plan.SEED_FLOWER,
                    OrbisStage8Plan.SEED_LIFE, OrbisPqPlan.LIFE_GRASS)) {
                if (OrbisPqTask.priorityPickup(worker, map, itemId, dropClaims, allWorkers, null)) {
                    log.info("[nvshen] garden-stage-done bot={} stage=pickup item={}", worker.getId(), itemId);
                    return true;
                }
            }
            Monster mob = OrbisPqTask.nearestHostileOnSameLedge(worker, map);
            if (mob == null) {
                mob = OrbisPqTask.nearestHostile(worker, map);
            }
            if (mob != null) {
                int hpBefore = mob.getHp();
                OrbisPqTask.fight(worker, mob);
                if (hpBefore > 0 && !mob.isAlive()) {
                    settleAfterKill(worker, map, eim);
                }
                return true;
            }
            if (!OrbisPqTask.sleepQuiet(250L)) {
                return false;
            }
        }
        log.info("[nvshen] garden-stage-blocked bot={} reason={} seedHeld={} chainHeld={} lifeSeed={}",
                worker.getId(), reason, worker.getItemQuantity(OrbisStage8Plan.SEED_FLOWER, false),
                worker.getItemQuantity(OrbisPqPlan.CHAIN_ITEM, false),
                worker.getItemQuantity(OrbisStage8Plan.SEED_LIFE, false));
        return false;
    }

    private static void logStageOnce(Set<String> seen, int botId, String stage, int tick, String detail) {
        if (seen.add(botId + ":" + stage)) {
            log.info("[nvshen] garden-stage bot={} stage={} tick={} {}", botId, stage, tick, detail);
        }
    }

    private static long dropDeadline(long deadline) {
        return Math.min(deadline, System.currentTimeMillis() + OrbisStage8Plan.GARDEN_DROP_BUDGET_MS);
    }

    private static boolean sowLifePot(EventInstanceManager eim, Character leader, Character worker,
                                      MapleMap map, Map<Integer, Integer> dropClaims,
                                      List<Character> allWorkers, long deadline) {
        Reactor pot = findLifePot(map);
        if (pot == null) {
            return false;
        }
        if (pot.getState() == 0) {
            BooleanSupplier seeded = () -> pot.getState() >= 1;
            OrbisItemReactorPlacer.PlaceOutcome outcome = OrbisItemReactorPlacer.placeWithRetry(
                    worker, map, pot, OrbisStage8Plan.SEED_LIFE, 1, seeded, deadline);
            if (outcome != OrbisItemReactorPlacer.PlaceOutcome.PLACED
                    && outcome != OrbisItemReactorPlacer.PlaceOutcome.ALREADY_DONE) {
                log.warn("[nvshen] life-pot-sow-failed outcome={} bot={} reactor={} held={}",
                        outcome, worker.getId(), OrbisStage8Plan.REACTOR_LIFE_POT,
                        worker.getItemQuantity(OrbisStage8Plan.SEED_LIFE, false));
                return false;
            }
        }
        if (pot.getState() >= OrbisStage8Plan.LIFE_POT_TERMINAL_STATE) {
            return true;
        }
        Point stand = OrbisPqTask.cloudStandTarget(map, pot);
        if (stand != null && !OrbisPqTask.waitArrive(worker, stand, OrbisPqTask.boundedArriveDeadline(deadline))) {
            log.info("[nvshen] life-pot-arrive-failed bot={} pos={} stand={}",
                    worker.getId(), worker.getPosition(), stand);
            return false;
        }
        if (!OrbisPqTask.awaitStableGround(worker, deadline)) {
            log.info("[nvshen] life-pot-unstable bot={} pos={}", worker.getId(), worker.getPosition());
            return false;
        }
        OrbisPqTask.hitReactorUntilDead(worker, map, pot,
                OrbisStage8Plan.LIFE_POT_TERMINAL_STATE, OrbisStage8Plan.LIFE_POT_MAX_HITS);
        boolean terminal = pot.getState() >= OrbisStage8Plan.LIFE_POT_TERMINAL_STATE;
        log.info("[nvshen] life-pot-hit bot={} state={} terminal={}", worker.getId(), pot.getState(), terminal);
        if (terminal) {
            long pickupDeadline = Math.min(deadline, System.currentTimeMillis() + 8_000L);
            while (System.currentTimeMillis() < pickupDeadline
                    && worker.isAlive() && worker.getMap() == map) {
                if (worker.getItemQuantity(OrbisPqPlan.LIFE_GRASS, false) > 0) {
                    break;
                }
                OrbisPqTask.priorityPickup(worker, map, OrbisPqPlan.LIFE_GRASS, dropClaims, allWorkers, null);
                if (!OrbisPqTask.sleepQuiet(OrbisPqPlan.DROP_ACT_POLL_MS)) {
                    break;
                }
            }
        }
        return terminal;
    }

    private static Reactor findLifePot(MapleMap map) {
        for (MapObject o : map.getMapObjectsInRange(new Point(0, 0), Double.POSITIVE_INFINITY,
                List.of(MapObjectType.REACTOR))) {
            if (o instanceof Reactor r && r.getId() == OrbisStage8Plan.REACTOR_LIFE_POT) {
                return r;
            }
        }
        return null;
    }

    private static boolean boundFinished(MapleMap map, List<Integer> boundPots) {
        if (boundPots == null || boundPots.isEmpty()) {
            return true;
        }
        for (MapObject o : map.getMapObjectsInRange(new Point(0, 0), Double.POSITIVE_INFINITY,
                List.of(MapObjectType.REACTOR))) {
            if (o instanceof Reactor r && boundPots.contains(r.getObjectId()) && r.getState() == 0) {
                return false;
            }
        }
        return true;
    }

    private static Monster findMonster(MapleMap map, int mobId) {
        for (Monster mob : map.getAllMonsters()) {
            if (mob != null && mob.isAlive() && mob.getId() == mobId) {
                return mob;
            }
        }
        return null;
    }

    private static void settleAfterKill(Character worker, MapleMap map, EventInstanceManager eim) {
        long until = System.currentTimeMillis() + OrbisStage8Plan.GARDEN_KILL_SETTLE_MS;
        while (System.currentTimeMillis() < until) {
            if (!worker.isAlive() || worker.getMap() != map
                    || eim.getIntProperty(OrbisPqPlan.PROP_STG7) == 1) {
                return;
            }
            if (GCMovement.isStableForAttack(worker)
                    && pickupInReach(worker, map, OrbisStage8Plan.SEED_FLOWER)) {
                log.info("[nvshen] garden-kill-pickup bot={} item={}",
                        worker.getId(), OrbisStage8Plan.SEED_FLOWER);
                return;
            }
            if (!OrbisPqTask.sleepQuiet(OrbisPqPlan.CLOUD_LOOT_POLL_MS)) {
                return;
            }
        }
    }

    private static boolean pickupInReach(Character worker, MapleMap map, int itemId) {
        Point wp = worker.getPosition();
        if (wp == null) {
            return false;
        }
        int before = worker.getItemQuantity(itemId, false);
        for (MapObject o : map.getMapObjectsInRange(new Point(0, 0), Double.POSITIVE_INFINITY,
                List.of(MapObjectType.ITEM))) {
            if (!(o instanceof MapItem item) || item.getItem() == null
                    || item.getItem().getItemId() != itemId) {
                continue;
            }
            Point p = item.getPosition();
            if (p == null || Math.abs(p.x - wp.x) > OrbisPqPlan.PICKUP_REACH_X
                    || Math.abs(p.y - wp.y) > OrbisPqPlan.PICKUP_REACH_Y) {
                continue;
            }
            try {
                worker.pickupItem(item);
            } catch (Throwable t) {
                log.warn("[nvshen] garden-kill-pickup failed bot={} item={} err={}",
                        worker.getId(), itemId, t.toString());
                return false;
            }
        }
        return worker.getItemQuantity(itemId, false) > before;
    }

    private static int countSummonPots(MapleMap map) {
        int count = 0;
        for (MapObject o : map.getMapObjectsInRange(new Point(0, 0), Double.POSITIVE_INFINITY,
                List.of(MapObjectType.REACTOR))) {
            if (o instanceof Reactor r && r.getId() == OrbisStage8Plan.GARDEN_SUMMON_POT_ID
                    && r.getState() == 0) {
                count++;
            }
        }
        return count;
    }

    private static boolean tryChainDropFor(EventInstanceManager eim, Character leader, Character dropper,
                                           MapleMap map, int itemId, List<Integer> targetIds, String doneProp,
                                           long deadline, Map<Integer, Integer> chainFails,
                                           Set<Integer> busyTargets, List<Integer> boundPots,
                                           AtomicBoolean summonGate) {
        if (summonGate != null && !summonGate.compareAndSet(false, true)) {
            return false;
        }
        try {
            Reactor target = selectTarget(map, dropper, targetIds, boundPots, busyTargets);
            if (target == null) {
                return false;
            }
            final Reactor t = target;
            busyTargets.add(t.getObjectId());
            try {
                return chainDropOnce(eim, leader, dropper, map, t, t.getId(), itemId, doneProp,
                        deadline, chainFails);
            } finally {
                busyTargets.remove(t.getObjectId());
            }
        } finally {
            if (summonGate != null) {
                summonGate.set(false);
            }
        }
    }

    private static Reactor selectTarget(MapleMap map, Character dropper, List<Integer> targetIds,
                                        List<Integer> boundPots, Set<Integer> busyTargets) {
        Reactor best = null;
        int bestDist = Integer.MAX_VALUE;
        Point dp = dropper.getPosition();
        for (MapObject o : map.getMapObjectsInRange(new Point(0, 0), Double.POSITIVE_INFINITY,
                List.of(MapObjectType.REACTOR))) {
            Reactor r = (Reactor) o;
            if (!targetIds.contains(r.getId()) || r.getState() != 0) {
                continue;
            }
            if (OrbisStage8Plan.GARDEN_FLOWER_POT_IDS.contains(r.getId())) {
                if (boundPots != null && !boundPots.contains(r.getObjectId())) {
                    continue;
                }
            }
            if (busyTargets.contains(r.getObjectId())) {
                continue;
            }
            Point p = r.getPosition();
            if (p == null) {
                continue;
            }
            int dist = (dp == null) ? 0 : Math.abs(p.x - dp.x) + Math.abs(p.y - dp.y);
            if (dist < bestDist) {
                bestDist = dist;
                best = r;
            }
        }
        return best;
    }

    private static boolean chainDropOnce(EventInstanceManager eim, Character leader, Character dropper,
                                         MapleMap map, Reactor target, int targetId, int itemId,
                                         String doneProp, long deadline, Map<Integer, Integer> chainFails) {
        BooleanSupplier done = doneProp != null
                ? () -> eim.getIntProperty(doneProp) == 1
                : () -> target.getState() >= 1;
        long t0 = System.currentTimeMillis();
        OrbisItemReactorPlacer.PlaceOutcome outcome = OrbisItemReactorPlacer.placeWithRetry(
                dropper, map, target, itemId, 1, done, deadline);
        log.info("[nvshen] garden-chain-drop item={} target={} outcome={} bot={} fails={} costMs={}",
                itemId, targetId, outcome, dropper.getId(), chainFails.getOrDefault(itemId, 0),
                System.currentTimeMillis() - t0);
        if (outcome == OrbisItemReactorPlacer.PlaceOutcome.PLACED
                || outcome == OrbisItemReactorPlacer.PlaceOutcome.ALREADY_DONE) {
            chainFails.put(itemId, 0);
            return true;
        }
        log.warn("[nvshen] garden-chain-drop-failed item={} target={} outcome={} bot={} held={}",
                itemId, targetId, outcome, dropper.getId(), dropper.getItemQuantity(itemId, false));
        chainFails.put(itemId, OrbisPqTask.degradeOrRetry(eim, leader, "garden-drop-" + itemId,
                chainFails.getOrDefault(itemId, 0),
                "@nvshen 花园投递受阻（道具 " + itemId + "），机器人重试中。",
                "@nvshen 花园投递连续失败（道具 " + itemId + "）——请队长手动把该道具丢进对应花盆/召唤盆。"));
        return false;
    }
}
