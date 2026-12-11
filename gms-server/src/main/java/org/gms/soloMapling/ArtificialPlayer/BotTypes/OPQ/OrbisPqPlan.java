package org.gms.soloMapling.ArtificialPlayer.BotTypes.OPQ;

import java.awt.Point;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

public final class OrbisPqPlan {


    public static final int LOBBY_MAP_ID = 200080101;
    public static final int MAP_CLOUDS = 920010000;
    public static final int MAP_TOWER = 920010100;
    public static final int STAGE1_TOWER_ARRIVAL_X = -36;
    public static final int STAGE1_TOWER_ARRIVAL_Y = -1456;
    public static final int STAGE1_TOWER_ARRIVAL_FOOTHOLD = 221;

    public static final int SEALED_RETURN_TOWER_X = -44;
    public static final int SEALED_RETURN_TOWER_Y = -1664;
    public static final int SEALED_RETURN_TOWER_FOOTHOLD = 235;
    public static final long SEALED_RETURN_DELAY_MS = 3_000L;
    public static final long STATUE_AUTOPLACE_DELAY_MS = 2_000L;
    public static final long SCAR_PLACE_ANIM_MS = 4_000L;
    public static final long SEALED_RETURN_CONFIRM_TIMEOUT_MS = 6_000L;

    public static final int MAP_WALK = 920010200;
    public static final int MAP_STORAGE = 920010300;
    public static final int MAP_MUSIC = 920010400;
    public static final int MAP_SEALED = 920010500;
    public static final int MAP_LOUNGE = 920010600;
    public static final int MAP_LOUNGE_R1 = 920010601;
    public static final int MAP_LOUNGE_R2 = 920010602;
    public static final int MAP_LOUNGE_R3 = 920010603;
    public static final int MAP_WAYUP = 920010700;
    public static final int MAP_GARDEN = 920010800;
    public static final int MAP_JAIL = 920010900;
    public static final int MAP_JAIL1 = 920010910;
    public static final int MAP_JAIL2 = 920010920;
    public static final int MAP_JAIL3 = 920010930;
    public static final int MAP_JAIL1_HIDDEN = 920010912;
    public static final int MAP_JAIL2_HIDDEN = 920010922;
    public static final int MAP_JAIL3_HIDDEN = 920010932;
    public static final int MAP_DARK = 920011000;
    public static final int MAP_REWARD = 920011100;
    public static final int MAP_EXIT = 920011200;
    public static final int MAP_CLEAR = 920011300;

    public static final int MIN_MAP_ID = 920010000;
    public static final int MAX_MAP_ID = 920011300;

    public static final List<Integer> INSIDE_MAPS = List.of(
            MAP_CLOUDS, MAP_TOWER, MAP_WALK, MAP_STORAGE, MAP_MUSIC, MAP_SEALED,
            MAP_LOUNGE, MAP_LOUNGE_R1, MAP_LOUNGE_R2, MAP_LOUNGE_R3, OrbisStage6Plan.MAP_LOUNGE_HIDDEN,
            MAP_WAYUP, MAP_GARDEN, MAP_JAIL, MAP_JAIL1, MAP_JAIL2, MAP_JAIL3,
            MAP_JAIL1_HIDDEN, MAP_JAIL2_HIDDEN, MAP_JAIL3_HIDDEN,
            MAP_DARK, MAP_REWARD, MAP_EXIT, MAP_CLEAR);

    public static final List<Integer> LOUNGE_ZONE_MAPS = List.of(
            MAP_LOUNGE, MAP_LOUNGE_R1, MAP_LOUNGE_R2, MAP_LOUNGE_R3, OrbisStage6Plan.MAP_LOUNGE_HIDDEN);

    public static final List<Integer> JAIL_ZONE_MAPS = List.of(
            MAP_JAIL, MAP_JAIL1, MAP_JAIL2, MAP_JAIL3,
            MAP_JAIL1_HIDDEN, MAP_JAIL2_HIDDEN, MAP_JAIL3_HIDDEN);

    public static boolean isCommandDisabledMap(int mapId) {
        return mapId == MAP_TOWER || JAIL_ZONE_MAPS.contains(mapId) || mapId == MAP_DARK;
    }


