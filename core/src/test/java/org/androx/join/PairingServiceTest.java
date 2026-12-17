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
}
