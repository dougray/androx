package org.androx.join;

import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.util.concurrent.ConcurrentHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.androx.identity.NodeIdentity;
import org.androx.node.Fields;
import org.androx.node.NodeBackend;
import org.androx.node.NodeStats;

/**
 * One member of an Androx cluster. Deny by default: it answers only the join
 * handshake and signed messages from nodes it trusts.
 */
public final class ClusterNode {
    private static final byte[] JOIN_PREFIX = (Wire.HEADER + "\nreq\n").getBytes(StandardCharsets.UTF_8);
    private static final byte[] MSG_PREFIX = (SignedMessage.HEADER + "\nmsg\n").getBytes(StandardCharsets.UTF_8);
    private static final String STATUS = "status";
    // Online guessing of a 50-bit code is not the threat; a low limit would only let strangers wipe codes.
    private static final int MAX_PAIRING_ATTEMPTS = 1000;
    private static final Duration PAIRING_TTL = Duration.ofMinutes(2);

    private final String address;
    private final NodeIdentity id;
    private final NodeBackend backend;
    private final Network net;
    private final SecureRandom rng = new SecureRandom();
    private final PairingService pairing;
    private final TrustedNodes trusted;
    private final Clock clock;
    private final AuditLog audit;
    private final JoinResponder responder;
    private final Map<String, Long> sent = new ConcurrentHashMap<>();

    public ClusterNode(String address, NodeIdentity id, NodeBackend backend, Clock clock, Network net) {
        this(address, id, backend, clock, net, null);
    }

    /** With a trust file the node remembers peers, revocations and replay counters across restarts. */
    public ClusterNode(String address, NodeIdentity id, NodeBackend backend, Clock clock, Network net,
            java.nio.file.Path trustFile) {
        Fields.requireToken(address, "address");
        this.clock = clock;
        this.trusted = trustFile == null ? new TrustedNodes() : TrustedNodes.open(trustFile);
        this.id = id;
        this.backend = backend;
        this.net = net;
        this.pairing = new PairingService(clock, PAIRING_TTL, MAX_PAIRING_ATTEMPTS, rng);
        this.audit = new AuditLog(clock);
        this.responder = new JoinResponder(id, pairing, trusted, audit);
        this.address = net.register(address, this::handle);
    }

    /** The address this node is actually reachable at. */
    public String address() {
        return address;
    }

    public String nodeId() {
        return id.nodeId();
    }

    public AuditLog audit() {
        return audit;
    }

    public List<Peer> peers() {
        return trusted.peers();
    }

    public String issuePairingCode() {
        return pairing.issue();
    }

    public void cancelPairingCodes() {
        pairing.cancelAll();
        audit.record("pairing.cancelled", "all live pairing codes cancelled");
    }

    public boolean isRevoked(String nodeId) {
        return trusted.isRevoked(nodeId);
    }

    public void revoke(String nodeId) {
        trusted.revoke(nodeId);
        audit.record("peer.revoked", nodeId);
    }

    /** This node's fingerprint, shown beside the pairing code so the joiner can compare. */
    public String fingerprint() {
        return Fingerprint.of(id.nodeId());
    }

    /**
     * Runs the join with the pairing code but does not trust the responder yet:
     * a person must compare {@link PendingPeer#fingerprint()} with the one on the
     * other phone, then call {@link #confirm} or {@link #decline}. (The responder
     * trusts this node as soon as the code checks out.)
     */
    public PendingPeer joinPending(String peerAddress, String code) {
        Peer p = Joiner.join(id, address, net.connect(peerAddress), peerAddress, code, rng);
        return new PendingPeer(p);
    }

    public void confirm(PendingPeer pending) {
        trusted.trust(pending.peer());
        audit.record("peer.joined", pending.peer().nodeId());
    }

    public void decline(PendingPeer pending) {
        audit.record("peer.declined", pending.peer().nodeId());
    }

    /**
     * Asks a trusted peer (identified by node id; its address is only a routing hint)
     * for its stats with a signed request, and verifies the signed reply. Holds no
     * lock while waiting on the network.
     */
    public NodeStats statusOf(String peerNodeId) {
        Peer peer = trusted.find(peerNodeId)
                .orElseThrow(() -> new IllegalArgumentException("not a trusted peer: " + peerNodeId));
        // Counters follow the clock (and always increase) so a restarted sender is never behind what the
        // receiver has already seen, while a message captured before a restart stays too old to replay.
        long counter = sent.merge(peer.nodeId(), clock.millis(), (prev, now) -> Math.max(prev + 1, now));
        SignedMessage request = SignedMessage.sign(id, SignedMessage.REQUEST, peer.nodeId(), counter,
                STATUS.getBytes(StandardCharsets.UTF_8));
        byte[] replyBytes = net.connect(peer.address()).request(request.encode());
        SignedMessage reply;
        try {
            reply = SignedMessage.decode(replyBytes);
        } catch (IllegalArgumentException e) {
            throw new JoinDeniedException("request denied");
        }
        if (!reply.senderNodeId().equals(peer.nodeId()) || !reply.recipientNodeId().equals(id.nodeId())
                || reply.counter() != counter || !reply.verifies(peer.publicKey(), SignedMessage.RESPONSE)) {
            throw new JoinDeniedException("reply not accepted");
        }
        String[] f = new String(reply.payload(), StandardCharsets.UTF_8).split("\\|", -1);
        try {
            return new NodeStats(Integer.parseInt(f[0]), Long.parseLong(f[1]), Integer.parseInt(f[2]));
        } catch (RuntimeException e) {
            throw new JoinDeniedException("reply not understood");
        }
    }

    /** Entry point for every inbound message. Never throws. */
    public byte[] handle(byte[] message) {
        try {
            if (message != null && startsWith(message, JOIN_PREFIX)) return responder.handle(message);
            if (message != null && startsWith(message, MSG_PREFIX)) return handleSigned(message);
            return deny("unrecognised message");
        } catch (RuntimeException e) {
            return deny("invalid message");
        }
    }

    private byte[] handleSigned(byte[] message) {
        SignedMessage m = SignedMessage.decode(message);
        Optional<Peer> sender = trusted.find(m.senderNodeId());
        if (sender.isEmpty()) return deny("unknown or revoked sender");
        if (!m.recipientNodeId().equals(id.nodeId())) return deny("message for another node");
        if (!m.verifies(sender.get().publicKey(), SignedMessage.REQUEST)) return deny("bad signature");
        if (!new String(m.payload(), StandardCharsets.UTF_8).equals(STATUS)) return deny("unknown request");
        if (!trusted.accept(m.senderNodeId(), m.counter())) return deny("old counter");
        NodeStats s = backend.stats();
        byte[] payload = (s.cpuPercent() + "|" + s.memFreeBytes() + "|" + s.batteryPercent())
                .getBytes(StandardCharsets.UTF_8);
        return SignedMessage.sign(id, SignedMessage.RESPONSE, m.senderNodeId(), m.counter(), payload).encode();
    }

    private byte[] deny(String reason) {
        audit.record("msg.denied", reason);
        return JoinResponder.DENIED.clone();
    }

    private static boolean startsWith(byte[] a, byte[] prefix) {
        if (a.length < prefix.length) return false;
        for (int i = 0; i < prefix.length; i++) if (a[i] != prefix[i]) return false;
        return true;
    }
}
