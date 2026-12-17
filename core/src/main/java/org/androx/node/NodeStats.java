package org.androx.node;

/** A point-in-time view of a node's resources. */
public record NodeStats(int cpuPercent, long memFreeBytes, int batteryPercent) {}
