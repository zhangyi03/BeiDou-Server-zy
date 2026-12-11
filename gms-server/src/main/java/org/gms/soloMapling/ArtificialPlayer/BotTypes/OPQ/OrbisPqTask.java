package org.gms.soloMapling.ArtificialPlayer.BotTypes.OPQ;

import java.awt.Point;
import java.awt.Rectangle;
import java.util.ArrayList;
import java.util.Collection;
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
import org.gms.soloMapling.BotRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.gms.soloMapling.ArtificialPlayer.BotAttackSystem.BotAttackDriver;
import org.gms.soloMapling.ArtificialPlayer.BotCommandsPack.BotAttack;
import org.gms.soloMapling.ArtificialPlayer.BotCommandsPack.DropCommands;
import org.gms.soloMapling.ArtificialPlayer.BotHelpers;
import org.gms.soloMapling.ArtificialPlayer.BotRuntime.BotLogThrottle;
import org.gms.soloMapling.ArtificialPlayer.BotRuntime.BotMapChangeLifecycle;
import org.gms.soloMapling.ArtificialPlayer.BotRuntime.BotTaskMode;
import org.gms.soloMapling.ArtificialPlayer.BotRuntime.PartyTaskMessage;
import org.gms.soloMapling.ArtificialPlayer.BotTypes.LudiPQ.LudiStageTaskSupport;
import org.gms.soloMapling.ArtificialPlayer.GCMoveSystem.BotMovementState;
import org.gms.soloMapling.ArtificialPlayer.GCMoveSystem.GCMovement;
import org.gms.soloMapling.server.ExecutorServiceManager;

public final class OrbisPqTask {

    private static final Logger log = LoggerFactory.getLogger(OrbisPqTask.class);
    private static final Logger diagLog = LoggerFactory.getLogger("soloMapling.ArtificialPlayer.Diag");

    private static final String ACK_LINE = "收到！开始执行@nvshen命令！";

    private static final String LOUNGE_ACK_SUFFIX = "大厅关卡流程偏长，请耐心等待！";

    private static final AtomicBoolean RUNNING = new AtomicBoolean();
    private static volatile ActiveRun activeRun;
    static final Map<Integer, Character> STORAGE_SPEED_BOOSTED = new ConcurrentHashMap<>();

    private static final Map<Integer, Long> PORTAL_AVOID_LOG_AT = new ConcurrentHashMap<>();
    private static final long PORTAL_AVOID_LOG_INTERVAL_MS = 5_000L;

    private static boolean portalAvoidLogDue(int botId) {
        long now = System.currentTimeMillis();
        Long last = PORTAL_AVOID_LOG_AT.get(botId);
        if (last != null && now - last < PORTAL_AVOID_LOG_INTERVAL_MS) {
            return false;
        }
        PORTAL_AVOID_LOG_AT.put(botId, now);
        return true;
    }

    private record ActiveRun(EventInstanceManager eim, Character leader, List<Character> workers,
                            BotTaskMode.Lease lease, int startMapId) {
    }

    private OrbisPqTask() {
    }

    public static void start(Character leader) {
        start(leader, false, true);
    }

    public static boolean startSilently(Character leader) {
        return start(leader, true, true);
    }

    private static boolean start(Character leader, boolean silent) {
        return start(leader, silent, true);
    }

    private static boolean start(Character leader, boolean silent, boolean allowSummon) {
        if (leader == null) {
            return false;
        }
        if (OrbisPqPlan.isCommandDisabledMap(leader.getMapId())) {
            log.info("[nvshen] start ignored map={} leader={}（命令失活图：中央塔 + bonus 子树除奖励房）",
                    leader.getMapId(), leader.getId());
            return false;
        }
        EventInstanceManager eim = leader.getEventInstance();
        if (eim == null || eim.isEventDisposed() || !eim.isEventLeader(leader)
                || !OrbisPqPlan.isInside(leader.getMapId())) {
            startRefused(leader, silent, "@nvshen 需要由女神之塔组队任务中的队长在副本图内执行。");
            return false;
        }
        MapleMap map = leader.getMap();
        List<Character> bots = eventBotsOnMap(map);
        if (leader.getMapId() == OrbisPqPlan.MAP_LOUNGE) {
            for (int roomId : OrbisPqPlan.LOUNGE_ZONE_MAPS) {
                if (roomId != OrbisPqPlan.MAP_LOUNGE) {
                    for (Character bot : eventBotsOnMap(eim.getMapInstance(roomId))) {
                        if (bot.getEventInstance() == eim && !bots.contains(bot)) {
                            bots.add(bot);
                        }
                    }
                }
            }
        }
        if (bots.isEmpty() && allowSummon) {
            // 机器人一关跑完就原地待命，不会自己跨图。这里直接把它们瞬移到队长所在图
            // （changeMapWithinTask 里换图，不会被 resetIfBot 当成越界换图而释放任务租约），
            // 到图后立刻按本图关卡逻辑开跑，不再走「跟随 + 走传送门 + 等待到图」那一套。
            int warped = summonWorkersToLeaderMap(eim, leader);
            if (warped > 0) {
                bots = eventBotsOnMap(map);
                if (leader.getMapId() == OrbisPqPlan.MAP_LOUNGE) {
                    for (int roomId : OrbisPqPlan.LOUNGE_ZONE_MAPS) {
                        if (roomId == OrbisPqPlan.MAP_LOUNGE) {
                            continue;
                        }
                        for (Character bot : eventBotsOnMap(eim.getMapInstance(roomId))) {
                            if (bot.getEventInstance() == eim && !bots.contains(bot)) {
                                bots.add(bot);
                            }
                        }
                    }
                }
                log.info("[nvshen] summon-arrived map={} warped={} bots={}",
                        leader.getMapId(), warped, bots.size());
            }
        }
        if (bots.isEmpty()) {
            startRefused(leader, silent, "@nvshen 需要至少一名在线机器人参与。");
            return false;
        }
        List<Character> workers = List.copyOf(bots.subList(0, Math.min(bots.size(), OrbisPqPlan.MAX_WORKERS)));
        BotTaskMode.Lease lease = BotTaskMode.tryAcquire(workers);
        if (lease == null || !RUNNING.compareAndSet(false, true)) {
            if (lease != null) {
                lease.release(workers);
            }
            startRefused(leader, silent, "@nvshen 正在执行，或机器人被其他任务占用。");
            return false;
        }
        ActiveRun taskRun = new ActiveRun(eim, leader, workers, lease, leader.getMapId());
        activeRun = taskRun;
        PartyTaskMessage.markStageStarted(eim, "nvshen");
        String ackLine = leader.getMapId() == OrbisPqPlan.MAP_LOUNGE
                ? ACK_LINE + LOUNGE_ACK_SUFFIX
                : ACK_LINE;
        PartyTaskMessage.botsAcknowledge(workers, "@nvshen", ackLine);
        if (silent) {
            log.info("[nvshen] auto-start silent workers={} leader={} map={}",
                    workers.size(), leader.getId(), leader.getMapId());
        } else {
            message(leader, "@nvshen 已启动：" + workers.size() + " 台机器人跟随探索女神之塔。");
        }
        ExecutorServiceManager.runAsync(() -> run(eim, leader, workers, lease, taskRun));
        return true;
    }

    private static void startRefused(Character leader, boolean silent, String text) {
        if (silent) {
            log.info("[nvshen] auto-start refused: {}", text);
            return;
        }
        message(leader, text);
    }

    /**
     * 把副本内「其它地图」上的空闲机器人直接瞬移到队长所在图。
     *
     * <p>不再用「跟随队长 → GCFollow 检测跨图 → GCTravel 逐跳走传送门」那套：那条链路慢且脆
     * （走不到门口/被拽回来/途中被别处 stop 掉都会卡住），还会让机器人一路贴在队长身边。
     * 现在队长一进新图就把它们传送过来，到图即由本图关卡逻辑接管走位。
     *
     * <p>换图必须包在 {@link BotMapChangeLifecycle#changeMapWithinTask} 里：否则
     * {@code BotMapChangeLifecycle.resetIfBot} 会把「非预期换图」当成越界，直接释放任务租约。
     *
     * <p>幂等：已在队长图的跳过，所以每轮自动启动时无脑调一次也没问题。
     *
     * @return 本次成功瞬移到队长图的机器人数量
     */
    public static int summonWorkersToLeaderMap(EventInstanceManager eim, Character leader) {
        if (eim == null || leader == null || eim.isEventDisposed()) {
            return 0;
        }
        MapleMap targetMap = leader.getMap();
        if (targetMap == null || !OrbisPqPlan.isInside(targetMap.getId())) {
            return 0;
        }
        int warped = 0;
        for (Character chr : eim.getPlayers()) {
            if (chr == null || chr.getId() == leader.getId()) {
                continue;
            }
            if (!BotHelpers.isBot(chr) || !chr.isAlive()) {
                continue;
            }
            if (chr.getEventInstance() != eim || !OrbisPqPlan.isInside(chr.getMapId())) {
                continue;
            }
            if (chr.getMap() == targetMap || BotTaskMode.isActive(chr)) {
                continue;
            }
            if (warpWorkerTo(chr, eim, targetMap)) {
                warped++;
            }
        }
        if (warped > 0) {
            log.info("[nvshen] summon-workers warp count={} leader={} map={}",
                    warped, leader.getId(), targetMap.getId());
        }
        return warped;
    }

