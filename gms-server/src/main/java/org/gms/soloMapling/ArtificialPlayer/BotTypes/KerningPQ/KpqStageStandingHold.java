package org.gms.soloMapling.ArtificialPlayer.BotTypes.KerningPQ;

import org.gms.client.Character;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.gms.soloMapling.ArtificialPlayer.BotRuntime.PartyTaskMessage;

import java.util.List;
import java.util.function.BiConsumer;
import java.util.function.BooleanSupplier;

public final class KpqStageStandingHold {
    private static final Logger log = LoggerFactory.getLogger(KpqStageStandingHold.class);

    static final long HOLD_MS = 2_000L;
    static final long POLL_MS = 100L;
    static final long SETTLE_GRACE_MS = 1_500L;
    static final int REPAIR_MAX = 3;
    static final int PLACEMENT_BROKEN_MAX_ROUNDS = 3;

    record Timing(long holdMs, long pollMs, long settleGraceMs, int repairMax, int placementBrokenMaxRounds) {
        static final Timing DEFAULT = new Timing(HOLD_MS, POLL_MS, SETTLE_GRACE_MS, REPAIR_MAX,
                PLACEMENT_BROKEN_MAX_ROUNDS);
    }

    @FunctionalInterface
    public interface StandingCheck {
        boolean standing(Character bot, int areaIndex);
    }

    private KpqStageStandingHold() {
    }

    public static boolean await(Character leader, String task, List<Character> workers, List<Integer> assignedAreas,
                                BooleanSupplier canContinue, StandingCheck standing,
                                BooleanSupplier placementAccepted, BiConsumer<Character, Integer> reNavigate) {
        return await(leader, task, workers, assignedAreas, canContinue, standing, placementAccepted, reNavigate,
                "机器人已全部站到正确点位上，站位已确认，正在开启传送门…");
    }

    public static boolean await(Character leader, String task, List<Character> workers, List<Integer> assignedAreas,
                                BooleanSupplier canContinue, StandingCheck standing,
                                BooleanSupplier placementAccepted, BiConsumer<Character, Integer> reNavigate,
                                String successMessage) {
        return await(leader, task, workers, assignedAreas, canContinue, standing, placementAccepted, reNavigate,
                Timing.DEFAULT, successMessage);
    }

    static boolean await(Character leader, String task, List<Character> workers, List<Integer> assignedAreas,
                         BooleanSupplier canContinue, StandingCheck standing,
                         BooleanSupplier placementAccepted, BiConsumer<Character, Integer> reNavigate,
                         Timing timing) {
        return await(leader, task, workers, assignedAreas, canContinue, standing, placementAccepted, reNavigate,
                timing, "机器人已全部站到正确点位上，站位已确认，正在开启传送门…");
    }

    static boolean await(Character leader, String task, List<Character> workers, List<Integer> assignedAreas,
                         BooleanSupplier canContinue, StandingCheck standing,
                         BooleanSupplier placementAccepted, BiConsumer<Character, Integer> reNavigate,
                         Timing timing, String successMessage) {
        long holdStartedAt = 0L;
        long brokenAt = 0L;
        long retryAt = System.currentTimeMillis() + timing.settleGraceMs();
        int brokenRounds = 0;
        int repairs = 0;
        while (canContinue.getAsBoolean()) {
            long now = System.currentTimeMillis();
            boolean workersStanding = allStanding(workers, assignedAreas, standing);
            if (workersStanding && placementAccepted.getAsBoolean()) {
                brokenAt = 0L;
                if (holdStartedAt == 0L) {
                    holdStartedAt = now;
                } else if (now - holdStartedAt >= timing.holdMs()) {
                    speak(leader, task, successMessage);
                    return true;
                }
            } else {
                holdStartedAt = 0L;
                if (workersStanding) {
                    brokenAt = brokenAt == 0L ? now : brokenAt;
                    if (now - brokenAt >= timing.settleGraceMs()) {
                        if (brokenRounds >= timing.placementBrokenMaxRounds()) {
                            logSnapshot(task, "placement-broken", workers, assignedAreas, standing);
                            speak(leader, task, "站位被其它队员或重复占位破坏，未开启传送门。");
                            return false;
                        }
                        brokenRounds++;
                        logSnapshot(task, "placement-broken-retry", workers, assignedAreas, standing);
                        log.info("[{}] placement-broken-retry round={}/{}", task, brokenRounds,
                                timing.placementBrokenMaxRounds());
                        speak(leader, task, "我们已经站好了，但还有其它角色站在判定区域内；"
                                + "请先离开，正在重试（" + brokenRounds + "/"
                                + timing.placementBrokenMaxRounds() + "）。");
                        brokenAt = now;
                    }
                } else {
                    brokenAt = 0L;
                    if (now >= retryAt) {
                        logSnapshot(task, "stand-hold-miss", workers, assignedAreas, standing);
                        if (repairs >= timing.repairMax()) {
                            log.warn("[{}] stand-hold-exhausted repairs={}", task, repairs);
                            return false;
                        }
                        repairs++;
                        for (int index = 0; index < workers.size(); index++) {
                            Character worker = workers.get(index);
                            int areaIndex = assignedAreas.get(index);
                            if (standing.standing(worker, areaIndex)) {
                                continue;
                            }
                            log.info("[{}] stand-repair round={} bot={} area={} pos={}", task, repairs,
                                    worker.getId(), areaIndex, worker.getPosition());
                            reNavigate.accept(worker, areaIndex);
                        }
                        retryAt = System.currentTimeMillis() + timing.settleGraceMs();
                    }
                }
            }
            if (!pause(timing.pollMs())) {
                return false;
            }
        }
        return false;
    }

    private static boolean allStanding(List<Character> workers, List<Integer> assignedAreas,
                                       StandingCheck standing) {
        if (workers == null || assignedAreas == null || workers.isEmpty()
                || workers.size() != assignedAreas.size()) {
            return false;
        }
        for (int index = 0; index < workers.size(); index++) {
            if (!standing.standing(workers.get(index), assignedAreas.get(index))) {
                return false;
            }
        }
        return true;
    }

    private static void speak(Character leader, String task, String message) {
        if (!PartyTaskMessage.speakLeaderReminder(leader, task, message)) {
            PartyTaskMessage.publish(leader, task, message);
        }
    }

    private static void logSnapshot(String task, String event, List<Character> workers,
                                    List<Integer> assignedAreas, StandingCheck standing) {
        if (workers == null || assignedAreas == null) {
            return;
        }
        for (int index = 0; index < workers.size(); index++) {
            Character worker = workers.get(index);
            int areaIndex = index < assignedAreas.size() ? assignedAreas.get(index) : -1;
            log.info("[{}] {} bot={} area={} standing={} pos={}", task, event, worker.getId(), areaIndex,
                    areaIndex >= 0 && standing.standing(worker, areaIndex), worker.getPosition());
        }
    }

    private static boolean pause(long pollMs) {
        try {
            Thread.sleep(pollMs);
            return true;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        }
    }
}
