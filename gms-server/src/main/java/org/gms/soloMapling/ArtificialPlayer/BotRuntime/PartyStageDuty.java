package org.gms.soloMapling.ArtificialPlayer.BotRuntime;

import org.gms.client.Character;
import org.gms.server.life.Monster;
import org.gms.server.maps.MapItem;
import org.gms.server.maps.MapObject;
import org.gms.server.maps.MapObjectType;
import org.gms.server.maps.MapleMap;
import org.gms.server.maps.Reactor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.gms.soloMapling.ArtificialPlayer.BotAttackSystem.BotAttackDriver;
import org.gms.soloMapling.ArtificialPlayer.BotCommandsPack.BotAttack;
import org.gms.soloMapling.ArtificialPlayer.GCMoveSystem.GCMovement;

import java.awt.Point;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BiConsumer;
import java.util.function.Function;
import java.util.function.Predicate;

public final class PartyStageDuty {

    private static final Logger log = LoggerFactory.getLogger(PartyStageDuty.class);

    public enum Duty {
        PICKUP, BOX, MOB, HOLD
    }

    public static final int PICKUP_REACH_X = 20;
    public static final int PICKUP_REACH_Y = 40;
    public static final int ACT_REACH_X = 40;
    public static final int ACT_REACH_Y = 50;
    public static final int MOB_REACH_X = 70;
    public static final int MOB_REACH_Y = 50;
    public static final int SAME_LEDGE_Y = 144;
    private static final long MOVE_RESUBMIT_MS = 800L;
    public static final long ACT_STAND_STILL_MS = 1_000L;
    public static final int ACT_STAND_STILL_PX = 2;
    private static final int MAX_BOX_HITS = 4;

    private PartyStageDuty() {
    }

    public record DutySpec(List<Integer> questItems,
                           List<Reactor> boxes,
                           Function<Reactor, Point> boxStand,
                           Predicate<Monster> mobFilter,
                           Point post,
                           long pickupChaseRadiusPx,
                           BiConsumer<Character, Point> mover) {

        public static final BiConsumer<Character, Point> DEFAULT_MOVER =
                (bot, target) -> GCMovement.move(bot, target.x, target.y);

        public static final long UNLIMITED_PICKUP_CHASE = 0L;

        public DutySpec {
            if (mover == null) {
                mover = DEFAULT_MOVER;
            }
        }

        public static DutySpec of(List<Integer> questItems, List<Reactor> boxes,
                                  Function<Reactor, Point> boxStand,
                                  Predicate<Monster> mobFilter, Point post) {
            return of(questItems, boxes, boxStand, mobFilter, post, UNLIMITED_PICKUP_CHASE, DEFAULT_MOVER);
        }

        public static DutySpec of(List<Integer> questItems, List<Reactor> boxes,
                                  Function<Reactor, Point> boxStand,
                                  Predicate<Monster> mobFilter, Point post,
                                  BiConsumer<Character, Point> mover) {
            return of(questItems, boxes, boxStand, mobFilter, post, UNLIMITED_PICKUP_CHASE, mover);
        }

        public static DutySpec of(List<Integer> questItems, List<Reactor> boxes,
                                  Function<Reactor, Point> boxStand,
                                  Predicate<Monster> mobFilter, Point post,
                                  long pickupChaseRadiusPx,
                                  BiConsumer<Character, Point> mover) {
            return new DutySpec(questItems == null ? List.of() : questItems,
                    boxes == null ? List.of() : boxes, boxStand, mobFilter, post, pickupChaseRadiusPx, mover);
        }
    }

    public static int[] greedyNearestAssign(long[][] scores) {
        if (scores == null || scores.length == 0) {
            return new int[0];
        }
        int workers = scores.length;
        int targets = scores[0].length;
        int[] workerOfTarget = new int[targets];
        java.util.Arrays.fill(workerOfTarget, -1);
        boolean[] workerTaken = new boolean[workers];
        while (true) {
            long best = Long.MAX_VALUE;
            int bestWorker = -1;
            int bestTarget = -1;
            for (int w = 0; w < workers; w++) {
                if (workerTaken[w]) {
                    continue;
                }
                for (int t = 0; t < targets; t++) {
                    if (workerOfTarget[t] >= 0 || scores[w][t] < 0) {
                        continue;
                    }
                    long score = scores[w][t];
                    if (score < best
                            || (score == best && bestWorker >= 0
                            && (w < bestWorker || (w == bestWorker && t < bestTarget)))) {
                        best = score;
                        bestWorker = w;
                        bestTarget = t;
                    }
                }
            }
            if (bestWorker < 0) {
                return workerOfTarget;
            }
            workerOfTarget[bestTarget] = bestWorker;
            workerTaken[bestWorker] = true;
        }
    }

