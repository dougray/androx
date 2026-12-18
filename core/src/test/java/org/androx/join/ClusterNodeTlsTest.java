// SPDX-License-Identifier: AGPL-3.0-only
// Copyright (C) 2026 dugcanlift
package org.androx.join;

import java.time.Instant;
import java.util.concurrent.atomic.AtomicReference;
import org.androx.identity.NodeIdentity;
import org.androx.identity.NodeTls;
import org.androx.node.SimulatedBackend;
import org.androx.testing.Check;
import org.androx.testing.MutableClock;

public class ClusterNodeTlsTest {
    private static final long GB = 1024L * 1024 * 1024;
    private final MutableClock clock = new MutableClock(Instant.parse("2026-12-18T00:00:00Z"));

    /** A node on its own TLS network whose pins come from its own trusted peers. */
    private ClusterNode node(NodeIdentity id, TcpNetwork[] netOut, int cpu) {
        return node("127.0.0.1:0", id, netOut, cpu);
    }

    private ClusterNode node(String address, NodeIdentity id, TcpNetwork[] netOut, int cpu) {
        AtomicReference<ClusterNode> self = new AtomicReference<>();
        TcpNetwork net = new TcpNetwork(8, 2000, new NodeTls(id, clock,
                addr -> self.get() == null ? null : self.get().pinnedNodeId(addr)));
        netOut[0] = net;
        ClusterNode n = new ClusterNode(address, id, new SimulatedBackend(cpu, 4 * GB, 80), clock, net);
        self.set(n);
        return n;
    }

    public void twoNodesPairAndTalkOverTlsWithPinnedPeers() {
        TcpNetwork[] na = new TcpNetwork[1];
        TcpNetwork[] nb = new TcpNetwork[1];
        try {
            ClusterNode a = node(NodeIdentity.generate(), na, 33);
            ClusterNode b = node(NodeIdentity.generate(), nb, 44);
            PendingPeer p = b.joinPending(a.address(), a.issuePairingCode());
            Check.equal(a.fingerprint(), p.fingerprint());
            b.confirm(p);
            Check.equal(a.nodeId(), b.pinnedNodeId(a.address()));
            Check.equal(33, b.statusOf(a.nodeId()).cpuPercent());
            Check.equal(44, a.statusOf(b.nodeId()).cpuPercent());
        } finally {
            na[0].close();
            nb[0].close();
        }
    }

    public void anImpostorOnAPairedAddressIsRefusedAndNothingIsSent() {
        TcpNetwork[] na = new TcpNetwork[1];
        TcpNetwork[] nb = new TcpNetwork[1];
        TcpNetwork[] ni = new TcpNetwork[1];
        try {
            ClusterNode a = node(NodeIdentity.generate(), na, 33);
            ClusterNode b = node(NodeIdentity.generate(), nb, 44);
            b.confirm(b.joinPending(a.address(), a.issuePairingCode()));
            String addr = a.address();
            na[0].close(); // the real node goes away ...
            ClusterNode impostor = node(addr, NodeIdentity.generate(), ni, 99); // ... and another identity takes its address
            Check.equal(addr, impostor.address());
            try {
                b.statusOf(a.nodeId());
                throw new AssertionError("a node with a different key answered for a paired address");
            } catch (IllegalStateException expected) {
                // refused at the TLS handshake
            }
            Check.equal(0, impostor.audit().events().size());
        } finally {
            nb[0].close();
            ni[0].close();
        }
    }
}
