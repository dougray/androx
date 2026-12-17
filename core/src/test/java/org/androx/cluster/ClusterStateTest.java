// SPDX-License-Identifier: AGPL-3.0-only
// Copyright (C) 2026 dugcanlift
package org.androx.cluster;

import java.util.List;
import org.androx.node.Workload;
import org.androx.node.WorkloadState;
import org.androx.testing.Check;

public class ClusterStateTest {
    private static Workload w(String id, String name) {
        return new Workload(id, name, "img/" + name, 1024, WorkloadState.RUNNING);
    }

    private static ClusterState sample() {
        return ClusterState.empty()
                .withNode("nodeB", List.of(w("w1", "web")))
                .withNode("nodeA", List.of(w("w1", "db"), new Workload("w2", "old", "img/old", 2048, WorkloadState.STOPPED)));
    }

    public void exportThenImportRoundTrips() {
        ClusterState s = sample();
        Check.equal(s.export(), ClusterState.importFrom(s.export()).export());
        Check.equal(s.nodes(), ClusterState.importFrom(s.export()).nodes());
    }

    public void emptyRoundTrips() {
        Check.equal("androx-cluster v1\n", ClusterState.empty().export());
        Check.equal(0, ClusterState.importFrom(ClusterState.empty().export()).nodes().size());
    }

    public void exportIsDeterministicSortedByNodeId() {
        String out = sample().export();
        Check.isTrue(out.indexOf("node nodeA") < out.indexOf("node nodeB"), "nodes not sorted");
    }

    public void importRejectsUnknownVersion() {
        Check.throwsIllegalArgument(() -> ClusterState.importFrom("androx-cluster v2\n"));
    }

    public void importRejectsEmptyText() {
        Check.throwsIllegalArgument(() -> ClusterState.importFrom(""));
    }

    public void importRejectsCorruptLine() {
        Check.throwsIllegalArgument(() ->
                ClusterState.importFrom("androx-cluster v1\nnode a\nworkload w1|web|img\n"));
    }

    public void importRejectsUnknownLineKind() {
        Check.throwsIllegalArgument(() -> ClusterState.importFrom("androx-cluster v1\nbogus x\n"));
    }

    public void importRejectsWorkloadBeforeNode() {
        Check.throwsIllegalArgument(() ->
                ClusterState.importFrom("androx-cluster v1\nworkload w1|web|img|1024|RUNNING\n"));
    }

    public void importRejectsBadStateAndBadNumber() {
        Check.throwsIllegalArgument(() ->
                ClusterState.importFrom("androx-cluster v1\nnode a\nworkload w1|web|img|1024|RUNNINGX\n"));
        Check.throwsIllegalArgument(() ->
                ClusterState.importFrom("androx-cluster v1\nnode a\nworkload w1|web|img|lots|RUNNING\n"));
    }

    public void failedImportLeavesExistingStateUntouched() {
        ClusterState s = sample();
        String before = s.export();
        Check.throwsIllegalArgument(() -> ClusterState.importFrom("androx-cluster v1\nnode a\ngarbage\n"));
        Check.equal(before, s.export());
    }

    public void withNodeRejectsPipeAndNewlineInFields() {
        Check.throwsIllegalArgument(() -> ClusterState.empty().withNode("a", List.of(w("w1", "we|b"))));
        Check.throwsIllegalArgument(() -> ClusterState.empty().withNode("a", List.of(w("w1", "we\nb"))));
        Check.throwsIllegalArgument(() -> ClusterState.empty().withNode("bad id", List.of()));
    }

    public void withNodeDoesNotMutateOriginal() {
        ClusterState a = ClusterState.empty();
        a.withNode("x", List.of());
        Check.equal(0, a.nodes().size());
    }

    private static final String H = "androx-cluster v1\n";

    public void importRejectsDuplicateWorkloadIdWithinNode() {
        Check.throwsIllegalArgument(() -> ClusterState.importFrom(
                H + "node a\nworkload w1|x|i|1|RUNNING\nworkload w1|y|i|1|RUNNING\n"));
    }

    public void importRejectsTwoRunningWorkloadsWithSameName() {
        Check.throwsIllegalArgument(() -> ClusterState.importFrom(
                H + "node a\nworkload w1|x|i|1|RUNNING\nworkload w2|x|i|1|RUNNING\n"));
    }

    public void importAllowsSameNameWhenOneIsStopped() {
        Check.equal(2, ClusterState.importFrom(
                H + "node a\nworkload w1|x|i|1|STOPPED\nworkload w2|x|i|1|RUNNING\n").nodes().get("a").size());
    }

    public void importRejectsZeroNegativeAndPlusSignedMemory() {
        for (String m : new String[] {"0", "-5", "+5"}) {
            Check.throwsIllegalArgument(() -> ClusterState.importFrom(
                    H + "node a\nworkload w1|x|i|" + m + "|RUNNING\n"));
        }
    }

    public void importAcceptsCrlfAndTrailingBlankLines() {
        ClusterState s = ClusterState.importFrom(
                "androx-cluster v1\r\nnode a\r\nworkload w1|x|i|1|RUNNING\r\n\r\n\r\n");
        Check.equal(1, s.nodes().get("a").size());
    }

    public void importNullIsIllegalArgument() {
        Check.throwsIllegalArgument(() -> ClusterState.importFrom(null));
    }

    public void withNodeRejectsDuplicatesBadMemoryAndNulls() {
        Check.throwsIllegalArgument(() -> ClusterState.empty().withNode("a", List.of(w("w1", "x"), w("w1", "y"))));
        Check.throwsIllegalArgument(() -> ClusterState.empty().withNode("a", List.of(w("w1", "x"), w("w2", "x"))));
        Check.throwsIllegalArgument(() -> ClusterState.empty().withNode("a",
                List.of(new Workload("w1", "x", "i", 0, WorkloadState.RUNNING))));
        Check.throwsIllegalArgument(() -> ClusterState.empty().withNode("a",
                List.of(new Workload("w1", "x", "i", 1, null))));
        Check.throwsIllegalArgument(() -> ClusterState.empty().withNode("a", null));
    }
}
