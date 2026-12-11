package org.gms.soloMapling.ArtificialPlayer.BotTypes.OPQ;

import org.gms.client.Character;
import org.gms.scripting.event.EventInstanceManager;
import org.gms.server.maps.MapleMap;
import org.gms.server.life.Monster;
import org.gms.server.maps.Portal;
import org.gms.server.maps.Reactor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.gms.soloMapling.ArtificialPlayer.BotCommandsPack.BotAttack;
import org.gms.soloMapling.ArtificialPlayer.BotRuntime.BotLogThrottle;
import org.gms.soloMapling.ArtificialPlayer.BotRuntime.BotMapChangeLifecycle;
import org.gms.soloMapling.ArtificialPlayer.BotRuntime.BotTaskMode;
import org.gms.soloMapling.ArtificialPlayer.GCMoveSystem.GCMovement;
import org.gms.soloMapling.server.ExecutorServiceManager;

import java.awt.Point;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Future;

final class OrbisBonusTask {

    private static final Logger log = LoggerFactory.getLogger(OrbisBonusTask.class);

    private static final String PROP_JAIL_PREFIX = "jail";
    private static final String PROP_JAIL_SOLVER = "nvshenJailSolver";
    private static final String PROP_REWARD_BIND = "nvshenRewardBind";

    private static final long BONUS_PICKUP_POLL_MS = 300L;

    private OrbisBonusTask() {
    }

    static void bonusPhase(EventInstanceManager eim, Character leader, List<Character> workers,
                           BotTaskMode.Lease lease, long deadline) throws InterruptedException {
        if (eim == null || leader == null || leader.getMap() == null) {
            return;
        }
        int mapId = leader.getMapId();
        if (mapId == OrbisPqPlan.MAP_JAIL) {
            corridorPhase(eim, leader, workers, lease, deadline);
        } else if (OrbisPqPlan.isJailPrison(mapId)) {
            prisonPhase(eim, leader, workers, lease, deadline);
        } else if (OrbisPqPlan.isJailHiddenRoom(mapId)) {
            hiddenRoomPhase(eim, leader, workers, lease, deadline);
        } else if (mapId == OrbisPqPlan.MAP_DARK) {
            darkPhase(eim, leader, workers, lease, deadline);
        } else if (mapId == OrbisPqPlan.MAP_REWARD) {
            rewardPhase(eim, leader, workers, lease, deadline);
        }
    }


    private static void corridorPhase(EventInstanceManager eim, Character leader, List<Character> workers,
                                      BotTaskMode.Lease lease, long deadline) throws InterruptedException {
        OrbisPqTask.clearArmed(workers);
        applyBoost(workers, OrbisPqPlan.MAP_JAIL, OrbisPqPlan.CORRIDOR_JUMP_BOOST_STAT, "corridor");
        OrbisPqTask.remindLeader(eim, leader, "bonus-corridor",
                "@nvshen 监狱线（奖励时间）：走廊三个门 5 / 4 / 6 分别进监狱 I / II / III，"
                        + "机器人解谜后带羽毛回来。");
        while (OrbisPqTask.canContinueHere(eim, leader, leader.getMap(), deadline, lease)
                && leader.getMapId() == OrbisPqPlan.MAP_JAIL) {
            OrbisPqTask.nap(1_500L, eim);
        }
    }


