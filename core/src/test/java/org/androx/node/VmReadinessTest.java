// SPDX-License-Identifier: AGPL-3.0-only
// Copyright (C) 2026 dugcanlift
package org.androx.node;

import java.util.List;
import org.androx.node.VmReadiness.VmFacts;
import org.androx.testing.Check;

public class VmReadinessTest {
    private static VmReadiness of(int sdk, boolean feature, boolean granted, boolean api, int capabilities) {
        return VmReadiness.of(new VmFacts(sdk, feature, granted, api, capabilities));
    }

    public void theFirstThingMissingIsTheThingReported() {
        Check.equal(VmReadiness.UNSUPPORTED, of(36, false, true, true, 3));
        Check.equal(VmReadiness.TOO_OLD, of(35, true, true, true, 3));
        Check.equal(VmReadiness.NEEDS_GRANT, of(36, true, false, false, 0));
        Check.equal(VmReadiness.API_BLOCKED, of(36, true, true, false, 0));
        Check.equal(VmReadiness.UNSUPPORTED, of(36, true, true, true, 0));
        Check.equal(VmReadiness.READY, of(36, true, true, true, 2));
    }

    public void everyMessageExceptReadySaysWorkloadsAreSimulated() {
        for (VmReadiness r : VmReadiness.values()) {
            Check.equal(r != VmReadiness.READY, r.message().toLowerCase().contains("simulated"));
        }
    }

    public void theGrantCommandNamesOnlyThisApp() {
        Check.equal(List.of("adb shell pm grant org.androx.app android.permission.MANAGE_VIRTUAL_MACHINE"),
                VmReadiness.grantCommands("org.androx.app"));
        Check.throwsIllegalArgument(() -> VmReadiness.grantCommands("org.androx.app; reboot"));
    }
}
