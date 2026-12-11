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

public final class OrbisStage4Task {

    private static final org.slf4j.Logger log = org.slf4j.LoggerFactory.getLogger(OrbisStage4Task.class);

    static void musicPhase(EventInstanceManager eim, Character leader, List<Character> workers,
                                   BotTaskMode.Lease lease, long deadline) throws InterruptedException {
        MapleMap map = leader.getMap();
        OrbisPqTask.arm(workers, List.of(todayLp()));
        int boxFails = 0;
        while (OrbisPqTask.canContinueHere(eim, leader, map, deadline, lease)
                && leader.getMapId() == OrbisPqPlan.MAP_MUSIC) {
            int stg3 = eim.getIntProperty(OrbisStage4Plan.PROP_STG3);
            if (stg3 == 0) {
                OrbisPqTask.remindLeader(eim, leader, "music-ready",
                        "@nvshen 唱片已放对——地上刷出宝箱了！请队长攻击宝箱（stone3）取出第三块雕像碎片！");
                OrbisPqTask.nap(800L, eim);
                continue;
            }
            if (stg3 == 1 || stg3 == 2) {
                OrbisPqTask.remindLeader(eim, leader, "music-chest",
                        "@nvshen 请队长攻击宝箱（stone3）取出第三块雕像碎片，带到中央塔放上雕像底座！");
                OrbisPqTask.nap(800L, eim);
                continue;
            }
            int today = todayLp();
            // 机器人是「跟着队长走门」进来的：一进房就要把跟随摘掉，然后各自去处理今天的箱子。
            // 不摘的话 50ms 跟随驱动会一直把人拽回队长身边，箱子永远没人打。
            releaseMusicFollows(workers, map);
            if (leader.getItemQuantity(today, false) > 0) {
                OrbisPqTask.remindLeader(eim, leader, "music-speaker",
                        "@nvshen 今天的唱片已在你背包——请把它丢到扬声器上，宝箱（stone3）就会出现！");
                OrbisPqTask.nap(800L, eim);
                continue;
            }
            Character holder = OrbisPqTask.firstWithItems(workers, map, today, 1);
            if (holder != null) {
                if (handMusicLpToLeader(leader, holder, map, today, deadline, lease)) {
                    OrbisPqTask.noticeLeader(leader,
                            "[女神之塔] 第4关·音乐房：机器人已把今天的唱片交给你，请丢到扬声器上。");
                }
                OrbisPqTask.nap(600L, eim);
                continue;
            }
            Reactor box = correctMusicBox(map);
            // box == null 表示箱子已经破了：唱片可能还躺在地上，照样让机器人去捡、捡到就交给队长。
            int worked = runMusicRound(leader, workers, map, box, today, deadline, lease);
            if (worked > 0) {
                boxFails = 0;
            } else if (++boxFails >= 4) {
                OrbisPqTask.remindLeader(eim, leader, "music-box-blocked",
                        box == null
                                ? "@nvshen 今天的箱子已破，但机器人没捡到唱片——请队长确认地上是否有唱片，"
                                        + "或手动取走当天那张 LP。"
                                : "@nvshen 机器人已找到今天的箱子（" + box.getName()
                                        + "）但连续打不动/走不到——请队长靠近协助破箱。");
            }
            OrbisPqTask.nap(600L, eim);
        }
    }

    /**
     * 摘掉「跟队长过来」的跟随会话。
     *
     * <p>{@link GCMovement#stop} 在任务租约内不会取消跟随（给跨图赶路口子），而音乐房要的是
     * 「各自去打箱子」，跟着队长只会全员贴着队长站着。幂等：只有仍在跟随才调取消。
     */
    private static void releaseMusicFollows(List<Character> workers, MapleMap map) {
        for (Character bot : OrbisPqTask.aliveOnMap(workers, map)) {
            if (GCMovement.isFollowing(bot)) {
                GCMovement.cancelFollow(bot);
            }
        }
    }

    /** 今天该打的那个箱子（当天星期几对应一台播放器箱），已破/不存在返回 null。 */
    private static Reactor correctMusicBox(MapleMap map) {
        int boxId = OrbisPqPlan.lpBoxForWeekday(OrbisPqPlan.todayLpDay());
        Reactor box = map.getReactorById(boxId);
        if (box == null || !box.isActive()
                || box.getState() >= OrbisPqPlan.LP_BOX_TERMINAL_STATE
                || box.getPosition() == null) {
            return null;
        }
        return box;
    }

