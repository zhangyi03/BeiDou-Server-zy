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
import org.gms.soloMapling.ArtificialPlayer.BotRuntime.BotLogThrottle;
import org.gms.soloMapling.ArtificialPlayer.BotRuntime.BotMapChangeLifecycle;
import org.gms.soloMapling.ArtificialPlayer.BotRuntime.BotTaskMode;
import org.gms.soloMapling.ArtificialPlayer.BotRuntime.PartyTaskMessage;
import org.gms.soloMapling.ArtificialPlayer.BotTypes.LudiPQ.LudiStageTaskSupport;
import org.gms.soloMapling.ArtificialPlayer.GCMoveSystem.BotMovementState;
import org.gms.soloMapling.ArtificialPlayer.GCMoveSystem.GCMovement;
import org.gms.soloMapling.server.ExecutorServiceManager;

public final class OrbisStage7Task {

    private static final org.slf4j.Logger log = org.slf4j.LoggerFactory.getLogger(OrbisStage7Task.class);

    /**
     * 本关默认「瞬移直达拉杆层」，不再等自然攀爬。
     *
     * <p>这张图的平台是 440~1550px 的垂直间隔（-406 → -846 → -1625 → -1864 → -2582 → -4133 → -4934），
     * 正常通关只能抓绳向上；移动基座在绳索上会反复滑落（日志里 {@code [ludi-x-wall] ... 顶墙 5 次}、
     * {@code wayup-climb-stall abandoned=true}），自然攀爬几乎到不了顶。所以进图第一轮就把执行台
     * 直接送到拉杆层，之后由 {@code pushWayupLevers} 按组合只推该推的那几根。
     * 只有「拿不到站立点/瞬移失败」时才退回原来的攀爬逻辑兜底。
     *
     * <p>用冷却而不是次数上限：万一落点被移动冻结挡住、或机器人掉下平台，冷却过后还能再拉上去。
     */
    private static final long WAYUP_WARP_RETRY_MS = 2_500L;

