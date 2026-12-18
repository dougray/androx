// SPDX-License-Identifier: AGPL-3.0-only
// Copyright (C) 2026 dugcanlift
package org.androx.identity;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.PosixFilePermissions;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.MessageDigest;
import java.security.PrivateKey;
import java.security.PublicKey;
import java.security.SecureRandom;
import java.security.Signature;
import java.security.spec.PKCS8EncodedKeySpec;
import java.security.spec.X509EncodedKeySpec;
import java.util.Base64;
import java.util.List;

/**
 * A node's cryptographic identity: an ECDSA P-256 key pair from the platform
 * provider (the one signature scheme both the JDK and Android's hardware-backed
 * Keystore offer; Android has no software Ed25519). The node id is the SHA-256 of the public key, so it cannot be
 * claimed without the private key. On Android the private key will live in
 * the Keystore; the file form here is for the JVM core and tests.
 */
public final class NodeIdentity {
    private static final String HEADER = "androx-identity v1";
    private static final String ALG = "EC";
    private static final String SIG_ALG = "SHA256withECDSA";
    private static final String CURVE = "secp256r1";

    private final PrivateKey privateKey;
    private final byte[] publicKeyBytes;

    private NodeIdentity(PrivateKey privateKey, byte[] publicKeyBytes) {
        this.privateKey = privateKey;
        this.publicKeyBytes = publicKeyBytes;
    }

    public static NodeIdentity generate() {
        try {
            KeyPairGenerator gen = KeyPairGenerator.getInstance(ALG);
            gen.initialize(new java.security.spec.ECGenParameterSpec(CURVE));
            KeyPair kp = gen.generateKeyPair();
            return new NodeIdentity(kp.getPrivate(), kp.getPublic().getEncoded());
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("ECDSA P-256 unavailable", e);
        }
    }

    /**
     * An identity whose private key may be non-exportable (an Android Keystore key).
     * Such an identity can sign but can never be saved to a file.
     */
    public static NodeIdentity fromKeys(PrivateKey privateKey, PublicKey publicKey) {
        return new NodeIdentity(privateKey, publicKey.getEncoded());
    }

    public String nodeId() {
        return nodeIdOf(publicKeyBytes);
    }

    /** The node id for any public key: lowercase hex SHA-256 of its encoded form. */
    public static String nodeIdOf(byte[] publicKey) {
        try {
            byte[] h = MessageDigest.getInstance("SHA-256").digest(publicKey);
            StringBuilder sb = new StringBuilder(64);
            for (byte b : h) sb.append(String.format("%02x", b));
            return sb.toString();
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }

    /** For the TLS key manager in this package only; the key itself is never exposed outside it. */
    PrivateKey privateKeyForTls() {
        return privateKey;
    }

    public byte[] publicKey() {
        return publicKeyBytes.clone();
    }

    public byte[] sign(byte[] msg) {
        try {
            Signature s = Signature.getInstance(SIG_ALG);
            s.initSign(privateKey);
            s.update(msg);
            return s.sign();
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }

    public static boolean verify(byte[] publicKey, byte[] msg, byte[] sig) {
        try {
            PublicKey pk = KeyFactory.getInstance(ALG).generatePublic(new X509EncodedKeySpec(publicKey));
            Signature s = Signature.getInstance(SIG_ALG);
            s.initVerify(pk);
            s.update(msg);
            return s.verify(sig);
        } catch (GeneralSecurityException | IllegalArgumentException e) {
            return false;
        }
    }

    /**
     * Writes the identity to a private temp file in the same folder, then moves
     * it into place atomically, so a failed save never destroys an existing identity.
     */
    public void save(Path file) {
        byte[] privateBytes = privateKey.getEncoded();
        if (privateBytes == null) throw new IllegalStateException("this key cannot be exported to a file");
        List<String> lines = List.of(
                HEADER,
                Base64.getEncoder().encodeToString(privateBytes),
                Base64.getEncoder().encodeToString(publicKeyBytes));
        Path dir = file.toAbsolutePath().getParent();
        Path tmp = null;
        try {
            try {
                tmp = Files.createTempFile(dir, ".androx-id-", ".tmp", PosixFilePermissions.asFileAttribute(
                        PosixFilePermissions.fromString("rw-------")));
            } catch (UnsupportedOperationException e) {
                tmp = Files.createTempFile(dir, ".androx-id-", ".tmp");
            }
            Files.write(tmp, lines, StandardCharsets.UTF_8);
            Files.move(tmp, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            tmp = null;
        } catch (IOException e) {
            throw new IllegalStateException("cannot save identity", e);
        } finally {
            if (tmp != null) {
                try {
                    Files.deleteIfExists(tmp);
                } catch (IOException ignored) {
                    // best effort: the temp file holds a private key, so we tried
                }
            }
        }
    }

    /** Loads an identity, refusing anything truncated, edited or of another version. */
    public static NodeIdentity load(Path file) {
        try {
            List<String> lines = Files.readAllLines(file, StandardCharsets.UTF_8);
            if (lines.size() != 3 || !lines.get(0).equals(HEADER)) {
                throw new IllegalArgumentException("not a valid androx identity file");
            }
            byte[] priv = Base64.getDecoder().decode(lines.get(1));
            byte[] pub = Base64.getDecoder().decode(lines.get(2));
            PrivateKey sk = KeyFactory.getInstance(ALG).generatePrivate(new PKCS8EncodedKeySpec(priv));
            PublicKey pk = KeyFactory.getInstance(ALG).generatePublic(new X509EncodedKeySpec(pub));
            if (!java.util.Arrays.equals(pk.getEncoded(), pub)) {
                throw new IllegalArgumentException("public key is not in canonical form");
            }
            NodeIdentity id = new NodeIdentity(sk, pub);
            byte[] challenge = new byte[32];
            new SecureRandom().nextBytes(challenge);
            if (!verify(pub, challenge, id.sign(challenge))) {
                throw new IllegalArgumentException("public key does not match private key");
            }
            return id;
        } catch (IOException | GeneralSecurityException | IllegalArgumentException e) {
            if (e instanceof IllegalArgumentException iae) throw iae;
            throw new IllegalArgumentException("cannot load identity: " + e.getMessage(), e);
        }
    }
}
