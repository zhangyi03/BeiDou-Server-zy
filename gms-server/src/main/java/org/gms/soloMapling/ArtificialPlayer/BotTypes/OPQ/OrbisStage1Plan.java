package org.gms.soloMapling.ArtificialPlayer.BotTypes.OPQ;

import java.awt.Point;

public final class OrbisStage1Plan {

    private OrbisStage1Plan() {
    }

    public static final int REACTOR_CLOUD = 2002001;

    public static final String CLOUD_NAME_PREFIX = "cloud";

    public static final int CLOUD_REACTOR_COUNT = 20;

    public static final int CLOUD_REACTOR_TERMINAL_STATE = 4;

    /** 一朵云最多挥几下（老版本 {@code MAX_REACTOR_HITS}：云朵 4 下必碎）。 */
    public static final int MAX_REACTOR_HITS = 4;

    /** 两次挥击之间的间隔（老版本 {@code SWING_INTERVAL_MS}，约 1H 攻速）。 */
    public static final long SWING_INTERVAL_MS = 700L;

    /** 判定「站到云朵脚下」的距离容差：dx、dy 都要在 200px 内（只比 dx 会在塔里对着空气挥）。 */
    public static final int REACTOR_HIT_RANGE_PX = 200;

    /** 走位下发后等的 settle 时间（老版本 {@code NAVIGATE_SETTLE_MS}）。 */
    public static final long NAVIGATE_SETTLE_MS = 1_500L;

    /** 捡片时先在自己脚下扫这个半径。 */
    public static final int LOOT_SCAN_RANGE_PX = 150;

    /** 脚下没扫到时的向下探测：最多 30 段，每段 120px（云片会穿过几层地板掉下去）。 */
    public static final int LOOT_FALLBACK_STEPS = 30;

    public static final int LOOT_FALLBACK_STEP_PX = 120;

    public static final int NPC_EAK = 2013001;

    public static final String PROP_STG0 = "statusStg0";

    public static Point cloudApproachWaypoint(String cloudName) {
        return OrbisPqPlan.CLOUD_APPROACH_WAYPOINT.get(cloudName);
    }

    public static final int CLOUDS_NEEDED = 20;

    /**
     * 每台机器人攒够几片云片才交给队长（交接批大小）。
     *
     * <p>2 片时机器人频繁跑队长身边交一次、聊天刷屏；改成 4 片后一台机器人打满 4 片才回来一趟，
     * 20 片只需 5 台满产机器人。同时驱动两处：{@link #shouldOffloadClouds} 的交接阈值、
     * 以及 {@link #CLOUD_MIN_PRODUCING_BOTS} 的按量折算。
     */
    public static final int CLOUD_HANDOFF_PER_BOT = 4;

    public static final int CLOUD_MIN_PRODUCING_BOTS =
            (CLOUDS_NEEDED + CLOUD_HANDOFF_PER_BOT - 1) / CLOUD_HANDOFF_PER_BOT;

    public static boolean shouldOffloadClouds(int held) {
        return held >= CLOUD_HANDOFF_PER_BOT;
    }
}
