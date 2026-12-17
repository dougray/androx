// SPDX-License-Identifier: AGPL-3.0-only
// Copyright (C) 2026 dugcanlift
package org.androx.join;

import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import org.androx.testing.Check;
import org.androx.testing.MutableClock;

public class PairingServiceTest {
    private static final Duration TTL = Duration.ofMinutes(5);
    private final MutableClock clock = new MutableClock(Instant.parse("2026-01-01T00:00:00Z"));

    private PairingService svc(int maxAttempts) {
        return new PairingService(clock, TTL, maxAttempts, new SecureRandom());
    }

    public void issuedCodeIs10CharsFromAlphabet() {
        String code = svc(5).issue();
        Check.equal(10, code.length());
        for (char c : code.toCharArray()) {
            Check.isTrue(PairingService.ALPHABET.indexOf(c) >= 0, "bad char " + c);
        }
    }

    public void codeWorksOnceThenNever() {
        PairingService s = svc(5);
        String code = s.issue();
        Check.isTrue(s.redeem(c -> c.equals(code)), "first redeem failed");
        Check.isTrue(!s.redeem(c -> c.equals(code)), "second redeem worked");
    }

    public void codeValidBeforeTtlInvalidAtTtl() {
        PairingService s = svc(5);
        String a = s.issue();
        clock.advance(TTL.minusMillis(1));
        Check.isTrue(s.redeem(c -> c.equals(a)), "code should still be valid just before ttl");
        String b = s.issue();
        clock.advance(TTL);
        Check.isTrue(!s.redeem(c -> c.equals(b)), "code should be dead at exactly ttl");
    }

    public void failedGuessesExhaustCodeEvenIfNextGuessCorrect() {
        PairingService s = svc(3);
        String code = s.issue();
        for (int i = 0; i < 3; i++) Check.isTrue(!s.redeem(c -> false), "wrong guess accepted");
        Check.isTrue(!s.redeem(c -> c.equals(code)), "correct code worked after exhaustion");
        Check.equal(0, s.activeCount());
    }

    public void twoIssuedCodesAreDifferent() {
        PairingService s = svc(5);
        Check.isTrue(!s.issue().equals(s.issue()), "codes collided");
    }

    public void redeemWithNoActiveCodeCountsNothingAndIsFalse() {
        PairingService s = svc(1);
        Check.isTrue(!s.redeem(c -> true), "redeemed with no code");
        String code = s.issue();
        Check.isTrue(s.redeem(c -> c.equals(code)), "fresh code should still work");
    }

    public void staleFailuresDoNotCarryToANewCodeAfterExpiry() {
        PairingService s = svc(5);
        s.issue();
        for (int i = 0; i < 4; i++) Check.isTrue(!s.redeem(c -> false), "wrong guess accepted");
        clock.advance(TTL);
        String b = s.issue();
        Check.isTrue(!s.redeem(c -> false), "wrong guess accepted");
        Check.isTrue(s.redeem(c -> c.equals(b)), "new code was killed by old failures");
    }

    public void newCodeGetsFreshAttempts() {
        PairingService s = svc(3);
        s.issue();
        s.redeem(c -> false);
        s.redeem(c -> false);
        String b = s.issue();
        s.redeem(c -> false);
        s.redeem(c -> false);
        Check.isTrue(s.redeem(c -> c.equals(b)), "fresh code did not get fresh attempts");
    }

    public void cancelAllKillsActiveCodes() {
        PairingService s = svc(5);
        String a = s.issue();
        s.cancelAll();
        Check.equal(0, s.activeCount());
        Check.isTrue(!s.redeem(c -> c.equals(a)), "cancelled code worked");
    }

    public void exhaustionsCounterCountsWipes() {
        PairingService s = svc(2);
        Check.equal(0, s.exhaustions());
        s.issue();
        s.redeem(c -> false);
        s.redeem(c -> false);
        Check.equal(1, s.exhaustions());
    }
}
