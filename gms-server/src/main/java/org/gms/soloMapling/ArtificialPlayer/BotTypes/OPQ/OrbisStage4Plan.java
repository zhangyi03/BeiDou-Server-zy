package org.gms.soloMapling.ArtificialPlayer.BotTypes.OPQ;

import java.awt.Point;
import java.awt.Rectangle;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

public final class OrbisStage4Plan {

    private OrbisStage4Plan() {
    }

    public static final int MUSIC_SQUAD_SIZE = 5;

    public static final String PROP_STG3 = "statusStg3";

    public static int lpForWeekday(int weekday) {
        int idx = Math.floorMod(weekday, OrbisPqPlan.LP_ITEMS.size());
        return OrbisPqPlan.LP_FIRST + idx;
    }
}
