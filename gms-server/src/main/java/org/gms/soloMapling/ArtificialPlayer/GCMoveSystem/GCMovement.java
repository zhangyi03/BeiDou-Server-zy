package org.gms.soloMapling.ArtificialPlayer.GCMoveSystem;

import org.gms.soloMapling.ArtificialPlayer.BotRuntime.BotLogPartyScope;
import org.gms.soloMapling.ArtificialPlayer.BotRuntime.BotLogThrottle;
import org.gms.soloMapling.ArtificialPlayer.BotRuntime.BotRuntimeConstants;
import org.gms.client.Character;
import org.gms.soloMapling.ArtificialPlayer.BotRuntime.BotMapFreeze;
import org.gms.soloMapling.ArtificialPlayer.BotRuntime.BotTaskMode;
import org.gms.net.server.world.PartyCharacter;
import org.gms.server.maps.MapleMap;
import org.gms.server.maps.Portal;
import org.gms.server.maps.Rope;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.gms.soloMapling.movement.MovementCommands;
import org.gms.soloMapling.ArtificialPlayer.BotTypes.LudiPQ.LudiFloorClampTable;
import org.gms.soloMapling.server.ExecutorServiceManager;

import java.awt.Point;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;

public final class GCMovement {
    private GCMovement() {
    }

    private static final Logger log = LoggerFactory.getLogger(GCMovement.class);

    private static final Map<Integer, BotMovementState> STATES = new ConcurrentHashMap<>();
    private static final Map<Integer, Runnable> ARRIVAL_CALLBACKS = new ConcurrentHashMap<>();
    private static final Map<Integer, Long> MOVEMENT_FREEZE_UNTIL_MS = new ConcurrentHashMap<>();
    private static final long ABANDONED_MOVE_RESULT_TTL_MS = 30_000L;

    private static final Map<Integer, Long> FOLLOW_REJECT_LOG_AT = new ConcurrentHashMap<>();
    private static final long FOLLOW_REJECT_LOG_INTERVAL_MS = 10_000L;

    private static void logFollowReject(Character bot, Character target, String reason) {
        if (bot == null) {
            return;
        }
        if (!BotLogPartyScope.allows(bot)) {
            return;
        }
        long now = System.currentTimeMillis();
        Long last = FOLLOW_REJECT_LOG_AT.get(bot.getId());
        if (last != null && now - last < FOLLOW_REJECT_LOG_INTERVAL_MS) {
            return;
        }
        FOLLOW_REJECT_LOG_AT.put(bot.getId(), now);
        log.info("[follow] REJECT bot={} target={} botMap={} targetMap={} reason={}",
                bot.getName(),
                target == null ? "null" : target.getName(),
                bot.getMap() == null ? -1 : bot.getMapId(),
                target == null || target.getMap() == null ? -1 : target.getMapId(),
                reason);
    }


    public static void enable(Character bot) {
        if (bot == null) {
            return;
        }
        if (!bot.isAlive()) {
            BotMovementState state = STATES.get(bot.getId());
            if (state != null) {
                GCMovementDriver.stop(state);
            }
            GCFidget.cancel(bot);
            return;
        }
        for (;;) {
            BotMovementState state = getOrCreateState(bot);
            boolean shouldStart;
            synchronized (state) {
                if (STATES.get(bot.getId()) != state) {
                    continue;
                }
                if (state.retired) {
                    return;
                }
                state.disableRequested.set(false);
                shouldStart = state.tickStopped;
            }
            if (shouldStart) {
                GCMovementDriver.start(state);
            }
            return;
        }
    }

    private static BotMovementState getOrCreateState(Character bot) {
        ObserverTracker.ensureStarted();
        return STATES.computeIfAbsent(bot.getId(), id -> {
            BotMovementState st = new BotMovementState(bot, null);
            st.movementProfile = BotMovementProfile.fromCharacter(bot);
            if (bot.getMap() != null) {
                st.lastMapId = bot.getMapId();
                st.lastMap = bot.getMap();
                st.fhIndex = BotMovementManager.buildFhIndex(bot.getMap());
                Point cur = bot.getPosition();
                Point ground = BotPhysicsEngine.findGroundPoint(bot.getMap(), new Point(cur.x, cur.y - 1));
                BotPhysicsEngine.teleportTo(st, bot, ground != null ? ground : cur, "state-init");
                BotMovementManager.resetEntryStateAfterTeleport(st);
                BotNavigationGraphProvider.warmGraphAsync(bot.getMap(), st.movementProfile);
            }
            if (BotLogThrottle.due("state-create." + bot.getId(), 5_000L)) {
                log.info("state-create bot={} oid={} map={} pos={} caller={}",
                        bot.getName(), bot.getId(), bot.getMapId(), bot.getPosition(), stateCreateCaller());
            }
            return st;
        });
    }

    /**
     * 诊断用：记录「谁建了移动状态」，方便定位锁/移动异常的触发链路。
     * 跳过 GCMovement 自身及其 lambda 帧、以及 JDK 内部帧（computeIfAbsent 之类），
     * 只取第一个真正的外部调用方。
     */
    private static String stateCreateCaller() {
        for (StackTraceElement el : new Throwable().getStackTrace()) {
            String cn = el.getClassName();
            if (cn.startsWith(GCMovement.class.getName()) || cn.startsWith("java.") || cn.startsWith("jdk.")) {
                continue;
            }
            String simple = cn.substring(cn.lastIndexOf('.') + 1);
            return simple + "." + el.getMethodName() + ":" + el.getLineNumber();
        }
        return "?";
    }

    public static void disable(Character bot) {
        if (bot == null) {
            return;
        }
        GCFollow.cancel(bot);
        GCTravel.cancel(bot);
        GCFidget.cancel(bot);
        BotMovementState st = STATES.get(bot.getId());
        if (st != null) {
            st.disableRequested.set(true);
            GCMovementDriver.stopWhenIdle(st, () -> finishDisable(bot, st));
        }
        ARRIVAL_CALLBACKS.remove(bot.getId());
    }

    public static void resetAll() {
        for (BotMovementState state : new ArrayList<>(STATES.values())) {
            disable(state.bot);
        }
        GCFollow.cancelAll();
        GCTravel.cancelAll();
        GCFidget.cancelAll();
        ARRIVAL_CALLBACKS.clear();
    }

    public static boolean isEnabled(Character bot) {
        if (bot == null) {
            return false;
        }
        BotMovementState state = STATES.get(bot.getId());
        return state != null && !state.retired && !state.disableRequested.get();
    }

    public static void boostSpeed(Character bot, int mapId, double multiplier) {
        BotMovementBoost.register(bot, mapId, multiplier);
        refreshProfileNow(bot);
    }

    public static void clearSpeedBoost(Character bot) {
        if (BotMovementBoost.hasSpeed(bot)) {
            BotMovementBoost.clear(bot);
            refreshProfileNow(bot);
        }
    }

    public static void boostJump(Character bot, int mapId, int jumpStat) {
        BotMovementBoost.registerJump(bot, mapId, jumpStat);
        BotMovementBoost.registerMovementSkillsExempt(bot, mapId);
        refreshProfileNow(bot);
    }

