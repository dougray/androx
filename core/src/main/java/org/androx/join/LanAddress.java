// SPDX-License-Identifier: AGPL-3.0-only
// Copyright (C) 2026 dugcanlift
package org.androx.join;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Chooses the address a node should listen on: a private IPv4 address on a
 * Wi-Fi or Ethernet interface. Cellular, loopback and public addresses are never
 * chosen, so a node does not listen on the mobile network by default.
 */
public final class LanAddress {
    private static final Pattern IPV4 = Pattern.compile("(\\d{1,3})\\.(\\d{1,3})\\.(\\d{1,3})\\.(\\d{1,3})");
    private static final String[] PREFERRED_INTERFACE_PREFIXES = {"wlan", "eth", "en"};

    private LanAddress() {}

    /** @param interfaces interface name to the addresses on it, in the platform's order */
    public static Optional<String> choose(Map<String, List<String>> interfaces) {
        for (String prefix : PREFERRED_INTERFACE_PREFIXES) {
            for (Map.Entry<String, List<String>> e : interfaces.entrySet()) {
                if (!e.getKey().startsWith(prefix)) continue;
                for (String ip : e.getValue()) {
                    if (isPrivateIpv4(ip)) return Optional.of(ip);
                }
            }
        }
        return Optional.empty();
    }

    static boolean isPrivateIpv4(String ip) {
        Matcher m = IPV4.matcher(ip);
        if (!m.matches()) return false;
        int[] o = new int[4];
        for (int i = 0; i < 4; i++) {
            o[i] = Integer.parseInt(m.group(i + 1));
            if (o[i] > 255) return false;
        }
        return o[0] == 10 || (o[0] == 172 && o[1] >= 16 && o[1] <= 31) || (o[0] == 192 && o[1] == 168);
    }
}
