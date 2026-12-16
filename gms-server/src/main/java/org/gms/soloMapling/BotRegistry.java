package org.gms.soloMapling;

import java.util.Collection;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import org.gms.client.Character;
import org.gms.soloMapling.ArtificialPlayer.BotType;

/**
 * 当前在线的机器人登记表。
 *
 * <p>为什么需要它：服务端的很多入口（组队邀请、聊天、交易请求）拿到的是 {@code Character}，
 * 它们需要判断「这个角色是不是机器人」。判断方式不能看 {@code client} —— 机器人也有一个
 * 无头 {@code BotClient}，真实的玩家客户端反而更难区分。
 *
 * <p>由 {@code BotService} 在上线/下线时维护，其它地方只读。
 *
 * @author WorkBuddy
 * @since 2026-11-02
 */
public final class BotRegistry {

    private static final Map<Integer, Character> BOTS = new ConcurrentHashMap<>();
    private static final Map<Integer, String> BOT_TYPES = new ConcurrentHashMap<>();
    /**
     * 组队任务机器人（OPQ/KPQ/HPQ）：副本会给队员发经验，等级被顶出任务区间后就进不去了，
     * 所以对这些类型的机器人冻结经验获取（对齐上游 PartyQuestBot 语义）。
     */
    private static final Set<Integer> PARTY_QUEST_BOTS = ConcurrentHashMap.newKeySet();

    private BotRegistry() {
    }

    public static void register(Character bot) {
        register(bot, null);
    }

    public static void register(Character bot, String botType) {
        if (bot == null) {
            return;
        }
        BOTS.put(bot.getId(), bot);
        if (botType != null && !botType.isBlank()) {
            BOT_TYPES.put(bot.getId(), botType);
            if (BotType.OPQ_BOT.name().equalsIgnoreCase(botType)
                    || BotType.KPQ_BOT.name().equalsIgnoreCase(botType)
                    || BotType.HPQ_BOT.name().equalsIgnoreCase(botType)) {
                PARTY_QUEST_BOTS.add(bot.getId());
            }
        }
    }

    public static void unregister(int botId) {
        BOTS.remove(botId);
        BOT_TYPES.remove(botId);
        PARTY_QUEST_BOTS.remove(botId);
    }

    public static boolean isBot(int characterId) {
        return BOTS.containsKey(characterId);
    }

    public static Character get(int characterId) {
        return BOTS.get(characterId);
    }

    /** 上线时登记的行为类型码；未登记或没有类型时返回 {@code null}。 */
    public static String typeOf(int characterId) {
        return BOT_TYPES.get(characterId);
    }

    public static boolean isPartyQuestBot(Character chr) {
        return chr != null && PARTY_QUEST_BOTS.contains(chr.getId());
    }

    public static Collection<Character> all() {
        return BOTS.values();
    }

    public static int size() {
        return BOTS.size();
    }

    public static void clear() {
        BOTS.clear();
        BOT_TYPES.clear();
        PARTY_QUEST_BOTS.clear();
    }
}
