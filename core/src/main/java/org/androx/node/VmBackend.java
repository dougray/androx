// SPDX-License-Identifier: AGPL-3.0-only
// Copyright (C) 2026 dugcanlift
package org.androx.node;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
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
    /** VMs the phone would not delete: they may still be up, so they count against both limits. */
    private final Map<String, Workload> lingering = new LinkedHashMap<>();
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

    /** A real VM is started by a paired phone only once the owner has said so. */
    @Override
    public boolean peersMayStartByDefault() {
        return false;
    }

    /** Not synchronized: a slow VM call must not stall status requests. */
    @Override
    public NodeStats stats() {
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
        for (Workload w : lingering.values()) used += w.memBytes();
        if (stats.get().batteryPercent() <= 0) throw new IllegalStateException("battery empty");
        if (running.size() + lingering.size() >= maxRunning) throw new IllegalStateException("too many VMs running");
        if (memBytes > maxMemBytes - used) throw new IllegalStateException("not enough memory allowed for VMs");
        String id = "w" + nextId++;
        // The platform keeps VMs by name, across restarts: never boot an old one under a new workload.
        try {
            driver.delete(id);
        } catch (RuntimeException | LinkageError e) {
            throw new IllegalStateException("the phone could not start the VM", e);
        }
        Workload w = new Workload(id, name, image, memBytes, WorkloadState.RUNNING);
        try {
            driver.start(id, image, memBytes);
        } catch (RuntimeException | LinkageError e) {
            // The message is fixed because it can reach a peer; the detail stays in the cause.
            if (!delete(id)) {
                lingering.put(id, w);
                retire(w); // listed, so that the owner can see it and stop it
            }
            throw new IllegalStateException("the phone could not start the VM", e);
        }
        running.add(w);
        return w;
    }

    @Override
    public synchronized void stop(String workloadId) {
        // A VM that would not delete earlier shows as stopped, but stopping it again is how to retry.
        if (lingering.containsKey(workloadId)) {
            if (!delete(workloadId)) throw new IllegalStateException("the phone could not stop the VM");
            lingering.remove(workloadId);
            reconcile(); // whatever made it undeletable may have passed for the others too
            return;
        }
        reconcile();
        Workload up = null;
        for (Workload w : running) {
            if (w.id().equals(workloadId)) up = w;
        }
        if (up == null) {
            for (Workload w : stopped) {
                if (w.id().equals(workloadId)) throw new IllegalArgumentException("already stopped: " + workloadId);
            }
            throw new IllegalArgumentException("unknown workload: " + workloadId);
        }
        if (!delete(workloadId)) throw new IllegalStateException("the phone could not stop the VM");
        running.remove(up);
        retire(up);
    }

    /** For "Stop node": removes every VM that is or may be up, and says so if any could not be removed. */
    public synchronized void stopAll() {
        reconcile();
        for (Workload w : new ArrayList<>(running)) {
            if (delete(w.id())) {
                running.remove(w);
                retire(w);
            }
        }
        if (!running.isEmpty() || !lingering.isEmpty()) {
            throw new IllegalStateException("the phone could not stop every VM");
        }
    }

    /**
     * Running workloads first, then stopped ones newest first, so a truncated reply to a peer drops the oldest.
     */
    @Override
    public synchronized List<Workload> list() {
        reconcile();
        List<Workload> out = new ArrayList<>(running);
        for (int i = stopped.size() - 1; i >= 0; i--) out.add(stopped.get(i));
        return Collections.unmodifiableList(out);
    }

    /** Retries deletions that failed, and drops VMs that are no longer up or cannot be asked about. */
    private void reconcile() {
        for (String id : new ArrayList<>(lingering.keySet())) {
            if (delete(id)) lingering.remove(id);
        }
        for (Workload w : new ArrayList<>(running)) {
            boolean up;
            try {
                up = driver.running(w.id());
            } catch (RuntimeException | LinkageError e) {
                up = false;
            }
            if (!up) {
                running.remove(w);
                retire(w);
                if (!delete(w.id())) lingering.put(w.id(), w);
            }
        }
    }

    private void retire(Workload w) {
        stopped.add(new Workload(w.id(), w.name(), w.image(), w.memBytes(), WorkloadState.STOPPED));
        if (stopped.size() > STOPPED_KEPT) stopped.remove(0);
    }

    private boolean delete(String vmName) {
        try {
            driver.delete(vmName);
            return true;
        } catch (RuntimeException | LinkageError e) {
            return false;
        }
    }
}
