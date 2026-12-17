// SPDX-License-Identifier: AGPL-3.0-only
// Copyright (C) 2026 dugcanlift
package org.androx.join;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import org.androx.identity.NodeIdentity;
import org.androx.node.NodeStats;
import org.androx.node.SimulatedBackend;
import org.androx.testing.Check;
import org.androx.testing.MutableClock;

public class ClusterNodeTest {
    private static final long GB = 1024L * 1024 * 1024;
    private static final byte[] STATUS = "status".getBytes(StandardCharsets.UTF_8);

    private final MutableClock clock = new MutableClock(Instant.parse("2026-01-01T00:00:00Z"));
    private final InMemoryNetwork net = new InMemoryNetwork();

    private ClusterNode node(String address, NodeIdentity id, int cpu) {
        return new ClusterNode(address, id, new SimulatedBackend(cpu, 4 * GB, 80), clock, net);
    }

    private static boolean denied(byte[] reply) {
        return new String(reply, StandardCharsets.UTF_8).equals("androx-join v1\ndenied\n");
    }

    private ClusterNode paired(ClusterNode hub, ClusterNode spoke, String hubAddress) {
        spoke.confirm(spoke.joinPending(hubAddress, hub.issuePairingCode()));
        return spoke;
    }

    private static byte[] statusRequest(NodeIdentity from, String toNodeId, long counter, byte[] payload) {
        return SignedMessage.sign(from, SignedMessage.REQUEST, toNodeId, counter, payload).encode();
    }

    public void twoNodesFormClusterAndExchangeStatus() {
        ClusterNode a = node("a.local", NodeIdentity.generate(), 33);
        ClusterNode b = node("b.local", NodeIdentity.generate(), 44);
        paired(a, b, "a.local");
        Check.equal(b.nodeId(), a.peers().get(0).nodeId());
        Check.equal(a.nodeId(), b.peers().get(0).nodeId());
        NodeStats seenFromB = b.statusOf(a.nodeId());
        Check.equal(33, seenFromB.cpuPercent());
        Check.equal(4 * GB, seenFromB.memFreeBytes());
        Check.equal(44, a.statusOf(b.nodeId()).cpuPercent());
    }

    public void unpairedNodeStatusRequestDenied() {
        ClusterNode a = node("a.local", NodeIdentity.generate(), 33);
        NodeIdentity stranger = NodeIdentity.generate();
        byte[] reply = net.connect("a.local").request(statusRequest(stranger, a.nodeId(), 1, STATUS));
        Check.isTrue(denied(reply), "stranger got an answer");
        Check.equal("msg.denied", a.audit().events().get(0).kind());
    }

    public void revokedNodeStatusRequestDeniedAfterRevoke() {
        ClusterNode a = node("a.local", NodeIdentity.generate(), 33);
        ClusterNode b = paired(a, node("b.local", NodeIdentity.generate(), 44), "a.local");
        Check.equal(33, b.statusOf(a.nodeId()).cpuPercent());
        a.revoke(b.nodeId());
        Check.equal(0, a.peers().size());
        Check.throwsA(JoinDeniedException.class, () -> b.statusOf(a.nodeId()));
    }

    public void replayedSignedMessageWithOldCounterDenied() {
        ClusterNode a = node("a.local", NodeIdentity.generate(), 33);
        NodeIdentity idB = NodeIdentity.generate();
        paired(a, node("b.local", idB, 44), "a.local");
        Endpoint toA = net.connect("a.local");
        Check.isTrue(!denied(toA.request(statusRequest(idB, a.nodeId(), 5, STATUS))), "fresh counter refused");
        Check.isTrue(denied(toA.request(statusRequest(idB, a.nodeId(), 5, STATUS))), "replay accepted");
        Check.isTrue(denied(toA.request(statusRequest(idB, a.nodeId(), 3, STATUS))), "older counter accepted");
        Check.isTrue(!denied(toA.request(statusRequest(idB, a.nodeId(), 6, STATUS))), "next counter refused");
    }

    public void messageAddressedToDifferentNodeDenied() {
        ClusterNode a = node("a.local", NodeIdentity.generate(), 33);
        NodeIdentity idB = NodeIdentity.generate();
        paired(a, node("b.local", idB, 44), "a.local");
        byte[] toSomeoneElse = statusRequest(idB, NodeIdentity.generate().nodeId(), 1, STATUS);
        Check.isTrue(denied(net.connect("a.local").request(toSomeoneElse)), "wrong recipient accepted");
    }

    public void tamperedPayloadDenied() {
        ClusterNode a = node("a.local", NodeIdentity.generate(), 33);
        NodeIdentity idB = NodeIdentity.generate();
        paired(a, node("b.local", idB, 44), "a.local");
        SignedMessage good = SignedMessage.sign(idB, SignedMessage.REQUEST, a.nodeId(), 1, STATUS);
        SignedMessage bad = new SignedMessage(good.senderNodeId(), good.recipientNodeId(), good.counter(),
                "statuz".getBytes(StandardCharsets.UTF_8), good.signature());
        Check.isTrue(denied(net.connect("a.local").request(bad.encode())), "tampered payload accepted");
    }

