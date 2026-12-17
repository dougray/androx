// SPDX-License-Identifier: AGPL-3.0-only
// Copyright (C) 2026 dugcanlift
package org.androx.web;

import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;

/** Strict parser for application/x-www-form-urlencoded text (query strings and POST bodies). */
final class Form {
    private static final int MAX_FIELDS = 16;

    private Form() {}

    /** Throws IllegalArgumentException on duplicate keys, missing values, bad escapes or invalid UTF-8. */
    static Map<String, String> parse(String text) {
        Map<String, String> out = new HashMap<>();
        if (text.isEmpty()) return out;
        String[] pairs = text.split("&", -1);
        if (pairs.length > MAX_FIELDS) throw new IllegalArgumentException("too many fields");
        for (String p : pairs) {
            int eq = p.indexOf('=');
            if (eq <= 0) throw new IllegalArgumentException("bad field");
            String k = decode(p.substring(0, eq));
            String v = decode(p.substring(eq + 1));
            if (out.put(k, v) != null) throw new IllegalArgumentException("duplicate field " + k);
        }
        return out;
    }

    private static String decode(String s) {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '+') {
                bytes.write(' ');
            } else if (c == '%') {
                if (i + 2 >= s.length()) throw new IllegalArgumentException("bad escape");
                int hi = Character.digit(s.charAt(i + 1), 16);
                int lo = Character.digit(s.charAt(i + 2), 16);
                if (hi < 0 || lo < 0) throw new IllegalArgumentException("bad escape");
                bytes.write(hi * 16 + lo);
                i += 2;
            } else if (c < 0x80) {
                bytes.write(c);
            } else {
                throw new IllegalArgumentException("non-ascii in form data");
            }
        }
        try {
            return StandardCharsets.UTF_8.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(bytes.toByteArray())).toString();
        } catch (CharacterCodingException e) {
            throw new IllegalArgumentException("invalid text");
        }
    }
}
