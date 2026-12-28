// SPDX-License-Identifier: AGPL-3.0-only
// Copyright (C) 2026 dugcanlift
package org.androx.node;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.function.Supplier;

/**
 * Real VMs: the rules for what may start, kept apart from the phone calls so they are tested without one.
 * A VM's name is its workload id, never text from a user or peer.
 */
public final class VmBackend implements NodeBackend {
    private static final int STOPPED_KEPT = 32;

    private final VmDriver driver;
    private final Set<String> images;
    private final long maxMemBytes;
    private final int maxRunning;
    private final Supplier<NodeStats> stats;
    private final List<Workload> running = new ArrayList<>();
    private final List<Workload> stopped = new ArrayList<>();
    private long nextId = 1;

    public VmBackend(VmDriver driver, Set<String> images, long maxMemBytes, int maxRunning,
            Supplier<NodeStats> stats) {
        if (maxMemBytes <= 0 || maxRunning <= 0) throw new IllegalArgumentException("limits must be positive");
        this.driver = driver;
        this.images = Set.copyOf(images);
        this.maxMemBytes = maxMemBytes;
        this.maxRunning = maxRunning;
        this.stats = stats;
    }

    @Override
    public String backendName() {
        return "android-vm";
    }

    @Override
    public synchronized NodeStats stats() {
        return stats.get();
    }

    @Override
    public synchronized Workload start(String name, String image, long memBytes) {
        Fields.requireText(name, "workload name");
        Fields.requireText(image, "workload image");
        if (!images.contains(image)) throw new IllegalArgumentException("unknown VM image");
        if (memBytes <= 0) throw new IllegalArgumentException("memBytes must be positive");
        reconcile();
        long used = 0;
        for (Workload w : running) {
            if (w.name().equals(name)) {
                throw new IllegalArgumentException("a running workload is already named " + name);
            }
            used += w.memBytes();
        }
        if (stats.get().batteryPercent() <= 0) throw new IllegalStateException("battery empty");
        if (running.size() >= maxRunning) throw new IllegalStateException("too many VMs running");
        if (memBytes > maxMemBytes - used) throw new IllegalStateException("not enough memory allowed for VMs");
        String id = "w" + nextId++;
        try {
            // The platform keeps VMs by name, across restarts: never boot an old one under a new workload.
            driver.delete(id);
            driver.start(id, image, memBytes);
        } catch (RuntimeException e) {
            deleteQuietly(id);
            throw new IllegalStateException("the phone could not start the VM: " + e.getMessage(), e);
        }
        Workload w = new Workload(id, name, image, memBytes, WorkloadState.RUNNING);
        running.add(w);
        return w;
    }

    @Override
    public synchronized void stop(String workloadId) {
        reconcile();
        for (Workload w : running) {
            if (w.id().equals(workloadId)) {
                try {
                    driver.delete(workloadId);
                } catch (RuntimeException e) {
                    throw new IllegalStateException("the phone could not stop the VM: " + e.getMessage(), e);
                }
                running.remove(w);
                retire(w);
                return;
            }
        }
        for (Workload w : stopped) {
            if (w.id().equals(workloadId)) throw new IllegalArgumentException("already stopped: " + workloadId);
        }
        throw new IllegalArgumentException("unknown workload: " + workloadId);
    }

    /** Running workloads first, so a truncated reply to a peer never hides one behind old stopped ones. */
    @Override
    public synchronized List<Workload> list() {
        reconcile();
        List<Workload> out = new ArrayList<>(running);
        out.addAll(stopped);
        return Collections.unmodifiableList(out);
    }

    /** Drops VMs that are no longer up. One that cannot be asked about is removed and counted as stopped. */
    private void reconcile() {
        for (Workload w : new ArrayList<>(running)) {
            boolean up;
            try {
                up = driver.running(w.id());
            } catch (RuntimeException e) {
                up = false;
            }
            if (!up) {
                deleteQuietly(w.id());
                running.remove(w);
                retire(w);
            }
        }
    }

    private void retire(Workload w) {
        stopped.add(new Workload(w.id(), w.name(), w.image(), w.memBytes(), WorkloadState.STOPPED));
        if (stopped.size() > STOPPED_KEPT) stopped.remove(0);
    }

    private void deleteQuietly(String vmName) {
        try {
            driver.delete(vmName);
        } catch (RuntimeException e) {
            // Best effort: the caller is already reporting the failure, or the VM is already gone.
        }
    }
}
