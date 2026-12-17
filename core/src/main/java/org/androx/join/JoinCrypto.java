// SPDX-License-Identifier: AGPL-3.0-only
// Copyright (C) 2026 dugcanlift
package org.androx.join;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/** Proofs that a party knows the pairing code, built only from platform HMAC-SHA256. */
public final class JoinCrypto {
    private JoinCrypto() {}

    /** HMAC-SHA256 keyed by the code over the role, the sender's public key and the joiner's nonce. */
    public static byte[] proof(String code, String role, byte[] publicKey, byte[] nonce) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(code.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            return mac.doFinal(Wire.frame("androx-join-v1|" + role, publicKey, nonce));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }

    /** Constant-time comparison. */
    public static boolean equal(byte[] a, byte[] b) {
        return MessageDigest.isEqual(a, b);
    }
}
