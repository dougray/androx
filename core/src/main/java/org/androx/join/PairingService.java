// SPDX-License-Identifier: AGPL-3.0-only
// Copyright (C) 2026 dugcanlift
package org.androx.join;

import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Predicate;

/**
 * Issues one-time pairing codes. A code is valid strictly before its expiry,
 * works once, and the whole set is wiped after too many failed attempts.
 * The code itself never travels: callers test candidates with a predicate.
 */
public final class PairingService {
    public static final String ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";
    private static final int CODE_LENGTH = 10;

    private final Clock clock;
    private final Duration ttl;
    private final int maxAttempts;
    private final SecureRandom rng;
    private final Map<String, Instant> expiries = new LinkedHashMap<>();
    private int failures;
    private int exhaustions;

    public PairingService(Clock clock, Duration ttl, int maxAttempts, SecureRandom rng) {
        if (ttl.isZero() || ttl.isNegative()) throw new IllegalArgumentException("ttl must be positive");
        if (maxAttempts < 1) throw new IllegalArgumentException("maxAttempts must be at least 1");
        this.clock = clock;
        this.ttl = ttl;
        this.maxAttempts = maxAttempts;
        this.rng = rng;
    }

    public synchronized String issue() {
        purgeExpired();
        failures = 0; // a new code starts a fresh window of attempts
        String code;
        do {
            StringBuilder sb = new StringBuilder(CODE_LENGTH);
            for (int i = 0; i < CODE_LENGTH; i++) sb.append(ALPHABET.charAt(rng.nextInt(ALPHABET.length())));
            code = sb.toString();
        } while (expiries.containsKey(code));
        expiries.put(code, clock.instant().plus(ttl));
        return code;
    }

    /** True (and the code is consumed) if an unexpired code satisfies the predicate. */
    public synchronized boolean redeem(Predicate<String> matches) {
        purgeExpired();
        if (expiries.isEmpty()) return false;
        for (String code : expiries.keySet()) {
            if (matches.test(code)) {
                expiries.remove(code);
                failures = 0;
                return true;
            }
        }
        if (++failures >= maxAttempts) {
            expiries.clear();
            failures = 0;
            exhaustions++;
        }
        return false;
    }

    /** Kills every live code, for example after a failed join the user does not trust. */
    public synchronized void cancelAll() {
        expiries.clear();
        failures = 0;
    }

    /** How many times too many failed attempts have wiped the codes. */
    public synchronized int exhaustions() {
        return exhaustions;
    }

    public synchronized int activeCount() {
        purgeExpired();
        return expiries.size();
    }

    private void purgeExpired() {
        Instant now = clock.instant();
        expiries.values().removeIf(exp -> !now.isBefore(exp));
        if (expiries.isEmpty()) failures = 0;
    }
}
