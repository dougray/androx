// SPDX-License-Identifier: AGPL-3.0-only
// Copyright (C) 2026 dugcanlift
package org.androx.join;

import java.util.List;
import org.androx.testing.Check;

public class TrustedNodesTest {
    private static Peer p(String id, String addr) {
        return new Peer(id, new byte[] {1, 2, 3}, addr);
    }

    public void trustThenFind() {
        TrustedNodes t = new TrustedNodes();
        t.trust(p("a", "addr-a"));
        Check.equal("addr-a", t.find("a").orElseThrow().address());
    }

    public void trustTwiceKeepsOneEntry() {
        TrustedNodes t = new TrustedNodes();
        t.trust(p("a", "old"));
        t.trust(p("a", "new"));
        Check.equal(1, t.peers().size());
        Check.equal("new", t.find("a").orElseThrow().address());
    }

    public void revokeRemovesAndBlocksTrust() {
        TrustedNodes t = new TrustedNodes();
        t.trust(p("a", "x"));
        t.revoke("a");
        Check.isTrue(t.find("a").isEmpty(), "still found after revoke");
        Check.isTrue(t.isRevoked("a"), "not marked revoked");
        Check.throwsIllegalState(() -> t.trust(p("a", "x")));
    }

    public void revokingAnUnknownIdStillBlocksIt() {
        TrustedNodes t = new TrustedNodes();
        t.revoke("ghost");
        Check.throwsIllegalState(() -> t.trust(p("ghost", "x")));
    }

    public void clearRevocationAllowsTrustAgain() {
        TrustedNodes t = new TrustedNodes();
        t.revoke("a");
        t.clearRevocation("a");
        t.trust(p("a", "x"));
        Check.equal(1, t.peers().size());
    }

    public void unknownIdNotFound() {
        Check.isTrue(new TrustedNodes().find("nope").isEmpty(), "found unknown id");
    }

    public void peersSortedByNodeId() {
        TrustedNodes t = new TrustedNodes();
        t.trust(p("b", "x"));
        t.trust(p("a", "x"));
        List<Peer> ps = t.peers();
        Check.equal("a", ps.get(0).nodeId());
        Check.equal("b", ps.get(1).nodeId());
    }
}
