// SPDX-License-Identifier: AGPL-3.0-only
// Copyright (C) 2026 dugcanlift
package org.androx.identity;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.Principal;
import java.security.PrivateKey;
import java.security.PublicKey;
import java.security.SecureRandom;
import java.security.cert.CertificateException;
import java.security.cert.CertificateFactory;
import java.security.cert.X509Certificate;
import java.util.Arrays;
import java.util.function.Function;
import javax.net.ssl.KeyManager;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.TrustManager;
import javax.net.ssl.X509KeyManager;
import javax.net.ssl.X509TrustManager;

/**
 * TLS 1.3 for node-to-node traffic using only the platform's TLS. Every node presents a self-signed
 * certificate for its own identity key, so the TLS peer IS the node id used everywhere else. There are
 * no certificate authorities: a client connecting to a known peer requires the peer's key to hash to the
 * stored node id and fails closed otherwise. For a first pairing nothing is pinned yet, so any well-formed
 * certificate is accepted there; the one-time code and the fingerprint check authenticate that step.
 * Clients send no certificate; the signed messages inside the channel authenticate callers.
 * The private key is used only through the platform (on Android it stays in the Keystore).
 */
public final class NodeTls {
    private static final String ALIAS = "androx";
    private static final String[] PROTOCOLS = {"TLSv1.3"};
    private static final byte[] P256_SPKI_PREFIX = hex("3059301306072a8648ce3d020106082a8648ce3d030107034200");
    private static final byte[] OID_ECDSA_SHA256 = hex("2a8648ce3d040302");
    private static final byte[] OID_COMMON_NAME = hex("550403");
    // Fixed, very wide validity: trust is the pinned key, never dates, so a phone with a wrong or reset clock
    // must not break connections. (UTCTime covers up to 2049, GeneralizedTime beyond.)
    private static final byte[] NOT_BEFORE = tlv(0x17, "000101000000Z".getBytes(StandardCharsets.US_ASCII));
    private static final byte[] NOT_AFTER = tlv(0x18, "99991231235959Z".getBytes(StandardCharsets.US_ASCII));

    private final X509Certificate cert;
    private final SSLContext serverContext;
    private final Function<String, String> expectedNodeIdForAddress;

    /**
     * @param expectedNodeIdForAddress node id a peer at this address must prove, or null when it is not yet known
     */
    public NodeTls(NodeIdentity identity, Function<String, String> expectedNodeIdForAddress) {
        this.expectedNodeIdForAddress = expectedNodeIdForAddress;
        this.cert = certificate(identity);
        try {
            serverContext = SSLContext.getInstance("TLSv1.3");
            serverContext.init(new KeyManager[] {new Keys(identity.privateKeyForTls(), cert)}, null, new SecureRandom());
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("TLS 1.3 is not available", e);
        }
    }

    /** Wraps an accepted connection (server side). The caller sets a read timeout, then calls startHandshake. */
    public SSLSocket server(Socket accepted) {
        try {
            SSLSocket s = (SSLSocket) serverContext.getSocketFactory().createSocket(accepted, null, accepted.getPort(), true);
            s.setUseClientMode(false);
            s.setEnabledProtocols(PROTOCOLS);
            return s;
        } catch (java.io.IOException e) {
            throw new IllegalStateException("cannot start TLS", e);
        }
    }

    /** Wraps an outgoing connection to the node at {@code address}, pinned to the node id known for that address. */
    public SSLSocket client(Socket connected, String address) {
        String expected = expectedNodeIdForAddress.apply(address);
        try {
            SSLContext ctx = SSLContext.getInstance("TLSv1.3");
            ctx.init(null, new TrustManager[] {new Pin(expected)}, new SecureRandom());
            SSLSocket s = (SSLSocket) ctx.getSocketFactory().createSocket(connected, null, connected.getPort(), true);
            s.setUseClientMode(true);
            s.setEnabledProtocols(PROTOCOLS);
            return s;
        } catch (GeneralSecurityException | java.io.IOException e) {
            throw new IllegalStateException("cannot start TLS", e);
        }
    }

    /** This node's own certificate. */
    public X509Certificate certificate() {
        return cert;
    }

    /**
     * Refuses a certificate that is not a well-formed P-256 self-signed one, or not the pinned node. Dates are
     * deliberately not checked: anyone holding the key could write any dates, so they add no security, and a
     * phone with a wrong clock would otherwise be locked out.
     */
    public static void checkPeer(X509Certificate c, String expectedNodeId) throws CertificateException {
        try {
            requireP256(c.getPublicKey());
            c.verify(c.getPublicKey());
        } catch (GeneralSecurityException | IllegalArgumentException e) {
            throw new CertificateException("certificate refused: " + e.getMessage(), e);
        }
        if (expectedNodeId != null && !expectedNodeId.equals(NodeIdentity.nodeIdOf(c.getPublicKey().getEncoded()))) {
            throw new CertificateException("peer is not the node this address was paired with");
        }
    }

