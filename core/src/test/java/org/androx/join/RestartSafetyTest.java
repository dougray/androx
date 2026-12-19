// SPDX-License-Identifier: AGPL-3.0-only
// Copyright (C) 2026 dugcanlift
package org.androx.join;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.Optional;
import org.androx.identity.NodeIdentity;
import org.androx.node.SimulatedBackend;
import org.androx.testing.Check;
import org.androx.testing.MutableClock;

public class RestartSafetyTest {
    private final MutableClock clock = new MutableClock(Instant.parse("2026-01-01T00:00:00Z"));

    public void aClosedNodeCanNeverOverwriteTheTrustFileAgain() throws IOException {
        Path f = Files.createTempDirectory("androx-restart").resolve("trust.txt");
        NodeIdentity me = NodeIdentity.generate();
        InMemoryNetwork net = new InMemoryNetwork();
        ClusterNode other = new ClusterNode("o.local", NodeIdentity.generate(), new SimulatedBackend(1, 1024, 50), clock, net);
        ClusterNode old = new ClusterNode("a.local", me, new SimulatedBackend(1, 1024, 50), clock, net, f);
        PendingPeer pending = old.joinPending("o.local", other.issuePairingCode());
        old.close();
        String before = Files.exists(f) ? Files.readString(f) : "";
        Check.throwsIllegalState(() -> old.confirm(pending)); // the screen still holds the old node
        Check.equal(before, Files.exists(f) ? Files.readString(f) : "");
    }

    public void aRebindNeedsTheSameNewAnswerTwiceInARow() {
        RebindDebouncer d = new RebindDebouncer();
        String a = "a.addr";
        Check.isTrue(!d.observe(a, Optional.of(a)), "unchanged");
        Check.isTrue(!d.observe(a, Optional.empty()), "one blip is not enough");
        Check.isTrue(!d.observe(a, Optional.of(a)), "it came back");
        Check.isTrue(!d.observe(a, Optional.empty()), "first miss again");
        Check.isTrue(d.observe(a, Optional.empty()), "second miss in a row");
        Check.isTrue(!d.observe(a, Optional.of("b.addr")), "first sight of a new address");
        Check.isTrue(!d.observe(a, Optional.of("c.addr")), "a different new address starts over");
        Check.isTrue(d.observe(a, Optional.of("c.addr")), "same new address twice");
    }
}
