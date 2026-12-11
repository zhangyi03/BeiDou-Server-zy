package org.gms.soloMapling.ArtificialPlayer.BotTypes.OPQ;

import java.awt.Point;
import java.awt.Rectangle;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

public final class OrbisStage6Plan {

    private OrbisStage6Plan() {
    }

    public static final int MAP_LOUNGE_HIDDEN = 920010604;

    public static final int LOUNGE_HIDDEN_SQUAD_SIZE = 5;

    public static final int LOUNGE_HIDDEN_BOX_REACTOR = 2002002;

    public static final int LOUNGE_HIDDEN_BOX_COUNT = 10;

    public static final int LOUNGE_HIDDEN_BOX_TERMINAL_STATE = 4;

    public static final int LOUNGE_HIDDEN_BOX_MAX_HITS = 8;

    public static final long LOUNGE_HIDDEN_BOX_LEG_BUDGET_MS = 12_000L;

    public static final int LOUNGE_HIDDEN_BOX_SIEGE_ROUNDS = 2;

    public static final long LOUNGE_HIDDEN_BOX_SIEGE_LEG_BUDGET_MS = 45_000L;
    public static final long LOUNGE_LEADER_CHASE_LEG_BUDGET_MS = 180_000L;

    public static final long LOUNGE_HIDDEN_BOX_FINAL_SWEEP_MS = 20_000L;

    public static final int LOUNGE_HIDDEN_BOX_GIVE_UP_FAILS = 3;

    public static final Point LOUNGE_HIDDEN_IN_PORTAL = new Point(-44, -377);

    public static final Point LOUNGE_HIDDEN_RETURN_PORTAL = new Point(36, 55);

    public static final List<Integer> LOUNGE_ROOM_IDS = List.of(OrbisPqPlan.MAP_LOUNGE_R1, OrbisPqPlan.MAP_LOUNGE_R2, OrbisPqPlan.MAP_LOUNGE_R3);

    public static final List<Point> LOUNGE_ROOM_IN_PORTALS = List.of(
            new Point(-42, -1266), new Point(-47, -1830), new Point(-43, -2333));

    public static final Point LOUNGE_ROOM_OUT_PORTAL = new Point(-39, -644);

    public static final List<Integer> LOUNGE_ROOM_MOB_FLOORS = List.of(-1046, -1444, -1845);

    public static final List<Integer> LOUNGE_ROOM_ASCENT_LANDINGS = List.of(-1444, -1046, -643);

    public static final List<Point> LOUNGE_R1_DESCENT = List.of(
            new Point(-238, -644), new Point(149, -1045), new Point(-230, -1445));

    public static final List<Point> LOUNGE_R2_DESCENT = List.of(
            new Point(151, -643), new Point(149, -1045), new Point(149, -1445));

    public static final List<Point> LOUNGE_R3_DESCENT = List.of(
            new Point(149, -644), new Point(-238, -1046), new Point(152, -1447));

    public static final List<Point> LOUNGE_R1_ASCENT = List.of(
            new Point(-238, -1844), new Point(150, -1445), new Point(-237, -1046));

    public static final List<Point> LOUNGE_R2_ASCENT = List.of(
            new Point(-238, -1844), new Point(-238, -1444), new Point(-237, -1046));

    public static final List<Point> LOUNGE_R3_ASCENT = List.of(
            new Point(150, -1846), new Point(-238, -1444), new Point(147, -1043));

    public static final int LOUNGE_FLOOR_TOL_Y = 120;

    public static final long LOUNGE_FLOOR_SWEEP_MS = 8_000L;

    public static final long LOUNGE_FLOOR_SWEEP_QUIET_MS = 1_500L;

    public static final int LOUNGE_PORTAL_BOUNCE_MIN_DX_PX = 120;

    public static final int LOUNGE_STEALTH_MOB = 9300043;

    public static final int LOUNGE_STEALTH_SAMPLE_MS = 700;

    public static final int LOUNGE_STEALTH_MOVE_TOL_PX = 2;

    public static final int LOUNGE_ROOM_DELIVER_THRESHOLD = 5;

    public static final int LOUNGE_ROOM_DOOR_BUDGET_MS = 25_000;

    public static final int LOUNGE_ROOM_DOOR_BRANCH_ATTEMPTS = 2;

    public static final int LOUNGE_JUMP_BOOST_STAT = 160;
}
