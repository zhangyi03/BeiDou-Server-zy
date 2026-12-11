package org.gms.soloMapling.ArtificialPlayer.BotTypes.OPQ;

import java.awt.Point;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

import org.gms.server.maps.MapObject;
import org.gms.server.maps.MapObjectType;
import org.gms.server.maps.MapleMap;
import org.gms.server.maps.Reactor;

public final class OrbisStage8Plan {

    private OrbisStage8Plan() {
    }

    public static final int SEED_FLOWER = 4001053;

    public static final int SEED_LIFE = 4001054;

    public static final List<Integer> GARDEN_FLOWER_POT_IDS = List.of(2001000, 2001001);

    public static final int GARDEN_FLOWER_POT_EXPECTED = 8;

    public static final int GARDEN_SUMMON_POT_ID = 2001016;

    public static final int GARDEN_SUMMON_POT_EXPECTED = 9;

    public static final int REACTOR_LIFE_POT = 2002003;

    public static final int LIFE_POT_TERMINAL_STATE = 5;

    public static final int LIFE_POT_MAX_HITS = 8;

    public static final int MOB_GARDEN_FLOWER = 9300048;

    public static final int MOB_DARK_FLOWER = 9300049;

    public static final int MOB_ANCIENT_SPIRIT = 9300039;

    public static final Point GARDEN_OUT_PORTAL = new Point(-109, 560);

    public static final long GARDEN_KILL_SETTLE_MS = 1_000L;

    public static final long GARDEN_WORKER_ROUND_BUDGET_MS = 10_000L;

    public static final long GARDEN_ROUND_WORK_SLEEP_MS = 150L;

    public static final long GARDEN_ROUND_IDLE_SLEEP_MS = 400L;

    public static final long GARDEN_DROP_BUDGET_MS = 26_000L;

    public static final long GARDEN_ANCIENT_SPIRIT_BUDGET_MS = 240_000L;

    public static final long GARDEN_CHAIN_WATCHDOG_MS = 30_000L;

    public static final int GARDEN_REOPEN_MAX = 3;

    public static final int GARDEN_RESPAWN_MAX = 4;

    public static boolean respawnLimitReached(int spiritsRespawned) {
        int reopens = Math.max(0, spiritsRespawned - 1);
        return reopens >= GARDEN_RESPAWN_MAX;
    }

    public static final int GARDEN_SUMMON_INFLIGHT_GUARD = 1;

    public static List<Reactor> bindFlowerPots(List<Reactor> allPots, int index, int poolSize) {
        List<Reactor> bound = new ArrayList<>();
        if (allPots == null || poolSize <= 0 || index < 0) {
            return bound;
        }
        for (int i = index; i < allPots.size(); i += poolSize) {
            bound.add(allPots.get(i));
        }
        return bound;
    }

    public static List<Reactor> stableFlowerPots(MapleMap map) {
        List<Reactor> pots = new ArrayList<>();
        if (map == null) {
            return pots;
        }
        for (MapObject o : map.getMapObjectsInRange(new Point(0, 0), Double.POSITIVE_INFINITY,
                List.of(MapObjectType.REACTOR))) {
            if (o instanceof Reactor r && GARDEN_FLOWER_POT_IDS.contains(r.getId())) {
                pots.add(r);
            }
        }
        pots.sort(Comparator.comparingInt((Reactor r) -> r.getPosition().x)
                .thenComparingInt(r -> r.getPosition().y));
        return pots;
    }

    public static boolean flowerPotOpen(MapleMap map) {
        return map != null && map.getSummonState();
    }

    public static boolean mapHasMonster(MapleMap map, int mobId) {
        if (map == null) {
            return false;
        }
        for (var mob : map.getAllMonsters()) {
            if (mob != null && mob.isAlive() && mob.getId() == mobId) {
                return true;
            }
        }
        return false;
    }
}
