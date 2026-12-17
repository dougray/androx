package org.androx.join;

/** Something that answers one request message with one reply message. */
@FunctionalInterface
public interface Endpoint {
    byte[] request(byte[] message);
}
