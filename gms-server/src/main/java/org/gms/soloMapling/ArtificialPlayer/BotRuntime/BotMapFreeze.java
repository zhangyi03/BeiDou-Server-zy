package org.gms.soloMapling.ArtificialPlayer.BotRuntime;

import java.util.Collection;
import java.util.Collections;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

public final class BotMapFreeze {
    private static final ConcurrentMap<Integer, Set<Integer>> FROZEN_MAPS = new ConcurrentHashMap<>();

    private BotMapFreeze() {
    }

    public static boolean isFrozen(int mapId) {
        return FROZEN_MAPS.containsKey(mapId);
    }

    public static boolean isFrozen(int mapId, int botId) {
        Set<Integer> exemptions = FROZEN_MAPS.get(mapId);
        return exemptions != null && !exemptions.contains(botId);
    }

    public static boolean freeze(int mapId) {
        return freeze(mapId, Collections.emptySet());
    }

    public static boolean freeze(int mapId, Collection<Integer> exemptBotIds) {
        Set<Integer> exemptions;
        if (exemptBotIds == null || exemptBotIds.isEmpty()) {
            exemptions = Collections.emptySet();
        } else {
            exemptions = Set.copyOf(exemptBotIds);
        }
        return FROZEN_MAPS.put(mapId, exemptions) == null;
    }

    public static boolean unfreeze(int mapId) {
        return FROZEN_MAPS.remove(mapId) != null;
    }

    public static int count() {
        return FROZEN_MAPS.size();
    }

    public static Set<Integer> snapshot() {
        return Set.copyOf(FROZEN_MAPS.keySet());
    }

    public static void clear() {
        FROZEN_MAPS.clear();
    }
}
