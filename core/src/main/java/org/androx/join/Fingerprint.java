// SPDX-License-Identifier: AGPL-3.0-only
// Copyright (C) 2026 dugcanlift
package org.androx.join;

/** A short, readable form of a node id for people to compare across two screens. */
public final class Fingerprint {
    private Fingerprint() {}

    /** The first 20 hex characters of the node id, uppercase, in five groups of four: XXXX-XXXX-XXXX-XXXX-XXXX. */
    public static String of(String nodeId) {
        if (nodeId == null || nodeId.length() < 20 || !nodeId.substring(0, 20).matches("[0-9a-fA-F]{20}")) {
            throw new IllegalArgumentException("not a node id");
        }
        String h = nodeId.substring(0, 20).toUpperCase();
        return h.substring(0, 4) + "-" + h.substring(4, 8) + "-" + h.substring(8, 12) + "-"
                + h.substring(12, 16) + "-" + h.substring(16, 20);
    }
}
