package org.androx.join;

import java.util.List;
import org.androx.node.Workload;

/** A node's workloads as seen remotely: the ones that fit in one reply, and how many exist in all. */
public record WorkloadList(List<Workload> items, int total) {
    public WorkloadList {
        items = List.copyOf(items);
    }
}
