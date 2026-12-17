package org.androx.join;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.androx.testing.Check;

public class LanAddressTest {
    private static Map<String, List<String>> ifaces(String... pairs) {
        Map<String, List<String>> m = new LinkedHashMap<>();
        for (int i = 0; i < pairs.length; i += 2) m.computeIfAbsent(pairs[i], k -> new java.util.ArrayList<>()).add(pairs[i + 1]);
        return m;
    }

    public void prefersWifiOverEthernet() {
        Check.equal("192.168.1.20", LanAddress.choose(ifaces("eth0", "10.1.1.1", "wlan0", "192.168.1.20")).orElseThrow());
    }

    public void usesEthernetWhenNoWifi() {
        Check.equal("10.1.1.1", LanAddress.choose(ifaces("eth0", "10.1.1.1")).orElseThrow());
    }

    public void ignoresCellularLoopbackAndPublicAddresses() {
        Check.isTrue(LanAddress.choose(ifaces("rmnet_data0", "10.64.1.2", "lo", "127.0.0.1", "wlan0", "8.8.8.8")).isEmpty(),
                "chose a non-LAN address");
    }

    public void ignoresIpv6AndGarbage() {
        Check.isTrue(LanAddress.choose(ifaces("wlan0", "fe80::1", "wlan0", "not-an-ip", "wlan0", "300.1.1.1")).isEmpty(),
                "accepted bad addresses");
    }

    public void acceptsTheThreePrivateRangesAndRejectsTheEdges() {
        Check.equal("172.16.0.5", LanAddress.choose(ifaces("wlan0", "172.16.0.5")).orElseThrow());
        Check.isTrue(LanAddress.choose(ifaces("wlan0", "172.32.0.5")).isEmpty(), "172.32 is not private");
        Check.isTrue(LanAddress.choose(ifaces("wlan0", "172.15.0.5")).isEmpty(), "172.15 is not private");
        Check.equal("10.0.2.16", LanAddress.choose(ifaces("wlan0", "10.0.2.16")).orElseThrow());
    }
}