    public void validSignedMessageWithUnknownRequestDenied() {
        ClusterNode a = node("a.local", NodeIdentity.generate(), 33);
        NodeIdentity idB = NodeIdentity.generate();
        paired(a, node("b.local", idB, 44), "a.local");
        byte[] reply = net.connect("a.local").request(
                statusRequest(idB, a.nodeId(), 1, "shutdown".getBytes(StandardCharsets.UTF_8)));
        Check.isTrue(denied(reply), "unknown request answered");
    }

    public void garbageBytesDeniedNotException() {
        node("a.local", NodeIdentity.generate(), 33);
        Endpoint toA = net.connect("a.local");
        Check.isTrue(denied(toA.request(new byte[] {1})), "garbage");
        Check.isTrue(denied(toA.request(null)), "null");
        Check.isTrue(denied(toA.request(new byte[5000])), "oversized");
    }

    public void unknownPeerAddressStatusRejected() {
        ClusterNode b = node("b.local", NodeIdentity.generate(), 44);
        Check.throwsIllegalArgument(() -> b.statusOf("nowhere"));
    }

    public void connectingToUnknownAddressRejected() {
        Check.throwsIllegalArgument(() -> net.connect("nobody.local"));
    }

    public void fiftyNodesEachPairWithHubAndHubSeesFiftyPeers() {
        ClusterNode hub = node("hub.local", NodeIdentity.generate(), 10);
        ClusterNode first = null;
        ClusterNode last = null;
        for (int i = 0; i < 50; i++) {
            last = paired(hub, node("n" + i + ".local", NodeIdentity.generate(), 20 + i), "hub.local");
            if (first == null) first = last;
        }
        Check.equal(50, hub.peers().size());
        Check.equal(10, last.statusOf(hub.nodeId()).cpuPercent());
        Check.equal(69, hub.statusOf(last.nodeId()).cpuPercent());
        Check.equal(20, hub.statusOf(first.nodeId()).cpuPercent());
    }

    public void mutualStatusRequestsDoNotDeadlock() throws Exception {
        ClusterNode a = node("a.local", NodeIdentity.generate(), 33);
        ClusterNode b = paired(a, node("b.local", NodeIdentity.generate(), 44), "a.local");
        java.util.concurrent.atomic.AtomicInteger errors = new java.util.concurrent.atomic.AtomicInteger();
        Thread t1 = new Thread(() -> loop(() -> a.statusOf(b.nodeId()), errors));
        Thread t2 = new Thread(() -> loop(() -> b.statusOf(a.nodeId()), errors));
        t1.setDaemon(true);
        t2.setDaemon(true);
        t1.start();
        t2.start();
        t1.join(30000);
        t2.join(30000);
        Check.isTrue(!t1.isAlive() && !t2.isAlive(), "nodes deadlocked asking each other for status");
        Check.equal(0, errors.get());
    }

    private static void loop(Runnable r, java.util.concurrent.atomic.AtomicInteger errors) {
        try {
            for (int i = 0; i < 300; i++) r.run();
        } catch (RuntimeException e) {
            errors.incrementAndGet();
        }
    }

    public void joinClaimingAnotherPeersAddressDenied() {
        ClusterNode hub = node("hub.local", NodeIdentity.generate(), 10);
        ClusterNode b = paired(hub, node("b.local", NodeIdentity.generate(), 44), "hub.local");
        String code = hub.issuePairingCode();
        Check.throwsA(JoinDeniedException.class, () -> Joiner.join(NodeIdentity.generate(), "b.local",
                net.connect("hub.local"), "hub.local", code, new java.security.SecureRandom()));
        Check.equal(1, hub.peers().size());
        Check.equal(44, hub.statusOf(b.nodeId()).cpuPercent());
    }

    public void strangersCannotWipePairingCodesWithJunkJoins() {
        ClusterNode hub = node("hub.local", NodeIdentity.generate(), 10);
        String code = hub.issuePairingCode();
        for (int i = 0; i < 50; i++) {
            try {
                Joiner.join(NodeIdentity.generate(), "x.local", net.connect("hub.local"), "hub.local",
                        "JUNKCODE12", new java.security.SecureRandom());
            } catch (JoinDeniedException expected) {
                // junk is meant to be denied
            }
        }
        node("good.local", NodeIdentity.generate(), 5).joinPending("hub.local", code);
        Check.equal(1, hub.peers().size());
    }

    public void cancelPairingCodesKillsLiveCodes() {
        ClusterNode hub = node("hub.local", NodeIdentity.generate(), 10);
        String code = hub.issuePairingCode();
        hub.cancelPairingCodes();
        ClusterNode late = node("late.local", NodeIdentity.generate(), 5);
        Check.throwsA(JoinDeniedException.class, () -> late.joinPending("hub.local", code));
        Check.equal("pairing.cancelled", hub.audit().events().get(hub.audit().events().size() - 2).kind());
    }
}
