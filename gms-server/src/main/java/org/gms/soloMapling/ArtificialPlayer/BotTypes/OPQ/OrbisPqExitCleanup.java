package org.gms.soloMapling.ArtificialPlayer.BotTypes.OPQ;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

import org.gms.client.Character;
import org.gms.net.server.world.PartyCharacter;
import org.gms.scripting.event.EventInstanceManager;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.gms.soloMapling.ArtificialPlayer.BotHelpers;
import org.gms.soloMapling.ArtificialPlayer.BotRuntime.BotTaskMode;

public final class OrbisPqExitCleanup {

    private static final Logger log = LoggerFactory.getLogger(OrbisPqExitCleanup.class);

    /** 队伍解散标记：解散后队长再走到别的副本图，也不要自动把机器人拉回来重跑。 */
    public static final String PROP_DISBANDED = "nvshenDisbanded";

    private OrbisPqExitCleanup() {
    }

    public static void cleanupParticipant(EventInstanceManager eim, Character participant) {
        if (!belongsTo(eim, participant)) {
            return;
        }
        if (!BotHelpers.isBot(participant)) {
            return;
        }
        BotTaskMode.abortForEventExit(participant);
    }

    /**
     * {@code OrbisPQ.js} 的 {@code playerExit} 专用出口：机器人送回大厅（初始图 200080101），
     * 返回 true 时脚本跳过原来的 {@code changeMap(exitMap)}。
     *
     * <p>真人仍走脚本里的出口图逻辑，这里一律返回 false。
     */
    public static boolean returnToLobbyIfBot(Character participant) {
        if (participant == null || !BotHelpers.isBot(participant)) {
            return false;
        }
        return OrbisPqTask.returnBotsToLobby(null, List.of(participant)) > 0;
    }

    /**
     * {@code OrbisPQ.js} 的 {@code disbandParty} 专用入口。
     *
     * <p>通关后（{@code eventCleared=true}）队长解散队伍时，原脚本是空操作：eim 不结束、
     * 任务循环还在跑，机器人既不在 {@code eim.getPlayers()} 名单里、也没人送它们出去，
     * 结果就是「解散了队伍，机器人还留在副本里」。
     *
     * @return 实际送回大厅的台数
     */
    /**
     * 队长解散队伍后的收尾（{@code Party.leaveParty} 的 leader 分支调用）。
     *
     * <p>队伍解散时 {@code World.updateParty(DISBAND)} 已经把每个在线成员的
     * {@code party}/{@code MPC} 清空了（机器人有 {@code BotClient}，这一步本来就会走到），
     * 但机器人不会自己离开副本图——尤其当队长是先出副本再解散队伍时，队长的
     * {@code getEventInstance()} 已经是 null，脚本的 {@code disbandParty} 根本不会触发。
     * 这里按「仍在女神之塔副本地图里」这个条件把它们送回大厅。
     *
     * @param members 解散前的成员快照（不能用解散后的 party，world 里已经移除）
     * @return 实际送回大厅的台数
     */
    public static int onPartyDisbanded(Collection<PartyCharacter> members) {
        if (members == null || members.isEmpty()) {
            return 0;
        }
        List<Character> bots = new ArrayList<>();
        for (PartyCharacter member : members) {
            if (member == null) {
                continue;
            }
            Character chr = member.getPlayer();
            if (chr == null || !BotHelpers.isBot(chr)) {
                continue;
            }
            // 兜底：正常流程 DISBAND 已经清过，这里只防「清空那一步被跳过」的情况。
            chr.setParty(null);
            chr.setMPC(null);
            bots.add(chr);
        }
        if (bots.isEmpty()) {
            return 0;
        }
        int returned = OrbisPqTask.recallBotsInInstance(bots);
        log.info("[nvshen] party-disband bots={} lobby={}", bots.size(), returned);
        return returned;
    }

    public static int disbandForEvent(EventInstanceManager eim) {
        if (eim != null) {
            eim.setProperty(PROP_DISBANDED, "1");
        }
        // 有在跑的任务：释放租约，任务循环随之退出（其 finally 也会兜一次送返）。
        OrbisPqTask.abortForEventExit(eim);
        // 任务已提前收束 / 没有 ActiveRun 的情况：按地图把滞留机器人捞回来。
        int returned = OrbisPqTask.recallBotsInInstance();
        return returned;
    }

    public static void cleanupEvent(EventInstanceManager eim) {
        if (eim == null) {
            return;
        }
        OrbisPqTask.abortForEventExit(eim);
        List<Character> participants = eim.getPlayers();
        if (participants == null) {
            return;
        }
        for (Character participant : participants) {
            cleanupParticipant(eim, participant);
        }
    }

    private static boolean belongsTo(EventInstanceManager eim, Character participant) {
        if (eim == null || participant == null) {
            return false;
        }
        EventInstanceManager current = participant.getEventInstance();
        return current == eim
                || (current == null && eim.getPlayerById(participant.getId()) == participant);
    }
}
