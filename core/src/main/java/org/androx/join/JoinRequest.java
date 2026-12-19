// SPDX-License-Identifier: AGPL-3.0-only
// Copyright (C) 2026 dugcanlift
package org.androx.join;

import java.nio.charset.StandardCharsets;
import java.util.List;

/** What a new node sends to join: its key, a nonce, where to reach it, a code proof and its signature. */
public record JoinRequest(byte[] publicKey, byte[] nonce, String address, byte[] proof, byte[] signature) {
    /** A host or host:port made only of letters, digits and . : _ - [ ] (no markup, no control characters). */
    private static final java.util.regex.Pattern ADDRESS =
            java.util.regex.Pattern.compile("[A-Za-z0-9._:\\[\\]-]{1,128}");

    static final int NONCE_BYTES = 16;

    public JoinRequest {
        if (address == null || !ADDRESS.matcher(address).matches()) {
            throw new IllegalArgumentException("invalid address");
        }
        if (nonce == null || nonce.length != NONCE_BYTES) throw new IllegalArgumentException("invalid nonce");
        publicKey = publicKey.clone();
        nonce = nonce.clone();
        proof = proof.clone();
        signature = signature.clone();
    }

    /** The bytes the joiner signs: every field except the signature itself. */
    public byte[] signedBytes() {
        return Wire.frame("androx-join-req-v1", publicKey, nonce, address.getBytes(StandardCharsets.UTF_8), proof);
    }

    public byte[] encode() {
        return Wire.message("req", Wire.b64(publicKey), Wire.b64(nonce), address, Wire.b64(proof), Wire.b64(signature));
    }

    public static JoinRequest decode(byte[] msg) {
        List<String> f = Wire.parse(msg, "req", 5);
        return new JoinRequest(Wire.unb64(f.get(0)), Wire.unb64(f.get(1)), f.get(2),
                Wire.unb64(f.get(3)), Wire.unb64(f.get(4)));
    }
}
