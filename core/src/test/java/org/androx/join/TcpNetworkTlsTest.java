// SPDX-License-Identifier: AGPL-3.0-only
// Copyright (C) 2026 dugcanlift
package org.androx.join;

import java.io.IOException;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import org.androx.identity.NodeIdentity;
import org.androx.identity.NodeTls;
import org.androx.testing.Check;

public class TcpNetworkTlsTest {
    private static byte[] bytes(String s) {
        return s.getBytes(StandardCharsets.UTF_8);
    }

    private static int portOf(String address) {
        return Integer.parseInt(address.substring(address.lastIndexOf(':') + 1));
    }

    private static void fails(Runnable r, String what) {
        try {
            r.run();
        } catch (RuntimeException expected) {
            return;
        }
        throw new AssertionError(what);
    }

    public void requestsTravelOverTlsAndThePinnedPeerIsAccepted() {
        NodeIdentity server = NodeIdentity.generate();
        TcpNetwork s = new TcpNetwork(4, 2000, new NodeTls(server, a -> null));
        TcpNetwork c = new TcpNetwork(4, 2000, new NodeTls(NodeIdentity.generate(), a -> server.nodeId()));
        try {
            String addr = s.register("127.0.0.1:0", req -> bytes("pong:" + new String(req, StandardCharsets.UTF_8)));
            Check.equal("pong:ping", new String(c.connect(addr).request(bytes("ping")), StandardCharsets.UTF_8));
        } finally {
            c.close();
            s.close();
        }
    }

    public void aPeerWithAnotherKeyIsRefusedBeforeAnythingIsSent() {
        NodeIdentity server = NodeIdentity.generate();
        int[] delivered = {0};
        TcpNetwork s = new TcpNetwork(4, 2000, new NodeTls(server, a -> null));
        TcpNetwork c = new TcpNetwork(4, 2000, new NodeTls(NodeIdentity.generate(), a -> NodeIdentity.generate().nodeId()));
        try {
            String addr = s.register("127.0.0.1:0", req -> {
                delivered[0]++;
                return req;
            });
            fails(() -> c.connect(addr).request(bytes("secret")), "a node with an unexpected key was accepted");
            Check.equal(0, delivered[0]);
        } finally {
            c.close();
            s.close();
        }
    }

    public void plainAndTlsEndsDoNotTalkToEachOther() {
        NodeIdentity server = NodeIdentity.generate();
        TcpNetwork tlsServer = new TcpNetwork(4, 1000, new NodeTls(server, a -> null));
        TcpNetwork plainServer = new TcpNetwork(4, 1000);
        TcpNetwork plainClient = new TcpNetwork(4, 1000);
        TcpNetwork tlsClient = new TcpNetwork(4, 1000, new NodeTls(NodeIdentity.generate(), a -> null));
        try {
            String t = tlsServer.register("127.0.0.1:0", req -> req);
            String p = plainServer.register("127.0.0.1:0", req -> req);
            fails(() -> plainClient.connect(t).request(bytes("hi")), "plain client got an answer from a TLS server");
            fails(() -> tlsClient.connect(p).request(bytes("hi")), "TLS client got an answer from a plain server");
        } finally {
            plainClient.close();
            tlsClient.close();
            tlsServer.close();
            plainServer.close();
        }
    }

    public void aClientThatStallsTheHandshakeDoesNotKeepItsSlot() throws IOException, InterruptedException {
        NodeIdentity server = NodeIdentity.generate();
        TcpNetwork s = new TcpNetwork(1, 300, new NodeTls(server, a -> null));
        TcpNetwork c = new TcpNetwork(1, 2000, new NodeTls(NodeIdentity.generate(), a -> server.nodeId()));
        try {
            String addr = s.register("127.0.0.1:0", req -> req);
            try (Socket staller = new Socket("127.0.0.1", portOf(addr))) {
                Check.isTrue(staller.isConnected(), "staller did not connect");
                Thread.sleep(1500); // longer than the server's 3 x 300 ms deadline; nothing was ever sent
                Check.equal("ok", new String(c.connect(addr).request(bytes("ok")), StandardCharsets.UTF_8));
            }
        } finally {
            c.close();
            s.close();
        }
    }

    public void failedHandshakesReleaseTheirSlots() throws IOException {
        NodeIdentity server = NodeIdentity.generate();
        TcpNetwork s = new TcpNetwork(1, 500, new NodeTls(server, a -> null));
        TcpNetwork c = new TcpNetwork(1, 2000, new NodeTls(NodeIdentity.generate(), a -> server.nodeId()));
        try {
            String addr = s.register("127.0.0.1:0", req -> req);
            for (int i = 0; i < 5; i++) {
                try (Socket junk = new Socket("127.0.0.1", portOf(addr))) {
                    junk.getOutputStream().write(new byte[] {1, 2, 3, 4, 5, 6, 7, 8, 9});
                    junk.getOutputStream().flush();
                    junk.setSoTimeout(1000);
                    try {
                        junk.getInputStream().read();
                    } catch (IOException ignored) {
                        // the server drops it
                    }
                }
            }
            Check.equal("ok", new String(c.connect(addr).request(bytes("ok")), StandardCharsets.UTF_8));
        } finally {
            c.close();
            s.close();
        }
    }
}
