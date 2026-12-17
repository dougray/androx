// SPDX-License-Identifier: AGPL-3.0-only
// Copyright (C) 2026 dugcanlift
package org.androx.web;

import java.time.Instant;
import java.util.List;
import org.androx.testing.Check;

public class StatsHistoryTest {
    public void keepsTheNewestSamplesPerNode() {
        StatsHistory h = new StatsHistory(3);
        for (int i = 0; i < 5; i++) h.record("n1", new StatsHistory.Sample(Instant.ofEpochSecond(i), true, i, 100L * i, 50));
        List<StatsHistory.Sample> s = h.samples("n1");
        Check.equal(3, s.size());
        Check.equal(2, s.get(0).cpuPercent());
        Check.equal(4, h.latest("n1").orElseThrow().cpuPercent());
    }

    public void unknownNodesAreEmpty() {
        StatsHistory h = new StatsHistory(3);
        Check.equal(0, h.samples("nobody").size());
        Check.isTrue(h.latest("nobody").isEmpty(), "latest of nobody");
    }

    public void offlineSamplesAreKept() {
        StatsHistory h = new StatsHistory(3);
        h.record("n1", StatsHistory.Sample.offline(Instant.ofEpochSecond(1)));
        Check.isTrue(!h.latest("n1").orElseThrow().online(), "offline lost");
    }

    public void nodeCountIsBoundedSoRevokedOrFakeIdsCannotGrowMemory() {
        StatsHistory h = new StatsHistory(3, 4);
        for (int i = 0; i < 10; i++) h.record("n" + i, StatsHistory.Sample.offline(Instant.ofEpochSecond(i)));
        Check.isTrue(h.nodeCount() <= 4, "too many nodes: " + h.nodeCount());
    }
}
