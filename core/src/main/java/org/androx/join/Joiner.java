// SPDX-License-Identifier: AGPL-3.0-only
// Copyright (C) 2026 dugcanlift
package org.androx.join;

import java.security.SecureRandom;
import java.util.Arrays;
import org.androx.identity.NodeIdentity;

/** The new node's side of pairing: proves it knows the code and checks the other side does too. */
public final class Joiner {
    private Joiner() {}

    /**
     * @return the responder as a verified peer; the caller decides to trust it
     * @throws JoinDeniedException on a denied reply, a bad responder proof or a bad responder signature
     */
    public static Peer join(NodeIdentity self, String selfAddress, Endpoint target, String targetAddress,
                            String code, SecureRandom rng) {
        byte[] nonce = new byte[16];
        rng.nextBytes(nonce);
        byte[] proof = JoinCrypto.proof(code, "joiner", self.publicKey(), nonce);
        JoinRequest unsigned = new JoinRequest(self.publicKey(), nonce, selfAddress, proof, new byte[0]);
        JoinRequest request = new JoinRequest(self.publicKey(), nonce, selfAddress, proof,
                self.sign(unsigned.signedBytes()));

        byte[] reply = target.request(request.encode());
        JoinAccept accept;
        try {
            accept = JoinAccept.decode(reply);
        } catch (IllegalArgumentException e) {
            throw new JoinDeniedException("join denied");
        }
        byte[] expected = JoinCrypto.proof(code, "responder", accept.publicKey(), nonce);
        if (!JoinCrypto.equal(expected, accept.proof())
                || !NodeIdentity.verify(accept.publicKey(), accept.signedBytes(nonce), accept.signature())) {
            throw new JoinDeniedException("join denied");
        }
        return new Peer(NodeIdentity.nodeIdOf(accept.publicKey()), accept.publicKey(), targetAddress);
    }
}
