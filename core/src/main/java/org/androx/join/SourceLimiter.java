// SPDX-License-Identifier: AGPL-3.0-only
// Copyright (C) 2026 dugcanlift
package org.androx.join;

import java.time.Clock;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Limits how many connections one source address may open per time window, so a single neighbour cannot
 * use up the node's connection slots or force endless handshakes. Memory is bounded: when many sources
 * appear the least recently seen ones are forgotten (a forgotten source simply starts a fresh window).
 */
public final class SourceLimiter {
    private static final class Window {
        long startMillis;
        int count;
    }

    private final Clock clock;
    private final int maxPerWindow;
    private final long windowMillis;
    private final Map<String, Window> windows;

    public SourceLimiter(Clock clock, int maxPerWindow, long windowMillis, int maxSources) {
        if (maxPerWindow < 1 || windowMillis < 1 || maxSources < 1) throw new IllegalArgumentException("limits must be positive");
        this.clock = clock;
        this.maxPerWindow = maxPerWindow;
        this.windowMillis = windowMillis;
        this.windows = new LinkedHashMap<>(16, 0.75f, true) {
            @Override
            protected boolean removeEldestEntry(Map.Entry<String, Window> eldest) {
                return size() > maxSources;
            }
        };
    }

    /** True if this source may open another connection now (and counts it). */
    public synchronized boolean allow(String source) {
        long now = clock.millis();
        Window w = windows.get(source);
        if (w == null || now - w.startMillis >= windowMillis) {
            w = new Window();
            w.startMillis = now;
            windows.put(source, w);
        }
        if (w.count >= maxPerWindow) return false;
        w.count++;
        return true;
    }

    /** How many sources are currently tracked (for tests). */
    synchronized int tracked() {
        return windows.size();
    }
}
