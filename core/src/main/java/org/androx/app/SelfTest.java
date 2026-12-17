// SPDX-License-Identifier: AGPL-3.0-only
// Copyright (C) 2026 dugcanlift
package org.androx.app;

import java.nio.file.Files;
import java.nio.file.Path;
import java.security.SecureRandom;
import java.time.Clock;
import org.androx.identity.NodeIdentity;
import org.androx.join.ClusterNode;
import org.androx.join.InMemoryNetwork;
import org.androx.join.PendingPeer;
import org.androx.node.NodeStats;
import org.androx.node.SimulatedBackend;

/**
 * A quick end-to-end check that the core works on whatever it runs on (the JVM
 * or an Android phone): identity keys, signatures, key file round trip, pairing,
 * and a signed status exchange. No Android imports, so it also runs in tests.
 */
public final class SelfTest {
    private SelfTest() {}

    /** @return "PASS", or "FAIL: " plus the step and the error */
    public static String run() {
        String step = "identity";
        try {
            NodeIdentity id = NodeIdentity.generate();
            byte[] msg = "androx".getBytes(java.nio.charset.StandardCharsets.UTF_8);
            step = "sign and verify";
            if (!NodeIdentity.verify(id.publicKey(), msg, id.sign(msg))) return "FAIL: signature did not verify";
            step = "key file round trip";
            Path f = Files.createTempFile("androx-selftest", ".id");
            try {
                id.save(f);
                if (!NodeIdentity.load(f).nodeId().equals(id.nodeId())) return "FAIL: reloaded identity differs";
            } finally {
                Files.deleteIfExists(f);
            }
            step = "pairing and status";
            InMemoryNetwork net = new InMemoryNetwork();
            Clock clock = Clock.systemUTC();
            ClusterNode a = new ClusterNode("a.self", NodeIdentity.generate(), new SimulatedBackend(11, 1L << 30, 90), clock, net);
            ClusterNode b = new ClusterNode("b.self", NodeIdentity.generate(), new SimulatedBackend(22, 1L << 30, 80), clock, net);
            PendingPeer pending = b.joinPending("a.self", a.issuePairingCode());
            if (!pending.fingerprint().equals(a.fingerprint())) return "FAIL: fingerprints differ";
            b.confirm(pending);
            NodeStats s = b.statusOf(a.nodeId());
            if (s.cpuPercent() != 11) return "FAIL: wrong status " + s;
            new SecureRandom().nextBytes(new byte[8]);
            return "PASS";
        } catch (Throwable t) {
            return "FAIL: " + step + ": " + t;
        }
    }
}