    /** Only the NIST P-256 curve is accepted (the encoded key must carry exactly its algorithm identifier). */
    public static void requireP256(PublicKey key) {
        byte[] enc = key.getEncoded();
        if (enc == null || enc.length != 91 || !Arrays.equals(Arrays.copyOf(enc, P256_SPKI_PREFIX.length), P256_SPKI_PREFIX)) {
            throw new IllegalArgumentException("not a P-256 key");
        }
    }

    /** A self-signed X.509 v3 certificate for the identity key, signed with the identity key (hardware-backed on Android). */
    public static X509Certificate certificate(NodeIdentity id) {
        String cn = "androx-" + id.nodeId().substring(0, 16);
        byte[] serial = new byte[16];
        new SecureRandom().nextBytes(serial);
        serial[0] = (byte) ((serial[0] & 0x3f) | 0x01); // positive, minimal encoding
        byte[] sigAlg = seq(tlv(0x06, OID_ECDSA_SHA256));
        byte[] name = seq(set(seq(tlv(0x06, OID_COMMON_NAME), tlv(0x0c, cn.getBytes(StandardCharsets.UTF_8)))));
        byte[] tbs = seq(
                tlv(0xa0, tlv(0x02, new byte[] {2})),
                tlv(0x02, serial),
                sigAlg,
                name,
                seq(NOT_BEFORE, NOT_AFTER),
                name,
                id.publicKey());
        byte[] sig = id.sign(tbs);
        byte[] bits = new byte[sig.length + 1]; // leading 0 = no unused bits
        System.arraycopy(sig, 0, bits, 1, sig.length);
        byte[] der = seq(tbs, sigAlg, tlv(0x03, bits));
        try {
            return (X509Certificate) CertificateFactory.getInstance("X.509").generateCertificate(new ByteArrayInputStream(der));
        } catch (CertificateException e) {
            throw new IllegalStateException("cannot build certificate", e);
        }
    }

    // ---- minimal DER writer, just what the certificate needs ----

    private static byte[] seq(byte[]... parts) {
        return tlv(0x30, concat(parts));
    }

    private static byte[] set(byte[]... parts) {
        return tlv(0x31, concat(parts));
    }

    private static byte[] tlv(int tag, byte[] body) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.write(tag);
        int n = body.length;
        if (n > 0xffff) throw new IllegalArgumentException("DER element too long");
        if (n < 128) {
            out.write(n);
        } else if (n < 256) {
            out.write(0x81);
            out.write(n);
        } else {
            out.write(0x82);
            out.write(n >> 8);
            out.write(n & 0xff);
        }
        out.writeBytes(body);
        return out.toByteArray();
    }

    private static byte[] concat(byte[]... parts) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        for (byte[] p : parts) out.writeBytes(p);
        return out.toByteArray();
    }

    private static byte[] hex(String h) {
        byte[] b = new byte[h.length() / 2];
        for (int i = 0; i < b.length; i++) b[i] = (byte) Integer.parseInt(h.substring(2 * i, 2 * i + 2), 16);
        return b;
    }

    // ---- JSSE plumbing ----

    private static final class Keys implements X509KeyManager {
        private final PrivateKey key;
        private final X509Certificate[] chain;

        Keys(PrivateKey key, X509Certificate cert) {
            this.key = key;
            this.chain = new X509Certificate[] {cert};
        }

        @Override
        public String[] getClientAliases(String keyType, Principal[] issuers) {
            return null;
        }

        @Override
        public String chooseClientAlias(String[] keyType, Principal[] issuers, Socket socket) {
            return null;
        }

        @Override
        public String[] getServerAliases(String keyType, Principal[] issuers) {
            return new String[] {ALIAS};
        }

        @Override
        public String chooseServerAlias(String keyType, Principal[] issuers, Socket socket) {
            return ALIAS;
        }

        @Override
        public X509Certificate[] getCertificateChain(String alias) {
            return ALIAS.equals(alias) ? chain.clone() : null;
        }

        @Override
        public PrivateKey getPrivateKey(String alias) {
            return ALIAS.equals(alias) ? key : null;
        }
    }

    private static final class Pin implements X509TrustManager {
        private final String expected;

        Pin(String expected) {
            this.expected = expected;
        }

        @Override
        public void checkServerTrusted(X509Certificate[] chain, String authType) throws CertificateException {
            if (chain == null || chain.length != 1) throw new CertificateException("expected exactly one certificate");
            checkPeer(chain[0], expected);
        }

        @Override
        public void checkClientTrusted(X509Certificate[] chain, String authType) throws CertificateException {
            throw new CertificateException("client certificates are not used");
        }

        @Override
        public X509Certificate[] getAcceptedIssuers() {
            return new X509Certificate[0];
        }
    }
}
