// SPDX-License-Identifier: AGPL-3.0-only
// Copyright (C) 2026 dugcanlift
package org.androx.join;

/**
 * Which network the node listens on. There is deliberately no "any": the user picks one, and the node never
 * moves to another by itself. Wi-Fi/Ethernet is the default; the others are explicit opt-ins.
 */
public enum NetworkMode {
    WIFI, VPN, MOBILE;

    /**
     * Whether the plain-HTTP web UI may be offered to other devices on this network. Only on Wi-Fi/Ethernet, where
     * the user knows who is on the network: a VPN provider's or a carrier's network can hold strangers.
     */
    public boolean allowsWebLan() {
        return this == WIFI;
    }

    /** Parses a stored value; anything unknown or missing gives the safest mode, Wi-Fi. */
    public static NetworkMode fromName(String name) {
        if (name != null) {
            for (NetworkMode m : values()) {
                if (m.name().equals(name)) return m;
            }
        }
        return WIFI;
    }
}
