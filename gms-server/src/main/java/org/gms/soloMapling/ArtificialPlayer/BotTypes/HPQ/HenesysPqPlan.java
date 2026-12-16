package org.gms.soloMapling.ArtificialPlayer.BotTypes.HPQ;

import java.awt.Point;
import java.util.Arrays;
import java.util.Collection;
import java.util.List;

public final class HenesysPqPlan {

    public static final int MAP_ID = 910010000;
    public static final int RECRUIT_MAP_ID = 100000200;
    public static final int EVENT_MAP_MIN_ID = 910010000;
    public static final int EVENT_MAP_MAX_ID = 910010400;
    public static final int CLEAR_MAP_ID = 910010100;
    public static final int EXIT_MAP_ID = 910010300;

    public static final List<Integer> SEED_REACTOR_IDS = List.of(9102002, 9102003, 9102004, 9102005, 9102006, 9102007);

    public static final int SEED_REACTOR_STATES = 5;

    public static final int BLUE_SEED_REACTOR_ID = 9102007;

    public static final int SEED_REACTOR_DROP_CHANCE = 3;

    public static final int SEED_LIGHT_GREEN = 4001095;
    public static final int SEED_PURPLE = 4001096;
    public static final int SEED_PINK = 4001097;
    public static final int SEED_BROWN = 4001098;
    public static final int SEED_YELLOW = 4001099;
    public static final int SEED_BLUE = 4001100;

    public static final int RICE_CAKE = 4001101;

    public static final int CAKE_HANDOFF_MIN = 1;

    public static boolean shouldHandOffCakes(int cakesOnHand) {
        return cakesOnHand >= CAKE_HANDOFF_MIN;
    }

    public static final int RICE_CAKE_REQUIRED = 10;

    public static final String RICE_CAKE_REMINDER =
            "队长，月妙已经捣出了 10 份年糕！请去找守卫这个山丘的兴儿提交年糕吧！";

    public static boolean needsMoreCakeHandoffs(int handedThisRun) {
        return handedThisRun < RICE_CAKE_REQUIRED;
    }

    public static boolean riceCakesReadyToSubmit(int bunnyProduced, int pickedThisRun, int leaderHolding) {
        return bunnyProduced >= RICE_CAKE_REQUIRED
                && pickedThisRun >= RICE_CAKE_REQUIRED
                && leaderHolding >= RICE_CAKE_REQUIRED;
    }

    public static final int CAKE_PICKUP_RANGE = 60;

    public static final int HANDOFF_NEAR_X = 30;

    public static final int HANDOFF_NEAR_Y = 40;

    public static final long HANDOFF_APPROACH_MS = 15_000L;

    public static final int HANDOFF_LEG_PX = 120;

    public static final long HANDOFF_LEG_BUDGET_MS = 1_500L;

    public static final int HANDOFF_JUMP_TRIPWIRE_PX = 200;

    public static boolean nearLeader(Point botPos, Point leaderPos) {
        if (botPos == null || leaderPos == null) {
            return false;
        }
        return Math.abs(botPos.x - leaderPos.x) <= HANDOFF_NEAR_X
                && Math.abs(botPos.y - leaderPos.y) <= HANDOFF_NEAR_Y;
    }

    public static Point approachLegTarget(Point botPos, Point leaderPos, int legPx) {
        if (botPos == null || leaderPos == null) {
            return null;
        }
        if (legPx <= 0) {
            return new Point(leaderPos);
        }
        int dx = leaderPos.x - botPos.x;
        int dy = leaderPos.y - botPos.y;
        if (Math.abs(dx) <= legPx && Math.abs(dy) <= legPx) {
            return new Point(leaderPos);
        }
        double dist = Math.sqrt((double) dx * dx + (double) dy * dy);
        if (dist <= legPx) {
            return new Point(leaderPos);
        }
        double t = legPx / dist;
        return new Point(botPos.x + (int) Math.round(dx * t), botPos.y + (int) Math.round(dy * t));
    }

    public static final List<Integer> FLOWER_REACTOR_IDS = List.of(9108000, 9108001, 9108002, 9108003, 9108004, 9108005);

    public static final List<Integer> FLOWER_SEED_BY_INDEX = List.of(SEED_LIGHT_GREEN, SEED_PURPLE, SEED_PINK,
            SEED_BROWN, SEED_YELLOW, SEED_BLUE);

    public static final List<Point> FLOWER_POSITION = List.of(
            new Point(4, -690),
            new Point(182, -452),
            new Point(0, -210),
            new Point(-358, -210),
            new Point(-535, -449),
            new Point(-359, -692));

    public static final Point MOON_BUNNY_SPAWN_POSITION = new Point(-183, -433);

    public static final Point MOON_BUNNY_POSITION = new Point(-183, -730);

    public static Point flowerStandFor(int workerIndex) {
        int idx = Math.max(0, Math.min(workerIndex, FLOWER_POSITION.size() - 1));
        return FLOWER_POSITION.get(idx);
    }

    public static final List<Integer> GUARD_MONSTER_IDS = List.of(9300062, 9300063, 9300064, 9300081, 9300082, 9300083);

    public static final int PROTECT_RADIUS = 420;

    public static final int THREAT_SCAN_MARGIN = 80;

    public static final Point PATROL_CENTER = MOON_BUNNY_POSITION;

    public static final List<Point> PATROL_POINTS = buildPatrolPoints();

