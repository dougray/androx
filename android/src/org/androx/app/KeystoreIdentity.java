// SPDX-License-Identifier: AGPL-3.0-only
// Copyright (C) 2026 dugcanlift
package org.androx.app;

import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import java.io.IOException;
import java.security.GeneralSecurityException;
import java.security.KeyPairGenerator;
import java.security.KeyStore;
import java.security.PrivateKey;
import java.security.PublicKey;
import java.security.spec.ECGenParameterSpec;
import org.androx.identity.NodeIdentity;

/**
 * The node's identity key lives inside the Android Keystore: generated there,
 * never readable by the app, and it survives app restarts.
 */
final class KeystoreIdentity {
    private static final String ALIAS = "androx-node-identity";

    private KeystoreIdentity() {}

    static NodeIdentity loadOrCreate() throws GeneralSecurityException, IOException {
        KeyStore ks = KeyStore.getInstance("AndroidKeyStore");
        ks.load(null);
        if (!ks.containsAlias(ALIAS)) {
            KeyPairGenerator gen = KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_EC, "AndroidKeyStore");
            gen.initialize(new KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_SIGN)
                    .setAlgorithmParameterSpec(new ECGenParameterSpec("secp256r1"))
                    .setDigests(KeyProperties.DIGEST_SHA256, KeyProperties.DIGEST_NONE) // NONE: the platform TLS signs a precomputed handshake digest
                    .build());
            gen.generateKeyPair();
        }
        PrivateKey priv = (PrivateKey) ks.getKey(ALIAS, null);
        PublicKey pub = ks.getCertificate(ALIAS).getPublicKey();
        if (priv == null || pub == null) throw new GeneralSecurityException("identity key missing from Keystore");
        // A key made before the TLS channel existed cannot sign TLS handshakes. Replacing it would silently change
        // this node's identity, so refuse loudly instead (pre-release only; clear the app's data to start fresh).
        android.security.keystore.KeyInfo info = java.security.KeyFactory.getInstance(priv.getAlgorithm(), "AndroidKeyStore")
                .getKeySpec(priv, android.security.keystore.KeyInfo.class);
        if (!java.util.Arrays.asList(info.getDigests()).contains(KeyProperties.DIGEST_NONE)) {
            throw new GeneralSecurityException("identity key predates the encrypted channel; clear this app's data");
        }
        return NodeIdentity.fromKeys(priv, pub);
    }
}
