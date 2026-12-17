// SPDX-License-Identifier: AGPL-3.0-only
// Copyright (C) 2026 dugcanlift
package org.androx.join;

import java.time.Duration;
import java.time.Instant;
import org.androx.testing.Check;
import org.androx.testing.MutableClock;

public class AuditLogTest {
    public void recordsInOrderWithClockTime() {
        MutableClock clock = new MutableClock(Instant.parse("2026-01-01T00:00:00Z"));
        AuditLog log = new AuditLog(clock);
        log.record("join.accepted", "node a");
        clock.advance(Duration.ofSeconds(5));
        log.record("join.denied", "node b");
        Check.equal(2, log.events().size());
        Check.equal("join.accepted", log.events().get(0).kind());
        Check.equal(Instant.parse("2026-01-01T00:00:05Z"), log.events().get(1).at());
    }

    public void eventsListCannotBeModified() {
        AuditLog log = new AuditLog(new MutableClock(Instant.EPOCH));
        log.record("k", "d");
        Check.throwsUnsupported(() -> log.events().clear());
    }

    public void newlineInDetailOrKindRejected() {
        AuditLog log = new AuditLog(new MutableClock(Instant.EPOCH));
        Check.throwsIllegalArgument(() -> log.record("k", "a\nb"));
        Check.throwsIllegalArgument(() -> log.record("k\r", "d"));
        Check.equal(0, log.events().size());
    }

    public void capDropsOldestAndCountsDropped() {
        AuditLog log = new AuditLog(new MutableClock(Instant.EPOCH), 5);
        for (int i = 1; i <= 8; i++) log.record("k", "event " + i);
        Check.equal(5, log.events().size());
        Check.equal("event 4", log.events().get(0).detail());
        Check.equal("event 8", log.events().get(4).detail());
        Check.equal(3L, log.dropped());
    }
}
