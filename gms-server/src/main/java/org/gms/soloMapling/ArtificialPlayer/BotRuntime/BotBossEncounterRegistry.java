package org.gms.soloMapling.ArtificialPlayer.BotRuntime;

/**
 * Boss 战状态登记表（占位实现）。
 *
 * <p>上游（open-source 的 {@code soloMapling.ArtificialPlayer.BotRuntime.BotBossEncounterRegistry}，798 行）
 * 维护「机器人打 Boss 时的攻击节奏/高伤窗口/减益预算」等状态，供 BotAttackDriver、BotAttackEffects、
 * BotBuffDriver、StatEffect 共同读写。BeiDou 的攻击链路是另一套实现（没有 BotSM / CharacterStorage），
 * 整体移植会把这些依赖一并拖进来，因此这里只保留 {@link BotMapChangeLifecycle} 换图清理所需的两个入口，
 * 且为无操作——BeiDou 侧没有对应的状态可清。
 *
 * <p>后续若真要把上游的 Boss 战节奏带过来，从 open-source 整体移植本类并补齐调用点即可。
 */
public final class BotBossEncounterRegistry {

    private BotBossEncounterRegistry() {
    }

    /** 换图时清理该机器人的 Boss 战（持续性攻击状态、减益预算）。占位：无状态可清。 */
    public static void clearBotBossCombat(int botId) {
        // no-op placeholder, see class javadoc
    }

    /** 换图时清理该队长的「高伤窗口」标记。占位：无状态可清。 */
    public static void clearBossMode(int leaderId) {
        // no-op placeholder, see class javadoc
    }
}
