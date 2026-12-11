package org.gms.soloMapling.ArtificialPlayer.BotTypes.OPQ;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;

final class OrbisLoungeJobs implements AutoCloseable {
    private static final Logger log = LoggerFactory.getLogger(OrbisLoungeJobs.class);
    private final Executor executor;
    private final Map<Integer, Job> jobs = new HashMap<>();
    private final Map<Integer, Long> retryAt = new HashMap<>();
    private final Map<Integer, Integer> attempts = new HashMap<>();
    private boolean closed;
    private volatile LinkageError linkageFailure;

    OrbisLoungeJobs(Executor executor) {
        this.executor = executor;
    }

    void reap(long now) {
        jobs.entrySet().removeIf(entry -> {
            Job job = entry.getValue();
            if (!job.finished.isDone()) {
                return false;
            }
            retryAt.put(entry.getKey(), now + 2_000L);
            return true;
        });
    }

    boolean available(int botId, long now) {
        return !closed && !jobs.containsKey(botId) && now >= retryAt.getOrDefault(botId, 0L);
    }

    boolean busy(int botId) {
        return jobs.containsKey(botId);
    }

    boolean targets(int mapId) {
        return jobs.values().stream().anyMatch(job -> job.mapId == mapId);
    }

    boolean isEmpty() {
        return jobs.isEmpty();
    }

    int attempts(int botId) {
        return attempts.getOrDefault(botId, 0);
    }

    LinkageError linkageFailure() {
        return linkageFailure;
    }

    boolean submit(int botId, int mapId, Runnable action) {
        if (!available(botId, System.currentTimeMillis())) {
            return false;
        }
        Job job = new Job(mapId);
        jobs.put(botId, job);
        attempts.merge(botId, 1, Integer::sum);
        try {
            executor.execute(() -> {
                synchronized (job) {
                    if (job.stopping) {
                        job.finished.complete(null);
                        return;
                    }
                    job.thread = Thread.currentThread();
                }
                try {
                    action.run();
                } catch (Throwable error) {
                    if (error instanceof LinkageError linkage) {
                        linkageFailure = linkage;
                    }
                    log.error("[nvshen] lounge-job-failed bot={} target={}", botId, mapId, error);
                } finally {
                    synchronized (job) {
                        job.thread = null;
                    }
                    job.finished.complete(null);
                }
            });
        } catch (RuntimeException rejected) {
            jobs.remove(botId);
            job.finished.complete(null);
            throw rejected;
        }
        return true;
    }

    @Override
    public void close() {
        closed = true;
        for (Job job : jobs.values()) {
            synchronized (job) {
                job.stopping = true;
                if (job.thread != null) {
                    job.thread.interrupt();
                } else {
                    job.finished.complete(null);
                }
            }
        }
        for (Job job : jobs.values()) {
            job.finished.join();
        }
        jobs.clear();
    }

    private static final class Job {
        final int mapId;
        final CompletableFuture<Void> finished = new CompletableFuture<>();
        Thread thread;
        boolean stopping;

        Job(int mapId) {
            this.mapId = mapId;
        }
    }
}
