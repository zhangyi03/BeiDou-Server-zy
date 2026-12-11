package org.gms.soloMapling.ArtificialPlayer.BotTypes.OPQ;

import org.gms.client.Character;
import org.gms.server.maps.MapleMap;
import org.gms.server.maps.Reactor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.gms.soloMapling.ArtificialPlayer.BotRuntime.BotTaskMode;

import java.awt.Point;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

final class OrbisReactorLootRunner {

    private static final Logger log = LoggerFactory.getLogger(OrbisReactorLootRunner.class);

    private static final int PREFLIGHT_ROUNDS = 3;
    private static final long DROP_AFTER_HIT_PICKUP_MS = 4_000L;
    private static final long DROP_SPAWN_GRACE_MS = 800L;

    record Config(int reactorId, int expectedCount, int terminalState, int maxHits,
                  int itemId, int lootNeeded, java.util.function.BooleanSupplier progressGate,
                  Point returnPortal, Set<Integer> claimedBoxes, RetryPolicy retry) {
    }

    record RetryPolicy(long legBudgetMs, int giveUpFails, long finalSweepBudgetMs,
                       Map<Integer, Integer> failures, Set<Integer> abandoned) {
    }

    static final RetryPolicy LEGACY_RETRY = new RetryPolicy(6_000L, Integer.MAX_VALUE, 10_000L,
            new HashMap<>(), java.util.concurrent.ConcurrentHashMap.newKeySet());

    static long finalSweepBudget(RetryPolicy retry) {
        return retry == null || retry.finalSweepBudgetMs() <= 0 ? 10_000L : retry.finalSweepBudgetMs();
    }

    static boolean abandoned(RetryPolicy retry, int objectId) {
        return retry != null && retry.abandoned() != null && retry.abandoned().contains(objectId);
    }

    static long legBudget(RetryPolicy retry) {
        return retry == null ? 6_000L : retry.legBudgetMs();
    }

    static boolean noteUnreachable(RetryPolicy retry, Character runner, Reactor box) {
        if (retry == null || retry.failures() == null || retry.abandoned() == null) {
            return false;
        }
        int objectId = box.getObjectId();
        int fails = retry.failures().merge(objectId, 1, Integer::sum);
        if (fails < retry.giveUpFails() || !retry.abandoned().add(objectId)) {
            return false;
        }
        log.warn("[nvshen] reactor-loot-give-up map={} box={} pos={} fails={}/{}"
                        + "（连续够不到，本轮不再派工；缺口请队长协助——机器人会捡回掉落）",
                runner == null || runner.getMap() == null ? -1 : runner.getMap().getId(),
                objectId, box.getPosition(), fails, retry.giveUpFails());
        return true;
    }

    private OrbisReactorLootRunner() {
    }

    static void run(Character runner, MapleMap map, Character leader, List<Character> workers,
                    Map<Integer, Integer> dropClaims, Config cfg, String reminder,
                    HandoffCallback handoff, AnnounceCallback announce,
                    SweepCallback sweep, HitCallback hitReactor,
                    EventInstanceBridge eim, BotTaskMode.Lease lease, long deadline) {
        if (!active(runner, map, eim, lease, deadline)) {
            return;
        }
        List<Reactor> targets = preflight(runner, map, cfg, eim, lease, deadline);
        Point start = runner.getPosition();
        if (start != null) {
            List<Reactor> ordered = new ArrayList<>(targets);
            ordered.sort(java.util.Comparator.comparingInt(r -> {
                Point p = r.getPosition();
                return p == null || start == null ? Integer.MAX_VALUE
                        : Math.abs(p.x - start.x) + Math.abs(p.y - start.y);
            }));
            targets = ordered;
        }
        StringBuilder route = new StringBuilder();
        for (Reactor r : targets) {
            Point p = r.getPosition();
            route.append(p == null ? "?" : p.x + "," + p.y).append(' ');
        }
        log.info("[nvshen] reactor-loot-route map={} bot={} count={} order={}",
                map.getId(), runner.getId(), targets.size(), route.toString().trim());
        for (Reactor box : targets) {
            if (!active(runner, map, eim, lease, deadline)) {
                return;
            }
            if (!needsLoot(cfg)) {
                break;
            }
            if (abandoned(cfg.retry(), box.getObjectId())) {
                continue;
            }
            if (cfg.claimedBoxes() != null && !cfg.claimedBoxes().add(box.getObjectId())) {
                continue;
            }
            try {
                if (!box.isActive() || box.getState() >= cfg.terminalState()) {
                    continue;
                }
                Point bp = box.getPosition();
                if (bp == null) {
                    continue;
                }
                long legDeadline = Math.min(deadline, System.currentTimeMillis() + legBudget(cfg.retry()));
                if (!OrbisPqTask.approachAndStabilizeReactor(runner, bp, legDeadline)) {
                    log.info("[nvshen] reactor-loot-unreached bot={} box={} pos={}",
                            runner.getId(), box.getObjectId(), runner.getPosition());
                    noteUnreachable(cfg.retry(), runner, box);
                    continue;
                }
                if (!active(runner, map, eim, lease, deadline) || !needsLoot(cfg)) {
                    break;
                }
                hitReactor.hit(runner, map, box);
                if (active(runner, map, eim, lease, deadline)) {
                    pickupAfterBreak(runner, map, dropClaims, workers, cfg, sweep, eim, lease, deadline);
                }
                if (!needsLoot(cfg)) {
                    break;
                }
            } finally {
                if (cfg.claimedBoxes() != null) {
                    cfg.claimedBoxes().remove(box.getObjectId());
                }
            }
        }
        long graceUntil = System.currentTimeMillis() + 1_500L;
        long finalSweepDeadline = Math.min(deadline,
                System.currentTimeMillis() + finalSweepBudget(cfg.retry()));
        while (System.currentTimeMillis() < finalSweepDeadline
                && active(runner, map, eim, lease, deadline) && needsLoot(cfg)) {
            if (!sweep.sweep(runner, map, dropClaims, workers, cfg.itemId())
                    && System.currentTimeMillis() >= graceUntil) {
                break;
            }
            try {
                Thread.sleep(120L);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return;
            }
        }
        if (!active(runner, map, eim, lease, deadline)) {
            return;
        }
        if (runner.getItemQuantity(cfg.itemId(), false) > 0) {
            handoff.handoff(leader, runner, map, cfg.itemId());
        }
        if (active(runner, map, eim, lease, deadline)
                && leader.getItemQuantity(cfg.itemId(), false) >= cfg.lootNeeded()) {
            announce.announce(reminder);
        }
        log.info("[nvshen] reactor-loot-done map={} bot={} held={} leaderHeld={}",
                map.getId(), runner.getId(), runner.getItemQuantity(cfg.itemId(), false),
                leader.getItemQuantity(cfg.itemId(), false));
    }

