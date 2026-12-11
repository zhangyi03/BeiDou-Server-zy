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
import org.gms.soloMapling.ArtificialPlayer.BotRuntime.BotMapChangeLifecycle;
import org.gms.soloMapling.ArtificialPlayer.BotRuntime.BotTaskMode;
import org.gms.soloMapling.ArtificialPlayer.BotRuntime.PartyTaskMessage;
import org.gms.soloMapling.ArtificialPlayer.BotTypes.LudiPQ.LudiStageTaskSupport;
import org.gms.soloMapling.ArtificialPlayer.GCMoveSystem.BotMovementState;
import org.gms.soloMapling.ArtificialPlayer.GCMoveSystem.GCMovement;
import org.gms.soloMapling.server.ExecutorServiceManager;

public final class OrbisStage3Task {

    private static final org.slf4j.Logger log = org.slf4j.LoggerFactory.getLogger(OrbisStage3Task.class);
    private static final org.slf4j.Logger diagLog = org.slf4j.LoggerFactory.getLogger("soloMapling.ArtificialPlayer.Diag");

    private static final Map<Integer, long[]> STORAGE_STALL_DIAG = new ConcurrentHashMap<>();

    private static final long STORAGE_STALL_DIAG_STILL_MS = 4000L;

    private static final long STORAGE_STALL_DIAG_INTERVAL_MS = 2000L;

    private static void logStorageStallDiag(List<Character> workers, MapleMap map) {
        long now = System.currentTimeMillis();
        for (Character worker : workers) {
            if (worker == null || !worker.isAlive() || worker.getMap() != map) {
                continue;
            }
            Point pos = worker.getPosition();
            if (pos == null) {
                continue;
            }
            long[] rec = STORAGE_STALL_DIAG.computeIfAbsent(worker.getId(), id -> new long[4]);
            if (rec[0] != pos.x || rec[1] != pos.y) {
                rec[0] = pos.x;
                rec[1] = pos.y;
                rec[2] = now;
                continue;
            }
            if (now - rec[2] < STORAGE_STALL_DIAG_STILL_MS || now - rec[3] < STORAGE_STALL_DIAG_INTERVAL_MS) {
                continue;
            }
            rec[3] = now;
            BotMovementState state = GCMovement.getState(worker);
            String edge = GCMovement.describeNavEdge(worker);
            Point target = state == null ? null : state.navTargetPos;
            diagLog.info("[nvshen] storage-stall-diag bot={} pos=({},{}) stillMs={} climbing={} "
                            + "edge={} navTarget={} targetRegion={} block={} decision={}",
                    worker.getId(), pos.x, pos.y, now - rec[2],
                    state != null && state.climbing,
                    edge,
                    target == null ? "none" : target,
                    state == null ? -1 : state.navTargetRegionId,
                    state == null || state.lastEdgeBlockReason == null ? "-" : state.lastEdgeBlockReason,
                    state == null ? "-" : state.lastNavDecision);
        }
    }

    static void storagePhase(EventInstanceManager eim, Character leader, List<Character> workers,
                                     BotTaskMode.Lease lease, long deadline) throws InterruptedException {
        OrbisPqTask.resetStorageReturnGate();
        try {
            applyStorageSpeedBoost(workers);
            runStoragePhase(eim, leader, workers, lease, deadline);
        } finally {
            OrbisPqTask.clearStorageSpeedBoost(workers);
            for (Character worker : workers) {
                if (worker != null) {
                    OrbisPqTask.STORAGE_BRANCH_ATTEMPTS.remove(worker.getId());
                    STORAGE_COURIER_LAST_DISPATCH_MS.remove(worker.getId());
                }
            }
        }
    }