    static void wayupPhase(EventInstanceManager eim, Character leader, List<Character> workers,
                                   BotTaskMode.Lease lease, long deadline) throws InterruptedException {
        MapleMap map = leader.getMap();
        OrbisPqTask.arm(workers, List.of());
        OrbisReturnGate.clear(OrbisReturnGate.WAYUP_RETURN);

        Character climber = pickWayupClimber(eim, leader, workers, map);
        if (climber == null) {
            // 本图一台机器人都没有时不要空转刷屏：退避 500ms 再看，
            // 换图跟随/瞬移兜底把机器人送上来之后自动接上。
            if (BotLogThrottle.due("wayup-no-climber-" + map.getId())) {
                log.info("[nvshen] wayup-no-climber map={} aliveBots={} workers={}"
                                + "（本图暂无可用机器人，等待跟图到达后重试）",
                        map.getId(), OrbisPqTask.aliveOnMap(workers, map).size(), workers.size());
            }
            OrbisPqTask.nap(500L, eim);
            return;
        }

        int stg6 = eim.getIntProperty(OrbisStage7Plan.PROP_STG6);
        String leverComb = eim.getProperty(OrbisStage7Plan.PROP_LEVER_COMBO);
        StringBuilder leverStates = new StringBuilder();
        for (int i = 0; i < OrbisStage7Plan.WAYUP_LEVER_NAMES.size(); i++) {
            Reactor lv = map.getReactorByName(OrbisStage7Plan.WAYUP_LEVER_NAMES.get(i));
            leverStates.append(lv == null ? '?' : lv.getState() >= 1 ? '1' : '0');
        }
        Reactor stone6R = map.getReactorByName(OrbisStage7Plan.WAYUP_STONE6_NAME);
        int stone6State = stone6R == null ? -1 : stone6R.getState();
        Point climberPos = climber.getPosition();
        String climberZone = climberPos == null ? "?" :
                (climberPos.y <= OrbisStage7Plan.WAYUP_LEVER_ZONE_Y ? "lever"
                        : OrbisStage7Plan.wayupAtStone6(climberPos) ? "stone6"
                        : OrbisStage7Plan.wayupRowForY(climberPos.y) >= 0
                                ? "combo-row" + (OrbisStage7Plan.wayupRowForY(climberPos.y) + 1) : "spawn");
        log.info("[nvshen] wayup-scan stg6={} leverComb={} leverStates={} stone6State={} "
                        + "climber={} climberY={} zone={} workers={}",
                stg6, leverComb != null ? leverComb : "(null)",
                leverStates, stone6State, climber.getId(),
                climberPos == null ? 0 : climberPos.y, climberZone, OrbisPqTask.aliveOnMap(workers, map));

        if (stg6 < 1) {
            applyWayupNativeStats(climber);
        }

        if (stg6 == -1 && (leverComb == null
                || leverComb.length() < OrbisStage7Plan.WAYUP_LEVER_NAMES.size())) {
            String combo = OrbisStage7Plan.randomWayupCombo();
            eim.setProperty(OrbisStage7Plan.PROP_LEVER_COMBO, combo);
            eim.setProperty(OrbisStage7Plan.PROP_STG6, "0");
            leverComb = combo;
            log.info("[nvshen] wayup-lever-pregen combo={} leader={}（静默预生成，开场不再弹易克窗）",
                    combo, leader == null ? -1 : leader.getId());
            OrbisPqTask.noticeLeader(leader, "[女神之塔] 第7关·往上走：正在攀爬，请稍候。");
            OrbisPqTask.nap(300L, eim);
        }
        leverComb = eim.getProperty(OrbisStage7Plan.PROP_LEVER_COMBO);

        boolean leverCheckLogged = false;
        WayupClimb climb = new WayupClimb();
        while (OrbisPqTask.canContinueHere(eim, leader, map, deadline, lease)
                && leader.getMapId() == OrbisPqPlan.MAP_WAYUP) {
            if (climber == null || !climber.isAlive() || climber.getMap() != map) {
                climber = pickWayupClimber(eim, leader, workers, map);
                if (climber == null) {
                    OrbisPqTask.nap(1_000L, eim);
                    continue;
                }
                climb.reset(climber.getId(), System.currentTimeMillis());
            }

            if (eim.getIntProperty(OrbisStage7Plan.PROP_STG6) == 1) {
                OrbisPqTask.clearWayupNativeStats(List.of(climber));
                if (leader.getItemQuantity(OrbisStage7Plan.FRAG_6, false) > 0) {
                    OrbisPqTask.remindLeader(eim, leader, "wayup-frag-ready",
                            "@nvshen 第六块雕像碎片已随通关经验发到队长背包——请带到中央塔放上雕像底座！");
                } else {
                    OrbisPqTask.remindLeader(eim, leader, "wayup-frag-hold",
                            "@nvshen 本关拉杆组合已通过——第六块碎片还差一个背包空位，"
                                    + "请队长清出空位后再点一次易克领取！");
                }
                OrbisPqTask.nap(800L, eim);
                continue;
            }

            leverComb = eim.getProperty(OrbisStage7Plan.PROP_LEVER_COMBO);

            if (leverComb == null || leverComb.length() < OrbisStage7Plan.WAYUP_LEVER_NAMES.size()) {
                OrbisPqTask.remindLeader(eim, leader, "wayup-config",
                        "@nvshen 拉杆组合尚未生成——请队长先与易克对话，机器人随后按组合推杆。");
                OrbisPqTask.nap(1_000L, eim);
                continue;
            }

            if (!wayupLeversAllPushed(map, leverComb)) {
                if (!wayupAtLeverLayer(climber)) {
                    // 首选「直达」：本图靠抓绳几乎上不到顶（平台间隔 440~1550px，绳索上会反复滑落）。
                    // 直接把执行台送到拉杆层，下一轮由 pushWayupLevers 按组合推正确的那几根。
                    if (!wayupAtLeverLayer(climber)
                            && System.currentTimeMillis() - climb.lastWarpAtMs >= WAYUP_WARP_RETRY_MS
                            && wayupWarpToLever(climber, map, climb)) {
                        OrbisPqTask.nap(300L, eim);
                        continue;
                    }
                    // 只有瞬移拿不到站立点时才退回自然攀爬（原逻辑保留作兜底）。
                    switch (wayupClimbStep(climber, map, climb, System.currentTimeMillis())) {
                        case ARRIVED -> log.info("[nvshen] wayup-climb-reached bot={} pos={}",
                                climber.getId(), climber.getPosition());
                        case CLIMBING -> { }
                        case REASSIGN -> {
                            Character next = pickNextWayupClimber(eim, workers, map, climber);
                            if (next != null) {
                                GCMovement.stop(climber);
                                climber = next;
                                climb.reset(next.getId(), System.currentTimeMillis());
                                log.info("[nvshen] wayup-climber-now bot={} pos={}", next.getId(),
                                        next.getPosition());
                            } else {
                                climb.reset(climber.getId(), System.currentTimeMillis());
                                log.info("[nvshen] wayup-climb-reassign-none bot={}（没有可换的台，原地重来）",
                                        climber.getId());
                            }
                        }
                    }
                    if (!wayupAtLeverLayer(climber)) {
                        OrbisPqTask.remindLeader(eim, leader, "wayup-climb",
                                "@nvshen 机器人正在尝试自行攀爬到拉杆层——请队长稍候！");
                        OrbisPqTask.nap(400L, eim);
                        continue;
                    }
                }
                pushWayupLevers(climber, map, leverComb, deadline);
                OrbisPqTask.nap(400L, eim);
                continue;
            }

            if (!leverCheckLogged) {
                leverCheckLogged = true;
                log.info("[nvshen] wayup-lever-already-set bot={} pos={}（组合已正确，越过了自然攀爬与推杆）",
                        climber.getId(), climber.getPosition());
            }
            OrbisPqTask.triggerEventNpcSilent(leader, OrbisPqPlan.MAP_WAYUP, "wayup-lever-check", "wayup");
            OrbisPqTask.nap(1_000L, eim);
            if (eim.getIntProperty(OrbisStage7Plan.PROP_STG6) == 1) {
                OrbisPqTask.noticeLeader(leader, "[女神之塔] 第7关·往上走：已取得第六块雕像碎片。");
                OrbisPqTask.autoReturnOnce(eim, leader, OrbisReturnGate.WAYUP_RETURN,
                        OrbisPqPlan.MAP_WAYUP, OrbisStage7Plan.FRAG_6);
            } else {
                if (wayupLeverStatesMatch(map, leverComb)) {
                    OrbisPqTask.remindLeader(eim, leader, "wayup-check-hold",
                            "@nvshen 拉杆组合已正确，但第六块碎片没能发下来——"
                                    + "请队长清出背包空位后再与易克对话！");
                } else {
                    OrbisPqTask.remindLeader(eim, leader, "wayup-check",
                            "@nvshen 拉杆组合校验未通过——请队长与易克对话查看提示；若有拉杆被多推/漏推，"
                                    + "请手动复位到组合要求的那两根，机器人会继续校验。");
                }
                OrbisPqTask.nap(800L, eim);
            }
        }
    }

