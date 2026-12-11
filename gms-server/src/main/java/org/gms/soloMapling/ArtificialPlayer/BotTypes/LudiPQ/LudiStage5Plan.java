package org.gms.soloMapling.ArtificialPlayer.BotTypes.LudiPQ;

import java.util.List;

public final class LudiStage5Plan {
    public static final int MAP_ID = 922010500;
    public static final int REQUIRED_PASSES = 24;
    public static final int ROOM_PASSES = 4;
    public static final int REACTOR_ID = 2202003;
    public static final List<Room> ROOMS = List.of(
            new Room("in01", 922010501, true, false),
            new Room("in02", 922010502, false, false),
            new Room("in03", 922010503, false, false),
            new Room("in04", 922010504, false, false),
            new Room("in05", 922010505, false, false),
            new Room("in06", 922010506, false, true));

    public record Room(String portalName, int mapId, boolean requiresMageTeleport, boolean requiresDarkSight) {
    }

    public static final int[][] MAIN_MAP_HOLES = {
            {-145, -1292, 922010501},
            {213, -1080, 922010502},
            {-205, -967, 922010503},
            {213, -855, 922010504},
            {84, -525, 922010505},
            {-123, 251, 922010506}};

    private LudiStage5Plan() {
    }
}
