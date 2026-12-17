package org.androx.join;

import java.nio.charset.StandardCharsets;
import java.util.List;
import org.androx.node.Fields;

/** What a new node sends to join: its key, a nonce, where to reach it, a code proof and its signature. */
public record JoinRequest(byte[] publicKey, byte[] nonce, String address, byte[] proof, byte[] signature) {
    private static final int MAX_ADDRESS = 128;

    public JoinRequest {
        Fields.requireToken(address, "address");
        if (address.length() > MAX_ADDRESS) throw new IllegalArgumentException("address too long");
        publicKey = publicKey.clone();
        nonce = nonce.clone();
        proof = proof.clone();
        signature = signature.clone();
    }

    /** The bytes the joiner signs: every field except the signature itself. */
    public byte[] signedBytes() {
        return Wire.frame("androx-join-req-v1", publicKey, nonce, address.getBytes(StandardCharsets.UTF_8), proof);
    }

    public byte[] encode() {
        return Wire.message("req", Wire.b64(publicKey), Wire.b64(nonce), address, Wire.b64(proof), Wire.b64(signature));
    }

    public static JoinRequest decode(byte[] msg) {
        List<String> f = Wire.parse(msg, "req", 5);
        return new JoinRequest(Wire.unb64(f.get(0)), Wire.unb64(f.get(1)), f.get(2),
                Wire.unb64(f.get(3)), Wire.unb64(f.get(4)));
    }
}
