// SPDX-License-Identifier: AGPL-3.0-only
// Copyright (C) 2026 dugcanlift
package org.androx.node;

import java.util.List;

/**
 * The only way Androx reaches a node's hardware. Implementations: simulated
 * (this milestone), Android Linux VM (later), other Linux hosts (later).
 * Failures: IllegalArgumentException for bad input, IllegalStateException
 * when the node cannot take the request (no memory, no battery).
 */
public interface NodeBackend {
    String backendName();

    /** Whether paired peers may start workloads here before the owner has chosen. */
    default boolean peersMayStartByDefault() {
        return true;
    }

    NodeStats stats();

    Workload start(String name, String image, long memBytes);

    void stop(String workloadId);

    /** An unmodifiable snapshot. */
    List<Workload> list();
}
