// SPDX-License-Identifier: AGPL-3.0-only
// Copyright (C) 2026 dugcanlift
package org.androx.join;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.security.SecureRandom;
import org.androx.identity.NodeIdentity;
import org.androx.node.SimulatedBackend;
import org.androx.testing.Check;
import org.androx.testing.MutableClock;

public class StrictnessTest {
    private final MutableClock clock = new MutableClock(Instant.parse("2026-01-01T00:00:00Z"));

    public void aJoinNonceMustBeExactlySixteenBytes() {
        byte[] k = {1};
        for (int n : new int[] {0, 8, 15, 17, 64}) {
            Check.throwsIllegalArgument(() -> new JoinRequest(k, new byte[n], "b.local", k, k));
        }
        new JoinRequest(k, new byte[16], "b.local", k, k);
    }

    public void countersMustBeWrittenCanonically() {
        NodeIdentity a = NodeIdentity.generate();
        String ok = new String(SignedMessage.sign(a, SignedMessage.REQUEST, "peer", 7, new byte[0]).encode(),
                StandardCharsets.UTF_8);
        SignedMessage.decode(ok.getBytes(StandardCharsets.UTF_8));
        String padded = ok.replace("\n7\n", "\n007\n");
        Check.isTrue(!padded.equals(ok), "test setup: counter not found");
        Check.throwsIllegalArgument(() -> SignedMessage.decode(padded.getBytes(StandardCharsets.UTF_8)));
    }

    public void base64MustBeCanonical() {
        Check.throwsIllegalArgument(() -> Wire.unb64("AQ")); // missing padding
        Check.throwsIllegalArgument(() -> Wire.unb64("AR==")); // unused bits set
        Check.equal(1, Wire.unb64("AQ==").length);
    }

    public void issuingAPairingCodeIsAudited() {
        ClusterNode n = new ClusterNode("a.local", NodeIdentity.generate(), new SimulatedBackend(1, 1024, 50), clock,
                new InMemoryNetwork());
        String code = n.issuePairingCode();
        Check.isTrue(n.audit().events().stream().anyMatch(e -> e.kind().equals("pairing.issued")), "not audited");
        Check.isTrue(n.audit().events().stream().noneMatch(e -> e.detail().contains(code)), "the code is in the log");
    }

    public void aPersistedStoreNeverWritesAnythingItCouldNotReload() throws IOException {
        Path f = Files.createTempDirectory("androx-strict").resolve("trust.txt");
        TrustedNodes t = TrustedNodes.open(f);
        Check.throwsIllegalArgument(() -> t.revoke("not a node id"));
        Check.throwsIllegalArgument(() -> t.revoke("abc"));
        NodeIdentity a = NodeIdentity.generate();
        Check.throwsIllegalArgument(() -> t.trust(new Peer("made-up-id", a.publicKey(), "a.local:1")));
        t.trust(new Peer(a.nodeId(), a.publicKey(), "a.local:1"));
        TrustedNodes.open(f); // still loads
    }

    public void theSimulatorRefusesImpossibleNumbers() {
        Check.throwsIllegalArgument(() -> new SimulatedBackend(-1, 1, 50));
        Check.throwsIllegalArgument(() -> new SimulatedBackend(101, 1, 50));
        Check.throwsIllegalArgument(() -> new SimulatedBackend(1, -1, 50));
        Check.throwsIllegalArgument(() -> new SimulatedBackend(1, 1, 101));
        Check.throwsIllegalArgument(() -> new SimulatedBackend(1, 1, -1));
    }
}