    public static final int JAIL1_LEVER_COUNT = 7;
    public static final int JAIL2_LEVER_COUNT = 6;
    public static final int JAIL3_LEVER_COUNT = 6;
    public static final int REACTOR_LEVER = 2008007;
    public static final List<Point> JAIL1_LEVERS = List.of(
            new Point(-280, 471), new Point(195, 466), new Point(-70, 505), new Point(-136, 99),
            new Point(32, -53), new Point(-116, -50), new Point(-291, 99));
    public static final List<Point> JAIL2_LEVERS = List.of(
            new Point(-137, 207), new Point(42, 206), new Point(-81, -26), new Point(-2, -27),
            new Point(-120, -390), new Point(30, -390));
    public static final List<Point> JAIL3_LEVERS = List.of(
            new Point(-120, 339), new Point(27, 331), new Point(-71, -301), new Point(-18, -301),
            new Point(-282, -477), new Point(184, -474));
    public static final Point JAIL1_TOP_GATE = new Point(-43, -439);
    public static final Point JAIL2_TOP_GATE = new Point(-44, -526);
    public static final Point JAIL3_TOP_GATE = new Point(-42, -720);
    public static final int JAIL_MOB = 9300044;

    public static final int REACTOR_JAIL_FEATHER_BOX = 2002017;
    public static final Point JAIL_FEATHER_BOX_ANCHOR = new Point(158, -662);
    public static final int JAIL_FEATHER_BOX_TERMINAL_STATE = 4;
    public static final int REACTOR_JAIL_TREASURE_BOX = 2002018;
    public static final Point JAIL_TREASURE_BOX_ANCHOR = new Point(-270, -908);
    public static final int JAIL_TREASURE_BOX_TERMINAL_STATE = 5;
    public static final int JAIL_BOX_MAX_HITS = 8;

    public static final int CORRIDOR_JUMP_BOOST_STAT = 160;
    public static final int REWARD_JUMP_BOOST_STAT = 180;

    public static final List<Integer> DARK_MOBS = List.of(9300051, 9300052, 9300053);
    public static final int DARK_MOB_COUNT = 19;
    public static final Point DARK_EXIT_PORTAL = new Point(-39, 3183);

    public static final int REACTOR_REWARD_BOX = 2002014;
    public static final int REWARD_BOX_COUNT = 16;
    public static final int REWARD_BOX_TERMINAL_STATE = 4;
    public static final Point REWARD_MINERVA_SPAWN = new Point(46, 840);
    public static final String PROP_STG_BONUS = "statusStgBonus";
    public static final boolean REWARD_BOT_PICKS_UP = false;

    public static final int DIARY_BOOK = 4161014;
    public static final int NPC_LIBRARY = 2040052;
    public static final int QUEST_DIARY = 3099;

    public static final long JAIL_SOLVE_BUDGET_MS = 180_000L;
    public static final int JAIL_LEVER_TRY_MAX = 3;
    public static final long JAIL_LEVER_LEG_BUDGET_MS = 20_000L;
    public static final long JAIL_PORTAL_HOLD_MS = 1_500L;
    public static final long DARK_SWEEP_MAX_MS = 60_000L;
    public static final long DARK_SWEEP_QUIET_MS = 1_500L;
    public static final long REWARD_HIT_BUDGET_MS = 120_000L;
    public static final long REWARD_BOX_LEG_BUDGET_MS = 20_000L;
    public static final long REWARD_BOX_HOLD_MS = 1_500L;

    public static Comparator<Point> rewardBoxOrder() {
        return (a, b) -> {
            if (a == null || b == null) {
                return 0;
            }
            return a.y != b.y ? Integer.compare(b.y, a.y) : Integer.compare(a.x, b.x);
        };
    }

    public static List<Point> rewardBoxColumnOrder(List<Point> boxes) {
        List<Point> flat = new ArrayList<>();
        for (List<Point> column : rewardBoxColumnGroups(boxes)) {
            flat.addAll(column);
        }
        return flat;
    }

