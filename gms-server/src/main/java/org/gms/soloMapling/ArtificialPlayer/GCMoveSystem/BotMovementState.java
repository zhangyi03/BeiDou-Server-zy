package org.gms.soloMapling.ArtificialPlayer.GCMoveSystem;

import org.gms.client.Character;
import org.gms.server.maps.Foothold;
import org.gms.server.maps.MapleMap;
import org.gms.server.maps.Rope;

import java.awt.Point;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;

public class BotMovementState {
    final Character bot;
    volatile Character owner;
    volatile boolean following = false;
    volatile int followTargetId = 0;
    volatile ScheduledFuture<?> task;
    volatile long tickGeneration = 0L;
    volatile boolean tickRunning = false;
    volatile long lastTickStartedMs = 0L;
    volatile long lastTickCompletedMs = 0L;
    volatile int consecutiveTickFailures = 0;
    volatile long lastTickFailureLogMs = 0L;
    volatile long lastWatchdogRestartMs = 0L;
    final AtomicBoolean tickExecution = new AtomicBoolean();
    final AtomicLong tickExecutionGeneration = new AtomicLong(-1L);
    volatile boolean restartRequested = false;
    final java.util.ArrayDeque<Runnable> deferredActions = new java.util.ArrayDeque<>();
    final AtomicBoolean disableRequested = new AtomicBoolean();
    volatile boolean retired = false;
    BotMovementProfile movementProfile = BotMovementProfile.base();
    long lastProfileRefreshMs = 0L;

    // BeiDou-only: organic map-entry drop timer (consumed by GCMovementDriver)
    long portalDropAtMs = 0L;

    float velY = 0f;
    double hspeed = 0.0;
    double physX = 0.0;
    double physY = 0.0;
    double groundPhysicsCarryMs = 0.0;
    double fallPeakPhysY = Double.POSITIVE_INFINITY;
    public boolean inAir = false;
    int jumpCooldownMs = 0;
    int movementVelX = 0;
    int movementVelY = 0;
    int facingDir = 1;
    boolean crouching = false;
    boolean swimming = false;

    int swimMoveDir = 0;
    int swimVerticalHold = 0;
    boolean swimJumpRequested = false;
    long swimNextJumpAtMs = 0L;

    int moveDir = 0;
    int groundBrakeDir = 0;

    public boolean climbing = false;
    Rope climbRope = null;
    Rope blockedRopeGrab = null;
    int climbVerticalDir = 0;
    boolean wasMovingX = false;
    int climbVisualOffsetX = 0;

    int airVelX = 0;
    double airSteerVelX = 0.0;
    boolean fixedAirArc = false;
    boolean pendingFlashJump = false;
    boolean flashJumpFired = false;
    float flashJumpScale = 1f;
    boolean climbUpIntent = false;
    int ropeGrabCooldownMs = 0;

    Rope ropeExitNoGrabRope = null;
    long ropeExitNoGrabUntilMs = 0L;

    boolean downJumpPending = false;
    long downJumpGracePeriodMS = 0;
    boolean ropeEntryPending = false;
    Rope ropeEntryRope = null;
    int ropeEntryY = 0;
    long ropeEntryPendingSinceMs = 0L;

    volatile boolean grinding = false;
    volatile boolean resting = false;
    int attackCooldownMs = 0;
    volatile boolean shopVisitPending = false;
    int followTravelTargetMapId = -1;

    long portalUseCooldownUntilMs = 0L;
    int portalEnterReadyTicks = -1;

    long alertedUntilMs = 0L;
    boolean alertResetScheduled = false;

    int mobHitCooldownMs = 0;
    Point lastMobTouchCheckPos = null;
    int lastMobTouchMapId = -1;

    int lastMapId = -1;
    MapleMap lastMap;
    Map<Integer, Foothold> fhIndex = new HashMap<>();

