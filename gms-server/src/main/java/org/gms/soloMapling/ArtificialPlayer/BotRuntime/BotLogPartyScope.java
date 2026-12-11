package org.gms.soloMapling.ArtificialPlayer.BotRuntime;

import org.apache.logging.log4j.ThreadContext;
import org.gms.client.Character;

public final class BotLogPartyScope {

    public static final String CONTEXT_KEY = "botLogScope";

    public static final String CONTEXT_MUTE = "mute";

    private enum FocusKind { NONE, PARTY, MAP }

    private static volatile FocusKind focusKind = FocusKind.NONE;
    private static volatile int focusPartyId = -1;
    private static volatile int focusMapId = -1;

    private BotLogPartyScope() {
    }

    public static boolean active() {
        return focusKind != FocusKind.NONE;
    }

    public static int focusPartyId() {
        return focusPartyId;
    }

    public static int focusMapId() {
        return focusMapId;
    }

    public static boolean isMapScope() {
        return focusKind == FocusKind.MAP;
    }

    public static void setFocusPartyId(int partyId) {
        if (partyId > 0) {
            focusKind = FocusKind.PARTY;
            focusPartyId = partyId;
            focusMapId = -1;
        } else {
            clear();
        }
    }

    public static void setFocusMapId(int mapId) {
        if (mapId > 0) {
            focusKind = FocusKind.MAP;
            focusMapId = mapId;
            focusPartyId = -1;
        } else {
            clear();
        }
    }

    public static void clear() {
        focusKind = FocusKind.NONE;
        focusPartyId = -1;
        focusMapId = -1;
    }

    public static boolean isAllowed(int botPartyId, int botMapId) {
        return switch (focusKind) {
            case PARTY -> botPartyId == focusPartyId;
            case MAP -> botMapId == focusMapId;
            case NONE -> false;
        };
    }

    public static void beginTick(Character bot) {
        applyScope(bot == null ? -1 : bot.getPartyId(), bot == null ? -1 : bot.getMapId());
    }

    public static void applyScope(int botPartyId, int botMapId) {
        if (!isAllowed(botPartyId, botMapId)) {
            ThreadContext.put(CONTEXT_KEY, CONTEXT_MUTE);
        }
    }

    public static void endTick() {
        ThreadContext.remove(CONTEXT_KEY);
    }

    public static boolean allows(Character bot) {
        return bot != null && isAllowed(bot.getPartyId(), bot.getMapId());
    }
}