    private static void runStoragePhase(EventInstanceManager eim, Character leader, List<Character> workers,
                                        BotTaskMode.Lease lease, long deadline) throws InterruptedException {
        MapleMap map = leader.getMap();
        OrbisPqTask.arm(workers, List.of(OrbisPqPlan.CHAIN_ITEM));
        Map<Integer, Integer> dropClaims = new HashMap<>();
        int potFails = 0;
        OrbisPqTask.noticeLeader(leader, "[女神之塔] 第3关·仓库：正在收集雕像碎片，请稍候。");
        boolean sawHostile = false;
        boolean rewardTriggered = false;
        int lastPlannedPot = -1;
        int storageEmptyStreak = 0;
        while (OrbisPqTask.canContinueHere(eim, leader, map, deadline, lease)
                && leader.getMapId() == OrbisPqPlan.MAP_STORAGE) {
            logStorageStallDiag(workers, map);
            if (eim.getIntProperty(OrbisPqPlan.PROP_STG2) == 1) {
                if (!rewardTriggered) {
                    rewardTriggered = true;
                    OrbisPqTask.triggerStorageNpcSilent(eim, leader, "storage-reward");
                    OrbisPqTask.noticeLeader(leader, "[女神之塔] 第3关·仓库：已取得第二块雕像碎片。");
                }
                OrbisPqTask.dispatchStorageReturnPromptIfPending(eim, leader);
                if (leader.getItemQuantity(OrbisPqPlan.FRAG_2, false) > 0) {
                    OrbisPqTask.remindLeader(eim, leader, "storage-ready",
                            "@nvshen 第二块雕像碎片已发到队长背包——请带到中央塔放上雕像底座！");
                } else if (eim.getIntProperty(OrbisStage3Plan.PROP_STG2_C) >= 4) {
                    OrbisPqTask.remindLeader(eim, leader, "storage-full",
                            "@nvshen 缸位循环已完成——请队长点击易克领取第二块雕像碎片（背包需留空位）。");
                }
                OrbisPqTask.nap(600L, eim);
                continue;
            } else if (map.countMonsters() == 0 && map.countItems() == 0
                    && OrbisPqTask.botsHeld(workers, map, OrbisPqPlan.CHAIN_ITEM) == 0
                    && leader.getItemQuantity(OrbisPqPlan.CHAIN_ITEM, false) == 0) {
                storageEmptyStreak++;
                if (storageEmptyStreak < 2) {
                    OrbisPqTask.nap(300L, eim);
                    continue;
                }
                OrbisPqTask.triggerStorageNpcSilent(eim, leader, "storage-grant");
                OrbisPqTask.noticeLeader(leader, "[女神之塔] 第3关·仓库：已取得第二块雕像碎片。");
                OrbisPqTask.nap(800L, eim);
                continue;
            } else {
                storageEmptyStreak = 0;
                Character dropper = OrbisPqTask.firstWithItems(workers, map, OrbisPqPlan.CHAIN_ITEM, 1);
                if (dropper != null) {
                    Reactor pot = OrbisPqTask.nearestReactor(dropper, map,
                            o -> isStoragePot(o) && o.getState() == 0);
                    if (pot != null) {
                        OrbisItemReactorPlacer.PlaceOutcome outcome = OrbisItemReactorPlacer.placeWithRetry(
                                dropper, map, pot, OrbisPqPlan.CHAIN_ITEM, 1,
                                () -> pot.getState() >= 1, deadline);
                        log.info("[nvshen] storage-drop outcome={} bot={} pot={} stg2_c={} fails={}",
                                outcome, dropper.getId(), pot.getId(),
                                eim.getIntProperty(OrbisStage3Plan.PROP_STG2_C), potFails);
                        if (outcome == OrbisItemReactorPlacer.PlaceOutcome.PLACED
                                || outcome == OrbisItemReactorPlacer.PlaceOutcome.ALREADY_DONE) {
                            potFails = 0;
                        } else {
                            potFails = OrbisPqTask.degradeOrRetry(eim, leader, "storage-drop", potFails,
                                    "@nvshen 仓库缸位投递受阻，机器人重试中。",
                                    "@nvshen 仓库缸位投递连续失败——请队长自行把透明物品(4001074)丢进缸位。");
                        }
                        OrbisPqTask.nap(400L, eim);
                        continue;
                    }
                }
            }
            boolean anyWork = false;
            for (Character worker : workers) {
                if (!worker.isAlive() || worker.getMap() != map) {
                    continue;
                }
                if (OrbisPqTask.priorityPickup(worker, map, OrbisPqPlan.CHAIN_ITEM, dropClaims, workers)) {
                    anyWork = true;
                    continue;
                }
                Monster target = OrbisPqTask.nearestHostile(worker, map);
                if (target != null) {
                    anyWork = true;
                    sawHostile = true;
                    OrbisPqTask.fight(worker, target);
                }
            }
            if (!anyWork) {
                int potId = OrbisStage3Plan.storageNextSpawnPotId(
                        eim.getIntProperty(OrbisStage3Plan.PROP_STG2_C));
                Reactor planned = potId > 0 ? map.getReactorById(potId) : null;
                if (planned != null && planned.getPosition() != null) {
                    if (potId != lastPlannedPot) {
                        lastPlannedPot = potId;
                        log.info("[nvshen] storage-spawn-plan pot={} stg2_c={} hostileSeen={} "
                                        + "target={}（按哈希预判下一只 {} 的刷点）",
                                potId, eim.getIntProperty(OrbisStage3Plan.PROP_STG2_C), sawHostile,
                                planned.getPosition(), OrbisStage3Plan.MOB_STORAGE);
                    }
                    Character courier = storagePickCourier(workers, map, planned.getPosition());
                    if (courier != null) {
                        LudiStageTaskSupport.moveToStableSurfaceResult(null, courier, map,
                                planned.getPosition(), OrbisPqTask.boundedArriveDeadline(deadline), lease);
                        anyWork = true;
                    }
                }
                if (!anyWork) {
                    OrbisPqTask.nap(600L, eim);
                } else {
                    OrbisPqTask.nap(200L, eim);
                }
            }
        }
    }

