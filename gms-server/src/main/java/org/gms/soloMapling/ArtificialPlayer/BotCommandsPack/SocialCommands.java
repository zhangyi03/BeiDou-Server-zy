package org.gms.soloMapling.ArtificialPlayer.BotCommandsPack;

import org.gms.client.Character;
import org.gms.util.PacketCreator;

/**
 * 机器人的说话与气泡。
 *
 * <p>上游版本还带「社交开关门控」（{@code BotRuntimeGates.socialEnabled}）和中文文本过滤
 * （{@code BotSpeechChineseFilter}），本工程没有这两套依赖，这里直接广播。
 * OPQ 用到的只有 {@link #BotSpeak} 和 {@link #BotChatbubble} 两个入口。
 *
 * @author WorkBuddy
 */
public final class SocialCommands {

    private SocialCommands() {
    }

    /**
     * 机器人说一句话（进聊天栏）。
     */
    public static void BotSpeak(Character fakechar, String message) {
        BotFullChat(fakechar, message);
    }

    /**
     * 机器人冒一个气泡。
     */
    public static void BotChatbubble(Character fakechar, String message) {
        if (fakechar == null || message == null || fakechar.getMap() == null) {
            return;
        }
        fakechar.getMap().broadcastBotMessage(fakechar,
                PacketCreator.getChatText(fakechar.getId(), message, false, 1), true);
    }

    /**
     * 机器人往聊天栏发消息（不带气泡）。
     */
    public static void BotFullChat(Character fakechar, String message) {
        if (fakechar == null || message == null || fakechar.getMap() == null) {
            return;
        }
        fakechar.getMap().broadcastBotMessage(fakechar,
                PacketCreator.getChatText(fakechar.getId(), message, fakechar.isGM(), 0), true);
    }
}