    private static void pickupAfterBreak(Character runner, MapleMap map, Map<Integer, Integer> dropClaims,
                                        List<Character> workers, Config cfg, SweepCallback sweep,
                                        EventInstanceBridge eim, BotTaskMode.Lease lease, long deadline) {
        int itemId = cfg.itemId();
        int heldBefore = runner.getItemQuantity(itemId, false);
        long start = System.currentTimeMillis();
        long spawnGraceUntil = start + DROP_SPAWN_GRACE_MS;
        long until = Math.min(deadline, start + DROP_AFTER_HIT_PICKUP_MS);
        boolean sawDrop = false;
        while (System.currentTimeMillis() < until
                && active(runner, map, eim, lease, until)
                && runner.getItemQuantity(itemId, false) == heldBefore) {
            if (sweep.sweep(runner, map, dropClaims, workers, itemId)) {
                sawDrop = true;
            } else if (System.currentTimeMillis() >= spawnGraceUntil) {
                break;
            }
            try {
                Thread.sleep(120L);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return;
            }
        }
        if (runner.getItemQuantity(itemId, false) == heldBefore && sawDrop) {
            log.info("[nvshen] reactor-loot-drop-left bot={} item={} map={} pos={}"
                            + "（破箱后 {}ms 内没能把掉落收进包，留给整趟收尾窗重试）",
                    runner.getId(), itemId, map.getId(), runner.getPosition(), DROP_AFTER_HIT_PICKUP_MS);
        }
    }

    private static List<Reactor> preflight(Character runner, MapleMap map, Config cfg,
                                          EventInstanceBridge eim, BotTaskMode.Lease lease, long deadline) {
        for (int round = 0; round < PREFLIGHT_ROUNDS; round++) {
            if (!active(runner, map, eim, lease, deadline) || !needsLoot(cfg)) {
                return List.of();
            }
            List<Reactor> found = new ArrayList<>();
            for (org.gms.server.maps.MapObject o : map.getMapObjectsInRange(new Point(0, 0),
                    Double.POSITIVE_INFINITY, List.of(org.gms.server.maps.MapObjectType.REACTOR))) {
                Reactor r = (Reactor) o;
                if (r.getId() == cfg.reactorId() && r.isActive() && !abandoned(cfg.retry(), r.getObjectId())) {
                    found.add(r);
                }
            }
            boolean enough = cfg.expectedCount() <= 0 || found.size() >= cfg.expectedCount();
            StringBuilder snapshot = new StringBuilder();
            for (Reactor r : found) {
                Point p = r.getPosition();
                snapshot.append(p == null ? "?" : p.x + "," + p.y).append(' ');
            }
            log.info("[nvshen] reactor-loot-preflight map={} bot={} reactor={} found={} expected={} states-pos={}",
                    map.getId(), runner.getId(), cfg.reactorId(), found.size(), cfg.expectedCount(),
                    snapshot.toString().trim());
            if (enough || round == PREFLIGHT_ROUNDS - 1) {
                return found;
            }
            try {
                Thread.sleep(600L);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return found;
            }
        }
        return List.of();
    }

    static boolean needsLoot(Config cfg) {
        return cfg.progressGate() == null || cfg.progressGate().getAsBoolean();
    }

    static boolean active(Character runner, MapleMap map, EventInstanceBridge eim,
                          BotTaskMode.Lease lease, long deadline) {
        return !Thread.currentThread().isInterrupted() && runner != null && map != null
                && runner.isAlive() && runner.getMap() == map
                && System.currentTimeMillis() < deadline
                && (lease == null || lease.isActive()) && (eim == null || eim.gateOpen());
    }

    interface HandoffCallback {
        void handoff(Character leader, Character worker, MapleMap map, int itemId);
    }

    interface AnnounceCallback {
        void announce(String text);
    }

    interface SweepCallback {
        boolean sweep(Character worker, MapleMap map, Map<Integer, Integer> dropClaims,
                      List<Character> workers, int itemId);
    }

    interface HitCallback {
        void hit(Character worker, MapleMap map, Reactor reactor);
    }

    interface EventInstanceBridge {
        boolean gateOpen();
    }
}
