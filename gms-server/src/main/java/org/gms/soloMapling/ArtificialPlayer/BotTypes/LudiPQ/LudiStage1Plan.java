package org.gms.soloMapling.ArtificialPlayer.BotTypes.LudiPQ;

import java.awt.Point;
import java.util.List;

public final class LudiStage1Plan {
    public static final int MAP_ID = 922010100;
    public static final List<Integer> MONSTER_IDS = List.of(9300005, 9300006);
    public static final int REQUIRED_PASSES = 25;

    public record Ledge(int y, int xMin, int xMax) {
        public boolean contains(int x) {
            return x >= xMin && x <= xMax;
        }

        public Point standPoint(int x) {
            int lo = xMin + STAND_INSET_PX;
            int hi = xMax - STAND_INSET_PX;
            if (hi < lo) {
                return new Point((xMin + xMax) / 2, y);
            }
            return new Point(Math.max(lo, Math.min(hi, x)), y);
        }
    }

    public record Rope(int x, int topY, int bottomY) {
    }

    public static final int STAND_INSET_PX = 12;
    public static final int LEDGE_BELOW_MAX_PX = 64;
    public static final int SAME_ATTACK_BAND_PX = 64;
    public static final int ROPE_GRAB_X_PX = 24;
    public static final int ROPE_END_SLACK_PX = 32;
    public static final int ROPE_MIN_TRAVEL_PX = 40;

    public static final List<Ledge> LEDGES = List.of(
            new Ledge(-3488, -26, 265),
            new Ledge(-3461, -265, -26),
            new Ledge(-3293, -265, -260),
            new Ledge(-3280, -245, -180),
            new Ledge(-3258, -217, -153),
            new Ledge(-3236, -193, -125),
            new Ledge(-3214, -169, -98),
            new Ledge(-3181, -184, -31),
            new Ledge(-3180, 113, 173),
            new Ledge(-3147, 85, 152),
            new Ledge(-3114, 56, 124),
            new Ledge(-3080, -27, 58),
            new Ledge(-3016, 33, 209),
            new Ledge(-2982, -265, -29),
            new Ledge(-2818, -183, 174),
            new Ledge(-2552, -178, 179),
            new Ledge(-2289, -208, -32),
            new Ledge(-2288, 69, 154),
            new Ledge(-2123, -169, -109),
            new Ledge(-2090, -148, -81),
            new Ledge(-2057, -120, -52),
            new Ledge(-2057, 112, 172),
            new Ledge(-2024, 84, 151),
            new Ledge(-1991, 55, 123),
            new Ledge(-1990, -174, -114),
            new Ledge(-1957, -153, -86),
            new Ledge(-1925, 109, 169),
            new Ledge(-1924, -125, -57),
            new Ledge(-1892, 81, 148),
            new Ledge(-1859, -120, -69),
            new Ledge(-1859, 52, 120),
            new Ledge(-1793, -203, -27),
            new Ledge(-1793, 77, 128),
            new Ledge(-1728, 32, 208),
            new Ledge(-1512, -265, -243),
            new Ledge(-1512, 244, 265),
            new Ledge(-1499, -228, -163),
            new Ledge(-1499, 164, 229),
            new Ledge(-1477, -200, -136),
            new Ledge(-1477, 137, 201),
            new Ledge(-1455, -176, -108),
            new Ledge(-1455, 109, 177),
            new Ledge(-1433, -152, -81),
            new Ledge(-1433, 82, 153),
            new Ledge(-1399, -180, 177),
            new Ledge(-1153, 27, 107),
            new Ledge(-1147, -173, -20),
            new Ledge(-1092, 62, 142),
            new Ledge(-1031, 97, 177),
            new Ledge(-968, 20, 265),
            new Ledge(-751, -171, -18),
            new Ledge(-713, 31, 207),
            new Ledge(-572, 106, 166),
            new Ledge(-539, 78, 145),
            new Ledge(-506, 49, 117),
            new Ledge(-450, 30, 265),
            new Ledge(-180, -178, 179),
            new Ledge(130, -265, 265),
            new Ledge(542, -265, 265));

    public static final List<Rope> ROPES = List.of(
            new Rope(-117, -178, 85),
            new Rope(164, -448, -185),
            new Rope(165, -711, -622),
            new Rope(220, -966, -698),
            new Rope(-123, -1397, -1222),
            new Rope(-93, -1791, -1524),
            new Rope(-72, -2287, -2111),
            new Rope(-119, -2550, -2291),
            new Rope(72, -2816, -2554),
            new Rope(97, -3014, -2839),
            new Rope(165, -3486, -3219));

    private LudiStage1Plan() {
    }

    public static Ledge ledgeAt(Point position) {
        if (position == null) {
            return null;
        }
        Ledge containing = null;
        Ledge nearest = null;
        int nearestGap = Integer.MAX_VALUE;
        for (Ledge ledge : LEDGES) {
            int gap = ledge.y() - position.y;
            if (gap < 0 || gap > LEDGE_BELOW_MAX_PX) {
                continue;
            }
            if (containing == null && ledge.contains(position.x)) {
                containing = ledge;
            }
            if (gap < nearestGap) {
                nearestGap = gap;
                nearest = ledge;
            }
        }
        return containing != null ? containing : nearest;
    }

    public static Integer ledgeYFor(Point position) {
        Ledge ledge = ledgeAt(position);
        return ledge == null ? null : ledge.y();
    }

    public static boolean sameLedge(Point a, Point b) {
        Integer ledgeA = ledgeYFor(a);
        Integer ledgeB = ledgeYFor(b);
        return ledgeA != null && ledgeA.equals(ledgeB);
    }

    public static boolean withinSameAttackBand(Point botPos, Point targetPos) {
        Ledge botLedge = ledgeAt(botPos);
        Ledge targetLedge = ledgeAt(targetPos);
        if (botLedge == null || targetLedge == null) {
            return true;
        }
        return Math.abs(botLedge.y() - targetLedge.y()) <= SAME_ATTACK_BAND_PX;
    }

    public static Point standPoint(Point targetPos) {
        if (targetPos == null) {
            return null;
        }
        Ledge ledge = ledgeAt(targetPos);
        return ledge == null ? targetPos : ledge.standPoint(targetPos.x);
    }

    public static Point descentRopeLeg(Point from, Point to) {
        if (from == null || to == null) {
            return null;
        }
        Ledge fromLedge = ledgeAt(from);
        if (fromLedge == null) {
            return null;
        }
        Rope best = null;
        int bestScore = Integer.MAX_VALUE;
        for (Rope rope : ROPES) {
            if (rope.bottomY() - rope.topY() < ROPE_MIN_TRAVEL_PX) {
                continue;
            }
            if (rope.x() < fromLedge.xMin() - ROPE_GRAB_X_PX || rope.x() > fromLedge.xMax() + ROPE_GRAB_X_PX) {
                continue;
            }
            if (Math.abs(rope.topY() - fromLedge.y()) > ROPE_END_SLACK_PX) {
                continue;
            }
            if (rope.bottomY() <= fromLedge.y() + ROPE_MIN_TRAVEL_PX) {
                continue;
            }
            if (rope.bottomY() > to.y + ROPE_END_SLACK_PX) {
                continue;
            }
            int score = Math.abs(rope.x() - from.x) + Math.abs(rope.bottomY() - to.y) / 4;
            if (score < bestScore) {
                bestScore = score;
                best = rope;
            }
        }
        return best == null ? null : new Point(best.x(), best.bottomY());
    }
}
