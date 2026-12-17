// SPDX-License-Identifier: AGPL-3.0-only
// Copyright (C) 2026 dugcanlift
package org.androx.join;

import java.util.HashSet;
import java.util.Set;
import org.androx.identity.NodeIdentity;
import org.androx.testing.Check;

public class FingerprintTest {
    public void formatIsFiveGroupsOfFourUppercaseHex() {
        String f = Fingerprint.of(NodeIdentity.generate().nodeId());
        Check.isTrue(f.matches("([0-9A-F]{4}-){4}[0-9A-F]{4}"), "bad format: " + f);
    }

    public void sameIdSameString() {
        String id = NodeIdentity.generate().nodeId();
        Check.equal(Fingerprint.of(id), Fingerprint.of(id));
    }

    public void knownIdGivesKnownString() {
        Check.equal("0123-4567-89AB-CDEF-0123", Fingerprint.of("0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef"));
    }

    public void differentIdsDifferentStrings() {
        Set<String> seen = new HashSet<>();
        for (int i = 0; i < 200; i++) {
            Check.isTrue(seen.add(Fingerprint.of(NodeIdentity.generate().nodeId())), "collision");
        }
    }

    public void badIdsRejected() {
        Check.throwsIllegalArgument(() -> Fingerprint.of("short"));
        Check.throwsIllegalArgument(() -> Fingerprint.of("zzzzzzzzzzzzzzzzzzzzzzzzzzzz"));
        Check.throwsIllegalArgument(() -> Fingerprint.of(null));
    }
}
