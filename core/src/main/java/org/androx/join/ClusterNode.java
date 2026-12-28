// SPDX-License-Identifier: AGPL-3.0-only
// Copyright (C) 2026 dugcanlift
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
import org.androx.node.Workload;
import org.androx.node.WorkloadState;

/**
 * One member of an Androx cluster. Deny by default: it answers only the join
 * handshake and signed messages from nodes it trusts.
 */
public final class ClusterNode {
    private static final byte[] JOIN_PREFIX = (Wire.HEADER + "\nreq\n").getBytes(StandardCharsets.UTF_8);
    private static final byte[] MSG_PREFIX = (SignedMessage.HEADER + "\nmsg\n").getBytes(StandardCharsets.UTF_8);
    private static final String STATUS = "status";
    private static final java.util.Set<String> COMMANDS = java.util.Set.of(STATUS, "workloads", "start", "stop");
    // One reply must fit in a 4096-byte frame with the signature and header around it.
    private static final int MAX_LIST_BYTES = 1800;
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
    private volatile boolean remoteStartAllowed;
    private final JoinResponder responder;
    private final Map<String, Long> sent = new ConcurrentHashMap<>();
    private final Map<String, Object> peerLocks = new ConcurrentHashMap<>();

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
        this.remoteStartAllowed = backend.peersMayStartByDefault(); // before the listener opens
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

    /** Retires this node object (the network is closed by its owner): it can no longer change the trust file. */
    public void close() {
        trusted.close();
    }

    /** Whether trusted peers may start workloads here. They can always list and stop them. */
    public void setRemoteStartAllowed(boolean allowed) {
        remoteStartAllowed = allowed;
    }

    public AuditLog audit() {
        return audit;
    }

    /**
     * The node id a connection to this address must prove (used to pin TLS), or null if no trusted peer lives
     * there (first pairing). Revoked peers are no longer peers, so they are not pinned either.
     */
    public String pinnedNodeId(String peerAddress) {
        for (Peer p : trusted.peers()) {
            if (p.address().equals(peerAddress)) return p.nodeId();
        }
        return null;
    }

    public List<Peer> peers() {
        return trusted.peers();
    }

    public String issuePairingCode() {
        String code = pairing.issue();
        audit.record("pairing.issued", "a pairing code was issued"); // never the code itself
        return code;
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
        String body = ask(peerNodeId, STATUS);
        String[] f = body.split("\\|", -1);
        try {
            return new NodeStats(Integer.parseInt(f[0]), Long.parseLong(f[1]), Integer.parseInt(f[2]));
        } catch (RuntimeException e) {
            throw new JoinDeniedException("reply not understood");
        }
    }

    /** This node's own stats (used when the web UI asks about this node). */
    public NodeStats localStats() {
        return backend.stats();
    }

    public List<Workload> localWorkloads() {
        return backend.list();
    }

    /** The workloads on a node: this one (by its own id) or a trusted peer. */
    public WorkloadList workloadsOf(String nodeId) {
        if (nodeId.equals(id.nodeId())) return fit(backend.list());
        String body = ask(nodeId, "workloads");
        String[] lines = body.split("\n", -1);
        try {
            int total = Integer.parseInt(lines[0]);
            List<Workload> items = new java.util.ArrayList<>();
            for (int i = 1; i < lines.length; i++) if (!lines[i].isEmpty()) items.add(parseWorkload(lines[i]));
            return new WorkloadList(items, total);
        } catch (RuntimeException e) {
            throw new JoinDeniedException("reply not understood");
        }
    }

    /** Starts a workload on a node: this one or a trusted peer. Throws what the backend throws. */
    public Workload startOn(String nodeId, String name, String image, long memBytes) {
        checkNewWorkload(name, image, memBytes);
        if (nodeId.equals(id.nodeId())) {
            Workload w = backend.start(name, image, memBytes);
            audit.record("workload.started", w.id() + " " + name);
            return w;
        }
        audit.record("cmd.sent", "start " + name + " on " + nodeId);
        try {
            return parseWorkload(ask(nodeId, "start|" + name + "|" + image + "|" + memBytes));
        } catch (RuntimeException e) {
            if (e instanceof IllegalStateException || e instanceof IllegalArgumentException || e instanceof JoinDeniedException) throw e;
            throw new JoinDeniedException("reply not understood");
        }
    }

    public void stopOn(String nodeId, String workloadId) {
        Fields.requireToken(workloadId, "workload id");
        if (nodeId.equals(id.nodeId())) {
            backend.stop(workloadId);
            audit.record("workload.stopped", workloadId);
            return;
        }
        audit.record("cmd.sent", "stop " + workloadId + " on " + nodeId);
        ask(nodeId, "stop|" + workloadId);
    }

    private static void checkNewWorkload(String name, String image, long memBytes) {
        Fields.requireText(name, "workload name");
        Fields.requireText(image, "workload image");
        if (name.length() > 64 || image.length() > 128) throw new IllegalArgumentException("name or image too long");
        if (memBytes <= 0) throw new IllegalArgumentException("memBytes must be positive");
    }

