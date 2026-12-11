package org.gms.soloMapling.ArtificialPlayer.BotRuntime;

import org.gms.client.Character;
import org.gms.scripting.event.EventInstanceManager;
import org.gms.server.maps.MapleMap;
import org.gms.soloMapling.ArtificialPlayer.BotHelpers;

import java.util.List;

public final class PartyTaskWorkers {
    private PartyTaskWorkers() {
    }

    public static boolean isEligibleBot(Character member) {
        return member != null && BotHelpers.isBot(member) && member.isLoggedInWorld() && member.isAlive();
    }

    public static List<Character> eventBots(EventInstanceManager eim) {
        if (eim == null || eim.getPlayers() == null) {
            return List.of();
        }
        return eim.getPlayers().stream().filter(PartyTaskWorkers::isEligibleBot).toList();
    }

    public static List<Character> eventBotsOnMap(EventInstanceManager eim, MapleMap map) {
        if (map == null) {
            return List.of();
        }
        return eventBots(eim).stream().filter(bot -> bot.getMap() == map).toList();
    }
}
