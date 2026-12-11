package org.gms.soloMapling.ArtificialPlayer.BotTypes.OPQ;

import java.awt.Point;
import java.awt.Rectangle;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

public final class OrbisStage3Plan {

    private OrbisStage3Plan() {
    }

    public static final double STORAGE_SPEED_MULTIPLIER = 2.0;

    public static final int STORAGE_POT_FIRST = 2001002;

    public static final int STORAGE_POT_LAST = 2001015;

    public static final int MOB_STORAGE = 9300040;

    public static final String PROP_STG2_C = "statusStg2_c";

    public static int storageNextSpawnPotId(int currentCount) {
        return OrbisPqPlan.storageSpawnPotIdForCount(Math.max(0, currentCount) + 1);
    }
}
