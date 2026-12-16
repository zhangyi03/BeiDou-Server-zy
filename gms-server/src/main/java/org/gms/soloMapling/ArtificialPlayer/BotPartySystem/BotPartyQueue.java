package org.gms.soloMapling.ArtificialPlayer.BotPartySystem;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import lombok.extern.slf4j.Slf4j;
import org.gms.client.Character;
import org.gms.soloMapling.BotRegistry;
import org.gms.soloMapling.ArtificialPlayer.BotType;
import org.gms.soloMapling.ArtificialPlayer.BotTypes.KerningPQ.KpqPlan;
import org.gms.soloMapling.server.ExecutorServiceManager;

/**
 * 「机器人收到了组队邀请」的暂存队列。
 *
 * <p>真人点邀请时，服务端走的是 {@code InviteCoordinator} + 给被邀请人发封包，
 * 等对方客户端回一个「接受/拒绝」。机器人没有客户端，也就永远不会回包 —— 邀请会在 3 分钟后
 * 过期。所以要在 {@code PartyOperationHandler} 创建邀请成功的那一刻，顺手往这里塞一条，
 * 并安排一个约 {@code 150ms} 后的延时任务替机器人应答（见 {@link #AUTO_ACCEPT_DELAY_MS}）。
 *
 * <p>用 {@code Character} 的 id 做键而不是角色对象：机器人下线重上会换新对象，
 * 用对象当键会漏清理。
 *
 * @author WorkBuddy
 * @since 2026-11-02
 */
@Slf4j
public final class BotPartyQueue {

    /**
     * 一条待处理的邀请。
     */
    public static final class PartyInviteEntry {

        private final Character inviter;

        private final int partyId;

        public PartyInviteEntry(Character inviter, int partyId) {
            this.inviter = inviter;
            this.partyId = partyId;
        }

        public Character getInviter() {
            return inviter;
        }

        public int getPartyId() {
            return partyId;
        }
    }

    private static final Map<Integer, PartyInviteEntry> QUEUES = new ConcurrentHashMap<>();

    /**
     * 邀请入队后延迟多久自动应答。
     *
     * <p>两个目的：一是别在邀请人的封包处理线程上直接改队伍（{@code joinParty} 会动 map/world），
     * 二是留一帧的余量，真人客户端的「已发送邀请」界面先刷出来，观感正常。
     */
    private static final long AUTO_ACCEPT_DELAY_MS = 150L;

    private BotPartyQueue() {
    }

    /**
     * 记录一条邀请（后到的覆盖先到的）。
     *
     * <p>覆盖而不是忽略，是因为 {@code InviteCoordinator} 只保证「同时只有一个有效邀请」，
     * 而这里如果不覆盖就会留下过期条目：机器人拿着旧 partyId 去 answerInvite 会拿到
     * NOT_FOUND，玩家侧那条真正的邀请反而被卡住。
     */
    public static void addPartyInvite(Character bot, Character inviter, int partyId) {
        if (bot == null) {
            return;
        }
        final int botId = bot.getId();
        QUEUES.put(botId, new PartyInviteEntry(inviter, partyId));
        log.debug("[BotPartyQueue] 机器人 {} 收到 {} 的组队邀请（partyId={}）",
                bot.getName(), inviter == null ? "?" : inviter.getName(), partyId);
        // 机器人没有客户端回包，自己安排一次延迟应答；不在邀请人的封包线程上直接入队
        ExecutorServiceManager.getScheduledExecutorService().schedule(
                () -> autoAccept(botId, partyId), AUTO_ACCEPT_DELAY_MS, TimeUnit.MILLISECONDS);
    }

    /**
     * 延迟任务体：确认邀请还是最新的那一条，再交给 {@link BotPartyCommands} 应答。
     *
     * <p>partyId 对不上说明 150ms 内又来了新邀请（后到的覆盖先到的），本次直接放弃，
     * 由新邀请自己的那次延时任务去处理 —— 否则会拿着旧 partyId 去 answerInvite 拿到 NOT_FOUND。
     */
    private static void autoAccept(int botId, int partyId) {
        try {
            Character bot = BotRegistry.get(botId);
            if (bot == null || !bot.isLoggedInWorld()) {
                QUEUES.remove(botId);
                return;
            }
            PartyInviteEntry entry = QUEUES.get(botId);
            if (entry == null || entry.getPartyId() != partyId) {
                return;
            }
            // 废弃都市组队任务（KPQ）机器人在等级区间外拒绝邀请（与上游 KPQBot 一致）
            if (BotType.KPQ_BOT.name().equalsIgnoreCase(BotRegistry.typeOf(botId))) {
                int level = bot.getLevel();
                if (level < KpqPlan.MIN_LEVEL || level > KpqPlan.MAX_LEVEL) {
                    BotPartyCommands.botRejectPartyInvite(bot);
                    return;
                }
            }
            BotPartyCommands.botAcceptPartyInvite(bot);
        } catch (RuntimeException e) {
            // 调度线程不能因为一次入队失败就吞掉后续任务
            log.warn("[BotPartyQueue] 机器人 {} 自动接受组队邀请异常", botId, e);
        }
    }

    public static PartyInviteEntry getPartyInvite(Character bot) {
        return bot == null ? null : QUEUES.get(bot.getId());
    }

    public static boolean hasPendingInvite(Character bot) {
        return bot != null && QUEUES.containsKey(bot.getId());
    }

    public static void removePartyInvite(Character bot) {
        if (bot != null) {
            QUEUES.remove(bot.getId());
        }
    }

    /**
     * 机器人下线时清干净，避免 id 被复用后误接受。
     */
    public static void clear(int botId) {
        QUEUES.remove(botId);
    }
}
