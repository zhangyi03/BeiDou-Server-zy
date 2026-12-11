package org.gms.soloMapling.ArtificialPlayer.BotTypes.LudiPQ;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 玩具城组队任务（Ludi PQ）阶段路线表：阶段号 ↔ 主图 / 隐藏图 / 房间图的归属关系。
 *
 * <p>移植自 open-source 同名类。上游通过 {@code LudiStage6Plan} / {@code LudiStage8Settlement} /
 * {@code LudiStage9Rally} / {@code LudiStage10Plan} 引用 6/8/9/10 段地图 ID，而 BeiDou 侧只移植了
 * 1~5、7 段的 Plan 类（6/8/9/10 段走另一套实现），故这四段改用本地常量承载同样的地图 ID，
 * 语义与上游一致。
 */
public final class LudiStageRoute {

    /** 第 6 段主图（上游 LudiStage6Plan.MAP_ID）。 */
    public static final int STAGE6_MAP_ID = 922010600;
    /** 第 8 段结算图（上游 LudiStage8Settlement.MAP_ID）。 */
    public static final int STAGE8_MAP_ID = 922010800;
    /** 第 9 段集合图（上游 LudiStage9Rally.MAP_ID）。 */
    public static final int STAGE9_MAP_ID = 922010900;
    /** 第 10 段主图 = 奖励图（上游 LudiStage10Plan.MAP_ID）。 */
    public static final int STAGE10_MAP_ID = 922011000;
    /** 第 10 段出口图（上游 LudiStage10Plan.EXIT_MAP_ID）。 */
    public static final int STAGE10_EXIT_MAP_ID = 922011100;

    public record Link(int stage, int mapId, String clearKey, int destMapId) {
        public boolean hasNext() {
            return destMapId > 0;
        }
    }

    public static final int REWARD_MAP_ID = STAGE10_MAP_ID;

    private static final List<Link> CHAIN = List.of(
            new Link(1, LudiStage1Plan.MAP_ID, "1stageclear", LudiStage2Plan.MAP_ID),
            new Link(2, LudiStage2Plan.MAP_ID, "2stageclear", LudiStage3Plan.MAP_ID),
            new Link(3, LudiStage3Plan.MAP_ID, "3stageclear", LudiStage4Plan.STAGE4_MAP_ID),
            new Link(4, LudiStage4Plan.STAGE4_MAP_ID, "4stageclear", LudiStage5Plan.MAP_ID),
            new Link(5, LudiStage5Plan.MAP_ID, "5stageclear", STAGE6_MAP_ID),
            new Link(6, STAGE6_MAP_ID, "6stageclear", LudiStage7Plan.MAP_ID),
            new Link(7, LudiStage7Plan.MAP_ID, "7stageclear", STAGE8_MAP_ID),
            new Link(8, STAGE8_MAP_ID, "8stageclear", STAGE9_MAP_ID),
            new Link(9, STAGE9_MAP_ID, "9stageclear", STAGE10_MAP_ID)
    );

    private static final Map<Integer, Link> BY_MAP_ID;

    private static final Map<Integer, Integer> MAP_OWNER;

    private static final int[] MAIN_MAP_BY_STAGE;

    public static final int WAITING_HALL_MAP_ID = 922010000;
    public static final int WAITING_HALL_STAGE = 0;
    public static final int EXIT_STAGE = 11;

    static {
        Map<Integer, Link> byMapId = new LinkedHashMap<>();
        Map<Integer, Integer> owner = new LinkedHashMap<>();
        Map<Integer, Integer> mainByStage = new LinkedHashMap<>();
        for (Link link : CHAIN) {
            byMapId.put(link.mapId(), link);
            owner.put(link.mapId(), link.stage());
            mainByStage.put(link.stage(), link.mapId());
        }
        owner.put(WAITING_HALL_MAP_ID, WAITING_HALL_STAGE);
        mainByStage.put(WAITING_HALL_STAGE, WAITING_HALL_MAP_ID);
        owner.put(LudiStage2Plan.HIDDEN_MAP_ID, 2);
        for (LudiStage4Plan.Room room : LudiStage4Plan.ROOMS) {
            owner.put(room.mapId(), 4);
        }
        for (LudiStage5Plan.Room room : LudiStage5Plan.ROOMS) {
            owner.put(room.mapId(), 5);
        }
        owner.put(STAGE10_MAP_ID, 10);
        mainByStage.put(10, STAGE10_MAP_ID);
        owner.put(STAGE10_EXIT_MAP_ID, EXIT_STAGE);
        mainByStage.put(EXIT_STAGE, STAGE10_EXIT_MAP_ID);

        BY_MAP_ID = Map.copyOf(byMapId);
        MAP_OWNER = Map.copyOf(owner);
        int maxStage = 0;
        for (int stage : mainByStage.keySet()) {
            maxStage = Math.max(maxStage, stage);
        }
        int[] mainMaps = new int[maxStage + 1];
        for (Map.Entry<Integer, Integer> entry : mainByStage.entrySet()) {
            mainMaps[entry.getKey()] = entry.getValue();
        }
        MAIN_MAP_BY_STAGE = mainMaps;
    }

    public static Link linkFor(int mapId) {
        return BY_MAP_ID.get(mapId);
    }

    public static Integer stageOf(int mapId) {
        Link link = linkFor(mapId);
        return link == null ? null : link.stage();
    }

    public static Integer stageOwningMap(int mapId) {
        return MAP_OWNER.get(mapId);
    }

    public static int mainMapOfStage(int stage) {
        return stage >= 0 && stage < MAIN_MAP_BY_STAGE.length ? MAIN_MAP_BY_STAGE[stage] : 0;
    }

    public static boolean leaderAdvancedBeyond(int leaderMapId, int stageMapId) {
        Integer mine = stageOwningMap(stageMapId);
        Integer theirs = stageOwningMap(leaderMapId);
        return mine != null && theirs != null && theirs > mine;
    }

    public static boolean isStageMap(int mapId) {
        return BY_MAP_ID.containsKey(mapId);
    }

    public static Link next(Link link) {
        return link == null || !link.hasNext() ? null : linkFor(link.destMapId());
    }

    static List<Link> chain() {
        return CHAIN;
    }

    private LudiStageRoute() {
    }
}