    private static boolean wayupLeverStatesMatch(MapleMap map, String leverComb) {
        if (map == null || leverComb == null
                || leverComb.length() < OrbisStage7Plan.WAYUP_LEVER_NAMES.size()) {
            return false;
        }
        for (int i = 0; i < OrbisStage7Plan.WAYUP_LEVER_NAMES.size(); i++) {
            Reactor lever = map.getReactorByName(OrbisStage7Plan.WAYUP_LEVER_NAMES.get(i));
            if (lever == null) {
                return false;
            }
            boolean pushed = lever.getState() >= OrbisStage7Plan.LEVER_TARGET_STATE;
            if (pushed != (leverComb.charAt(i) == '1')) {
                return false;
            }
        }
        return true;
    }

    private static final class WayupClimb {
        int climberId = -1;
        long lastIssueMs;
        double bestDist = Double.MAX_VALUE;
        long progressAtMs;
        int attempts;
        int warps;
        long lastWarpAtMs;
        Point abandonedTarget;

        void reset(int climberId, long now) {
            this.climberId = climberId;
            this.lastIssueMs = 0L;
            this.bestDist = Double.MAX_VALUE;
            this.progressAtMs = now;
            this.attempts = 0;
            this.warps = 0;
            this.lastWarpAtMs = 0L;
            this.abandonedTarget = null;
        }