    public static boolean verifyPatrolOrder() {
        for (int i = 0; i < PATROL_POINTS.size(); i++) {
            Point a = PATROL_POINTS.get(i);
            Point b = PATROL_POINTS.get((i + 1) % PATROL_POINTS.size());
            Point c = PATROL_POINTS.get((i + 2) % PATROL_POINTS.size());
            long cross = (long) (b.x - a.x) * (c.y - a.y) - (long) (b.y - a.y) * (c.x - a.x);
            if (cross <= 0) {
                return false;
            }
        }
        return true;
    }

    public static long patrolDistanceSq(Point p) {
        if (p == null) {
            return Long.MAX_VALUE;
        }
        long dx = p.x - PATROL_CENTER.x;
        long dy = p.y - PATROL_CENTER.y;
        return dx * dx + dy * dy;
    }

    public static int nextPatrolIndex(int start) {
        int n = PATROL_POINTS.size();
        if (n <= 0) {
            return -1;
        }
        return Math.floorMod(start + 1, n);
    }

    public static double clockwiseRank(Point p) {
        if (p == null) {
            return Double.MAX_VALUE;
        }
        double dy = (double) p.y - PATROL_CENTER.y;
        double dx = (double) p.x - PATROL_CENTER.x;
        if (dx == 0.0 && dy == 0.0) {
            return Double.MAX_VALUE;
        }
        return Math.atan2(dy, dx);
    }

    private static List<Point> buildPatrolPoints() {
        return List.of(FLOWER_POSITION.get(0), FLOWER_POSITION.get(1), FLOWER_POSITION.get(2),
                FLOWER_POSITION.get(3), FLOWER_POSITION.get(4), FLOWER_POSITION.get(5));
    }

    public static final int MIN_SPREAD_DIST = 60;

    public static final long PATROL_DWELL_MS = 700L;

    public static final long PATROL_ADVANCE_BUDGET_MS = 20_000L;

    public static final int STATION_TOLERANCE_X = 30;

    public static final int STATION_TOLERANCE_Y = 40;

    public static int[] assignPatrolStations(int count) {
        int n = PATROL_POINTS.size();
        int[] claim = new int[count];
        Arrays.fill(claim, -1);
        if (count <= 0 || n <= 0) {
            return claim;
        }
        int step = Math.max(1, n / count);
        for (int i = 0; i < count; i++) {
            claim[i] = Math.floorMod(i * step, n);
        }
        return claim;
    }

    public static int[] spreadPatrolStations(int count) {
        return assignPatrolStations(count);
    }

    public static int nextStation(int station) {
        return nextPatrolIndex(station);
    }

    public static int patrolStationIndexFor(Point position) {
        return stationIndexAt(position);
    }

    public static int nearestFreeStation(Point from, Collection<Integer> claimed) {
        int best = -1;
        long bestDist = Long.MAX_VALUE;
        for (int i = 0; i < PATROL_POINTS.size(); i++) {
            if (claimed != null && claimed.contains(i)) {
                continue;
            }
            long d = from == null ? i : squared(from, PATROL_POINTS.get(i));
            if (d < bestDist) {
                bestDist = d;
                best = i;
            }
        }
        return best;
    }

    public static int nearestIndexTo(List<Point> candidates, Point target) {
        if (candidates == null || target == null) {
            return -1;
        }
        int best = -1;
        long bestDist = Long.MAX_VALUE;
        for (int i = 0; i < candidates.size(); i++) {
            Point p = candidates.get(i);
            if (p == null) {
                continue;
            }
            long d = squared(p, target);
            if (d < bestDist) {
                bestDist = d;
                best = i;
            }
        }
        return best;
    }

    public static int stationIndexAt(Point p) {
        if (p == null) {
            return -1;
        }
        for (int i = 0; i < PATROL_POINTS.size(); i++) {
            Point station = PATROL_POINTS.get(i);
            if (Math.abs(p.x - station.x) <= STATION_TOLERANCE_X
                    && Math.abs(p.y - station.y) <= STATION_TOLERANCE_Y) {
                return i;
            }
        }
        return -1;
    }

    private static long squared(Point a, Point b) {
        long dx = (long) a.x - b.x;
        long dy = (long) a.y - b.y;
        return dx * dx + dy * dy;
    }

    public static final int MOON_BUNNY_MOB_ID = 9300061;

    public static final int REWARD_NPC_ID = 1012114;

    public static final long AUTO_START_DELAY_MS = 3_000L;

    public static final long AUTO_START_WORKER_WAIT_MS = 15_000L;

    public static final long TOTAL_TIMEOUT_MS = 10 * 60_000L;

    public static final long FLOWER_ACT_BUDGET_MS = 8_000L;

    public static final int SEED_DUTY_PER_WORKER = 1;

    public static final long FLOWER_VERIFY_BUDGET_MS = 12_000L;

    public static final long PLANT_PHASE_BUDGET_MS = 300_000L;

    public static final long PLANT_RETRY_WAIT_MS = 1_500L;

    public static final int PLANT_FLOWER_MAX_FAILURES = 8;

    public static final byte FLOWER_STATE_EMPTY = 0;

    public static final long PLANT_MOVE_BUDGET_MS = 25_000L;

    public static final String PLANT_PROGRESS_NOTICE =
            "机器人正在补种还没开花的花台（已种好 %d/%d），请稍候！";

    public static int flowerSeedForFlowerIndex(int flowerIndex) {
        if (flowerIndex < 0) {
            flowerIndex = 0;
        }
        if (flowerIndex >= FLOWER_SEED_BY_INDEX.size()) {
            flowerIndex = FLOWER_SEED_BY_INDEX.size() - 1;
        }
        return FLOWER_SEED_BY_INDEX.get(flowerIndex);
    }

    private HenesysPqPlan() {
    }
}