// SPDX-License-Identifier: AGPL-3.0-only
// Copyright (C) 2026 dugcanlift
package org.androx.join;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;
import org.androx.identity.NodeIdentity;

/**
 * The existing node's side of pairing. Every failure gets the same fixed reply
 * so an attacker learns nothing about which check failed, and never an exception.
 */
public final class JoinResponder {
    static final byte[] DENIED = "androx-join v1\ndenied\n".getBytes(StandardCharsets.UTF_8);
    private static final int MAX_SEEN_NONCES = 1024;

    private final NodeIdentity self;
    private final PairingService pairing;
    private final TrustedNodes trusted;
    private final AuditLog audit;
    private final Set<String> seenNonces = new LinkedHashSet<>();

    public JoinResponder(NodeIdentity self, PairingService pairing, TrustedNodes trusted, AuditLog audit) {
        this.self = self;
        this.pairing = pairing;
        this.trusted = trusted;
        this.audit = audit;
    }

    public synchronized byte[] handle(byte[] request) {
        try {
            return process(request);
        } catch (RuntimeException e) {
            audit.record("join.denied", "malformed or invalid request");
            return DENIED.clone();
        }
    }

    private byte[] process(byte[] request) {
        JoinRequest req = JoinRequest.decode(request);
        if (!rememberNonce(req.nonce())) return deny("repeated request");
        if (!NodeIdentity.verify(req.publicKey(), req.signedBytes(), req.signature())) return deny("bad signature");
        String nodeId = NodeIdentity.nodeIdOf(req.publicKey());
        if (trusted.isRevoked(nodeId)) return deny("revoked node " + nodeId);

        for (Peer other : trusted.peers()) {
            if (other.address().equals(req.address()) && !other.nodeId().equals(nodeId)) {
                return deny("address already used by another peer");
            }
        }

        AtomicReference<String> usedCode = new AtomicReference<>();
        int exhaustionsBefore = pairing.exhaustions();
        boolean ok = pairing.redeem(code -> {
            byte[] expected = JoinCrypto.proof(code, "joiner", req.publicKey(), req.nonce());
            if (JoinCrypto.equal(expected, req.proof())) {
                usedCode.set(code);
                return true;
            }
            return false;
        });
        if (!ok) {
            if (pairing.exhaustions() > exhaustionsBefore) {
                audit.record("pairing.exhausted", "too many failed attempts; live codes cleared");
            }
            return deny("pairing proof not accepted");
        }

        trusted.find(nodeId).ifPresent(old -> {
            if (!old.address().equals(req.address())) {
                audit.record("peer.address.changed", "node " + nodeId + " moved from " + old.address() + " to " + req.address());
            }
        });
        trusted.trust(new Peer(nodeId, req.publicKey(), req.address()));
        byte[] proof = JoinCrypto.proof(usedCode.get(), "responder", self.publicKey(), req.nonce());
        JoinAccept unsigned = new JoinAccept(self.publicKey(), proof, new byte[0]);
        JoinAccept accept = new JoinAccept(self.publicKey(), proof, self.sign(unsigned.signedBytes(req.nonce())));
        audit.record("join.accepted", "node " + nodeId + " at " + req.address());
        return accept.encode();
    }

    private byte[] deny(String reason) {
        audit.record("join.denied", reason);
        return DENIED.clone();
    }

    /** False if this nonce was seen before. Keeps only the most recent nonces. */
    private boolean rememberNonce(byte[] nonce) {
        String key = Base64.getEncoder().encodeToString(nonce);
        if (!seenNonces.add(key)) return false;
        if (seenNonces.size() > MAX_SEEN_NONCES) {
            Iterator<String> it = seenNonces.iterator();
            it.next();
            it.remove();
        }
        return true;
    }
}
