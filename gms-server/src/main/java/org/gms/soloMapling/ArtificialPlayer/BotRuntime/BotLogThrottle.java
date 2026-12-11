package org.gms.soloMapling.ArtificialPlayer.BotRuntime;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

public final class BotLogThrottle {

    public static final long DEFAULT_INTERVAL_MS = 10_000L;

    private static final Map<String, Long> LAST_AT = new ConcurrentHashMap<>();

    private BotLogThrottle() {
    }

    public static boolean due(String key) {
        return due(key, DEFAULT_INTERVAL_MS);
    }

    public static boolean due(String key, long intervalMs) {
        if (key == null || intervalMs <= 0L) {
            return true;
        }
        long now = System.currentTimeMillis();
        Long last = LAST_AT.get(key);
        if (last != null && now - last < intervalMs) {
            return false;
        }
        LAST_AT.put(key, now);
        return true;
    }

    public static void reset(String key) {
        if (key != null) {
            LAST_AT.remove(key);
        }
    }
}
