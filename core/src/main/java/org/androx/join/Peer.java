// SPDX-License-Identifier: AGPL-3.0-only
// Copyright (C) 2026 dugcanlift
package org.androx.join;

import java.util.Arrays;

/** A node this node trusts: its id, public key and last known address. */
public record Peer(String nodeId, byte[] publicKey, String address) {
    private static final java.util.regex.Pattern ADDRESS = java.util.regex.Pattern.compile("[A-Za-z0-9._:\\[\\]-]{1,128}");

    public Peer {
        if (address == null || !ADDRESS.matcher(address).matches()) throw new IllegalArgumentException("bad peer address");
        publicKey = publicKey.clone();
    }

    @Override
    public byte[] publicKey() {
        return publicKey.clone();
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof Peer p && nodeId.equals(p.nodeId) && Arrays.equals(publicKey, p.publicKey)
                && address.equals(p.address);
    }

    @Override
    public int hashCode() {
        return nodeId.hashCode() * 31 + Arrays.hashCode(publicKey);
    }
}
