// SPDX-License-Identifier: AGPL-3.0-only
// Copyright (C) 2026 dugcanlift
package org.androx.join;

import java.time.Instant;
import org.androx.identity.NodeIdentity;
import org.androx.node.SimulatedBackend;
import org.androx.testing.Check;
import org.androx.testing.MutableClock;

public class ClusterNodeConfirmTest {
    private static final long GB = 1024L * 1024 * 1024;
    private final MutableClock clock = new MutableClock(Instant.parse("2026-01-01T00:00:00Z"));
    private final InMemoryNetwork net = new InMemoryNetwork();

    private ClusterNode node(String address, int cpu) {
        return new ClusterNode(address, NodeIdentity.generate(), new SimulatedBackend(cpu, 4 * GB, 80), clock, net);
    }

    public void joinPendingDoesNotTrustTheResponder() {
        ClusterNode a = node("a.local", 33);
        ClusterNode b = node("b.local", 44);
        PendingPeer p = b.joinPending("a.local", a.issuePairingCode());
        Check.equal(a.nodeId(), p.peer().nodeId());
        Check.equal(0, b.peers().size());
        Check.equal(1, a.peers().size());
    }

    public void confirmTrustsAndStatusWorks() {
        ClusterNode a = node("a.local", 33);
        ClusterNode b = node("b.local", 44);
        b.confirm(b.joinPending("a.local", a.issuePairingCode()));
        Check.equal(1, b.peers().size());
        Check.equal(33, b.statusOf(a.nodeId()).cpuPercent());
    }

    public void declineLeavesNoTrustOnJoinerAndIsAudited() {
        ClusterNode a = node("a.local", 33);
        ClusterNode b = node("b.local", 44);
        b.decline(b.joinPending("a.local", a.issuePairingCode()));
        Check.equal(0, b.peers().size());
        Check.throwsIllegalArgument(() -> b.statusOf(a.nodeId()));
        boolean audited = b.audit().events().stream().anyMatch(e -> e.kind().equals("peer.declined"));
        Check.isTrue(audited, "decline not audited");
    }

    public void fingerprintsShownOnBothScreensMatch() {
        ClusterNode a = node("a.local", 33);
        ClusterNode b = node("b.local", 44);
        PendingPeer p = b.joinPending("a.local", a.issuePairingCode());
        Check.equal(a.fingerprint(), p.fingerprint());
    }

    public void aFakeResponderShowsADifferentFingerprint() {
        ClusterNode real = node("real.local", 33);
        ClusterNode b = node("b.local", 44);
        String shownOnRealScreen = real.fingerprint();
        // the joiner reached some other node that happened to accept: its fingerprint differs
        ClusterNode other = node("other.local", 1);
        PendingPeer p = b.joinPending("other.local", other.issuePairingCode());
        Check.isTrue(!p.fingerprint().equals(shownOnRealScreen), "fingerprints should differ");
    }
}
