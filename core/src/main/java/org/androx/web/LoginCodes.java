package org.androx.web;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * One-time web login codes shown on the phone. A code works once, lives 2 minutes, and
 * five wrong guesses wipe every live code, so the web login cannot be brute-forced.
 */
public final class LoginCodes {
    private static final String ALPHABET = "23456789ABCDEFGHJKMNPQRSTUVWXYZ"; // no 0/O/1/I/L
    private static final int LENGTH = 10;
    private static final Duration TTL = Duration.ofMinutes(2);
    private static final int MAX_WRONG = 5;
    private static final int MAX_LIVE = 4;

    private record Live(byte[] code, Instant expires) {}

    private final Clock clock;
    private final SecureRandom rng = new SecureRandom();
    private final List<Live> live = new ArrayList<>();
    private int wrong;

    public LoginCodes(Clock clock) {
        this.clock = clock;
    }

    public synchronized String issue() {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < LENGTH; i++) sb.append(ALPHABET.charAt(rng.nextInt(ALPHABET.length())));
        purge();
        while (live.size() >= MAX_LIVE) live.remove(0);
        live.add(new Live(sb.toString().getBytes(StandardCharsets.US_ASCII), clock.instant().plus(TTL)));
        wrong = 0;
        return sb.toString();
    }

    public synchronized boolean consume(String attempt) {
        purge();
        if (attempt == null || attempt.length() > 64) return fail();
        byte[] a = attempt.trim().toUpperCase(Locale.ROOT).getBytes(StandardCharsets.US_ASCII);
        Live hit = null;
        for (Live l : live) {
            if (MessageDigest.isEqual(l.code, a)) hit = l;
        }
        if (hit == null) return fail();
        live.remove(hit);
        wrong = 0;
        return true;
    }

    public synchronized void cancelAll() {
        live.clear();
    }

    private boolean fail() {
        if (++wrong >= MAX_WRONG) {
            live.clear();
            wrong = 0;
        }
        return false;
    }

    private void purge() {
        Instant now = clock.instant();
        live.removeIf(l -> !l.expires.isAfter(now));
    }
}
