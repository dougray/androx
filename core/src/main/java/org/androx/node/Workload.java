// SPDX-License-Identifier: AGPL-3.0-only
// Copyright (C) 2026 dugcanlift
package org.androx.node;

/** A container or process managed on a node. */
public record Workload(String id, String name, String image, long memBytes, WorkloadState state) {}
