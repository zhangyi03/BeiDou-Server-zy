package org.gms.soloMapling.ArtificialPlayer.BotTypes.OPQ;

import java.awt.Point;
import java.awt.Rectangle;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Future;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;
import org.gms.client.Character;
import org.gms.scripting.event.EventInstanceManager;
import org.gms.scripting.npc.NPCConversationManager;
import org.gms.scripting.npc.NPCScriptManager;
import org.gms.server.life.Monster;
import org.gms.server.maps.MapItem;
import org.gms.server.maps.MapObject;
import org.gms.server.maps.MapObjectType;
import org.gms.server.maps.MapleMap;
import org.gms.server.maps.Portal;
import org.gms.soloMapling.ArtificialPlayer.BotTypes.KerningPQ.KpqStageStandingHold;
import org.gms.server.maps.Reactor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.gms.soloMapling.ArtificialPlayer.BotAttackSystem.BotAttackDriver;
import org.gms.soloMapling.ArtificialPlayer.BotCommandsPack.BotAttack;
import org.gms.soloMapling.ArtificialPlayer.BotCommandsPack.DropCommands;
import org.gms.soloMapling.ArtificialPlayer.BotHelpers;
import org.gms.soloMapling.ArtificialPlayer.BotRuntime.BotMapChangeLifecycle;
import org.gms.soloMapling.ArtificialPlayer.BotRuntime.BotTaskMode;
import org.gms.soloMapling.ArtificialPlayer.BotRuntime.PartyTaskMessage;
import org.gms.soloMapling.ArtificialPlayer.BotTypes.LudiPQ.LudiStageTaskSupport;
import org.gms.soloMapling.ArtificialPlayer.GCMoveSystem.BotMovementState;
import org.gms.soloMapling.ArtificialPlayer.GCMoveSystem.GCMovement;
import org.gms.soloMapling.server.ExecutorServiceManager;

public final class OrbisTowerTask {

    private static final org.slf4j.Logger log = org.slf4j.LoggerFactory.getLogger(OrbisTowerTask.class);