    /**
     * 一轮「自己找箱」：在场机器人各自走过去打今天的箱子，破箱后捡地上的当天唱片，
     * 谁先拿到谁交给队长（其余人看到队长已有唱片就收手）。
     *
     * @return 本轮真正干到活的机器人数量（0 表示全员卡住/走不到）
     */
    private static int runMusicRound(Character leader, List<Character> workers, MapleMap map,
                                     Reactor box, int today, long deadline, BotTaskMode.Lease lease)
            throws InterruptedException {
        List<Character> pool = OrbisPqTask.aliveOnMap(workers, map);
        if (pool.isEmpty()) {
            return 0;
        }
        Map<Integer, Integer> dropClaims = new ConcurrentHashMap<>();
        List<Future<Boolean>> futures = new ArrayList<>();
        for (Character bot : pool) {
            futures.add(ExecutorServiceManager.getVirtualThreadExecutorService()
                    .submit(() -> musicWorker(leader, bot, map, box, today, workers, dropClaims,
                            deadline, lease)));
        }
        int worked = 0;
        for (Future<Boolean> future : futures) {
            try {
                if (future.get()) {
                    worked++;
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return worked;
            } catch (ExecutionException e) {
                log.warn("[nvshen] music-worker failed err={}", e.getCause());
            }
        }
        return worked;
    }

    private static boolean musicWorker(Character leader, Character bot, MapleMap map, Reactor box,
                                       int today, List<Character> workers,
                                       Map<Integer, Integer> dropClaims, long deadline,
                                       BotTaskMode.Lease lease) {
        if (bot == null || !bot.isAlive() || bot.getMap() != map) {
            return false;
        }
        boolean worked = false;
        if (bot.getItemQuantity(today, false) > 0) {
            return handMusicLpToLeader(leader, bot, map, today, deadline, lease);
        }
        if (leader.getItemQuantity(today, false) > 0) {
            return false;
        }
        if (box != null && box.isActive() && box.getState() < OrbisPqPlan.LP_BOX_TERMINAL_STATE) {
            long approachDeadline = Math.min(deadline, System.currentTimeMillis() + 12_000L);
            if (!OrbisPqTask.approachAndStabilizeReactor(bot, box.getPosition(), approachDeadline)) {
                log.info("[nvshen] music-box-unreached bot={} box={} pos={}",
                        bot.getId(), box.getId(), bot.getPosition());
                return false;
            }
            if (!OrbisPqTask.awaitStandStill(bot, OrbisPqPlan.ACT_STAND_STILL_MS,
                    Math.min(deadline, System.currentTimeMillis() + 5_000L))) {
                log.info("[nvshen] music-box-standstill-failed bot={} box={}",
                        bot.getId(), box.getId());
            } else {
                OrbisPqTask.hitReactorUntilDead(bot, map, box,
                        OrbisPqPlan.LP_BOX_TERMINAL_STATE, OrbisPqPlan.LP_BOX_MAX_HITS,
                        () -> leader.getItemQuantity(today, false) <= 0);
                worked = true;
                log.info("[nvshen] music-box-hit bot={} box={} state={} active={}",
                        bot.getId(), box.getId(), box.getState(), box.isActive());
            }
        }
        long pickupDeadline = Math.min(deadline, System.currentTimeMillis() + 10_000L);
        while (System.currentTimeMillis() < pickupDeadline
                && bot.isAlive() && bot.getMap() == map
                && leader.getItemQuantity(today, false) <= 0) {
            if (bot.getItemQuantity(today, false) > 0) {
                return handMusicLpToLeader(leader, bot, map, today, deadline, lease) || worked;
            }
            OrbisPqTask.priorityPickup(bot, map, today, dropClaims, workers);
            if (!OrbisPqTask.sleepQuiet(OrbisPqPlan.CLOUD_LOOT_POLL_MS)) {
                break;
            }
        }
        if (bot.getItemQuantity(today, false) > 0) {
            return handMusicLpToLeader(leader, bot, map, today, deadline, lease) || worked;
        }
        return worked;
    }

    /** 把当天唱片交接给队长（走位 + 交易 + 喊话），队长背包确实多了才算成功。 */
    private static boolean handMusicLpToLeader(Character leader, Character bot, MapleMap map,
                                               int today, long deadline, BotTaskMode.Lease lease) {
        if (leader == null || bot == null) {
            return false;
        }
        int before = leader.getItemQuantity(today, false);
        OrbisPqTask.handoffToLeader(leader, bot, map, today, deadline, lease);
        int gained = leader.getItemQuantity(today, false) - before;
        if (gained <= 0) {
            log.info("[nvshen] music-lp-handoff-retry bot={} lp={} held={} pos={} leaderPos={}",
                    bot.getId(), today, bot.getItemQuantity(today, false),
                    bot.getPosition(), leader.getPosition());
            return false;
        }
        log.info("[nvshen] music-lp-handoff bot={} lp={} gained={} leaderHeld={}",
                bot.getId(), today, gained, leader.getItemQuantity(today, false));
        PartyTaskMessage.speakAsBot(bot, "nvshen",
                "队长，今天的唱片给你！丢到扬声器上就能开箱。");
        return true;
    }

    private static int todayLp() {
        int day = java.util.Calendar.getInstance().get(java.util.Calendar.DAY_OF_WEEK) - 1;
        return OrbisStage4Plan.lpForWeekday(day);
    }}
