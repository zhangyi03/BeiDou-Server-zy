package org.gms.soloMapling.ArtificialPlayer.BotRuntime;

import org.gms.client.Character;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.gms.soloMapling.ArtificialPlayer.GCMoveSystem.GCMovement;

import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;

public final class BotTaskMode {
    private static final Logger log = LoggerFactory.getLogger(BotTaskMode.class);
    public static final long NO_DEADLINE = 0L;
    public static final long COMMON_RECOVERY_BUDGET_MS = 5_000L;
    public static final long EXPLICIT_RECOVERY_BUDGET_MS = 60_000L;
    public static final long COMMAND_START_STAGGER_MIN_MS = 500L;
    public static final long COMMAND_START_STAGGER_MAX_MS = 2_000L;

    public enum OwnerType {
        TASK_LEASE,
        COMMON_RECOVERY,
        EXPLICIT_RECOVERY
    }

    private static final ConcurrentHashMap<Integer, Lease> ACTIVE_LEASES = new ConcurrentHashMap<>();

    /**
     * 命令持有标记。原实现挂在 BotSM#commandHold 上，本工程没有 BotSM 体系，
     * 改为本地集合承载同样语义：任务租约生效期间该 bot 不接受外部指令。
     */
    private static final Set<Integer> COMMAND_HELD = ConcurrentHashMap.newKeySet();

    static void setCommandHold(int botId, boolean hold) {
        if (hold) {
            COMMAND_HELD.add(botId);
        } else {
            COMMAND_HELD.remove(botId);
        }
    }

    public static boolean isCommandHeld(int botId) {
        return COMMAND_HELD.contains(botId);
    }

    private BotTaskMode() {
    }

    public static Lease tryAcquire(Collection<Character> bots) {
        Set<Integer> botIds = new LinkedHashSet<>();
        for (Character bot : bots) {
            if (bot != null) {
                botIds.add(bot.getId());
            }
        }
        return tryAcquireIds(botIds, OwnerType.TASK_LEASE, NO_DEADLINE);
    }

    public static Lease tryAcquire(Collection<Character> bots, long deadline, OwnerType ownerType) {
        if (ownerType == OwnerType.EXPLICIT_RECOVERY) {
            throw new IllegalArgumentException(
                    "EXPLICIT_RECOVERY must be installed via beginExplicitRecovery");
        }
        Set<Integer> botIds = new LinkedHashSet<>();
        for (Character bot : bots) {
            if (bot != null) {
                botIds.add(bot.getId());
            }
        }
        return tryAcquireIds(botIds, ownerType, deadline);
    }

    public static Lease tryAcquireRecovery(Character bot) {
        if (bot == null) {
            return null;
        }
        return tryAcquireIds(Set.of(bot.getId()), OwnerType.COMMON_RECOVERY,
                System.currentTimeMillis() + COMMON_RECOVERY_BUDGET_MS);
    }

    public static Lease beginExplicitRecovery(Character bot) {
        if (bot == null) {
            return null;
        }
        Lease lease = new Lease(Set.of(bot.getId()), OwnerType.EXPLICIT_RECOVERY,
                System.currentTimeMillis() + EXPLICIT_RECOVERY_BUDGET_MS);
        synchronized (ACTIVE_LEASES) {
            ACTIVE_LEASES.put(bot.getId(), lease);
        }
        return lease;
    }

    public static boolean isActive(Character bot) {
        return bot != null && isActive(bot.getId());
    }

    public static boolean isActive(int botId) {
        return ACTIVE_LEASES.containsKey(botId);
    }

    public static OwnerType ownerType(int botId) {
        Lease owner = ACTIVE_LEASES.get(botId);
        return owner == null ? null : owner.type;
    }

    static Lease tryAcquireIds(Collection<Integer> botIds) {
        return tryAcquireIds(botIds, OwnerType.TASK_LEASE, NO_DEADLINE);
    }

    private static Lease tryAcquireIds(Collection<Integer> botIds, OwnerType type, long deadline) {
        Set<Integer> ids = new LinkedHashSet<>(botIds);
        if (ids.isEmpty()) {
            return null;
        }
        Lease lease = new Lease(ids, type, deadline);
        synchronized (ACTIVE_LEASES) {
            if (ids.stream().anyMatch(ACTIVE_LEASES::containsKey)) {
                return null;
            }
            ids.forEach(id -> ACTIVE_LEASES.put(id, lease));
            return lease;
        }
    }

    static Lease tryAcquireIdsForTest(Collection<Integer> botIds, OwnerType type, long deadline) {
        return tryAcquireIds(botIds, type, deadline);
    }

    public static void cancel(Character bot) {
        if (bot != null) {
            cancel(bot.getId());
        }
    }

