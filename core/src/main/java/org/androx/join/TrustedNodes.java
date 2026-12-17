package org.androx.join;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;

/** The nodes this node trusts, plus ids that are banned until an admin clears them. */
public final class TrustedNodes {
    private final TreeMap<String, Peer> peers = new TreeMap<>();
    private final Set<String> revoked = new HashSet<>();

    public synchronized void trust(Peer p) {
        if (revoked.contains(p.nodeId())) throw new IllegalStateException("node is revoked: " + p.nodeId());
        peers.put(p.nodeId(), p);
    }

    public synchronized Optional<Peer> find(String nodeId) {
        return Optional.ofNullable(peers.get(nodeId));
    }

    public synchronized void revoke(String nodeId) {
        peers.remove(nodeId);
        revoked.add(nodeId);
    }

    public synchronized boolean isRevoked(String nodeId) {
        return revoked.contains(nodeId);
    }

    public synchronized void clearRevocation(String nodeId) {
        revoked.remove(nodeId);
    }

    public synchronized List<Peer> peers() {
        return List.copyOf(new ArrayList<>(peers.values()));
    }
}
