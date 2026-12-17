// SPDX-License-Identifier: AGPL-3.0-only
// Copyright (C) 2026 dugcanlift
package org.androx.web;

import java.time.Instant;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** In-memory ring buffers of resource samples per node, for the graphs. Bounded in samples and in nodes. */
public final class StatsHistory {
    public record Sample(Instant at, boolean online, int cpuPercent, long memFreeBytes, int batteryPercent) {
        public static Sample offline(Instant at) {
            return new Sample(at, false, 0, 0, 0);
        }
    }

    private final int perNode;
    private final int maxNodes;
    private final LinkedHashMap<String, ArrayDeque<Sample>> byNode = new LinkedHashMap<>(16, 0.75f, true);

    public StatsHistory(int perNode) {
        this(perNode, 64);
    }

    public StatsHistory(int perNode, int maxNodes) {
        this.perNode = perNode;
        this.maxNodes = maxNodes;
    }

    public synchronized void record(String nodeId, Sample s) {
        ArrayDeque<Sample> q = byNode.computeIfAbsent(nodeId, k -> new ArrayDeque<>());
        q.addLast(s);
        while (q.size() > perNode) q.removeFirst();
        while (byNode.size() > maxNodes) {
            String eldest = byNode.keySet().iterator().next();
            byNode.remove(eldest);
        }
    }

    public synchronized List<Sample> samples(String nodeId) {
        ArrayDeque<Sample> q = byNode.get(nodeId);
        return q == null ? List.of() : new ArrayList<>(q);
    }

    public synchronized Optional<Sample> latest(String nodeId) {
        ArrayDeque<Sample> q = byNode.get(nodeId);
        return q == null || q.isEmpty() ? Optional.empty() : Optional.of(q.getLast());
    }

    public synchronized int nodeCount() {
        return byNode.size();
    }
}
