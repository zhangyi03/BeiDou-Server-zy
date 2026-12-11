package org.gms.soloMapling.ArtificialPlayer.BotTypes.OPQ;

import java.awt.Point;
import java.awt.Rectangle;
import java.util.List;
import java.util.function.BooleanSupplier;

import org.gms.client.Character;
import org.gms.client.inventory.Item;
import org.gms.client.inventory.InventoryType;
import org.gms.client.inventory.manipulator.InventoryManipulator;
import org.gms.server.maps.MapItem;
import org.gms.server.maps.MapObject;
import org.gms.server.maps.MapObjectType;
import org.gms.server.maps.MapleMap;
import org.gms.server.maps.Reactor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.gms.soloMapling.ArtificialPlayer.GCMoveSystem.GCMovement;

public final class OrbisItemReactorPlacer {

    private static final Logger log = LoggerFactory.getLogger(OrbisItemReactorPlacer.class);

    private static final int DROP_BELOW_Y = 0;

    private static final int RECLAIM_SCAN_RADIUS_PX = 900;

    public enum PlaceOutcome {
        PLACED,
        ALREADY_DONE,
        NO_ITEM,
        NOT_REACHED,
        DROP_REJECTED,
        TIMEOUT
    }

    private OrbisItemReactorPlacer() {
    }

    public static Rectangle triggerArea(Reactor reactor) {
        if (reactor == null || reactor.getStats() == null) {
            return null;
        }
        Point tl = reactor.getStats().getTL();
        Point br = reactor.getStats().getBR();
        if (tl == null || br == null) {
            return null;
        }
        Point pos = reactor.getPosition();
        if (pos == null) {
            return null;
        }
        return new Rectangle(pos.x + tl.x, pos.y + tl.y, br.x - tl.x, br.y - tl.y);
    }

    private static Point standPoint(Rectangle area) {
        return new Point(area.x + area.width / 2, area.y + area.height / 2);
    }

    public static PlaceOutcome placeWithRetry(Character bot, MapleMap map, Reactor reactor,
                                              int itemId, int qty, BooleanSupplier done, long deadline) {
        if (bot == null || map == null || reactor == null || done == null) {
            return PlaceOutcome.DROP_REJECTED;
        }
        if (done.getAsBoolean()) {
            return PlaceOutcome.ALREADY_DONE;
        }
        PlaceOutcome last = PlaceOutcome.TIMEOUT;
        for (int attempt = 0; attempt < OrbisPqPlan.DROP_RETRY_MAX; attempt++) {
            if (System.currentTimeMillis() >= deadline || !bot.isAlive()
                    || bot.getMap() != map || done.getAsBoolean()) {
                break;
            }
            reclaimStrayDrop(bot, map, itemId, reactor.getPosition());
            if (bot.getItemQuantity(itemId, false) < qty) {
                last = PlaceOutcome.NO_ITEM;
                break;
            }
            last = placeOnce(bot, map, reactor, itemId, qty, done, deadline);
            if (last == PlaceOutcome.PLACED) {
                return PlaceOutcome.PLACED;
            }
            if (last == PlaceOutcome.NO_ITEM || last == PlaceOutcome.NOT_REACHED) {
                break;
            }
        }
        if (done.getAsBoolean()) {
            return PlaceOutcome.PLACED;
        }
        if (bot.isAlive() && bot.getMap() == map) {
            reclaimStrayDrop(bot, map, itemId, reactor.getPosition());
        }
        return last;
    }

    public static boolean dropStack(Character bot, MapleMap map, int itemId, int qty, Point dropPos) {
        if (bot == null || map == null || dropPos == null || qty <= 0) {
            return false;
        }
        int before = bot.getItemQuantity(itemId, false);
        if (before < qty) {
            return false;
        }
        try {
            InventoryManipulator.removeById(bot.getClient(), InventoryType.ETC, itemId, qty, false, false);
        } catch (RuntimeException ignored) {
        }
        int removed = before - bot.getItemQuantity(itemId, false);
        if (removed != qty) {
            if (removed > 0) {
                InventoryManipulator.addById(bot.getClient(), itemId, (short) removed);
            }
            log.warn("[nvshen] drop-accounting-mismatch bot={} item={} want={} removed={}",
                    bot.getId(), itemId, qty, removed);
            return false;
        }
        try {
            map.spawnItemDrop(bot, bot, new Item(itemId, (short) 0, (short) qty), dropPos, false, false);
        } catch (RuntimeException ex) {
            InventoryManipulator.addById(bot.getClient(), itemId, (short) removed);
            log.warn("[nvshen] drop-spawn-failed bot={} item={} err={}", bot.getId(), itemId, ex.toString());
            return false;
        }
        return true;
    }