    public static void clearJumpBoost(Character bot) {
        if (BotMovementBoost.hasJump(bot) || BotMovementBoost.hasMovementSkillsExempt(bot)) {
            BotMovementBoost.clearJump(bot);
            BotMovementBoost.clearMovementSkillsExempt(bot);
            refreshProfileNow(bot);
        }
    }

    public static void exemptMovementSkillsLimit(Character bot, int mapId) {
        BotMovementBoost.registerMovementSkillsExempt(bot, mapId);
        refreshProfileNow(bot);
    }

    public static void clearMovementSkillsExemption(Character bot) {
        if (BotMovementBoost.hasMovementSkillsExempt(bot)) {
            BotMovementBoost.clearMovementSkillsExempt(bot);
            refreshProfileNow(bot);
        }
    }

    private static void refreshProfileNow(Character bot) {
        BotMovementState state = bot == null ? null : STATES.get(bot.getId());
        if (state == null) {
            return;
        }
        state.lastProfileRefreshMs = 0L;
        BotMovementManager.refreshMovementProfile(state);
    }

    static java.util.Collection<BotMovementState> enabledStates() {
        java.util.ArrayList<BotMovementState> states = new java.util.ArrayList<>();
        for (BotMovementState state : STATES.values()) {
            if (!state.retired && !state.disableRequested.get()) {
                states.add(state);
            }
        }
        return states;
    }

    private static void finishDisable(Character bot, BotMovementState state) {
        if (bot == null || state == null) {
            return;
        }
        boolean removed;
        synchronized (state) {
            if (!state.disableRequested.get() || STATES.get(bot.getId()) != state) {
                return;
            }
            removed = STATES.remove(bot.getId(), state);
            if (removed) {
                state.disableRequested.set(false);
            }
        }
        if (removed) {
            ARRIVAL_CALLBACKS.remove(bot.getId());
            MovementCommands.releaseMovementLock(bot);
        }
    }

    static void retireStateFromWatchdog(BotMovementState state) {
        if (state == null || state.bot == null) {
            return;
        }
        Character bot = state.bot;
        GCFollow.cancel(bot);
        GCTravel.cancel(bot);
        GCFidget.cancel(bot);
        ARRIVAL_CALLBACKS.remove(bot.getId());
        state.disableRequested.set(true);
        onRetiredStateReleased(state);
    }

    static void onRetiredStateReleased(BotMovementState state) {
        if (state == null || state.bot == null || state.tickRunning
                || state.tickExecutionGeneration.get() != -1L) {
            return;
        }
        Character bot = state.bot;
        if (STATES.remove(bot.getId(), state)) {
            state.disableRequested.set(false);
            ARRIVAL_CALLBACKS.remove(bot.getId());
            MovementCommands.releaseMovementLock(bot);
        }
    }


    public static void move(Character bot, int x, int y) {
        move(bot, x, y, null, false);
    }

    public static void moveOptimal(Character bot, int x, int y) {
        move(bot, x, y, null, true);
    }

    public static boolean enterPortal(Character bot, Portal portal) {
        if (isMovementFrozen(bot)) {
            return false;
        }
        return GCPortals.enter(bot, portal);
    }

    public static java.util.List<Point> sameMapPortalPositions(MapleMap map) {
        java.util.List<Point> doors = new ArrayList<>();
        if (map == null) {
            return doors;
        }
        for (Portal portal : map.getPortals()) {
            if (portal == null || portal.getTargetMapId() != map.getId()) {
                continue;
            }
            Point p = portal.getPosition();
            if (p != null) {
                doors.add(p);
            }
        }
        return doors;
    }

    public static java.util.List<Point> sameMapPortalPositions(Character bot) {
        return sameMapPortalPositions(bot == null ? null : bot.getMap());
    }

    public static void move(Character bot, int x, int y, Runnable onArrival) {
        move(bot, x, y, onArrival, false);
    }

    private static void move(Character bot, int x, int y, Runnable onArrival, boolean deterministicRoute) {
        if (bot == null || !bot.isAlive() || isMovementFrozen(bot)) {
            return;
        }
        clearChairBeforeMovement(bot);
        enable(bot);
        BotMovementState st = STATES.get(bot.getId());
        if (st == null || st.retired) {
            return;
        }
        st.optimalRouteTarget = deterministicRoute ? new Point(x, y) : null;
        Point target = new Point(x, y);
        clearExpiredAbandonedMove(st);
        if (isSamePreciseMoveTarget(st, target)) {
            return;
        }
        st.routeVariation = 0;
        if (!target.equals(st.lastAbandonedMoveTarget)) {
            clearAbandonedMove(st);
        }
        st.moveIntentGeneration.incrementAndGet();
        st.following = false;
        st.farmAnchor = null;
        st.farmAnchorMapId = -1;
        st.moveTarget = target;
        st.moveTargetPrecise = true;
        st.moveTargetSource = "gcmove";
        st.moveBestDist = Integer.MAX_VALUE;
        st.moveProgressAtMs = System.currentTimeMillis();
        if (onArrival != null) {
            ARRIVAL_CALLBACKS.put(bot.getId(), onArrival);
        } else {
            ARRIVAL_CALLBACKS.remove(bot.getId());
        }
    }

    public static boolean retryMoveOnNewBranch(Character bot, int x, int y, int branchAttempt) {
        if (bot == null || !bot.isAlive() || isMovementFrozen(bot)) {
            return false;
        }
        BotMovementState st = STATES.get(bot.getId());
        if (st == null || st.retired) {
            return false;
        }
        Point target = new Point(x, y);
        int variation = Math.max(1, branchAttempt);
        Runnable rescueAndRetry = () -> {
            clearAbandonedMove(st);
            st.routeVariation = variation;
            st.optimalRouteTarget = null;
            BotMovementManager.clearNavigationState(st);
            st.moveIntentGeneration.incrementAndGet();
            st.following = false;
            st.owner = null;
            st.resting = false;
            st.duckUntilMs = 0L;
            st.reactingUntilMs = 0L;
            st.farmAnchor = null;
            st.farmAnchorMapId = -1;
            st.moveTarget = target;
            st.moveTargetPrecise = true;
            st.moveTargetSource = "gcmove";
            st.moveBestDist = Integer.MAX_VALUE;
            st.moveProgressAtMs = System.currentTimeMillis();
            ARRIVAL_CALLBACKS.remove(bot.getId());
        };
        if (GCMovementDriver.runWhenIdle(st, rescueAndRetry)) {
            GCMovementDriver.restart(st);
        }
        enable(bot);
        return true;
    }

    public static void farmHere(Character bot, int x, int y) {
        if (bot == null || !bot.isAlive() || isMovementFrozen(bot)) {
            return;
        }
        clearChairBeforeMovement(bot);
        enable(bot);
        BotMovementState st = STATES.get(bot.getId());
        if (st == null || st.retired) {
            return;
        }
        st.moveIntentGeneration.incrementAndGet();
        st.following = false;
        st.farmAnchor = new Point(x, y);
        st.farmAnchorMapId = bot.getMapId();
        st.moveTarget = new Point(x, y);
        st.moveTargetPrecise = true;
        st.moveBestDist = Integer.MAX_VALUE;
        st.moveProgressAtMs = System.currentTimeMillis();
    }

