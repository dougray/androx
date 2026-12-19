// SPDX-License-Identifier: AGPL-3.0-only
// Copyright (C) 2026 dugcanlift
package org.androx.join;

import java.io.DataOutputStream;
import java.io.IOException;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import org.androx.testing.Check;

public class TcpNetworkTest {
    private static int portOf(String address) {
        return Integer.parseInt(address.substring(address.lastIndexOf(':') + 1));
    }

    private static byte[] bytes(String s) {
        return s.getBytes(StandardCharsets.UTF_8);
    }

    /** True once the server has closed the socket (read returns -1) within the wait. */
    private static boolean closedByServer(Socket s, int waitMillis) throws IOException {
        s.setSoTimeout(waitMillis);
        try {
            return s.getInputStream().read() == -1;
        } catch (SocketTimeoutException e) {
            return false;
        } catch (IOException e) {
            return true; // reset counts as closed
        }
    }

    public void echoEndpointAnswersOverTcp() {
        TcpNetwork net = new TcpNetwork(4, 1000);
        try {
            String addr = net.register("127.0.0.1:0", req -> req);
            Check.isTrue(portOf(addr) > 0, "no real port returned: " + addr);
            Check.equal("hi", new String(net.connect(addr).request(bytes("hi")), StandardCharsets.UTF_8));
        } finally {
            net.close();
        }
    }

    public void silentClientIsDroppedByTimeoutAndServerKeepsWorking() throws Exception {
        TcpNetwork net = new TcpNetwork(4, 200);
        try {
            String addr = net.register("127.0.0.1:0", req -> req);
            try (Socket s = new Socket("127.0.0.1", portOf(addr))) {
                Check.isTrue(closedByServer(s, 2000), "silent client was not dropped");
            }
            Check.equal("ok", new String(net.connect(addr).request(bytes("ok")), StandardCharsets.UTF_8));
        } finally {
            net.close();
        }
    }

    public void hugeLengthClientGetsClosedAndServerStaysUp() throws Exception {
        TcpNetwork net = new TcpNetwork(4, 1000);
        try {
            String addr = net.register("127.0.0.1:0", req -> req);
            try (Socket s = new Socket("127.0.0.1", portOf(addr))) {
                new DataOutputStream(s.getOutputStream()).writeInt(Integer.MAX_VALUE);
                Check.isTrue(closedByServer(s, 2000), "huge length not rejected");
            }
            Check.equal("ok", new String(net.connect(addr).request(bytes("ok")), StandardCharsets.UTF_8));
        } finally {
            net.close();
        }
    }

    public void halfFrameClientDoesNotBlockOthers() throws Exception {
        TcpNetwork net = new TcpNetwork(4, 5000);
        try {
            String addr = net.register("127.0.0.1:0", req -> req);
            try (Socket slow = new Socket("127.0.0.1", portOf(addr))) {
                DataOutputStream d = new DataOutputStream(slow.getOutputStream());
                d.writeInt(100);
                d.write(new byte[10]);
                d.flush();
                long start = System.nanoTime();
                Check.equal("fast", new String(net.connect(addr).request(bytes("fast")), StandardCharsets.UTF_8));
                Check.isTrue((System.nanoTime() - start) / 1_000_000 < 1500, "other client was blocked");
            }
        } finally {
            net.close();
        }
    }

    public void connectionsOverCapAreRefused() throws Exception {
        TcpNetwork net = new TcpNetwork(2, 5000);
        try {
            String addr = net.register("127.0.0.1:0", req -> req);
            try (Socket a = new Socket("127.0.0.1", portOf(addr));
                 Socket b = new Socket("127.0.0.1", portOf(addr))) {
                Check.isTrue(a.isConnected() && b.isConnected(), "setup sockets not connected");
                Thread.sleep(300);
                try (Socket c = new Socket("127.0.0.1", portOf(addr))) {
                    Check.isTrue(closedByServer(c, 1500), "third connection was not refused");
                }
            }
        } finally {
            net.close();
        }
    }

