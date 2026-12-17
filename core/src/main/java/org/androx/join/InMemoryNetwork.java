package org.androx.join;

import java.util.HashMap;
import java.util.Map;

/** A pretend network for tests and simulators: addresses map straight to endpoints. */
public final class InMemoryNetwork {
    private final Map<String, Endpoint> endpoints = new HashMap<>();

    public synchronized void register(String address, Endpoint endpoint) {
        if (endpoints.putIfAbsent(address, endpoint) != null) {
            throw new IllegalArgumentException("address already in use: " + address);
        }
    }

    public synchronized Endpoint connect(String address) {
        Endpoint e = endpoints.get(address);
        if (e == null) throw new IllegalArgumentException("nothing at address " + address);
        return e;
    }
}
