package org.gms.soloMapling.ArtificialPlayer.BotTypes.OPQ;

import java.awt.Point;
import java.util.concurrent.atomic.AtomicReference;

import org.gms.client.Character;
import org.gms.scripting.event.EventInstanceManager;
import org.gms.scripting.npc.NPCScriptManager;
import org.gms.server.maps.MapleMap;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.gms.soloMapling.server.ExecutorServiceManager;

public final class OrbisPqSealedReturn {
    private static final Logger log = LoggerFactory.getLogger(OrbisPqSealedReturn.class);

    private record Context(EventInstanceManager eim, Character caller, int stageMapId, int clearItemId) {
    }

    private static final AtomicReference<Context> PENDING = new AtomicReference<>();

    private OrbisPqSealedReturn() {
    }

    public static boolean arm(EventInstanceManager eim, Character caller) {
        return arm(eim, caller, OrbisPqPlan.MAP_SEALED, OrbisStage5Plan.FRAG_4);
    }

    public static boolean arm(EventInstanceManager eim, Character caller, int stageMapId, int clearItemId) {
        if (!ready(eim, caller, stageMapId, clearItemId)) {
            return false;
        }
        Context mine = new Context(eim, caller, stageMapId, clearItemId);
        if (!PENDING.compareAndSet(null, mine)) {
            Context current = PENDING.get();
            return current != null && current.eim() == eim;
        }
        ExecutorServiceManager.runAsync(() -> {
            try {
                Thread.sleep(OrbisPqPlan.SEALED_RETURN_CONFIRM_TIMEOUT_MS);
            } catch (InterruptedException ie) {
                Thread.currentThread().interrupt();
                return;
            }
            if (!PENDING.compareAndSet(mine, null)) {
                return;
            }
            if (!dialogStillOpen(caller)) {
                return;
            }
            log.info("[nvshen] sealed-return-no-confirm caller={} map={} timeout={}ms（确定包未回，强制关窗并照常回塔）",
                    caller == null ? -1 : caller.getId(), stageMapId,
                    OrbisPqPlan.SEALED_RETURN_CONFIRM_TIMEOUT_MS);
            forceCloseDialog(caller);
            scheduleReturn(mine);
        });
        return true;
    }

    public static void confirm(EventInstanceManager eim, Character caller) {
        Context mine = new Context(eim, caller, 0, 0);
        Context current = PENDING.get();
        if (current == null || current.eim() != eim) {
            return;
        }
        PENDING.compareAndSet(current, null);
        if (!ready(eim, caller, current.stageMapId(), current.clearItemId())) {
            return;
        }
        scheduleReturn(new Context(eim, caller, current.stageMapId(), current.clearItemId()));
    }

    public static boolean autoReturn(EventInstanceManager eim, Character caller, int stageMapId, int clearItemId) {
        if (!ready(eim, caller, stageMapId, clearItemId)) {
            return false;
        }
        log.info("[nvshen] return-auto caller={} stageMap={} clearItem={}（静默返程：不开窗、不等确定）",
                caller == null ? -1 : caller.getId(), stageMapId, clearItemId);
        scheduleReturn(new Context(eim, caller, stageMapId, clearItemId));
        return true;
    }

    private static void scheduleReturn(Context ctx) {
        ExecutorServiceManager.runAsync(() -> {
            try {
                Thread.sleep(OrbisPqPlan.SEALED_RETURN_DELAY_MS);
            } catch (InterruptedException ie) {
                Thread.currentThread().interrupt();
                return;
            }
            returnTeam(ctx);
        });
    }

    private static boolean dialogStillOpen(Character caller) {
        if (caller == null || caller.getClient() == null) {
            return false;
        }
        return caller.getClient().getCM() != null;
    }

    private static void forceCloseDialog(Character caller) {
        if (caller == null || caller.getClient() == null) {
            return;
        }
        NPCScriptManager.getInstance().dispose(caller.getClient());
    }

    private static void returnTeam(Context ctx) {
        EventInstanceManager eim = ctx.eim();
        if (eim == null || eim.isEventDisposed()) {
            return;
        }
        MapleMap tower = eim.getMapInstance(OrbisPqPlan.MAP_TOWER);
        if (tower == null) {
            log.info("[nvshen] sealed-return-to-tower skipped reason=no-tower-instance caller={}",
                    ctx.caller() == null ? -1 : ctx.caller().getId());
            return;
        }
        Point landing = new Point(OrbisPqPlan.SEALED_RETURN_TOWER_X, OrbisPqPlan.SEALED_RETURN_TOWER_Y);
        int moved = 0;
        for (Character member : eim.getPlayers()) {
            if (member == null || !member.isAlive() || member.getMapId() != ctx.stageMapId()) {
                continue;
            }
            member.changeMap(tower, landing);
            moved++;
        }
        log.info("[nvshen] sealed-return-to-tower caller={} map={} foothold={} landing=({},{}) moved={} delay={}ms",
                ctx.caller() == null ? -1 : ctx.caller().getId(), OrbisPqPlan.MAP_TOWER,
                OrbisPqPlan.SEALED_RETURN_TOWER_FOOTHOLD, landing.x, landing.y, moved,
                OrbisPqPlan.SEALED_RETURN_DELAY_MS);
    }

    private static boolean ready(EventInstanceManager eim, Character caller, int stageMapId, int clearItemId) {
        if (eim == null || eim.isEventDisposed()) {
            return false;
        }
        if (caller == null || caller.getMapId() != stageMapId) {
            return false;
        }
        if (caller.getItemQuantity(clearItemId, false) <= 0) {
            return false;
        }
        return eim.getMapInstance(OrbisPqPlan.MAP_TOWER) != null;
    }
}
