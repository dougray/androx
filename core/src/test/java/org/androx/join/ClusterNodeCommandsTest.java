// SPDX-License-Identifier: AGPL-3.0-only
// Copyright (C) 2026 dugcanlift
package org.androx.join;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import org.androx.identity.NodeIdentity;
import org.androx.node.NodeStats;
import org.androx.node.SimulatedBackend;
import org.androx.node.VmBackend;
import org.androx.node.VmDriver;
import org.androx.node.Workload;
import org.androx.node.WorkloadState;
import org.androx.testing.Check;
import org.androx.testing.MutableClock;

public class ClusterNodeCommandsTest {
    private static final long GB = 1024L * 1024 * 1024;
    private static final long MB = 1024L * 1024;
    private final MutableClock clock = new MutableClock(Instant.parse("2026-01-01T00:00:00Z"));
    private final InMemoryNetwork net = new InMemoryNetwork();

    private ClusterNode node(String address, NodeIdentity id) {
        return new ClusterNode(address, id, new SimulatedBackend(30, 4 * GB, 80), clock, net);
    }

    private ClusterNode[] pair() {
        ClusterNode a = node("a.local", NodeIdentity.generate());
        ClusterNode b = node("b.local", NodeIdentity.generate());
        b.confirm(b.joinPending("a.local", a.issuePairingCode()));
        return new ClusterNode[] {a, b};
    }

    public void aPeerCanStartListAndStopWorkloadsOnAnotherNode() {
        ClusterNode[] n = pair();
        ClusterNode a = n[0];
        ClusterNode b = n[1];
        Workload w = b.startOn(a.nodeId(), "web", "alpine", 256 * MB);
        Check.equal("web", w.name());
        Check.equal(WorkloadState.RUNNING, w.state());
        List<Workload> seen = b.workloadsOf(a.nodeId()).items();
        Check.equal(1, seen.size());
        Check.equal("alpine", seen.get(0).image());
        Check.equal(1, a.localWorkloads().size());
        b.stopOn(a.nodeId(), w.id());
        Check.equal(WorkloadState.STOPPED, b.workloadsOf(a.nodeId()).items().get(0).state());
    }

    public void aBackendRefusalComesBackAsAnErrorNotACrash() {
        ClusterNode[] n = pair();
        Check.throwsIllegalState(() -> n[1].startOn(n[0].nodeId(), "big", "alpine", 100 * GB));
        Check.throwsIllegalArgument(() -> n[1].stopOn(n[0].nodeId(), "nope"));
    }

    public void badInputNeverReachesTheBackend() {
        ClusterNode[] n = pair();
        Check.throwsIllegalArgument(() -> n[1].startOn(n[0].nodeId(), "a|b", "alpine", MB));
        Check.throwsIllegalArgument(() -> n[1].startOn(n[0].nodeId(), "x".repeat(65), "alpine", MB));
        Check.throwsIllegalArgument(() -> n[1].startOn(n[0].nodeId(), "ok", "line\nbreak", MB));
        Check.equal(0, n[0].localWorkloads().size());
    }

    public void anUnpairedOrRevokedNodeCannotCommandAnother() {
        ClusterNode[] n = pair();
        ClusterNode stranger = node("c.local", NodeIdentity.generate());
        Check.throwsIllegalArgument(() -> stranger.startOn(n[0].nodeId(), "x", "alpine", MB));
        n[0].revoke(n[1].nodeId());
        Check.throwsA(JoinDeniedException.class, () -> n[1].startOn(n[0].nodeId(), "x", "alpine", MB));
        Check.equal(0, n[0].localWorkloads().size());
    }

    public void commandsOnYourOwnIdRunLocally() {
        ClusterNode a = node("a.local", NodeIdentity.generate());
        Workload w = a.startOn(a.nodeId(), "me", "alpine", MB);
        Check.equal(1, a.workloadsOf(a.nodeId()).items().size());
        a.stopOn(a.nodeId(), w.id());
        Check.equal(WorkloadState.STOPPED, a.localWorkloads().get(0).state());
    }

