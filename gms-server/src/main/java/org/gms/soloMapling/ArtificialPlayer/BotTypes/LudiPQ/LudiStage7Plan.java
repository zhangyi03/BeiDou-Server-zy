package org.gms.soloMapling.ArtificialPlayer.BotTypes.LudiPQ;

import java.awt.Point;
import java.util.List;

public final class LudiStage7Plan {
    public static final int MAP_ID = 922010700;
    public static final int REACTOR_ID = 2201002;
    public static final List<InitialEncounter> INITIAL_ROUTE = List.of(
            new InitialEncounter(9300171, 228, -1543, 230, -1535),
            new InitialEncounter(9300169, 219, -1276, 230, -1263),
            new InitialEncounter(9300170, 224, -1044, 228, -1037));
    public static final List<Integer> INITIAL_RATZ_IDS = INITIAL_ROUTE.stream()
            .map(InitialEncounter::monsterId).toList();
    public static final int PASS_MONSTER_ID = 9300010;
    public static final int PASS_MONSTER_SPAWN_X = 1;
    public static final int PASS_MONSTER_SPAWN_Y = -211;
    public static final int REQUIRED_PASSES = 3;
    public static final Point INITIAL_ROPE_FOOT = new Point(-171, -211);
    public static final List<Point> INITIAL_ROPE_ASCENT = List.of(
            new Point(-171, -707),
            new Point(-205, -988),
            new Point(-196, -1261),
            new Point(-227, -1467));

    private LudiStage7Plan() {
    }

    public record InitialEncounter(int monsterId, int monsterX, int monsterY, int reactorX, int reactorY) {
    }
}
