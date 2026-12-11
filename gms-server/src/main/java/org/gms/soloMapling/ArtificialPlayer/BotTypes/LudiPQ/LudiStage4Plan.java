package org.gms.soloMapling.ArtificialPlayer.BotTypes.LudiPQ;

import org.gms.client.Job;

import java.awt.Point;
import java.util.List;
import java.util.Map;

public final class LudiStage4Plan {
    public static final int ENTRY_NPC_ID = 2040034;
    public static final int STAGE4_MAP_ID = 922010400;
    public static final int PASS_ITEM_ID = 4001022;
    public static final int REQUIRED_PASS_COUNT = 6;
    public static final String STATUS_PROPERTY = "statusStg4";
    public static final String CLEAR_PROPERTY = "4stageclear";

    public enum AttackKind {
        MAGIC,
        PHYSICAL
    }

    public record Room(int mapId, int monsterId, int passCount, AttackKind attackKind,
                       String returnPortal, String roomPortal) {
    }

    public static final List<Room> ROOMS = List.of(
            new Room(922010401, 9300008, 1, AttackKind.MAGIC, "in01", "st00"),
            new Room(922010402, 9300008, 1, AttackKind.MAGIC, "in02", "st00"),
            new Room(922010403, 9300008, 1, AttackKind.MAGIC, "in03", "out00"),
            new Room(922010404, 9300014, 2, AttackKind.PHYSICAL, "in04", "out00"),
            new Room(922010405, 9300014, 1, AttackKind.PHYSICAL, "in05", "st00")
    );

    private LudiStage4Plan() {
    }

    public enum HoleEntryStrategy {
        GRAPH,
        DROP_THROUGH
    }

    public record HoleEntry(String portalName, HoleEntryStrategy strategy, Point launchPoint, int doorLedgeY) {
    }

    public static final Map<String, HoleEntry> HOLE_ENTRY = Map.of(
            "in04", new HoleEntry("in04", HoleEntryStrategy.DROP_THROUGH, new Point(-68, -822), -822),
            "in02", new HoleEntry("in02", HoleEntryStrategy.DROP_THROUGH, new Point(-54, -1636), -1636),
            "in05", new HoleEntry("in05", HoleEntryStrategy.DROP_THROUGH, new Point(64, -880), -880));

    public static HoleEntry holeEntryFor(String returnPortal) {
        return HOLE_ENTRY.getOrDefault(returnPortal,
                new HoleEntry(returnPortal, HoleEntryStrategy.GRAPH, null, 0));
    }

    public static AttackKind attackKindFor(Job job) {
        return job != null && Job.getJobStyleInternal(job.getId(), (byte) 0x40) == Job.MAGICIAN
                ? AttackKind.MAGIC : AttackKind.PHYSICAL;
    }

    public static int plannedPassCount() {
        return ROOMS.stream().mapToInt(Room::passCount).sum();
    }
}
