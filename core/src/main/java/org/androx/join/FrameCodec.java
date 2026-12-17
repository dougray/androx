// SPDX-License-Identifier: AGPL-3.0-only
// Copyright (C) 2026 dugcanlift
package org.androx.join;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;

/** Length-prefixed frames: 4-byte big-endian length, then the bytes, at most 4096. */
public final class FrameCodec {
    public static final int MAX_FRAME = 4096;

    private FrameCodec() {}

    public static void write(OutputStream out, byte[] data) throws IOException {
        if (data.length > MAX_FRAME) throw new IllegalArgumentException("frame too large");
        DataOutputStream d = new DataOutputStream(out);
        d.writeInt(data.length);
        d.write(data);
        d.flush();
    }

    /** Rejects a bad length before reading any body; a short body is an IOException. */
    public static byte[] read(InputStream in) throws IOException {
        DataInputStream d = new DataInputStream(in);
        int len = d.readInt();
        if (len < 0 || len > MAX_FRAME) throw new IllegalArgumentException("bad frame length");
        byte[] data = new byte[len];
        d.readFully(data);
        return data;
    }
}
