package org.gms.soloMapling.ArtificialPlayer.BotTypes.OPQ;

import java.awt.Point;
import java.awt.Rectangle;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

public final class OrbisStage2Plan {

    public static final int MAP_ID = OrbisPqPlan.MAP_WALK;

    public static final int WALK_SMALL_NEEDED = 30;


    public static final List<Point> WALK_PORTALS = List.of(
            new Point(-109, -328),
            new Point(-108, -719),
            new Point(-105, -1120),
            new Point(293, -1312),
            new Point(290, -913),
            new Point(289, -518));
    public static final int WALK_PORTAL_BOTS = 5;
    public static final int WALK_PORTAL_PLAYER_INDEX = 0;
    public static final List<Point> WALK_PORTALS_FOR_BOTS =
            List.copyOf(WALK_PORTALS.subList(WALK_PORTAL_PLAYER_INDEX + 1, WALK_PORTALS.size()));
    public static final long WALK_PORTAL_APPROACH_BUDGET_MS = 12_000L;
    public static final int WALK_RETURN_PORTAL_MAX_STEPS = 3;
    public static final long WALK_PORTAL_SETTLE_MS = 1_000L;
    public static final int WALK_PORTAL_LANDING_RADIUS = 300;
    public static final int WALK_PLATFORM_LEASH_TOL_Y = OrbisPqPlan.PLATFORM_LEASH_TOL_Y;


    public static final int WALK_TAKEOVER_SLOT_INDEX = 0;
    public static final int WALK_TAKEOVER_ANCHOR_Y_TOL = 40;
    public static final long WALK_TAKEOVER_ALIGN_BUDGET_MS = 8_000L;
    public static final int WALK_TAKEOVER_DROP_ATTEMPTS = 3;
    public static final long WALK_TAKEOVER_LAND_MS = 1_500L;
    public static final int WALK_TAKEOVER_GIVEUP_FAILS = 4;
    public static final long WALK_TAKEOVER_BLOCKED_GRACE_MS = 90_000L;


    public static int walkFragQuotaFor(int totalWorkers, int needed, int workerIndex) {
        if (totalWorkers <= 0 || needed <= 0) {
            return Math.max(needed, 0);
        }
        int base = needed / totalWorkers;
        int rem = needed % totalWorkers;
        return base + (workerIndex >= 0 && workerIndex < rem ? 1 : 0);
    }


    public record WalkStation(Point trigger, Point landing, int regionId) {
    }

    private OrbisStage2Plan() {
    }
}
