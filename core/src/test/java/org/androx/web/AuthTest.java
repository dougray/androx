// SPDX-License-Identifier: AGPL-3.0-only
// Copyright (C) 2026 dugcanlift
package org.androx.web;

import java.time.Duration;
import java.time.Instant;
import org.androx.testing.Check;
import org.androx.testing.MutableClock;

public class AuthTest {
    private final MutableClock clock = new MutableClock(Instant.parse("2026-01-01T00:00:00Z"));

    public void aLoginCodeWorksOnceThenIsGone() {
        LoginCodes c = new LoginCodes(clock);
        String code = c.issue();
        Check.equal(10, code.length());
        Check.isTrue(c.consume(code), "valid code refused");
        Check.isTrue(!c.consume(code), "code reused");
    }

    public void aLoginCodeExpires() {
        LoginCodes c = new LoginCodes(clock);
        String code = c.issue();
        clock.advance(Duration.ofMinutes(3));
        Check.isTrue(!c.consume(code), "expired code accepted");
    }

    public void junkGuessesCannotKillALiveCode() {
        LoginCodes c = new LoginCodes(clock);
        String code = c.issue();
        for (int i = 0; i < 500; i++) Check.isTrue(!c.consume("WRONGWRONG"), "wrong code accepted");
        Check.isTrue(c.consume(code), "an attacker's junk guesses wiped the user's code");
    }

    public void codeComparisonIgnoresCaseAndSpaces() {
        LoginCodes c = new LoginCodes(clock);
        String code = c.issue();
        Check.isTrue(c.consume(" " + code.toLowerCase() + " "), "normalised code refused");
    }

    public void nullAndJunkNeverThrow() {
        LoginCodes c = new LoginCodes(clock);
        c.issue();
        Check.isTrue(!c.consume(null), "null");
        Check.isTrue(!c.consume("x".repeat(10_000)), "huge");
    }

    public void sessionsAreRandomAndValidateUntilIdleTimeout() {
        Sessions s = new Sessions(clock);
        String a = s.create();
        String b = s.create();
        Check.isTrue(!a.equals(b), "tokens repeat");
        Check.isTrue(a.length() >= 43, "token too short");
        Check.isTrue(s.valid(a), "fresh session invalid");
        clock.advance(Duration.ofMinutes(10));
        Check.isTrue(s.valid(a), "session died early");
        clock.advance(Duration.ofMinutes(16));
        Check.isTrue(!s.valid(a), "idle session survived");
    }

    public void sessionsHaveAnAbsoluteLimit() {
        Sessions s = new Sessions(clock);
        String a = s.create();
        for (int i = 0; i < 5; i++) {
            clock.advance(Duration.ofMinutes(10));
            Check.isTrue(s.valid(a), "died early at " + i);
        }
        clock.advance(Duration.ofMinutes(10));
        Check.isTrue(!s.valid(a), "session outlived the absolute limit");
    }

    public void logoutKillsASessionAndTheOldestIsEvictedAtTheCap() {
        Sessions s = new Sessions(clock);
        String first = s.create();
        s.revoke(first);
        Check.isTrue(!s.valid(first), "logout did nothing");
        String oldest = s.create();
        clock.advance(Duration.ofSeconds(1));
        for (int i = 0; i < 8; i++) {
            s.create();
            clock.advance(Duration.ofSeconds(1));
        }
        Check.isTrue(!s.valid(oldest), "cap not enforced");
        Check.isTrue(s.count() <= 8, "too many sessions: " + s.count());
    }

    public void unknownOrNullTokensAreInvalid() {
        Sessions s = new Sessions(clock);
        Check.isTrue(!s.valid(null), "null");
        Check.isTrue(!s.valid("nope"), "junk");
    }
}