    public static int[] greedyNearestAssignAll(long[][] scores) {
        if (scores == null || scores.length == 0) {
            return new int[0];
        }
        int workers = scores.length;
        int targets = scores[0].length;
        int[] workerOfTarget = new int[targets];
        java.util.Arrays.fill(workerOfTarget, -1);
        long[][] working = new long[workers][targets];
        for (int w = 0; w < workers; w++) {
            working[w] = scores[w].clone();
        }
        while (true) {
            int[] round = greedyNearestAssign(working);
            boolean bound = false;
            for (int t = 0; t < targets; t++) {
                if (round[t] >= 0 && workerOfTarget[t] < 0) {
                    workerOfTarget[t] = round[t];
                    bound = true;
                    for (int w = 0; w < workers; w++) {
                        working[w][t] = -1;
                    }
                }
            }
            if (!bound) {
                return workerOfTarget;
            }
        }
    }

    public static final class Claims {
        private final Map<Integer, Integer> dropOwner = new HashMap<>();
        private final Map<Integer, Integer> boxOwner = new HashMap<>();
        private final Map<Integer, Integer> mobOwner = new HashMap<>();
        private final Set<Integer> deadDrops = new HashSet<>();
        private final Set<Integer> deadBoxes = new HashSet<>();
        private final Set<Integer> deadMobs = new HashSet<>();
        private final Map<Integer, Long> lastMoveMs = new HashMap<>();
        private final Map<Integer, Long> standStillSince = new HashMap<>();
        private final Map<Integer, Point> standStillAnchor = new HashMap<>();

        public Map<Integer, Integer> dropOwners() {
            return dropOwner;
        }

        public Map<Integer, Integer> boxOwners() {
            return boxOwner;
        }

        public Map<Integer, Integer> mobOwners() {
            return mobOwner;
        }

        public Set<Integer> deadDrops() {
            return deadDrops;
        }

        public Set<Integer> deadBoxes() {
            return deadBoxes;
        }

        public Set<Integer> deadMobs() {
            return deadMobs;
        }

        public static Integer nearestClaim(int botId, Point botPos, Map<Integer, Point> candidates,
                                           Map<Integer, Integer> ownerOf, Set<Integer> dead) {
            if (botPos == null || candidates == null || candidates.isEmpty()) {
                return null;
            }
            Integer sticky = null;
            Integer best = null;
            long bestDistance = Long.MAX_VALUE;
            for (Map.Entry<Integer, Point> entry : candidates.entrySet()) {
                Integer oid = entry.getKey();
                Point pos = entry.getValue();
                if (oid == null || pos == null || (dead != null && dead.contains(oid))) {
                    continue;
                }
                Integer owner = ownerOf == null ? null : ownerOf.get(oid);
                if (owner != null && owner != botId) {
                    continue;
                }
                if (owner != null && owner == botId && (sticky == null || oid < sticky)) {
                    sticky = oid;
                    continue;
                }
                long distance = Math.abs((long) botPos.x - pos.x) + Math.abs((long) botPos.y - pos.y);
                if (distance < bestDistance || (distance == bestDistance && best != null && oid < best)) {
                    bestDistance = distance;
                    best = oid;
                }
            }
            return sticky != null ? sticky : best;
        }

        public boolean standStillGateOpen(int botId, Character bot) {
            Point now = bot == null ? null : bot.getPosition();
            boolean still = now != null && GCMovement.isStableForAttack(bot);
            if (!still) {
                standStillSince.remove(botId);
                standStillAnchor.put(botId, now);
                return false;
            }
            long nowMs = System.currentTimeMillis();
            Point anchor = standStillAnchor.get(botId);
            if (anchor == null
                    || Math.abs(now.x - anchor.x) > ACT_STAND_STILL_PX
                    || Math.abs(now.y - anchor.y) > ACT_STAND_STILL_PX) {
                standStillAnchor.put(botId, now);
                standStillSince.put(botId, nowMs);
                return false;
            }
            Long since = standStillSince.get(botId);
            if (since == null) {
                standStillSince.put(botId, nowMs);
                return false;
            }
            return nowMs - since >= ACT_STAND_STILL_MS;
        }