    public static void follow(Character bot, Character target) {
        if (bot == null || target == null || !bot.isAlive() || isMovementFrozen(bot)) {
            logFollowReject(bot, target, "guard"
                    + (bot == null ? " botNull" : "")
                    + (target == null ? " targetNull" : "")
                    + (bot != null && !bot.isAlive() ? " dead" : "")
                    + (bot != null && isMovementFrozen(bot) ? " frozen" : ""));
            return;
        }
        clearChairBeforeMovement(bot);
        enable(bot);
        BotMovementState activeState = STATES.get(bot.getId());
        if (activeState == null || activeState.retired) {
            logFollowReject(bot, target, "state "
                    + (activeState == null ? "null" : "retired"));
            return;
        }
        if (System.currentTimeMillis() < activeState.followStallUntilMs) {
            logFollowReject(bot, target, "stall-cooldown remainMs="
                    + (activeState.followStallUntilMs - System.currentTimeMillis()));
            followStallFallbackMove(bot, target, activeState);
            return;
        }
        startFollowSession(bot, target);
    }

    private static final long FOLLOW_STALL_FALLBACK_LEG_MS = 2_500;

    private static void followStallFallbackMove(Character bot, Character target, BotMovementState st) {
        long nowMs = System.currentTimeMillis();
        if (nowMs - st.stallFallbackLegForMs < FOLLOW_STALL_FALLBACK_LEG_MS) {
            return;
        }
        if (bot.getMap() == null || target.getMap() == null
                || target.getMap() != bot.getMap()) {
            return;
        }
        Point tp = target.getPosition();
        Point bp = bot.getPosition();
        if (tp == null || bp == null
                || Math.abs(tp.x - bp.x) + Math.abs(tp.y - bp.y) <= 128) {
            return;
        }
        st.stallFallbackLegForMs = nowMs;
        move(bot, tp.x, tp.y);
    }

    public static void resumeFollowAfterMapChange(Character bot, Character target) {
        if (bot == null || target == null || !bot.isAlive() || isMovementFrozen(bot)
                || bot.getMap() == null || bot.getMap() != target.getMap()) {
            if (bot != null && target != null && bot.getMap() != null && target.getMap() != null
                    && bot.getMap() != target.getMap()) {
                log.info("[follow] resumeFollowAfterMapChange CROSSMAP-UNSUPPORTED bot={} botMap={} target={} targetMap={} —— 同图跟随会话不适用，须由调用方走跨图引导",
                        bot.getName(), bot.getMapId(), target.getName(), target.getMapId());
            } else if (bot != null && BotLogPartyScope.allows(bot)) {
                log.info("[follow] resumeAfterMapChange SKIP bot={} target={} botMap={} targetMap={} reason={}",
                        bot.getName(),
                        target == null ? "null" : target.getName(),
                        bot.getMap() == null ? -1 : bot.getMapId(),
                        target == null || target.getMap() == null ? -1 : target.getMapId(),
                        bot == null ? "botNull"
                                : target == null ? "targetNull"
                                : !bot.isAlive() ? "dead"
                                : isMovementFrozen(bot) ? "frozen"
                                : bot.getMap() == null ? "botMapNull"
                                : "diffMap");
            }
            return;
        }
        clearChairBeforeMovement(bot);
        enable(bot);
        BotMovementState activeState = STATES.get(bot.getId());
        if (activeState == null || activeState.retired) {
            if (BotLogPartyScope.allows(bot)) {
                log.info("[follow] resumeAfterMapChange SKIP bot={} reason={}",
                        bot.getName(), activeState == null ? "stateNull" : "retired");
            }
            return;
        }
        activeState.followStallUntilMs = 0L;
        startFollowSession(bot, target);
        if (BotLogPartyScope.allows(bot)) {
            log.info("[follow] resumeAfterMapChange OK bot={} target={} map={}",
                    bot.getName(), target.getName(), bot.getMapId());
        }
    }

    private static void startFollowSession(Character bot, Character target) {
        if (GCFollow.isFollowing(bot) && GCFollow.followingTargetId(bot) == target.getId()) {
            if (bot.getMap() != null && target.getMap() != null && bot.getMapId() == target.getMapId()) {
                armSameMapFollow(bot, target);
            }
            return;
        }
        GCFollow.start(bot, target);
        if (bot.getMap() != null && bot.getMap() == target.getMap()) {
            armSameMapFollow(bot, target);
        }
    }

    private static void clearChairBeforeMovement(Character bot) {
        if (bot.getChair() >= 0) {
            MovementCommands.botCancelChair(bot);
        }
    }

    public static boolean isFollowing(Character bot) {
        return GCFollow.isFollowing(bot);
    }

    public static int followingTargetId(Character bot) {
        return GCFollow.followingTargetId(bot);
    }

    /**
     * 强制结束跟随（含跨图跟随）。
     *
     * <p>{@link #stop(Character)} 在机器人持有任务租约（{@link BotTaskMode#isActive}）时不会取消跟随，
     * 这是给「任务内需要一路跟着目标跨图」的场景留的口子；反过来，任务要自己掌控移动时
     * 就必须走这个入口把跟随摘干净，否则 50ms 驱动会一直被跟随目标拽走。
     */
    public static void cancelFollow(Character bot) {
        if (bot == null) {
            return;
        }
        GCFollow.cancel(bot);
        // 只移除跟随会话是不够的：GCMovementDriver.resolveTarget 还会按
        // state.following / state.owner 把机器人往跟随目标身上拽，直到关卡下一次
        // move() 才清掉（move 里才会 following=false）。这中间的空窗足以让机器人
        // 被拖回队长身边、走不到自己的站位，所以这里必须同时结束跟随态。
        BotMovementState st = STATES.get(bot.getId());
        if (st != null) {
            st.following = false;
            st.owner = null;
        }
    }

    public static void stop(Character bot) {
        if (bot == null) {
            return;
        }
        if (!BotTaskMode.isActive(bot)) {
            GCFollow.cancel(bot);
        }
        GCTravel.cancel(bot);
        if (!bot.isAlive()) {
            GCFidget.cancel(bot);
        }
        BotMovementState st = STATES.get(bot.getId());
        if (st != null) {
            long stoppedIntentGeneration = st.moveIntentGeneration.get();
            Runnable idleAction = () -> {
                if (!shouldClearStoppedIntent(st, stoppedIntentGeneration)) {
                    return;
                }
                clearMoveIntent(bot);
                st.following = false;
                st.owner = null;
                st.duckUntilMs = 0L;
                st.resting = false;
                if (!st.inAir && !st.climbing && bot.getMap() != null) {
                    BotPhysicsEngine.idleOnGround(st, bot);
                    BotMovementManager.broadcastMovement(st);
                }
            };
            if (!bot.isAlive()) {
                GCMovementDriver.stopWhenIdle(st, idleAction);
            } else if (GCMovementDriver.runWhenIdle(st, idleAction)) {
                GCMovementDriver.restart(st);
            }
        }
    }

