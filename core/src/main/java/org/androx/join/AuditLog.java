// SPDX-License-Identifier: AGPL-3.0-only
// Copyright (C) 2026 dugcanlift
package org.androx.join;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * A record of security decisions. There is deliberately no way to delete or
 * clear it: the user cannot silently turn their own audit trail off. When full
 * it discards the oldest entries and counts them.
 */
public final class AuditLog {
    public record AuditEvent(Instant at, String kind, String detail) {}

    private static final int DEFAULT_MAX_EVENTS = 10_000;

    private final Clock clock;
    private final int maxEvents;
    private final java.util.ArrayDeque<AuditEvent> events = new java.util.ArrayDeque<>();
    private long dropped;

    public AuditLog(Clock clock) {
        this(clock, DEFAULT_MAX_EVENTS);
    }

    /** Keeps only the newest maxEvents so a flood of junk cannot exhaust memory; drops are counted. */
    public AuditLog(Clock clock, int maxEvents) {
        if (maxEvents < 1) throw new IllegalArgumentException("maxEvents must be at least 1");
        this.clock = clock;
        this.maxEvents = maxEvents;
    }

    public synchronized void record(String kind, String detail) {
        requireSingleLine(kind);
        requireSingleLine(detail);
        events.addLast(new AuditEvent(clock.instant(), kind, detail));
        while (events.size() > maxEvents) {
            events.removeFirst();
            dropped++;
        }
    }

    public synchronized List<AuditEvent> events() {
        return Collections.unmodifiableList(new ArrayList<>(events));
    }

    /** How many old events were discarded because the log was full. */
    public synchronized long dropped() {
        return dropped;
    }

    private static void requireSingleLine(String s) {
        if (s == null || s.indexOf('\n') >= 0 || s.indexOf('\r') >= 0) {
            throw new IllegalArgumentException("audit text must be a single line");
        }
    }
}
