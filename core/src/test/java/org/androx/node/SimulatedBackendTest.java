// SPDX-License-Identifier: AGPL-3.0-only
// Copyright (C) 2026 dugcanlift
package org.androx.node;

import java.util.List;
import org.androx.cluster.ClusterState;
import org.androx.testing.Check;

public class SimulatedBackendTest {
    private static final long GB = 1024L * 1024 * 1024;

    private static SimulatedBackend node() {
        return new SimulatedBackend(10, 4 * GB, 80);
    }

    public void startReturnsRunningWorkload() {
        Workload w = node().start("jellyfin", "jellyfin/jellyfin", GB);
        Check.equal("jellyfin", w.name());
        Check.equal(WorkloadState.RUNNING, w.state());
        Check.equal(GB, w.memBytes());
    }

    public void startReducesFreeMemory() {
        SimulatedBackend n = node();
        n.start("a", "img", GB);
        Check.equal(3 * GB, n.stats().memFreeBytes());
    }

    public void stopRestoresMemoryAndMarksStopped() {
        SimulatedBackend n = node();
        Workload w = n.start("a", "img", GB);
        n.stop(w.id());
        Check.equal(4 * GB, n.stats().memFreeBytes());
        Check.equal(WorkloadState.STOPPED, n.list().get(0).state());
    }

    public void duplicateRunningNameRejected() {
        SimulatedBackend n = node();
        n.start("a", "img", GB);
        Check.throwsIllegalArgument(() -> n.start("a", "other", GB));
        Check.equal(1, n.list().size());
    }

    public void nameCanBeReusedAfterStop() {
        SimulatedBackend n = node();
        n.stop(n.start("a", "img", GB).id());
        Check.equal(WorkloadState.RUNNING, n.start("a", "img", GB).state());
    }

    public void stopUnknownIdRejected() {
        SimulatedBackend n = node();
        n.start("a", "img", GB);
        List<Workload> before = n.list();
        Check.throwsIllegalArgument(() -> n.stop("w99"));
        Check.equal(before, n.list());
    }

    public void stopTwiceRejectedAndStateUnchanged() {
        SimulatedBackend n = node();
        Workload w = n.start("a", "img", GB);
        n.stop(w.id());
        long free = n.stats().memFreeBytes();
        Check.throwsIllegalArgument(() -> n.stop(w.id()));
        Check.equal(free, n.stats().memFreeBytes());
    }

    public void startRefusedWhenMemoryTooLow() {
        SimulatedBackend n = node();
        Check.throwsIllegalState(() -> n.start("big", "img", 5 * GB));
        Check.equal(0, n.list().size());
        Check.equal(4 * GB, n.stats().memFreeBytes());
    }

    public void startRefusedAtZeroBattery() {
        SimulatedBackend n = new SimulatedBackend(10, 4 * GB, 0);
        Check.throwsIllegalState(() -> n.start("a", "img", GB));
    }

    public void blankNameRejected() {
        Check.throwsIllegalArgument(() -> node().start("  ", "img", GB));
    }

    public void nonPositiveMemoryRejected() {
        Check.throwsIllegalArgument(() -> node().start("a", "img", 0));
    }

    public void listIsACopy() {
        SimulatedBackend n = node();
        n.start("a", "img", GB);
        Check.throwsUnsupported(() -> n.list().clear());
    }

    public void startRejectsNamesAndImagesTheExporterRefuses() {
        Check.throwsIllegalArgument(() -> node().start("a|b", "img", GB));
        Check.throwsIllegalArgument(() -> node().start("a\nb", "img", GB));
        Check.throwsIllegalArgument(() -> node().start("a", null, GB));
        Check.throwsIllegalArgument(() -> node().start("a", "i|mg", GB));
    }

    public void everyListedWorkloadCanBeExported() {
        SimulatedBackend n = node();
        n.start("web", "img/web", GB);
        n.stop(n.start("old", "img/old", GB).id());
        Check.equal(2, ClusterState.empty().withNode("n1", n.list()).nodes().get("n1").size());
    }

    public void aSimulatedNodeNeverAcceptsARealVmImage() {
        SimulatedBackend b = new SimulatedBackend(0, 1L << 30, 50);
        Check.throwsIllegalArgument(() -> b.start("a", "vm:hello", 1024));
    }
}
