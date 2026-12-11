package org.gms.soloMapling.ArtificialPlayer.BotTypes.LudiPQ;

import java.util.Map;

public final class LudiDeadFloorTable {

    private static final int DEAD_FLOOR_TOLERANCE_Y = 5;

    private static final Map<Integer, Integer> DEAD_FLOOR_Y = Map.ofEntries(
            Map.entry(922010100, 542),
            Map.entry(922010200, 542),
            Map.entry(922010201, 242),
            Map.entry(922010300, 242),
            Map.entry(922010400, 362),
            Map.entry(922010401, 285),
            Map.entry(922010402, 285),
            Map.entry(922010403, 285),
            Map.entry(922010404, 285),
            Map.entry(922010405, 285),
            Map.entry(922010500, 662),
            Map.entry(922010501, 182),
            Map.entry(922010502, 182),
            Map.entry(922010503, 182),
            Map.entry(922010504, 182),
            Map.entry(922010505, 182),
            Map.entry(922010506, 182),
            Map.entry(922010600, 182),
            Map.entry(922010700, 182),
            Map.entry(922010800, 842),
            Map.entry(922010900, 572),
            Map.entry(922011000, 1862),
            Map.entry(922011100, 182)
    );

    private LudiDeadFloorTable() {
    }

    public static boolean atDeadFloor(int mapId, int y) {
        Integer threshold = DEAD_FLOOR_Y.get(mapId);
        return threshold != null && y >= threshold - DEAD_FLOOR_TOLERANCE_Y;
    }

    public static Integer deadFloorY(int mapId) {
        return DEAD_FLOOR_Y.get(mapId);
    }

    public static int size() {
        return DEAD_FLOOR_Y.size();
    }
}
