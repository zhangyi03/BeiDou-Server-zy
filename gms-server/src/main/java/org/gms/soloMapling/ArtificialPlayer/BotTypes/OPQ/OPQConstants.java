package org.gms.soloMapling.ArtificialPlayer.BotTypes.OPQ;

import java.awt.*;
import java.util.List;

public final class OPQConstants {

    private OPQConstants() {}

    public static final int OPQ_LOBBY      = 200080101;
    public static final int OPQ_STAGE_1    = 920010000;
    public static final int OPQ_TOWER      = 920010100;
    public static final int OPQ_STAGE_2    = 920010400;
    public static final int OPQ_EXIT_LOBBY = 920011200;

    public static final List<Integer> OPQ_INSIDE_MAPS = List.of(
            OPQ_STAGE_1, OPQ_TOWER, OPQ_STAGE_2, OPQ_EXIT_LOBBY
    );

    public static final int CHAMBERLAIN_EAK = 2013001;

    public static final int CLOUD_PIECE    = 4001063;

    public static final int RECORD_LP_FIRST = 4001056;
    public static final int RECORD_LP_LAST  = 4001062;
    public static final List<Integer> STAGE_2_ITEMS = List.of(
            4001056, 4001057, 4001058, 4001059, 4001060, 4001061, 4001062
    );

    public static final List<Integer> STAGE_1_ITEMS = List.of(CLOUD_PIECE);

    public static final int STAGE_1_ALTAR_REACTOR_ID = 2006000;
    public static final int STAGE_1_CLOUD_REACTOR_ID = 2002001;

    public static final int STAGE_2_BOX_REACTOR_FIRST = 2002004;
    public static final int STAGE_2_BOX_REACTOR_LAST  = 2002010;
    public static final int STAGE_2_MUSIC_BOX_REACTOR_ID = 2008006;

    public static final String[] STAGE_2_BOX_ORDINALS = {
            "1st", "2nd", "3rd", "4th", "5th", "6th", "7th"
    };

    public static final Point STAGE_1_ENTRY_TP = new Point(266, 143);
    public static final Point STAGE_1_COMPLETE_TP = new Point(165, -1270);
    public static final int STAGE_1_TOP_PLATFORM_X        =   165;
    public static final int STAGE_1_TOP_PLATFORM_Y        = -1270;
    public static final int STAGE_1_TOP_PLATFORM_TOL_X_PX =   300;
    public static final int STAGE_1_TOP_PLATFORM_TOL_Y_PX =   150;

    public static final double STAGE_1_LOOT_SCAN_RANGE_PX    = 8000;
    public static final int    STAGE_1_LOOT_FALLBACK_STEPS   =  20;
    public static final int    STAGE_1_LOOT_FALLBACK_STEP_PX = 2500;



    public static final List<String> STAGE_2_BOX_PLATFORMS = List.of(
            "m3", "m4", "m5", "m6", "m7", "m8", "m9"
    );

    public static final String STAGE_2_DROP_PLATFORM = "m1";

    public static final long STAGE_WAIT_TIMEOUT_MS        = 120_000;
    public static final long RECRUIT_MESSAGE_INTERVAL_MS  =  12_000;
    public static final long NAVIGATE_SETTLE_MS           =   1_500;
    public static final long ASSIGNMENT_POLL_MS           =     500;
    public static final int  MAX_REACTOR_HITS             =       4;
    public static final long SWING_INTERVAL_MS            =     700;
    public static final int  REACTOR_HIT_RANGE_PX         =      200;
}