    /** One signed request and its verified signed reply; the body of an "ok" reply, or the error as an exception. */
    private String ask(String peerNodeId, String payload) {
        Peer peer = trusted.find(peerNodeId)
                .orElseThrow(() -> new IllegalArgumentException("not a trusted peer: " + peerNodeId));
        // One request at a time per peer, so counters reach it in the order they were chosen (the peer accepts only
        // increasing counters). The lock is per target and the target's handler never asks us back under it.
        SignedMessage reply;
        long counter;
        synchronized (peerLocks.computeIfAbsent(peer.nodeId(), k -> new Object())) {
            // Counters follow the clock (and always increase) so a restarted sender is never behind what the
            // receiver has already seen, while a message captured before a restart stays too old to replay.
            counter = sent.merge(peer.nodeId(), clock.millis(), (prev, now) -> Math.max(prev + 1, now));
            SignedMessage request = SignedMessage.sign(id, SignedMessage.REQUEST, peer.nodeId(), counter,
                    payload.getBytes(StandardCharsets.UTF_8));
            byte[] replyBytes = net.connect(peer.address()).request(request.encode());
            try {
                reply = SignedMessage.decode(replyBytes);
            } catch (IllegalArgumentException e) {
                throw new JoinDeniedException("request denied");
            }
            if (!reply.senderNodeId().equals(peer.nodeId()) || !reply.recipientNodeId().equals(id.nodeId())
                    || reply.counter() != counter || !reply.verifies(peer.publicKey(), SignedMessage.RESPONSE)) {
                throw new JoinDeniedException("reply not accepted");
            }
        }
        String text = new String(reply.payload(), StandardCharsets.UTF_8);
        if (text.startsWith("ok\n")) return text.substring(3);
        if (text.startsWith("bad-arg\n")) throw new IllegalArgumentException(text.substring(8));
        if (text.startsWith("bad-state\n")) throw new IllegalStateException(text.substring(10));
        throw new JoinDeniedException("reply not understood");
    }

    private static Workload parseWorkload(String line) {
        String[] f = line.split("\\|", -1);
        if (f.length != 5) throw new IllegalArgumentException("bad workload");
        Fields.requireToken(f[0], "workload id");
        Fields.requireText(f[1], "workload name");
        Fields.requireText(f[2], "workload image");
        return new Workload(f[0], f[1], f[2], Long.parseLong(f[3]), WorkloadState.valueOf(f[4]));
    }

    private static String encode(Workload w) {
        return w.id() + "|" + w.name() + "|" + w.image() + "|" + w.memBytes() + "|" + w.state();
    }

    /** As many workloads as fit in one frame, plus the true total. */
    private static WorkloadList fit(List<Workload> all) {
        List<Workload> out = new java.util.ArrayList<>();
        int bytes = 16;
        for (Workload w : all) {
            bytes += encode(w).getBytes(StandardCharsets.UTF_8).length + 1;
            if (bytes > MAX_LIST_BYTES) break;
            out.add(w);
        }
        return new WorkloadList(out, all.size());
    }

    private static String safe(String message) {
        String m = message == null ? "refused" : message.replaceAll("[^\\x20-\\x7E]", "?");
        return m.length() > 200 ? m.substring(0, 200) : m;
    }

    /** Runs one verified, fresh command from a trusted peer; returns the reply payload. */
    private String execute(String sender, String payload) {
        try {
            String[] f = payload.split("\\|", -1);
            switch (f[0]) {
                case STATUS: {
                    NodeStats s = backend.stats();
                    return "ok\n" + s.cpuPercent() + "|" + s.memFreeBytes() + "|" + s.batteryPercent();
                }
                case "workloads": {
                    WorkloadList l = fit(backend.list());
                    StringBuilder sb = new StringBuilder("ok\n").append(l.total());
                    for (Workload w : l.items()) sb.append('\n').append(encode(w));
                    return sb.toString();
                }
                case "start": {
                    if (!remoteStartAllowed) {
                        audit.record("cmd.refused", "start from " + sender);
                        throw new IllegalStateException("this node does not let peers start workloads");
                    }
                    if (f.length != 4) throw new IllegalArgumentException("malformed start");
                    long mem = Long.parseLong(f[3]);
                    checkNewWorkload(f[1], f[2], mem);
                    Workload w = backend.start(f[1], f[2], mem);
                    audit.record("cmd.start", w.id() + " " + f[1] + " from " + sender);
                    return "ok\n" + encode(w);
                }
                case "stop": {
                    if (f.length != 2) throw new IllegalArgumentException("malformed stop");
                    Fields.requireToken(f[1], "workload id");
                    backend.stop(f[1]);
                    audit.record("cmd.stop", f[1] + " from " + sender);
                    return "ok\n";
                }
                default:
                    throw new IllegalArgumentException("unknown request");
            }
        } catch (IllegalStateException e) {
            return "bad-state\n" + safe(e.getMessage());
        } catch (RuntimeException e) {
            return "bad-arg\n" + safe(e.getMessage());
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
        String request = new String(m.payload(), StandardCharsets.UTF_8);
        if (!COMMANDS.contains(request.split("\\|", -1)[0])) return deny("unknown request");
        if (!trusted.accept(m.senderNodeId(), m.counter())) return deny("old counter");
        String reply = execute(m.senderNodeId(), request);
        return SignedMessage.sign(id, SignedMessage.RESPONSE, m.senderNodeId(), m.counter(),
                reply.getBytes(StandardCharsets.UTF_8)).encode();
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
