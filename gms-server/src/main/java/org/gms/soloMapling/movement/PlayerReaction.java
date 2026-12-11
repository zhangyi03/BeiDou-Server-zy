package org.gms.soloMapling.movement;

import org.gms.client.Character;
import org.gms.soloMapling.ArtificialPlayer.BotCommandsPack.BotActions;
import org.gms.soloMapling.ArtificialPlayer.BotHelpers;

import java.util.List;
import java.util.Random;

import static org.gms.soloMapling.movement.MovementCommands.botFaceTowardsPoint;
import static org.gms.soloMapling.movement.MovementCommands.injectArtificialStopPacket;

/**
 * 机器人在路上遇到真人时的「反应」：无视 / 停下转身打个招呼 / 边走边冒个气泡。
 *
 * <p>上游这一版还挂着 {@code BotDialogueHandler}（yaml 台词库 + 占位符解析）和
 * {@code SocialCommands}（表情包、全屏喊话），那两个子系统本项目没有移植。所以这里只保留
 * 「动作」部分 —— 停下、转身、停顿、冒个气泡 —— 台词固定为几句寒暄，不再做 token 解析。
 * 观感上仍然是「机器人注意到你了」，且不引入新依赖。
 *
 * @author WorkBuddy
 * @since 2026-11-04
 */
public class PlayerReaction {

    private static final Random RANDOM = new Random();

    /** 冒泡用的几句通用寒暄。 */
    private static final List<String> AMBIENT_LINES = List.of(
            "练级中～", "让一下，谢谢", "这图我占了", "加油哦", "..."
    );

    public enum ReactionType {
        IGNORE,
        STOP_REACT,
        WALK_REACT
    }

    /**
     * 按权重三选一决定机器人怎么反应。
     *
     * @param ignoreWeight 无视权重
     * @param stopWeight   停下打招呼的权重
     * @param walkWeight   边走边反应的权重
     */
    public static ReactionType rollReaction(int ignoreWeight, int stopWeight, int walkWeight) {
        int total = ignoreWeight + stopWeight + walkWeight;
        if (total <= 0) {
            return ReactionType.IGNORE;
        }
        int roll = RANDOM.nextInt(total);
        if (roll < ignoreWeight) {
            return ReactionType.IGNORE;
        }
        return roll < ignoreWeight + stopWeight ? ReactionType.STOP_REACT : ReactionType.WALK_REACT;
    }

    /**
     * 停下转身跟玩家打招呼。
     *
     * <p>同步阻塞是有意的：它跑在移动回放的 {@code MidMovementCheck} 回调里，回放线程被卡多久，
     * 别人看到的「停顿」就有多久。
     *
     * @return 反应时对玩家的位置快照
     */
    public static PlayerSnapshot executeStopReaction(Character bot, Character player) {
        PlayerSnapshot snapshot = new PlayerSnapshot(player);

        // 这里不能用 interruptBotMovement：它会把中断标志留在 bot 上，污染下一次移动回放。
        // 回调返回 true 本身已经能止住包循环。
        injectArtificialStopPacket(bot);
        BotHelpers.blockingSleep(700);

        botFaceTowardsPoint(bot, player.getPosition());
        BotHelpers.blockingSleep(400);

        BotActions.bubble(bot, AMBIENT_LINES.get(RANDOM.nextInt(AMBIENT_LINES.size())));
        BotHelpers.blockingSleep(500 + RANDOM.nextInt(2000));

        return snapshot;
    }

    /**
     * 边走边冒个气泡，不打断移动。
     */
    public static void executeWalkReaction(Character bot) {
        if (bot == null || bot.getMap() == null) {
            return;
        }
        BotActions.bubble(bot, AMBIENT_LINES.get(RANDOM.nextInt(AMBIENT_LINES.size())));
    }
}
