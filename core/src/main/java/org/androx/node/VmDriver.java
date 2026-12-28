// SPDX-License-Identifier: AGPL-3.0-only
// Copyright (C) 2026 dugcanlift
package org.androx.node;

/**
 * The few things {@link VmBackend} needs from the phone. Any method may throw any RuntimeException; an
 * implementation turns errors and checked exceptions into one.
 */
public interface VmDriver {
    /** Creates and runs a new VM. Returns without waiting for it to boot. */
    void start(String vmName, String image, long memBytes);

    /** Stops and removes the stored VM; does nothing if there is none. */
    void delete(String vmName);

    /** True while the VM is starting, running or stopping. */
    boolean running(String vmName);
}