    public static void teleportTo(Character bot, int x, int y) {
        if (bot == null || !bot.isAlive() || isMovementFrozen(bot)) {
            return;
        }
        teleportToInternal(bot, x, y);
    }

    /* Place a bot at an exact puzzle position. Narrow KPQ barrel targets can sit
     * above the nearest ground point, so ground-snapping can miss their check area. */
    public static void teleportToExact(Character bot, int x, int y) {
        if (bot == null) {
            return;
        }
        enable(bot);
        BotMovementState st = STATES.get(bot.getId());
        if (st == null) {
            return;
        }
        clearMoveIntent(bot);
        BotPhysicsEngine.teleportTo(st, bot, new Point(x, y));
        BotMovementManager.resetEntryStateAfterTeleport(st);
        BotMovementManager.broadcastMovement(st);
    }

    public static void forceTeleportAndFreeze(Character bot, int x, int y, long durationMs) {
        if (bot == null || !bot.isAlive()) {
            return;
        }
        freezeMovement(bot, durationMs);
        teleportToInternal(bot, x, y);
    }

    public static void freezeMovement(Character bot, long durationMs) {
        if (bot == null || durationMs <= 0) {
            return;
        }
        long until = System.currentTimeMillis() + durationMs;
        MOVEMENT_FREEZE_UNTIL_MS.merge(bot.getId(), until, Math::max);
        stop(bot);
        ExecutorServiceManager.getScheduledExecutorService().schedule(
                () -> MOVEMENT_FREEZE_UNTIL_MS.remove(bot.getId(), until), durationMs, TimeUnit.MILLISECONDS);
    }

    public static boolean isMovementFrozen(Character bot) {
        if (bot == null) {
            return false;
        }
        if (bot.getMap() != null && BotMapFreeze.isFrozen(bot.getMapId(), bot.getId())) {
            return true;
        }
        Long until = MOVEMENT_FREEZE_UNTIL_MS.get(bot.getId());
        if (until == null) {
            return false;
        }
        if (System.currentTimeMillis() < until) {
            return true;
        }
        MOVEMENT_FREEZE_UNTIL_MS.remove(bot.getId(), until);
        return false;
    }

    public static void clearFollowStall(Character bot) {
        if (bot == null) {
            return;
        }
        BotMovementState activeState = STATES.get(bot.getId());
        if (activeState != null) {
            activeState.followStallUntilMs = 0L;
        }
    }

    private static void teleportToInternal(Character bot, int x, int y) {
        enable(bot);
        BotMovementState st = STATES.get(bot.getId());
        if (st == null || st.retired) {
            return;
        }
        st.moveIntentGeneration.incrementAndGet();
        if (bot.getMap() == null) {
            return;
        }
        markTeleportExpected(st);
        if (GCMovementDriver.runWhenIdle(st, () -> {
            if (bot.getMap() == null) {
                return;
            }
            Point ground = BotPhysicsEngine.findGroundPoint(bot.getMap(), new Point(x, y));
            BotPhysicsEngine.teleportTo(st, bot, ground != null ? ground : new Point(x, y), "hard-teleport");
            BotMovementManager.resetEntryStateAfterTeleport(st);
            BotMovementManager.broadcastMovement(st);
        })) {
            GCMovementDriver.restart(st);
        }
    }

    static void markTeleportExpected(BotMovementState st) {
        if (st != null) {
            st.teleportExpected = true;
            st.teleportExpectedUntilMs = System.currentTimeMillis() + 5_000L;
        }
    }

    public static void markExpectedTeleport(Character bot) {
        if (bot == null) {
            return;
        }
        BotMovementState st = STATES.get(bot.getId());
        markTeleportExpected(st);
    }

    public static void markAlerted(Character bot) {
        if (bot == null || !bot.isAlive()) {
            return;
        }
        BotMovementState st = STATES.get(bot.getId());
        if (st != null) {
            BotContactDamage.markAlerted(st);
        }
    }

    public static boolean teleport(Character bot, int targetX, int targetY) {
        return teleport(bot, targetX, targetY, GCMovementSkills.TELEPORT_RANGE_PX);
    }

    public static boolean teleport(Character bot, int targetX, int targetY, int maxRange) {
        if (bot == null || !bot.isAlive() || isMovementFrozen(bot)) {
            return false;
        }
        BotMovementState st = STATES.get(bot.getId());
        return st != null && GCMovementDriver.runNowIfIdle(st,
                () -> GCMovementSkills.execTeleport(st, bot, targetX, targetY, maxRange));
    }

    public static boolean flashJump(Character bot, int targetX, float scaleCap) {
        if (bot == null || !bot.isAlive() || isMovementFrozen(bot)) {
            return false;
        }
        BotMovementState st = STATES.get(bot.getId());
        return st != null && GCMovementDriver.runNowIfIdle(st,
                () -> GCMovementSkills.execFlashJump(st, bot, targetX, scaleCap));
    }

    public static boolean debugFlashJump(Character bot, int dir, float scale) {
        if (bot == null || !bot.isAlive() || isMovementFrozen(bot)) {
            return false;
        }
        BotMovementState st = STATES.get(bot.getId());
        return st != null && GCMovementDriver.runNowIfIdle(st,
                () -> GCMovementSkills.execFlashJumpForced(st, bot, dir, scale));
    }

    public static Boolean isFacingLeft(Character bot) {
        if (bot == null) {
            return null;
        }
        BotMovementState st = STATES.get(bot.getId());
        return (st == null) ? null : st.facingDir < 0;
    }


    static void clearMoveIntent(Character bot) {
        BotMovementState st = bot == null ? null : STATES.get(bot.getId());
        clearMoveIntent(st);
    }

    static void clearMoveIntent(BotMovementState st) {
        if (st == null) {
            return;
        }
        st.moveTarget = null;
        st.moveTargetPrecise = false;
        st.moveTargetSource = null;
        st.moveBestDist = Integer.MAX_VALUE;
        st.moveProgressAtMs = 0L;
        st.routeVariation = 0;
        st.farmAnchor = null;
        st.farmAnchorMapId = -1;
        BotMovementManager.clearNavigationState(st);
        if (st.bot != null) {
            ARRIVAL_CALLBACKS.remove(st.bot.getId());
        }
    }

    static boolean shouldClearStoppedIntent(BotMovementState state, long stoppedIntentGeneration) {
        return state != null && state.moveIntentGeneration.get() == stoppedIntentGeneration;
    }

    static boolean isSamePreciseMoveTarget(BotMovementState state, Point target) {
        return state != null && target != null && target.equals(state.moveTarget)
                && state.moveTargetPrecise && "gcmove".equals(state.moveTargetSource);
    }

