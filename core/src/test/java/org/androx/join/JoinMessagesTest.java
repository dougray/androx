// SPDX-License-Identifier: AGPL-3.0-only
// Copyright (C) 2026 dugcanlift
package org.androx.join;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import org.androx.testing.Check;

public class JoinMessagesTest {
    private static final byte[] KEY = {1, 2, 3, 4};
    private static final byte[] NONCE = new byte[] {9, 9, 9, 9, 9, 9, 9, 9, 9, 9, 9, 9, 9, 9, 9, 9};

    private static JoinRequest request() {
        return new JoinRequest(KEY, NONCE, "node-b.local", new byte[] {5, 5}, new byte[] {6, 6, 6});
    }

    private static byte[] ascii(String s) {
        return s.getBytes(StandardCharsets.UTF_8);
    }

    public void proofDiffersByRoleCodeKeyAndNonce() {
        byte[] base = JoinCrypto.proof("CODE", "joiner", KEY, NONCE);
        Check.isTrue(!Arrays.equals(base, JoinCrypto.proof("CODE", "responder", KEY, NONCE)), "role ignored");
        Check.isTrue(!Arrays.equals(base, JoinCrypto.proof("CODF", "joiner", KEY, NONCE)), "code ignored");
        Check.isTrue(!Arrays.equals(base, JoinCrypto.proof("CODE", "joiner", new byte[] {1}, NONCE)), "key ignored");
        Check.isTrue(!Arrays.equals(base, JoinCrypto.proof("CODE", "joiner", KEY, new byte[] {1})), "nonce ignored");
    }

    public void proofIsDeterministicAnd32Bytes() {
        byte[] a = JoinCrypto.proof("CODE", "joiner", KEY, NONCE);
        Check.isTrue(Arrays.equals(a, JoinCrypto.proof("CODE", "joiner", KEY, NONCE)), "not deterministic");
        Check.equal(32, a.length);
    }

    public void equalIsFalseForDifferentLengthsAndContent() {
        Check.isTrue(JoinCrypto.equal(new byte[] {1, 2}, new byte[] {1, 2}), "equal arrays differ");
        Check.isTrue(!JoinCrypto.equal(new byte[] {1, 2}, new byte[] {1, 2, 3}), "lengths ignored");
        Check.isTrue(!JoinCrypto.equal(new byte[] {1, 2}, new byte[] {1, 3}), "content ignored");
    }

    public void requestRoundTrips() {
        JoinRequest r = JoinRequest.decode(request().encode());
        Check.isTrue(Arrays.equals(KEY, r.publicKey()), "key");
        Check.isTrue(Arrays.equals(NONCE, r.nonce()), "nonce");
        Check.equal("node-b.local", r.address());
        Check.isTrue(Arrays.equals(new byte[] {5, 5}, r.proof()), "proof");
        Check.isTrue(Arrays.equals(new byte[] {6, 6, 6}, r.signature()), "signature");
    }

    public void acceptRoundTrips() {
        JoinAccept a = JoinAccept.decode(new JoinAccept(KEY, new byte[] {5}, new byte[] {6}).encode());
        Check.isTrue(Arrays.equals(KEY, a.publicKey()), "key");
        Check.isTrue(Arrays.equals(new byte[] {5}, a.proof()), "proof");
        Check.isTrue(Arrays.equals(new byte[] {6}, a.signature()), "signature");
    }

    public void signedBytesCoverEveryRequestField() {
        byte[] base = request().signedBytes();
        Check.isTrue(!Arrays.equals(base, new JoinRequest(KEY, NONCE, "other", new byte[] {5, 5}, new byte[0]).signedBytes()), "address");
        Check.isTrue(!Arrays.equals(base, new JoinRequest(KEY, NONCE, "node-b.local", new byte[] {5}, new byte[0]).signedBytes()), "proof");
        Check.isTrue(!Arrays.equals(base, new JoinRequest(KEY, new byte[16], "node-b.local", new byte[] {5, 5}, new byte[0]).signedBytes()), "nonce");
        Check.isTrue(!Arrays.equals(base, new JoinRequest(new byte[] {1}, NONCE, "node-b.local", new byte[] {5, 5}, new byte[0]).signedBytes()), "key");
    }

    public void signedBytesNotAmbiguousAcrossFieldBoundaries() {
        JoinAccept a = new JoinAccept(new byte[] {1, 2}, new byte[] {3}, new byte[0]);
        JoinAccept b = new JoinAccept(new byte[] {1}, new byte[] {2, 3}, new byte[0]);
        Check.isTrue(!Arrays.equals(a.signedBytes(NONCE), b.signedBytes(NONCE)), "fields run together");
    }

    public void requestDecodeRejectsBadInput() {
        byte[] good = request().encode();
        String text = new String(good, StandardCharsets.UTF_8);
        Check.throwsIllegalArgument(() -> JoinRequest.decode(Arrays.copyOf(good, good.length / 2)));
        Check.throwsIllegalArgument(() -> JoinRequest.decode(ascii(text.replace("v1", "v2"))));
        Check.throwsIllegalArgument(() -> JoinRequest.decode(ascii(text.replace("\nreq\n", "\nacc\n"))));
        Check.throwsIllegalArgument(() -> JoinRequest.decode(new byte[5000]));
        Check.throwsIllegalArgument(() -> JoinRequest.decode(ascii(text.replace("\n", "\r\n"))));
        Check.throwsIllegalArgument(() -> JoinRequest.decode(ascii(text + "extra\n")));
        Check.throwsIllegalArgument(() -> JoinRequest.decode(ascii("androx-join v1\nreq\n!!!\n!!!\nx\n!!!\n!!!\n")));
        Check.throwsIllegalArgument(() -> JoinRequest.decode(null));
    }

    public void acceptDecodeRejectsBadInput() {
        byte[] req = request().encode();
        Check.throwsIllegalArgument(() -> JoinAccept.decode(req));
        Check.throwsIllegalArgument(() -> JoinAccept.decode(new byte[0]));
    }

    public void oversizedFieldRejected() {
        byte[] big = new byte[300];
        Check.throwsIllegalArgument(() -> new JoinRequest(big, NONCE, "a", new byte[1], new byte[1]).encode());
        Check.throwsIllegalArgument(() -> JoinRequest.decode(
                ascii("androx-join v1\nreq\n" + java.util.Base64.getEncoder().encodeToString(big) + "\nAA==\nx\nAA==\nAA==\n")));
    }

    public void badAddressRejected() {
        Check.throwsIllegalArgument(() -> new JoinRequest(KEY, NONCE, "has space", new byte[1], new byte[1]));
        Check.throwsIllegalArgument(() -> new JoinRequest(KEY, NONCE, "", new byte[1], new byte[1]));
    }

    public void addressWithMarkupOrControlCharactersRejected() {
        for (String bad : new String[] {"<script>x</script>", "a\u001bb", "a\u202eb", "a\u0085b", "a b", "a/b", "a;b"}) {
            Check.throwsIllegalArgument(() -> new JoinRequest(KEY, NONCE, bad, new byte[1], new byte[1]));
        }
    }

    public void ordinaryHostAndPortAddressesAccepted() {
        for (String ok : new String[] {"a.local", "192-168-1-5:8443", "[fe80--1]:8443", "node_1.example"}) {
            new JoinRequest(KEY, NONCE, ok, new byte[1], new byte[1]);
        }
    }
}
