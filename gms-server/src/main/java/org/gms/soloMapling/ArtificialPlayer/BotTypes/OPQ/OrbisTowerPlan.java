package org.gms.soloMapling.ArtificialPlayer.BotTypes.OPQ;

import java.awt.Point;
import java.awt.Rectangle;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

public final class OrbisTowerPlan {

    private OrbisTowerPlan() {
    }

    public static final Map<Integer, Integer> SCAR_ITEM_BY_REACTOR_ID = Map.of(
            2008000, OrbisPqPlan.FRAG_3,
            2008001, OrbisStage7Plan.FRAG_6,
            2008002, OrbisStage5Plan.FRAG_4,
            2008003, OrbisPqPlan.FRAG_1,
            2008004, OrbisPqPlan.FRAG_5,
            2008005, OrbisPqPlan.FRAG_2);

    public static final List<Integer> SCAR_REACTOR_IDS = List.of(
            2008000, 2008001, 2008002, 2008003, 2008004, 2008005);

    public static final List<String> SCAR_REACTOR_NAMES = List.of(
            "scar1", "scar2", "scar3", "scar4", "scar5", "scar6");

    public static int itemForScar(int reactorId) {
        return SCAR_ITEM_BY_REACTOR_ID.getOrDefault(reactorId, 0);
    }
}
