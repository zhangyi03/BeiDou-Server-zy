package org.gms.soloMapling.ArtificialPlayer.BotTypes.OPQ;

import java.awt.Point;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Future;
import org.gms.client.Character;
import org.gms.scripting.event.EventInstanceManager;
import org.gms.server.maps.MapItem;
import org.gms.server.maps.MapObject;
import org.gms.server.maps.MapObjectType;
import org.gms.server.maps.MapleMap;
import org.gms.server.maps.Reactor;
import org.gms.soloMapling.ArtificialPlayer.BotCommandsPack.BotActions;
import org.gms.soloMapling.ArtificialPlayer.BotCommandsPack.BotAttack;
import org.gms.soloMapling.ArtificialPlayer.BotCommandsPack.DropCommands;
import org.gms.soloMapling.ArtificialPlayer.BotLogic;
import org.gms.soloMapling.ArtificialPlayer.BotRuntime.BotLogThrottle;
import org.gms.soloMapling.ArtificialPlayer.BotRuntime.BotTaskMode;
import org.gms.soloMapling.ArtificialPlayer.BotRuntime.PartyTaskMessage;
import org.gms.soloMapling.ArtificialPlayer.BotTypes.LudiPQ.LudiStageTaskSupport;
import org.gms.soloMapling.movement.MovementCommands;
import org.gms.soloMapling.server.ExecutorServiceManager;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * 女神塔第一阶段（云片）。
 *
 * <p>寻云堆 / 走位 / 打云 / 捡片按老版本 {@code OPQBot} 的语义实现：
 * <ol>
 *   <li><b>认领</b>：每台机器人认领「距自己最近的一朵未被认领的活云」，打完再换下一朵；</li>
 *   <li><b>走位</b>：云朵悬空，先用 {@code pathFinderBetaAerial} 把云朵坐标吸附到脚下地面再走过去
 *       （吸附不到就退化成「朝云朵的 x 走」）；</li>
 *   <li><b>打云</b>：先转身面向云朵，最多挥 4 下（间隔 700ms），反应堆进入终态立即停；</li>
 *   <li><b>捡片</b>：先在自己脚下扫 150px，没扫到就从云朵的 x 往下逐段探测（30 段 × 120px）。</li>
 * </ol>
 *
 * <p>交付沿用新版本：手上攒够 {@link OrbisStage1Plan#CLOUD_HANDOFF_PER_BOT} 片就交易给队长，
 * 不走地面交付点、也不碰祭坛（祭坛仍由队长自己丢够 20 片触发易克）。
 */
public final class OrbisStage1Task {

    private static final Logger log = LoggerFactory.getLogger(OrbisStage1Task.class);

    /** 云朵认领记录写在副本属性上：{@code nvshenCloudOwner.<oid>} = 机器人 id，空串表示无主。 */
    private static final String CLOUD_OWNER_PREFIX = "nvshenCloudOwner.";

    /** 一条腿里最多重试几次「走到云朵脚下」（每次带 1.5 秒 settle）。 */
    private static final int CLOUD_LEG_APPROACH_TRIES = 6;

    static void cloudPhase(EventInstanceManager eim, Character leader, List<Character> workers,
                           BotTaskMode.Lease lease, long deadline) throws InterruptedException {
        MapleMap map = leader.getMap();
        OrbisPqTask.arm(workers, List.of(OrbisPqPlan.CLOUD_PIECE));
        int idleRounds = 0;
        List<String> missingClouds = missingCloudNames(map);
        if (missingClouds.isEmpty()) {
            log.info("[nvshen] cloud-set ready count={} prefix={}", OrbisStage1Plan.CLOUD_REACTOR_COUNT,
                    OrbisStage1Plan.CLOUD_NAME_PREFIX);
        } else {
            log.warn("[nvshen] cloud-set incomplete missing={}", missingClouds);
        }
        int entryWorkers = Math.max(1, OrbisPqTask.aliveOnMap(workers, map).size());
        log.info("[nvshen] cloud-quota bots={} quotaEach={} total={} minProducingBots={}", entryWorkers,
                OrbisStage1Plan.CLOUD_HANDOFF_PER_BOT, OrbisStage1Plan.CLOUDS_NEEDED,
                OrbisStage1Plan.CLOUD_MIN_PRODUCING_BOTS);
        while (OrbisPqTask.canContinueHere(eim, leader, map, deadline, lease)
                && leader.getMapId() == OrbisPqPlan.MAP_CLOUDS) {
            if (eim.getIntProperty(OrbisStage1Plan.PROP_STG0) == 1) {
                log.info("[nvshen] cloud-done stage-cleared stg0=1 -> 结束任务租约与任务态");
                lease.release(workers);
                return;
            }
            if (map.getNPCById(OrbisStage1Plan.NPC_EAK) != null) {
                log.info("[nvshen] cloud-done eak-spawned -> 结束任务租约与任务态");
                lease.release(workers);
                return;
            }
            reconcileClaims(eim, map);
            int leaderHeld = leader.getItemQuantity(OrbisPqPlan.CLOUD_PIECE, false);
            if (leaderHeld >= OrbisStage1Plan.CLOUDS_NEEDED) {
                OrbisPqTask.remindLeader(eim, leader, "cloud-ready",
                        "@nvshen 云片 " + OrbisStage1Plan.CLOUDS_NEEDED + " 个已全部在队长背包——机器人收工。"
                                + "请队长把云片丢到光块(2006000)上（" + OrbisStage1Plan.CLOUDS_NEEDED
                                + " 个或更多都能触发），易克就会出现！");
                log.info("[nvshen] cloud-done leaderHeld={} needed={} -> 结束任务租约与任务态（交付交回队长）",
                        leaderHeld, OrbisStage1Plan.CLOUDS_NEEDED);
                lease.release(workers);
                return;
            }
            if (!hasUnclaimedLiveCloud(eim, map)) {
                int flushed = flushHeldClouds(eim, leader, workers, map, deadline, lease);
                int backpack = OrbisPqTask.botsHeld(workers, map, OrbisPqPlan.CLOUD_PIECE);
                if (flushed > 0 || backpack > 0) {
                    idleRounds = 0;
                    OrbisPqTask.nap(200L, eim);
                    continue;
                }
                OrbisPqTask.remindLeader(eim, leader, "cloud-cleared",
                        "@nvshen 云堆已全部清空，云片也都在队长背包（" + leaderHeld + "/"
                                + OrbisStage1Plan.CLOUDS_NEEDED + "）——请队长把云片丢到光块(2006000)上，"
                                + "易克就会出现！");
                log.info("[nvshen] cloud-idle cleared leaderHeld={} needed={} -> 等队长丢光块",
                        leaderHeld, OrbisStage1Plan.CLOUDS_NEEDED);
                OrbisPqTask.nap(800L, eim);
                continue;
            }
            long roundStart = System.currentTimeMillis();
            int worked = runCloudRound(eim, leader, workers, lease, map, deadline);
            int backpackAfter = OrbisPqTask.botsHeld(workers, map, OrbisPqPlan.CLOUD_PIECE);
            log.info("[nvshen] cloud-round aliveClouds={} unclaimed={} groundClouds={} leaderHeld={} "
                            + "backpackHeld={} workedWorkers={} costMs={}",
                    liveCloudReactors(map).size(), unclaimedCount(eim, map), groundCloudCount(map),
                    leader.getItemQuantity(OrbisPqPlan.CLOUD_PIECE, false), backpackAfter, worked,
                    System.currentTimeMillis() - roundStart);
            if (worked == 0) {
                int flushed = flushHeldClouds(eim, leader, workers, map, deadline, lease);
                if (flushed > 0) {
                    idleRounds = 0;
                    continue;
                }
                idleRounds = OrbisPqTask.degradeOrRetry(eim, leader, "cloud-round", idleRounds,
                        "@nvshen 云堆攻打受阻，机器人正在换目标重试。",
                        "@nvshen 云堆连续打不动——请队长确认机器人是否被卡在绳索/平台，或靠近云堆协助。");
                OrbisPqTask.nap(800L, eim);
            } else {
                idleRounds = 0;
            }
        }
    }

    // ------------------------------------------------------------------ 一轮并行

    private static int runCloudRound(EventInstanceManager eim, Character leader, List<Character> workers,
                                     BotTaskMode.Lease lease, MapleMap map, long deadline) {
        List<Character> pool = OrbisPqTask.aliveOnMap(workers, map);
        if (pool.isEmpty()) {
            return 0;
        }
        List<Future<Boolean>> futures = new ArrayList<>();
        List<Character> submitted = new ArrayList<>();
        for (Character worker : pool) {
            submitted.add(worker);
            futures.add(ExecutorServiceManager.getVirtualThreadExecutorService()
                    .submit(() -> cloudWorker(eim, leader, worker, workers, map, deadline, lease)));
        }
        int worked = 0;
        for (int i = 0; i < futures.size(); i++) {
            try {
                if (futures.get(i).get()) {
                    worked++;
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return worked;
            } catch (ExecutionException e) {
                log.warn("[nvshen] cloud-worker failed bot={} err={}",
                        submitted.get(i).getId(), e.getCause());
            }
        }
        return worked;
    }

    /** 一台机器人的一条腿：{@code 交件 → 认领一朵云 → 走到脚下 → 打 4 下 → 捡片 → 够数再交件}。 */
    private static boolean cloudWorker(EventInstanceManager eim, Character leader, Character bot,
                                       List<Character> workers, MapleMap map, long deadline,
                                       BotTaskMode.Lease lease) {
        boolean worked = false;
        if (holdingCloudPiece(bot)) {
            worked = handOffCloudsToLeader(eim, leader, bot, map, deadline, lease);
            if (bot.getItemQuantity(OrbisPqPlan.CLOUD_PIECE, false) > 0) {
                // 手上有片但交不出去（队长背包已满 20 / 队长不在附近）：本腿到此为止，别再去打新的。
                return worked;
            }
        }
        Reactor cloud = claimCloud(eim, bot, map);
        if (cloud == null) {
            return worked;
        }
        boolean lootable = false;
        for (int attempt = 0; attempt < CLOUD_LEG_APPROACH_TRIES; attempt++) {
            if (!cloudWorkerAlive(eim, leader, bot, map, deadline, lease)) {
                break;
            }
            if (!cloud.isActive() || cloud.getState() >= OrbisStage1Plan.CLOUD_REACTOR_TERMINAL_STATE) {
                lootable = true;
                break;
            }
            if (inHitRange(bot, cloud)) {
                faceCloud(bot, cloud);
                hitCloud(bot, cloud);
                // 老版本打完 4 下无论碎没碎都进 LOOT：万一这朵云要吃满 4 下，也要把掉下来的片捡了。
                lootable = true;
                worked = true;
                break;
            }
            approachCloudUnder(bot, cloud);
            OrbisPqTask.sleepQuiet(OrbisStage1Plan.NAVIGATE_SETTLE_MS);
        }
        if (lootable) {
            int got = lootUnderCloud(bot, cloud);
            worked = worked || got > 0;
            log.info("[nvshen] cloud-loot bot={} cloud={} oid={} got={} held={}",
                    bot.getId(), cloud.getName(), cloud.getObjectId(), got,
                    bot.getItemQuantity(OrbisPqPlan.CLOUD_PIECE, false));
        }
        releaseCloud(eim, bot, cloud);
        if (holdingCloudPiece(bot)) {
            worked = handOffCloudsToLeader(eim, leader, bot, map, deadline, lease) || worked;
        }
        return worked;
    }

    // ------------------------------------------------------------------ 认领（寻云堆）

    /**
     * 认领「距自己最近的一朵未被认领的活云」（老版本 {@code assignCloudReactor} 的语义）。
     * 认领记录落在副本属性上，同图其它机器人会跳过已被认领的云。
     */
    private static Reactor claimCloud(EventInstanceManager eim, Character bot, MapleMap map) {
        Point bp = bot.getPosition();
        if (bp == null) {
            return null;
        }
        Reactor best = null;
        int bestDist = Integer.MAX_VALUE;
        for (Reactor cloud : liveCloudReactors(map)) {
            int oid = cloud.getObjectId();
            int owner = cloudOwner(eim, oid);
            if (owner > 0 && owner != bot.getId()) {
                continue;
            }
            Point cp = cloud.getPosition();
            if (cp == null) {
                continue;
            }
            int dist = Math.abs(cp.x - bp.x) + Math.abs(cp.y - bp.y);
            if (dist < bestDist) {
                bestDist = dist;
                best = cloud;
            }
        }
        if (best == null) {
            return null;
        }
        eim.setProperty(CLOUD_OWNER_PREFIX + best.getObjectId(), String.valueOf(bot.getId()));
        log.info("[nvshen] cloud-claim bot={} cloud={} oid={} dist={} unclaimedLeft={}",
                bot.getId(), best.getName(), best.getObjectId(), bestDist, unclaimedCount(eim, map));
        return best;
    }

    private static void releaseCloud(EventInstanceManager eim, Character bot, Reactor cloud) {
        if (cloud == null) {
            return;
        }
        int owner = cloudOwner(eim, cloud.getObjectId());
        if (owner == bot.getId()) {
            eim.setProperty(CLOUD_OWNER_PREFIX + cloud.getObjectId(), "");
        }
    }

    /** 清掉「云已碎 / 认领人已死或离图」的认领记录，避免云被占着没人打。 */
    private static void reconcileClaims(EventInstanceManager eim, MapleMap map) {
        for (Reactor cloud : liveCloudReactors(map)) {
            int oid = cloud.getObjectId();
            int owner = cloudOwner(eim, oid);
            if (owner <= 0) {
                continue;
            }
            Character chr = map.getCharacterById(owner);
            if (chr == null || !chr.isAlive() || chr.getMap() != map) {
                eim.setProperty(CLOUD_OWNER_PREFIX + oid, "");
            }
        }
    }

    private static int cloudOwner(EventInstanceManager eim, int oid) {
        String raw = eim.getProperty(CLOUD_OWNER_PREFIX + oid);
        if (raw == null || raw.isBlank()) {
            return 0;
        }
        try {
            return Integer.parseInt(raw.trim());
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    private static boolean hasUnclaimedLiveCloud(EventInstanceManager eim, MapleMap map) {
        for (Reactor cloud : liveCloudReactors(map)) {
            int owner = cloudOwner(eim, cloud.getObjectId());
            if (owner <= 0) {
                return true;
            }
            Character chr = map.getCharacterById(owner);
            if (chr == null || !chr.isAlive() || chr.getMap() != map) {
                return true;
            }
        }
        return false;
    }

    private static int unclaimedCount(EventInstanceManager eim, MapleMap map) {
        int count = 0;
        for (Reactor cloud : liveCloudReactors(map)) {
            if (cloudOwner(eim, cloud.getObjectId()) <= 0) {
                count++;
            }
        }
        return count;
    }

    // ------------------------------------------------------------------ 走位 / 打云 / 捡片

    /** 云朵悬空：先把它的坐标吸附到脚下最近的地面再走过去；吸附不到就朝云朵的 x 走。 */
    private static void approachCloudUnder(Character bot, Reactor cloud) {
        Point cp = cloud.getPosition();
        Point bp = bot.getPosition();
        if (cp == null || bp == null) {
            return;
        }
        if (MovementCommands.pathFinderBetaAerial(bot, cp) == null) {
            MovementCommands.pathFinderBeta(bot, new Point(cp.x, bp.y));
        }
        if (BotLogThrottle.due("cloud-approach-" + bot.getId() + "-" + cloud.getObjectId(), 3_000L)) {
            log.info("[nvshen] cloud-approach bot={} cloud={} cloudPos={} botPos={}",
                    bot.getId(), cloud.getName(), cp, bp);
        }
    }

    /** 老版本的命中判定：dx、dy 都必须在 200px 内（只比 dx 会在塔里对着空气挥）。 */
    private static boolean inHitRange(Character bot, Reactor cloud) {
        Point bp = bot.getPosition();
        Point cp = cloud.getPosition();
        if (bp == null || cp == null) {
            return false;
        }
        return Math.abs(bp.x - cp.x) <= OrbisStage1Plan.REACTOR_HIT_RANGE_PX
                && Math.abs(bp.y - cp.y) <= OrbisStage1Plan.REACTOR_HIT_RANGE_PX;
    }

    /** 原地转身面向云朵（挥击动画朝正面播）。 */
    private static void faceCloud(Character bot, Reactor cloud) {
        Point cp = cloud.getPosition();
        Point bp = bot.getPosition();
        if (cp == null || bp == null) {
            return;
        }
        boolean targetIsLeft = cp.x < bp.x;
        if (targetIsLeft && !MovementCommands.facingLeft(bot)) {
            MovementCommands.microTurnAroundToLeft(bot);
        } else if (!targetIsLeft && MovementCommands.facingLeft(bot)) {
            MovementCommands.microTurnAroundToRight(bot);
        }
    }

    /** 连挥最多 4 下（间隔 700ms），反应堆进入终态立即停。 */
    private static void hitCloud(Character bot, Reactor cloud) {
        int hits = 0;
        while (hits < OrbisStage1Plan.MAX_REACTOR_HITS
                && cloud.isActive()
                && cloud.getState() < OrbisStage1Plan.CLOUD_REACTOR_TERMINAL_STATE) {
            BotAttack.basicSwing(bot);
            try {
                cloud.hitReactor(bot.getClient());
            } catch (RuntimeException ex) {
                log.warn("[nvshen] cloud-hit-fail bot={} oid={} err={}",
                        bot.getId(), cloud.getObjectId(), ex.toString());
            }
            hits++;
            if (!cloud.isActive() || cloud.getState() >= OrbisStage1Plan.CLOUD_REACTOR_TERMINAL_STATE) {
                break;
            }
            if (!OrbisPqTask.sleepQuiet(OrbisStage1Plan.SWING_INTERVAL_MS)) {
                break;
            }
        }
        log.info("[nvshen] cloud-hit bot={} cloud={} oid={} hits={} state={} active={}",
                bot.getId(), cloud.getName(), cloud.getObjectId(), hits, cloud.getState(), cloud.isActive());
    }

    /**
     * 捡片：先扫自己脚下 150px；没扫到就从云朵的 x 往下逐段探测（云片会穿过几层地板掉下去）。
     *
     * @return 本次实际捡到的片数
     */
    private static int lootUnderCloud(Character bot, Reactor cloud) {
        Point bp = bot.getPosition();
        if (bp == null) {
            return 0;
        }
        int[] filter = {OrbisPqPlan.CLOUD_PIECE};
        List<MapObject> found = BotLogic.checkForItemsOnFloor(bot, bp,
                OrbisStage1Plan.LOOT_SCAN_RANGE_PX, filter);
        if (found.isEmpty()) {
            Point cp = cloud.getPosition();
            if (cp != null) {
                for (int step = 1; step <= OrbisStage1Plan.LOOT_FALLBACK_STEPS; step++) {
                    Point probe = new Point(cp.x, cp.y + step * OrbisStage1Plan.LOOT_FALLBACK_STEP_PX);
                    List<MapObject> hits = BotLogic.checkForItemsOnFloor(bot, probe,
                            OrbisStage1Plan.LOOT_SCAN_RANGE_PX, filter);
                    if (!hits.isEmpty()) {
                        found = hits;
                        break;
                    }
                }
            }
        }
        if (found.isEmpty()) {
            return 0;
        }
        int before = bot.getItemQuantity(OrbisPqPlan.CLOUD_PIECE, false);
        int looted = DropCommands.lootItemListOnFloor(bot, found);
        int after = bot.getItemQuantity(OrbisPqPlan.CLOUD_PIECE, false);
        int got = Math.max(looted, after - before);
        if (got > 0) {
            BotActions.bubble(bot, "云片：" + after);
        }
        return Math.max(0, got);
    }

    // ------------------------------------------------------------------ 交付（新版本：交给队长）

    private static boolean holdingCloudPiece(Character bot) {
        return bot != null
                && OrbisStage1Plan.shouldOffloadClouds(bot.getItemQuantity(OrbisPqPlan.CLOUD_PIECE, false));
    }

    /** 把手上云片交易给队长（走 Ludi 那套交接），返回是否真的交出去了。 */
    private static boolean handOffCloudsToLeader(EventInstanceManager eim, Character leader, Character bot,
                                                 MapleMap map, long deadline, BotTaskMode.Lease lease) {
        if (!cloudWorkerAlive(eim, leader, bot, map, deadline, lease)) {
            return false;
        }
        int held = bot.getItemQuantity(OrbisPqPlan.CLOUD_PIECE, false);
        if (held <= 0) {
            return false;
        }
        int leaderHeld = leader.getItemQuantity(OrbisPqPlan.CLOUD_PIECE, false);
        int give = Math.min(held, Math.max(0, OrbisStage1Plan.CLOUDS_NEEDED - leaderHeld));
        if (give <= 0) {
            return false;
        }
        LudiStageTaskSupport.HandoffOutcome aggregate;
        try {
            LudiStageTaskSupport.HandoffBatchResult batch =
                    LudiStageTaskSupport.handoffNewPassesAtLeaderDetailed(
                            leader, List.of(bot), Map.of(bot.getId(), held - give), map,
                            Math.min(deadline, System.currentTimeMillis() + OrbisPqPlan.HANDOFF_BUDGET_MS),
                            lease, LudiStageTaskSupport.FinalAnnounceMode.NEVER, OrbisPqPlan.CLOUD_PIECE);
            aggregate = batch.aggregate();
        } catch (RuntimeException ex) {
            log.warn("[nvshen] cloud-handoff-failed bot={} held={} err={}", bot.getId(), held, ex.toString());
            return false;
        }
        int afterLeader = leader.getItemQuantity(OrbisPqPlan.CLOUD_PIECE, false);
        int afterBot = bot.getItemQuantity(OrbisPqPlan.CLOUD_PIECE, false);
        int handed = Math.max(0, Math.min(give, held - afterBot));
        log.info("[nvshen] cloud-handoff bot={} held={} give={} handed={} aggregate={} leaderHeld={} needed={}",
                bot.getId(), held, give, handed, aggregate, afterLeader, OrbisStage1Plan.CLOUDS_NEEDED);
        if (handed > 0) {
            speakCloudHandoff(bot, handed, afterLeader);
            return true;
        }
        return false;
    }

    private static void speakCloudHandoff(Character bot, int handed, int leaderNow) {
        if (bot == null || bot.getMap() == null || handed <= 0) {
            return;
        }
        PartyTaskMessage.speakAsBot(bot, "nvshen",
                "队长，我捡到 " + handed + " 个云片，已经交给你！（云片 " + leaderNow + "/"
                        + OrbisStage1Plan.CLOUDS_NEEDED + "）");
    }

    /** 手上还有云片的机器人全部交一遍队长（打不出活时 / 云堆清空时兜底）。 */
    private static int flushHeldClouds(EventInstanceManager eim, Character leader, List<Character> workers,
                                       MapleMap map, long deadline, BotTaskMode.Lease lease) {
        if (leader == null || !OrbisPqTask.canContinue(eim, leader, deadline, lease)) {
            return 0;
        }
        int handedTotal = 0;
        for (Character bot : OrbisPqTask.aliveOnMap(workers, map)) {
            if (leader.getItemQuantity(OrbisPqPlan.CLOUD_PIECE, false) >= OrbisStage1Plan.CLOUDS_NEEDED) {
                break;
            }
            int held = bot.getItemQuantity(OrbisPqPlan.CLOUD_PIECE, false);
            if (held <= 0) {
                continue;
            }
            int before = leader.getItemQuantity(OrbisPqPlan.CLOUD_PIECE, false);
            if (!handOffCloudsToLeader(eim, leader, bot, map, deadline, lease)) {
                continue;
            }
            int gained = Math.max(0, leader.getItemQuantity(OrbisPqPlan.CLOUD_PIECE, false) - before);
            if (gained > 0) {
                handedTotal += gained;
                log.info("[nvshen] cloud-flush bot={} held={} handed={} leaderHeld={} needed={}",
                        bot.getId(), held, gained,
                        leader.getItemQuantity(OrbisPqPlan.CLOUD_PIECE, false), OrbisStage1Plan.CLOUDS_NEEDED);
            }
        }
        return handedTotal;
    }

    // ------------------------------------------------------------------ 地图查询

    private static List<Reactor> liveCloudReactors(MapleMap map) {
        List<Reactor> result = new ArrayList<>();
        for (MapObject o : map.getMapObjectsInRange(new Point(0, 0), Double.POSITIVE_INFINITY,
                List.of(MapObjectType.REACTOR))) {
            if (o instanceof Reactor r && r.getId() == OrbisStage1Plan.REACTOR_CLOUD
                    && r.isActive() && r.getState() < OrbisStage1Plan.CLOUD_REACTOR_TERMINAL_STATE) {
                result.add(r);
            }
        }
        result.sort(Comparator.comparingInt(OrbisStage1Task::cloudOrdinal)
                .thenComparingInt(MapObject::getObjectId));
        return result;
    }

    private static int cloudOrdinal(Reactor reactor) {
        String name = reactor == null ? null : reactor.getName();
        if (name == null || !name.startsWith(OrbisStage1Plan.CLOUD_NAME_PREFIX)) {
            return Integer.MAX_VALUE;
        }
        try {
            return Integer.parseInt(name.substring(OrbisStage1Plan.CLOUD_NAME_PREFIX.length()).trim());
        } catch (NumberFormatException e) {
            return Integer.MAX_VALUE;
        }
    }

    private static List<String> missingCloudNames(MapleMap map) {
        List<String> missing = new ArrayList<>();
        for (int i = 1; i <= OrbisStage1Plan.CLOUD_REACTOR_COUNT; i++) {
            String name = OrbisStage1Plan.CLOUD_NAME_PREFIX + i;
            if (map.getReactorByName(name) == null) {
                missing.add(name);
            }
        }
        return missing;
    }

    private static int groundCloudCount(MapleMap map) {
        int count = 0;
        for (MapObject o : map.getMapObjectsInRange(new Point(0, 0), Double.POSITIVE_INFINITY,
                List.of(MapObjectType.ITEM))) {
            if (o instanceof MapItem item && item.getItem() != null
                    && item.getItem().getItemId() == OrbisPqPlan.CLOUD_PIECE) {
                count++;
            }
        }
        return count;
    }

    private static boolean cloudWorkerAlive(EventInstanceManager eim, Character leader, Character bot,
                                            MapleMap map, long deadline, BotTaskMode.Lease lease) {
        return OrbisPqTask.canContinue(eim, leader, deadline, lease)
                && bot != null && bot.isAlive() && bot.getMap() == map;
    }
}
