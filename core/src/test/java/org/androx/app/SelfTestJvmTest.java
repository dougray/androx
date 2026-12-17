// SPDX-License-Identifier: AGPL-3.0-only
// Copyright (C) 2026 dugcanlift
package org.androx.app;

import org.androx.testing.Check;

public class SelfTestJvmTest {
    public void selfTestPassesOnTheJvm() {
        Check.equal("PASS", SelfTest.run());
    }
}