    private static PlaceOutcome placeOnce(Character bot, MapleMap map, Reactor reactor,
                                          int itemId, int qty, BooleanSupplier done, long deadline) {
        Rectangle area = triggerArea(reactor);
        if (area == null) {
            log.warn("[nvshen] drop-rejected reactor={} name={} reason=no-trigger-area",
                    reactor.getId(), reactor.getName());
            return PlaceOutcome.DROP_REJECTED;
        }
        Point stand = standPoint(area);
        long arriveDeadline = Math.min(deadline,
                System.currentTimeMillis() + OrbisPqPlan.DROP_ARRIVE_BUDGET_MS);
        while (!withinStand(bot, area)) {
            if (System.currentTimeMillis() >= arriveDeadline || !bot.isAlive() || bot.getMap() != map) {
                log.info("[nvshen] drop-not-reached bot={} reactor={} pos={} stand={}",
                        bot.getId(), reactor.getId(), bot.getPosition(), stand);
                return PlaceOutcome.NOT_REACHED;
            }
            GCMovement.move(bot, stand.x, stand.y);
            if (!sleepQuiet(OrbisPqPlan.DROP_ACT_POLL_MS)) {
                return PlaceOutcome.DROP_REJECTED;
            }
        }
        if (!waitStable(bot, deadline)) {
            log.info("[nvshen] drop-unstable bot={} reactor={}", bot.getId(), reactor.getId());
            return PlaceOutcome.DROP_REJECTED;
        }
        if (!withinStand(bot, area)) {
            long recheckDeadline = Math.min(deadline,
                    System.currentTimeMillis() + OrbisPqPlan.DROP_ARRIVE_BUDGET_MS);
            while (!withinStand(bot, area)) {
                if (System.currentTimeMillis() >= recheckDeadline || !bot.isAlive() || bot.getMap() != map) {
                    log.info("[nvshen] drop-not-reached bot={} reactor={} pos={} stand={} reason=drifted",
                            bot.getId(), reactor.getId(), bot.getPosition(), stand);
                    return PlaceOutcome.NOT_REACHED;
                }
                GCMovement.move(bot, stand.x, stand.y);
                if (!sleepQuiet(OrbisPqPlan.DROP_ACT_POLL_MS)) {
                    return PlaceOutcome.DROP_REJECTED;
                }
            }
            if (!waitStable(bot, deadline)) {
                log.info("[nvshen] drop-unstable bot={} reactor={} phase=recheck", bot.getId(), reactor.getId());
                return PlaceOutcome.DROP_REJECTED;
            }
        }

        if (!OrbisPqTask.awaitStandStill(bot, OrbisPqPlan.ACT_STAND_STILL_MS,
                Math.min(deadline, System.currentTimeMillis() + 5_000L))) {
            log.info("[nvshen] drop-standstill-failed bot={} reactor={}",
                    bot.getId(), reactor.getId());
            return PlaceOutcome.DROP_REJECTED;
        }

        Point dropPos = chooseAimWithinArea(bot, map, area);
        if (dropPos == null) {
            log.warn("[nvshen] drop-rejected bot={} reactor={} name={} reason=landing-outside-box",
                    bot.getId(), reactor.getId(), reactor.getName());
            return PlaceOutcome.DROP_REJECTED;
        }
        if (bot.getItemQuantity(itemId, false) < qty) {
            return PlaceOutcome.NO_ITEM;
        }
        if (!dropStack(bot, map, itemId, qty, dropPos)) {
            return PlaceOutcome.DROP_REJECTED;
        }
        MapItem landed = findDropOnMap(map, itemId, dropPos);
        log.info("[nvshen] drop-fired bot={} reactor={} name={} item={} qty={} dropPos=({},{})",
                bot.getId(), reactor.getId(), reactor.getName(), itemId, qty, dropPos.x, dropPos.y);
        log.info("[nvshen] drop-landed bot={} reactor={} item={} aim=({},{}) actual={} actualQty={} inArea={}",
                bot.getId(), reactor.getId(), itemId, dropPos.x, dropPos.y,
                landed == null ? "none(lookup-miss)" : "(" + landed.getPosition().x + ","
                        + landed.getPosition().y + ")",
                landed == null ? -1 : landed.getItem().getQuantity(),
                landed != null && area.contains(landed.getPosition()));

        long actDeadline = Math.min(deadline,
                System.currentTimeMillis() + OrbisPqPlan.DROP_ACT_POLL_BUDGET_MS);
        while (System.currentTimeMillis() < actDeadline) {
            if (done.getAsBoolean()) {
                log.info("[nvshen] drop-activated bot={} reactor={} item={}", bot.getId(), reactor.getId(), itemId);
                return PlaceOutcome.PLACED;
            }
            if (!bot.isAlive() || bot.getMap() != map) {
                return PlaceOutcome.TIMEOUT;
            }
            if (!sleepQuiet(OrbisPqPlan.DROP_ACT_POLL_MS)) {
                return PlaceOutcome.TIMEOUT;
            }
        }
        log.warn("[nvshen] drop-act-timeout bot={} reactor={} item={} qty={}",
                bot.getId(), reactor.getId(), itemId, qty);
        return PlaceOutcome.TIMEOUT;
    }