    public static List<List<Point>> rewardBoxColumnGroups(List<Point> boxes) {
        List<List<Point>> columns = new ArrayList<>();
        if (boxes == null || boxes.isEmpty()) {
            return columns;
        }
        List<Point> right = new ArrayList<>();
        List<Point> left = new ArrayList<>();
        List<Point> middle = new ArrayList<>();
        for (Point p : boxes) {
            if (p == null) {
                continue;
            }
            if (p.x >= REWARD_COLUMN_RIGHT_MIN_X) {
                right.add(p);
            } else if (p.x <= REWARD_COLUMN_LEFT_MAX_X) {
                left.add(p);
            } else {
                middle.add(p);
            }
        }
        columns.add(right);
        columns.add(left);
        columns.add(middle);
        Comparator<Point> byY = rewardBoxOrder();
        for (List<Point> column : columns) {
            column.sort(byY);
        }
        columns.removeIf(List::isEmpty);
        columns.sort(Comparator.comparingInt((List<Point> c) -> c.get(0).y).reversed());
        return columns;
    }

    public static List<int[]> rewardWorkerRanges(List<Integer> columnSizes, int workerCount) {
        List<int[]> ranges = new ArrayList<>();
        if (columnSizes == null || columnSizes.isEmpty() || workerCount <= 0) {
            return ranges;
        }
        int total = 0;
        for (int size : columnSizes) {
            total += Math.max(0, size);
        }
        if (total == 0) {
            return ranges;
        }
        if (workerCount <= columnSizes.size()) {
            for (int i = 0; i < workerCount; i++) {
                ranges.add(new int[]{(int) ((long) i * total / workerCount),
                        (int) ((long) (i + 1) * total / workerCount)});
            }
            return ranges;
        }
        int cols = columnSizes.size();
        int[] perCol = new int[cols];
        java.util.Arrays.fill(perCol, 1);
        for (int remaining = workerCount - cols; remaining > 0; remaining--) {
            int best = 0;
            double bestRatio = -1.0;
            for (int c = 0; c < cols; c++) {
                double ratio = (double) Math.max(0, columnSizes.get(c)) / perCol[c];
                if (ratio > bestRatio) {
                    bestRatio = ratio;
                    best = c;
                }
            }
            perCol[best]++;
        }
        int cursor = 0;
        for (int c = 0; c < cols; c++) {
            int size = Math.max(0, columnSizes.get(c));
            for (int k = 0; k < perCol[c]; k++) {
                int from = cursor + (int) ((long) k * size / perCol[c]);
                int to = cursor + (int) ((long) (k + 1) * size / perCol[c]);
                if (to > from) {
                    ranges.add(new int[]{from, to});
                }
            }
            cursor += size;
        }
        return ranges;
    }

    public static final int REWARD_COLUMN_RIGHT_MIN_X = 212;
    public static final int REWARD_COLUMN_LEFT_MAX_X = -122;

    public static int jailComboTargetState(int seq, int index) {
        return (seq >> index) & 1;
    }

    public static int jailLeverCount(int prisonMapId) {
        return prisonMapId == MAP_JAIL1 ? JAIL1_LEVER_COUNT : JAIL2_LEVER_COUNT;
    }

    public static List<Point> jailLeversOf(int prisonMapId) {
        if (prisonMapId == MAP_JAIL1) {
            return JAIL1_LEVERS;
        }
        if (prisonMapId == MAP_JAIL2) {
            return JAIL2_LEVERS;
        }
        return JAIL3_LEVERS;
    }

    public static Point jailTopGateOf(int prisonMapId) {
        if (prisonMapId == MAP_JAIL1) {
            return JAIL1_TOP_GATE;
        }
        if (prisonMapId == MAP_JAIL2) {
            return JAIL2_TOP_GATE;
        }
        return JAIL3_TOP_GATE;
    }

    public static int jailHiddenRoomFor(int prisonMapId) {
        if (prisonMapId == MAP_JAIL1) {
            return MAP_JAIL1_HIDDEN;
        }
        if (prisonMapId == MAP_JAIL2) {
            return MAP_JAIL2_HIDDEN;
        }
        return MAP_JAIL3_HIDDEN;
    }