    private static void prisonPhase(EventInstanceManager eim, Character leader, List<Character> workers,
                                    BotTaskMode.Lease lease, long deadline) throws InterruptedException {
        MapleMap map = leader.getMap();
        int prisonId = map.getId();
        OrbisPqTask.clearArmed(workers);

        Character solver = pickJailSolver(eim, workers, map);
        if (solver == null) {
            log.info("[nvshen] jail-no-solver map={} aliveBots={}", prisonId,
                    OrbisPqTask.aliveOnMap(workers, map).size());
            OrbisPqTask.nap(600L, eim);
            return;
        }
        long solveDeadline = System.currentTimeMillis() + OrbisPqPlan.JAIL_SOLVE_BUDGET_MS;

        int seq = readJailCombo(eim, prisonId);
        if (seq < 0) {
            triggerJailTopGate(solver, eim, map, solveDeadline);
            seq = readJailCombo(eim, prisonId);
        }
        log.info("[nvshen] jail-scan map={} solver={} combo={} mobs={} leverStates={}",
                prisonId, solver.getId(), seq < 0 ? "(null)" : seq,
                map.countMonsters(), leverStates(map, prisonId));

        if (seq == 0) {
            log.info("[nvshen] jail-combo-zero map={}（组合为 0 ⇒ 脚本直接放行，无需推杆）", prisonId);
            triggerJailTopGate(solver, eim, map, solveDeadline);
            return;
        }
        if (seq < 0) {
            OrbisPqTask.remindLeader(eim, leader, "bonus-jail-nocombo",
                    "@nvshen 监狱线：拿不到拉杆组合，机器人改为清怪过门。");
            clearJailMobsFallback(workers, map, eim, leader, solveDeadline);
            triggerJailTopGate(solver, eim, map, solveDeadline);
            return;
        }

        int aligned = alignJailLevers(solver, map, prisonId, seq, solveDeadline);
        int need = OrbisPqPlan.jailLeverCount(prisonId);
        boolean solved = aligned >= need;

        if (!solved) {
            log.info("[nvshen] jail-fallback-clear map={} aligned={}/{} reason=levers", prisonId, aligned, need);
            OrbisPqTask.remindLeader(eim, leader, "bonus-jail-fallback",
                    "@nvshen 监狱线：拉杆推不动，机器人改为清光本监狱怪物过门。");
            clearJailMobsFallback(workers, map, eim, leader, solveDeadline);
        }
        boolean moved = triggerJailTopGate(solver, eim, map, solveDeadline);
        if (!moved && solved) {
            log.info("[nvshen] jail-portal-blocked map={} solver={} pos={}（杆已对却没送走，下一拍重试）",
                    prisonId, solver.getId(), solver.getPosition());
        }
    }

    private static Character pickJailSolver(EventInstanceManager eim, List<Character> workers, MapleMap map) {
        List<Character> alive = OrbisPqTask.aliveOnMap(workers, map);
        if (alive.isEmpty()) {
            return null;
        }
        int recorded = 0;
        try {
            String raw = eim.getProperty(PROP_JAIL_SOLVER);
            recorded = raw == null ? 0 : Integer.parseInt(raw.trim());
        } catch (NumberFormatException ignored) {
            recorded = 0;
        }
        for (Character bot : alive) {
            if (bot.getId() == recorded) {
                return bot;
            }
        }
        Character picked = alive.get(0);
        try {
            eim.setProperty(PROP_JAIL_SOLVER, String.valueOf(picked.getId()));
        } catch (RuntimeException ignored) {
        }
        log.info("[nvshen] jail-solver-assign bot={} candidates={}", picked.getId(), alive.size());
        return picked;
    }

