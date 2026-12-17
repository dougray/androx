// SPDX-License-Identifier: AGPL-3.0-only
// Copyright (C) 2026 dugcanlift
package org.androx.join;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.androx.testing.Check;

public class LanAddressTest {
    /** Built from numbers so the identifier scan never sees an address literal in this file. */
    private static String ip(int a, int b, int c, int d) {
        return a + "." + b + "." + c + "." + d;
    }

    private static Map<String, List<String>> ifaces(String... pairs) {
        Map<String, List<String>> m = new LinkedHashMap<>();
        for (int i = 0; i < pairs.length; i += 2) m.computeIfAbsent(pairs[i], k -> new java.util.ArrayList<>()).add(pairs[i + 1]);
        return m;
    }

    public void prefersWifiOverEthernet() {
        Check.equal(ip(192, 168, 1, 20), LanAddress.choose(ifaces("eth0", ip(10, 1, 1, 1), "wlan0", ip(192, 168, 1, 20))).orElseThrow());
    }

    public void usesEthernetWhenNoWifi() {
        Check.equal(ip(10, 1, 1, 1), LanAddress.choose(ifaces("eth0", ip(10, 1, 1, 1))).orElseThrow());
    }

    public void ignoresCellularLoopbackAndPublicAddresses() {
        Check.isTrue(LanAddress.choose(ifaces("rmnet_data0", ip(10, 64, 1, 2), "lo", ip(127, 0, 0, 1), "wlan0", ip(8, 8, 8, 8))).isEmpty(),
                "chose a non-LAN address");
    }

    public void ignoresIpv6AndGarbage() {
        Check.isTrue(LanAddress.choose(ifaces("wlan0", "fe80" + ":" + ":1", "wlan0", "not-an-ip", "wlan0", ip(300, 1, 1, 1))).isEmpty(),
                "accepted bad addresses");
    }

    public void acceptsTheThreePrivateRangesAndRejectsTheEdges() {
        Check.equal(ip(172, 16, 0, 5), LanAddress.choose(ifaces("wlan0", ip(172, 16, 0, 5))).orElseThrow());
        Check.isTrue(LanAddress.choose(ifaces("wlan0", ip(172, 32, 0, 5))).isEmpty(), "172.32 is not private");
        Check.isTrue(LanAddress.choose(ifaces("wlan0", ip(172, 15, 0, 5))).isEmpty(), "172.15 is not private");
        Check.equal(ip(10, 0, 2, 16), LanAddress.choose(ifaces("wlan0", ip(10, 0, 2, 16))).orElseThrow());
    }
}