        public Integer claimedDrop(int botId) {
            for (Map.Entry<Integer, Integer> entry : dropOwner.entrySet()) {
                if (entry.getValue() == botId) {
                    return entry.getKey();
                }
            }
            return null;
        }
    }

    public static Duty duty(Character bot, MapleMap map, Claims claims, DutySpec spec) {
        if (bot == null || map == null || claims == null || spec == null || bot.getClient() == null
                || bot.getMap() != map || !bot.isAlive()) {
            return Duty.HOLD;
        }
        Point bp = bot.getPosition();
        if (bp == null) {
            return Duty.HOLD;
        }
        if (!spec.questItems().isEmpty() && pickupNearest(bot, map, claims, spec)) {
            return Duty.PICKUP;
        }
        if (hitNearestBox(bot, map, claims, spec)) {
            return Duty.BOX;
        }
        if (fightNearestMob(bot, map, spec.mobFilter(), spec.mover())) {
            return Duty.MOB;
        }
        approach(claims, bot, spec.post(), spec.mover());
        return Duty.HOLD;
    }

    private static boolean pickupNearest(Character bot, MapleMap map, Claims claims, DutySpec spec) {
        List<Integer> questItems = spec.questItems();
        BiConsumer<Character, Point> mover = spec.mover();
        long chaseRadius = spec.pickupChaseRadiusPx();
        boolean acted = false;
        Point botPos = bot.getPosition();
        for (int itemId : questItems) {
            prunePickedUp(claims, map, itemId);
            Map<Integer, Point> candidates = new HashMap<>();
            for (MapItem drop : drops(map, itemId)) {
                Point pos = drop.getPosition();
                if (pos == null || claims.deadDrops.contains(drop.getObjectId())) {
                    continue;
                }
                if (chaseRadius > 0 && botPos != null
                        && Math.abs((long) botPos.x - pos.x) + Math.abs((long) botPos.y - pos.y) > chaseRadius) {
                    continue;
                }
                candidates.put(drop.getObjectId(), pos);
            }
            Integer oid = Claims.nearestClaim(bot.getId(), bot.getPosition(), candidates,
                    claims.dropOwner, claims.deadDrops);
            if (oid == null) {
                continue;
            }
            acted = true;
            claims.dropOwner.put(oid, bot.getId());
            MapItem drop = dropByOid(map, oid);
            if (drop == null) {
                claims.dropOwner.remove(oid);
                continue;
            }
            Point pos = drop.getPosition();
            if (!near(bot, pos, PICKUP_REACH_X, PICKUP_REACH_Y)) {
                approach(claims, bot, pos, mover);
                continue;
            }
            if (!GCMovement.isStableForAttack(bot)) {
                continue;
            }
            int before = bot.getItemQuantity(itemId, false);
            try {
                bot.pickupItem(drop);
            } catch (RuntimeException ex) {
                log.warn("[stage-duty] pickup-failed bot={} item={} exc={}", bot.getId(), itemId, ex.toString());
            }
            if (bot.getItemQuantity(itemId, false) > before) {
                log.info("[stage-duty] picked bot={} item={}", bot.getId(), itemId);
                claims.dropOwner.remove(oid);
            }
        }
        return acted;
    }

    private static boolean hitNearestBox(Character bot, MapleMap map, Claims claims, DutySpec spec) {
        if (spec.boxes().isEmpty()) {
            return false;
        }
        Map<Integer, Point> candidates = new HashMap<>();
        Map<Integer, Reactor> byOid = new HashMap<>();
        for (Reactor reactor : spec.boxes()) {
            if (reactor == null || !reactor.isActive() || reactor.getPosition() == null) {
                continue;
            }
            if ((reactor.getState() & 0xFF) >= MAX_BOX_HITS) {
                continue;
            }
            byOid.put(reactor.getObjectId(), reactor);
            if (!claims.deadBoxes.contains(reactor.getObjectId())) {
                candidates.put(reactor.getObjectId(), reactor.getPosition());
            }
        }
        claims.boxOwner.entrySet().removeIf(entry -> !byOid.containsKey(entry.getKey()));
        Integer oid = Claims.nearestClaim(bot.getId(), bot.getPosition(), candidates,
                claims.boxOwner, claims.deadBoxes);
        if (oid == null) {
            return false;
        }
        claims.boxOwner.put(oid, bot.getId());
        Reactor reactor = byOid.get(oid);
        if (reactor == null || !reactor.isActive()) {
            claims.boxOwner.remove(oid);
            return false;
        }
        Point stand = spec.boxStand() == null ? reactor.getPosition() : spec.boxStand().apply(reactor);
        if (stand == null) {
            stand = reactor.getPosition();
        }
        if (!near(bot, stand, ACT_REACH_X, ACT_REACH_Y)) {
            approach(claims, bot, stand, spec.mover());
            return true;
        }
        if (!claims.standStillGateOpen(bot.getId(), bot)) {
            return true;
        }
        try {
            BotAttack.basicSwing(bot);
        } catch (RuntimeException ignored) {
        }
        reactor.hitReactor(bot.getClient());
        log.info("[stage-duty] box-hit bot={} box={} state={}",
                bot.getId(), reactor.getObjectId(), reactor.getState() & 0xFF);
        if (!reactor.isActive() || (reactor.getState() & 0xFF) >= MAX_BOX_HITS) {
            claims.boxOwner.remove(oid);
        }
        return true;
    }

