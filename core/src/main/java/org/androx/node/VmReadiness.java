// SPDX-License-Identifier: AGPL-3.0-only
// Copyright (C) 2026 dugcanlift
package org.androx.node;

import java.util.List;
import java.util.regex.Pattern;

/**
 * What stands between this phone and a real VM, first thing first. Imports only java.* so the probe app
 * can compile this one file on its own.
 */
public enum VmReadiness {
    UNSUPPORTED("This phone does not offer Android virtualization. Workloads here are simulated."),
    TOO_OLD("Android 16 or newer is needed for a real VM. Workloads here are simulated."),
    NEEDS_GRANT("Androx has not been given the virtual machine permission. Grant it from a computer with adb. "
            + "Workloads here are simulated."),
    API_BLOCKED("This phone does not let Androx reach its virtual machine functions. Workloads here are simulated."),
    READY("Nothing was found in the way of running the small vm:hello virtual machine. "
            + "It is not a Linux system and cannot run Docker.");

    private static final int FIRST_SDK_LOOKED_AT = 36; // Android 16
    private static final Pattern PACKAGE =
            Pattern.compile("[a-zA-Z][a-zA-Z0-9_]*(\\.[a-zA-Z][a-zA-Z0-9_]*)+");

    /**
     * @param feature the phone reports {@code android.software.virtualization_framework}
     * @param granted the app holds {@code MANAGE_VIRTUAL_MACHINE}
     * @param apiVisible every member the driver needs was found
     * @param capabilities what the platform says it can run; 0 is nothing
     */
    public record VmFacts(int sdk, boolean feature, boolean granted, boolean apiVisible, int capabilities) {}

    private final String message;

    VmReadiness(String message) {
        this.message = message;
    }

    /** What to tell the person looking at this phone. */
    public String message() {
        return message;
    }

    public static VmReadiness of(VmFacts f) {
        if (!f.feature()) return UNSUPPORTED;
        if (f.sdk() < FIRST_SDK_LOOKED_AT) return TOO_OLD;
        if (!f.granted()) return NEEDS_GRANT;
        if (!f.apiVisible()) return API_BLOCKED;
        return f.capabilities() != 0 ? READY : UNSUPPORTED;
    }

    /** What to type on a computer. The package name is checked because a person pastes this into a shell. */
    public static List<String> grantCommands(String packageName) {
        if (packageName == null || !PACKAGE.matcher(packageName).matches()) {
            throw new IllegalArgumentException("invalid package name");
        }
        return List.of("adb shell pm grant " + packageName + " android.permission.MANAGE_VIRTUAL_MACHINE");
    }
}