    int followOffsetX = 0;
    int skipDelayMs = ThreadLocalRandom.current().nextInt(0, 501);
    int spawnWarmupMs = 2_000 + ThreadLocalRandom.current().nextInt(0, 5_001);
    int aiTickAccumulatorMs = 0;
    volatile boolean tickStopped = true;
    MovementPlan coarsePlan = null;
    long coarsePlanStartMs = 0L;
    Point coarsePlanTarget = null;
    int coarsePlanMapId = -1;
    boolean coarseActive = false;
    volatile long duckUntilMs = 0L;

    long reactingUntilMs = 0L;
    long nextPlayerScanMs = 0L;

    volatile Point moveTarget = null;
    volatile boolean moveTargetPrecise = false;
    volatile String moveTargetSource = null;
    final AtomicLong moveIntentGeneration = new AtomicLong();
    volatile int moveBestDist = Integer.MAX_VALUE;
    volatile long moveProgressAtMs = 0L;
    volatile int followBestDist = Integer.MAX_VALUE;
    volatile long followProgressAtMs = 0L;
    volatile long followStallUntilMs = 0L;
    volatile long stallFallbackLegForMs = 0L;
    volatile Point lastAbandonedMoveTarget = null;
    volatile int lastAbandonedMoveMapId = -1;
    volatile long lastAbandonedMoveAtMs = 0L;
    volatile Point farmAnchor = null;
    volatile int farmAnchorMapId = -1;

    public String lastEdgeBlockReason = null;
    public Point navTargetPos = null;
    public BotNavigationGraph navGraph = null;
    public BotNavigationGraph.Edge navEdge = null;
    BotNavigationGraph.Edge navJumpLaunchEdge = null;
    int navJumpLaunchX = Integer.MIN_VALUE;
    int navJumpLaunchDelaySteps = Integer.MIN_VALUE;
    public int navTargetRegionId = -1;
    boolean navPreciseTarget = false;
    int navBlockedPosTicks = 0;
    int navBlockedPosGiveUpTicks = 0;
    int navBlockedPosX = Integer.MIN_VALUE;
    int navBlockedPosY = Integer.MIN_VALUE;
    boolean graphWarmupFallback = false;
    int observedOwnerStepX = 0;
    int observedOwnerStepY = 0;
    public String lastNavDecision = "-";

    int routeVariation = 0;

    volatile Point optimalRouteTarget = null;

    int stuckMs = 0;
    int unstuckCooldownMs = 0;
    int stuckCheckX = Integer.MIN_VALUE;
    int stuckCheckY = Integer.MIN_VALUE;
    int jumpCheckX = Integer.MIN_VALUE;
    int jumpCheckY = Integer.MIN_VALUE;
    int jumpCheckMapId = Integer.MIN_VALUE;
    volatile boolean teleportExpected = false;
    volatile long teleportExpectedUntilMs = 0L;
    int airStuckTicks = 0;
    int airStuckX = Integer.MIN_VALUE;
    int airStuckY = Integer.MIN_VALUE;
    long climbStuckSinceMs = 0L;
    int climbStuckX = Integer.MIN_VALUE;
    int climbStuckY = Integer.MIN_VALUE;
    int climbStuckDir = 0;
    long climbOffRopeSinceMs = 0L;
    long climbIntentlessSinceMs = 0L;
    long climbNoProgressSinceMs = 0L;
    int climbNoProgressAnchorY = Integer.MIN_VALUE;
    int avoidClimbFromRegionId = -1;
    int avoidClimbStartX = Integer.MIN_VALUE;
    int avoidClimbStartY = Integer.MIN_VALUE;
    long avoidClimbUntilMs = 0L;

    volatile long xWallContactAtMs = 0L;

    boolean movementBroadcastValid = false;
    int lastBroadcastX = 0;
    int lastBroadcastY = 0;
    int lastBroadcastVelX = 0;
    int lastBroadcastVelY = 0;
    int lastBroadcastStance = 0;
    int lastBroadcastFh = 0;
    int lastGroundFhId = 0;
    long lastBroadcastAtMs = 0L;

    BotMovementState(Character bot, Character owner) {
        this.bot = bot;
        this.owner = owner;
        this.lastMap = bot == null ? null : bot.getMap();
    }

}
