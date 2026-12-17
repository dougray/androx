// SPDX-License-Identifier: AGPL-3.0-only
// Copyright (C) 2026 dugcanlift
package org.androx.join;

import java.time.Instant;
import org.androx.identity.NodeIdentity;
import org.androx.node.SimulatedBackend;
import org.androx.testing.Check;
import org.androx.testing.MutableClock;

public class ClusterNodeTcpTest {
    private static final long GB = 1024L * 1024 * 1024;

    public void twoNodesPairAndExchangeStatusOverRealSockets() {
        MutableClock clock = new MutableClock(Instant.parse("2026-01-01T00:00:00Z"));
        TcpNetwork netA = new TcpNetwork(8, 1000);
        TcpNetwork netB = new TcpNetwork(8, 1000);
        try {
            ClusterNode a = new ClusterNode("127.0.0.1:0", NodeIdentity.generate(), new SimulatedBackend(33, 4 * GB, 80), clock, netA);
            ClusterNode b = new ClusterNode("127.0.0.1:0", NodeIdentity.generate(), new SimulatedBackend(44, 4 * GB, 70), clock, netB);
            Check.isTrue(!a.address().endsWith(":0"), "no real port: " + a.address());
            PendingPeer p = b.joinPending(a.address(), a.issuePairingCode());
            Check.equal(a.fingerprint(), p.fingerprint());
            b.confirm(p);
            Check.equal(33, b.statusOf(a.nodeId()).cpuPercent());
            Check.equal(44, a.statusOf(b.nodeId()).cpuPercent());
        } finally {
            netA.close();
            netB.close();
        }
    }

    public void strangerOverTcpGetsDeniedNotAnAnswer() {
        MutableClock clock = new MutableClock(Instant.parse("2026-01-01T00:00:00Z"));
        TcpNetwork net = new TcpNetwork(8, 1000);
        try {
            ClusterNode a = new ClusterNode("127.0.0.1:0", NodeIdentity.generate(), new SimulatedBackend(33, 4 * GB, 80), clock, net);
            NodeIdentity stranger = NodeIdentity.generate();
            byte[] req = SignedMessage.sign(stranger, SignedMessage.REQUEST, a.nodeId(), 1,
                    "status".getBytes(java.nio.charset.StandardCharsets.UTF_8)).encode();
            byte[] reply = net.connect(a.address()).request(req);
            Check.equal("androx-join v1\ndenied\n", new String(reply, java.nio.charset.StandardCharsets.UTF_8));
        } finally {
            net.close();
        }
    }
}