    static void towerPhase(EventInstanceManager eim, Character leader, List<Character> workers,
                                   BotTaskMode.Lease lease, long deadline) throws InterruptedException {
        MapleMap map = leader.getMap();
        OrbisPqTask.arm(workers, OrbisPqPlan.FRAGMENTS);
        Map<Integer, Integer> dropClaims = new HashMap<>();
        int minervaFails = 0;
        int scarFails = 0;
        while (OrbisPqTask.canContinueHere(eim, leader, map, deadline, lease)
                && leader.getMapId() == OrbisPqPlan.MAP_TOWER) {
            if (eim.getIntProperty(OrbisPqPlan.PROP_STG8) == 1) {
                OrbisPqTask.nap(800L, eim);
                continue;
            }
            int stg7 = eim.getIntProperty(OrbisPqPlan.PROP_STG7);
            if (stg7 == 1 && statueComplete(map)) {
                Character holder = OrbisPqTask.firstWithItems(workers, map, OrbisPqPlan.LIFE_GRASS, 1);
                Reactor minerva = map.getReactorByName("minerva");
                if (holder != null && minerva != null) {
                    OrbisItemReactorPlacer.PlaceOutcome outcome = OrbisItemReactorPlacer.placeWithRetry(
                            holder, map, minerva, OrbisPqPlan.LIFE_GRASS, 1,
                            () -> eim.getIntProperty(OrbisPqPlan.PROP_STG8) == 1, deadline);
                    log.info("[nvshen] minerva-drop outcome={} bot={} fails={}",
                            outcome, holder.getId(), minervaFails);
                    if (outcome == OrbisItemReactorPlacer.PlaceOutcome.PLACED
                            || outcome == OrbisItemReactorPlacer.PlaceOutcome.ALREADY_DONE) {
                        minervaFails = 0;
                        OrbisPqTask.remindLeader(eim, leader, "minerva-done",
                                "@nvshen 女神已苏醒——请队长与女神对话，随后全队前往通关大厅领奖！");
                    } else {
                        minervaFails = OrbisPqTask.degradeOrRetry(eim, leader, "minerva-drop", minervaFails,
                                "@nvshen 生命草投递受阻，机器人重试中。",
                                "@nvshen 生命草投递连续失败——生命草交给队长，请队长走到女神像(minerva)旁丢下。");
                        if (minervaFails == 0) {
                            OrbisPqTask.handoffToLeader(leader, holder, map, OrbisPqPlan.LIFE_GRASS, deadline, lease);
                        }
                    }
                    OrbisPqTask.nap(600L, eim);
                    continue;
                }
            }
            boolean dropped = false;
            for (int scarId : OrbisTowerPlan.SCAR_REACTOR_IDS) {
                int needItem = OrbisTowerPlan.itemForScar(scarId);
                if (needItem == 0) {
                    continue;
                }
                Reactor scar = OrbisPqTask.reactorById(map, scarId);
                if (scar == null || scar.getState() >= 1) {
                    continue;
                }
                Character holder = OrbisPqTask.firstWithItems(workers, map, needItem, 1);
                if (holder == null) {
                    continue;
                }
                final Reactor s = scar;
                OrbisItemReactorPlacer.PlaceOutcome outcome = OrbisItemReactorPlacer.placeWithRetry(
                        holder, map, s, needItem, 1, () -> s.getState() >= 1, deadline);
                log.info("[nvshen] scar-drop scar={} item={} outcome={} bot={} fails={}",
                        scar.getName(), needItem, outcome, holder.getId(), scarFails);
                if (outcome == OrbisItemReactorPlacer.PlaceOutcome.PLACED
                        || outcome == OrbisItemReactorPlacer.PlaceOutcome.ALREADY_DONE) {
                    scarFails = 0;
                } else {
                    scarFails = OrbisPqTask.degradeOrRetry(eim, leader, "scar-drop", scarFails,
                            "@nvshen 雕像碎片投递受阻，机器人重试中。",
                            "@nvshen 雕像碎片投递连续失败——请队长走到对应雕像底座(scar)旁自行丢下碎片。");
                }
                dropped = true;
                break;
            }
            if (dropped) {
                OrbisPqTask.nap(400L, eim);
                continue;
            }
            if (statueComplete(map) && stg7 == -1) {
                OrbisPqTask.remindLeader(eim, leader, "tower-full",
                        "@nvshen 六块碎片已全部放上雕像——请队长与易克对话，全队将被送往花园！");
            } else if (leaderHoldsAnyFragment(leader)) {
                OrbisPqTask.remindLeader(eim, leader, "tower-leader-has-frag",
                        "@nvshen 碎片在队长背包里——请队长走到雕像底座(scar)旁，把碎片丢下即可放置。");
                OrbisPqTask.nap(800L, eim);
            } else {
                boolean anyWork = false;
                for (Character worker : workers) {
                    if (!worker.isAlive() || worker.getMap() != map) {
                        continue;
                    }
                    for (int frag : OrbisPqPlan.FRAGMENTS) {
                        if (OrbisPqTask.priorityPickup(worker, map, frag, dropClaims, workers)) {
                            anyWork = true;
                            break;
                        }
                    }
                }
                if (!anyWork) {
                    OrbisPqTask.nap(600L, eim);
                }
            }
        }
    }

    private static boolean leaderHoldsAnyFragment(Character leader) {
        if (leader == null) {
            return false;
        }
        for (int frag : OrbisPqPlan.FRAGMENTS) {
            if (leader.getItemQuantity(frag, false) > 0) {
                return true;
            }
        }
        return false;
    }

    private static boolean statueComplete(MapleMap map) {
        for (String name : OrbisTowerPlan.SCAR_REACTOR_NAMES) {
            Reactor scar = map.getReactorByName(name);
            if (scar == null || scar.getState() < 1) {
                return false;
            }
        }
        return true;
    }}
