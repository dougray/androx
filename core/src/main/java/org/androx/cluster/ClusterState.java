package org.androx.cluster;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import org.androx.node.Workload;
import org.androx.node.WorkloadState;

/**
 * An immutable, exportable snapshot of the cluster: which workloads run on
 * which node. The text format is versioned and platform-neutral:
 * <pre>
 * androx-cluster v1
 * node &lt;nodeId&gt;
 * workload &lt;id&gt;|&lt;name&gt;|&lt;image&gt;|&lt;memBytes&gt;|&lt;STATE&gt;
 * </pre>
 */
public final class ClusterState {
    private static final String HEADER = "androx-cluster v1";

    private final TreeMap<String, List<Workload>> nodes;

    private ClusterState(TreeMap<String, List<Workload>> nodes) {
        this.nodes = nodes;
    }

    public static ClusterState empty() {
        return new ClusterState(new TreeMap<>());
    }

    public ClusterState withNode(String nodeId, List<Workload> workloads) {
        requireToken(nodeId, "node id");
        for (Workload w : workloads) {
            requireToken(w.id(), "workload id");
            requireField(w.name(), "workload name");
            requireField(w.image(), "workload image");
        }
        TreeMap<String, List<Workload>> copy = new TreeMap<>(nodes);
        copy.put(nodeId, List.copyOf(workloads));
        return new ClusterState(copy);
    }

    public Map<String, List<Workload>> nodes() {
        return Collections.unmodifiableMap(nodes);
    }

    public String export() {
        StringBuilder sb = new StringBuilder(HEADER).append('\n');
        for (Map.Entry<String, List<Workload>> e : nodes.entrySet()) {
            sb.append("node ").append(e.getKey()).append('\n');
            for (Workload w : e.getValue()) {
                sb.append("workload ").append(w.id()).append('|').append(w.name()).append('|')
                        .append(w.image()).append('|').append(w.memBytes()).append('|')
                        .append(w.state()).append('\n');
            }
        }
        return sb.toString();
    }

    /** Parses fully before returning, so a bad input never yields partial state. */
    public static ClusterState importFrom(String text) {
        String[] lines = text.split("\n", -1);
        if (lines.length == 0 || !lines[0].equals(HEADER)) {
            throw new IllegalArgumentException("unsupported or missing cluster state header");
        }
        TreeMap<String, List<Workload>> out = new TreeMap<>();
        String current = null;
        List<Workload> currentList = null;
        for (int i = 1; i < lines.length; i++) {
            String line = lines[i];
            if (line.isEmpty() && i == lines.length - 1) break;
            if (line.startsWith("node ")) {
                current = line.substring(5);
                requireToken(current, "node id");
                if (out.containsKey(current)) throw new IllegalArgumentException("duplicate node " + current);
                currentList = new ArrayList<>();
                out.put(current, currentList);
            } else if (line.startsWith("workload ")) {
                if (current == null) throw new IllegalArgumentException("workload before any node, line " + (i + 1));
                currentList.add(parseWorkload(line.substring(9), i + 1));
            } else {
                throw new IllegalArgumentException("unrecognised line " + (i + 1));
            }
        }
        TreeMap<String, List<Workload>> frozen = new TreeMap<>();
        out.forEach((k, v) -> frozen.put(k, List.copyOf(v)));
        return new ClusterState(frozen);
    }

    private static Workload parseWorkload(String body, int lineNo) {
        String[] f = body.split("\\|", -1);
        if (f.length != 5) throw new IllegalArgumentException("bad workload line " + lineNo);
        try {
            requireToken(f[0], "workload id");
            requireField(f[1], "workload name");
            requireField(f[2], "workload image");
            return new Workload(f[0], f[1], f[2], Long.parseLong(f[3]), WorkloadState.valueOf(f[4]));
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("bad workload line " + lineNo + ": " + e.getMessage(), e);
        }
    }

    private static void requireToken(String s, String what) {
        if (s == null || s.isBlank() || s.chars().anyMatch(c -> Character.isWhitespace(c) || c == '|')) {
            throw new IllegalArgumentException("invalid " + what);
        }
    }

    private static void requireField(String s, String what) {
        if (s == null || s.isBlank() || s.indexOf('|') >= 0 || s.indexOf('\n') >= 0 || s.indexOf('\r') >= 0) {
            throw new IllegalArgumentException("invalid " + what);
        }
    }
}
