package org.gms.soloMapling.ArtificialPlayer.BotTypes;

import java.awt.Point;
import lombok.extern.slf4j.Slf4j;
import org.gms.client.Character;
import org.gms.server.maps.MapleMap;
import org.gms.server.maps.Portal;
import org.gms.soloMapling.ArtificialPlayer.BotBrain;
import org.gms.soloMapling.ArtificialPlayer.BotGrindSystem.GrindBrain;
import org.gms.soloMapling.ArtificialPlayer.GCMoveSystem.GCMovement;

/**
 * 打怪练级机器人的「宿主」。
 *
 * <p>上游对应的是 {@code TrainingBot}（1354 行），那一版同时背着聊天、交易、换图、掉线重连、
 * 坐地板回血、地图饱和度跳图等一整套宏观状态机，而它依赖的
 * {@code BotSM / BotDialogueHandler / BotTravelSystem / BotChatterSystem} 在本项目里并不存在。
 * 所以这里不去搬那一坨，只保留「把 {@link GrindBrain} 驱动起来」所需的最小骨架：
 *
 * <ul>
 *   <li>上线时 {@code GCMovement.enable} + {@code grind.start}，下线时反着来；</li>
 *   <li>每帧把地图标记为「有人在看」，否则 {@code GrindBrain} 会判成 unobserved 直接 no-op；</li>
 *   <li>长时间没有战斗进展 → 传送到最近的传送门重新找点（防卡墙/卡绳）。</li>
 * </ul>
 *
 * <p>换图、回血、跳图这些上游能力这次没有接。机器人会一直在出生那张图打，血掉光就站着等复活。
 *
 * @author WorkBuddy
 * @since 2026-11-04
 */
@Slf4j
public class GrindBot extends BotBrain {

    /** 走位/攻击是连续动作，250ms 一帧与 OPQ 机器人保持一致。 */
    private static final long TICK_PERIOD_MS = 250L;

    /** 多久没有战斗进展就判定卡住（上游 TrainingBot 用的是 30 秒档）。 */
    private static final long STUCK_TIMEOUT_MS = 30_000L;

    /** 两次卡住传送之间的冷却，避免刚传送完又立刻再传。 */
    private static final long STUCK_TELEPORT_COOLDOWN_MS = 15_000L;

    private final GrindBrain grind = new GrindBrain(msg -> { });

    private boolean started;

    private long lastStuckTeleportMs;

    public GrindBot(Character chr) {
        super(chr);
    }

    @Override
    public String getBrainName() {
        return "GrindBot";
    }

    @Override
    public long getTickPeriodMs() {
        return TICK_PERIOD_MS;
    }

    @Override
    public void updateState() {
        Character chr = getChr();
        MapleMap map = chr.getMap();
        if (map == null) {
            return;
        }
        if (!chr.isAlive()) {
            // 死了就别再驱动战斗逻辑，等别人复活它（没有复活逻辑，这条只是兜底防刷屏）
            return;
        }

        // 关键：GrindBrain.tick 开头会判 `GCMovement.isMapObserved`，没有真人在图里就整帧跳过。
        // 每帧强制标一次（内部 2 秒 TTL），机器人才能在自己挂机的图里持续打怪。
        GCMovement.markObservedNow(chr.getMapId());

        if (!GCMovement.isEnabled(chr)) {
            GCMovement.enable(chr);
            grind.start(chr);
            started = true;
            log.info("[GrindBot {}] 上线开打，地图 {}，策略 {}", chr.getName(), chr.getMapId(), grind.spotLabel());
        }

        grind.tick(chr);

        recoverIfStuck(chr);
    }

    /**
     * 卡住恢复：把所有动作清掉，传送到最近的传送门，再让引擎从新位置重新选点。
     *
     * <p>上游还会尝试爬绳恢复、换平台、跳图；这里只做最粗暴的一种 —— 传送。够用且不会引入
     * 新的状态机。
     */
    private void recoverIfStuck(Character chr) {
        long now = System.currentTimeMillis();
        if (grind.msSinceProgress() < STUCK_TIMEOUT_MS) {
            return;
        }
        if (now - lastStuckTeleportMs < STUCK_TELEPORT_COOLDOWN_MS) {
            return;
        }
        lastStuckTeleportMs = now;

        Point portalPos = nearestPortalPosition(chr);
        if (portalPos == null) {
            return;
        }
        log.info("[GrindBot {}] {}ms 无进展，传送到传送门 ({}, {}) 重新找点",
                chr.getName(), grind.msSinceProgress(), portalPos.x, portalPos.y);
        GCMovement.stop(chr);
        GCMovement.teleportTo(chr, portalPos.x, portalPos.y);
        grind.resetupAfterTeleport(chr);
    }

    /** 最近的可用传送门坐标（没有 portal 时返回 {@code null}）。 */
    private static Point nearestPortalPosition(Character chr) {
        MapleMap map = chr.getMap();
        Point me = chr.getPosition();
        if (map == null || me == null) {
            return null;
        }
        Point best = null;
        double bestDist = Double.MAX_VALUE;
        for (Portal portal : map.getPortals()) {
            if (portal == null) {
                continue;
            }
            Point pp = portal.getPosition();
            if (pp == null) {
                continue;
            }
            double d = me.distanceSq(pp);
            if (d < bestDist) {
                bestDist = d;
                best = pp;
            }
        }
        return best;
    }

    /**
     * 下线时由 {@code BotService} 调用：停帧、释放练级占位、退掉动态移动控制。
     */
    public void dispose() {
        setRunning(false);
        try {
            if (started) {
                grind.release(getChr());
            }
        } finally {
            GCMovement.disable(getChr());
            started = false;
        }
    }
}
