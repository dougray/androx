// SPDX-License-Identifier: AGPL-3.0-only
// Copyright (C) 2026 dugcanlift
package org.androx.web;

import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.androx.join.ClusterNode;
import org.androx.join.Peer;
import org.androx.node.NodeStats;

/**
 * Samples this node and every trusted peer into the history, on a timer. The web API only reads the
 * history, so a browser can never make the node talk to the network on demand.
 */
public final class StatsSampler implements AutoCloseable {
    private final ClusterNode node;
    private final StatsHistory history;
    private final Clock clock;
    private static final int PARALLEL = 4;
    private static final long ROUND_BUDGET_SECONDS = 20;
    private final ExecutorService pool = Executors.newFixedThreadPool(PARALLEL, r -> {
        Thread t = new Thread(r, "androx-sampler-peer");
        t.setDaemon(true);
        return t;
    });
    private Thread thread;

    public StatsSampler(ClusterNode node, StatsHistory history, Clock clock) {
        this.node = node;
        this.history = history;
        this.clock = clock;
    }

    public void sampleOnce() {
        NodeStats self = node.localStats();
        history.record(node.nodeId(), new StatsHistory.Sample(clock.instant(), true, self.cpuPercent(),
                self.memFreeBytes(), self.batteryPercent()));
        // Peers are asked at the same time (a few at once), so slow or unreachable ones do not make the
        // others' graphs stale. A peer that does not answer within the round's budget is shown offline.
        List<Callable<Void>> jobs = new ArrayList<>();
        for (Peer p : node.peers()) {
            jobs.add(() -> {
                try {
                    NodeStats s = node.statusOf(p.nodeId());
                    history.record(p.nodeId(), new StatsHistory.Sample(clock.instant(), true, s.cpuPercent(),
                            s.memFreeBytes(), s.batteryPercent()));
                } catch (RuntimeException e) {
                    history.record(p.nodeId(), StatsHistory.Sample.offline(clock.instant()));
                }
                return null;
            });
        }
        try {
            pool.invokeAll(jobs, ROUND_BUDGET_SECONDS, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    /** Starts sampling every intervalMillis on a daemon thread. */
    public synchronized void start(long intervalMillis) {
        if (thread != null) return;
        thread = new Thread(() -> {
            while (!Thread.currentThread().isInterrupted()) {
                try {
                    sampleOnce();
                    Thread.sleep(intervalMillis);
                } catch (InterruptedException e) {
                    return;
                } catch (RuntimeException e) {
                    // keep sampling; one bad round must not stop the graphs
                }
            }
        }, "androx-sampler");
        thread.setDaemon(true);
        thread.start();
    }

    @Override
    public synchronized void close() {
        if (thread != null) thread.interrupt();
        thread = null;
        pool.shutdownNow();
    }
}