    public static void cancel(int botId) {
        cancelWithCause(botId, "cancel");
    }

    private static void cancelWithCause(int botId, String cause) {
        Lease removed = ACTIVE_LEASES.remove(botId);
        if (removed != null && removed.type != OwnerType.TASK_LEASE) {
            log.info("[bot-lease] dropped cause={} botId={} owner={} budgetLeftMs={}",
                    cause, botId, removed.type, removed.deadlineAt == NO_DEADLINE ? -1L
                            : removed.deadlineAt - System.currentTimeMillis());
        }
    }

    public static void releaseForMapChange(Character bot) {
        if (bot == null) {
            return;
        }
        cancelWithCause(bot.getId(), "map-change");
        clearCommandHold(bot);
    }

    private static void clearCommandHold(Character bot) {
        setCommandHold(bot.getId(), false);
    }

    public static void abortForEventExit(Character bot) {
        if (bot == null) {
            return;
        }
        cancelWithCause(bot.getId(), "event-exit");
        GCMovement.stop(bot);
        clearCommandHold(bot);
    }

    public static boolean releaseExpired(Character bot) {
        if (bot == null) {
            return false;
        }
        Lease owner = ACTIVE_LEASES.get(bot.getId());
        if (owner == null || owner.deadlineAt == NO_DEADLINE
                || System.currentTimeMillis() < owner.deadlineAt) {
            return false;
        }
        if (ACTIVE_LEASES.remove(bot.getId(), owner)) {
            if (owner.type != OwnerType.TASK_LEASE) {
                log.info("[bot-lease] dropped cause=expired botId={} owner={} budgetLeftMs={}",
                        bot.getId(), owner.type, owner.deadlineAt - System.currentTimeMillis());
            }
            GCMovement.stop(bot);
            clearCommandHold(bot);
            return true;
        }
        return false;
    }

    public static final class Lease {
        private final Set<Integer> botIds;
        private final OwnerType type;
        private final long deadlineAt;
        private final Set<Integer> staggeredStarts = ConcurrentHashMap.newKeySet();
        private final Set<Integer> retired = ConcurrentHashMap.newKeySet();

        private Lease(Set<Integer> botIds, OwnerType type, long deadlineAt) {
            this.botIds = Set.copyOf(botIds);
            this.type = type;
            this.deadlineAt = deadlineAt;
        }

        public OwnerType type() {
            return type;
        }

        public boolean hasDeadline() {
            return deadlineAt != NO_DEADLINE;
        }

        public boolean isActive() {
            if (deadlineAt != NO_DEADLINE && System.currentTimeMillis() >= deadlineAt) {
                return false;
            }
            boolean any = false;
            for (Integer id : botIds) {
                if (retired.contains(id)) {
                    continue;
                }
                any = true;
                if (ACTIVE_LEASES.get(id) != this) {
                    return false;
                }
            }
            return any;
        }

        public boolean retire(int botId) {
            if (!botIds.contains(botId) || !retired.add(botId)) {
                return false;
            }
            if (ACTIVE_LEASES.remove(botId, this)) {
                setCommandHold(botId, false);
            }
            return true;
        }

        public boolean awaitInitialCommandStart(Character bot) {
            if (bot == null || !botIds.contains(bot.getId()) || !isActive()) {
                return false;
            }
            if (!staggeredStarts.add(bot.getId())) {
                return isActive();
            }
            long delay = ThreadLocalRandom.current().nextLong(
                    COMMAND_START_STAGGER_MIN_MS, COMMAND_START_STAGGER_MAX_MS + 1L);
            try {
                Thread.sleep(delay);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return false;
            }
            return isActive();
        }

        public boolean takeOver(Collection<Character> bots) {
            if (!isActive()) {
                return false;
            }
            for (Character bot : bots) {
                if (bot == null || !botIds.contains(bot.getId()) || ACTIVE_LEASES.get(bot.getId()) != this) {
                    return false;
                }
                GCMovement.stop(bot);
                setCommandHold(bot.getId(), true);
            }
            return isActive();
        }

        public void release(Collection<Character> bots) {
            for (Character bot : bots) {
                if (bot != null && botIds.contains(bot.getId())
                        && ACTIVE_LEASES.remove(bot.getId(), this)) {
                    setCommandHold(bot.getId(), false);
                }
            }
        }

        public void release(Character bot) {
            if (bot != null) {
                release(Set.of(bot));
            }
        }

        public void finishExplicitRecovery() {
            for (Integer botId : botIds) {
                if (ACTIVE_LEASES.remove(botId, this)) {
                    setCommandHold(botId, false);
                }
            }
        }

        void releaseOwnershipForTest() {
            botIds.forEach(id -> ACTIVE_LEASES.remove(id, this));
        }
    }
}
