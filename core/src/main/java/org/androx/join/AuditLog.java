package org.androx.join;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * An append-only record of security decisions. There is deliberately no way to
 * delete or clear it: the user cannot silently turn their own audit trail off.
 */
public final class AuditLog {
    public record AuditEvent(Instant at, String kind, String detail) {}

    private final Clock clock;
    private final List<AuditEvent> events = new ArrayList<>();

    public AuditLog(Clock clock) {
        this.clock = clock;
    }

    public synchronized void record(String kind, String detail) {
        requireSingleLine(kind);
        requireSingleLine(detail);
        events.add(new AuditEvent(clock.instant(), kind, detail));
    }

    public synchronized List<AuditEvent> events() {
        return Collections.unmodifiableList(new ArrayList<>(events));
    }

    private static void requireSingleLine(String s) {
        if (s == null || s.indexOf('\n') >= 0 || s.indexOf('\r') >= 0) {
            throw new IllegalArgumentException("audit text must be a single line");
        }
    }
}
