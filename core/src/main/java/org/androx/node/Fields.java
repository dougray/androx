// SPDX-License-Identifier: AGPL-3.0-only
// Copyright (C) 2026 dugcanlift
package org.androx.node;

/** One definition of which names and ids Androx accepts, shared by backends and cluster state. */
public final class Fields {
    private Fields() {}

    /** An id: non-blank, no whitespace, no '|'. */
    public static void requireToken(String s, String what) {
        if (s == null || s.isBlank() || s.chars().anyMatch(c -> Character.isWhitespace(c) || c == '|' || c == 0)) {
            throw new IllegalArgumentException("invalid " + what);
        }
    }

    /** Free text such as a name or image: non-blank, no '|', CR, LF or NUL. */
    public static void requireText(String s, String what) {
        if (s == null || s.isBlank() || s.indexOf('|') >= 0 || s.indexOf('\n') >= 0
                || s.indexOf('\r') >= 0 || s.indexOf('\0') >= 0) {
            throw new IllegalArgumentException("invalid " + what);
        }
    }
}