    public static boolean wasPreciseMoveAbandoned(Character bot, Point target) {
        if (bot == null || target == null) {
            return false;
        }
        BotMovementState state = STATES.get(bot.getId());
        if (state == null) {
            return false;
        }
        clearExpiredAbandonedMove(state);
        return target.equals(state.lastAbandonedMoveTarget)
                && state.lastAbandonedMoveMapId == bot.getMapId();
    }

    private static final long HARD_STUCK_WALL_FRESH_MS = 500L;

    public static String describeHardStuck(Character bot) {
        if (bot == null || !bot.isAlive()) {
            return null;
        }
        Point pos = bot.getPosition();
        if (pos == null) {
            return null;
        }
        int mapId = bot.getMapId();
        Integer floorY = LudiFloorClampTable.floorClampY(mapId);
        if (floorY != null && pos.y > floorY) {
            return "pit-bottom";
        }
        BotMovementState st = STATES.get(bot.getId());
        if (st == null) {
            return null;
        }
        Integer minX = LudiFloorClampTable.minX(mapId);
        Integer maxX = LudiFloorClampTable.maxX(mapId);
        boolean atWall = (minX != null && pos.x <= minX) || (maxX != null && pos.x >= maxX);
        boolean wallFresh = st.xWallContactAtMs != 0L
                && System.currentTimeMillis() - st.xWallContactAtMs <= HARD_STUCK_WALL_FRESH_MS;
        if (atWall && wallFresh && st.inAir) {
            return "air-wall";
        }
        return null;
    }

    public static String describeNavEdge(Character bot) {
        BotMovementState state = bot == null ? null : STATES.get(bot.getId());
        BotNavigationGraph.Edge edge = state == null ? null : state.navEdge;
        if (edge == null) {
            return "none";
        }
        return edge.type + " " + edge.startPoint + "->" + edge.endPoint
                + " ropeX=" + edge.ropeX + " ropeY=" + edge.ropeTopY + "/" + edge.ropeBottomY;
    }

    private static void clearExpiredAbandonedMove(BotMovementState state) {
        if (state != null && state.lastAbandonedMoveAtMs > 0L
                && System.currentTimeMillis() - state.lastAbandonedMoveAtMs > ABANDONED_MOVE_RESULT_TTL_MS) {
            clearAbandonedMove(state);
        }
    }

    static void clearAbandonedMove(BotMovementState state) {
        if (state == null) {
            return;
        }
        state.lastAbandonedMoveTarget = null;
        state.lastAbandonedMoveMapId = -1;
        state.lastAbandonedMoveAtMs = 0L;
    }

    static void armSameMapFollow(Character bot, Character target) {
        BotMovementState st = bot == null ? null : STATES.get(bot.getId());
        armSameMapFollow(st, target);
    }

    static void armSameMapFollow(BotMovementState st, Character target) {
        if (st == null || target == null) {
            return;
        }
        if (!st.following || st.followTargetId != target.getId() || st.owner != target) {
            st.moveIntentGeneration.incrementAndGet();
        }
        st.owner = target;
        st.followTargetId = target.getId();
        st.following = true;
        st.moveTarget = null;
        st.farmAnchor = null;
        st.farmAnchorMapId = -1;
    }

    static void pauseFollowForTravel(Character bot) {
        BotMovementState st = bot == null ? null : STATES.get(bot.getId());
        if (st != null) {
            st.following = false;
        }
    }

    static void endFollowState(Character bot) {
        BotMovementState st = bot == null ? null : STATES.get(bot.getId());
        if (st != null) {
            st.following = false;
            st.owner = null;
        }
    }


    public static void travel(Character bot, int destMapId) {
        if (isMovementFrozen(bot)) {
            return;
        }
        GCTravel.travel(bot, destMapId, null);
    }

    public static void travel(Character bot, int destMapId, java.util.function.Consumer<Boolean> onDone) {
        if (isMovementFrozen(bot)) {
            if (onDone != null) {
                onDone.accept(false);
            }
            return;
        }
        GCTravel.travel(bot, destMapId, onDone);
    }

    public static boolean isTraveling(Character bot) {
        return GCTravel.isTraveling(bot);
    }

    public static void cancelTravel(Character bot) {
        GCTravel.cancel(bot);
    }

    public static void travelTo(Character bot, int mapId, int x, int y) {
        travelTo(bot, mapId, x, y, null);
    }

    public static void travelTo(Character bot, int mapId, int x, int y, java.util.function.Consumer<Boolean> onDone) {
        if (bot == null || !bot.isAlive() || isMovementFrozen(bot)) {
            if (onDone != null) {
                onDone.accept(false);
            }
            return;
        }
        Runnable arrive = onDone == null ? null : () -> onDone.accept(true);
        if (bot.getMap() != null && bot.getMapId() == mapId) {
            move(bot, x, y, arrive);
            return;
        }
        GCTravel.travel(bot, mapId, ok -> {
            if (ok) {
                move(bot, x, y, arrive);
            } else if (onDone != null) {
                onDone.accept(false);
            }
        });
    }

    public static String routeReport(Character bot, int destMapId) {
        if (bot == null || bot.getMap() == null) {
            return "GCTravel: no map.";
        }
        int from = bot.getMapId();
        long startedAt = System.nanoTime();
        java.util.List<Integer> route = GCWorldGraph.route(from, destMapId, 12);
        long ms = (System.nanoTime() - startedAt) / 1_000_000L;
        if (route == null) {
            return String.format("GCTravel route %d -> %d: NONE (warp; %d maps indexed, %dms)",
                    from, destMapId, GCWorldGraph.mapCount(), ms);
        }
        if (route.isEmpty()) {
            return "GCTravel: already on map " + destMapId;
        }
        return String.format("GCTravel route %d -> %d: %d hops %s (%dms)",
                from, destMapId, route.size(), route, ms);
    }

    public static boolean isMoving(Character bot) {
        BotMovementState st = bot == null ? null : STATES.get(bot.getId());
        return st != null && (st.moveTarget != null || st.following || st.inAir || st.climbing
                || st.navEdge != null);
    }

    public static boolean isClimbing(Character bot) {
        BotMovementState st = bot == null ? null : STATES.get(bot.getId());
        return st != null && st.climbing;
    }

    public static boolean isStableForAttack(Character bot) {
        return isStandingStable(bot);
    }

    public static boolean isStandingStable(Character bot) {
        BotMovementState st = bot == null ? null : STATES.get(bot.getId());
        if (st == null) {
            return true;
        }
        return !st.inAir && !st.climbing && Math.abs(st.velY) < 5f;
    }

    public static float velYOf(Character bot) {
        BotMovementState st = bot == null ? null : STATES.get(bot.getId());
        return st == null ? 0f : st.velY;
    }

    public static void setGrinding(Character bot, boolean grinding) {
        if (bot == null || !bot.isAlive()) {
            return;
        }
        if (grinding) {
            enable(bot);
        }
        BotMovementState st = STATES.get(bot.getId());
        if (st != null) {
            st.grinding = grinding;
            if (grinding) {
                st.duckUntilMs = 0L;
                st.resting = false;
            }
        }
    }

