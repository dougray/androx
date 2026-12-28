// SPDX-License-Identifier: AGPL-3.0-only
// Copyright (C) 2026 dugcanlift
package org.androx.node;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.androx.testing.Check;

public class VmBackendTest {
    private static final long MB = 1024 * 1024;

    private static final class FakeDriver implements VmDriver {
        final Set<String> up = new HashSet<>();
        final List<String> calls = new ArrayList<>();
        RuntimeException failStart;
        RuntimeException failDelete;
        RuntimeException failRunning;

        public void start(String vmName, String image, long memBytes) {
            calls.add("start " + vmName);
            if (failStart != null) throw failStart;
            up.add(vmName);
        }

        public void delete(String vmName) {
            calls.add("delete " + vmName);
            if (failDelete != null) throw failDelete;
            up.remove(vmName);
        }

        public boolean running(String vmName) {
            if (failRunning != null) throw failRunning;
            return up.contains(vmName);
        }
    }

    private final FakeDriver driver = new FakeDriver();
    private int battery = 80;
    private final VmBackend backend = new VmBackend(driver, Set.of("vm:hello"), 512 * MB, 2,
            () -> new NodeStats(0, 1024 * MB, battery));

    private Workload start(String name, long mem) {
        return backend.start(name, "vm:hello", mem);
    }

    public void anOldStoredVmIsDeletedBeforeItsNameIsUsedAgain() {
        Workload w = start("../../etc", 256 * MB);
        Check.equal(List.of("delete " + w.id(), "start " + w.id()), driver.calls);
        backend.stop(w.id());
        Check.equal("delete " + w.id(), driver.calls.get(2));
    }

    public void badRequestsNeverReachTheDriver() {
        Check.throwsIllegalArgument(() -> backend.start("a", "/sdcard/evil.img", MB));
        Check.throwsIllegalArgument(() -> backend.start("a", null, MB));
        Check.throwsIllegalArgument(() -> backend.start(" ", "vm:hello", MB));
        Check.throwsIllegalArgument(() -> start("a", 0));
        Check.throwsIllegalArgument(() -> start("a", -1));
        Check.throwsIllegalState(() -> start("a", 513 * MB));
        battery = 0;
        Check.throwsIllegalState(() -> start("a", MB));
        Check.equal(0, driver.calls.size());
    }

    public void memoryAndCountAreCappedAcrossRunningVms() {
        start("a", 100 * MB);
        Check.throwsIllegalState(() -> start("b", Long.MAX_VALUE));
        Check.throwsIllegalState(() -> start("b", 413 * MB));
        Check.throwsIllegalArgument(() -> start("a", MB));
        start("b", 100 * MB);
        Check.throwsIllegalState(() -> start("c", MB));
    }

    public void aVmThatDiedNoLongerCounts() {
        Workload w = start("a", 400 * MB);
        driver.up.clear();
        start("a", 400 * MB);
        Check.equal(2, backend.list().size());
        Check.throwsIllegalArgument(() -> backend.stop(w.id()));
    }

    public void runningVmsAreListedFirstAndOnlyRecentStoppedOnesKept() {
        Workload up = start("up", MB);
        for (int i = 0; i < 40; i++) backend.stop(start("s" + i, MB).id());
        Check.equal(33, backend.list().size());
        Check.equal(up.id(), backend.list().get(0).id());
    }

    public void driverFailuresBecomeRefusals() {
        driver.failStart = new SecurityException("not granted");
        Check.throwsIllegalState(() -> start("a", MB));
        Check.equal(0, backend.list().size());

        driver.failStart = null;
        Workload w = start("a", MB);
        driver.failDelete = new SecurityException("revoked");
        Check.throwsIllegalState(() -> backend.stop(w.id()));
        Check.equal(WorkloadState.RUNNING, backend.list().get(0).state());

        driver.failRunning = new SecurityException("revoked");
        Check.equal(WorkloadState.STOPPED, backend.list().get(0).state());
    }

    public void aDeadOrHalfStartedVmIsNotLeftStored() {
        Workload w = start("a", MB);
        driver.up.clear();
        backend.list();
        Check.equal("delete " + w.id(), driver.calls.get(driver.calls.size() - 1));

        driver.calls.clear();
        driver.failStart = new IllegalStateException("did not boot");
        Check.throwsIllegalState(() -> start("b", MB));
        Check.equal(List.of("delete w2", "start w2", "delete w2"), driver.calls);
    }
}
