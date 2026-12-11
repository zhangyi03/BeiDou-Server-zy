package org.gms.soloMapling.ArtificialPlayer.BotTypes.OPQ;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import org.gms.client.Character;
import org.gms.scripting.npc.NPCScriptManager;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public final class OrbisReturnGate {
    private static final Logger log = LoggerFactory.getLogger(OrbisReturnGate.class);

    public static final String LOUNGE_RETURN = "lounge-return";
    public static final String LOUNGE_SETTLE = "lounge-settle";
    public static final String STORAGE_RETURN = "storage-return";
    public static final String SEALED_RETURN = "sealed-return";
    public static final String WALK_RETURN = "walk-return";
    public static final String WAYUP_RETURN = "wayup-return";

    private static final Map<String, Long> GATE = new ConcurrentHashMap<>();

    private static final Map<String, Long> BLOCKED_SINCE = new ConcurrentHashMap<>();

    public static void clearAll() {
        GATE.clear();
        BLOCKED_SINCE.clear();
    }

    public static void clear(String key) {
        GATE.remove(key);
    }

    public static boolean tapGateOpen(Character leader, String key) {
        if (dialogSettled(leader)) {
            BLOCKED_SINCE.remove(key);
            return true;
        }
        if (BLOCKED_SINCE.putIfAbsent(key, System.currentTimeMillis()) == null) {
            log.info("[nvshen] npc-tap-gate-wait key={} leader={}（上一个易克对话窗还没点掉，本拍不代点"
                            + "——连发第二发 NPC_TALK 会让客户端闪退）",
                    key, leader == null ? -1 : leader.getId());
        }
        return false;
    }

    public static boolean arm(String key) {
        return GATE.putIfAbsent(key, System.currentTimeMillis()) == null;
    }

    public static boolean armed(String key) {
        return GATE.containsKey(key);
    }

    public static boolean dialogSettled(Character leader) {
        if (leader == null || leader.getClient() == null) {
            return false;
        }
        return NPCScriptManager.getInstance().getCM(leader.getClient()) == null;
    }


    private OrbisReturnGate() {
    }
}