    private static int readJailCombo(EventInstanceManager eim, int prisonMapId) {
        String raw = eim.getProperty(PROP_JAIL_PREFIX + jailNumber(prisonMapId));
        if (raw == null || raw.isEmpty()) {
            return -1;
        }
        try {
            return Integer.parseInt(raw.trim());
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    private static int jailNumber(int prisonMapId) {
        return (prisonMapId / 10) % 10;
    }

    private static String leverStates(MapleMap map, int prisonMapId) {
        StringBuilder sb = new StringBuilder();
        int count = OrbisPqPlan.jailLeverCount(prisonMapId);
        for (int i = 1; i <= count; i++) {
            Reactor lever = map.getReactorByName("lever" + i);
            sb.append(lever == null ? '?' : lever.getState() >= 1 ? '1' : '0');
        }
        return sb.toString();
    }

    private static int alignJailLevers(Character bot, MapleMap map, int prisonMapId, int seq, long deadline)
            throws InterruptedException {
        List<Point> anchors = OrbisPqPlan.jailLeversOf(prisonMapId);
        int count = OrbisPqPlan.jailLeverCount(prisonMapId);
        int aligned = 0;
        for (int i = 1; i <= count; i++) {
            Reactor lever = map.getReactorByName("lever" + i);
            if (lever == null) {
                log.info("[nvshen] jail-lever-missing map={} idx={}", prisonMapId, i);
                continue;
            }
            if (lever.getId() != OrbisPqPlan.REACTOR_LEVER) {
                log.warn("[nvshen] jail-lever-id-mismatch map={} idx={} id={} expect={}",
                        prisonMapId, i, lever.getId(), OrbisPqPlan.REACTOR_LEVER);
                continue;
            }
            int want = OrbisPqPlan.jailComboTargetState(seq, i);
            if (lever.getState() == want) {
                aligned++;
                continue;
            }
            Point anchor = anchors.get(i - 1);
            boolean done = false;
            for (int attempt = 1; attempt <= OrbisPqPlan.JAIL_LEVER_TRY_MAX && !done
                    && System.currentTimeMillis() < deadline; attempt++) {
                Point stand = OrbisPqTask.cloudStandTarget(map, lever);
                long legDeadline = Math.min(deadline,
                        System.currentTimeMillis() + OrbisPqPlan.JAIL_LEVER_LEG_BUDGET_MS);
                if (stand == null || !OrbisPqTask.waitArrive(bot, stand, legDeadline)) {
                    log.info("[nvshen] jail-lever-retry map={} idx={} attempt={}/{} reason=arrive anchor={} pos={}",
                            prisonMapId, i, attempt, OrbisPqPlan.JAIL_LEVER_TRY_MAX, anchor, bot.getPosition());
                    continue;
                }
                if (!OrbisPqTask.awaitStableGround(bot, deadline)) {
                    log.info("[nvshen] jail-lever-retry map={} idx={} attempt={}/{} reason=unstable pos={}",
                            prisonMapId, i, attempt, OrbisPqPlan.JAIL_LEVER_TRY_MAX, bot.getPosition());
                    continue;
                }
                try {
                    BotAttack.basicSwing(bot);
                    lever.hitReactor(bot.getClient());
                } catch (RuntimeException ex) {
                    log.warn("[nvshen] jail-lever-hit-fail map={} idx={} err={}", prisonMapId, i, ex.toString());
                }
                OrbisPqTask.sleepQuiet(150L);
                done = lever.getState() == want;
                log.info("[nvshen] jail-lever-pushed map={} idx={} want={} state={} attempt={}/{} pos={}",
                        prisonMapId, i, want, lever.getState(), attempt, OrbisPqPlan.JAIL_LEVER_TRY_MAX,
                        bot.getPosition());
            }
            if (done) {
                aligned++;
            }
        }
        return aligned;
    }

    private static void clearJailMobsFallback(List<Character> workers, MapleMap map,
                                              EventInstanceManager eim, Character leader, long deadline)
            throws InterruptedException {
        while (map.countMonsters() > 0 && System.currentTimeMillis() < deadline
                && OrbisPqTask.canContinueHere(eim, leader, map, deadline, null)) {
            boolean acted = false;
            for (Character worker : OrbisPqTask.aliveOnMap(workers, map)) {
                Monster mob = OrbisPqTask.nearestHostile(worker, map);
                if (mob == null) {
                    continue;
                }
                OrbisPqTask.fight(worker, mob);
                acted = true;
            }
            if (!acted) {
                OrbisPqTask.nap(300L, eim);
            } else {
                OrbisPqTask.nap(120L, eim);
            }
        }
    }

    private static boolean triggerJailTopGate(Character bot, EventInstanceManager eim, MapleMap map,
                                              long deadline) throws InterruptedException {
        int prisonId = map.getId();
        Portal portal = OrbisPqTask.findPortalAt(map, OrbisPqPlan.jailTopGateOf(prisonId));
        if (portal == null) {
            log.info("[nvshen] jail-gate-missing map={}", prisonId);
            return false;
        }
        long legDeadline = Math.min(deadline,
                System.currentTimeMillis() + OrbisPqPlan.JAIL_LEVER_LEG_BUDGET_MS);
        if (!OrbisPqTask.waitArrive(bot, portal.getPosition(), legDeadline)) {
            log.info("[nvshen] jail-gate-arrive-failed map={} bot={} gate={} pos={}",
                    prisonId, bot.getId(), portal.getPosition(), bot.getPosition());
            return false;
        }
        if (!OrbisPqTask.awaitStandStill(bot, OrbisPqPlan.JAIL_PORTAL_HOLD_MS, legDeadline)) {
            log.info("[nvshen] jail-gate-not-steady map={} bot={} pos={}",
                    prisonId, bot.getId(), bot.getPosition());
            return false;
        }
        final Portal picked = portal;
        MapleMap target = eim.getMapInstance(OrbisPqPlan.jailHiddenRoomFor(prisonId));
        if (target == null) {
            log.info("[nvshen] jail-hidden-instance-missing map={} target={}",
                    prisonId, OrbisPqPlan.jailHiddenRoomFor(prisonId));
            return false;
        }
        boolean moved = BotMapChangeLifecycle.changeMapWithinTask(bot, eim, target,
                () -> GCMovement.enterPortal(bot, picked));
        log.info("[nvshen] jail-gate-trigger map={} bot={} moved={} to={}",
                prisonId, bot.getId(), moved, bot.getMapId());
        return moved;
    }


    private static void hiddenRoomPhase(EventInstanceManager eim, Character leader, List<Character> workers,
                                        BotTaskMode.Lease lease, long deadline) throws InterruptedException {
        MapleMap map = leader.getMap();
        OrbisPqTask.arm(workers, List.of(OrbisPqPlan.FEATHER));

        Reactor box = OrbisPqTask.reactorById(map, OrbisPqPlan.REACTOR_JAIL_FEATHER_BOX);
        Character worker = firstAlive(workers, map);
        if (worker == null) {
            log.info("[nvshen] jail-box-no-worker map={}", map.getId());
            return;
        }
        if (box != null && box.isActive() && box.getState() < OrbisPqPlan.JAIL_FEATHER_BOX_TERMINAL_STATE) {
            Point stand = OrbisPqTask.cloudStandTarget(map, box);
            long legDeadline = Math.min(deadline,
                    System.currentTimeMillis() + OrbisPqPlan.JAIL_LEVER_LEG_BUDGET_MS);
            if (stand != null && OrbisPqTask.waitArrive(worker, stand, legDeadline)
                    && OrbisPqTask.awaitStableGround(worker, deadline)) {
                OrbisPqTask.hitReactorUntilDead(worker, map, box,
                        OrbisPqPlan.JAIL_FEATHER_BOX_TERMINAL_STATE, OrbisPqPlan.JAIL_BOX_MAX_HITS);
                log.info("[nvshen] jail-box-broken map={} bot={} state={}",
                        map.getId(), worker.getId(), box.getState());
            }
        }

        long sweepUntil = Math.min(deadline, System.currentTimeMillis() + 8_000L);
        Map<Integer, Integer> claims = new HashMap<>();
        while (System.currentTimeMillis() < sweepUntil
                && OrbisPqTask.canContinueHere(eim, leader, map, deadline, lease)) {
            boolean picked = false;
            for (Character bot : OrbisPqTask.aliveOnMap(workers, map)) {
                if (OrbisPqTask.priorityPickup(bot, map, OrbisPqPlan.FEATHER, claims, workers)) {
                    picked = true;
                    break;
                }
            }
            if (!picked) {
                break;
            }
        }
        Character holder = OrbisPqTask.firstWithItems(workers, map, OrbisPqPlan.FEATHER, 1);
        if (holder != null) {
            log.info("[nvshen] jail-feather-picked map={} bot={} held={}",
                    map.getId(), holder.getId(), holder.getItemQuantity(OrbisPqPlan.FEATHER, false));
            OrbisPqTask.handoffToLeader(leader, holder,
                    leader.getMap() == null ? map : leader.getMap(),
                    OrbisPqPlan.FEATHER, deadline, lease);
            OrbisPqTask.remindLeader(eim, leader, "bonus-jail-feather",
                    "@nvshen 监狱线：女神羽毛已到手（5 根可在入口找 Wonky 换女神手镯）。");
        } else {
            OrbisPqTask.remindLeader(eim, leader, "bonus-jail-feather-miss",
                    "@nvshen 监狱线：羽毛箱已敲开，羽毛还在地上——机器人会把它捡起来并跟着队长交付。");
        }
    }


    private static void darkPhase(EventInstanceManager eim, Character leader, List<Character> workers,
                                  BotTaskMode.Lease lease, long deadline) throws InterruptedException {
        MapleMap map = leader.getMap();
        OrbisPqTask.arm(workers, OrbisPqPlan.DIARY_PAGES);
        Map<Integer, Integer> claims = new HashMap<>();
        boolean pageHandoffDone = false;

        while (OrbisPqTask.canContinueHere(eim, leader, map, deadline, lease)
                && leader.getMapId() == OrbisPqPlan.MAP_DARK) {
            for (Character bot : OrbisPqTask.aliveOnMap(workers, map)) {
                for (int page : OrbisPqPlan.DIARY_PAGES) {
                    if (OrbisPqTask.priorityPickup(bot, map, page, claims, workers)) {
                        break;
                    }
                }
            }
            if (map.countMonsters() > 0) {
                for (Character bot : OrbisPqTask.aliveOnMap(workers, map)) {
                    Monster mob = OrbisPqTask.nearestHostile(bot, map);
                    if (mob != null) {
                        OrbisPqTask.fight(bot, mob);
                    }
                }
                OrbisPqTask.remindLeader(eim, leader, "bonus-dark",
                        "@nvshen 黑暗之室（奖励时间）：机器人正在清怪并收集女神日记残页。");
                OrbisPqTask.nap(BONUS_PICKUP_POLL_MS, eim);
                continue;
            }
            long sweepStart = System.currentTimeMillis();
            long sweepHardDeadline = Math.min(deadline, sweepStart + OrbisPqPlan.DARK_SWEEP_MAX_MS);
            long quietUntil = sweepStart + OrbisPqPlan.DARK_SWEEP_QUIET_MS;
            while (System.currentTimeMillis() < quietUntil
                    && System.currentTimeMillis() < sweepHardDeadline
                    && OrbisPqTask.canContinueHere(eim, leader, map, deadline, lease)) {
                if (!pickupAnyDiaryPage(workers, map, claims)) {
                    break;
                }
                quietUntil = Math.min(System.currentTimeMillis() + OrbisPqPlan.DARK_SWEEP_QUIET_MS,
                        sweepHardDeadline);
            }
            if (!pageHandoffDone) {
                handoffDiaryPages(eim, leader, workers, map, deadline, lease);
                pageHandoffDone = true;
            }
            OrbisPqTask.triggerEventNpcSilent(leader, OrbisPqPlan.MAP_DARK, "dark-release", "dark");
            log.info("[nvshen] dark-clear-done map={} leader={} zombies=0", map.getId(), leader.getId());
            OrbisPqTask.remindLeader(eim, leader, "bonus-dark-done",
                    "@nvshen 黑暗之室已清空，残页已归集到你背包——与易克对话即可带全队进奖励房。");
            OrbisPqTask.nap(1_500L, eim);
        }
    }

    private static boolean pickupAnyDiaryPage(List<Character> workers, MapleMap map,
                                              Map<Integer, Integer> claims) {
        for (Character bot : OrbisPqTask.aliveOnMap(workers, map)) {
            for (int page : OrbisPqPlan.DIARY_PAGES) {
                if (OrbisPqTask.priorityPickup(bot, map, page, claims, workers)) {
                    return true;
                }
            }
        }
        return false;
    }

    private static void handoffDiaryPages(EventInstanceManager eim, Character leader, List<Character> workers,
                                          MapleMap map, long deadline,
                                          BotTaskMode.Lease lease) throws InterruptedException {
        for (int page : OrbisPqPlan.DIARY_PAGES) {
            Character holder = OrbisPqTask.firstWithItems(workers, map, page, 1);
            if (holder == null || holder == leader) {
                continue;
            }
            OrbisPqTask.handoffToLeader(leader, holder, map, page, deadline, lease);
        }
        int held = 0;
        for (int page : OrbisPqPlan.DIARY_PAGES) {
            if (leader.getItemQuantity(page, false) > 0) {
                held++;
            }
        }
        log.info("[nvshen] diary-progress leader={} pages={}/{}", leader.getId(), held,
                OrbisPqPlan.DIARY_PAGES.size());
        OrbisPqTask.remindLeader(eim, leader, "bonus-diary-progress",
                "@nvshen 女神日记残页：队长背包已收集 " + held + "/" + OrbisPqPlan.DIARY_PAGES.size()
                        + " 张（可跨多次挑战累积；集齐 10 张后与女神对话可合成《女神的日记本》）。");
    }


    private static void rewardPhase(EventInstanceManager eim, Character leader, List<Character> workers,
                                    BotTaskMode.Lease lease, long deadline) throws InterruptedException {
        MapleMap map = leader.getMap();
        OrbisPqTask.clearArmed(workers);
        applyBoost(workers, OrbisPqPlan.MAP_REWARD, OrbisPqPlan.REWARD_JUMP_BOOST_STAT, "reward");

        List<Reactor> boxes = new ArrayList<>();
        for (org.gms.server.maps.MapObject o : map.getMapObjectsInRange(new Point(0, 0),
                Double.POSITIVE_INFINITY, List.of(org.gms.server.maps.MapObjectType.REACTOR))) {
            Reactor r = (Reactor) o;
            if (r.getId() == OrbisPqPlan.REACTOR_REWARD_BOX) {
                boxes.add(r);
            }
        }
        List<List<Point>> columns = OrbisPqPlan.rewardBoxColumnGroups(
                boxes.stream().map(Reactor::getPosition).toList());
        List<Point> columnOrder = new ArrayList<>();
        for (List<Point> column : columns) {
            columnOrder.addAll(column);
        }
        if (columnOrder.size() == boxes.size()) {
            Map<Point, Reactor> byPos = new java.util.HashMap<>();
            for (Reactor box : boxes) {
                byPos.put(box.getPosition(), box);
            }
            List<Reactor> reordered = new ArrayList<>(boxes.size());
            for (Point p : columnOrder) {
                Reactor r = byPos.remove(p);
                if (r != null) {
                    reordered.add(r);
                }
            }
            if (reordered.size() == boxes.size()) {
                boxes = reordered;
            }
        }
        if (boxes.size() != OrbisPqPlan.REWARD_BOX_COUNT) {
            log.info("[nvshen] reward-box-count map={} found={} expect={}",
                    map.getId(), boxes.size(), OrbisPqPlan.REWARD_BOX_COUNT);
        }
        List<Character> alive = OrbisPqTask.aliveOnMap(workers, map);
        if (alive.isEmpty()) {
            log.info("[nvshen] reward-no-worker map={}", map.getId());
            return;
        }
        String planSignature = alive.size() + "x" + boxes.size() + ":"
                + boxes.stream().map(Reactor::getObjectId).toList();
        boolean planChanged = !planSignature.equals(eim.getProperty(PROP_REWARD_BIND));
        if (planChanged) {
            eim.setProperty(PROP_REWARD_BIND, planSignature);
            log.info("[nvshen] reward-bind map={} bots={} boxes={}", map.getId(), alive.size(), boxes.size());
        }

        long hitDeadline = Math.min(deadline, System.currentTimeMillis() + OrbisPqPlan.REWARD_HIT_BUDGET_MS);
        List<Integer> columnSizes = new ArrayList<>();
        for (List<Point> column : columns) {
            columnSizes.add(column.size());
        }
        List<int[]> ranges = OrbisPqPlan.rewardWorkerRanges(columnSizes, alive.size());
        List<Future<Boolean>> futures = new ArrayList<>();
        List<Character> submitted = new ArrayList<>();
        for (int index = 0; index < alive.size(); index++) {
            Character worker = alive.get(index);
            int from = index < ranges.size() ? ranges.get(index)[0] : 0;
            int to = index < ranges.size() ? ranges.get(index)[1] : 0;
            List<Reactor> bound = new ArrayList<>();
            for (int i = from; i < to && i < boxes.size(); i++) {
                bound.add(boxes.get(i));
            }
            bound.sort((a, b) -> OrbisPqPlan.rewardBoxOrder().compare(a.getPosition(), b.getPosition()));
            if (planChanged) {
                log.info("[nvshen] reward-plan bot={} index={}/{} range=[{},{}) bound={}", worker.getId(),
                        index + 1, alive.size(), from, to,
                        bound.stream().map(Reactor::getObjectId).toList());
            }
            submitted.add(worker);
            futures.add(ExecutorServiceManager.getVirtualThreadExecutorService().submit(
                    () -> rewardWorker(eim, leader, worker, map, bound, hitDeadline, lease)));
        }
        int worked = 0;
        for (int i = 0; i < futures.size(); i++) {
            try {
                if (futures.get(i).get()) {
                    worked++;
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return;
            } catch (ExecutionException e) {
                log.warn("[nvshen] reward-worker failed bot={} err={}", submitted.get(i).getId(), e.getCause());
            }
        }
        if (worked > 0) {
            log.info("[nvshen] reward-round map={} bots={} boxes={} workedWorkers={}",
                    map.getId(), alive.size(), boxes.size(), worked);
        }
        List<Reactor> leftover = new ArrayList<>();
        for (Reactor box : boxes) {
            if (box.isActive() && box.getState() < OrbisPqPlan.REWARD_BOX_TERMINAL_STATE) {
                leftover.add(box);
            }
        }
        if (!leftover.isEmpty()) {
            Map<Integer, List<Reactor>> closerPlan = assignLeftoverToNearest(alive, leftover);
            if (BotLogThrottle.due("reward-leftover-" + map.getId())) {
                StringBuilder detail = new StringBuilder();
                for (Map.Entry<Integer, List<Reactor>> e : closerPlan.entrySet()) {
                    detail.append(e.getKey()).append('=')
                            .append(e.getValue().stream().map(Reactor::getObjectId).toList())
                            .append(' ');
                }
                log.info("[nvshen] reward-leftover map={} boxes={} plan=[{}]"
                                + "（并行轮后仍有箱没敲开 → 按就近派给对应台并发补打）",
                        map.getId(), leftover.stream().map(Reactor::getObjectId).toList(), detail.toString().trim());
            }
            Map<Integer, Character> byId = new HashMap<>();
            for (Character bot : alive) {
                byId.put(bot.getId(), bot);
            }
            List<Future<Boolean>> closerFutures = new ArrayList<>();
            for (Map.Entry<Integer, List<Reactor>> e : closerPlan.entrySet()) {
                Character closer = byId.get(e.getKey());
                if (closer == null) {
                    continue;
                }
                List<Reactor> closerBoxes = e.getValue();
                long closerDeadline = Math.min(deadline,
                        System.currentTimeMillis() + OrbisPqPlan.REWARD_HIT_BUDGET_MS);
                closerFutures.add(ExecutorServiceManager.getVirtualThreadExecutorService().submit(
                        () -> rewardWorker(eim, leader, closer, map, closerBoxes, closerDeadline, lease)));
            }
            for (Future<Boolean> f : closerFutures) {
                try {
                    if (f.get()) {
                        worked++;
                    }
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    return;
                } catch (ExecutionException e) {
                    log.warn("[nvshen] reward-leftover-worker failed err={}", e.getCause());
                }
            }
        }
        boolean allDone = true;
        for (Reactor box : boxes) {
            if (box.isActive() && box.getState() < OrbisPqPlan.REWARD_BOX_TERMINAL_STATE) {
                allDone = false;
                break;
            }
        }
        if (allDone) {
            OrbisPqTask.remindLeader(eim, leader, "bonus-reward-done",
                    "@nvshen 奖励房箱子已全部敲开——请队长与女神对话离开（本图的门都不是出口）。");
        } else {
            OrbisPqTask.remindLeader(eim, leader, "bonus-reward",
                    "@nvshen 奖励房（奖励时间）：机器人正在敲箱，队长可直接与女神对话离场。");
        }
    }

    private static boolean rewardWorker(EventInstanceManager eim, Character leader, Character bot,
                                        MapleMap map, List<Reactor> bound, long hitDeadline,
                                        BotTaskMode.Lease lease) {
        boolean worked = false;
        java.util.Set<Integer> abandonedOnce = new java.util.HashSet<>();
        for (Reactor box : bound) {
            if (!OrbisPqTask.canContinue(eim, leader, hitDeadline, lease)
                    || bot == null || !bot.isAlive() || bot.getMap() != map) {
                return worked;
            }
            if (!box.isActive() || box.getState() >= OrbisPqPlan.REWARD_BOX_TERMINAL_STATE) {
                continue;
            }
            Point stand = OrbisPqTask.cloudStandTarget(map, box);
            long legDeadline = Math.min(hitDeadline,
                    System.currentTimeMillis() + OrbisPqPlan.REWARD_BOX_LEG_BUDGET_MS);
            if (stand == null || !OrbisPqTask.waitArrive(bot, stand, legDeadline)) {
                if (BotLogThrottle.due("reward-box-arrive-failed-" + bot.getId() + "-" + box.getObjectId())) {
                    log.info("[nvshen] reward-box-arrive-failed bot={} box={} pos={}",
                            bot.getId(), box.getObjectId(), bot.getPosition());
                }
                if (!abandonedOnce.contains(box.getObjectId())) {
                    abandonedOnce.add(box.getObjectId());
                    GCMovement.retryMoveOnNewBranch(bot, stand.x, stand.y,
                            (bot.getId() + box.getObjectId()) % 4 + 1);
                }
                continue;
            }
            if (!OrbisPqTask.awaitStandStill(bot, OrbisPqPlan.REWARD_BOX_HOLD_MS, legDeadline)) {
                if (BotLogThrottle.due("reward-box-standstill-failed-" + bot.getId() + "-" + box.getObjectId())) {
                    log.info("[nvshen] reward-box-standstill-failed bot={} box={} pos={}",
                            bot.getId(), box.getObjectId(), bot.getPosition());
                }
                GCMovement.dismountRope(bot, 0);
                if (!abandonedOnce.contains(box.getObjectId())) {
                    abandonedOnce.add(box.getObjectId());
                    GCMovement.retryMoveOnNewBranch(bot, stand.x, stand.y,
                            (bot.getId() + box.getObjectId()) % 4 + 1);
                }
                continue;
            }
            OrbisPqTask.hitReactorUntilDead(bot, map, box,
                    OrbisPqPlan.REWARD_BOX_TERMINAL_STATE, OrbisPqPlan.JAIL_BOX_MAX_HITS);
            if (!box.isActive() || box.getState() >= OrbisPqPlan.REWARD_BOX_TERMINAL_STATE) {
                worked = true;
                log.info("[nvshen] reward-box-broken bot={} box={} state={}",
                        bot.getId(), box.getObjectId(), box.getState());
            }
        }
        return worked;
    }

    private static Map<Integer, List<Reactor>> assignLeftoverToNearest(List<Character> alive,
                                                                       List<Reactor> leftover) {
        Map<Integer, List<Reactor>> plan = new HashMap<>();
        if (alive == null || alive.isEmpty()) {
            return plan;
        }
        List<Reactor> pending = new ArrayList<>(leftover);
        pending.sort((a, b) -> Integer.compare(nearestDistance(b, alive), nearestDistance(a, alive)));
        for (Reactor box : pending) {
            Point bp = box.getPosition();
            Character best = null;
            int bestCount = Integer.MAX_VALUE;
            int bestDist = Integer.MAX_VALUE;
            for (Character bot : alive) {
                int count = plan.getOrDefault(bot.getId(), List.of()).size();
                int dist = manhattan(bp, bot.getPosition());
                if (count < bestCount || (count == bestCount && dist < bestDist)) {
                    bestCount = count;
                    bestDist = dist;
                    best = bot;
                }
            }
            if (best != null) {
                plan.computeIfAbsent(best.getId(), k -> new ArrayList<>()).add(box);
            }
        }
        for (List<Reactor> list : plan.values()) {
            list.sort((a, b) -> OrbisPqPlan.rewardBoxOrder().compare(a.getPosition(), b.getPosition()));
        }
        return plan;
    }

    private static int nearestDistance(Reactor box, List<Character> alive) {
        Point bp = box == null ? null : box.getPosition();
        int best = Integer.MAX_VALUE;
        for (Character bot : alive) {
            int d = manhattan(bp, bot.getPosition());
            if (d < best) {
                best = d;
            }
        }
        return best == Integer.MAX_VALUE ? 0 : best;
    }

    private static int manhattan(Point a, Point b) {
        if (a == null || b == null) {
            return Integer.MAX_VALUE / 4;
        }
        return Math.abs(a.x - b.x) + Math.abs(a.y - b.y);
    }


    private static Character firstAlive(List<Character> workers, MapleMap map) {
        List<Character> alive = OrbisPqTask.aliveOnMap(workers, map);
        return alive.isEmpty() ? null : alive.get(0);
    }

    private static void applyBoost(List<Character> workers, int mapId, int jumpStat, String tag) {
        int applied = 0;
        for (Character worker : workers) {
            if (worker == null || !worker.isAlive() || worker.getMapId() != mapId) {
                continue;
            }
            GCMovement.boostJump(worker, mapId, jumpStat);
            applied++;
        }
        if (applied > 0 && BotLogThrottle.due("bonus-jump-boost-" + tag + "-" + mapId)) {
            log.info("[nvshen] bonus-jump-boost tag={} map={} applied={} stat={}", tag, mapId, applied, jumpStat);
        }
    }
}