    public static boolean isGrinding(Character bot) {
        BotMovementState st = bot == null ? null : STATES.get(bot.getId());
        return st != null && st.grinding;
    }

    public static void setRestHold(Character bot, boolean resting) {
        if (bot == null || !bot.isAlive()) {
            return;
        }
        if (resting) {
            enable(bot);
        }
        BotMovementState st = STATES.get(bot.getId());
        if (st != null) {
            st.resting = resting;
        }
    }

    public static boolean isResting(Character bot) {
        BotMovementState st = bot == null ? null : STATES.get(bot.getId());
        return st != null && st.resting;
    }

    public static void dismountRope(Character bot, int dx) {
        BotMovementState st = bot == null ? null : STATES.get(bot.getId());
        if (bot != null && bot.isAlive() && !isMovementFrozen(bot) && st != null && st.climbing) {
            if (GCMovementDriver.runWhenIdle(st, () -> {
                if (bot.isAlive() && st.climbing) {
                    BotMovementManager.jumpOffRope(st, bot, dx);
                }
            })) {
                GCMovementDriver.restart(st);
            }
        }
    }

    public static boolean isNavigatingClimb(Character bot) {
        BotMovementState st = bot == null ? null : STATES.get(bot.getId());
        return st != null && st.climbing && st.navEdge != null;
    }


    public static void jumpInPlace(Character bot) {
        BotMovementState st = bot == null ? null : STATES.get(bot.getId());
        if (bot != null && bot.isAlive() && !isMovementFrozen(bot) && st != null && !st.inAir && !st.climbing) {
            if (GCMovementDriver.runWhenIdle(st, () -> {
                if (bot.isAlive() && !st.inAir && !st.climbing) {
                    BotMovementManager.initiateJump(st, bot, 0);
                }
            })) {
                GCMovementDriver.restart(st);
            }
        }
    }

    public static void jumpToward(Character bot, int dx) {
        BotMovementState st = bot == null ? null : STATES.get(bot.getId());
        if (bot != null && bot.isAlive() && !isMovementFrozen(bot) && st != null && !st.inAir && !st.climbing) {
            if (GCMovementDriver.runWhenIdle(st, () -> {
                if (bot.isAlive() && !st.inAir && !st.climbing) {
                    BotMovementManager.initiateJump(st, bot, dx);
                }
            })) {
                GCMovementDriver.restart(st);
            }
        }
    }

    public static boolean dropThroughFloor(Character bot) {
        BotMovementState st = bot == null ? null : STATES.get(bot.getId());
        if (bot == null || !bot.isAlive() || isMovementFrozen(bot) || st == null
                || st.inAir || st.climbing) {
            return false;
        }
        if (GCMovementDriver.runWhenIdle(st, () -> {
            if (bot.isAlive() && !st.inAir && !st.climbing) {
                BotPhysicsEngine.queueDownJump(st, bot);
                BotMovementManager.broadcastMovement(st);
            }
        })) {
            GCMovementDriver.restart(st);
            return true;
        }
        return false;
    }

        public static void turnAround(Character bot) {
        BotMovementState st = bot == null ? null : STATES.get(bot.getId());
        if (bot != null && bot.isAlive() && st != null && !isMovementFrozen(bot)) {
            st.facingDir = -st.facingDir;
        }
    }

    public static void face(Character bot, boolean left) {
        BotMovementState st = bot == null ? null : STATES.get(bot.getId());
        if (bot != null && bot.isAlive() && st != null && !isMovementFrozen(bot)) {
            if (GCMovementDriver.runWhenIdle(st, () -> {
                if (bot.isAlive()) {
                    st.facingDir = left ? -1 : 1;
                    BotMovementManager.broadcastMovement(st);
                }
            })) {
                GCMovementDriver.restart(st);
            }
        }
    }

    public static void duck(Character bot, int durationMs) {
        BotMovementState st = bot == null ? null : STATES.get(bot.getId());
        if (bot != null && bot.isAlive()
                && st != null
                && !st.inAir
                && !st.climbing
                && !st.grinding
                && !st.resting
                && st.moveTarget == null
                && !st.following) {
            st.duckUntilMs = System.currentTimeMillis()
                    + Math.min(3_000, Math.max(1, durationMs));
        }
    }

    public static void nudgeTo(Character bot, int x, int y) {
        move(bot, x, y);
    }

    public static void setFidget(Character bot, boolean on) {
        if (bot == null) {
            return;
        }
        if (on && !bot.isAlive()) {
            GCFidget.cancel(bot);
            return;
        }
        if (on) {
            enable(bot);
            GCFidget.start(bot);
        } else {
            GCFidget.cancel(bot);
        }
    }

    public static boolean isFidgeting(Character bot) {
        return GCFidget.isActive(bot);
    }

    public static boolean recover(Character bot) {
        return recover(bot, true);
    }

    public static boolean recover(Character bot, boolean reposition) {
        if (bot == null || !bot.isAlive()) {
            return false;
        }
        BotMovementState st = getOrCreateState(bot);
        if (st == null || st.retired || bot.getMap() == null) {
            return false;
        }

        int suspendedFollowTargetId = BotTaskMode.isActive(bot) ? -1 : GCFollow.followingTargetId(bot);
        Character suspendedFollowTarget = suspendedFollowTargetId > 0
                ? resolveFollowTarget(bot, suspendedFollowTargetId) : null;

        boolean completedImmediately = GCMovementDriver.runWhenIdle(st, () -> {
            GCFollow.cancel(bot);
            GCTravel.cancel(bot);
            GCFidget.cancel(bot);
            clearMoveIntent(bot);

            st.following = false;
            st.owner = null;
            st.resting = false;
            st.duckUntilMs = 0L;
            st.reactingUntilMs = 0L;
            if (bot.getMap() == null || bot.getPosition() == null) {
                return;
            }

            if (reposition && sameColumnSnapAllowed(bot)) {
                Point pos = bot.getPosition();
                Point ground = BotPhysicsEngine.findGroundPoint(
                        bot.getMap(), new Point(pos.x, pos.y - 1));
                markTeleportExpected(st);
                BotPhysicsEngine.teleportTo(st, bot, ground != null ? ground : pos, "recover");
                BotMovementManager.resetEntryStateAfterTeleport(st);
            }
            BotMovementManager.broadcastMovement(st);
            if (suspendedFollowTarget != null && !BotTaskMode.isActive(bot)) {
                GCMovement.follow(bot, suspendedFollowTarget);
            }
        });
        if (completedImmediately) {
            GCMovementDriver.restart(st);
        }
        return true;
    }

    private static boolean sameColumnSnapAllowed(Character bot) {
        Integer floorY = LudiFloorClampTable.floorClampY(bot.getMapId());
        Point pos = bot.getPosition();
        return floorY == null || pos == null || pos.y < floorY;
    }

    private static Character resolveFollowTarget(Character bot, int targetId) {
        if (bot == null || targetId <= 0) {
            return null;
        }
        if (bot.getParty() != null) {
            PartyCharacter member = bot.getParty().getMemberById(targetId);
            if (member != null && member.getPlayer() != null) {
                return member.getPlayer();
            }
        }
        if (bot.getClient() == null || bot.getClient().getChannelServer() == null) {
            return null;
        }
        return bot.getClient().getChannelServer().getPlayerStorage().getCharacterById(targetId);
    }

