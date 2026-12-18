// SPDX-License-Identifier: AGPL-3.0-only
// Copyright (C) 2026 dugcanlift
package org.androx.join;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Base64;
import org.androx.identity.NodeIdentity;
import org.androx.testing.Check;

public class TrustedNodesStoreTest {
    private static Path tempFile() throws IOException {
        Path f = Files.createTempDirectory("androx-trust").resolve("trust.txt");
        return f;
    }

    private static Peer peerOf(NodeIdentity n, String address) {
        return new Peer(n.nodeId(), n.publicKey(), address);
    }

    public void peersRevocationsAndCountersSurviveReopen() throws IOException {
        Path f = tempFile();
        NodeIdentity a = NodeIdentity.generate();
        NodeIdentity b = NodeIdentity.generate();
        TrustedNodes t = TrustedNodes.open(f);
        t.trust(peerOf(a, "a.local:1"));
        t.trust(peerOf(b, "b.local:2"));
        Check.isTrue(t.accept(a.nodeId(), 41), "first counter refused");
        t.revoke(b.nodeId());

        TrustedNodes again = TrustedNodes.open(f);
        Check.equal(1, again.peers().size());
        Check.equal("a.local:1", again.find(a.nodeId()).orElseThrow().address());
        Check.isTrue(again.isRevoked(b.nodeId()), "revocation forgotten");
        Check.isTrue(!again.accept(a.nodeId(), 41), "replayed counter accepted after reopen");
        Check.isTrue(again.accept(a.nodeId(), 42), "next counter refused");
    }

    public void missingFileStartsEmpty() throws IOException {
        Check.equal(0, TrustedNodes.open(tempFile()).peers().size());
    }

    public void corruptFileIsAnErrorNotAnEmptyList() throws IOException {
        Path f = tempFile();
        Files.writeString(f, "garbage\n");
        Check.throwsIllegalState(() -> TrustedNodes.open(f));
        Check.equal("garbage\n", Files.readString(f));
    }

    public void truncatedFileIsRejected() throws IOException {
        Path f = tempFile();
        NodeIdentity a = NodeIdentity.generate();
        TrustedNodes t = TrustedNodes.open(f);
        t.trust(peerOf(a, "a.local:1"));
        String text = Files.readString(f);
        Files.writeString(f, text.substring(0, text.length() - 12));
        Check.throwsIllegalState(() -> TrustedNodes.open(f));
    }

    public void peerWhoseIdDoesNotMatchItsKeyIsRejected() throws IOException {
        Path f = tempFile();
        NodeIdentity a = NodeIdentity.generate();
        NodeIdentity b = NodeIdentity.generate();
        String key = Base64.getEncoder().encodeToString(b.publicKey());
        Files.writeString(f, "androx-trust v1\npeer " + a.nodeId() + " " + key + " a.local:1 0\n");
        Check.throwsIllegalState(() -> TrustedNodes.open(f));
    }

    public void duplicateAndContradictoryEntriesAreRejected() throws IOException {
        NodeIdentity a = NodeIdentity.generate();
        String key = Base64.getEncoder().encodeToString(a.publicKey());
        String line = "peer " + a.nodeId() + " " + key + " a.local:1 0\n";
        Path dup = tempFile();
        Files.writeString(dup, "androx-trust v1\n" + line + line);
        Check.throwsIllegalState(() -> TrustedNodes.open(dup));
        Path both = tempFile();
        Files.writeString(both, "androx-trust v1\n" + line + "revoked " + a.nodeId() + " 0\n");
        Check.throwsIllegalState(() -> TrustedNodes.open(both));
    }

    public void badAddressOrNegativeCounterIsRejected() throws IOException {
        NodeIdentity a = NodeIdentity.generate();
        String key = Base64.getEncoder().encodeToString(a.publicKey());
        Path bad = tempFile();
        Files.writeString(bad, "androx-trust v1\npeer " + a.nodeId() + " " + key + " bad/addr 0\n");
        Check.throwsIllegalState(() -> TrustedNodes.open(bad));
        Path neg = tempFile();
        Files.writeString(neg, "androx-trust v1\npeer " + a.nodeId() + " " + key + " a.local:1 -5\n");
        Check.throwsIllegalState(() -> TrustedNodes.open(neg));
    }

    public void counterOfAnUntrustedNodeIsNeverAccepted() {
        TrustedNodes t = new TrustedNodes();
        Check.isTrue(!t.accept("nobody", 5), "accepted a counter from an unknown node");
    }

