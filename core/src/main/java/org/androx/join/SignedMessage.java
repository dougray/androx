// SPDX-License-Identifier: AGPL-3.0-only
// Copyright (C) 2026 dugcanlift
package org.androx.join;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.androx.identity.NodeIdentity;

/**
 * A message between paired nodes: signed by the sender, addressed to one
 * recipient, with a counter so old messages cannot be replayed.
 */
public record SignedMessage(String senderNodeId, String recipientNodeId, long counter, byte[] payload,
                            byte[] signature) {
    public static final String REQUEST = "androx-msg-v1";
    public static final String RESPONSE = "androx-rsp-v1";
    static final String HEADER = "androx-msg v1";

    public SignedMessage {
        org.androx.node.Fields.requireToken(senderNodeId, "sender id");
        org.androx.node.Fields.requireToken(recipientNodeId, "recipient id");
        payload = payload.clone();
        signature = signature.clone();
    }

    public static SignedMessage sign(NodeIdentity from, String domain, String recipientNodeId, long counter,
                                     byte[] payload) {
        byte[] sig = from.sign(signedBytes(domain, from.nodeId(), recipientNodeId, counter, payload));
        return new SignedMessage(from.nodeId(), recipientNodeId, counter, payload, sig);
    }

    public boolean verifies(byte[] senderPublicKey, String domain) {
        return NodeIdentity.verify(senderPublicKey,
                signedBytes(domain, senderNodeId, recipientNodeId, counter, payload), signature);
    }

    private static byte[] signedBytes(String domain, String sender, String recipient, long counter, byte[] payload) {
        return Wire.frame(domain, sender.getBytes(StandardCharsets.UTF_8), recipient.getBytes(StandardCharsets.UTF_8),
                ByteBuffer.allocate(8).putLong(counter).array(), payload);
    }

    public byte[] encode() {
        return Wire.messageWith(HEADER, "msg", senderNodeId, recipientNodeId, Long.toString(counter),
                Wire.b64(payload, Wire.MAX_PAYLOAD_FIELD), Wire.b64(signature));
    }

    public static SignedMessage decode(byte[] msg) {
        List<String> f = Wire.parseWith(HEADER, msg, "msg", 5);
        if (!f.get(2).matches("0|[1-9][0-9]{0,17}")) throw new IllegalArgumentException("bad counter");
        return new SignedMessage(f.get(0), f.get(1), Long.parseLong(f.get(2)), Wire.unb64(f.get(3), Wire.MAX_PAYLOAD_FIELD),
                Wire.unb64(f.get(4)));
    }
}
