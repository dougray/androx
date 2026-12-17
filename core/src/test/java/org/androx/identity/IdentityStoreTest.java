// SPDX-License-Identifier: AGPL-3.0-only
// Copyright (C) 2026 dugcanlift
package org.androx.identity;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.androx.testing.Check;

public class IdentityStoreTest {
    public void createsThenReloadsSameNodeId() throws IOException {
        Path f = Files.createTempDirectory("androx-store").resolve("node.id");
        String first = new IdentityStore(f).loadOrCreate().nodeId();
        Check.equal(first, new IdentityStore(f).loadOrCreate().nodeId());
    }

    public void corruptFileThrowsAndIsNotOverwritten() throws IOException {
        Path f = Files.createTempFile("androx-store", ".id");
        Files.writeString(f, "garbage");
        Check.throwsIllegalState(() -> new IdentityStore(f).loadOrCreate());
        Check.equal("garbage", Files.readString(f));
    }

    public void missingParentFolderCreated() throws IOException {
        Path f = Files.createTempDirectory("androx-store").resolve("a").resolve("b").resolve("node.id");
        new IdentityStore(f).loadOrCreate();
        Check.isTrue(Files.exists(f), "identity file not created");
    }

    public void truncatedFileIsTreatedAsCorruptNotRegenerated() throws IOException {
        Path f = Files.createTempDirectory("androx-store").resolve("node.id");
        new IdentityStore(f).loadOrCreate();
        String text = Files.readString(f);
        Files.writeString(f, text.substring(0, text.length() / 2));
        Check.throwsIllegalState(() -> new IdentityStore(f).loadOrCreate());
        Check.equal(text.substring(0, text.length() / 2), Files.readString(f));
    }
}