    public static boolean isJailPrison(int mapId) {
        return mapId == MAP_JAIL1 || mapId == MAP_JAIL2 || mapId == MAP_JAIL3;
    }

    public static boolean isJailHiddenRoom(int mapId) {
        return mapId == MAP_JAIL1_HIDDEN || mapId == MAP_JAIL2_HIDDEN || mapId == MAP_JAIL3_HIDDEN;
    }


    public static final int FRAG_1 = 4001044;
    public static final int FRAG_2 = 4001045;
    public static final int FRAG_3 = 4001046;
    public static final int FRAG_5 = 4001048;
    public static final List<Integer> FRAGMENTS = List.of(
            FRAG_1, FRAG_2, FRAG_3, OrbisStage5Plan.FRAG_4, FRAG_5, OrbisStage7Plan.FRAG_6);

    public static final int SMALL_FRAG_WALK = 4001050;
    public static final int SMALL_FRAG_LOUNGE = 4001052;
    public static final int LIFE_GRASS = 4001055;
    public static final int LP_FIRST = 4001056;
    public static final int LP_LAST = 4001062;
    public static final List<Integer> LP_ITEMS = List.of(
            4001056, 4001057, 4001058, 4001059, 4001060, 4001061, 4001062);
    public static final int CLOUD_PIECE = 4001063;
    public static final List<Integer> DIARY_PAGES = List.of(
            4001064, 4001065, 4001066, 4001067, 4001068,
            4001069, 4001070, 4001071, 4001072, 4001073);
    public static final List<Integer> DIARY_PAGES_RED = List.of(4001064, 4001065, 4001066);
    public static final List<Integer> DIARY_PAGES_YELLOW = List.of(4001067, 4001068, 4001069);
    public static final List<Integer> DIARY_PAGES_BLUE = List.of(4001070, 4001071, 4001072, 4001073);
    public static final int CHAIN_ITEM = 4001074;
    public static final int FEATHER = 4001158;
    public static final int WRISTBAND = 1082232;

    public static final List<Integer> EXCLUSIVE_ITEMS = List.of(
            FRAG_1, FRAG_2, FRAG_3, OrbisStage5Plan.FRAG_4, FRAG_5, OrbisStage7Plan.FRAG_6,
            4001050, 4001051, SMALL_FRAG_LOUNGE, OrbisStage8Plan.SEED_FLOWER, OrbisStage8Plan.SEED_LIFE, LIFE_GRASS,
            4001056, 4001057, 4001058, 4001059, 4001060, 4001061, 4001062, CLOUD_PIECE);

    public static final List<Integer> QUEST_ITEMS = List.of(
            CLOUD_PIECE, SMALL_FRAG_WALK, SMALL_FRAG_LOUNGE, CHAIN_ITEM,
            OrbisStage8Plan.SEED_FLOWER, OrbisStage8Plan.SEED_LIFE, LIFE_GRASS,
            4001056, 4001057, 4001058, 4001059, 4001060, 4001061, 4001062,
            FRAG_1, FRAG_2, FRAG_3, OrbisStage5Plan.FRAG_4, FRAG_5, OrbisStage7Plan.FRAG_6);



    public static final int REACTOR_EAK = 2006000;

    public static final int REACTOR_MINERVA = 2006001;

    public static final int REACTOR_MUSIC = 2008006;


    public static final List<Integer> LP_BOX_REACTOR_IDS = List.of(
            2002004, 2002005, 2002006, 2002007, 2002008, 2002009, 2002010);
    public static final long ESCORT_FOLLOW_POLL_MS = 400L;
    public static final long ESCORT_FOLLOW_ROUND_BUDGET_MS = 30_000L;
    public static final long ESCORT_FOLLOW_TOTAL_BUDGET_MS = 180_000L;
    public static final long ESCORT_FOLLOW_LOG_INTERVAL_MS = 5_000L;
    public static final long ACT_STAND_STILL_MS = 1_000L;
    public static int lpBoxForWeekday(int weekday) {
        return LP_BOX_REACTOR_IDS.get(Math.floorMod(weekday, LP_ITEMS.size()));
    }
    public static final int LP_BOX_TERMINAL_STATE = 4;
    public static final int LP_BOX_MAX_HITS = 8;
    public static final int REACTOR_STONE3 = 2002011;
    public static final int STONE4_TERMINAL_STATE = 5;
    public static final int STONE4_MIN_HITS = 4;
    public static final int STONE4_MAX_HITS = 8;

