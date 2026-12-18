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
import java.time.Instant;
import java.util.concurrent.atomic.AtomicReference;
import javax.net.ssl.SSLSocket;
import org.androx.testing.Check;

public class NodeTlsTest {
    public void certificateCarriesTheIdentityKeyAndIsSelfSigned() throws Exception {
        NodeIdentity id = NodeIdentity.generate();
        X509Certificate c = NodeTls.certificate(id);
        Check.equal(id.nodeId(), NodeIdentity.nodeIdOf(c.getPublicKey().getEncoded()));
        c.verify(c.getPublicKey());
    }

    public void pinnedCheckAcceptsTheRightNodeAndRefusesAnother() throws Exception {
        NodeIdentity a = NodeIdentity.generate();
        NodeIdentity b = NodeIdentity.generate();
        X509Certificate ca = NodeTls.certificate(a);
        NodeTls.checkPeer(ca, a.nodeId());
        NodeTls.checkPeer(ca, null); // first pairing: nothing pinned yet
        try {
            NodeTls.checkPeer(ca, b.nodeId());
            throw new AssertionError("a different node was accepted");
        } catch (CertificateException expected) {
            // refused
        }
    }

    public void forgedAndWrongCurveCertificatesAreRefused() throws Exception {
        NodeIdentity a = NodeIdentity.generate();
        X509Certificate good = NodeTls.certificate(a);
        byte[] der = good.getEncoded();
        der[der.length - 1] ^= 0x01; // damage the signature
        X509Certificate forged = (X509Certificate) java.security.cert.CertificateFactory.getInstance("X.509")
                .generateCertificate(new java.io.ByteArrayInputStream(der));
        refused(forged, a.nodeId());
        KeyPairGenerator g = KeyPairGenerator.getInstance("EC");
        g.initialize(new java.security.spec.ECGenParameterSpec("secp384r1"));
        Check.throwsIllegalArgument(() -> NodeTls.requireP256(g.generateKeyPair().getPublic()));
    }

    private static void refused(X509Certificate c, String pin) {
        try {
            NodeTls.checkPeer(c, pin);
            throw new AssertionError("certificate was accepted");
        } catch (CertificateException expected) {
            // refused
        }
    }

    public void handshakeWorksWhenPinnedAndFailsWhenThePinIsWrong() throws Exception {
        NodeIdentity server = NodeIdentity.generate();
        NodeIdentity other = NodeIdentity.generate();
        NodeTls serverTls = new NodeTls(server, addr -> null);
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
            NodeTls good = new NodeTls(NodeIdentity.generate(), a -> server.nodeId());
            try (Socket raw = new Socket(InetAddress.getLoopbackAddress(), ss.getLocalPort());
                    SSLSocket s = good.client(raw, addr)) {
                s.setSoTimeout(5000);
                s.startHandshake();
                s.getOutputStream().write(5);
                s.getOutputStream().flush();
                Check.equal(7, s.getInputStream().read());
                Check.equal("TLSv1.3", s.getSession().getProtocol());
            }
            NodeTls wrong = new NodeTls(NodeIdentity.generate(), a -> other.nodeId());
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

    public void aWrongClockOnEitherPhoneNeverBreaksAPinnedPeer() throws Exception {
        // Trust is the pinned key, not dates, so a phone with a reset or drifting clock still connects. The
        // certificate is therefore valid for any plausible date on any phone.
        X509Certificate c = NodeTls.certificate(NodeIdentity.generate());
        for (String when : new String[] {"2001-01-01T00:00:00Z", "2026-12-18T00:00:00Z", "2100-06-01T00:00:00Z", "5000-01-01T00:00:00Z"}) {
            c.checkValidity(java.util.Date.from(Instant.parse(when)));
        }
    }
}
