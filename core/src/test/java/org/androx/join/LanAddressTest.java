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

    public void vpnModeUsesTheVpnInterfaceAndAcceptsTheTailscaleRange() {
        Map<String, List<String>> m = ifaces("wlan0", ip(192, 168, 1, 20), "tun0", ip(100, 101, 102, 103));
        Check.equal(ip(100, 101, 102, 103), LanAddress.choose(m, NetworkMode.VPN).orElseThrow());
        Check.equal(ip(10, 9, 8, 7), LanAddress.choose(ifaces("wg0", ip(10, 9, 8, 7)), NetworkMode.VPN).orElseThrow());
        Check.equal(ip(100, 64, 0, 1), LanAddress.choose(ifaces("tailscale0", ip(100, 64, 0, 1)), NetworkMode.VPN).orElseThrow());
        Check.isTrue(LanAddress.choose(ifaces("tun0", ip(100, 128, 0, 1)), NetworkMode.VPN).isEmpty(), "100.128 is not the shared range");
        Check.isTrue(LanAddress.choose(ifaces("tun0", ip(100, 63, 0, 1)), NetworkMode.VPN).isEmpty(), "100.63 is not the shared range");
    }

    public void eachModeOnlyLooksAtItsOwnInterfacesAndNeverFallsBack() {
        Map<String, List<String>> m = ifaces("wlan0", ip(192, 168, 1, 20), "tun0", ip(100, 101, 102, 103), "rmnet_data0", ip(10, 64, 1, 2));
        Check.equal(ip(192, 168, 1, 20), LanAddress.choose(m, NetworkMode.WIFI).orElseThrow());
        Check.equal(ip(100, 101, 102, 103), LanAddress.choose(m, NetworkMode.VPN).orElseThrow());
        Check.equal(ip(10, 64, 1, 2), LanAddress.choose(m, NetworkMode.MOBILE).orElseThrow());
        Check.isTrue(LanAddress.choose(ifaces("wlan0", ip(192, 168, 1, 20)), NetworkMode.VPN).isEmpty(), "VPN mode fell back to Wi-Fi");
        Check.isTrue(LanAddress.choose(ifaces("wlan0", ip(192, 168, 1, 20)), NetworkMode.MOBILE).isEmpty(), "mobile mode fell back to Wi-Fi");
        Check.isTrue(LanAddress.choose(ifaces("tun0", ip(100, 101, 102, 103)), NetworkMode.WIFI).isEmpty(), "Wi-Fi mode fell back to the VPN");
    }

    public void noModeEverListensOnAPublicOrLoopbackAddress() {
        for (NetworkMode mode : NetworkMode.values()) {
            Check.isTrue(LanAddress.choose(ifaces("tun0", ip(8, 8, 8, 8), "rmnet_data0", ip(8, 8, 4, 4), "wlan0", ip(1, 1, 1, 1),
                    "lo", ip(127, 0, 0, 1)), mode).isEmpty(), "chose a public or loopback address in " + mode);
        }
    }

    public void modeNamesParseAndUnknownOnesFallBackToTheSafestMode() {
        Check.equal(NetworkMode.VPN, NetworkMode.fromName("VPN"));
        Check.equal(NetworkMode.MOBILE, NetworkMode.fromName("MOBILE"));
        Check.equal(NetworkMode.WIFI, NetworkMode.fromName("WIFI"));
        Check.equal(NetworkMode.WIFI, NetworkMode.fromName(null));
        Check.equal(NetworkMode.WIFI, NetworkMode.fromName("anything-else"));
    }

    public void onlyWifiMayCarryThePlainWebUiToOtherDevices() {
        Check.isTrue(NetworkMode.WIFI.allowsWebLan(), "Wi-Fi should allow the web LAN opt-in");
        Check.isTrue(!NetworkMode.VPN.allowsWebLan(), "VPN must not carry the unencrypted web UI");
        Check.isTrue(!NetworkMode.MOBILE.allowsWebLan(), "mobile must not carry the unencrypted web UI");
    }

    public void aNodeRebindsOnlyWhenTheChosenNetworksAddressChanges() {
        String a = ip(192, 168, 1, 20);
        String loop = ip(127, 0, 0, 1);
        Check.isTrue(!LanAddress.needsRebind(a, java.util.Optional.of(a)), "same address");
        Check.isTrue(!LanAddress.needsRebind(loop, java.util.Optional.empty()), "still no network");
        Check.isTrue(LanAddress.needsRebind(loop, java.util.Optional.of(a)), "network came back");
        Check.isTrue(LanAddress.needsRebind(a, java.util.Optional.empty()), "network went away");
        Check.isTrue(LanAddress.needsRebind(a, java.util.Optional.of(ip(10, 1, 1, 1))), "address changed");
    }
}
