package org.gms.soloMapling.ArtificialPlayer.BotTypes.HPQ;

import java.awt.Point;
import java.awt.Rectangle;

import org.gms.client.Character;
import org.gms.client.inventory.Item;
import org.gms.server.maps.MapleMap;
import org.gms.server.maps.Reactor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.gms.soloMapling.ArtificialPlayer.GCMoveSystem.BotMovementState;
import org.gms.soloMapling.ArtificialPlayer.GCMoveSystem.GCMovement;

public final class HenesysFlowerSeeder {

    private static final Logger log = LoggerFactory.getLogger(HenesysFlowerSeeder.class);

    private static final int DROP_BELOW_Y = 0;

    private static final long ACT_POLL_BUDGET_MS = HenesysPqPlan.FLOWER_ACT_BUDGET_MS;

    private static final long ACT_POLL_INTERVAL_MS = 200L;

    private static final long STABLE_WAIT_BUDGET_MS = 5_000L;

    private static final long STABLE_POLL_INTERVAL_MS = 50L;

    private static final long STABLE_HOLD_MS = 500L;

    private static final int FLOWER_STAND_SLACK_PX = 12;

    private static final long ARRIVE_WAIT_BUDGET_MS = 4_000L;

    private HenesysFlowerSeeder() {
    }

    private static Point standPointFor(Rectangle area) {
        return new Point(area.x + area.width / 2, area.y + area.height / 2);
    }

    private static boolean withinFlowerStand(Character bot, Rectangle area) {
        if (bot == null || bot.getPosition() == null || area == null) {
            return false;
        }
        Point bp = bot.getPosition();
        return bp.x >= area.x - FLOWER_STAND_SLACK_PX
                && bp.x <= area.x + area.width + FLOWER_STAND_SLACK_PX
                && bp.y >= area.y - FLOWER_STAND_SLACK_PX
                && bp.y <= area.y + area.height + FLOWER_STAND_SLACK_PX;
    }

    public static boolean dropSeedAtFlower(Character bot, MapleMap map, Reactor flower,
                                           int seedItemId) {
        if (bot == null || map == null || flower == null) {
            return false;
        }
        int oid = flower.getObjectId();
        int stateBefore = flower.getState();
        if (stateBefore != HenesysPqPlan.FLOWER_STATE_EMPTY) {
            log.info("[henesy] flower-already-active bot={} oid={} state={}", bot.getId(), oid, stateBefore);
            return true;
        }
        Rectangle area = flowerArea(flower);
        if (area == null) {
            log.warn("[henesy] flower {} has no item-trigger area", flower.getName());
            return false;
        }
        Point dropPos = new Point(area.x + area.width / 2, area.y + area.height + DROP_BELOW_Y);

        if (bot.getItemQuantity(seedItemId, false) <= 0) {
            log.warn("[henesy] bot {} has no seed {} to drop at flower {}", bot.getId(), seedItemId, flower.getName());
            return false;
        }

        long stableDeadline = System.currentTimeMillis() + STABLE_WAIT_BUDGET_MS;
        long stableSince = -1L;
        while (true) {
            if (GCMovement.isStableForAttack(bot)) {
                if (stableSince < 0L) {
                    stableSince = System.currentTimeMillis();
                }
                if (System.currentTimeMillis() - stableSince >= STABLE_HOLD_MS) {
                    break;
                }
            } else {
                stableSince = -1L;
            }
            if (System.currentTimeMillis() >= stableDeadline) {
                BotMovementState st = GCMovement.getState(bot);
                log.info("[henesy] drop-seed-blocked bot={} reason=unstable-timeout inAir={} climbing={} velY={}",
                        bot.getId(),
                        st != null && st.inAir,
                        st != null && st.climbing,
                        String.format("%.2f", GCMovement.velYOf(bot)));
                return false;
            }
            try {
                Thread.sleep(STABLE_POLL_INTERVAL_MS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return false;
            }
        }

        Point stand = standPointFor(area);
        long arriveDeadline = System.currentTimeMillis() + ARRIVE_WAIT_BUDGET_MS;
        while (!withinFlowerStand(bot, area)) {
            if (System.currentTimeMillis() >= arriveDeadline) {
                log.info("[henesy] drop-seed-blocked bot={} reason=not-at-flower pos=({},{}) flowerPos=({},{})",
                        bot.getId(), bot.getPosition().x, bot.getPosition().y, stand.x, stand.y);
                return false;
            }
            GCMovement.move(bot, stand.x, stand.y);
            try {
                Thread.sleep(STABLE_POLL_INTERVAL_MS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return false;
            }
        }

        log.info("[henesy] drop-seed-check bot={} flower={} stable=true velY={} pos=({},{})",
                bot.getId(), flower.getName(),
                String.format("%.2f", GCMovement.velYOf(bot)),
                bot.getPosition().x, bot.getPosition().y);

        log.info("[henesy] drop-seed bot={} oid={} flower={} seed={} dropPos=({},{}) stateBefore={}",
                bot.getId(), oid, flower.getName(), seedItemId, dropPos.x, dropPos.y, stateBefore);

        map.spawnItemDrop(bot, bot,
                new Item(seedItemId, (short) 0, (short) 1), dropPos, false, false);

        long deadline = System.currentTimeMillis() + ACT_POLL_BUDGET_MS;
        while (System.currentTimeMillis() < deadline) {
            if (!bot.isAlive() || bot.getMap() == null || !bot.getMap().equals(map)) {
                return false;
            }
            Reactor live = map.getReactorByOid(oid);
            int stateNow = live == null ? -1 : live.getState();
            if (stateNow != stateBefore) {
                log.info("[henesy] flower-activated bot={} oid={} state={} stateBefore={}",
                        bot.getId(), oid, stateNow, stateBefore);
                return true;
            }
            try {
                Thread.sleep(ACT_POLL_INTERVAL_MS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return false;
            }
        }
        Reactor live = map.getReactorByOid(oid);
        int stateNow = live == null ? -1 : live.getState();
        log.warn("[henesy] flower-act-timeout bot={} oid={} seed={} state={} stateBefore={}",
                bot.getId(), oid, seedItemId, stateNow, stateBefore);
        return false;
    }

    public static Rectangle flowerArea(Reactor reactor) {
        if (reactor == null || reactor.getStats() == null) {
            return null;
        }
        Point tl = reactor.getStats().getTL();
        Point br = reactor.getStats().getBR();
        if (tl == null || br == null) {
            return null;
        }
        Point pos = reactor.getPosition();
        return new Rectangle(pos.x + tl.x, pos.y + tl.y, br.x - tl.x, br.y - tl.y);
    }
}