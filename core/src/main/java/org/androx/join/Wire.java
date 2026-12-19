// SPDX-License-Identifier: AGPL-3.0-only
// Copyright (C) 2026 dugcanlift
package org.androx.join;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Base64;
import java.util.List;

/** Strict, size-limited encoding helpers shared by the join and signed-message codecs. */
final class Wire {
    static final int MAX_MESSAGE = 4096;
    static final int MAX_FIELD = 256;
    static final int MAX_PAYLOAD_FIELD = 3072;
    static final String HEADER = "androx-join v1";

    private Wire() {}

    /** Length-prefixed concatenation, so field boundaries can never be confused. */
    static byte[] frame(String domain, byte[]... parts) {
        try {
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            DataOutputStream out = new DataOutputStream(bos);
            byte[] d = domain.getBytes(StandardCharsets.UTF_8);
            out.writeInt(d.length);
            out.write(d);
            for (byte[] p : parts) {
                out.writeInt(p.length);
                out.write(p);
            }
            return bos.toByteArray();
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    static byte[] message(String kind, String... fieldLines) {
        return messageWith(HEADER, kind, fieldLines);
    }

    static byte[] messageWith(String header, String kind, String... fieldLines) {
        StringBuilder sb = new StringBuilder(header).append('\n').append(kind).append('\n');
        for (String l : fieldLines) sb.append(l).append('\n');
        byte[] out = sb.toString().getBytes(StandardCharsets.UTF_8);
        if (out.length > MAX_MESSAGE) throw new IllegalArgumentException("message too large");
        return out;
    }

    /** Validates the envelope and returns the field lines. Throws IllegalArgumentException on anything off. */
    static List<String> parse(byte[] msg, String kind, int fieldCount) {
        return parseWith(HEADER, msg, kind, fieldCount);
    }

    static List<String> parseWith(String header, byte[] msg, String kind, int fieldCount) {
        if (msg == null) throw new IllegalArgumentException("no message");
        if (msg.length > MAX_MESSAGE) throw new IllegalArgumentException("message too large");
        String text;
        try {
            text = StandardCharsets.UTF_8.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(msg)).toString();
        } catch (CharacterCodingException e) {
            throw new IllegalArgumentException("not valid text");
        }
        if (text.indexOf('\r') >= 0 || !text.endsWith("\n")) throw new IllegalArgumentException("bad line endings");
        String[] parts = text.split("\n", -1);
        // last element is the empty string after the final newline
        if (parts.length != fieldCount + 3) throw new IllegalArgumentException("wrong number of lines");
        if (!parts[0].equals(header)) throw new IllegalArgumentException("unsupported version");
        if (!parts[1].equals(kind)) throw new IllegalArgumentException("wrong message kind");
        return Arrays.asList(parts).subList(2, 2 + fieldCount);
    }

    static String b64(byte[] value) {
        return b64(value, MAX_FIELD);
    }

    static String b64(byte[] value, int max) {
        if (value == null || value.length > max) throw new IllegalArgumentException("field too large");
        return Base64.getEncoder().encodeToString(value);
    }

    static byte[] unb64(String line) {
        return unb64(line, MAX_FIELD);
    }

    static byte[] unb64(String line, int max) {
        byte[] v = Base64.getDecoder().decode(line);
        if (v.length > max) throw new IllegalArgumentException("field too large");
        // one spelling per value: no missing padding, no stray bits
        if (!Base64.getEncoder().encodeToString(v).equals(line)) throw new IllegalArgumentException("not canonical base64");
        return v;
    }
}