    public static final String MUSIC_STONE3_NAME = "stone3";
    public static final String SEALED_STONE4_NAME = "stone4";
    public static final int REACTOR_STONE6 = 2002013;
    public static final Point WAYUP_STONE6_STAND = new Point(-43, -1700);


    public static final int WAYUP_LEVER_PLATFORM_Y = -4934;




    public static final List<Integer> WAYUP_PORTAL_ROW_YS = List.of(
            -2092,
            -2212,
            -2328,
            -2444,
            -2874,
            -2994,
            -3113,
            -3230,
            -3641,
            -3762,
            -3881,
            -4005,
            -4423,
            -4547,
            -4667,
            -4794);
    public static final List<Integer> WAYUP_COL_X = List.of(-180, -85, 5, 100);

    public static final String WAYUP_CLIMB_PORTAL_PREFIX = "rp";
    public static final int WAYUP_CLIMB_COLUMNS = 4;
    public static final int WAYUP_COMBO_ROWS = 4;

    public static final Point WAYUP_ENTRY_LANDING = new Point(-50, -1865);

    public static final List<Point> WAYUP_GROUP_LANDINGS = List.of(
            new Point(-187, -2581),
            new Point(98, -3351),
            new Point(-190, -4136),
            new Point(-45, -5061));

    public static final Point WAYUP_FAIL_LANDING = new Point(-50, -1865);

    public static final int WAYUP_CLIMB_ROW_TOL_Y = 55;

    public static String wayupClimbPortalName(int row0, int col) {
        return WAYUP_CLIMB_PORTAL_PREFIX + String.format("%02d", row0 + 1) + col;
    }

    public static int wayupClimbRowOf(String portalName) {
        if (portalName == null || !portalName.startsWith(WAYUP_CLIMB_PORTAL_PREFIX)
                || portalName.length() != 5) {
            return -1;
        }
        try {
            int row = Integer.parseInt(portalName.substring(2, 4));
            int col = Integer.parseInt(portalName.substring(4, 5));
            if (row < 1 || row > WAYUP_CLIMBING_ROWS || col < 1 || col > WAYUP_CLIMB_COLUMNS) {
                return -1;
            }
            return row;
        } catch (NumberFormatException nfe) {
            return -1;
        }
    }

    public static int wayupClimbColOf(String portalName) {
        if (portalName == null || !portalName.startsWith(WAYUP_CLIMB_PORTAL_PREFIX)
                || portalName.length() != 5) {
            return -1;
        }
        int col = portalName.charAt(4) - '0';
        return col >= 1 && col <= WAYUP_CLIMB_COLUMNS ? col : -1;
    }

    public static boolean wayupRowEndsCombo(int row0) {
        return (row0 + 1) % WAYUP_COMBO_ROWS == 0;
    }

    public static int wayupExpectedYAfterRow(int row0) {
        if (row0 < 0 || row0 >= WAYUP_PORTAL_ROW_YS.size()) {
            return Integer.MIN_VALUE;
        }
        if (wayupRowEndsCombo(row0)) {
            int group = (row0 + 1) / WAYUP_COMBO_ROWS;
            return WAYUP_GROUP_LANDINGS.get(group - 1).y;
        }
        return WAYUP_PORTAL_ROW_YS.get(row0 + 1);
    }


    public static final int STORAGE_POT_COUNT = 14;
    public static final int STORAGE_SPAWN_HASH_MULTIPLIER = 11;
    public static final int STORAGE_LIMIT_MIN = 4;
    public static final int STORAGE_LIMIT_MAX = 13;

    public static final int MOB_GARDEN_FLOWER = 9300048;
    public static final int MOB_DARK_FLOWER = 9300049;
    public static final int GARDEN_SUMMON_LIMIT = 7;


