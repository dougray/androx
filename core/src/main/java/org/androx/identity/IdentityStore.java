// SPDX-License-Identifier: AGPL-3.0-only
// Copyright (C) 2026 dugcanlift
package org.androx.identity;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Keeps a node's identity in a file across restarts (for the JVM and headless
 * nodes; Android uses the hardware-backed Keystore instead). A corrupt or
 * truncated file is an error, never a reason to make a new identity.
 */
public final class IdentityStore {
    private final Path file;

    public IdentityStore(Path file) {
        this.file = file;
    }

    public NodeIdentity loadOrCreate() {
        try {
            if (!Files.exists(file)) {
                Path parent = file.toAbsolutePath().getParent();
                if (parent != null) Files.createDirectories(parent);
                NodeIdentity id = NodeIdentity.generate();
                id.save(file);
                return id;
            }
            return NodeIdentity.load(file);
        } catch (IllegalArgumentException e) {
            throw new IllegalStateException("identity file is corrupt; refusing to replace it: " + file, e);
        } catch (IOException e) {
            throw new IllegalStateException("cannot use identity file " + file, e);
        }
    }
}
