package org.androx.app;

import org.androx.testing.Check;

public class SelfTestJvmTest {
    public void selfTestPassesOnTheJvm() {
        Check.equal("PASS", SelfTest.run());
    }
}
