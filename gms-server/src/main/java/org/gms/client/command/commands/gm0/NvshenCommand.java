package org.gms.client.command.commands.gm0;

import org.gms.client.Client;
import org.gms.client.command.Command;

import org.gms.soloMapling.ArtificialPlayer.BotTypes.OPQ.OrbisPqTask;

/**
 * 天空女神之塔组队任务（Orbis PQ）机器人驱动命令。
 *
 * <p>由副本内的队长执行，任务链按当前地图自动派发对应的 {@code OrbisStage*Task}，
 * 跑完一关等队伍跟进到下一张图再继续。
 */
public class NvshenCommand extends Command {

    {
        setDescription("天空女神之塔组队任务机器人按对应流程执行。");
    }

    @Override
    public void execute(Client client, String[] params) {
        if (client == null || client.getPlayer() == null) {
            return;
        }
        OrbisPqTask.start(client.getPlayer());
    }
}