    public void dribblingClientIsCutOffByOverallDeadline() throws Exception {
        TcpNetwork net = new TcpNetwork(4, 200);
        try {
            String addr = net.register("127.0.0.1:0", req -> req);
            try (Socket s = new Socket("127.0.0.1", portOf(addr))) {
                DataOutputStream d = new DataOutputStream(s.getOutputStream());
                d.writeInt(100);
                long start = System.nanoTime();
                boolean cut = false;
                for (int i = 0; i < 40 && !cut; i++) {
                    try {
                        d.write(1);
                        d.flush();
                        Thread.sleep(100);
                    } catch (IOException e) {
                        cut = true;
                    }
                }
                Check.isTrue(cut || closedByServer(s, 500), "dribbler was never cut off");
                Check.isTrue((System.nanoTime() - start) / 1_000_000 < 3500, "cut off too late");
            }
        } finally {
            net.close();
        }
    }

    public void closeStopsListening() throws Exception {
        TcpNetwork net = new TcpNetwork(4, 1000);
        String addr = net.register("127.0.0.1:0", req -> req);
        net.close();
        try {
            new Socket("127.0.0.1", portOf(addr)).close();
            throw new AssertionError("still listening after close");
        } catch (IOException expected) {
            // refused, as intended
        }
    }

    public void unreachablePeerFailsClearly() {
        TcpNetwork net = new TcpNetwork(4, 500);
        try {
            Check.throwsIllegalState(() -> net.connect("127.0.0.1:1").request(bytes("x")));
        } finally {
            net.close();
        }
    }

    public void unreachableErrorDoesNotLeakInternalExceptionDetail() {
        TcpNetwork net = new TcpNetwork(4, 500);
        try {
            net.connect("127.0.0.1:1").request(bytes("x"));
            throw new AssertionError("connected to a closed port");
        } catch (IllegalStateException e) {
            Check.isTrue(!e.getMessage().contains("Exception"), "message leaks internals: " + e.getMessage());
            Check.isTrue(e.getMessage().contains("127.0.0.1:1"), "message should name the address: " + e.getMessage());
        } finally {
            net.close();
        }
    }

    public void badAddressRejected() {
        TcpNetwork net = new TcpNetwork(4, 500);
        Check.throwsIllegalArgument(() -> net.connect("no-port"));
        Check.throwsIllegalArgument(() -> net.connect("host:notaport"));
        net.close();
    }

    public void closingTheNetworkCutsInFlightConnectionsAtOnce() throws Exception {
        TcpNetwork net = new TcpNetwork(4, 20_000);
        String addr = net.register("127.0.0.1:0", req -> req);
        try (Socket c = new Socket("127.0.0.1", portOf(addr))) {
            c.getOutputStream().write(new byte[] {0, 0}); // half a frame header, then silence
            c.getOutputStream().flush();
            Thread.sleep(200);
            net.close();
            Check.isTrue(closedByServer(c, 2000), "an in-flight connection survived close()");
        } finally {
            net.close();
        }
    }

    public void aSourceThatConnectsTooOftenIsCutOffBeforeAnythingIsRead() throws Exception {
        TcpNetwork net = new TcpNetwork(8, 1000, null, 3, 60_000);
        try {
            String addr = net.register("127.0.0.1:0", req -> req);
            int answered = 0;
            for (int i = 0; i < 6; i++) {
                try {
                    net.connect(addr).request(bytes("x"));
                    answered++;
                } catch (IllegalStateException refused) {
                    // over the limit
                }
            }
            Check.equal(3, answered);
        } finally {
            net.close();
        }
    }

    public void typedAddressesCanBeCheckedBeforeUsingThem() {
        for (String ok : new String[] {"node.local:8443", "a:1", "a:65535"}) Check.isTrue(TcpNetwork.isHostPort(ok), ok);
        for (String bad : new String[] {null, "", "node.local", ":80", "a:", "a:0", "a:65536", "a:x", "has space:80", "a:80/x"}) {
            Check.isTrue(!TcpNetwork.isHostPort(bad), "accepted " + bad);
        }
    }
}
