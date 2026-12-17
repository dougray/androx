// SPDX-License-Identifier: AGPL-3.0-only
// Copyright (C) 2026 dugcanlift
package org.androx.join;

import java.util.List;

/** The existing node's reply: its key, a proof it knows the code, and its signature. */
public record JoinAccept(byte[] publicKey, byte[] proof, byte[] signature) {
    public JoinAccept {
        publicKey = publicKey.clone();
        proof = proof.clone();
        signature = signature.clone();
    }

    /** The bytes the responder signs, bound to the joiner's nonce. */
    public byte[] signedBytes(byte[] joinerNonce) {
        return Wire.frame("androx-join-acc-v1", joinerNonce, publicKey, proof);
    }

    public byte[] encode() {
        return Wire.message("acc", Wire.b64(publicKey), Wire.b64(proof), Wire.b64(signature));
    }

    public static JoinAccept decode(byte[] msg) {
        List<String> f = Wire.parse(msg, "acc", 3);
        return new JoinAccept(Wire.unb64(f.get(0)), Wire.unb64(f.get(1)), Wire.unb64(f.get(2)));
    }
}
