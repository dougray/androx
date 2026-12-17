// SPDX-License-Identifier: AGPL-3.0-only
// Copyright (C) 2026 dugcanlift
package org.androx.web;

import java.time.Clock;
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
        for (Peer p : node.peers()) {
            try {
                NodeStats s = node.statusOf(p.nodeId());
                history.record(p.nodeId(), new StatsHistory.Sample(clock.instant(), true, s.cpuPercent(),
                        s.memFreeBytes(), s.batteryPercent()));
            } catch (RuntimeException e) {
                history.record(p.nodeId(), StatsHistory.Sample.offline(clock.instant()));
            }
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
    }
}