    public static String stateReport(Character bot) {
        BotMovementState st = bot == null ? null : STATES.get(bot.getId());
        if (st == null) {
            return bot == null ? "movement=none" : bot.getName() + ": movement=disabled";
        }

        java.util.concurrent.ScheduledFuture<?> task = st.task;
        String taskState = task == null ? "missing"
                : task.isCancelled() ? "cancelled"
                : task.isDone() ? "done"
                : "scheduled";
        long now = System.currentTimeMillis();
        long completedAge = st.lastTickCompletedMs <= 0L
                ? -1L : Math.max(0L, now - st.lastTickCompletedMs);
        long duckLeft = Math.max(0L, st.duckUntilMs - now);

        return bot.getName() + "/" + bot.getId()
                + " task=" + taskState
                + " running=" + st.tickRunning
                + " tickAgeMs=" + completedAge
                + " fail=" + st.consecutiveTickFailures
                + " duckMs=" + duckLeft
                + " crouch=" + st.crouching
                + " rest=" + st.resting
                + " grind=" + st.grinding
                + " air=" + st.inAir
                + " climb=" + st.climbing
                + " moving=" + isMoving(bot);
    }


    public static boolean isMapObserved(int mapId) {
        return ObserverTracker.isFull(mapId);
    }

    public static boolean isMapObserved(MapleMap map) {
        return ObserverTracker.isFullLive(map);
    }

    public static String observerStatus(MapleMap map) {
        return ObserverTracker.status(map);
    }

    public static void markObservedNow(int mapId) {
        ObserverTracker.markObservedNow(mapId);
    }

    public static String lodTier(int mapId) {
        if (ObserverTracker.isFull(mapId)) {
            return "full";
        }
        if (ObserverTracker.isHalo(mapId)) {
            return "halo";
        }
        if (ObserverTracker.isActiveMap(mapId)) {
            return "dwell";
        }
        return "coarse";
    }

    public static java.util.Set<Integer> observedFullMaps() {
        return ObserverTracker.fullMaps();
    }

    public static java.util.Set<Integer> observedHaloMaps() {
        return ObserverTracker.haloMaps();
    }


    public record Ledge(int regionId, int minX, int maxX, int centerX, int centerY) {
    }

    public static List<Ledge> walkableLedges(MapleMap map) {
        BotNavigationGraph g = BotNavigationGraphProvider.getGraph(map);
        if (g == null) {
            return List.of();
        }
        List<Ledge> out = new java.util.ArrayList<>();
        for (BotNavigationGraph.Region r : g.regions) {
            if (r.isRopeRegion || r.isLadder) {
                continue;
            }
            Point c = r.centerPoint();
            out.add(new Ledge(r.id, r.minX, r.maxX, c.x, c.y));
        }
        return out;
    }

    public static int regionIdAt(MapleMap map, int x, int y) {
        BotNavigationGraph g = BotNavigationGraphProvider.getGraph(map);
        return g == null ? -1 : g.findRegionId(map, new Point(x, y));
    }

    public static boolean isRegionReachable(MapleMap map, int fromRegionId, int toRegionId) {
        if (map == null || fromRegionId < 0 || toRegionId < 0) {
            return true;
        }
        BotNavigationGraph g = BotNavigationGraphProvider.getGraph(map);
        return g == null || g.reachableFrom(fromRegionId).contains(toRegionId);
    }

    public static boolean onDifferentLedge(MapleMap map, int ax, int ay, int bx, int by) {
        BotNavigationGraph g = BotNavigationGraphProvider.peekGraph(map);
        if (g == null) {
            return false;
        }
        int ra = g.findRegionId(map, new Point(ax, ay));
        int rb = g.findRegionId(map, new Point(bx, by));
        return ra >= 0 && rb >= 0 && ra != rb;
    }

    public static boolean attackSurfaceCompatible(MapleMap map,
                                                  int ax, int ay,
                                                  int bx, int by) {
        if (map == null) {
            return false;
        }
        if (!onDifferentLedge(map, ax, ay, bx, by)) {
            return true;
        }

        Point ag = groundPointBelow(map, ax, ay);
        Point bg = groundPointBelow(map, bx, by);
        if (ag == null || bg == null) {
            return Math.abs(ay - by) <= 70;
        }

        int ar = regionIdAt(map, ag.x, ag.y);
        int br = regionIdAt(map, bg.x, bg.y);
        if (ar >= 0 && ar == br) {
            return true;
        }

        if (Math.abs(ag.y - bg.y) <= 90 && br >= 0) {
            java.util.Set<Integer> reachable = reachableRegions(map, ag.x, ag.y);
            return reachable.contains(br);
        }
        return false;
    }

    public static boolean bossAttackSurfaceCompatible(MapleMap map,
                                                       int ax, int ay,
                                                       int bx, int by) {
        if (map == null) {
            return false;
        }
        BotNavigationGraph graph = BotNavigationGraphProvider.peekGraph(map);
        if (graph == null) {
            return Math.abs((long) ay - by) <= 70L;
        }

        int ar = graph.findRegionId(map, new Point(ax, ay));
        int br = graph.findRegionId(map, new Point(bx, by));
        if (ar < 0 || br < 0) {
            return Math.abs((long) ay - by) <= 70L;
        }
        return attackSurfaceCompatible(map, ax, ay, bx, by);
    }

    public static java.util.Set<Integer> reachableRegions(MapleMap map, int fromX, int fromY) {
        BotNavigationGraph g = BotNavigationGraphProvider.getGraph(map);
        if (g == null) {
            return java.util.Set.of();
        }
        int start = g.findRegionId(map, new Point(fromX, fromY));
        if (start < 0) {
            return java.util.Set.of();
        }
        java.util.Set<Integer> seen = new java.util.HashSet<>();
        java.util.Deque<Integer> queue = new java.util.ArrayDeque<>();
        seen.add(start);
        queue.add(start);
        while (!queue.isEmpty()) {
            int rid = queue.poll();
            for (BotNavigationGraph.Edge e : g.getOutgoing(rid)) {
                if (e.toRegionId != rid && seen.add(e.toRegionId)) {
                    queue.add(e.toRegionId);
                }
            }
        }
        return seen;
    }

    public static Point groundPointInRegion(MapleMap map, int regionId, int x) {
        BotNavigationGraph g = BotNavigationGraphProvider.getGraph(map);
        if (g == null) {
            return null;
        }
        BotNavigationGraph.Region r = g.getRegion(regionId);
        return r == null ? null : r.pointAt(x);
    }

    public static Point groundPointBelow(MapleMap map, int x, int y) {
        return BotPhysicsEngine.findGroundPoint(map, new Point(x, y));
    }

    public static List<Integer> mapsWithinHops(int fromMapId, int maxHops) {
        return new java.util.ArrayList<>(mapsWithinHopsByDepth(fromMapId, maxHops).keySet());
    }