    private static Point chooseAimWithinArea(Character bot, MapleMap map, Rectangle area) {
        int midX = area.x + area.width / 2;
        int bottom = area.y + area.height;
        int insetX = area.x + Math.min(20, Math.max(1, area.width / 2));
        List<Point> aims = List.of(
                new Point(midX, bottom),
                new Point(midX, Math.max(area.y, bottom - 8)),
                new Point(midX, area.y + area.height / 2),
                new Point(insetX, bottom));
        for (Point aim : aims) {
            Point landing = map.calcDropPos(aim, aim);
            if (landing == null) {
                continue;
            }
            if (landing.x >= area.x && landing.x <= area.x + area.width
                    && landing.y >= area.y && landing.y <= area.y + area.height) {
                return landing;
            }
        }
        log.warn("[nvshen] drop-aim-none-inside bot={} area={} aims={}",
                bot.getId(), area, aims);
        return null;
    }

    private static boolean reclaimStrayDrop(Character bot, MapleMap map, int itemId, Point near) {
        if (near == null || bot.getPosition() == null) {
            return false;
        }
        long deadline = System.currentTimeMillis() + 6_000L;
        while (System.currentTimeMillis() < deadline) {
            MapItem target = findStrayItem(map, itemId, near);
            if (target == null) {
                return false;
            }
            Point tp = target.getPosition();
            Point bp = bot.getPosition();
            if (tp == null || bp == null) {
                return false;
            }
            if (Math.abs(tp.x - bp.x) <= OrbisPqPlan.PICKUP_REACH_X
                    && Math.abs(tp.y - bp.y) <= OrbisPqPlan.PICKUP_REACH_Y) {
                int before = bot.getItemQuantity(itemId, false);
                try {
                    bot.pickupItem(target);
                } catch (Throwable t) {
                    log.warn("[nvshen] reclaim-pickup-failed bot={} item={} err={}",
                            bot.getId(), itemId, t.toString());
                    return false;
                }
                if (bot.getItemQuantity(itemId, false) > before) {
                    log.info("[nvshen] reclaim-ok bot={} item={}", bot.getId(), itemId);
                    return true;
                }
                return false;
            }
            GCMovement.move(bot, tp.x, tp.y);
            if (!sleepQuiet(150L)) {
                return false;
            }
        }
        return false;
    }

    private static MapItem findDropOnMap(MapleMap map, int itemId, Point aim) {
        MapItem best = null;
        int bestDist = Integer.MAX_VALUE;
        for (MapObject o : map.getMapObjectsInRange(new Point(0, 0), Double.POSITIVE_INFINITY,
                List.of(MapObjectType.ITEM))) {
            if (!(o instanceof MapItem item) || item.getItem() == null
                    || item.getItem().getItemId() != itemId) {
                continue;
            }
            Point p = item.getPosition();
            if (p == null) {
                continue;
            }
            int dist = aim == null ? 0 : Math.abs(p.x - aim.x) + Math.abs(p.y - aim.y);
            if (dist < bestDist) {
                bestDist = dist;
                best = item;
            }
        }
        return best;
    }

    private static MapItem findStrayItem(MapleMap map, int itemId, Point near) {
        MapItem best = null;
        int bestDist = Integer.MAX_VALUE;
        for (MapObject o : map.getMapObjectsInRange(near, RECLAIM_SCAN_RADIUS_PX,
                List.of(MapObjectType.ITEM))) {
            if (!(o instanceof MapItem item) || item.getItem() == null
                    || item.getItem().getItemId() != itemId) {
                continue;
            }
            Point p = item.getPosition();
            if (p == null) {
                continue;
            }
            int dist = Math.abs(p.x - near.x) + Math.abs(p.y - near.y);
            if (dist < bestDist) {
                bestDist = dist;
                best = item;
            }
        }
        return best;
    }

    private static boolean withinStand(Character bot, Rectangle area) {
        Point bp = bot.getPosition();
        if (bp == null || area == null) {
            return false;
        }
        int slack = OrbisPqPlan.DROP_STAND_SLACK_PX;
        return bp.x >= area.x - slack && bp.x <= area.x + area.width + slack
                && bp.y >= area.y - slack && bp.y <= area.y + area.height + slack;
    }

    private static boolean waitStable(Character bot, long deadline) {
        long stableDeadline = Math.min(deadline,
                System.currentTimeMillis() + OrbisPqPlan.DROP_STABLE_BUDGET_MS);
        long stableSince = -1L;
        while (System.currentTimeMillis() < stableDeadline) {
            if (GCMovement.isStableForAttack(bot)) {
                if (stableSince < 0L) {
                    stableSince = System.currentTimeMillis();
                }
                if (System.currentTimeMillis() - stableSince >= OrbisPqPlan.DROP_STABLE_HOLD_MS) {
                    return true;
                }
            } else {
                stableSince = -1L;
            }
            if (!sleepQuiet(50L)) {
                return false;
            }
        }
        return false;
    }

    private static boolean sleepQuiet(long ms) {
        try {
            Thread.sleep(ms);
            return true;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        }
    }
}
