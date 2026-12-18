// SPDX-License-Identifier: AGPL-3.0-only
// Copyright (C) 2026 dugcanlift
package org.androx.identity;

import java.io.IOException;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.security.KeyPairGenerator;
import java.security.cert.CertificateException;
import java.security.cert.X509Certificate;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.atomic.AtomicReference;
import javax.net.ssl.SSLSocket;
import org.androx.testing.Check;

public class NodeTlsTest {
    private static final Instant NOW = Instant.parse("2026-12-18T00:00:00Z");

    public void certificateCarriesTheIdentityKeyAndIsSelfSigned() throws Exception {
        NodeIdentity id = NodeIdentity.generate();
        X509Certificate c = NodeTls.certificate(id, NOW);
        Check.equal(id.nodeId(), NodeIdentity.nodeIdOf(c.getPublicKey().getEncoded()));
        c.verify(c.getPublicKey());
        c.checkValidity(java.util.Date.from(NOW));
        c.checkValidity(java.util.Date.from(NOW.plus(Duration.ofDays(3650))));
    }

    public void pinnedCheckAcceptsTheRightNodeAndRefusesAnother() throws Exception {
        NodeIdentity a = NodeIdentity.generate();
        NodeIdentity b = NodeIdentity.generate();
        X509Certificate ca = NodeTls.certificate(a, NOW);
        NodeTls.checkPeer(ca, a.nodeId(), NOW);
        NodeTls.checkPeer(ca, null, NOW); // first pairing: nothing pinned yet
        try {
            NodeTls.checkPeer(ca, b.nodeId(), NOW);
            throw new AssertionError("a different node was accepted");
        } catch (CertificateException expected) {
            // refused
        }
    }

    public void forgedExpiredAndWrongCurveCertificatesAreRefused() throws Exception {
        NodeIdentity a = NodeIdentity.generate();
        X509Certificate good = NodeTls.certificate(a, NOW);
        byte[] der = good.getEncoded();
        der[der.length - 1] ^= 0x01; // damage the signature
        X509Certificate forged = (X509Certificate) java.security.cert.CertificateFactory.getInstance("X.509")
                .generateCertificate(new java.io.ByteArrayInputStream(der));
        refused(forged, a.nodeId(), NOW);
        refused(good, a.nodeId(), NOW.plus(Duration.ofDays(365L * 101)));
        refused(good, a.nodeId(), NOW.minus(Duration.ofDays(30)));
        KeyPairGenerator g = KeyPairGenerator.getInstance("EC");
        g.initialize(new java.security.spec.ECGenParameterSpec("secp384r1"));
        Check.throwsIllegalArgument(() -> NodeTls.requireP256(g.generateKeyPair().getPublic()));
    }

    private static void refused(X509Certificate c, String pin, Instant at) {
        try {
            NodeTls.checkPeer(c, pin, at);
            throw new AssertionError("certificate was accepted");
        } catch (CertificateException expected) {
            // refused
        }
    }

    public void handshakeWorksWhenPinnedAndFailsWhenThePinIsWrong() throws Exception {
        NodeIdentity server = NodeIdentity.generate();
        NodeIdentity other = NodeIdentity.generate();
        Clock clock = Clock.fixed(NOW, java.time.ZoneOffset.UTC);
        NodeTls serverTls = new NodeTls(server, clock, addr -> null);
        try (ServerSocket ss = new ServerSocket(0, 5, InetAddress.getLoopbackAddress())) {
            ss.setSoTimeout(10_000);
            AtomicReference<String> got = new AtomicReference<>();
            Thread t = new Thread(() -> {
                for (int i = 0; i < 2; i++) {
                    try (Socket raw = ss.accept(); SSLSocket s = serverTls.server(raw)) {
                        s.setSoTimeout(5000);
                        s.startHandshake();
                        got.set("hello " + s.getInputStream().read());
                        s.getOutputStream().write(7);
                        s.getOutputStream().flush();
                    } catch (IOException e) {
                        // the second connection is meant to fail
                    }
                }
            });
            t.setDaemon(true);
            t.start();
            String addr = "127.0.0.1:" + ss.getLocalPort();
            NodeTls good = new NodeTls(NodeIdentity.generate(), clock, a -> server.nodeId());
            try (Socket raw = new Socket(InetAddress.getLoopbackAddress(), ss.getLocalPort());
                    SSLSocket s = good.client(raw, addr)) {
                s.setSoTimeout(5000);
                s.startHandshake();
                s.getOutputStream().write(5);
                s.getOutputStream().flush();
                Check.equal(7, s.getInputStream().read());
                Check.equal("TLSv1.3", s.getSession().getProtocol());
            }
            NodeTls wrong = new NodeTls(NodeIdentity.generate(), clock, a -> other.nodeId());
            try (Socket raw = new Socket(InetAddress.getLoopbackAddress(), ss.getLocalPort());
                    SSLSocket s = wrong.client(raw, addr)) {
                s.setSoTimeout(5000);
                s.startHandshake();
                throw new AssertionError("handshake succeeded with the wrong pin");
            } catch (IOException expected) {
                // refused before any data was sent
            }
            t.join(5000);
            Check.equal("hello 5", got.get());
        }
    }
}
