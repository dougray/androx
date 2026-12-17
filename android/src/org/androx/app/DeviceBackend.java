package org.androx.app;

import android.app.ActivityManager;
import android.content.Context;
import android.os.BatteryManager;
import java.util.List;
import org.androx.node.NodeBackend;
import org.androx.node.NodeStats;
import org.androx.node.Workload;

/** Reports this phone's real memory and battery. Running workloads needs the Linux VM backend, which comes later. */
final class DeviceBackend implements NodeBackend {
    private final Context context;

    DeviceBackend(Context context) {
        this.context = context.getApplicationContext();
    }

    @Override
    public String backendName() {
        return "android-device";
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
        throw new IllegalStateException("workloads need the Linux VM backend (not built yet)");
    }

    @Override
    public void stop(String workloadId) {
        throw new IllegalArgumentException("no workloads on this backend");
    }

    @Override
    public List<Workload> list() {
        return List.of();
    }
}
