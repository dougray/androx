// SPDX-License-Identifier: AGPL-3.0-only
// Copyright (C) 2026 dugcanlift
package org.androx.node;

import org.androx.testing.Check;

public class AvfSupportTest {
    public void aPhoneWithoutTheFeatureIsReportedAsUnsupported() {
        Check.equal(AvfSupport.UNSUPPORTED, AvfSupport.of(36, false));
        Check.equal(AvfSupport.UNSUPPORTED, AvfSupport.of(33, false));
    }

    public void theFeatureNeedsAndroidSixteenForRealLinux() {
        Check.equal(AvfSupport.TOO_OLD, AvfSupport.of(35, true));
        Check.equal(AvfSupport.HARDWARE_READY, AvfSupport.of(36, true));
    }

    public void theMessagesNeverClaimThatRealVmsWork() {
        for (AvfSupport s : AvfSupport.values()) {
            Check.isTrue(!s.message().isBlank(), "empty message");
            Check.isTrue(s.message().toLowerCase().contains("simulated"), s + " must say workloads are simulated");
        }
    }
}
