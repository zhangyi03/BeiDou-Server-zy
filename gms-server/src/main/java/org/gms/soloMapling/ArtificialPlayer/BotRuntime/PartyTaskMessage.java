package org.gms.soloMapling.ArtificialPlayer.BotRuntime;

import org.gms.client.Character;
import org.gms.scripting.event.EventInstanceManager;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.gms.soloMapling.ArtificialPlayer.BotCommandsPack.SocialCommands;
import org.gms.soloMapling.server.ExecutorServiceManager;
import org.gms.util.PacketCreator;

import java.util.List;

public final class PartyTaskMessage {
    private static final Logger log = LoggerFactory.getLogger(PartyTaskMessage.class);
    private static final String STAGE_COMPLETION_NOTICE = "当前阶段已完成。";
    private static final String STAGE_START_TIME_PREFIX = "partyTaskStartTime:";

    public static final boolean CLIENT_YELLOW_OUTPUT_ENABLED = false;
    public static final boolean SERVER_LOG_OUTPUT_ENABLED = true;

    private PartyTaskMessage() {
    }

    public static void publish(Character leader, String task, String message) {
        if (SERVER_LOG_OUTPUT_ENABLED) {
            log.info("[party-task-message] task={} leader={}({}) map={} message={}",
                    task,
                    leader == null ? "unknown" : leader.getName(),
                    leader == null ? -1 : leader.getId(),
                    leader == null ? -1 : leader.getMapId(),
                    message);
        }
        if (leader == null) {
            return;
        }
        boolean stageCompletion = isStageCompletionMessage(message);
        if (CLIENT_YELLOW_OUTPUT_ENABLED || stageCompletion) {
            leader.yellowMessage(message);
            log.info("[party-task-yellow] task={} leader={}({}) map={} message={}",
                    task, leader.getName(), leader.getId(), leader.getMapId(), message);
        }
        if (stageCompletion) {
            String notice = stageCompletionNotice(leader, task);
            leader.yellowMessage(notice);
            log.info("[party-task-yellow] task={} leader={}({}) map={} notice={}",
                    task, leader.getName(), leader.getId(), leader.getMapId(), notice);
        }
    }

    public static void markStageStarted(EventInstanceManager eim, String task) {
        if (eim != null && task != null && !task.isBlank()) {
            eim.setProperty(STAGE_START_TIME_PREFIX + task, Long.toString(System.currentTimeMillis()));
        }
    }

    public static void markStageStarted(Character leader, String task) {
        markStageStarted(eventInstance(leader), task);
    }

    private static String stageCompletionNotice(Character leader, String task) {
        EventInstanceManager eim = eventInstance(leader);
        if (eim == null || task == null || task.isBlank()) {
            return STAGE_COMPLETION_NOTICE;
        }
        String key = STAGE_START_TIME_PREFIX + task;
        String startedAt = eim.getProperty(key);
        eim.setProperty(key, "");
        try {
            long elapsedSeconds = Math.max(0L,
                    (System.currentTimeMillis() - Long.parseLong(startedAt)) / 1000L);
            return STAGE_COMPLETION_NOTICE.substring(0, STAGE_COMPLETION_NOTICE.length() - 1)
                    + "，耗时" + (elapsedSeconds / 60L) + "分" + (elapsedSeconds % 60L) + "秒。";
        } catch (RuntimeException ignored) {
            return STAGE_COMPLETION_NOTICE;
        }
    }

    private static EventInstanceManager eventInstance(Character leader) {
        return leader == null ? null : leader.getEventInstance();
    }

    static boolean isStageCompletionMessage(String message) {
        if (message == null) {
            return false;
        }
        return (message.contains("已把 ") && message.contains("请队长点击") && message.contains("完成结算"))
                || message.contains("完成，传送门已开启")
                || message.contains("第六关完成，队长与机器人已进入第七关")
                || message.contains("已自动完成实际判定，通往下一阶段的传送门已开启");
    }

    public static void publishClientYellow(Character leader, String task, String message) {
        publish(leader, task, message);
        if (!CLIENT_YELLOW_OUTPUT_ENABLED && leader != null) {
            leader.yellowMessage(message);
        }
    }

    public static boolean speakAsBot(Character bot, String task, String text) {
        if (bot == null || bot.getMap() == null || text == null || text.isBlank()) {
            return false;
        }
        log.info("[party-task-speak] task={} bot={} botName={} map={} text={}",
                task, bot.getId(), bot.getName(), bot.getMapId(), text);
        try {
            bot.getMap().broadcastBotMessage(bot,
                    PacketCreator.getChatText(bot.getId(), text, bot.isGM(), (byte) 0), true);
            return true;
        } catch (Throwable t) {
            log.warn("[party-task-speak] speak-failed task={} bot={} exc={}", task, bot.getId(), t.toString());
            return false;
        }
    }

    public static boolean speakLeaderReminder(Character leader, List<Character> candidates, String task,
                                              String text) {
        if (candidates == null || candidates.isEmpty() || text == null || text.isBlank()) {
            return false;
        }
        Character sameMap = null;
        Character anyOnline = null;
        for (Character bot : candidates) {
            if (bot == null || !bot.isLoggedInWorld() || bot.getMap() == null) {
                continue;
            }
            if (anyOnline == null) {
                anyOnline = bot;
            }
            if (leader != null && bot.getMap() == leader.getMap()) {
                sameMap = bot;
                break;
            }
        }
        Character speaker = sameMap != null ? sameMap : anyOnline;
        return speaker != null && speakAsBot(speaker, task, text);
    }

    public static boolean speakLeaderReminder(Character leader, String task, String text) {
        if (leader == null) {
            return false;
        }
        EventInstanceManager eim = leader.getEventInstance();
        List<Character> onMap = PartyTaskWorkers.eventBotsOnMap(eim, leader.getMap());
        if (!onMap.isEmpty() && speakLeaderReminder(leader, onMap, task, text)) {
            return true;
        }
        return speakLeaderReminder(leader, PartyTaskWorkers.eventBots(eim), task, text);
    }

    public static void botsAcknowledge(List<Character> bots, String commandName) {
        botsAcknowledge(bots, commandName, "收到！开始执行" + commandName + "命令！");
    }

    public static void botsAcknowledge(List<Character> bots, String commandName, String line) {
        if (bots == null || bots.isEmpty() || line == null || line.isBlank()) {
            return;
        }
        String taskTag = commandName == null ? "" : commandName;
        ExecutorServiceManager.runAsync(() -> {
            for (Character bot : bots) {
                if (bot == null || !bot.isLoggedInWorld()) {
                    continue;
                }
                try {
                    SocialCommands.BotSpeak(bot, line);
                } catch (RuntimeException speakFailure) {
                    log.info("[party-task-ack] bot={} speak-failed command={}",
                            bot.getId(), taskTag, speakFailure);
                }
                try {
                    Thread.sleep(300L);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    return;
                }
            }
            log.info("[party-task-ack] command={} acknowledged-by={} bots line={}",
                    taskTag, bots.size(), line);
        });
    }
}
