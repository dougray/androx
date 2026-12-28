// SPDX-License-Identifier: AGPL-3.0-only
// Copyright (C) 2026 dugcanlift
package org.androx.node;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** An in-memory fake node for emulators, tests and scale experiments. */
public final class SimulatedBackend implements NodeBackend {
    private final int cpuPercent;
    private final int batteryPercent;
    private long memFreeBytes;
    private int nextId = 1;
    private final List<Workload> workloads = new ArrayList<>();

    public SimulatedBackend(int cpuPercent, long memFreeBytes, int batteryPercent) {
        if (cpuPercent < 0 || cpuPercent > 100 || batteryPercent < 0 || batteryPercent > 100 || memFreeBytes < 0) {
            throw new IllegalArgumentException("simulated values out of range");
        }
        this.cpuPercent = cpuPercent;
        this.memFreeBytes = memFreeBytes;
        this.batteryPercent = batteryPercent;
    }

    @Override
    public String backendName() {
        return "simulated";
    }

    @Override
    public NodeStats stats() {
        return new NodeStats(cpuPercent, memFreeBytes, batteryPercent);
    }

    @Override
    public Workload start(String name, String image, long memBytes) {
        Fields.requireText(name, "workload name");
        Fields.requireText(image, "workload image");
        if (image.startsWith("vm:")) throw new IllegalArgumentException("a simulated node cannot run a real VM");
        if (memBytes <= 0) throw new IllegalArgumentException("memBytes must be positive");
        for (Workload w : workloads) {
            if (w.state() == WorkloadState.RUNNING && w.name().equals(name)) {
                throw new IllegalArgumentException("a running workload is already named " + name);
            }
        }
        if (batteryPercent <= 0) throw new IllegalStateException("battery empty");
        if (memBytes > memFreeBytes) throw new IllegalStateException("not enough free memory");
        Workload w = new Workload("w" + nextId++, name, image, memBytes, WorkloadState.RUNNING);
        memFreeBytes -= memBytes;
        workloads.add(w);
        return w;
    }

    @Override
    public void stop(String workloadId) {
        for (int i = 0; i < workloads.size(); i++) {
            Workload w = workloads.get(i);
            if (w.id().equals(workloadId)) {
                if (w.state() == WorkloadState.STOPPED) {
                    throw new IllegalArgumentException("already stopped: " + workloadId);
                }
                workloads.set(i, new Workload(w.id(), w.name(), w.image(), w.memBytes(), WorkloadState.STOPPED));
                memFreeBytes += w.memBytes();
                return;
            }
        }
        throw new IllegalArgumentException("unknown workload: " + workloadId);
    }

    @Override
    public List<Workload> list() {
        return Collections.unmodifiableList(new ArrayList<>(workloads));
    }
}
