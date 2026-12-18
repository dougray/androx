// SPDX-License-Identifier: AGPL-3.0-only
// Copyright (C) 2026 dugcanlift
package org.androx.join;

import java.time.Duration;
import java.time.Instant;
import org.androx.testing.Check;
import org.androx.testing.MutableClock;

public class SourceLimiterTest {
    private final MutableClock clock = new MutableClock(Instant.parse("2026-12-18T00:00:00Z"));

    public void allowsUpToTheLimitThenRefusesUntilTheWindowPasses() {
        SourceLimiter l = new SourceLimiter(clock, 3, 10_000, 100);
        for (int i = 0; i < 3; i++) Check.isTrue(l.allow("a"), "refused within the limit");
        Check.isTrue(!l.allow("a"), "allowed past the limit");
        clock.advance(Duration.ofSeconds(11));
        Check.isTrue(l.allow("a"), "still refused after the window");
    }

    public void sourcesAreCountedSeparately() {
        SourceLimiter l = new SourceLimiter(clock, 1, 10_000, 100);
        Check.isTrue(l.allow("a"), "first source");
        Check.isTrue(!l.allow("a"), "first source twice");
        Check.isTrue(l.allow("b"), "a second source was refused because of the first");
    }

    public void memoryStaysBoundedWhenManySourcesAppear() {
        SourceLimiter l = new SourceLimiter(clock, 1, 10_000, 50);
        for (int i = 0; i < 10_000; i++) l.allow("src" + i);
        Check.isTrue(l.tracked() <= 50, "tracks " + l.tracked() + " sources");
        Check.isTrue(l.allow("brand-new"), "a new source was refused when the table was full");
    }

    public void badSettingsAreRejected() {
        Check.throwsIllegalArgument(() -> new SourceLimiter(clock, 0, 1000, 10));
        Check.throwsIllegalArgument(() -> new SourceLimiter(clock, 1, 0, 10));
        Check.throwsIllegalArgument(() -> new SourceLimiter(clock, 1, 1000, 0));
    }
}
