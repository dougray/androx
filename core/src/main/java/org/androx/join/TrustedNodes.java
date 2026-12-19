// SPDX-License-Identifier: AGPL-3.0-only
// Copyright (C) 2026 dugcanlift
package org.androx.join;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.Pattern;
import org.androx.identity.NodeIdentity;

/**
 * The nodes this node trusts, ids banned until an admin clears them, and the
 * highest message counter seen from each peer (so a captured message cannot be
 * replayed after a restart). Optionally saved to a file after every change; a
 * corrupt file is an error, never an empty list, so revocations are not lost.
 */
public final class TrustedNodes {
    private static final String HEADER = "androx-trust v1";
    private static final int MAX_LINES = 10_000;
    private static final Pattern ADDRESS = Pattern.compile("[A-Za-z0-9._:\\[\\]-]{1,128}");

    private final TreeMap<String, Peer> peers = new TreeMap<>();
    private final Set<String> revoked = new HashSet<>();
    private final Map<String, Long> lastSeen = new HashMap<>();
    private final Path file;

    public TrustedNodes() {
        this.file = null;
    }

    private TrustedNodes(Path file) {
        this.file = file;
    }

    /** Loads the file if it exists (strictly) or starts empty; every later change is saved to it. */
    public static TrustedNodes open(Path file) {
        TrustedNodes t = new TrustedNodes(file);
        if (Files.exists(file)) t.load();
        return t;
    }

    private boolean closed;

    /** After this no change is applied or saved, so a replaced node can never overwrite its successor's file. */
    public synchronized void close() {
        closed = true;
    }

    /** Applies a change and saves it; if the save fails the change is undone and the failure is thrown. */
    private void commit(Runnable change) {
        if (closed) throw new IllegalStateException("the node has stopped; nothing was saved");
        TreeMap<String, Peer> p0 = new TreeMap<>(peers);
        Set<String> r0 = new HashSet<>(revoked);
        Map<String, Long> l0 = new HashMap<>(lastSeen);
        change.run();
        try {
            save();
        } catch (RuntimeException e) {
            peers.clear();
            peers.putAll(p0);
            revoked.clear();
            revoked.addAll(r0);
            lastSeen.clear();
            lastSeen.putAll(l0);
            throw e;
        }
    }

    /** A persisted store only accepts what load() will accept, so it can never save itself into a corrupt state. */
    private void requireNodeId(String nodeId) {
        if (file != null && (nodeId == null || !nodeId.matches("[0-9a-f]{64}"))) {
            throw new IllegalArgumentException("not a node id");
        }
    }

    public synchronized void trust(Peer p) {
        requireNodeId(p.nodeId());
        if (file != null && !NodeIdentity.nodeIdOf(p.publicKey()).equals(p.nodeId())) {
            throw new IllegalArgumentException("node id does not match the key");
        }
        if (revoked.contains(p.nodeId())) throw new IllegalStateException("node is revoked: " + p.nodeId());
        for (Peer other : peers.values()) {
            if (!other.nodeId().equals(p.nodeId()) && other.address().equals(p.address())) {
                throw new IllegalStateException("another trusted node already uses the address " + p.address());
            }
        }
        commit(() -> peers.put(p.nodeId(), p));
    }

    public synchronized Optional<Peer> find(String nodeId) {
        return Optional.ofNullable(peers.get(nodeId));
    }

    /** Removes trust and bans the id. Its highest counter is kept so old messages stay dead if it is ever re-trusted. */
    public synchronized void revoke(String nodeId) {
        requireNodeId(nodeId);
        commit(() -> {
            peers.remove(nodeId);
            revoked.add(nodeId);
        });
    }

    public synchronized boolean isRevoked(String nodeId) {
        return revoked.contains(nodeId);
    }

    public synchronized void clearRevocation(String nodeId) {
        commit(() -> revoked.remove(nodeId));
    }

    public synchronized List<Peer> peers() {
        return List.copyOf(new ArrayList<>(peers.values()));
    }