        void restartWatch(long now) {
            this.bestDist = Double.MAX_VALUE;
            this.progressAtMs = now;
            this.abandonedTarget = null;
        }
    }

    private enum WayupClimbStep { CLIMBING, ARRIVED, REASSIGN }

    private static WayupClimbStep wayupClimbStep(Character climber, MapleMap map, WayupClimb climb, long now) {
        if (climber == null || !climber.isAlive() || climber.getMap() != map || climb == null) {
            return WayupClimbStep.REASSIGN;
        }
        if (climb.climberId != climber.getId()) {
            climb.reset(climber.getId(), now);
        }
        if (wayupAtLeverLayer(climber)) {
            return WayupClimbStep.ARRIVED;
        }
        Point target = wayupLeverStand(map);
        if (target == null) {
            return WayupClimbStep.CLIMBING;
        }
        if (OrbisPqTask.near(climber, target.x, target.y, OrbisPqPlan.ARRIVE_X, OrbisPqPlan.ARRIVE_Y)) {
            return WayupClimbStep.ARRIVED;
        }
        Point pos = climber.getPosition();
        if (pos != null) {
            double dist = Math.hypot(pos.x - target.x, pos.y - target.y);
            if (dist < climb.bestDist - OrbisStage7Plan.WAYUP_STALL_MOVE_PX) {
                climb.bestDist = dist;
                climb.progressAtMs = now;
            }
        }
        boolean abandoned = GCMovement.wasPreciseMoveAbandoned(climber, target);
        boolean firstAbandon = abandoned && !target.equals(climb.abandonedTarget);
        if (firstAbandon || now - climb.progressAtMs >= OrbisStage7Plan.WAYUP_STALL_MS) {
            climb.attempts++;
            climb.abandonedTarget = abandoned ? new Point(target) : null;
            String wedged = GCMovement.describeHardStuck(climber);
            log.info("[nvshen] wayup-climb-stall bot={} pos={} target={} abandoned={} attempt={}/{} wedged={}",
                    climber.getId(), pos, target, abandoned, climb.attempts,
                    OrbisStage7Plan.WAYUP_BRANCH_ATTEMPTS, wedged == null ? "no" : wedged);
            if (wedged != null) {
                log.info("[nvshen] wayup-climb-wedged bot={} reason={} pos={}（真卡死 → 换台）",
                        climber.getId(), wedged, pos);
                return WayupClimbStep.REASSIGN;
            }
            if (climb.attempts >= OrbisStage7Plan.WAYUP_BRANCH_ATTEMPTS) {
                log.info("[nvshen] wayup-climb-branches-exhausted bot={} attempts={}（分叉线路已试满 → 换台）",
                        climber.getId(), climb.attempts);
                return WayupClimbStep.REASSIGN;
            }
            GCMovement.retryMoveOnNewBranch(climber, target.x, target.y, climb.attempts);
            climb.restartWatch(now);
            log.info("[nvshen] wayup-climb-retry bot={} attempt={}/{}（同一台换分叉线路重试，不换台）",
                    climber.getId(), climb.attempts, OrbisStage7Plan.WAYUP_BRANCH_ATTEMPTS);
            return WayupClimbStep.CLIMBING;
        }
        if (abandoned) {
            return WayupClimbStep.CLIMBING;
        }
        if (now - climb.lastIssueMs >= OrbisStage7Plan.WAYUP_APPROACH_INTERVAL_MS) {
            GCMovement.move(climber, target.x, target.y);
            climb.lastIssueMs = now;
        }
        return WayupClimbStep.CLIMBING;
    }

    private static Point wayupLeverStand(MapleMap map) {
        if (map == null) {
            return null;
        }
        return map.getPointBelow(new Point(OrbisStage7Plan.WAYUP_LEVER_TARGET_X, OrbisStage7Plan.WAYUP_LEVER_PROBE_Y));
    }

