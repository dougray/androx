// SPDX-License-Identifier: AGPL-3.0-only
// Copyright (C) 2026 dugcanlift
package org.androx.join;

import java.util.Optional;

/**
 * Restarting a node drops sessions, codes and pending pairings, so a brief network blip must not cause it:
 * a restart is due only when two checks in a row see the same new address situation.
 */
public final class RebindDebouncer {
    private Optional<String> pending;

    /** @return true when the node listening on {@code boundIp} should restart now */
    public synchronized boolean observe(String boundIp, Optional<String> current) {
        if (!LanAddress.needsRebind(boundIp, current)) {
            pending = null;
            return false;
        }
        if (current.equals(pending)) {
            pending = null;
            return true;
        }
        pending = current;
        return false;
    }
}
