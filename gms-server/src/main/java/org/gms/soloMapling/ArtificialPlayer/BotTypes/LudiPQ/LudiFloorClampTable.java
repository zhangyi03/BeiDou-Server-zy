package org.gms.soloMapling.ArtificialPlayer.BotTypes.LudiPQ;

import java.util.Map;
import java.util.List;

public final class LudiFloorClampTable {

    public record FloorBounds(Integer floorY, int minX, int maxX) {
    }

    public record FloorSpan(int y, int xMin, int xMax) {
    }

    private static final Map<Integer, List<FloorSpan>> FLOOR_SPANS = Map.of(
            920010300, List.of(
                    new FloorSpan(-241, -310, 220),
                    new FloorSpan(-504, -310, -105),
                    new FloorSpan(-717, 13, 220),
                    new FloorSpan(-915, -310, -96),
                    new FloorSpan(-1120, -200, -140),
                    new FloorSpan(-1122, 127, 220),
                    new FloorSpan(-1310, -310, -99),
                    new FloorSpan(-1526, 11, 220),
                    new FloorSpan(-1736, -310, -214),
                    new FloorSpan(-1738, 51, 111),
                    new FloorSpan(-1912, 15, 220),
                    new FloorSpan(-2114, -310, -103),
                    new FloorSpan(-2312, -194, -134),
                    new FloorSpan(-2321, 126, 220),
                    new FloorSpan(-2510, -310, -107),
                    new FloorSpan(-2716, 19, 220),
                    new FloorSpan(-2910, -310, -213),
                    new FloorSpan(-2911, 39, 99),
                    new FloorSpan(-3116, 19, 220),
                    new FloorSpan(-3357, -310, -95),
                    new FloorSpan(-3523, -91, 5)));

    private static final int FLOOR_SPAN_MAX_GAP_PX = 200;
    private static final int FLOOR_SPAN_MAX_EDGE_GAP_PX = 60;
    public static final int FLOOR_SPAN_CLAMP_MAX_MOVE_PX = 80;

    public static FloorSpan nearestStorageSpan(int mapId, int y, int x) {
        List<FloorSpan> spans = FLOOR_SPANS.get(mapId);
        if (spans == null) {
            return null;
        }
        FloorSpan best = null;
        int bestGap = Integer.MAX_VALUE;
        for (FloorSpan span : spans) {
            int gap = Math.abs(span.y() - y);
            if (gap > FLOOR_SPAN_MAX_GAP_PX || gap >= bestGap) {
                continue;
            }
            if (x < span.xMin() - FLOOR_SPAN_MAX_EDGE_GAP_PX
                    || x > span.xMax() + FLOOR_SPAN_MAX_EDGE_GAP_PX) {
                continue;
            }
            bestGap = gap;
            best = span;
        }
        return best;
    }

    private static final Map<Integer, FloorBounds> FLOOR_BOUNDS = Map.ofEntries(
            Map.entry(922010000, new FloorBounds(242, -265, 265)),
            Map.entry(922010100, new FloorBounds(130, -265, 265)),
            Map.entry(922010200, new FloorBounds(129, -265, 265)),
            Map.entry(922010201, new FloorBounds(-221, -265, 265)),
            Map.entry(922010300, new FloorBounds(-160, -265, 265)),
            Map.entry(922010400, new FloorBounds(-12, -265, 265)),
            Map.entry(922010500, new FloorBounds(267, -265, 265)),
            Map.entry(922010501, new FloorBounds(182, -265, 265)),
            Map.entry(922010502, new FloorBounds(-221, -265, 265)),
            Map.entry(922010503, new FloorBounds(-221, -265, 265)),
            Map.entry(922010504, new FloorBounds(-221, -265, 265)),
            Map.entry(922010505, new FloorBounds(-221, -265, 265)),
            Map.entry(922010506, new FloorBounds(-221, -265, 265)),
            Map.entry(922010600, new FloorBounds(-219, -265, 265)),
            Map.entry(922010700, new FloorBounds(-211, -265, 265)),
            Map.entry(922010800, new FloorBounds(452, -265, 265)),
            Map.entry(922010900, new FloorBounds(184, -310, 1210)),
            Map.entry(922011000, new FloorBounds(1436, -265, 265)),
            Map.entry(922011100, new FloorBounds(-221, -265, 265)),
            Map.entry(103000800, new FloorBounds(null, -1169, 816)),

            Map.entry(920010000, new FloorBounds(143, -850, 1570)),
            Map.entry(920010100, new FloorBounds(332, -310, 220)),
            Map.entry(920010200, new FloorBounds(-127, -1435, 1615)),
            Map.entry(920010300, new FloorBounds(-241, -310, 220)),
            Map.entry(920010400, new FloorBounds(-127, -3235, 85)),
            Map.entry(920010500, new FloorBounds(-30, -310, 220)),
            Map.entry(920010600, new FloorBounds(-100, -310, 220)),
            Map.entry(920010601, new FloorBounds(-643, -310, 220)),
            Map.entry(920010602, new FloorBounds(-643, -310, 220)),
            Map.entry(920010603, new FloorBounds(-643, -310, 220)),
            Map.entry(920010700, new FloorBounds(-406, -310, 220)),
            Map.entry(920010800, new FloorBounds(563, -1030, 490)),
            Map.entry(920010900, new FloorBounds(2532, -310, 220)),
            Map.entry(920010910, new FloorBounds(753, -310, 220)),
            Map.entry(920010911, new FloorBounds(103, -310, 220)),
            Map.entry(920010912, new FloorBounds(103, -310, 220)),
            Map.entry(920010920, new FloorBounds(667, -310, 220)),
            Map.entry(920010921, new FloorBounds(103, -310, 220)),
            Map.entry(920010922, new FloorBounds(103, -310, 220)),
            Map.entry(920010930, new FloorBounds(667, -310, 220)),
            Map.entry(920010931, new FloorBounds(103, -310, 220)),
            Map.entry(920010932, new FloorBounds(103, -310, 220)),
            Map.entry(920011000, new FloorBounds(3183, -310, 220)),
            Map.entry(920011100, new FloorBounds(840, -220, 310)),
            Map.entry(920011200, new FloorBounds(323, -270, 810)),
            Map.entry(920011300, new FloorBounds(843, -220, 310)),

            Map.entry(221024500, new FloorBounds(2012, -265, 265))
    );

    private LudiFloorClampTable() {
    }

    public static FloorBounds floorBounds(int mapId) {
        return FLOOR_BOUNDS.get(mapId);
    }

    public static Integer floorClampY(int mapId) {
        FloorBounds bounds = FLOOR_BOUNDS.get(mapId);
        return bounds == null ? null : bounds.floorY();
    }

    public static Integer minX(int mapId) {
        FloorBounds bounds = FLOOR_BOUNDS.get(mapId);
        return bounds == null ? null : bounds.minX();
    }

    public static Integer maxX(int mapId) {
        FloorBounds bounds = FLOOR_BOUNDS.get(mapId);
        return bounds == null ? null : bounds.maxX();
    }

    public static int clampX(int mapId, int x) {
        FloorBounds bounds = FLOOR_BOUNDS.get(mapId);
        if (bounds == null) {
            return x;
        }
        return Math.max(bounds.minX(), Math.min(bounds.maxX(), x));
    }

    public static int size() {
        return FLOOR_BOUNDS.size();
    }
}
