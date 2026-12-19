// SPDX-License-Identifier: AGPL-3.0-only
// Copyright (C) 2026 dugcanlift
package org.androx.node;

/**
 * Whether this phone could run real Linux VMs one day (milestone 5). This only reads what the phone reports;
 * it does not run anything. Workloads are simulated on every phone until that milestone is built.
 */
public enum AvfSupport {
    UNSUPPORTED("This phone does not report Android virtualization. Workloads here are simulated."),
    TOO_OLD("This phone has virtualization but Android is older than 16. Workloads here are simulated."),
    HARDWARE_READY("This phone has virtualization and a new enough Android. Real Linux VMs are not built yet, "
            + "so workloads are still simulated.");

    private static final int FIRST_SDK_FOR_LINUX = 36; // Android 16

    private final String message;

    AvfSupport(String message) {
        this.message = message;
    }

    /** What to tell the person looking at this phone. */
    public String message() {
        return message;
    }

    /** @param featurePresent the phone reports {@code android.software.virtualization_framework} */
    public static AvfSupport of(int sdk, boolean featurePresent) {
        if (!featurePresent) return UNSUPPORTED;
        return sdk >= FIRST_SDK_FOR_LINUX ? HARDWARE_READY : TOO_OLD;
    }
}
