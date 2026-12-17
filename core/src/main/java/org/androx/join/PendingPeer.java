package org.androx.join;

/** A node that passed the pairing code check but is not trusted until a person confirms its fingerprint. */
public record PendingPeer(Peer peer) {
    public String fingerprint() {
        return Fingerprint.of(peer.nodeId());
    }
}