    public static final int WAYUP_CLIMBING_ROWS = 16;
    public static final int WAYUP_CLIMB_COMBO_COUNT = WAYUP_CLIMBING_ROWS / 4;


    public static final int NPC_WONKY = 2013000;
    public static final int NPC_MINERVA = 2013002;


    public static final String PROP_STG1 = "statusStg1";
    public static final String PROP_STG2 = "statusStg2";
    public static final String PROP_STG5 = "statusStg5";
    public static final String PROP_STG7 = "statusStg7";
    public static final String PROP_STG7_C = "statusStg7_c";
    public static final String PROP_STG8 = "statusStg8";


    public static final String PROP_BONUS = "statusStgBonus";
    public static final String PROP_CLIMBING_COMBO = "stage6_comb";
    public static final int SEALED_NPC_ID = 2013001;
    public static final long SEALED_NPC_THROTTLE_MS = 5_000L;


    public static final Point SEALED_CHUTE_PORTAL = new Point(-38, -708);
    public static final Point SEALED_CHUTE_LANDING = new Point(123, -1040);


    public static final int SEALED_CHUTE_PRECISE_X = 10;
    public static final int SEALED_CHUTE_PRECISE_Y = 10;











    public static final Point CLOUDS_TOWER_PORTAL = new Point(497, -1280);

    public static final Map<String, Point> CLOUD_APPROACH_WAYPOINT = Map.of(
            "cloud10", new Point(1449, -623),
            "cloud17", new Point(-58, -384),
            "cloud19", new Point(-638, -885),
            "cloud6", new Point(83, -857));

    public static final Point WALK_OUT_PORTAL = new Point(284, -129);
    public static final Point STORAGE_OUT_PORTAL = new Point(-243, -240);
    public static final Point MUSIC_OUT_PORTAL = new Point(-112, -327);
    public static final Point SEALED_OUT_PORTAL = new Point(181, -31);
    public static final Point LOUNGE_OUT_PORTAL = new Point(-45, -731);
    public static final Point WAYUP_OUT_PORTAL = new Point(-43, -410);


    static final int MAX_WORKERS = 5;





    public static final int LOUNGE_SMALL_NEEDED = 40;
    public static final int LOUNGE_HIDDEN_BOX_STAND_DROP_MAX = 80;





    public static final long TOTAL_TIMEOUT_MS = 48L * 60_000L;

    public static final int WAYUP_STONE6_BAND_Y = 260;
    public static final int WAYUP_STONE6_ZONE_TOP_Y = -1710 - WAYUP_STONE6_BAND_Y;
    public static final int WAYUP_STONE6_ZONE_BOTTOM_Y = -1710 + WAYUP_STONE6_BAND_Y;


    public static int todayLpDay() {
        return java.util.Calendar.getInstance().get(java.util.Calendar.DAY_OF_WEEK) - 1;
    }

    public static final int ARRIVE_X = 30;
    public static final int ARRIVE_Y = 40;

    public static final int ARRIVE_DOOR_X = 50;
    public static final int ARRIVE_DOOR_Y = 56;

    public static final int DOOR_CORRIDOR_Y = 96;

    public static final int PICKUP_REACH_X = 20;
    public static final int PICKUP_REACH_Y = 40;


    public static final int PLATFORM_LEASH_TOL_Y = 80;

    public record PlatformLeash(int regionId, int minX, int maxX, int floorY, int tolY) {
        public PlatformLeash(int regionId, int minX, int maxX, int floorY) {
            this(regionId, minX, maxX, floorY, PLATFORM_LEASH_TOL_Y);
        }

        public PlatformLeash {
            if (tolY <= 0) {
                tolY = PLATFORM_LEASH_TOL_Y;
            }
        }

        public boolean covers(Point p) {
            return p != null && p.x >= minX && p.x <= maxX
                    && Math.abs(p.y - floorY) <= tolY;
        }
    }


    public static final int PORTAL_TRIGGER_RADIUS_X = 16;

    public static final int PICKUP_DOOR_SAFE_OFFSET_PX = 4;

    public static final int PORTAL_TRIGGER_RADIUS_Y = 60;