    /** True (and remembered) only if the node is trusted and the counter is higher than any seen from it. */
    public synchronized boolean accept(String nodeId, long counter) {
        if (!peers.containsKey(nodeId)) return false;
        long seen = lastSeen.getOrDefault(nodeId, 0L);
        if (counter <= seen) return false;
        commit(() -> lastSeen.put(nodeId, counter));
        return true;
    }

    private void save() {
        if (file == null) return;
        List<String> lines = new ArrayList<>();
        lines.add(HEADER);
        for (Peer p : peers.values()) {
            lines.add("peer " + p.nodeId() + " " + Base64.getEncoder().encodeToString(p.publicKey()) + " "
                    + p.address() + " " + lastSeen.getOrDefault(p.nodeId(), 0L));
        }
        for (String r : new java.util.TreeSet<>(revoked)) lines.add("revoked " + r + " " + lastSeen.getOrDefault(r, 0L));
        Path dir = file.toAbsolutePath().getParent();
        Path tmp = null;
        try {
            Files.createDirectories(dir);
            try {
                tmp = Files.createTempFile(dir, ".androx-trust-", ".tmp", PosixFilePermissions.asFileAttribute(
                        PosixFilePermissions.fromString("rw-------")));
            } catch (UnsupportedOperationException e) {
                tmp = Files.createTempFile(dir, ".androx-trust-", ".tmp");
            }
            Files.write(tmp, lines, StandardCharsets.UTF_8);
            try (java.nio.channels.FileChannel ch = java.nio.channels.FileChannel.open(tmp, java.nio.file.StandardOpenOption.WRITE)) {
                ch.force(true); // on disk before it replaces the old file
            }
            Files.move(tmp, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            tmp = null;
            try (java.nio.channels.FileChannel d = java.nio.channels.FileChannel.open(dir, java.nio.file.StandardOpenOption.READ)) {
                d.force(true); // the rename itself, where the platform allows it
            } catch (IOException | UnsupportedOperationException ignored) {
                // some platforms cannot sync a folder; the file itself is already synced
            }
        } catch (IOException e) {
            throw new IllegalStateException("cannot save trust list", e);
        } finally {
            if (tmp != null) {
                try {
                    Files.deleteIfExists(tmp);
                } catch (IOException ignored) {
                    // best effort
                }
            }
        }
    }

    private void load() {
        List<String> lines;
        try {
            lines = Files.readAllLines(file, StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new IllegalStateException("cannot read trust list " + file, e);
        }
        try {
            if (lines.isEmpty() || !lines.get(0).equals(HEADER) || lines.size() > MAX_LINES) throw bad("header");
            for (String line : lines.subList(1, lines.size())) {
                String[] f = line.split(" ", -1);
                if (f.length == 5 && f[0].equals("peer")) {
                    byte[] key = Base64.getDecoder().decode(f[2]);
                    if (!NodeIdentity.nodeIdOf(key).equals(f[1])) throw bad("id does not match key");
                    if (!ADDRESS.matcher(f[3]).matches()) throw bad("address");
                    long seen = Long.parseLong(f[4]);
                    if (seen < 0) throw bad("counter");
                    if (peers.put(f[1], new Peer(f[1], key, f[3])) != null) throw bad("duplicate peer");
                    lastSeen.put(f[1], seen);
                } else if (f.length == 3 && f[0].equals("revoked")) {
                    if (!f[1].matches("[0-9a-f]{64}")) throw bad("revoked id");
                    if (!revoked.add(f[1])) throw bad("duplicate revocation");
                    long seen = Long.parseLong(f[2]);
                    if (seen < 0) throw bad("counter");
                    lastSeen.put(f[1], seen);
                } else {
                    throw bad("line");
                }
            }
            for (String id : revoked) if (peers.containsKey(id)) throw bad("peer is also revoked");
            Set<String> addresses = new HashSet<>();
            for (Peer p : peers.values()) if (!addresses.add(p.address())) throw bad("two peers share an address");
        } catch (IllegalArgumentException e) {
            throw new IllegalStateException("trust list " + file + " is corrupt; refusing to continue", e);
        }
    }

    private static IllegalArgumentException bad(String why) {
        return new IllegalArgumentException(why);
    }
}
