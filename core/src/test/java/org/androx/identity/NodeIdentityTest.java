// SPDX-License-Identifier: AGPL-3.0-only
// Copyright (C) 2026 dugcanlift
package org.androx.identity;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Base64;
import java.util.List;
import org.androx.testing.Check;

public class NodeIdentityTest {
    public void nodeIdIs64HexChars() {
        String id = NodeIdentity.generate().nodeId();
        Check.equal(64, id.length());
        Check.isTrue(id.matches("[0-9a-f]{64}"), "not lowercase hex: " + id);
    }

    public void signatureVerifiesAndTamperFails() {
        NodeIdentity n = NodeIdentity.generate();
        byte[] msg = "join cluster".getBytes(StandardCharsets.UTF_8);
        byte[] sig = n.sign(msg);
        Check.isTrue(NodeIdentity.verify(n.publicKey(), msg, sig), "valid signature rejected");
        byte[] bad = msg.clone();
        bad[0] ^= 1;
        Check.isTrue(!NodeIdentity.verify(n.publicKey(), bad, sig), "tampered message accepted");
    }

    public void signatureFromOtherNodeFails() {
        byte[] msg = "x".getBytes(StandardCharsets.UTF_8);
        byte[] sig = NodeIdentity.generate().sign(msg);
        Check.isTrue(!NodeIdentity.verify(NodeIdentity.generate().publicKey(), msg, sig), "wrong key accepted");
    }

    public void saveLoadKeepsSameNodeId() throws IOException {
        Path f = Files.createTempFile("androx-id", ".txt");
        NodeIdentity n = NodeIdentity.generate();
        n.save(f);
        Check.equal(n.nodeId(), NodeIdentity.load(f).nodeId());
    }

    public void loadRejectsTruncatedFile() throws IOException {
        Path f = saved();
        String text = Files.readString(f);
        Files.writeString(f, text.substring(0, text.length() / 2));
        Check.throwsIllegalArgument(() -> NodeIdentity.load(f));
    }

    public void loadRejectsWrongVersionHeader() throws IOException {
        Path f = saved();
        Files.writeString(f, Files.readString(f).replace("androx-identity v1", "androx-identity v2"));
        Check.throwsIllegalArgument(() -> NodeIdentity.load(f));
    }

    public void loadRejectsEditedPublicKey() throws IOException {
        Path f = saved();
        List<String> lines = Files.readAllLines(f);
        lines.set(2, Base64.getEncoder().encodeToString(NodeIdentity.generate().publicKey()));
        Files.write(f, lines);
        Check.throwsIllegalArgument(() -> NodeIdentity.load(f));
    }

    public void loadRejectsMissingFile() {
        Check.throwsIllegalArgument(() -> NodeIdentity.load(Path.of("/nonexistent/androx-id")));
    }

    private static Path saved() throws IOException {
        Path f = Files.createTempFile("androx-id", ".txt");
        NodeIdentity.generate().save(f);
        return f;
    }

    public void loadRejectsNonCanonicalPublicKey() throws IOException {
        Path f = saved();
        List<String> lines = Files.readAllLines(f);
        byte[] pub = Base64.getDecoder().decode(lines.get(2));
        lines.set(2, Base64.getEncoder().encodeToString(java.util.Arrays.copyOf(pub, pub.length + 2)));
        Files.write(f, lines);
        Check.throwsIllegalArgument(() -> NodeIdentity.load(f));
    }

    public void saveOverwritesAtomicallyAndLeavesNoTempFiles() throws IOException {
        Path dir = Files.createTempDirectory("androx-id-dir");
        Path f = dir.resolve("id.txt");
        NodeIdentity.generate().save(f);
        NodeIdentity b = NodeIdentity.generate();
        b.save(f);
        Check.equal(b.nodeId(), NodeIdentity.load(f).nodeId());
        try (var s = Files.list(dir)) {
            Check.equal(1L, s.count());
        }
    }

    public void nodeIdOfMatchesNodeId() {
        NodeIdentity n = NodeIdentity.generate();
        Check.equal(n.nodeId(), NodeIdentity.nodeIdOf(n.publicKey()));
    }

    /** A stand-in for a Keystore key: usable by its provider, but its bytes can never be read out. */
    private static final class OpaqueKey implements java.security.PrivateKey {
        private static final long serialVersionUID = 1L;

        @Override
        public String getAlgorithm() {
            return "EC";
        }

        @Override
        public String getFormat() {
            return null;
        }

        @Override
        public byte[] getEncoded() {
            return null;
        }
    }

    public void identityBackedByNonExportableKeyCannotBeSavedToAFile() throws IOException {
        NodeIdentity real = NodeIdentity.generate();
        java.security.PublicKey pub = publicKeyOf(real);
        NodeIdentity keystoreLike = NodeIdentity.fromKeys(new OpaqueKey(), pub);
        Check.equal(real.nodeId(), keystoreLike.nodeId());
        Path f = Files.createTempFile("androx-id", ".txt");
        Files.delete(f);
        Check.throwsIllegalState(() -> keystoreLike.save(f));
        Check.isTrue(!Files.exists(f), "a file was written for a key that cannot be exported");
    }

    private static java.security.PublicKey publicKeyOf(NodeIdentity n) {
        try {
            return java.security.KeyFactory.getInstance("EC")
                    .generatePublic(new java.security.spec.X509EncodedKeySpec(n.publicKey()));
        } catch (java.security.GeneralSecurityException e) {
            throw new AssertionError(e);
        }
    }
}
