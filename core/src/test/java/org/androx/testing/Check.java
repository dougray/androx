// SPDX-License-Identifier: AGPL-3.0-only
// Copyright (C) 2026 dugcanlift
package org.androx.testing;

import java.util.Objects;

/** Minimal assertion helpers for the home-made test harness (no JUnit). */
public final class Check {
    private Check() {}

    public static void equal(Object expected, Object actual) {
        if (!Objects.equals(expected, actual)) {
            throw new AssertionError("expected <" + expected + "> but was <" + actual + ">");
        }
    }

    public static void isTrue(boolean cond, String msg) {
        if (!cond) throw new AssertionError(msg);
    }

    public static void throwsIllegalArgument(Runnable r) {
        throwsType(IllegalArgumentException.class, r);
    }

    public static void throwsIllegalState(Runnable r) {
        throwsType(IllegalStateException.class, r);
    }

    public static void throwsA(Class<? extends RuntimeException> type, Runnable r) {
        throwsType(type, r);
    }

    public static void throwsUnsupported(Runnable r) {
        throwsType(UnsupportedOperationException.class, r);
    }

    private static void throwsType(Class<? extends RuntimeException> type, Runnable r) {
        try {
            r.run();
        } catch (RuntimeException e) {
            if (type.isInstance(e)) return;
            throw new AssertionError("expected " + type.getSimpleName() + " but got " + e);
        }
        throw new AssertionError("expected " + type.getSimpleName() + " but nothing was thrown");
    }
}
