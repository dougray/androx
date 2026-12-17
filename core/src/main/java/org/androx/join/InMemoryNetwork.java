// SPDX-License-Identifier: AGPL-3.0-only
// Copyright (C) 2026 dugcanlift
package org.androx.join;

import java.util.HashMap;
import java.util.Map;

/** A pretend network for tests and simulators: addresses map straight to endpoints. */
public final class InMemoryNetwork implements Network {
    private final Map<String, Endpoint> endpoints = new HashMap<>();

    @Override
    public synchronized String register(String address, Endpoint endpoint) {
        if (endpoints.putIfAbsent(address, endpoint) != null) {
            throw new IllegalArgumentException("address already in use: " + address);
        }
        return address;
    }

    @Override
    public synchronized Endpoint connect(String address) {
        Endpoint e = endpoints.get(address);
        if (e == null) throw new IllegalArgumentException("nothing at address " + address);
        return e;
    }

    /** Simulates a node going offline. */
    public synchronized void unregister(String address) {
        endpoints.remove(address);
    }

    @Override
    public synchronized void close() {
        endpoints.clear();
    }
}
