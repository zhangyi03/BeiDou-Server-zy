package org.gms.soloMapling.ArtificialPlayer.BotTypes.LudiPQ;

import java.awt.Point;
import java.util.List;

public final class LudiStage2Plan {
    public static final int MAP_ID = 922010200;
    public static final int HIDDEN_MAP_ID = 922010201;
    public static final int PASS_ITEM_ID = 4001022;
    public static final int NORMAL_REACTOR_ID = 2202003;
    public static final int TRAP_REACTOR_ID = 2200002;
    public static final int TRAP_HIT_COUNT = 4;
    public static final long TRAP_HIT_PAUSE_MS = 120L;
    public static final int BOX_TERMINAL_STATE = 4;
    public static final int MAIN_PASSES = 11;
    public static final int HIDDEN_PASSES = 4;
    public static final int REQUIRED_PASSES = MAIN_PASSES + HIDDEN_PASSES;

    public static final int SAME_LEDGE_Y = 144;
    public static final int CROSS_LEDGE_PENALTY_PX = 300;

    public record BoxStand(int boxX, int boxY, int platformY, int spanXMin, int spanXMax) {

        public Point standPoint() {
            int standX = Math.max(spanXMin, Math.min(spanXMax, boxX));
            return new Point(standX, platformY);
        }

        public boolean matches(Point boxPos) {
            return boxPos != null && boxPos.x == boxX && boxPos.y == boxY;
        }
    }

    public static final List<BoxStand> BOX_STANDS = List.of(
            new BoxStand(-51, 129, 129, -265, 265),
            new BoxStand(51, -178, -177, -179, 178),
            new BoxStand(-63, -489, -489, -186, 171),
            new BoxStand(-214, -738, -738, -265, -13),
            new BoxStand(158, -770, -770, 19, 195),
            new BoxStand(-145, -889, -889, -215, -39),
            new BoxStand(-70, -1108, -1108, -265, -35),
            new BoxStand(203, -1133, -1133, -35, 265),
            new BoxStand(155, -1661, -1661, 32, 208),
            new BoxStand(-170, -1860, -1860, -210, -34),
            new BoxStand(138, -2355, -2354, -178, 179));

    public record Rope(int x, int topY, int bottomY) {
    }

    public static final List<Rope> ROPES = List.of(
            new Rope(-117, -175, 87),
            new Rope(-123, -736, -491),
            new Rope(-178, -1106, -910),
            new Rope(-95, -1428, -1161),
            new Rope(24, -2352, -2178),
            new Rope(-101, -1858, -1591),
            new Rope(109, -2121, -1854),
            new Rope(62, -1659, -1307),
            new Rope(114, -487, -290));

    public static final int ROPE_GRAB_SLACK_PX = 60;
    public static final int ROPE_MIN_TRAVEL_PX = 40;

    private LudiStage2Plan() {
    }

    public static int perBotThreshold(int workerCount) {
        if (workerCount <= 0) {
            return REQUIRED_PASSES;
        }
        return Math.max(1, (REQUIRED_PASSES + workerCount - 1) / workerCount);
    }

    public static long boxAssignScore(int botX, int botY, int boxX, int boxY) {
        long score = Math.abs((long) boxX - botX) + Math.abs((long) boxY - botY);
        if (Math.abs(boxY - botY) > SAME_LEDGE_Y) {
            score += CROSS_LEDGE_PENALTY_PX;
        }
        return score;
    }

    public static int[] assignBoxes(long[][] scores) {
        return org.gms.soloMapling.ArtificialPlayer.BotRuntime.PartyStageDuty.greedyNearestAssign(scores);
    }

    public static Point boxStand(Point boxPos) {
        for (BoxStand stand : BOX_STANDS) {
            if (stand.matches(boxPos)) {
                return stand.standPoint();
            }
        }
        return null;
    }

    public static Point approachRope(Point from, Point to) {
        if (from == null || to == null) {
            return null;
        }
        boolean goingUp = to.y < from.y;
        Point best = null;
        long bestScore = Long.MAX_VALUE;
        for (Rope rope : ROPES) {
            if (goingUp) {
                if (Math.abs((long) from.y - rope.bottomY()) > ROPE_GRAB_SLACK_PX
                        || rope.topY() > from.y - ROPE_MIN_TRAVEL_PX) {
                    continue;
                }
                if (rope.topY() < to.y) {
                    continue;
                }
                long score = Math.abs((long) rope.x() - from.x) * 2L + Math.abs((long) rope.topY() - to.y);
                if (score < bestScore) {
                    bestScore = score;
                    best = new Point(rope.x(), rope.bottomY());
                }
            } else {
                if (Math.abs((long) from.y - rope.topY()) > ROPE_GRAB_SLACK_PX
                        || rope.bottomY() < from.y + ROPE_MIN_TRAVEL_PX) {
                    continue;
                }
                if (rope.bottomY() > to.y) {
                    continue;
                }
                long score = Math.abs((long) rope.x() - from.x) * 2L + Math.abs((long) rope.bottomY() - to.y);
                if (score < bestScore) {
                    bestScore = score;
                    best = new Point(rope.x(), rope.topY());
                }
            }
        }
        return best;
    }
}