    /**
     * 把执行台直接放到拉杆层站立点（本关默认走这条，不再自然攀爬）。
     *
     * <p>落位后 {@code pushWayupLevers} 按组合只推该推的那几根，关卡判定（{@code stg6}
     * 仍由拉杆状态与易克对话推进）完全不变。未落位时返回 false，由调用方按
     * {@link #WAYUP_WARP_RETRY_MS} 冷却后重试；拿不到站立点则退回攀爬兜底。
     */
    private static boolean wayupWarpToLever(Character climber, MapleMap map, WayupClimb climb) {
        if (climber == null || map == null || climb == null
                || !climber.isAlive() || climber.getMap() != map) {
            return false;
        }
        Point stand = wayupLeverStand(map);
        climb.lastWarpAtMs = System.currentTimeMillis();
        if (stand == null) {
            if (BotLogThrottle.due("wayup-warp-skip-" + climber.getId())) {
                log.info("[nvshen] wayup-warp-skip bot={} reason=no-stand map={}（改走攀爬兜底）",
                        climber.getId(), map.getId());
            }
            return false;
        }
        Point from = climber.getPosition();
        GCMovement.cancelFollow(climber);
        GCMovement.teleportTo(climber, stand.x, stand.y);
        if (!wayupAtLeverLayer(climber)) {
            // teleportTo 在被移动冻结时是静默返回的：这里必须核对是否真落位，
            // 否则会白白耗掉唯一一次直达机会，然后又被拽回攀爬死循环。
            if (BotLogThrottle.due("wayup-warp-pending-" + climber.getId())) {
                log.info("[nvshen] wayup-warp-pending bot={} from={} want={} now={} frozen={}"
                                + "（瞬移未落位，下一轮重试直达）",
                        climber.getId(), from, stand, climber.getPosition(),
                        GCMovement.isMovementFrozen(climber));
            }
            return false;
        }
        climb.warps++;
        climb.restartWatch(System.currentTimeMillis());
        log.info("[nvshen] wayup-warp bot={} from={} to={} now={} warps={}（直达拉杆层，跳过攀爬）",
                climber.getId(), from, stand, climber.getPosition(), climb.warps);
        return true;
    }

    private static void applyWayupNativeStats(Character bot) {
        if (bot == null || !bot.isAlive() || bot.getMapId() != OrbisPqPlan.MAP_WAYUP) {
            return;
        }
        GCMovement.exemptMovementSkillsLimit(bot, OrbisPqPlan.MAP_WAYUP);
        log.info("[nvshen] wayup-native-stats bot={}（解除 MOVEMENTSKILLS 压 BASE；不抬跳跃、不提速）",
                bot.getId());
    }

    private static Character pickNextWayupClimber(EventInstanceManager eim, List<Character> workers,
                                                  MapleMap map, Character current) {
        for (Character worker : workers) {
            if (worker != null && worker != current && worker.isAlive() && worker.getMap() == map) {
                eim.setProperty(OrbisStage7Plan.PROP_WAYUP_CLIMBER, String.valueOf(worker.getId()));
                log.info("[nvshen] wayup-climber-reassign from={} to={}（同一台连续卡住 → 换台）",
                        current == null ? -1 : current.getId(), worker.getId());
                return worker;
            }
        }
        return null;
    }

    private static Character pickWayupClimber(EventInstanceManager eim, Character leader,
                                              List<Character> workers, MapleMap map) {
        String registered = eim.getProperty(OrbisStage7Plan.PROP_WAYUP_CLIMBER);
        if (registered != null) {
            try {
                int id = Integer.parseInt(registered.trim());
                for (Character worker : workers) {
                    if (worker != null && worker.getId() == id
                            && worker.isAlive() && worker.getMap() == map) {
                        return worker;
                    }
                }
                log.info("[nvshen] wayup-climber-lost registered={}（已离场/阵亡 → 重新指派一台）", id);
            } catch (NumberFormatException bad) {
                log.info("[nvshen] wayup-climber-property-invalid value={}", registered);
            }
        }
        List<Character> candidates = new ArrayList<>();
        for (Character worker : workers) {
            if (worker != null && worker.isAlive() && worker.getMap() == map) {
                candidates.add(worker);
            }
        }
        if (candidates.isEmpty()) {
            return null;
        }
        // 随机挑一台执行（不是固定第一台）：选中后写进 eim 属性，后续循环沿用同一台。
        Character picked = candidates.get(ThreadLocalRandom.current().nextInt(candidates.size()));
        eim.setProperty(OrbisStage7Plan.PROP_WAYUP_CLIMBER, String.valueOf(picked.getId()));
        log.info("[nvshen] wayup-climber-assign bot={} candidates={} pick=random"
                + "（本关只由这一台执行，瞬移直达拉杆层）", picked.getId(), candidates.size());
        return picked;
    }

