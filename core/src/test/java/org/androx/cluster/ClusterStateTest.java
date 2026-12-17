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
}
