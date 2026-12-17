// SPDX-License-Identifier: AGPL-3.0-only
// Copyright (C) 2026 dugcanlift
package org.androx.join;

import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import org.androx.identity.NodeIdentity;
import org.androx.testing.Check;
import org.androx.testing.MutableClock;

public class JoinProtocolTest {
    private static final SecureRandom RNG = new SecureRandom();
    private static final Duration TTL = Duration.ofMinutes(5);

    /** One existing node: identity, pairing, trust list, audit log, responder. */
    private static final class Rig {
        final MutableClock clock = new MutableClock(Instant.parse("2026-01-01T00:00:00Z"));
        final NodeIdentity id = NodeIdentity.generate();
        final PairingService pairing = new PairingService(clock, TTL, 5, RNG);
        final TrustedNodes trusted = new TrustedNodes();
        final AuditLog audit = new AuditLog(clock);
        final JoinResponder responder = new JoinResponder(id, pairing, trusted, audit);
    }

    private static boolean denied(byte[] reply) {
        return new String(reply, StandardCharsets.UTF_8).equals("androx-join v1\ndenied\n");
    }

    private static Peer join(Rig r, NodeIdentity joiner, String address, String code) {
        return Joiner.join(joiner, address, r.responder::handle, "a.local", code, RNG);
    }

    public void joinSucceedsAndBothSidesTrustEachOther() {
        Rig r = new Rig();
        NodeIdentity joiner = NodeIdentity.generate();
        Peer responderPeer = join(r, joiner, "b.local", r.pairing.issue());
        Check.equal(r.id.nodeId(), responderPeer.nodeId());
        Check.equal("a.local", responderPeer.address());
        Check.equal("b.local", r.trusted.find(joiner.nodeId()).orElseThrow().address());
    }

    public void wrongCodeDeniedAndTrustListUnchanged() {
        Rig r = new Rig();
        r.pairing.issue();
        Check.throwsA(JoinDeniedException.class, () -> join(r, NodeIdentity.generate(), "b.local", "WRONGCODE1"));
        Check.equal(0, r.trusted.peers().size());
    }

    public void expiredCodeDenied() {
        Rig r = new Rig();
        String code = r.pairing.issue();
        r.clock.advance(TTL);
        Check.throwsA(JoinDeniedException.class, () -> join(r, NodeIdentity.generate(), "b.local", code));
    }

    public void usedCodeDenied() {
        Rig r = new Rig();
        String code = r.pairing.issue();
        join(r, NodeIdentity.generate(), "b.local", code);
        Check.throwsA(JoinDeniedException.class, () -> join(r, NodeIdentity.generate(), "c.local", code));
        Check.equal(1, r.trusted.peers().size());
    }

    public void replayedSuccessfulRequestDeniedAndNoSecondEntry() {
        Rig r = new Rig();
        NodeIdentity joiner = NodeIdentity.generate();
        List<byte[]> captured = new ArrayList<>();
        Joiner.join(joiner, "b.local", req -> {
            captured.add(req);
            return r.responder.handle(req);
        }, "a.local", r.pairing.issue(), RNG);
        Check.isTrue(denied(r.responder.handle(captured.get(0))), "replay was not denied");
        Check.equal(1, r.trusted.peers().size());
    }

    public void rejoinWithNewCodeKeepsOneEntry() {
        Rig r = new Rig();
        NodeIdentity joiner = NodeIdentity.generate();
        join(r, joiner, "b.local", r.pairing.issue());
        join(r, joiner, "b2.local", r.pairing.issue());
        Check.equal(1, r.trusted.peers().size());
        Check.equal("b2.local", r.trusted.find(joiner.nodeId()).orElseThrow().address());
    }

    public void forgedSignatureDeniedWithoutConsumingTheCode() {
        Rig r = new Rig();
        String code = r.pairing.issue();
        NodeIdentity claimed = NodeIdentity.generate();
        NodeIdentity forger = NodeIdentity.generate();
        byte[] nonce = new byte[16];
        RNG.nextBytes(nonce);
        byte[] proof = JoinCrypto.proof(code, "joiner", claimed.publicKey(), nonce);
        JoinRequest unsigned = new JoinRequest(claimed.publicKey(), nonce, "b.local", proof, new byte[0]);
        JoinRequest forged = new JoinRequest(claimed.publicKey(), nonce, "b.local", proof, forger.sign(unsigned.signedBytes()));
        Check.isTrue(denied(r.responder.handle(forged.encode())), "forged signature accepted");
        Check.equal(0, r.trusted.peers().size());
        Check.equal(1, r.pairing.activeCount());
    }