    private static boolean isStoragePot(Reactor r) {
        return r.getId() >= OrbisStage3Plan.STORAGE_POT_FIRST && r.getId() <= OrbisStage3Plan.STORAGE_POT_LAST;
    }

    private static Character storagePickCourier(List<Character> workers, MapleMap map, Point target) {
        Character neverDispatched = null;
        long oldest = Long.MAX_VALUE;
        for (Character candidate : workers) {
            if (candidate == null || !candidate.isAlive() || candidate.getMap() != map
                    || candidate.getPosition() == null) {
                continue;
            }
            long last = STORAGE_COURIER_LAST_DISPATCH_MS.getOrDefault(candidate.getId(), 0L);
            if (last == 0L) {
                STORAGE_COURIER_LAST_DISPATCH_MS.put(candidate.getId(), System.currentTimeMillis());
                return candidate;
            }
            if (last < oldest) {
                oldest = last;
                neverDispatched = candidate;
            }
        }
        if (neverDispatched != null) {
            return neverDispatched;
        }
        Character courier = OrbisPqTask.nearestTo(workers, map, target);
        if (courier != null) {
            STORAGE_COURIER_LAST_DISPATCH_MS.put(courier.getId(), System.currentTimeMillis());
        }
        return courier;
    }

    private static final Map<Integer, Long> STORAGE_COURIER_LAST_DISPATCH_MS = new ConcurrentHashMap<>();

    private static synchronized void applyStorageSpeedBoost(List<Character> workers) {
        OrbisPqTask.clearStorageSpeedBoost(workers);
        int applied = 0;
        for (Character worker : workers) {
            if (worker == null) {
                continue;
            }
            GCMovement.boostSpeed(worker, OrbisPqPlan.MAP_STORAGE, OrbisStage3Plan.STORAGE_SPEED_MULTIPLIER);
            OrbisPqTask.STORAGE_SPEED_BOOSTED.put(worker.getId(), worker);
            applied++;
        }
        if (applied > 0) {
            log.info("[nvshen] storage-speed-boost applied={} map={} x{}（全部租约机器人；换图自动回落）",
                    applied, OrbisPqPlan.MAP_STORAGE, OrbisStage3Plan.STORAGE_SPEED_MULTIPLIER);
        }
    }}
