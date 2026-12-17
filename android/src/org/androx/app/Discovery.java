// SPDX-License-Identifier: AGPL-3.0-only
// Copyright (C) 2026 dugcanlift
package org.androx.app;

import android.content.Context;
import android.net.nsd.NsdManager;
import android.net.nsd.NsdServiceInfo;
import android.util.Log;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Finds other Androx nodes on the local network (mDNS service type _androx._tcp).
 * The advertisement carries only a random service name and the port: no node id,
 * no fingerprint, no secrets. A found address is a hint; pairing proves who is there.
 */
final class Discovery {
    /** A node seen on the network. */
    record Found(String serviceName, String address, boolean self) {}

    private static final String TAG = "androx-discovery";
    private static final String TYPE = "_androx._tcp.";

    private final NsdManager nsd;
    private final String ownName = "androx-" + Long.toHexString(new SecureRandom().nextLong() & 0xFFFFFFFFL);
    private final Map<String, Found> found = new ConcurrentHashMap<>();
    private NsdManager.RegistrationListener registration;
    private NsdManager.DiscoveryListener discovery;

    Discovery(Context context) {
        this.nsd = (NsdManager) context.getApplicationContext().getSystemService(Context.NSD_SERVICE);
    }

    void start(int port) {
        NsdServiceInfo info = new NsdServiceInfo();
        info.setServiceName(ownName);
        info.setServiceType(TYPE);
        info.setPort(port);
        registration = new NsdManager.RegistrationListener() {
            @Override public void onServiceRegistered(NsdServiceInfo i) { Log.i(TAG, "registered " + i.getServiceName()); }
            @Override public void onRegistrationFailed(NsdServiceInfo i, int code) { Log.e(TAG, "registration failed " + code); }
            @Override public void onServiceUnregistered(NsdServiceInfo i) { Log.i(TAG, "unregistered"); }
            @Override public void onUnregistrationFailed(NsdServiceInfo i, int code) { Log.w(TAG, "unregister failed " + code); }
        };
        nsd.registerService(info, NsdManager.PROTOCOL_DNS_SD, registration);

        discovery = new NsdManager.DiscoveryListener() {
            @Override public void onDiscoveryStarted(String t) { Log.i(TAG, "discovery started"); }
            @Override public void onStartDiscoveryFailed(String t, int code) { Log.e(TAG, "discovery failed " + code); }
            @Override public void onStopDiscoveryFailed(String t, int code) { Log.w(TAG, "stop discovery failed " + code); }
            @Override public void onDiscoveryStopped(String t) { Log.i(TAG, "discovery stopped"); }
            @Override public void onServiceLost(NsdServiceInfo i) { found.remove(i.getServiceName()); }

            @Override
            public void onServiceFound(NsdServiceInfo i) {
                nsd.resolveService(i, new NsdManager.ResolveListener() {
                    @Override public void onResolveFailed(NsdServiceInfo r, int code) { Log.w(TAG, "resolve failed " + code); }

                    @Override
                    public void onServiceResolved(NsdServiceInfo r) {
                        // Nodes listen on IPv4 only; scoped IPv6 results would not be valid peer addresses.
                        if (r.getHost() == null || r.getHost().getHostAddress().indexOf(':') >= 0) return;
                        String addr = r.getHost().getHostAddress() + ":" + r.getPort();
                        boolean self = r.getServiceName().equals(ownName);
                        found.put(r.getServiceName(), new Found(r.getServiceName(), addr, self));
                        Log.i(TAG, "resolved " + addr + (self ? " (this phone)" : ""));
                    }
                });
            }
        };
        nsd.discoverServices(TYPE, NsdManager.PROTOCOL_DNS_SD, discovery);
    }

    void stop() {
        try { if (discovery != null) nsd.stopServiceDiscovery(discovery); } catch (IllegalArgumentException e) { Log.w(TAG, "discovery not running"); }
        try { if (registration != null) nsd.unregisterService(registration); } catch (IllegalArgumentException e) { Log.w(TAG, "not registered"); }
        discovery = null;
        registration = null;
        found.clear();
    }

    List<Found> found() {
        return new ArrayList<>(found.values());
    }
}