    public void impersonatingResponderRejectedByJoiner() {
        NodeIdentity attacker = NodeIdentity.generate();
        Endpoint fake = req -> {
            byte[] nonce = JoinRequest.decode(req).nonce();
            byte[] proof = JoinCrypto.proof("WRONGCODE1", "responder", attacker.publicKey(), nonce);
            JoinAccept unsigned = new JoinAccept(attacker.publicKey(), proof, new byte[0]);
            return new JoinAccept(attacker.publicKey(), proof, attacker.sign(unsigned.signedBytes(nonce))).encode();
        };
        Check.throwsA(JoinDeniedException.class,
                () -> Joiner.join(NodeIdentity.generate(), "b.local", fake, "a.local", "REALCODE12", RNG));
    }

    public void responderWithRightProofButBadSignatureRejectedByJoiner() {
        NodeIdentity responder = NodeIdentity.generate();
        NodeIdentity other = NodeIdentity.generate();
        Endpoint fake = req -> {
            byte[] nonce = JoinRequest.decode(req).nonce();
            byte[] proof = JoinCrypto.proof("REALCODE12", "responder", responder.publicKey(), nonce);
            JoinAccept unsigned = new JoinAccept(responder.publicKey(), proof, new byte[0]);
            return new JoinAccept(responder.publicKey(), proof, other.sign(unsigned.signedBytes(nonce))).encode();
        };
        Check.throwsA(JoinDeniedException.class,
                () -> Joiner.join(NodeIdentity.generate(), "b.local", fake, "a.local", "REALCODE12", RNG));
    }

    public void revokedNodeCannotRejoinEvenWithFreshCode() {
        Rig r = new Rig();
        NodeIdentity joiner = NodeIdentity.generate();
        join(r, joiner, "b.local", r.pairing.issue());
        r.trusted.revoke(joiner.nodeId());
        String fresh = r.pairing.issue();
        Check.throwsA(JoinDeniedException.class, () -> join(r, joiner, "b.local", fresh));
        Check.equal(0, r.trusted.peers().size());
        Check.equal(1, r.pairing.activeCount());
    }

    public void garbageBytesGetDeniedReplyNotException() {
        Rig r = new Rig();
        Check.isTrue(denied(r.responder.handle(new byte[] {1, 2, 3})), "garbage");
        Check.isTrue(denied(r.responder.handle(null)), "null");
        Check.isTrue(denied(r.responder.handle(new byte[5000])), "oversized");
        Check.equal(0, r.trusted.peers().size());
        Check.equal(3, r.audit.events().size());
    }

    public void auditRecordsAcceptAndDenyWithoutSecrets() {
        Rig r = new Rig();
        String code = r.pairing.issue();
        join(r, NodeIdentity.generate(), "b.local", code);
        r.pairing.issue();
        try {
            join(r, NodeIdentity.generate(), "c.local", "WRONGCODE1");
        } catch (JoinDeniedException expected) {
            // recorded below
        }
        Check.equal("join.accepted", r.audit.events().get(0).kind());
        Check.equal("join.denied", r.audit.events().get(1).kind());
        for (AuditLog.AuditEvent e : r.audit.events()) {
            Check.isTrue(!e.detail().contains(code) && !e.detail().contains("WRONGCODE1"), "code leaked in audit");
        }
    }

    public void exhaustionThroughProtocolWithFreshKeysIsAuditedAndKillsCode() {
        Rig r = new Rig();
        String code = r.pairing.issue();
        for (int i = 0; i < 5; i++) {
            Check.throwsA(JoinDeniedException.class, () -> join(r, NodeIdentity.generate(), "x.local", "JUNKCODE12"));
        }
        Check.throwsA(JoinDeniedException.class, () -> join(r, NodeIdentity.generate(), "c.local", code));
        boolean sawExhausted = r.audit.events().stream().anyMatch(e -> e.kind().equals("pairing.exhausted"));
        Check.isTrue(sawExhausted, "exhaustion not audited");
    }

    public void rejoinWithDifferentAddressIsAudited() {
        Rig r = new Rig();
        NodeIdentity joiner = NodeIdentity.generate();
        join(r, joiner, "b.local", r.pairing.issue());
        join(r, joiner, "b2.local", r.pairing.issue());
        boolean sawChange = r.audit.events().stream().anyMatch(e -> e.kind().equals("peer.address.changed"));
        Check.isTrue(sawChange, "address change not audited");
    }
}
