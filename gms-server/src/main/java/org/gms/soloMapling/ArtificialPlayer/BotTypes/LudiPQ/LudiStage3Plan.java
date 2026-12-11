package org.gms.soloMapling.ArtificialPlayer.BotTypes.LudiPQ;

import java.awt.Point;

public final class LudiStage3Plan {
    public static final int MAP_ID = 922010300;
    public static final int MONSTER_ID = 9300007;
    public static final int REACTOR_ID = 2201001;
    public static final int INITIAL_MONSTERS = 8;
    public static final int REACTOR_COUNT = 8;
    public static final int MONSTERS_PER_REACTOR = 9;
    public static final int REQUIRED_PASSES = 32;
    public static final int FLOAT_TOLERANCE_Y = 120;
    private static final int INWARD_STANDOFF_X = 100;

    public static final int COMBAT_STATION_COUNT = 5;

    public static final int SAME_LEDGE_Y = 144;
    public static final int CROSS_LEDGE_PENALTY_PX = 300;

    public static final int COMBAT_FLOOR_STATION = COMBAT_STATION_COUNT - 1;

    public static final int ENTRY_SPAWN_Y = -1_597;

    public static boolean belowEntrySpawn(int y) {
        return y >= ENTRY_SPAWN_Y;
    }

    public static boolean belowEntrySpawn(Point point) {
        return point != null && belowEntrySpawn(point.y);
    }

    public static final int FLOOR_LANE_RADIUS_X = 140;

    public static final int FLOOR_PATROL_RADIUS_X = 80;

    public static final int FLOOR_LANE_MIN_X = -200;

    public static final int FLOOR_LANE_MAX_X = 200;

    public static final int FLY_FLOOR_BAND_Y = 400;

    private LudiStage3Plan() {
    }

    public static long boxAssignScore(int botX, int botY, int boxX, int boxY) {
        long score = Math.abs((long) boxX - botX) + Math.abs((long) boxY - botY);
        if (Math.abs(boxY - botY) > SAME_LEDGE_Y) {
            score += CROSS_LEDGE_PENALTY_PX;
        }
        return score;
    }

    public static int[] assignBoxes(long[][] scores) {
        return org.gms.soloMapling.ArtificialPlayer.BotRuntime.PartyStageDuty.greedyNearestAssignAll(scores);
    }

    public static Point inwardStandoff(Point monsterPosition) {
        int offset = monsterPosition.x < 0 ? INWARD_STANDOFF_X : -INWARD_STANDOFF_X;
        return new Point(monsterPosition.x + offset, monsterPosition.y);
    }

    public static int combatStationForY(int y) {
        if (y <= -2_200) {
            return 0;
        }
        if (y <= -1_600) {
            return 1;
        }
        if (y <= -950) {
            return 2;
        }
        if (y <= -400) {
            return 3;
        }
        return 4;
    }

    public static int initialCombatStation(int workerIndex, int workerCount) {
        return COMBAT_FLOOR_STATION;
    }

    public static int nextCombatStation(int station) {
        return COMBAT_FLOOR_STATION;
    }

    public static int floorLaneX(int workerIndex, int workerCount) {
        if (workerCount <= 1) {
            return 0;
        }
        int index = Math.max(0, Math.min(workerIndex, workerCount - 1));
        return FLOOR_LANE_MIN_X
                + (int) Math.round(index * (FLOOR_LANE_MAX_X - FLOOR_LANE_MIN_X) * 1.0
                / (workerCount - 1));
    }
}
