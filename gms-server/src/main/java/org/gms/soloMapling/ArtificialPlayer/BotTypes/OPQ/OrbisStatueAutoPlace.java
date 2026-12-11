package org.gms.soloMapling.ArtificialPlayer.BotTypes.OPQ;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import org.gms.client.Character;
import org.gms.client.Client;
import org.gms.client.inventory.InventoryType;
import org.gms.client.inventory.manipulator.InventoryManipulator;
import org.gms.scripting.event.EventInstanceManager;
import org.gms.server.maps.MapleMap;
import org.gms.server.maps.Reactor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.gms.soloMapling.server.ExecutorServiceManager;

public final class OrbisStatueAutoPlace {
    private static final Logger log = LoggerFactory.getLogger(OrbisStatueAutoPlace.class);

    private static final AtomicReference<Context> PENDING = new AtomicReference<>();

    private record Context(EventInstanceManager eim, Character caller) {
    }

    private OrbisStatueAutoPlace() {
    }

    public static boolean hasAllFragments(Character caller) {
        if (caller == null) {
            return false;
        }
        for (int frag : OrbisPqPlan.FRAGMENTS) {
            if (caller.getItemQuantity(frag, false) <= 0) {
                return false;
            }
        }
        return true;
    }

    public static boolean isPending(EventInstanceManager eim) {
        Context current = PENDING.get();
        return current != null && current.eim() == eim;
    }

    public static boolean tryAutoPlace(EventInstanceManager eim, Character caller) {
        if (!ready(eim, caller) || !hasAllFragments(caller)) {
            return false;
        }
        Context mine = new Context(eim, caller);
        if (!PENDING.compareAndSet(null, mine)) {
            return false;
        }
        if (!consumeFragments(caller)) {
            PENDING.compareAndSet(mine, null);
            return false;
        }
        ExecutorServiceManager.runAsync(() -> {
            try {
                Thread.sleep(OrbisPqPlan.STATUE_AUTOPLACE_DELAY_MS);
            } catch (InterruptedException ie) {
                Thread.currentThread().interrupt();
                PENDING.compareAndSet(mine, null);
                return;
            }
            PENDING.compareAndSet(mine, null);
            if (!placeAllScars(mine)) {
                return;
            }
            try {
                Thread.sleep(OrbisPqPlan.SCAR_PLACE_ANIM_MS);
            } catch (InterruptedException ie) {
                Thread.currentThread().interrupt();
                return;
            }
            warpToGarden(mine);
        });
        return true;
    }

    private static boolean consumeFragments(Character caller) {
        List<Integer> consumed = new ArrayList<>(OrbisPqPlan.FRAGMENTS.size());
        for (int frag : OrbisPqPlan.FRAGMENTS) {
            int before = caller.getItemQuantity(frag, false);
            if (before <= 0) {
                rollback(caller, consumed);
                log.info("[nvshen] statue-autoplace consume-failed caller={} item={} reason=vanished",
                        caller.getId(), frag);
                return false;
            }
            try {
                InventoryManipulator.removeById(caller.getClient(), InventoryType.ETC, frag, 1, false, false);
            } catch (RuntimeException ignored) {
            }
            int removed = before - caller.getItemQuantity(frag, false);
            if (removed != 1) {
                if (removed > 0) {
                    InventoryManipulator.addById(caller.getClient(), frag, (short) removed);
                }
                rollback(caller, consumed);
                log.info("[nvshen] statue-autoplace consume-mismatch caller={} item={} removed={}",
                        caller.getId(), frag, removed);
                return false;
            }
            consumed.add(frag);
        }
        return true;
    }

    private static void rollback(Character caller, List<Integer> consumed) {
        for (int frag : consumed) {
            try {
                InventoryManipulator.addById(caller.getClient(), frag, (short) 1);
            } catch (RuntimeException ex) {
                log.warn("[nvshen] statue-autoplace rollback-failed caller={} item={} err={}",
                        caller.getId(), frag, ex.toString());
            }
        }
    }

    private static boolean placeAllScars(Context ctx) {
        EventInstanceManager eim = ctx.eim();
        if (eim == null || eim.isEventDisposed()) {
            return false;
        }
        MapleMap tower = eim.getMapInstance(OrbisPqPlan.MAP_TOWER);
        if (tower == null) {
            log.info("[nvshen] statue-autoplace skipped reason=no-tower-instance caller={}",
                    ctx.caller() == null ? -1 : ctx.caller().getId());
            return false;
        }
        Character caller = ctx.caller();
        Client client = caller == null ? null : caller.getClient();
        int placed = 0;
        int forced = 0;
        for (String name : OrbisTowerPlan.SCAR_REACTOR_NAMES) {
            Reactor scar = tower.getReactorByName(name);
            if (scar == null) {
                log.info("[nvshen] statue-autoplace missing-scar name={}", name);
                continue;
            }
            if (scar.getState() >= 1) {
                continue;
            }
            if (client != null) {
                scar.hitReactor(client);
            }
            if (scar.getState() < 1) {
                scar.forceHitReactor((byte) 1);
                forced++;
            }
            placed++;
        }
        log.info("[nvshen] statue-autoplace done caller={} map={} placed={} forced={} delay={}ms",
                caller == null ? -1 : caller.getId(), OrbisPqPlan.MAP_TOWER, placed, forced,
                OrbisPqPlan.STATUE_AUTOPLACE_DELAY_MS);
        return true;
    }

    private static void warpToGarden(Context ctx) {
        EventInstanceManager eim = ctx.eim();
        if (eim == null || eim.isEventDisposed()) {
            return;
        }
        Character caller = ctx.caller();
        if (caller == null || caller.getMapId() != OrbisPqPlan.MAP_TOWER) {
            log.info("[nvshen] statue-garden-warp skipped reason=caller-left caller={}",
                    caller == null ? -1 : caller.getId());
            return;
        }
        if (eim.getIntProperty(OrbisPqPlan.PROP_STG7) != -1) {
            log.info("[nvshen] statue-garden-warp skipped reason=stg7-advanced caller={} stg7={}",
                    caller.getId(), eim.getIntProperty(OrbisPqPlan.PROP_STG7));
            return;
        }
        eim.warpEventTeam(OrbisPqPlan.MAP_GARDEN);
        log.info("[nvshen] statue-garden-warp done caller={} from={} to={}",
                caller.getId(), OrbisPqPlan.MAP_TOWER, OrbisPqPlan.MAP_GARDEN);
    }

    private static boolean ready(EventInstanceManager eim, Character caller) {
        if (eim == null || eim.isEventDisposed()) {
            return false;
        }
        if (caller == null || caller.getMapId() != OrbisPqPlan.MAP_TOWER) {
            return false;
        }
        return eim.getMapInstance(OrbisPqPlan.MAP_TOWER) != null;
    }
}
