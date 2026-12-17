// SPDX-License-Identifier: AGPL-3.0-only
// Copyright (C) 2026 dugcanlift
package org.androx.join;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.Arrays;
import org.androx.testing.Check;

public class FrameCodecTest {
    public void roundTrips() throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        FrameCodec.write(out, new byte[] {1, 2, 3});
        Check.isTrue(Arrays.equals(new byte[] {1, 2, 3}, FrameCodec.read(new ByteArrayInputStream(out.toByteArray()))), "round trip");
    }

    public void emptyFrameRoundTrips() throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        FrameCodec.write(out, new byte[0]);
        Check.equal(0, FrameCodec.read(new ByteArrayInputStream(out.toByteArray())).length);
    }

    public void rejectsOversizedLengthWithoutReadingBody() throws IOException {
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        new DataOutputStream(bos).writeInt(4097);
        ByteArrayInputStream in = new ByteArrayInputStream(bos.toByteArray());
        Check.throwsIllegalArgument(() -> {
            try {
                FrameCodec.read(in);
            } catch (IOException e) {
                throw new AssertionError("should have been rejected before reading: " + e);
            }
        });
    }

    public void rejectsNegativeLength() throws IOException {
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        new DataOutputStream(bos).writeInt(-1);
        Check.throwsIllegalArgument(() -> {
            try {
                FrameCodec.read(new ByteArrayInputStream(bos.toByteArray()));
            } catch (IOException e) {
                throw new AssertionError(e);
            }
        });
    }

    public void writeRejectsOversizedPayload() {
        Check.throwsIllegalArgument(() -> {
            try {
                FrameCodec.write(new ByteArrayOutputStream(), new byte[4097]);
            } catch (IOException e) {
                throw new AssertionError(e);
            }
        });
    }

    public void shortReadThrowsIOException() throws IOException {
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        DataOutputStream d = new DataOutputStream(bos);
        d.writeInt(10);
        d.write(new byte[3]);
        try {
            FrameCodec.read(new ByteArrayInputStream(bos.toByteArray()));
        } catch (IOException expected) {
            return;
        }
        throw new AssertionError("short read did not throw");
    }
}
