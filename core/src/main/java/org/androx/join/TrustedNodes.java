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

    public synchronized void trust(Peer p) {
        if (revoked.contains(p.nodeId())) throw new IllegalStateException("node is revoked: " + p.nodeId());
        peers.put(p.nodeId(), p);
        save();
    }

    public synchronized Optional<Peer> find(String nodeId) {
        return Optional.ofNullable(peers.get(nodeId));
    }

    public synchronized void revoke(String nodeId) {
        peers.remove(nodeId);
        lastSeen.remove(nodeId);
        revoked.add(nodeId);
        save();
    }

    public synchronized boolean isRevoked(String nodeId) {
        return revoked.contains(nodeId);
    }

    public synchronized void clearRevocation(String nodeId) {
        revoked.remove(nodeId);
        save();
    }

    public synchronized List<Peer> peers() {
        return List.copyOf(new ArrayList<>(peers.values()));
    }

    /** True (and remembered) only if the node is trusted and the counter is higher than any seen from it. */
    public synchronized boolean accept(String nodeId, long counter) {
        if (!peers.containsKey(nodeId)) return false;
        long seen = lastSeen.getOrDefault(nodeId, 0L);
        if (counter <= seen) return false;
        lastSeen.put(nodeId, counter);
        save();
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
        for (String r : new java.util.TreeSet<>(revoked)) lines.add("revoked " + r);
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
            Files.move(tmp, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            tmp = null;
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
                } else if (f.length == 2 && f[0].equals("revoked")) {
                    if (!f[1].matches("[0-9a-f]{64}")) throw bad("revoked id");
                    if (!revoked.add(f[1])) throw bad("duplicate revocation");
                } else {
                    throw bad("line");
                }
            }
            for (String id : revoked) if (peers.containsKey(id)) throw bad("peer is also revoked");
        } catch (IllegalArgumentException e) {
            throw new IllegalStateException("trust list " + file + " is corrupt; refusing to continue", e);
        }
    }

    private static IllegalArgumentException bad(String why) {
        return new IllegalArgumentException(why);
    }
}
