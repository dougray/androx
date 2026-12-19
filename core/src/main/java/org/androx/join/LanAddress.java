// SPDX-License-Identifier: AGPL-3.0-only
// Copyright (C) 2026 dugcanlift
package org.androx.join;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Chooses the address a node should listen on, for the network the user picked ({@link NetworkMode}).
 * Wi-Fi: a private IPv4 address on a wlan/eth/en interface. VPN: a private or shared-range (the 100.64/10 block, used
 * by Tailscale) address on a tun/wg/tailscale interface. Mobile: the same kinds of address on a cellular
 * interface. Public and loopback addresses are never chosen, and a mode never borrows another mode's interface.
 */
public final class LanAddress {
    private static final Pattern IPV4 = Pattern.compile("(\\d{1,3})\\.(\\d{1,3})\\.(\\d{1,3})\\.(\\d{1,3})");
    private static final String[] WIFI_PREFIXES = {"wlan", "eth", "en"};
    private static final String[] VPN_PREFIXES = {"tun", "wg", "tailscale", "utun"};
    private static final String[] MOBILE_PREFIXES = {"rmnet", "ccmni", "pdp", "v4-rmnet", "wwan"};

    private LanAddress() {}

    /**
     * True when a node listening on {@code boundIp} should restart: the chosen network's address appeared,
     * went away or changed. With no address the node belongs on loopback.
     */
    public static boolean needsRebind(String boundIp, Optional<String> current) {
        return !current.orElse("127.0.0.1").equals(boundIp);
    }

    /** Wi-Fi/Ethernet, the default mode. */
    public static Optional<String> choose(Map<String, List<String>> interfaces) {
        return choose(interfaces, NetworkMode.WIFI);
    }

    /** @param interfaces interface name to the addresses on it, in the platform's order */
    public static Optional<String> choose(Map<String, List<String>> interfaces, NetworkMode mode) {
        String[] prefixes = switch (mode) {
            case WIFI -> WIFI_PREFIXES;
            case VPN -> VPN_PREFIXES;
            case MOBILE -> MOBILE_PREFIXES;
        };
        boolean allowShared = mode != NetworkMode.WIFI;
        for (String prefix : prefixes) {
            for (Map.Entry<String, List<String>> e : interfaces.entrySet()) {
                if (!e.getKey().startsWith(prefix)) continue;
                for (String ip : e.getValue()) {
                    if (isPrivateIpv4(ip) || (allowShared && isSharedIpv4(ip))) return Optional.of(ip);
                }
            }
        }
        return Optional.empty();
    }

    /** the 100.64/10 block, the carrier-grade NAT range that Tailscale also uses. */
    static boolean isSharedIpv4(String ip) {
        int[] o = octets(ip);
        return o != null && o[0] == 100 && o[1] >= 64 && o[1] <= 127;
    }

    static boolean isPrivateIpv4(String ip) {
        int[] o = octets(ip);
        if (o == null) return false;
        return o[0] == 10 || (o[0] == 172 && o[1] >= 16 && o[1] <= 31) || (o[0] == 192 && o[1] == 168);
    }

    private static int[] octets(String ip) {
        Matcher m = IPV4.matcher(ip);
        if (!m.matches()) return null;
        int[] o = new int[4];
        for (int i = 0; i < 4; i++) {
            o[i] = Integer.parseInt(m.group(i + 1));
            if (o[i] > 255) return null;
        }
        return o;
    }
}
