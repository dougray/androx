// SPDX-License-Identifier: AGPL-3.0-only
// Copyright (C) 2026 dugcanlift
package org.androx.web;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.HashMap;
import java.util.Map;

/**
 * Web sessions: random 256-bit tokens (only their SHA-256 is kept), 15 minutes idle,
 * 1 hour absolute, at most 8 at once (the oldest is dropped).
 */
public final class Sessions {
    private static final Duration IDLE = Duration.ofMinutes(15);
    private static final Duration ABSOLUTE = Duration.ofHours(1);
    private static final int MAX = 8;

    private record Entry(Instant created, Instant lastUsed) {}

    private final Clock clock;
    private final SecureRandom rng = new SecureRandom();
    private final Map<String, Entry> byHash = new HashMap<>();

    public Sessions(Clock clock) {
        this.clock = clock;
    }

    public synchronized String create() {
        purge();
        while (byHash.size() >= MAX) {
            String oldest = null;
            for (Map.Entry<String, Entry> e : byHash.entrySet()) {
                if (oldest == null || e.getValue().created.isBefore(byHash.get(oldest).created)) oldest = e.getKey();
            }
            byHash.remove(oldest);
        }
        byte[] raw = new byte[32];
        rng.nextBytes(raw);
        String token = Base64.getUrlEncoder().withoutPadding().encodeToString(raw);
        Instant now = clock.instant();
        byHash.put(hash(token), new Entry(now, now));
        return token;
    }

    public synchronized boolean valid(String token) {
        if (token == null || token.length() > 100) return false;
        purge();
        String h = hash(token);
        Entry e = byHash.get(h);
        if (e == null) return false;
        byHash.put(h, new Entry(e.created, clock.instant()));
        return true;
    }

    public synchronized void revoke(String token) {
        if (token != null && token.length() <= 100) byHash.remove(hash(token));
    }

    public synchronized int count() {
        purge();
        return byHash.size();
    }

    private void purge() {
        Instant now = clock.instant();
        byHash.values().removeIf(e -> !e.lastUsed.plus(IDLE).isAfter(now) || !e.created.plus(ABSOLUTE).isAfter(now));
    }

    private static String hash(String token) {
        try {
            return Base64.getEncoder().encodeToString(
                    MessageDigest.getInstance("SHA-256").digest(token.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