    public static Point portalTriggerOn(List<Point> doors, Point p) {
        if (p == null || doors == null) {
            return null;
        }
        for (Point door : doors) {
            if (door == null) {
                continue;
            }
            if (Math.abs(p.x - door.x) <= PORTAL_TRIGGER_RADIUS_X
                    && Math.abs(p.y - door.y) <= PORTAL_TRIGGER_RADIUS_Y) {
                return door;
            }
        }
        return null;
    }

    public static Point avoidPortalTriggerOn(List<Point> doors, Point p, Point botPos) {
        Point door = portalTriggerOn(doors, p);
        if (door == null) {
            return null;
        }
        int offset = PORTAL_TRIGGER_RADIUS_X + PICKUP_DOOR_SAFE_OFFSET_PX;
        boolean preferRight = p.x != door.x
                ? p.x > door.x
                : botPos != null && botPos.x >= door.x;
        for (boolean right : new boolean[] {preferRight, !preferRight}) {
            Point candidate = new Point(right ? door.x + offset : door.x - offset, p.y);
            if (portalTriggerOn(doors, candidate) == null
                    && Math.abs(candidate.x - p.x) <= PICKUP_REACH_X) {
                return candidate;
            }
        }
        return null;
    }

    public static final int FIGHT_REACH_X = 70;
    public static final int FIGHT_REACH_Y = 50;

    public static final long START_STAGGER_MS = 800L;

    public static final long AUTO_START_DELAY_MS = 3_000L;
    /**
     * 自动启动等待机器人的上限。跨关时机器人要先 follow 队长、再由 GCTravel 逐张图走传送门过来
     * （920010000 → 920010100 → 920010200 这种两跳很常见），15 秒经常不够，放到 30 秒。
     */
    public static final long AUTO_START_WORKER_WAIT_MS = 30_000L;

    public static final int STAGE_RETRY_MAX = 3;

    public static final long REMINDER_COOLDOWN_MS = 20_000L;

    public static final long HANDOFF_RETRY_COOLDOWN_MS = 5_000L;

    public static final int FRAGMENT_HANDOFF_STUCK_FAILS = 3;

    public static final int DROP_RETRY_MAX = 3;
    public static final long DROP_ACT_POLL_BUDGET_MS = 9_000L;
    public static final long DROP_ACT_POLL_MS = 250L;
    public static final long DROP_STABLE_BUDGET_MS = 5_000L;
    public static final long DROP_STABLE_HOLD_MS = 500L;
    public static final long DROP_ARRIVE_BUDGET_MS = 6_000L;
    public static final int DROP_STAND_SLACK_PX = 12;

    public static final long DELIVERY_DROP_GRACE_MS = 7_000L;

    public static final java.util.Set<Integer> DELIVERY_GRACE_PROTECTED_ITEMS =
            java.util.Set.of(4001054, 4001055);
    public static final long HANDOFF_BUDGET_MS = 30_000L;


    public static final long ACT_STABLE_BUDGET_MS = 5_000L;
    public static final long ACT_STABLE_HOLD_MS = 500L;

    public static final long CLOUD_LOOT_POLL_MS = 120L;
    public static final int CLOUD_EAK_DELIVERY_SAFE_RADIUS_PX = 200;
    public static final long PICKUP_ARRIVE_BUDGET_MS = 5_000L;
    public static final long REACTOR_HIT_BUDGET_MS = 6_000L;


    public static int smallFragQuotaFor(int totalWorkers, int needed) {
        if (totalWorkers <= 0) {
            return needed;
        }
        return (int) Math.ceil((double) needed / totalWorkers);
    }

    public static int storageSpawnPotIdForCount(int count) {
        if (count < 1) {
            return -1;
        }
        return OrbisStage3Plan.STORAGE_POT_FIRST + (STORAGE_SPAWN_HASH_MULTIPLIER * count) % STORAGE_POT_COUNT;
    }





    public static boolean isQuestItem(int itemId) {
        return QUEST_ITEMS.contains(itemId);
    }

    public static boolean isInside(int mapId) {
        return INSIDE_MAPS.contains(mapId);
    }

    private OrbisPqPlan() {
    }
}