    /**
     * 任务内单台瞬移：换图 → 摘跟随 → 落地待命。调用方必须持有任务租约或本就在召唤阶段。
     *
     * @return 是否成功落到目标图
     */
    private static boolean warpWorkerTo(Character worker, EventInstanceManager eim, MapleMap targetMap) {
        if (worker == null || eim == null || targetMap == null
                || !worker.isAlive() || worker.getEventInstance() != eim) {
            return false;
        }
        if (worker.getMap() == targetMap) {
            GCMovement.cancelFollow(worker);
            GCMovement.stop(worker);
            return false;
        }
        try {
            boolean moved = BotMapChangeLifecycle.changeMapWithinTask(worker, eim, targetMap,
                    () -> worker.changeMap(targetMap));
            if (!moved) {
                log.info("[nvshen] warp-failed bot={} from={} to={}",
                        worker.getId(), worker.getMapId(), targetMap.getId());
                return false;
            }
        } catch (RuntimeException warpError) {
            log.warn("[nvshen] warp-error bot={} to={} err={}",
                    worker.getId(), targetMap.getId(), warpError.toString());
            return false;
        }
        // 换图前可能还挂着「赶路用」的跟随；到图后必须摘干净，
        // 否则 50ms 驱动会继续把机器人往队长身上拽，关卡站位全被带偏。
        GCMovement.cancelFollow(worker);
        GCMovement.stop(worker);
        return true;
    }

    /**
     * 撤销本副本内机器人身上「只为赶路」的跟随（放弃本关自动启动时收尾用）。
     * 正在执行任务的机器人（{@link BotTaskMode#isActive}）不动，避免误伤任务内的跟随。
     */
    public static void releaseSummonedFollows(EventInstanceManager eim) {
        if (eim == null) {
            return;
        }
        try {
            for (Character chr : eim.getPlayers()) {
                if (chr == null || !BotHelpers.isBot(chr) || BotTaskMode.isActive(chr)) {
                    continue;
                }
                if (GCMovement.isFollowing(chr)) {
                    GCMovement.cancelFollow(chr);
                    GCMovement.stop(chr);
                }
            }
        } catch (Throwable ignored) {
        }
    }

    public static void abortForEventExit(EventInstanceManager eim) {
        ActiveRun taskRun = activeRun;
        if (taskRun != null && taskRun.eim() == eim && activeRun == taskRun) {
            clearWayupNativeStats(taskRun.workers());
            clearLoungeJumpBoost(taskRun.workers());
            clearStorageSpeedBoost(taskRun.workers());
            taskRun.lease().release(taskRun.workers());
            activeRun = null;
            RUNNING.set(false);
            log.info("[nvshen] abort-for-event-exit workers={}",
                    taskRun.workers().stream().map(Character::getId).toList());
            // 事件被强制收尾（end/dispose/解散）时玩家名单里没有机器人，
            // 这里顺手把它们送回大厅，别留在副本图里干等。
            int returned = returnBotsToLobby(eim, taskRun.workers());
            log.info("[nvshen] abort-for-event-exit bots->lobby n={}", returned);
        }
    }

    /**
     * 兜底收尾：扫全服机器人，凡还停在女神之塔副本地图里的，一律送回大厅。
     *
     * <p>机器人不在 {@code eim.getPlayers()} 名单里（从未 registerPlayer），所以
     * {@code end(eim)} / {@code playerExit} 都碰不到它们；队伍解散、任务已提前收束
     * 这类没有 {@link ActiveRun} 在手的情况下，只能靠这张地图判定把它们捞回来。
     *
     * @return 实际送回大厅的台数
     */
    public static int recallBotsInInstance() {
        return recallBotsInInstance(BotRegistry.all());
    }

    /**
     * 指定名单版本：只处理调用方点名的机器人（如「刚被解散的那支队伍里的机器人」），
     * 不会去动别人副本里的机器人。
     *
     * @return 实际送回大厅的台数
     */
    public static int recallBotsInInstance(Collection<Character> candidates) {
        if (candidates == null || candidates.isEmpty()) {
            return 0;
        }
        List<Character> strays = new ArrayList<>();
        for (Character bot : candidates) {
            if (bot == null || !BotHelpers.isBot(bot)) {
                continue;
            }
            if (OrbisPqPlan.isInside(bot.getMapId())) {
                strays.add(bot);
            }
        }
        if (strays.isEmpty()) {
            return 0;
        }
        int returned = returnBotsToLobby(null, strays);
        log.info("[nvshen] recall-strays found={} returned={}", strays.size(), returned);
        return returned;
    }

    private static List<Character> eventBotsOnMap(MapleMap map) {
        List<Character> result = new ArrayList<>();
        if (map == null) {
            return result;
        }
        for (Character chr : map.getAllPlayers()) {
            if (chr == null || !BotHelpers.isBot(chr)) {
                continue;
            }
            if (chr.isAlive() && !BotTaskMode.isActive(chr)) {
                result.add(chr);
            }
        }
        return result;
    }

    /**
     * 关卡内换图时把机器人搬到队长所在图：直接瞬移，不再「跟随队长走传送门」。
     *
     * <p>机器人一关跑完就原地待命，不会自己跨图（大厅附属房间那套除外）。队长一换图就
     * 立刻把不在本图的机器人 {@code changeMap} 过来，随后由本图关卡逻辑按自己的站位/寻路
     * 自动开跑——保证关卡流程开跑时本图上确实有机器人可用。
     *
     * <p>换图必须包在 {@link BotMapChangeLifecycle#changeMapWithinTask} 里，否则
     * {@code resetIfBot} 会把「非预期换图」当成越界并释放任务租约。到图后摘掉跟随，
     * 免得 50ms 驱动继续把机器人往队长身上拽。
     */
    private static void ensureWorkersOnLeaderMap(EventInstanceManager eim, Character leader,
                                                 List<Character> workers) {
        if (eim == null || leader == null || workers == null || workers.isEmpty()) {
            return;
        }
        MapleMap targetMap = leader.getMap();
        if (targetMap == null) {
            return;
        }
        List<Character> strays = new ArrayList<>();
        for (Character worker : workers) {
            if (worker == null || !worker.isAlive() || worker.getMap() == targetMap) {
                continue;
            }
            if (worker.getEventInstance() != eim) {
                continue;
            }
            strays.add(worker);
        }
        if (strays.isEmpty()) {
            return;
        }
        int warped = 0;
        for (Character stray : strays) {
            if (warpWorkerTo(stray, eim, targetMap)) {
                warped++;
            }
        }
        log.info("[nvshen] relocate workers={} -> map={} (warp={} fail={})",
                strays.size(), targetMap.getId(), warped, strays.size() - warped);
    }

    /**
     * 摘掉残留的「赶路用」跟随，把移动权交回关卡流程。
     *
     * <p>{@link GCMovement#cancelFollow} 现在会同时结束 {@code BotMovementState} 的跟随态，
     * 但跨图召唤时机器人身上可能还留着召唤阶段的 follow 会话；每次队长换图后顺手清一次，
     * 保证关卡自己的 {@code move/approach} 不被 50ms 驱动拽回队长身边。
     */
    private static int releaseFollowsOnMap(List<Character> workers, MapleMap map) {
        if (workers == null || map == null) {
            return 0;
        }
        int released = 0;
        for (Character worker : workers) {
            if (worker == null || !worker.isAlive() || worker.getMap() != map) {
                continue;
            }
            if (GCMovement.isFollowing(worker)) {
                GCMovement.cancelFollow(worker);
                released++;
            }
        }
        return released;
    }

    /**
     * 把仍在副本里的机器人送回大厅（上线时的初始地图 {@link OrbisPqPlan#LOBBY_MAP_ID}）。
     *
     * <p>出任务这条链路只处理真人：{@code OrbisPQ.js} 的 {@code playerExit} 把真人发到出口图
     * 920011200 或直接回大厅，而机器人既不会点 NPC、也不会自己走传送门，于是会一直停在最后
     * 一张副本图（奖励房 920011300），看起来就是「出任务后机器人没回初始地图」。
     *
     * <p>顺序要卡死：先 {@code unregisterPlayer} 摘掉事件成员身份，再换图。反过来的话，
     * 事件超时/解散时的 {@code end(eim)} 仍会把它当队员，按 {@code playerExit} 发到出口图。
     *
     * @return 实际送回大厅的台数
     */
    static int returnBotsToLobby(EventInstanceManager eim, List<Character> bots) {
        if (bots == null || bots.isEmpty()) {
            return 0;
        }
        int returned = 0;
        for (Character bot : bots) {
            if (bot == null || !BotHelpers.isBot(bot)) {
                continue;
            }
            try {
                MapleMap from = bot.getMap();
                MapleMap lobby = from == null ? null
                        : from.getChannelServer().getMapFactory().getMap(OrbisPqPlan.LOBBY_MAP_ID);
                if (lobby == null) {
                    log.warn("[nvshen] return-lobby-skip bot={} reason=no-lobby-map", bot.getId());
                    continue;
                }
                if (eim != null && !eim.isEventDisposed() && bot.getEventInstance() == eim) {
                    eim.unregisterPlayer(bot);
                }
                GCMovement.cancelFollow(bot);
                GCMovement.stop(bot);
                if (from != lobby) {
                    bot.changeMap(lobby, 0);
                }
                if (bot.getMap() == lobby) {
                    returned++;
                } else {
                    log.warn("[nvshen] return-lobby-unfinished bot={} map={}", bot.getId(), bot.getMapId());
                }
            } catch (RuntimeException ex) {
                log.warn("[nvshen] return-lobby failed bot={} err={}", bot.getId(), ex.toString());
            }
        }
        if (returned > 0) {
            log.info("[nvshen] return-lobby workers={} map={}", returned, OrbisPqPlan.LOBBY_MAP_ID);
        }
        return returned;
    }