    public static java.util.Map<Integer, Integer> mapsWithinHopsByDepth(int fromMapId, int maxHops) {
        java.util.LinkedHashMap<Integer, Integer> out = new java.util.LinkedHashMap<>();
        if (maxHops <= 0) {
            return out;
        }
        java.util.Map<Integer, int[]> g = GCWorldGraph.get();
        java.util.Set<Integer> seen = new java.util.HashSet<>();
        java.util.ArrayDeque<Integer> frontier = new java.util.ArrayDeque<>();
        seen.add(fromMapId);
        frontier.add(fromMapId);
        int depth = 0;
        while (!frontier.isEmpty() && depth < maxHops) {
            depth++;
            for (int level = frontier.size(); level > 0; level--) {
                int current = frontier.poll();
                for (int next : g.getOrDefault(current, new int[0])) {
                    if (seen.add(next)) {
                        out.put(next, depth);
                        frontier.add(next);
                    }
                }
                for (int next : org.gms.soloMapling.ArtificialPlayer.BotTravelSystem.BotScriptedWarp.destinations(current)) {
                    if (seen.add(next)) {
                        out.put(next, depth);
                        frontier.add(next);
                    }
                }
            }
        }
        return out;
    }


    public static List<String> lodStats() {
        return LodMetrics.stats();
    }

    public static int lodLoad(int n) {
        return LodMetrics.load(n);
    }

    public static int lodUnload() {
        return LodMetrics.unload();
    }


    public static String bakeReport(Character bot) {
        if (bot == null || bot.getMap() == null) {
            return "GCMove: no map.";
        }
        BotMovementProfile profile = BotMovementProfile.fromCharacter(bot);
        long startedAt = System.nanoTime();
        BotNavigationGraph g = BotNavigationGraphProvider.rebuildGraph(bot.getMap(), profile);
        long ms = (System.nanoTime() - startedAt) / 1_000_000L;
        if (g == null) {
            return "GCMove: bake FAILED for map " + bot.getMapId();
        }
        int regions = g.regions.size();
        int walk = 0, jump = 0, drop = 0, climb = 0, portal = 0, total = 0;
        for (List<BotNavigationGraph.Edge> edges : g.outgoingByRegionId.values()) {
            for (BotNavigationGraph.Edge e : edges) {
                total++;
                switch (e.type) {
                    case WALK -> walk++;
                    case JUMP -> jump++;
                    case DROP -> drop++;
                    case CLIMB -> climb++;
                    case PORTAL -> portal++;
                }
            }
        }
        int ropes = bot.getMap().getRopes().size();
        return String.format(
                "GCMove bake map %d in %dms: regions=%d ropes=%d edges=%d "
                        + "(walk=%d jump=%d drop=%d climb=%d portal=%d)",
                bot.getMapId(), ms, regions, ropes, total, walk, jump, drop, climb, portal);
    }

    private static final int ROPECHECK_MAX_LINES = 40;

    public static List<String> ropeCheckReport(Character player) {
        List<String> out = new ArrayList<>();
        if (player == null || player.getMap() == null) {
            out.add("GCMove ropecheck: no map.");
            return out;
        }
        MapleMap map = player.getMap();
        List<Rope> ropes = map.getRopes();
        int oldStrictBand = BotPhysicsEngine.climbStepPerTick() + 2;
        out.add("=== !gcmove ropecheck map " + player.getMapId() + " (" + ropes.size() + " ropes) ===");
        out.add(String.format("tol: up=%d down=%d x=%d (old band: rope.x, topY-3..topY+%d)",
                BotPhysicsEngine.TOP_EXIT_UP_TOL, BotPhysicsEngine.TOP_EXIT_DOWN_TOL,
                BotPhysicsEngine.TOP_EXIT_X_TOL, oldStrictBand));

        int oldPassCount = 0, newPassCount = 0, recovered = 0, stillFail = 0;
        int shown = 0;
        for (Rope rope : ropes) {
            int topY = rope.topY();
            Point oldGround = BotPhysicsEngine.pointBelowIndexed(map, new Point(rope.x(), topY - 3));
            boolean oldPass = oldGround != null && oldGround.y <= topY + oldStrictBand;
            Point newLanding = BotPhysicsEngine.findTopExitLanding(map, rope);
            boolean newPass = newLanding != null;

            if (oldPass) oldPassCount++;
            if (newPass) newPassCount++;
            if (!oldPass && newPass) recovered++;
            if (!oldPass && !newPass) stillFail++;

            if (shown < ROPECHECK_MAX_LINES) {
                String verdict;
                if (oldPass) {
                    verdict = "OK";
                } else if (!newPass) {
                    verdict = "STILL-FAIL (no foothold in widened band)";
                } else if (newLanding.x != rope.x()) {
                    verdict = "recovered FM-3 (off-axis dx=" + (newLanding.x - rope.x()) + ")";
                } else if (newLanding.y < topY) {
                    verdict = "recovered FM-2 (above top by " + (topY - newLanding.y) + ")";
                } else {
                    verdict = "recovered FM-1 (below top by " + (newLanding.y - topY) + ")";
                }
                out.add(String.format("  x=%d topY=%d botY=%d %s | new landY=%s | old=%s -> %s",
                        rope.x(), topY, rope.bottomY(), rope.isLadder() ? "ladder" : "rope",
                        newPass ? String.valueOf(newLanding.y) : "none",
                        oldPass ? "pass" : "fail", verdict));
                shown++;
            }
        }
        if (shown < ropes.size()) {
            out.add("  ... " + (ropes.size() - shown) + " more (capped at " + ROPECHECK_MAX_LINES + ")");
        }
        out.add(String.format("summary: old-pass=%d new-pass=%d recovered=%d still-fail=%d",
                oldPassCount, newPassCount, recovered, stillFail));
        return out;
    }


    static void abandonMove(BotMovementState entry, Point target) {
        if (entry != null && entry.bot != null) {
            int mapId = entry.bot.getMapId();
            if (isDrivenPartyQuestTaskMap(mapId)) {
                entry.lastAbandonedMoveTarget = target == null ? null : new Point(target);
                entry.lastAbandonedMoveMapId = mapId;
                entry.lastAbandonedMoveAtMs = System.currentTimeMillis();
            } else {
                clearAbandonedMove(entry);
            }
            ARRIVAL_CALLBACKS.remove(entry.bot.getId());
        }
    }

    private static boolean isDrivenPartyQuestTaskMap(int mapId) {
        return BotRuntimeConstants.isDrivenPartyQuestTaskMap(mapId);
    }

    static void fireArrival(BotMovementState entry) {
        if (entry == null || entry.bot == null) {
            return;
        }
        Runnable cb = ARRIVAL_CALLBACKS.remove(entry.bot.getId());
        if (cb != null) {
            try {
                cb.run();
            } catch (Throwable ignored) {
            }
        }
    }


    public static BotMovementState getState(Character chr) {
        if (chr == null) {
            return null;
        }
        return STATES.get(chr.getId());
    }
}
