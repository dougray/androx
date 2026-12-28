// SPDX-License-Identifier: AGPL-3.0-only
// Copyright (C) 2026 dugcanlift
package org.androx.probe;

import android.app.Activity;
import android.content.Context;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Bundle;
import android.util.Log;
import android.widget.ScrollView;
import android.widget.TextView;
import org.androx.node.VmReadiness;

/**
 * Reports what this phone lets an ordinary app reach of Android's virtualization. It looks members up and asks
 * for the capabilities; it creates and runs no VM.
 */
public class ProbeActivity extends Activity {
    private static final String TAG = "androx-probe";
    private static final String PKG = "android.system.virtualmachine.";

    private final StringBuilder report = new StringBuilder();
    private boolean apiVisible = true;
    private boolean unreliable;

    @Override
    protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        boolean feature = getPackageManager().hasSystemFeature("android.software.virtualization_framework");
        boolean granted = checkSelfPermission("android.permission.MANAGE_VIRTUAL_MACHINE")
                == PackageManager.PERMISSION_GRANTED;
        line("sdk", String.valueOf(Build.VERSION.SDK_INT));
        line("feature", String.valueOf(feature));
        line("granted", String.valueOf(granted));

        Class<?> config = find("VirtualMachineConfig");
        method("VirtualMachineManager", "getCapabilities");
        method("VirtualMachineManager", "create", String.class, config);
        method("VirtualMachineManager", "get", String.class);
        method("VirtualMachineManager", "delete", String.class);
        method("VirtualMachine", "run");
        method("VirtualMachine", "stop");
        method("VirtualMachine", "getStatus");
        constructor("VirtualMachineConfig$Builder", Context.class);
        method("VirtualMachineConfig$Builder", "setProtectedVm", boolean.class);
        method("VirtualMachineConfig$Builder", "setPayloadBinaryName", String.class);
        method("VirtualMachineConfig$Builder", "setMemoryBytes", long.class);
        method("VirtualMachineConfig$Builder", "build");

        // The control: the full Linux guest classes, which an ordinary app should be refused.
        boolean needed = apiVisible;
        apiVisible = true;
        constructor("VirtualMachineCustomImageConfig$Builder");
        if (apiVisible) unreliable = true; // Android's rules look switched off, so "visible" proves nothing
        line("control", apiVisible ? "NOT BLOCKED, result unreliable" : "blocked");
        apiVisible = needed;

        int capabilities = capabilities();
        String readiness = VmReadiness.of(new VmReadiness.VmFacts(
                Build.VERSION.SDK_INT, feature, granted, apiVisible, capabilities)).name();
        line("readiness", unreliable ? "UNKNOWN" : readiness);

        TextView text = new TextView(this);
        text.setText(report);
        text.setPadding(32, 96, 32, 32);
        ScrollView scroll = new ScrollView(this);
        scroll.addView(text);
        setContentView(scroll);
    }

    private int capabilities() {
        try {
            Class<?> manager = Class.forName(PKG + "VirtualMachineManager");
            Object service = getSystemService(manager);
            line("service", service == null ? "null" : "present");
            if (service == null) return 0;
            int value = (Integer) manager.getMethod("getCapabilities").invoke(service);
            line("capabilities", String.valueOf(value));
            return value;
        } catch (Throwable t) {
            // A failure inside the call is wrapped; the cause is the real reason. It is not a verdict on the phone.
            Throwable cause = t.getCause() == null ? t : t.getCause();
            line("capabilities", cause.getClass().getName());
            unreliable = true;
            return 0;
        }
    }

    private static Class<?> find(String name) {
        try {
            return Class.forName(PKG + name);
        } catch (Throwable t) {
            return null;
        }
    }

    private void method(String type, String name, Class<?>... parameters) {
        String key = "method." + type + "." + name;
        try {
            Class.forName(PKG + type).getMethod(name, parameters);
            line(key, "visible");
        } catch (Throwable t) {
            apiVisible = false;
            line(key, t.getClass().getSimpleName());
        }
    }

    private void constructor(String type, Class<?>... parameters) {
        String key = "method." + type + ".<init>";
        try {
            Class.forName(PKG + type).getConstructor(parameters);
            line(key, "visible");
        } catch (Throwable t) {
            apiVisible = false;
            line(key, t.getClass().getSimpleName());
        }
    }

    private void line(String key, String value) {
        Log.i(TAG, key + "=" + value);
        report.append(key).append('=').append(value).append('\n');
    }
}
