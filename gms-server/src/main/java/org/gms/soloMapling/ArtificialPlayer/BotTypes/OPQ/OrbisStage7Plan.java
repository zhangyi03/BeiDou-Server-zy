package org.gms.soloMapling.ArtificialPlayer.BotTypes.OPQ;

import java.awt.Point;
import java.awt.Rectangle;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ThreadLocalRandom;

public final class OrbisStage7Plan {

    private OrbisStage7Plan() {
    }

    public static final int FRAG_6 = 4001049;

    public static final int LEVER_TARGET_STATE = 1;

    public static final int LEVER_MAX_HITS = 4;

    public static final String WAYUP_STONE6_NAME = "stone6";

    public static final int WAYUP_LEVER_TARGET_X = -100;

    public static final int WAYUP_LEVER_PROBE_Y = OrbisPqPlan.WAYUP_LEVER_PLATFORM_Y - 6;

    public static final long WAYUP_APPROACH_INTERVAL_MS = 800L;

    public static final long WAYUP_STALL_MS = 12_000L;

    public static final int WAYUP_STALL_MOVE_PX = 30;

    public static final int WAYUP_BRANCH_ATTEMPTS = 5;

    public static int wayupRowForY(int y) {
        for (int r = 0; r < OrbisPqPlan.WAYUP_PORTAL_ROW_YS.size(); r++) {
            if (OrbisPqPlan.WAYUP_PORTAL_ROW_YS.get(r) <= y + OrbisPqPlan.WAYUP_CLIMB_ROW_TOL_Y) {
                return r;
            }
        }
        return -1;
    }

    public static final List<String> WAYUP_LEVER_NAMES = List.of("1", "2", "3", "4", "5");

    public static final int WAYUP_LEVER_REACTOR_ID = 2008007;

    public static final String PROP_STG6 = "statusStg6";

    public static final String PROP_LEVER_COMBO = "stage6_c";

    public static final int WAYUP_LEVER_PUSH_COUNT = 2;

    public static String randomWayupCombo() {
        int n = WAYUP_LEVER_NAMES.size();
        ThreadLocalRandom rnd = ThreadLocalRandom.current();
        int a = rnd.nextInt(n);
        int b = rnd.nextInt(n - 1);
        if (b >= a) {
            b++;
        }
        StringBuilder combo = new StringBuilder(n);
        for (int i = 0; i < n; i++) {
            combo.append(i == a || i == b ? '1' : '0');
        }
        return combo.toString();
    }

    public static final long WAYUP_LEVER_LEG_BUDGET_MS = 15_000L;

    public static final int WAYUP_LEVER_ZONE_Y = -4900;

    public static final String PROP_WAYUP_CLIMBER = "nvshenWayupClimber";

    public static boolean wayupAtStone6(Point pos) {
        return pos != null && pos.y >= OrbisPqPlan.WAYUP_STONE6_ZONE_TOP_Y && pos.y <= OrbisPqPlan.WAYUP_STONE6_ZONE_BOTTOM_Y;
    }
}
