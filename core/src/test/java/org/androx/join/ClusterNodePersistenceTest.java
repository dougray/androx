// SPDX-License-Identifier: AGPL-3.0-only
// Copyright (C) 2026 dugcanlift
package org.androx.join;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import org.androx.identity.NodeIdentity;
import org.androx.node.SimulatedBackend;
import org.androx.testing.Check;
import org.androx.testing.MutableClock;

public class ClusterNodePersistenceTest {
    private static final long GB = 1024L * 1024 * 1024;
    private final MutableClock clock = new MutableClock(Instant.parse("2026-01-01T00:00:00Z"));

    private ClusterNode node(InMemoryNetwork net, String addr, NodeIdentity id, Path trust) {
        return new ClusterNode(addr, id, new SimulatedBackend(30, 4 * GB, 80), clock, net, trust);
    }

    private static Path trustFile() throws IOException {
        return Files.createTempDirectory("androx-node").resolve("trust.txt");
    }

    public void pairingsSurviveARestartAndStatusStillWorks() throws IOException {
        Path ta = trustFile();
        NodeIdentity ida = NodeIdentity.generate();
        InMemoryNetwork net1 = new InMemoryNetwork();
        ClusterNode a = node(net1, "a.local", ida, ta);
        ClusterNode b = node(net1, "b.local", NodeIdentity.generate(), null);
        b.confirm(b.joinPending("a.local", a.issuePairingCode()));
        Check.equal(30, b.statusOf(a.nodeId()).cpuPercent());
        Check.equal(30, b.statusOf(a.nodeId()).cpuPercent());

        InMemoryNetwork net2 = new InMemoryNetwork();
        ClusterNode a2 = node(net2, "a.local", ida, ta);
        Check.equal(1, a2.peers().size());
        Check.isTrue(a2.peers().get(0).nodeId().equals(b.nodeId()), "wrong peer after restart");
    }

    public void aRevokedNodeStaysRevokedAfterARestart() throws IOException {
        Path ta = trustFile();
        NodeIdentity ida = NodeIdentity.generate();
        InMemoryNetwork net1 = new InMemoryNetwork();
        ClusterNode a = node(net1, "a.local", ida, ta);
        ClusterNode b = node(net1, "b.local", NodeIdentity.generate(), null);
        b.joinPending("a.local", a.issuePairingCode());
        a.revoke(b.nodeId());

        InMemoryNetwork net2 = new InMemoryNetwork();
        ClusterNode a2 = node(net2, "a.local", ida, ta);
        Check.equal(0, a2.peers().size());
        Check.isTrue(a2.isRevoked(b.nodeId()), "revocation forgotten after restart");
    }

    public void aMessageCapturedBeforeARestartCannotBeReplayedAfterIt() throws IOException {
        Path ta = trustFile();
        NodeIdentity ida = NodeIdentity.generate();
        NodeIdentity idb = NodeIdentity.generate();
        InMemoryNetwork net1 = new InMemoryNetwork();
        ClusterNode a = node(net1, "a.local", ida, ta);
        ClusterNode b = node(net1, "b.local", idb, null);
        b.confirm(b.joinPending("a.local", a.issuePairingCode()));

        byte[] captured = SignedMessage.sign(idb, SignedMessage.REQUEST, a.nodeId(), 1_000_000L,
                "status".getBytes(StandardCharsets.UTF_8)).encode();
        Check.isTrue(startsOk(a.handle(captured)), "first delivery should be answered");

        ClusterNode a2 = node(new InMemoryNetwork(), "a.local", ida, ta);
        Check.isTrue(!startsOk(a2.handle(captured)), "replay accepted after restart");
    }

    public void aRestartedSenderIsStillAcceptedBecauseCountersFollowTheClock() throws IOException {
        Path ta = trustFile();
        Path tb = trustFile();
        NodeIdentity ida = NodeIdentity.generate();
        NodeIdentity idb = NodeIdentity.generate();
        InMemoryNetwork net1 = new InMemoryNetwork();
        ClusterNode a = node(net1, "a.local", ida, ta);
        ClusterNode b = node(net1, "b.local", idb, tb);
        b.confirm(b.joinPending("a.local", a.issuePairingCode()));
        b.statusOf(a.nodeId());
        b.statusOf(a.nodeId());

        clock.advance(java.time.Duration.ofSeconds(5));
        InMemoryNetwork net2 = new InMemoryNetwork();
        ClusterNode a2 = node(net2, "a.local", ida, ta);
        ClusterNode b2 = node(net2, "b.local", idb, tb);
        Check.equal(30, b2.statusOf(a2.nodeId()).cpuPercent());
    }

    private static boolean startsOk(byte[] reply) {
        return !java.util.Arrays.equals(reply, JoinResponder.DENIED);
    }

    public void aCorruptTrustFileStopsTheNodeFromStarting() throws IOException {
        Path ta = trustFile();
        Files.writeString(ta, "garbage");
        Check.throwsIllegalState(() -> node(new InMemoryNetwork(), "a.local", NodeIdentity.generate(), ta));
    }
}