    private static void run(EventInstanceManager eim, Character leader, List<Character> workers,
                            BotTaskMode.Lease lease, ActiveRun taskRun) {
        long deadline = System.currentTimeMillis() + OrbisPqPlan.TOTAL_TIMEOUT_MS;
        try {
            if (!lease.takeOver(workers)) {
                message(leader, "@nvshen 未能接管机器人，未开启任何流程。");
                return;
            }
            // 手动 @nvshen 重跑时把「队伍已解散」标记清掉，否则后续关卡不会再自动接续。
            eim.setProperty(OrbisPqExitCleanup.PROP_DISBANDED, "0");
            for (Character worker : workers) {
                // 跨图不再靠跟随：任务接管时先把身上残留的跟随摘干净，
                // 移动权完全交给各关卡的 move/approach。
                GCMovement.cancelFollow(worker);
                GCMovement.stop(worker);
            }
            Thread.sleep(OrbisPqPlan.START_STAGGER_MS);

            int lastMap = -1;
            while (canContinue(eim, leader, deadline, lease)) {
                MapleMap leaderMap = leader.getMap();
                if (leaderMap == null) {
                    nap(500L, eim);
                    continue;
                }
                int mapId = leaderMap.getId();
                if (!OrbisPqPlan.isInside(mapId)) {
                    // 队长点 NPC 出任务（或直接走回大厅）后，机器人不会自己走出去：
                    // 不显式送回，它们会一直停在最后一张副本图（通常是奖励房 920011300）。
                    returnBotsToLobby(eim, workers);
                    log.info("[nvshen] leader left instance map={} -> finish (bots->lobby)", mapId);
                    break;
                }
                if (mapId != lastMap) {
                    lastMap = mapId;
                    log.info("[nvshen] map enter map={} stg7={} stg8={} workers={}",
                            mapId, eim.getIntProperty(OrbisPqPlan.PROP_STG7),
                            eim.getIntProperty(OrbisPqPlan.PROP_STG8), workers.size());
                    clearArmed(workers);
                    clearMusicEscortDispatched();
                    // 队长推进到下一关时机器人不会自己跨图：全部瞬移过来，
                    // 否则关卡流程在本图找不到任何可用机器人，只能空转。
                    ensureWorkersOnLeaderMap(eim, leader, workers);
                    // 到图后把残留的跟随摘掉，各关卡自己的走位（走道走门上台、仓库搬箱、
                    // 大厅分房清怪）才不会被驱动拽回队长身边。
                    int releasedFollows = releaseFollowsOnMap(workers, leaderMap);
                    if (releasedFollows > 0) {
                        log.info("[nvshen] release-follow map={} released={}", mapId, releasedFollows);
                    }
                }
                dispatch(eim, leader, workers, lease, deadline, mapId, leaderMap);
                if (eim.isEventDisposed()) {
                    break;
                }
            }
            if (!eim.isEventDisposed() && leader.isAlive()) {
                message(leader, "@nvshen 已收束，机器人已回大厅待命。");
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (IllegalStateException ise) {
            log.info("[nvshen] run ended: {}", ise.getMessage());
        } catch (RuntimeException ex) {
            log.error("[nvshen] run failed", ex);
            message(leader, "@nvshen 执行异常：" + ex.getMessage());
        } finally {
            // 循环可能因 eim 被 dispose（队长点 NPC 出副本触发 end）而直接退出，
            // 走不到上面 !isInside 那条收尾分支；这里统一兜一次，保证机器人都回大厅。
            returnBotsToLobby(eim, workers);
            clearWayupNativeStats(workers);
            clearLoungeJumpBoost(workers);
            clearStorageSpeedBoost(workers);
            disarm(workers);
            if (activeRun != null && activeRun == taskRun) {
                activeRun = null;
                RUNNING.set(false);
            }
            if (lease != null) {
                lease.release(workers);
            }
        }
    }

    private static void dispatch(EventInstanceManager eim, Character leader, List<Character> workers,
                                 BotTaskMode.Lease lease, long deadline, int mapId, MapleMap leaderMap)
            throws InterruptedException {
        if (eim.getIntProperty(OrbisPqPlan.PROP_STG8) == 1 || mapId == OrbisPqPlan.MAP_CLEAR) {
            if (mapId != OrbisPqPlan.MAP_CLEAR && isBonusMap(mapId)) {
                OrbisBonusTask.bonusPhase(eim, leader, workers, lease, deadline);
            } else {
                waitForClear(eim, leader, workers, lease, deadline, mapId);
            }
            return;
        }
        if (eim.getIntProperty(OrbisPqPlan.PROP_STG7) == 1 && mapId == OrbisPqPlan.MAP_TOWER) {
            OrbisTowerTask.towerPhase(eim, leader, workers, lease, deadline);
            return;
        }
        String stageProp = OrbisPqRoute.stageClearPropertyForMap(mapId);
        if (stageProp != null
                && OrbisPqRoute.isStageCleared(stageProp, eim.getIntProperty(stageProp))) {
            log.info("[nvshen] stage-reentry map={} {}={}（本关已通关，仅执行收尾；自动触发不会再排这一关）",
                    mapId, stageProp, eim.getIntProperty(stageProp));
            if (String.valueOf(mapId).equals(
                    eim.getProperty(OrbisPqAutoStart.STAGE_CLEARED_NOTICE_PROPERTY))) {
                eim.setProperty(OrbisPqAutoStart.STAGE_CLEARED_NOTICE_PROPERTY, "-1");
                message(leader, "@nvshen 本关已通关，机器人只做收尾；需重跑请再 @nvshen。");
            }
        }
        switch (mapId) {
            case OrbisPqPlan.MAP_CLOUDS -> OrbisStage1Task.cloudPhase(eim, leader, workers, lease, deadline);
            case OrbisPqPlan.MAP_WALK -> OrbisStage2Task.run(eim, leader, workers, lease, deadline);
            case OrbisPqPlan.MAP_STORAGE -> OrbisStage3Task.storagePhase(eim, leader, workers, lease, deadline);
            case OrbisPqPlan.MAP_MUSIC -> OrbisStage4Task.musicPhase(eim, leader, workers, lease, deadline);
            case OrbisPqPlan.MAP_SEALED -> OrbisStage5Task.sealedPhase(eim, leader, workers, lease, deadline);
            case OrbisPqPlan.MAP_TOWER -> {
                if (towerWorkAvailable(workers, leaderMap)) {
                    OrbisTowerTask.towerPhase(eim, leader, workers, lease, deadline);
                } else {
                    nap(600L, eim);
                }
            }
            case OrbisPqPlan.MAP_GARDEN -> OrbisStage8Task.gardenPhase(eim, leader, workers, lease, deadline);
            case OrbisPqPlan.MAP_WAYUP -> OrbisStage7Task.wayupPhase(eim, leader, workers, lease, deadline);
            default -> {
                if (OrbisPqPlan.LOUNGE_ZONE_MAPS.contains(mapId)) {
                    OrbisStage6Task.loungePhase(eim, leader, workers, lease, deadline);
                } else {
                    nap(600L, eim);
                }
            }
        }
    }

    private static boolean isBonusMap(int mapId) {
        return OrbisPqPlan.JAIL_ZONE_MAPS.contains(mapId)
                || mapId == OrbisPqPlan.MAP_DARK
                || mapId == OrbisPqPlan.MAP_REWARD;
    }

    private static boolean towerWorkAvailable(List<Character> workers, MapleMap map) {
        if (map == null) {
            return false;
        }
        if (firstWithItems(workers, map, OrbisPqPlan.LIFE_GRASS, 1) != null) {
            return true;
        }
        for (int frag : OrbisPqPlan.FRAGMENTS) {
            if (firstWithItems(workers, map, frag, 1) != null) {
                return true;
            }
        }
        return false;
    }












    static Point cloudStandTarget(MapleMap map, Reactor cloud) {
        Point anchor = cloud.getPosition();
        if (map == null || anchor == null) {
            return anchor;
        }
        Point foot = map.getPointBelow(new Point(anchor.x, anchor.y - 20));
        if (foot != null && Math.abs(foot.y - anchor.y) <= 80) {
            return foot;
        }
        return anchor;
    }











    static boolean isReactorDeliveryDrop(MapleMap map, Point pos, int itemId) {
        if (map == null || pos == null) {
            return false;
        }
        for (MapObject o : map.getMapObjectsInRange(new Point(0, 0), Double.POSITIVE_INFINITY,
                List.of(MapObjectType.REACTOR))) {
            if (!(o instanceof Reactor reactor) || reactor.getReactorType() != 100) {
                continue;
            }
            Rectangle area = reactor.getArea();
            if (area != null && area.contains(pos)) {
                return true;
            }
            if (itemId == OrbisPqPlan.CLOUD_PIECE && reactor.getId() == OrbisPqPlan.REACTOR_EAK) {
                Point rp = reactor.getPosition();
                if (rp != null
                        && Math.abs(pos.x - rp.x) <= OrbisPqPlan.CLOUD_EAK_DELIVERY_SAFE_RADIUS_PX
                        && Math.abs(pos.y - rp.y) <= OrbisPqPlan.CLOUD_EAK_DELIVERY_SAFE_RADIUS_PX) {
                    return true;
                }
            }
        }
        return false;
    }



    static Character nearestTo(List<Character> workers, MapleMap map, Point target) {
        if (target == null || workers == null) {
            return null;
        }
        Character best = null;
        int bestDist = Integer.MAX_VALUE;
        for (Character candidate : workers) {
            if (candidate == null || !candidate.isAlive() || candidate.getMap() != map) {
                continue;
            }
            Point cp = candidate.getPosition();
            if (cp == null) {
                continue;
            }
            int dist = Math.abs(target.x - cp.x) + Math.abs(target.y - cp.y);
            if (dist < bestDist) {
                bestDist = dist;
                best = candidate;
            }
        }
        return best;
    }





    static long boundedArriveDeadline(long deadline) {
        return Math.min(deadline, System.currentTimeMillis() + OrbisPqPlan.PICKUP_ARRIVE_BUDGET_MS);
    }




    private static void clearMusicEscortDispatched() {
        OrbisStageGuards.clearEscortDispatch();
    }

    static void launchMusicEscortLegsOnce(EventInstanceManager eim, Character leader,
                                                  Character runner, List<Character> squad,
                                                  MapleMap map, long deadline,
                                                  BotTaskMode.Lease lease) {
        if (!OrbisStageGuards.claimEscortDispatch(runner.getId())) {
            return;
        }
        launchMusicEscortLegs(eim, leader, runner, squad, map, deadline, lease);
    }











    private static void clearLoungeJumpBoost(List<Character> workers) {
        if (workers == null) {
            return;
        }
        for (Character worker : workers) {
            if (worker != null) {
                GCMovement.clearJumpBoost(worker);
            }
        }
    }






















    static Portal findPortalAt(MapleMap map, Point pos) {
        Portal best = null;
        int bestDist = Integer.MAX_VALUE;
        for (Portal portal : map.getPortals()) {
            Point pp = portal.getPosition();
            if (pp == null) {
                continue;
            }
            int dist = Math.abs(pp.x - pos.x) + Math.abs(pp.y - pos.y);
            if (dist < bestDist) {
                bestDist = dist;
                best = portal;
            }
        }
        return bestDist <= 8 ? best : null;
    }

    static List<Point> sameMapDoorPositions(MapleMap map) {
        return GCMovement.sameMapPortalPositions(map);
    }











    static synchronized void clearStorageSpeedBoost(List<Character> workers) {
        if (workers != null) {
            for (Character worker : workers) {
                if (worker != null) {
                    GCMovement.clearSpeedBoost(worker);
                }
            }
        }
        for (Character worker : STORAGE_SPEED_BOOSTED.values()) {
            if (worker != null) {
                GCMovement.clearSpeedBoost(worker);
            }
        }
        STORAGE_SPEED_BOOSTED.clear();
    }




    static boolean awaitStandStill(Character bot, long holdMs, long deadline) {
        long windowDeadline = Math.min(deadline,
                System.currentTimeMillis() + holdMs + 800L);
        Point last = bot.getPosition();
        long stillSince = -1L;
        while (System.currentTimeMillis() < windowDeadline) {
            if (!bot.isAlive() || bot.getMap() == null) {
                return false;
            }
            Point now = bot.getPosition();
            boolean still = now != null && last != null
                    && Math.abs(now.x - last.x) <= 2 && Math.abs(now.y - last.y) <= 2
                    && GCMovement.isStableForAttack(bot);
            if (still) {
                if (stillSince < 0L) {
                    stillSince = System.currentTimeMillis();
                }
                if (System.currentTimeMillis() - stillSince >= holdMs) {
                    return true;
                }
            } else {
                stillSince = -1L;
            }
            last = now;
            if (!sleepQuiet(50L)) {
                return false;
            }
        }
        return false;
    }

    private static void launchMusicEscortLegs(EventInstanceManager eim, Character leader,
                                              Character runner, List<Character> squad,
                                              MapleMap map, long deadline, BotTaskMode.Lease lease) {
        int correctBoxId = OrbisPqPlan.lpBoxForWeekday(OrbisPqPlan.todayLpDay());
        List<Reactor> boxes = new ArrayList<>();
        for (int boxId : OrbisPqPlan.LP_BOX_REACTOR_IDS) {
            if (boxId == correctBoxId) {
                continue;
            }
            Reactor r = map.getReactorById(boxId);
            if (r != null && r.isActive() && r.getState() < OrbisPqPlan.LP_BOX_TERMINAL_STATE
                    && r.getPosition() != null) {
                boxes.add(r);
            }
        }
        if (boxes.isEmpty()) {
            return;
        }
        List<Character> escorts = new ArrayList<>();
        for (Character member : squad) {
            if (member != null && member != runner && member.isAlive() && member.getMap() == map) {
                escorts.add(member);
            }
        }
        if (escorts.isEmpty()) {
            return;
        }
        StringBuilder roster = new StringBuilder();
        Map<Integer, Reactor> claim = new HashMap<>();
        Set<Integer> claimedBoxes = new HashSet<>();
        for (Character escort : escorts) {
            Reactor best = null;
            int bestDist = Integer.MAX_VALUE;
            Point ep = escort.getPosition();
            for (Reactor box : boxes) {
                if (claimedBoxes.contains(box.getId())) {
                    continue;
                }
                Point bp = box.getPosition();
                int dist = ep == null || bp == null ? Integer.MAX_VALUE
                        : Math.abs(bp.x - ep.x) + Math.abs(bp.y - ep.y);
                if (dist < bestDist) {
                    bestDist = dist;
                    best = box;
                }
            }
            if (best != null) {
                claim.put(escort.getId(), best);
                claimedBoxes.add(best.getId());
                roster.append(escort.getId()).append("->").append(best.getId()).append(',');
            }
        }
        log.info("[nvshen] music-escort-launch boxes={} claims={}", boxes.size(), roster);
        for (Character escort : escorts) {
            Reactor box = claim.get(escort.getId());
            if (box == null) {
                continue;
            }
            final Character bot = escort;
            final Reactor target = box;
            ExecutorServiceManager.runAsync(() -> {
                try {
                    if (!approachAndStabilize(bot, target.getPosition(),
                            Math.min(deadline, System.currentTimeMillis() + 12_000L))) {
                        log.info("[nvshen] music-escort-unreached bot={} box={}",
                                bot.getId(), target.getId());
                        return;
                    }
                    if (!awaitStandStill(bot, OrbisPqPlan.ACT_STAND_STILL_MS,
                            Math.min(deadline, System.currentTimeMillis() + 5_000L))) {
                        log.info("[nvshen] music-escort-standstill-failed bot={} box={}",
                                bot.getId(), target.getId());
                        return;
                    }
                    hitReactorUntilDead(bot, map, target,
                            OrbisPqPlan.LP_BOX_TERMINAL_STATE, OrbisPqPlan.LP_BOX_MAX_HITS);
                    log.info("[nvshen] music-escort-done bot={} box={}", bot.getId(), target.getId());
                    followLeaderEscortLeg(bot, leader, map, deadline, lease, "music-escort");
                } catch (RuntimeException escortError) {
                    log.warn("[nvshen] music-escort failed bot={} err={}",
                            bot.getId(), escortError.toString());
                }
            });
        }
    }













    static boolean triggerEventNpcSilent(Character leader, int allowedMapId, String key, String label) {
        if (leader == null || leader.getMapId() != allowedMapId) {
            log.info("[nvshen] {}-npc-skip key={} leader={} map={}（静默代点只在 {} 触发）",
                    label, key, leader == null ? -1 : leader.getId(),
                    leader == null ? -1 : leader.getMapId(), allowedMapId);
            return false;
        }
        long now = System.currentTimeMillis();
        Long last = OrbisStageGuards.npcLastFiredAt(key);
        if (last != null && now - last < OrbisPqPlan.SEALED_NPC_THROTTLE_MS) {
            return false;
        }
        OrbisStageGuards.markNpcFired(key, now);
        try {
            leader.getAbstractPlayerInteraction().openNpcSilent(OrbisPqPlan.SEALED_NPC_ID);
            log.info("[nvshen] {}-npc-trigger-silent key={} leader={} map={}", label, key,
                    leader.getId(), leader.getMapId());
            return true;
        } catch (RuntimeException error) {
            log.info("[nvshen] {}-npc-trigger-silent-failed key={} leader={} err={}",
                    label, key, leader.getId(), error.toString());
            return false;
        }
    }

    static boolean triggerStorageNpcSilent(EventInstanceManager eim, Character leader, String key) {
        return triggerEventNpcSilent(leader, OrbisPqPlan.MAP_STORAGE, key, "storage");
    }

    static void autoReturnOnce(EventInstanceManager eim, Character leader, String gateKey,
                               int stageMapId, int clearItemId) {
        if (leader == null || leader.getMapId() != stageMapId) {
            return;
        }
        if (leader.getItemQuantity(clearItemId, false) <= 0) {
            return;
        }
        if (OrbisReturnGate.armed(gateKey)) {
            return;
        }
        if (!OrbisReturnGate.arm(gateKey)) {
            return;
        }
        if (OrbisPqSealedReturn.autoReturn(eim, leader, stageMapId, clearItemId)) {
            noticeLeader(leader, "[女神之塔] 本关已完成，即将返回中央塔。");
            return;
        }
        OrbisReturnGate.clear(gateKey);
    }

    static void noticeLeader(Character leader, String text) {
        if (leader == null || text == null) {
            return;
        }
        try {
            leader.dropMessage(0, text);
        } catch (RuntimeException error) {
            log.info("[nvshen] notice-failed leader={} err={}",
                    leader.getId(), error.toString());
        }
    }

    static void resetLoungeReturnGate() {
        OrbisReturnGate.clear(OrbisReturnGate.LOUNGE_RETURN);
        OrbisReturnGate.clear(OrbisReturnGate.LOUNGE_SETTLE);
    }

    static void resetStorageReturnGate() {
        OrbisReturnGate.clear(OrbisReturnGate.STORAGE_RETURN);
    }

    static void dispatchLoungeReturnPromptIfPending(EventInstanceManager eim, Character leader) {
        if (leader == null || leader.getMapId() != OrbisPqPlan.MAP_LOUNGE
                || OrbisPqRoute.isStageCleared(eim.getIntProperty(OrbisPqPlan.PROP_STG5))) {
            return;
        }
        if (leader.getItemQuantity(OrbisPqPlan.SMALL_FRAG_LOUNGE, false)
                < OrbisPqPlan.LOUNGE_SMALL_NEEDED) {
            return;
        }
        if (!OrbisReturnGate.armed(OrbisReturnGate.LOUNGE_SETTLE)
                && OrbisReturnGate.arm(OrbisReturnGate.LOUNGE_SETTLE)) {
            triggerEventNpcSilent(leader, OrbisPqPlan.MAP_LOUNGE, "lounge-settle", "lounge");
            log.info("[nvshen] lounge-settle-silent leader={} map={} frag40Held={}"
                            + "（40 个小碎片已齐，静默结算：发第五块碎片但不弹窗）",
                    leader.getId(), OrbisPqPlan.MAP_LOUNGE,
                    leader.getItemQuantity(OrbisPqPlan.SMALL_FRAG_LOUNGE, false));
            noticeLeader(leader, "[女神之塔] 第6关·休息室：已取得第五块雕像碎片。");
        }
        autoReturnOnce(eim, leader, OrbisReturnGate.LOUNGE_RETURN,
                OrbisPqPlan.MAP_LOUNGE, OrbisPqPlan.FRAG_5);
    }

    static void dispatchStorageReturnPromptIfPending(EventInstanceManager eim, Character leader) {
        if (leader == null || leader.getMapId() != OrbisPqPlan.MAP_STORAGE
                || eim.getIntProperty(OrbisPqPlan.PROP_STG2) != 1) {
            return;
        }
        autoReturnOnce(eim, leader, OrbisReturnGate.STORAGE_RETURN,
                OrbisPqPlan.MAP_STORAGE, OrbisPqPlan.FRAG_2);
    }


















    static boolean near(Character bot, int x, int y, int tolX, int tolY) {
        Point p = bot == null ? null : bot.getPosition();
        return p != null && Math.abs(p.x - x) <= tolX && Math.abs(p.y - y) <= tolY;
    }









    static void clearWayupNativeStats(List<Character> workers) {
        if (workers == null) {
            return;
        }
        for (Character worker : workers) {
            if (worker != null) {
                GCMovement.clearMovementSkillsExemption(worker);
            }
        }
    }




















    private static void waitForClear(EventInstanceManager eim, Character leader, List<Character> workers,
                                     BotTaskMode.Lease lease, long deadline, int mapId)
            throws InterruptedException {
        MapleMap map = leader.getMap() != null ? leader.getMap() : eim.getMapInstance(OrbisPqPlan.MAP_TOWER);
        String key;
        String text;
        if (mapId == OrbisPqPlan.MAP_CLEAR || mapId == OrbisPqPlan.MAP_TOWER) {
            key = "clear";
            text = "@nvshen 女神已获救——请队长与女神(2013002)对话领取奖励（女神的羽毛）。";
        } else if (mapId == OrbisPqPlan.MAP_DARK) {
            key = "clear-dark";
            text = "@nvshen 隐藏房间（奖励时间）：清完怪物后与易克对话即可进入奖励房。";
        } else if (mapId == OrbisPqPlan.MAP_REWARD) {
            key = "clear-reward";
            text = "@nvshen 奖励房（奖励时间）：开箱后从出口离开即可。";
        } else if (OrbisPqPlan.JAIL_ZONE_MAPS.contains(mapId)) {
            key = "clear-jail";
            text = "@nvshen 监狱走廊（奖励时间）：翻找宝箱后回中央塔，再与女神对话领奖。";
        } else {
            key = "clear-else";
            text = "@nvshen 女神已获救（奖励时间）——请队长前往通关大厅与女神对话领奖。";
        }
        while (canContinueHere(eim, leader, map, deadline, lease)) {
            remindLeader(eim, leader, key, text);
            nap(1_500L, eim);
        }
    }


    static int degradeOrRetry(EventInstanceManager eim, Character leader, String key,
                                      int fails, String retryText, String degradeText) {
        int next = fails + 1;
        if (next < OrbisPqPlan.STAGE_RETRY_MAX) {
            remindLeader(eim, leader, key + "-retry", retryText);
            return next;
        }
        remindLeader(eim, leader, key + "-degraded", degradeText);
        return 0;
    }

    static void arm(List<Character> workers, List<Integer> itemIds) {
        for (Character worker : workers) {
            if (worker == null || !BotHelpers.isBot(worker)) {
                continue;
            }
            for (int itemId : itemIds) {
                if (itemId <= 0) {
                    continue;
                }
                DropCommands.markPriorityLoot(worker.getId(), itemId);
                DropCommands.allowPartyDropsOf(worker.getId(), itemId);
            }
        }
    }

    static void clearArmed(List<Character> workers) {
        disarm(workers);
    }

    private static void disarm(List<Character> workers) {
        for (Character worker : workers) {
            if (worker == null) {
                continue;
            }
            DropCommands.clearPriorityLoot(worker.getId());
            for (int itemId : OrbisPqPlan.QUEST_ITEMS) {
                DropCommands.revokePartyDropsOf(worker.getId(), itemId);
            }
        }
    }

    private static boolean deliveryGraceExpired(MapItem item, int itemId, List<Character> workers,
                                                MapleMap map) {
        if (!OrbisPqPlan.DELIVERY_GRACE_PROTECTED_ITEMS.contains(itemId)) {
            return false;
        }
        if (firstWithItems(workers, map, itemId, 1) != null) {
            return false;
        }
        return System.currentTimeMillis() - item.getDropTime() >= OrbisPqPlan.DELIVERY_DROP_GRACE_MS;
    }

    static boolean priorityPickup(Character worker, MapleMap map, int itemId,
                                          Map<Integer, Integer> dropClaims, List<Character> workers,
                                          OrbisPqPlan.PlatformLeash leash) {
        Map<Integer, Point> drops = new HashMap<>();
        for (MapObject o : map.getMapObjectsInRange(new Point(0, 0), Double.POSITIVE_INFINITY,
                List.of(MapObjectType.ITEM))) {
            if (o instanceof MapItem item && item.getItem() != null
                    && item.getItem().getItemId() == itemId) {
                Point p = item.getPosition();
                if (p != null && (leash == null || leash.covers(p))
                        && (!isReactorDeliveryDrop(map, p, itemId)
                        || deliveryGraceExpired(item, itemId, workers, map))) {
                    drops.put(item.getObjectId(), p);
                }
            }
        }
        dropClaims.keySet().removeIf(oid -> !drops.containsKey(oid));
        if (drops.isEmpty()) {
            return false;
        }
        Point wp = worker.getPosition();
        if (wp == null) {
            return false;
        }
        List<Point> sameMapDoors = GCMovement.sameMapPortalPositions(worker);
        boolean claimedAny = false;
        for (Map.Entry<Integer, Point> e : drops.entrySet()) {
            Point cp = e.getValue();
            boolean inReachNow = Math.abs(cp.x - wp.x) <= OrbisPqPlan.PICKUP_REACH_X
                    && Math.abs(cp.y - wp.y) <= OrbisPqPlan.PICKUP_REACH_Y;
            Integer owner = dropClaims.get(e.getKey());
            if (inReachNow) {
                dropClaims.put(e.getKey(), worker.getId());
                owner = worker.getId();
            } else if (owner == null) {
                Character best = null;
                int bestDist = Integer.MAX_VALUE;
                for (Character candidate : workers) {
                    if (candidate == null || !candidate.isAlive() || candidate.getMap() != map) {
                        continue;
                    }
                    Point cpos = candidate.getPosition();
                    if (cpos == null) {
                        continue;
                    }
                    int dist = Math.abs(cp.x - cpos.x) + Math.abs(cp.y - cpos.y);
                    if (dist < bestDist) {
                        bestDist = dist;
                        best = candidate;
                    }
                }
                if (best != null) {
                    dropClaims.put(e.getKey(), best.getId());
                    owner = best.getId();
                }
            }
            if (owner != null && owner == worker.getId()) {
                claimedAny = true;
                boolean inReach = Math.abs(cp.x - wp.x) <= OrbisPqPlan.PICKUP_REACH_X
                        && Math.abs(cp.y - wp.y) <= OrbisPqPlan.PICKUP_REACH_Y;
                if (inReach) {
                    if (!GCMovement.isStableForAttack(worker)) {
                        BotMovementState st = GCMovement.getState(worker);
                        if (st != null && st.climbing) {
                            GCMovement.dismountRope(worker, 0);
                        }
                        continue;
                    }
                    try {
                        if (map.getMapObject(e.getKey()) instanceof MapItem target
                                && target.getItem() != null
                                && target.getItem().getItemId() == itemId) {
                            worker.pickupItem(target);
                        }
                    } catch (Throwable t) {
                        log.warn("[nvshen] pickup failed bot={} err={}", worker.getId(), t.toString());
                    }
                    continue;
                }
                Point walkTarget = OrbisPqPlan.avoidPortalTriggerOn(sameMapDoors, cp, wp);
                if (walkTarget != null) {
                    if (portalAvoidLogDue(worker.getId())) {
                        log.info("[nvshen] pickup-portal-avoid bot={} drop={} clamp={} shift={}"
                                        + "（掉落落在同图门触发窗内，走位终点外移，避免被门顺路送走）",
                                worker.getId(), cp, walkTarget, walkTarget.x - cp.x);
                    }
                    approach(worker, walkTarget.x, walkTarget.y);
                } else if (OrbisPqPlan.portalTriggerOn(sameMapDoors, cp) == null) {
                    approach(worker, cp.x, cp.y);
                } else {
                    if (portalAvoidLogDue(worker.getId())) {
                        log.info("[nvshen] pickup-portal-blocked bot={} drop={} doors={}"
                                        + "（掉落正压在同图门触发窗内且两侧都钳不出安全走位点，"
                                        + "本拍跳过，不走进门里）",
                                worker.getId(), cp, sameMapDoors);
                    }
                }
            }
        }
        return claimedAny;
    }

    static boolean priorityPickup(Character worker, MapleMap map, int itemId,
                                          Map<Integer, Integer> dropClaims, List<Character> workers) {
        return priorityPickup(worker, map, itemId, dropClaims, workers, null);
    }

    static Monster nearestHostile(Character worker, MapleMap map) {
        Monster best = null;
        int bestDist = Integer.MAX_VALUE;
        Point wp = worker.getPosition();
        if (wp == null) {
            return null;
        }
        for (Monster mob : map.getAllMonsters()) {
            if (mob == null || !mob.isAlive()) {
                continue;
            }
            Point p = mob.getPosition();
            if (p == null) {
                continue;
            }
            int dist = Math.abs(p.x - wp.x) + Math.abs(p.y - wp.y);
            if (dist < bestDist) {
                bestDist = dist;
                best = mob;
            }
        }
        return best;
    }

    static Monster nearestHostileOnSameLedge(Character worker, MapleMap map) {
        Point wp = worker.getPosition();
        if (wp == null) {
            return null;
        }
        Monster best = null;
        int bestDist = Integer.MAX_VALUE;
        for (Monster mob : map.getAllMonsters()) {
            if (mob == null || !mob.isAlive()) {
                continue;
            }
            Point p = mob.getPosition();
            if (p == null || GCMovement.onDifferentLedge(map, wp.x, wp.y, p.x, p.y)) {
                continue;
            }
            int dist = Math.abs(p.x - wp.x) + Math.abs(p.y - wp.y);
            if (dist < bestDist) {
                bestDist = dist;
                best = mob;
            }
        }
        return best;
    }

    static void fight(Character worker, Monster mob) {
        Point pos = mob.getPosition();
        Point wp = worker.getPosition();
        if (pos == null || wp == null) {
            return;
        }
        if (Math.abs(wp.x - pos.x) > OrbisPqPlan.FIGHT_REACH_X
                || Math.abs(wp.y - pos.y) > OrbisPqPlan.FIGHT_REACH_Y) {
            approach(worker, pos.x, pos.y);
            return;
        }
        if (!GCMovement.isStableForAttack(worker)) {
            return;
        }
        BotAttackDriver.botAttackCommandMode(worker);
    }

    static boolean approachAndStabilize(Character worker, Point target, long deadline) {
        return waitArrive(worker, target, deadline) && awaitStableGround(worker, deadline);
    }

    static boolean approachAndStabilizePrecise(Character worker, Point target, long deadline) {
        if (worker == null || target == null || worker.getMap() == null) {
            return false;
        }
        return LudiStageTaskSupport.moveToStableSurfaceResult(
                null, worker, worker.getMap(), target, deadline, null, true)
                == LudiStageTaskSupport.MoveResult.ARRIVED;
    }

    static boolean approachAndStabilizeReactor(Character worker, Point reactorPos, long deadline) {
        if (worker == null || reactorPos == null || worker.getMap() == null) {
            return false;
        }
        Point stand = chooseReactorStandPoint(reactorPos,
                GCMovement.groundPointBelow(worker.getMap(), reactorPos.x, reactorPos.y));
        return approachAndStabilizePrecise(worker, stand, deadline);
    }

    static Point chooseReactorStandPoint(Point reactorPos, Point groundBelow) {
        if (reactorPos == null) {
            return null;
        }
        if (groundBelow == null) {
            return reactorPos;
        }
        int drop = groundBelow.y - reactorPos.y;
        if (drop < 0 || drop > OrbisPqPlan.LOUNGE_HIDDEN_BOX_STAND_DROP_MAX) {
            return reactorPos;
        }
        return groundBelow;
    }

    static boolean followLeaderEscortLeg(Character bot, Character leader, MapleMap map,
                                         long deadline, BotTaskMode.Lease lease, String tag) {
        if (bot == null || leader == null || map == null) {
            return false;
        }
        long followDeadline = Math.min(deadline,
                System.currentTimeMillis() + OrbisPqPlan.ESCORT_FOLLOW_TOTAL_BUDGET_MS);
        boolean everArrived = false;
        int rounds = 0;
        boolean lastArrived = false;
        int arrivals = 0;
        long lastLogAt = 0L;
        while (System.currentTimeMillis() < followDeadline) {
            if (bot.getMap() != map || leader.getMap() != map) {
                log.info("[nvshen] {}-follow-exit bot={} reason=map-changed botMap={} leaderMap={}"
                                + "（队长已切图，交由跨图机制接管）",
                        tag, bot.getId(), bot.getMapId(), leader.getMapId());
                return everArrived;
            }
            if (!bot.isAlive() || !leader.isAlive() || (lease != null && !lease.isActive())) {
                log.info("[nvshen] {}-follow-exit bot={} reason=inactive", tag, bot.getId());
                return everArrived;
            }
            rounds++;
            long roundDeadline = Math.min(followDeadline,
                    System.currentTimeMillis() + OrbisPqPlan.ESCORT_FOLLOW_ROUND_BUDGET_MS);
            boolean arrived = LudiStageTaskSupport.returnToLeaderLevel(bot, leader, map,
                    roundDeadline, lease, handoffApproachMode(map));
            long now = System.currentTimeMillis();
            boolean stateChanged = arrived != lastArrived;
            boolean logDue = stateChanged
                    || now - lastLogAt >= OrbisPqPlan.ESCORT_FOLLOW_LOG_INTERVAL_MS;
            if (arrived) {
                everArrived = true;
                arrivals++;
                if (logDue) {
                    lastLogAt = now;
                    log.info("[nvshen] {}-follow-close bot={} round={} arr={} leader={} pos={}"
                                    + "（已回到队长身边，继续盯住队长移动）",
                            tag, bot.getId(), rounds, arrivals, leader.getPosition(), bot.getPosition());
                }
            } else if (logDue) {
                lastLogAt = now;
                log.info("[nvshen] {}-follow-round-failed bot={} round={} pos={} leader={}（未跟到，继续重试）",
                        tag, bot.getId(), rounds, bot.getPosition(), leader.getPosition());
            }
            lastArrived = arrived;
            if (!sleepQuiet(OrbisPqPlan.ESCORT_FOLLOW_POLL_MS)) {
                return everArrived;
            }
        }
        log.info("[nvshen] {}-follow-budget-out bot={} rounds={} arrivals={} pos={} leader={}",
                tag, bot.getId(), rounds, arrivals, bot.getPosition(), leader.getPosition());
        return everArrived;
    }

    static boolean awaitStableGround(Character bot, long deadline) {
        long stableDeadline = Math.min(deadline,
                System.currentTimeMillis() + OrbisPqPlan.ACT_STABLE_BUDGET_MS);
        long stableSince = -1L;
        while (System.currentTimeMillis() < stableDeadline) {
            if (!bot.isAlive() || bot.getMap() == null) {
                return false;
            }
            if (GCMovement.isStableForAttack(bot)) {
                if (stableSince < 0L) {
                    stableSince = System.currentTimeMillis();
                }
                if (System.currentTimeMillis() - stableSince >= OrbisPqPlan.ACT_STABLE_HOLD_MS) {
                    return true;
                }
            } else {
                stableSince = -1L;
            }
            if (!sleepQuiet(OrbisPqPlan.CLOUD_LOOT_POLL_MS)) {
                return false;
            }
        }
        return GCMovement.isStableForAttack(bot);
    }

    static void handoffToLeader(Character leader, Character worker, MapleMap map, int itemId,
                                        long deadline, BotTaskMode.Lease lease) {
        try {
            LudiStageTaskSupport.HandoffBatchResult batch =
                    LudiStageTaskSupport.handoffNewPassesAtLeaderDetailed(
                            leader, List.of(worker), Map.of(worker.getId(), 0), map,
                            Math.min(deadline, System.currentTimeMillis() + OrbisPqPlan.HANDOFF_BUDGET_MS), lease,
                            LudiStageTaskSupport.FinalAnnounceMode.IF_LEADER_RECEIVED, itemId,
                            handoffApproachMode(map));
            log.info("[nvshen] handoff item={} bot={} aggregate={} leaderHeld={}",
                    itemId, worker.getId(), batch.aggregate(), leader.getItemQuantity(itemId, false));
        } catch (RuntimeException ex) {
            log.warn("[nvshen] handoff failed bot={} item={} err={}", worker.getId(), itemId, ex.toString());
        }
    }

    private static LudiStageTaskSupport.HandoffApproachMode handoffApproachMode(MapleMap map) {
        return map != null && OrbisPqPlan.LOUNGE_ZONE_MAPS.contains(map.getId())
                ? LudiStageTaskSupport.HandoffApproachMode.NATURAL_ONLY
                : LudiStageTaskSupport.HandoffApproachMode.ROPE_ASSISTED;
    }

    static boolean waitArrive(Character worker, Point target, long deadline) {
        return waitArrive(worker, target, deadline, OrbisPqPlan.ARRIVE_X, OrbisPqPlan.ARRIVE_Y, 0, false);
    }

    static boolean waitArrive(Character worker, Point target, long deadline,
                              int tolX, int tolY, int branchAttempts, boolean optimalRoute) {
        int attempts = 0;
        long retrySettleUntil = 0L;
        while (System.currentTimeMillis() < deadline) {
            if (!worker.isAlive() || worker.getMap() == null || target == null) {
                return false;
            }
            Point p = worker.getPosition();
            if (p == null) {
                return false;
            }
            if (Math.abs(p.x - target.x) <= tolX
                    && Math.abs(p.y - target.y) <= tolY) {
                GCMovement.stop(worker);
                return true;
            }
            if (GCMovement.wasPreciseMoveAbandoned(worker, target)) {
                if (System.currentTimeMillis() >= retrySettleUntil) {
                    if (attempts < branchAttempts) {
                        attempts++;
                        retrySettleUntil = System.currentTimeMillis() + DOOR_BRANCH_RETRY_SETTLE_MS;
                        if (BotLogThrottle.due("door-branch-retry-" + worker.getId() + "-" + target.x + "," + target.y)) {
                            log.info("[nvshen] door-branch-retry bot={} target={} pos={} attempt={}/{}"
                                            + "（驱动已放弃该目标，就地换一条分叉重规划，不再整腿重派）",
                                    worker.getId(), target, p, attempts, branchAttempts);
                        }
                        if (!GCMovement.retryMoveOnNewBranch(worker, target.x, target.y, attempts)) {
                            log.warn("[nvshen] door-branch-retry-rejected bot={} target={} attempt={}"
                                            + "（驱动层未受理换分叉重试，如实判失败，交给调用方降级）",
                                    worker.getId(), target, attempts);
                            return false;
                        }
                    } else {
                        if (BotLogThrottle.due("move-abandoned-" + worker.getId() + "-" + target.x + "," + target.y)) {
                            log.info("[nvshen] move-abandoned bot={} target={} pos={}"
                                            + "（驱动已判该目标无进展/不可达，换分叉重试也用尽，停止逐拍重下发）",
                                    worker.getId(), target, p);
                        }
                        return false;
                    }
                }
            } else if (attempts == 0) {
                if (optimalRoute) {
                    GCMovement.moveOptimal(worker, target.x, target.y);
                } else {
                    GCMovement.move(worker, target.x, target.y);
                }
            }
            if (!sleepQuiet(120L)) {
                return false;
            }
        }
        return false;
    }

    private static final long DOOR_BRANCH_RETRY_SETTLE_MS = 1_500L;

    static boolean insideDoorCorridor(Character worker, Point door) {
        if (worker == null || door == null || !worker.isAlive()) {
            return false;
        }
        Point p = worker.getPosition();
        if (p == null) {
            return false;
        }
        return Math.abs(p.x - door.x) <= OrbisPqPlan.ARRIVE_DOOR_X
                && Math.abs(p.y - door.y) <= OrbisPqPlan.DOOR_CORRIDOR_Y;
    }

    private static void approach(Character worker, int x, int y) {
        if (worker == null || !worker.isAlive()) {
            return;
        }
        if (worker.getMapId() == OrbisPqPlan.MAP_STORAGE
                && GCMovement.wasPreciseMoveAbandoned(worker, new Point(x, y))) {
            int variation = STORAGE_BRANCH_ATTEMPTS.merge(worker.getId(), 1, Integer::sum) % 4 + 1;
            GCMovement.retryMoveOnNewBranch(worker, x, y, variation);
            return;
        }
        GCMovement.move(worker, x, y);
    }

    static final Map<Integer, Integer> STORAGE_BRANCH_ATTEMPTS = new ConcurrentHashMap<>();

    static void approachAll(MapleMap map, List<Character> workers, Point p) {
        if (map == null || p == null) {
            return;
        }
        for (Character worker : workers) {
            if (worker != null && worker.isAlive() && worker.getMap() == map) {
                approach(worker, p.x, p.y);
            }
        }
    }

    static boolean insideArea(Character bot, Rectangle area) {
        Point p = bot == null ? null : bot.getPosition();
        return p != null && area != null && area.contains(p);
    }

    static void hitReactorUntilDead(Character worker, MapleMap map, Reactor reactor,
                                            int terminalState, int maxHits) {
        hitReactorUntilDead(worker, map, reactor, terminalState, maxHits, () -> true);
    }

    static void hitReactorUntilDead(Character worker, MapleMap map, Reactor reactor,
                                            int terminalState, int maxHits,
                                            java.util.function.BooleanSupplier active) {
        int hits = 0;
        long hitDeadline = System.currentTimeMillis() + OrbisPqPlan.REACTOR_HIT_BUDGET_MS;
        while (reactor.isActive() && reactor.getState() < terminalState && hits < maxHits
                && !Thread.currentThread().isInterrupted() && active.getAsBoolean()
                && System.currentTimeMillis() < hitDeadline) {
            if (!worker.isAlive() || worker.getMap() == null || worker.getMapId() != map.getId()) {
                return;
            }
            if (GCMovement.isStableForAttack(worker)) {
                BotAttack.basicSwing(worker);
                try {
                    reactor.hitReactor(worker.getClient());
                } catch (RuntimeException ex) {
                    log.warn("[nvshen] reactor hit fail bot={} oid={} err={}",
                            worker.getId(), reactor.getObjectId(), ex.toString());
                }
                hits++;
            }
            if (!sleepQuiet(120L)) {
                return;
            }
        }
    }

    static void hitReactorToState(Character worker, MapleMap map, Reactor reactor,
                                          int targetState, int maxHits) {
        hitReactorUntilDead(worker, map, reactor, targetState, maxHits);
    }

    static Reactor nearestReactor(Character worker, MapleMap map,
                                          java.util.function.Predicate<Reactor> filter) {
        Point wp = worker.getPosition();
        if (wp == null) {
            return null;
        }
        Reactor best = null;
        int bestDist = Integer.MAX_VALUE;
        for (MapObject o : map.getMapObjectsInRange(new Point(0, 0), Double.POSITIVE_INFINITY,
                List.of(MapObjectType.REACTOR))) {
            Reactor r = (Reactor) o;
            if (!filter.test(r)) {
                continue;
            }
            Point p = r.getPosition();
            if (p == null) {
                continue;
            }
            int dist = Math.abs(p.x - wp.x) + Math.abs(p.y - wp.y);
            if (dist < bestDist) {
                bestDist = dist;
                best = r;
            }
        }
        return best;
    }

    static Reactor reactorById(MapleMap map, int reactorId) {
        for (MapObject o : map.getMapObjectsInRange(new Point(0, 0), Double.POSITIVE_INFINITY,
                List.of(MapObjectType.REACTOR))) {
            Reactor r = (Reactor) o;
            if (r.getId() == reactorId) {
                return r;
            }
        }
        return null;
    }

    static List<Character> aliveOnMap(List<Character> workers, MapleMap map) {
        List<Character> result = new ArrayList<>();
        for (Character worker : workers) {
            if (worker != null && worker.isAlive() && worker.getMap() == map) {
                result.add(worker);
            }
        }
        return result;
    }

    private static Character pickFree(List<Character> workers, MapleMap map) {
        for (Character worker : workers) {
            if (worker != null && worker.isAlive() && worker.getMap() == map) {
                return worker;
            }
        }
        return null;
    }

    static Character firstWithItems(List<Character> workers, MapleMap map, int itemId, int qty) {
        for (Character worker : workers) {
            if (worker != null && worker.isAlive() && worker.getMap() == map
                    && worker.getItemQuantity(itemId, false) >= qty) {
                return worker;
            }
        }
        return null;
    }

    private static List<Integer> lootWithFragment(List<Integer> base, int fragmentItemId) {
        List<Integer> loot = new ArrayList<>(base);
        loot.add(fragmentItemId);
        return loot;
    }

    static void fragmentSweep(List<Character> workers, MapleMap map,
                                      Map<Integer, Integer> dropClaims) {
        for (Character worker : workers) {
            if (worker == null || !worker.isAlive() || worker.getMap() != map) {
                continue;
            }
            for (int frag : OrbisPqPlan.FRAGMENTS) {
                if (priorityPickup(worker, map, frag, dropClaims, workers)) {
                    break;
                }
            }
        }
    }

    private static boolean finishChestDrop(Character bot, MapleMap map, String chestName,
                                           long deadline, BotTaskMode.Lease lease) {
        Reactor chest = map.getReactorByName(chestName);
        if (chest == null) {
            return false;
        }
        if (chest.getState() >= OrbisPqPlan.STONE4_TERMINAL_STATE) {
            return true;
        }
        Point stand = cloudStandTarget(map, chest);
        if (!waitArrive(bot, stand, boundedArriveDeadline(deadline))) {
            log.info("[nvshen] chest-arrive-failed bot={} chest={} pos={} stand={}",
                    bot.getId(), chestName, bot.getPosition(), stand);
            return false;
        }
        if (!awaitStableGround(bot, deadline)) {
            log.info("[nvshen] chest-unstable bot={} chest={} pos={}", bot.getId(), chestName, bot.getPosition());
            return false;
        }
        hitReactorUntilDead(bot, map, chest, OrbisPqPlan.STONE4_TERMINAL_STATE, OrbisPqPlan.STONE4_MAX_HITS);
        boolean done = chest.getState() >= OrbisPqPlan.STONE4_TERMINAL_STATE;
        log.info("[nvshen] chest-hit bot={} chest={} state={} done={}",
                bot.getId(), chestName, chest.getState(), done);
        return done;
    }

    private static final class FragmentHandoffState {
        private final Map<Integer, Integer> fails = new HashMap<>();
        private int lastHolderId = -1;
        private boolean planLogged;
    }

    private static boolean handOffStageItemToLeader(EventInstanceManager eim, Character leader,
                                                    List<Character> workers, MapleMap map, int itemId,
                                                    FragmentHandoffState state, String stage,
                                                    long deadline, BotTaskMode.Lease lease) {
        if (leader == null || !canContinue(eim, leader, deadline, lease)
                || leader.getItemQuantity(itemId, false) > 0) {
            return false;
        }
        Character holder = null;
        int holderId = -1;
        int bestFails = Integer.MAX_VALUE;
        double bestDist = Double.MAX_VALUE;
        for (Character worker : workers) {
            if (worker == null || !worker.isAlive() || worker.getMap() != map
                    || worker.getItemQuantity(itemId, false) <= 0) {
                continue;
            }
            int fails = state.fails.getOrDefault(worker.getId(), 0);
            double dist = worker.getPosition() == null || leader.getPosition() == null
                    ? Double.MAX_VALUE : worker.getPosition().distanceSq(leader.getPosition());
            if (fails < bestFails || (fails == bestFails && dist < bestDist)) {
                holder = worker;
                holderId = worker.getId();
                bestFails = fails;
                bestDist = dist;
            }
        }
        if (holder == null) {
            return false;
        }
        if (!state.planLogged) {
            state.planLogged = true;
            log.info("[nvshen] fragment-plan stage={} item={} need=1 designated={} bots={}"
                            + "（单件道具定额：1 台持有者拿够 1 件即回归交接，其余台份额 0）",
                    stage, itemId, holderId, workers.size());
        }
        if (state.lastHolderId > 0 && holderId != state.lastHolderId
                && state.fails.getOrDefault(state.lastHolderId, 0)
                >= OrbisPqPlan.FRAGMENT_HANDOFF_STUCK_FAILS) {
            log.info("[nvshen] fragment-takeover stage={} item={} from={} to={} fails={}",
                    stage, itemId, state.lastHolderId, holderId, state.fails.get(state.lastHolderId));
        }
        state.lastHolderId = holderId;
        int before = leader.getItemQuantity(itemId, false);
        handoffToLeader(leader, holder, map, itemId, deadline, lease);
        int gained = leader.getItemQuantity(itemId, false) - before;
        if (gained > 0) {
            state.fails.remove(holderId);
            log.info("[nvshen] fragment-handoff stage={} item={} bot={} gained={} leaderHeld={}",
                    stage, itemId, holderId, gained, leader.getItemQuantity(itemId, false));
            return true;
        }
        int fails = state.fails.merge(holderId, 1, Integer::sum);
        log.info("[nvshen] fragment-handoff-retry stage={} item={} bot={} fails={} pos={} leaderPos={}",
                stage, itemId, holderId, fails, holder.getPosition(), leader.getPosition());
        return false;
    }

    static int botsHeld(List<Character> workers, MapleMap map, int itemId) {
        int total = 0;
        for (Character worker : workers) {
            if (worker != null && worker.isAlive() && worker.getMap() == map) {
                total += worker.getItemQuantity(itemId, false);
            }
        }
        return total;
    }

    static boolean canContinue(EventInstanceManager eim, Character leader, long deadline,
                                       BotTaskMode.Lease lease) {
        if (eim == null || eim.isEventDisposed() || System.currentTimeMillis() >= deadline) {
            return false;
        }
        return leader != null && leader.isAlive() && (lease == null || lease.isActive());
    }

    static boolean canContinueHere(EventInstanceManager eim, Character leader, MapleMap map,
                                           long deadline, BotTaskMode.Lease lease) {
        return canContinue(eim, leader, deadline, lease) && OrbisPqPlan.isInside(leader.getMapId());
    }

    static void nap(long ms, EventInstanceManager eim) throws InterruptedException {
        long deadline = System.currentTimeMillis() + ms;
        while (System.currentTimeMillis() < deadline) {
            if (eim.isEventDisposed()) {
                throw new IllegalStateException("event disposed");
            }
            Thread.sleep(100L);
        }
    }

    static boolean sleepQuiet(long ms) {
        try {
            Thread.sleep(ms);
            return true;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        }
    }

    static void remindLeader(EventInstanceManager eim, Character leader, String key, String text) {
        if (eim == null || leader == null) {
            return;
        }
        String propKey = "nvshenRemind." + key;
        long now = System.currentTimeMillis();
        String last = eim.getProperty(propKey);
        if (last != null) {
            try {
                if (now - Long.parseLong(last) < OrbisPqPlan.REMINDER_COOLDOWN_MS) {
                    return;
                }
            } catch (NumberFormatException ignored) {
            }
        }
        eim.setProperty(propKey, String.valueOf(now));
        PartyTaskMessage.publish(leader, "nvshen", text);
    }

    public static boolean yieldForLeaderAdvance(EventInstanceManager eim, Character leader) {
        ActiveRun taskRun = activeRun;
        if (taskRun == null || leader == null || taskRun.leader() != leader) {
            return false;
        }
        if (eim != null && taskRun.eim() != eim) {
            return false;
        }
        int mapId = leader.getMapId();
        if (mapId == taskRun.startMapId()) {
            return false;
        }
        if (OrbisPqPlan.LOUNGE_ZONE_MAPS.contains(mapId)
                && OrbisPqPlan.LOUNGE_ZONE_MAPS.contains(taskRun.startMapId())) {
            return false;
        }
        taskRun.lease().release(taskRun.workers());
        log.info("[nvshen] leader-moved-release leader={} from={} to={} workers={}",
                leader.getId(), taskRun.startMapId(), mapId,
                taskRun.workers().stream().map(Character::getId).toList());
        return true;
    }

    static void message(Character leader, String text) {
        PartyTaskMessage.publish(leader, "nvshen", text);
    }
}
