package org.gms.soloMapling.ArtificialPlayer.BotTypes.OPQ;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public final class OrbisPqRoute {

    public record Link(int stage, int mapId, String clearProp, List<Integer> zoneMaps) {
        public Link {
            zoneMaps = List.copyOf(zoneMaps);
        }
    }

    private static final List<Link> CHAIN = List.of(
            new Link(0, OrbisPqPlan.MAP_CLOUDS, OrbisStage1Plan.PROP_STG0,
                    List.of(OrbisPqPlan.MAP_CLOUDS)),
            new Link(1, OrbisPqPlan.MAP_WALK, OrbisPqPlan.PROP_STG1,
                    List.of(OrbisPqPlan.MAP_WALK)),
            new Link(2, OrbisPqPlan.MAP_STORAGE, OrbisPqPlan.PROP_STG2,
                    List.of(OrbisPqPlan.MAP_STORAGE)),
            new Link(3, OrbisPqPlan.MAP_MUSIC, OrbisStage4Plan.PROP_STG3,
                    List.of(OrbisPqPlan.MAP_MUSIC)),
            new Link(4, OrbisPqPlan.MAP_SEALED, OrbisStage5Plan.PROP_STG4,
                    List.of(OrbisPqPlan.MAP_SEALED)),
            new Link(5, OrbisPqPlan.MAP_LOUNGE, OrbisPqPlan.PROP_STG5,
                    List.of(OrbisPqPlan.MAP_LOUNGE, OrbisPqPlan.MAP_LOUNGE_R1,
                            OrbisPqPlan.MAP_LOUNGE_R2, OrbisPqPlan.MAP_LOUNGE_R3,
                            OrbisStage6Plan.MAP_LOUNGE_HIDDEN)),
            new Link(6, OrbisPqPlan.MAP_WAYUP, OrbisStage7Plan.PROP_STG6,
                    List.of(OrbisPqPlan.MAP_WAYUP)),
            new Link(7, OrbisPqPlan.MAP_GARDEN, OrbisPqPlan.PROP_STG7,
                    List.of(OrbisPqPlan.MAP_GARDEN)),
            new Link(8, OrbisPqPlan.MAP_TOWER, OrbisPqPlan.PROP_STG8,
                    List.of(OrbisPqPlan.MAP_TOWER)));

    private static final Map<Integer, String> CLEAR_PROP_BY_MAP;

    static {
        Map<Integer, String> byMap = new LinkedHashMap<>();
        for (Link link : CHAIN) {
            for (int mapId : link.zoneMaps()) {
                byMap.put(mapId, link.clearProp());
            }
        }
        CLEAR_PROP_BY_MAP = Map.copyOf(byMap);
    }

    public static String stageClearPropertyForMap(int mapId) {
        return CLEAR_PROP_BY_MAP.get(mapId);
    }

    public static boolean isStageCleared(int propertyValue) {
        return propertyValue >= 1;
    }

    public static boolean isStageCleared(String clearProp, int propertyValue) {
        if (OrbisPqPlan.PROP_STG2.equals(clearProp)) {
            return propertyValue == 1;
        }
        return propertyValue >= 1;
    }

    static List<Link> chain() {
        return CHAIN;
    }

    private OrbisPqRoute() {
    }
}
