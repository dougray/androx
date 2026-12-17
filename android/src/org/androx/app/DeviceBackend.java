// SPDX-License-Identifier: AGPL-3.0-only
// Copyright (C) 2026 dugcanlift
package org.androx.app;

import android.app.ActivityManager;
import android.content.Context;
import android.os.BatteryManager;
import java.util.List;
import org.androx.node.NodeBackend;
import org.androx.node.NodeStats;
import org.androx.node.SimulatedBackend;
import org.androx.node.Workload;

/**
 * Reports this phone's real memory and battery. Workloads are simulated (in memory) until the Linux VM
 * backend exists; nothing here starts a real process.
 */
final class DeviceBackend implements NodeBackend {
    private final Context context;
    private final SimulatedBackend workloads = new SimulatedBackend(0, 8L * 1024 * 1024 * 1024, 100);

    DeviceBackend(Context context) {
        this.context = context.getApplicationContext();
    }

    @Override
    public String backendName() {
        return "android-device+simulated-workloads";
    }

    @Override
    public NodeStats stats() {
        ActivityManager.MemoryInfo mi = new ActivityManager.MemoryInfo();
        ((ActivityManager) context.getSystemService(Context.ACTIVITY_SERVICE)).getMemoryInfo(mi);
        int battery = ((BatteryManager) context.getSystemService(Context.BATTERY_SERVICE))
                .getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY);
        return new NodeStats(0, mi.availMem, Math.max(0, battery));
    }

    @Override
    public Workload start(String name, String image, long memBytes) {
        return workloads.start(name, image, memBytes);
    }

    @Override
    public void stop(String workloadId) {
        workloads.stop(workloadId);
    }

    @Override
    public List<Workload> list() {
        return workloads.list();
    }
}
