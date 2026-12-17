// SPDX-License-Identifier: AGPL-3.0-only
// Copyright (C) 2026 dugcanlift
package org.androx.join;

/** How nodes reach each other: an in-memory fake for tests, TCP for real. */
public interface Network {
    /** Starts answering requests at the address; returns the address actually bound (so "host:0" gives the real port). */
    String register(String address, Endpoint endpoint);

    /** An endpoint that sends each request to the node at the address. */
    Endpoint connect(String address);

    /** Stops listening and releases resources. */
    void close();
}
