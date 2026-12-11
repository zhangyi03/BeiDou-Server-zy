package org.gms.soloMapling.ArtificialPlayer.BotTypes.OPQ;

import java.awt.Point;
import java.awt.Rectangle;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

public final class OrbisStage5Plan {

    private OrbisStage5Plan() {
    }

    public static final int FRAG_4 = 4001047;

    public static final String PROP_STG4 = "statusStg4";

    public static final String PROP_SEALED_PREFIX = "stage4_";

    public static final int SEALED_AREA_COUNT = 3;

    public static final int SEALED_COMBO_TOTAL = 3;

    public static int[] randomSealedCombo() {
        int[] combo = new int[SEALED_AREA_COUNT];
        int remaining = SEALED_COMBO_TOTAL;
        for (int i = 0; i < combo.length - 1; i++) {
            int pick = (int) Math.round(Math.random() * remaining);
            pick = Math.max(0, Math.min(pick, remaining));
            combo[i] = pick;
            remaining -= pick;
        }
        combo[combo.length - 1] = Math.max(0, remaining);
        return combo;
    }

    public static final long SEALED_SETTLE_BUDGET_MS = 25_000L;

    public static final int SEALED_SURFACE_TOLERANCE_Y = 30;

    public static final Point SEALED_CLIMB_WAYPOINT = new Point(-141, -657);

    public static final long SEALED_WAYPOINT_BUDGET_MS = 15_000L;

    public static final String SEALED_CHUTE_PORTAL_NAME = "pt00";

    public static final int SEALED_CHUTE_PASSED_Y = -800;

    public static final long SEALED_CHUTE_APPROACH_BUDGET_MS = 12_000L;

    public static final long SEALED_CHUTE_SETTLE_MS = 400L;

    public static final long SEALED_CHUTE_HOLD_MS = 1_500L;

    public static final long SEALED_CHUTE_HOLD_SLACK_MS = 800L;

    public static final int SEALED_CHUTE_ON_TOL_X = 20;

    public static final int SEALED_CHUTE_ON_TOL_Y = 20;

    public static final int SEALED_CHUTE_PRECISE_ATTEMPTS = 3;

    public static final long SEALED_DESCEND_BUDGET_MS = 20_000L;

    public static final long SEALED_DESCEND_ALIGN_BUDGET_MS = 6_000L;

    public static final long SEALED_DESCEND_LAND_MS = 900L;

    public static final int SEALED_DESCEND_DROP_ATTEMPTS = 3;

    public static final List<Point> SEALED_STONE4_ROUTE = List.of(new Point(92, -1323));

    public static final Point SEALED_STONE4_STAND = new Point(-47, -1390);

    public static final List<Point> SEALED_STAND_POINTS = List.of(
            new Point(-163, -780),
            new Point(-41, -887),
            new Point(78, -784));

    public static final int SEALED_MIDDLE_AREA_INDEX = 1;

    public static final int SEALED_UPPER_STEP_EDGE_X = 27;

    public static final int SEALED_UPPER_STEP_RIGHT_X = 220;

    public static final long SEALED_MIDDLE_LAUNCH_BUDGET_MS = 12_000L;

    public static final long SEALED_MIDDLE_LAND_MS = 900L;

    public static final int SEALED_MIDDLE_JUMP_ATTEMPTS = 4;

    public static final List<Integer> SEALED_MIDDLE_LAUNCH_X = List.of(46, 42, 48, 38, 34);

    public static final Point SEALED_UPPER_STEP_POINT = new Point(30, -1037);

    public static final int SEALED_UPPER_STEP_ALIGN_TOL_X = 5;

    public static final int SEALED_UPPER_STEP_ALIGN_TOL_Y = 20;

    public static final int SEALED_UPPER_STEP_ALIGN_BAND_Y = 130;

    public static final int SEALED_UPPER_STEP_ALIGN_STALL_TICKS = 4;

    public static List<Integer> sealedPlatformPlan(int[] targets, int bots) {
        List<Integer> plan = new ArrayList<>();
        if (targets == null || bots <= 0) {
            return plan;
        }
        for (int i = 0; i < targets.length && plan.size() < bots; i++) {
            for (int k = 0; k < Math.max(0, targets[i]) && plan.size() < bots; k++) {
                plan.add(i);
            }
        }
        return plan;
    }
}