    private static boolean fightNearestMob(Character bot, MapleMap map, Predicate<Monster> filter,
                                           BiConsumer<Character, Point> mover) {
        if (filter == null) {
            return false;
        }
        Point bp = bot.getPosition();
        Monster best = null;
        long bestScore = Long.MAX_VALUE;
        for (MapObject object : map.getMonsters()) {
            if (!(object instanceof Monster mob) || mob.getHp() <= 0 || mob.getPosition() == null) {
                continue;
            }
            if (!filter.test(mob)) {
                continue;
            }
            Point mp = mob.getPosition();
            long distance = Math.abs((long) bp.x - mp.x) + Math.abs((long) bp.y - mp.y);
            boolean sameLedge = Math.abs(bp.y - mp.y) <= SAME_LEDGE_Y;
            long score = distance + (sameLedge ? 0 : 1_000_000L);
            if (score < bestScore) {
                bestScore = score;
                best = mob;
            }
        }
        if (best == null) {
            return false;
        }
        Point mp = best.getPosition();
        if (!near(bot, mp, MOB_REACH_X, MOB_REACH_Y)) {
            approach(null, bot, mp, mover);
            return true;
        }
        if (!GCMovement.isStableForAttack(bot)) {
            return true;
        }
        BotAttackDriver.botAttack(bot);
        return true;
    }

    private static void approach(Claims claims, Character bot, Point target,
                                 BiConsumer<Character, Point> mover) {
        if (target == null) {
            return;
        }
        if (near(bot, target, 30, 40)) {
            if (claims != null) {
                claims.lastMoveMs.remove(bot.getId());
            }
            return;
        }
        long now = System.currentTimeMillis();
        if (claims != null
                && now - claims.lastMoveMs.getOrDefault(bot.getId(), 0L) < MOVE_RESUBMIT_MS) {
            return;
        }
        (mover == null ? DutySpec.DEFAULT_MOVER : mover).accept(bot, target);
        if (claims != null) {
            claims.lastMoveMs.put(bot.getId(), now);
        }
    }

    private static void prunePickedUp(Claims claims, MapleMap map, int itemId) {
        Set<Integer> alive = new HashSet<>();
        for (MapItem drop : drops(map, itemId)) {
            alive.add(drop.getObjectId());
        }
        claims.dropOwner.keySet().removeIf(oid -> !alive.contains(oid));
    }

    private static MapItem dropByOid(MapleMap map, int oid) {
        for (MapObject object : map.getMapObjectsInRange(new Point(0, 0), Double.POSITIVE_INFINITY,
                List.of(MapObjectType.ITEM))) {
            if (object instanceof MapItem drop && drop.getObjectId() == oid && !drop.isPickedUp()) {
                return drop;
            }
        }
        return null;
    }

    private static List<MapItem> drops(MapleMap map, int itemId) {
        List<MapItem> found = new ArrayList<>();
        for (MapObject object : map.getMapObjectsInRange(new Point(0, 0), Double.POSITIVE_INFINITY,
                List.of(MapObjectType.ITEM))) {
            if (!(object instanceof MapItem drop) || drop.isPickedUp() || drop.getItem() == null
                    || drop.getItem().getItemId() != itemId || drop.getPosition() == null) {
                continue;
            }
            found.add(drop);
        }
        return found;
    }

    private static boolean near(Character bot, Point target, int reachX, int reachY) {
        Point bp = bot.getPosition();
        return bp != null && target != null
                && Math.abs(bp.x - target.x) <= reachX && Math.abs(bp.y - target.y) <= reachY;
    }
}