    private static boolean wayupAtLeverLayer(Character bot) {
        Point p = bot == null ? null : bot.getPosition();
        return p != null && p.y <= OrbisStage7Plan.WAYUP_LEVER_ZONE_Y;
    }

    private static boolean wayupLeversAllPushed(MapleMap map, String leverComb) {
        if (map == null || leverComb == null) {
            return false;
        }
        boolean any = false;
        for (int i = 0; i < OrbisStage7Plan.WAYUP_LEVER_NAMES.size(); i++) {
            if (leverComb.length() <= i || leverComb.charAt(i) != '1') {
                continue;
            }
            any = true;
            Reactor lever = map.getReactorByName(OrbisStage7Plan.WAYUP_LEVER_NAMES.get(i));
            if (lever == null || lever.getState() < OrbisStage7Plan.LEVER_TARGET_STATE) {
                return false;
            }
        }
        return any;
    }

    private static int pushWayupLevers(Character bot, MapleMap map, String leverComb, long deadline)
            throws InterruptedException {
        int pushed = 0;
        for (int i = 0; i < OrbisStage7Plan.WAYUP_LEVER_NAMES.size(); i++) {
            if (leverComb == null || leverComb.length() <= i || leverComb.charAt(i) != '1') {
                continue;
            }
            Reactor lever = map.getReactorByName(OrbisStage7Plan.WAYUP_LEVER_NAMES.get(i));
            if (lever == null || lever.getState() >= OrbisStage7Plan.LEVER_TARGET_STATE) {
                continue;
            }
            if (lever.getId() != OrbisStage7Plan.WAYUP_LEVER_REACTOR_ID) {
                log.warn("[nvshen] lever-id-mismatch idx={} name={} id={} expect={}",
                        i + 1, lever.getName(), lever.getId(), OrbisStage7Plan.WAYUP_LEVER_REACTOR_ID);
                continue;
            }
            Point leverStand = OrbisPqTask.cloudStandTarget(map, lever);
            long legDeadline = Math.min(deadline,
                    System.currentTimeMillis() + OrbisStage7Plan.WAYUP_LEVER_LEG_BUDGET_MS);
            boolean arrived = leverStand != null && OrbisPqTask.waitArrive(bot, leverStand, legDeadline);
            if (!arrived) {
                // 人已经在拉杆层了：走位失败也不挡「直接打成」，避免因为基座走不过去而漏杆。
                log.info("[nvshen] lever-arrive-failed bot={} idx={} stand={} pos={}（改直接强制打杆）",
                        bot.getId(), i + 1, leverStand, bot.getPosition());
            } else if (!OrbisPqTask.awaitStableGround(bot, deadline)) {
                log.info("[nvshen] lever-unstable bot={} idx={} pos={}（落地未稳，照常打杆）",
                        bot.getId(), i + 1, bot.getPosition());
            }
            lever.forceHitReactor((byte) OrbisStage7Plan.LEVER_TARGET_STATE);
            if (lever.getState() < OrbisStage7Plan.LEVER_TARGET_STATE) {
                OrbisPqTask.hitReactorToState(bot, map, lever,
                        OrbisStage7Plan.LEVER_TARGET_STATE, OrbisStage7Plan.LEVER_MAX_HITS);
            }
            log.info("[nvshen] lever pushed bot={} idx={} state={}", bot.getId(), i + 1, lever.getState());
            pushed++;
        }
        return pushed;
    }}