    public void bothSidesAuditACommand() {
        ClusterNode[] n = pair();
        n[1].startOn(n[0].nodeId(), "web", "alpine", MB);
        Check.isTrue(n[0].audit().events().stream().anyMatch(e -> e.kind().equals("cmd.start")), "target did not audit");
        Check.isTrue(n[1].audit().events().stream().anyMatch(e -> e.kind().equals("cmd.sent")), "sender did not audit");
    }

    public void aLongWorkloadListIsTruncatedToFitAFrame() {
        ClusterNode a = new ClusterNode("a.local", NodeIdentity.generate(), new SimulatedBackend(30, 64 * GB, 80), clock, net);
        ClusterNode b = node("b.local", NodeIdentity.generate());
        b.confirm(b.joinPending("a.local", a.issuePairingCode()));
        for (int i = 0; i < 120; i++) a.startOn(a.nodeId(), "workload-number-" + i, "registry.example/some/long/image-name:" + i, MB);
        WorkloadList l = b.workloadsOf(a.nodeId());
        Check.equal(120, l.total());
        Check.isTrue(l.items().size() < 120 && l.items().size() > 10, "list not truncated sensibly: " + l.items().size());
    }

    public void aReplayedCommandIsRefused() {
        ClusterNode a = node("a.local", NodeIdentity.generate());
        NodeIdentity idb = NodeIdentity.generate();
        ClusterNode b = new ClusterNode("b.local", idb, new SimulatedBackend(1, GB, 50), clock, net);
        b.confirm(b.joinPending("a.local", a.issuePairingCode()));
        byte[] start = SignedMessage.sign(idb, SignedMessage.REQUEST, a.nodeId(), 9_000_000_000L,
                "start|web|alpine|1048576".getBytes(StandardCharsets.UTF_8)).encode();
        a.handle(start);
        a.handle(start);
        Check.equal(1, a.localWorkloads().size());
    }

    public void aNodeCanRefuseStartsFromPeersButStillListAndStop() {
        ClusterNode[] n = pair();
        ClusterNode a = n[0];
        ClusterNode b = n[1];
        Workload mine = a.startOn(a.nodeId(), "mine", "alpine", MB);
        a.setRemoteStartAllowed(false);
        Check.throwsIllegalState(() -> b.startOn(a.nodeId(), "theirs", "alpine", MB));
        Check.equal(1, a.localWorkloads().size());
        Check.isTrue(a.audit().events().stream().anyMatch(e -> e.kind().equals("cmd.refused")), "refusal not audited");
        Check.equal(1, b.workloadsOf(a.nodeId()).items().size());
        b.stopOn(a.nodeId(), mine.id());
        Check.equal(WorkloadState.STOPPED, a.localWorkloads().get(0).state());
        a.startOn(a.nodeId(), "still-mine", "alpine", MB);
        a.setRemoteStartAllowed(true);
        b.startOn(a.nodeId(), "theirs", "alpine", MB);
    }

    public void aRealVmNodeRefusesPeerStartsFromTheFirstMessage() {
        VmDriver driver = new VmDriver() {
            public void start(String vmName, String image, long memBytes) {}
            public void delete(String vmName) {}
            public boolean running(String vmName) { return true; }
        };
        VmBackend vms = new VmBackend(driver, java.util.Set.of("vm:hello"), GB, 2, () -> new NodeStats(0, GB, 50));
        ClusterNode a = new ClusterNode("a.local", NodeIdentity.generate(), vms, clock, net);
        ClusterNode b = node("b.local", NodeIdentity.generate());
        b.confirm(b.joinPending("a.local", a.issuePairingCode()));
        Check.throwsIllegalState(() -> b.startOn(a.nodeId(), "x", "vm:hello", MB));
        a.setRemoteStartAllowed(true);
        b.startOn(a.nodeId(), "x", "vm:hello", MB);
    }
}