    public void clearingARevocationPersists() throws IOException {
        Path f = tempFile();
        NodeIdentity a = NodeIdentity.generate();
        TrustedNodes t = TrustedNodes.open(f);
        t.trust(peerOf(a, "a.local:1"));
        t.revoke(a.nodeId());
        t.clearRevocation(a.nodeId());
        Check.isTrue(!TrustedNodes.open(f).isRevoked(a.nodeId()), "cleared revocation came back");
    }

    public void aPeerWithAnAddressTheFileCouldNotReloadIsRefusedUpFront() {
        NodeIdentity a = NodeIdentity.generate();
        Check.throwsIllegalArgument(() -> new Peer(a.nodeId(), a.publicKey(), "fe80" + ":0:0:0:1:2:3:4%wlan0:8443"));
        Check.throwsIllegalArgument(() -> new Peer(a.nodeId(), a.publicKey(), "has space"));
        Check.throwsIllegalArgument(() -> new Peer(a.nodeId(), a.publicKey(), ""));
    }

    public void aFailedSaveLeavesMemoryUnchangedSoDiskAndMemoryNeverDisagree() throws IOException {
        Path dir = Files.createTempDirectory("androx-trust-fail");
        Path f = dir.resolve("sub").resolve("trust.txt");
        NodeIdentity a = NodeIdentity.generate();
        NodeIdentity b = NodeIdentity.generate();
        TrustedNodes t = TrustedNodes.open(f);
        t.trust(peerOf(a, "a.local:1"));
        // break the folder: a plain file now sits where the folder must be
        Files.delete(f);
        Files.delete(f.getParent());
        Files.writeString(f.getParent(), "not a folder");
        Check.throwsIllegalState(() -> t.trust(peerOf(b, "b.local:2")));
        Check.isTrue(t.find(b.nodeId()).isEmpty(), "peer trusted in memory although it was not saved");
        Check.throwsIllegalState(() -> t.revoke(a.nodeId()));
        Check.isTrue(t.find(a.nodeId()).isPresent() && !t.isRevoked(a.nodeId()), "revoke applied although it was not saved");
        Check.throwsIllegalState(() -> t.accept(a.nodeId(), 5));
        Files.delete(f.getParent());
        Files.createDirectories(f.getParent());
        Check.isTrue(t.accept(a.nodeId(), 5), "counter was advanced by a failed save");
    }

    public void aRevokedNodesCounterIsKeptSoOldMessagesStayDeadAfterReTrust() throws IOException {
        Path f = tempFile();
        NodeIdentity a = NodeIdentity.generate();
        TrustedNodes t = TrustedNodes.open(f);
        t.trust(peerOf(a, "a.local:1"));
        t.accept(a.nodeId(), 100);
        t.revoke(a.nodeId());
        TrustedNodes again = TrustedNodes.open(f);
        again.clearRevocation(a.nodeId());
        again.trust(peerOf(a, "a.local:1"));
        Check.isTrue(!again.accept(a.nodeId(), 100), "pre-revoke message replayable after re-trust");
        Check.isTrue(again.accept(a.nodeId(), 101), "fresh counter refused");
    }

    public void twoPeersCannotShareOneAddress() throws IOException {
        Path f = tempFile();
        NodeIdentity a = NodeIdentity.generate();
        NodeIdentity b = NodeIdentity.generate();
        TrustedNodes t = TrustedNodes.open(f);
        t.trust(peerOf(a, "same.local:1"));
        Check.throwsIllegalState(() -> t.trust(peerOf(b, "same.local:1")));
        Check.isTrue(t.find(b.nodeId()).isEmpty(), "second peer was trusted at a taken address");
        t.trust(peerOf(a, "same.local:1")); // the same node may be trusted again
        // and a file that already holds two peers at one address is treated as corrupt
        Path bad = tempFile();
        String keyA = java.util.Base64.getEncoder().encodeToString(a.publicKey());
        String keyB = java.util.Base64.getEncoder().encodeToString(b.publicKey());
        Files.writeString(bad, "androx-trust v1\npeer " + a.nodeId() + " " + keyA + " same.local:1 0\npeer "
                + b.nodeId() + " " + keyB + " same.local:1 0\n");
        Check.throwsIllegalState(() -> TrustedNodes.open(bad));
    }
}
