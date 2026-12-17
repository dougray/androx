// SPDX-License-Identifier: AGPL-3.0-only
// Copyright (C) 2026 dugcanlift
package org.androx.cluster;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import org.androx.node.Fields;
import org.androx.node.Workload;
import org.androx.node.WorkloadState;

/**
 * An immutable, exportable snapshot of the cluster: which workloads run on
 * which node. The text format is versioned and platform-neutral (LF or CRLF
 * line endings are both accepted on import; export always writes LF):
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
        validateNode(nodeId, workloads);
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

    /** Parses and validates fully before returning, so bad input never yields partial state. */
    public static ClusterState importFrom(String text) {
        if (text == null) throw new IllegalArgumentException("no cluster state given");
        List<String> lines = new ArrayList<>(List.of(text.split("\r?\n", -1)));
        while (lines.size() > 1 && lines.get(lines.size() - 1).isEmpty()) lines.remove(lines.size() - 1);
        if (!lines.get(0).equals(HEADER)) {
            throw new IllegalArgumentException("unsupported or missing cluster state header");
        }
        TreeMap<String, List<Workload>> out = new TreeMap<>();
        List<Workload> currentList = null;
        for (int i = 1; i < lines.size(); i++) {
            String line = lines.get(i);
            if (line.startsWith("node ")) {
                String id = line.substring(5);
                Fields.requireToken(id, "node id");
                if (out.containsKey(id)) throw new IllegalArgumentException("duplicate node " + id);
                currentList = new ArrayList<>();
                out.put(id, currentList);
            } else if (line.startsWith("workload ")) {
                if (currentList == null) throw new IllegalArgumentException("workload before any node, line " + (i + 1));
                currentList.add(parseWorkload(line.substring(9), i + 1));
            } else {
                throw new IllegalArgumentException("unrecognised line " + (i + 1));
            }
        }
        TreeMap<String, List<Workload>> frozen = new TreeMap<>();
        for (Map.Entry<String, List<Workload>> e : out.entrySet()) {
            validateNode(e.getKey(), e.getValue());
            frozen.put(e.getKey(), List.copyOf(e.getValue()));
        }
        return new ClusterState(frozen);
    }

    private static Workload parseWorkload(String body, int lineNo) {
        String[] f = body.split("\\|", -1);
        if (f.length != 5) throw new IllegalArgumentException("bad workload line " + lineNo);
        if (!f[3].matches("[0-9]{1,18}")) throw new IllegalArgumentException("bad memory on line " + lineNo);
        try {
            return new Workload(f[0], f[1], f[2], Long.parseLong(f[3]), WorkloadState.valueOf(f[4]));
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("bad workload line " + lineNo + ": " + e.getMessage(), e);
        }
    }

    /** The rules a node's workloads must satisfy, whether built in code or imported. */
    private static void validateNode(String nodeId, List<Workload> workloads) {
        Fields.requireToken(nodeId, "node id");
        if (workloads == null) throw new IllegalArgumentException("workload list required");
        Set<String> ids = new HashSet<>();
        Set<String> runningNames = new HashSet<>();
        for (Workload w : workloads) {
            if (w == null || w.state() == null) throw new IllegalArgumentException("workload and state required");
            Fields.requireToken(w.id(), "workload id");
            Fields.requireText(w.name(), "workload name");
            Fields.requireText(w.image(), "workload image");
            if (w.memBytes() <= 0) throw new IllegalArgumentException("memBytes must be positive");
            if (!ids.add(w.id())) throw new IllegalArgumentException("duplicate workload id " + w.id());
            if (w.state() == WorkloadState.RUNNING && !runningNames.add(w.name())) {
                throw new IllegalArgumentException("two running workloads named " + w.name());
            }
        }
    }
}
