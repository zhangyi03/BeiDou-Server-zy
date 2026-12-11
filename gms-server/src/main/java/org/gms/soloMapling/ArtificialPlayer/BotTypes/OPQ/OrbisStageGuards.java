package org.gms.soloMapling.ArtificialPlayer.BotTypes.OPQ;

import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

public final class OrbisStageGuards {

    private static final Set<Integer> ESCORT_DISPATCHED = ConcurrentHashMap.newKeySet();

    private static final Map<String, Long> NPC_TRIGGERS = new ConcurrentHashMap<>();

    public static boolean claimEscortDispatch(int botId) {
        return ESCORT_DISPATCHED.add(botId);
    }

    public static void clearEscortDispatch() {
        ESCORT_DISPATCHED.clear();
    }

    public static Long npcLastFiredAt(String key) {
        return NPC_TRIGGERS.get(key);
    }

    public static void markNpcFired(String key, long now) {
        NPC_TRIGGERS.put(key, now);
    }

    private OrbisStageGuards() {
    }
}
