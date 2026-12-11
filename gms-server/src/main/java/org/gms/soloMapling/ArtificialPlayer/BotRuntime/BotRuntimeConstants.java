package org.gms.soloMapling.ArtificialPlayer.BotRuntime;

public final class BotRuntimeConstants {
    public static final int FIRST_RUNTIME_ID = 1_000_000;

    public static boolean isDrivenPartyQuestTaskMap(int mapId) {
        return (mapId >= 922010100 && mapId <= 922011100)
                || (mapId >= 920010000 && mapId <= 920011300)
                || (mapId >= 930000000 && mapId <= 930000800);
    }

    private BotRuntimeConstants() {
        throw new AssertionError("BotRuntimeConstants is a utility class and should not be instantiated.");
    }
}
