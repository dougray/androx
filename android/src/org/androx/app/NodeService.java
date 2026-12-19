// SPDX-License-Identifier: AGPL-3.0-only
// Copyright (C) 2026 dugcanlift
package org.androx.app;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.os.IBinder;
import android.util.Log;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.time.Clock;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.androx.identity.NodeIdentity;
import org.androx.join.ClusterNode;
import org.androx.join.LanAddress;
import org.androx.join.TcpNetwork;
import org.androx.web.LoginCodes;
import org.androx.web.MiniHttp;
import org.androx.web.Sessions;
import org.androx.web.StatsHistory;
import org.androx.web.StatsSampler;
import org.androx.web.WebApi;

/** Runs this phone's Androx node: identity from the Keystore, TCP listener on the Wi-Fi/LAN address only. */
public class NodeService extends Service {
    private static final String TAG = "androx-node";
    private static final String CHANNEL = "androx-node";
    private static final int DEFAULT_PORT = 8443;

    private static final Object LOCK = new Object();
    private static ClusterNode node;
    private static TcpNetwork network;
    private static LoginCodes loginCodes;
    private static StatsSampler sampler;
    private static MiniHttp webLocal;
    private static MiniHttp webLan;
    private static String webLanAddress;
    static final String PREF_WEB_LAN = "web_lan";
    static final String PREF_NET_MODE = "net_mode";
    private static volatile String startError;
    private static final long REBIND_CHECK_MILLIS = 15_000;
    private final android.os.Handler main = new android.os.Handler(android.os.Looper.getMainLooper());
    private String boundIp;
    private final org.androx.join.RebindDebouncer debouncer = new org.androx.join.RebindDebouncer();
    private org.androx.join.NetworkMode boundMode;

    /** If the chosen network's address appeared, vanished or changed, restart the node on it. Never another network. */
    private final Runnable rebindCheck = new Runnable() {
        @Override
        public void run() {
            synchronized (LOCK) {
                Map<String, List<String>> ifaces = lanInterfaces();
                // an empty map means the listing itself failed (there is always a loopback): no information, do nothing
                if (node != null && !ifaces.isEmpty() && debouncer.observe(boundIp, LanAddress.choose(ifaces, boundMode))) {
                    Log.i(TAG, "network address changed; restarting the node");
                    closeNode();
                    startNode();
                }
            }
            main.postDelayed(this, REBIND_CHECK_MILLIS);
        }
    };

    /** Why the node could not start, for the screen (null when it started or has not tried). */
    static String startError() {
        return startError;
    }
    private static final int WEB_PORT = 8080;

    /** The running node, or null if the service is not running. */
    public static ClusterNode node() {
        synchronized (LOCK) {
            return node;
        }
    }

    /** Codes for logging in to the web UI, or null if the node is not running. */
    static LoginCodes loginCodes() {
        synchronized (LOCK) {
            return loginCodes;
        }
    }

    /** The loopback URL of the web UI, or null. */
    static String webUrl() {
        synchronized (LOCK) {
            return webLocal == null ? null : "http://127.0.0.1:" + webLocal.port();
        }
    }

    /** The LAN URL of the web UI if the user allowed other devices, else null. */
    static String webLanUrl() {
        synchronized (LOCK) {
            return webLan == null ? null : "http://" + webLanAddress + ":" + webLan.port();
        }
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        NotificationManager nm = getSystemService(NotificationManager.class);
        nm.createNotificationChannel(new NotificationChannel(CHANNEL, "Androx node", NotificationManager.IMPORTANCE_LOW));
        Notification n = new Notification.Builder(this, CHANNEL)
                .setContentTitle("Androx node running")
                .setContentText("Listening for paired nodes on this network")
                .setSmallIcon(android.R.drawable.stat_notify_sync)
                .setOngoing(true)
                .build();
        startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
        synchronized (LOCK) {
            if (node != null) {
                Log.i(TAG, "already running at " + node.address());
            } else {
                startNode();
            }
        }
        main.removeCallbacks(rebindCheck);
        main.postDelayed(rebindCheck, REBIND_CHECK_MILLIS);
        return START_STICKY;
    }

    private void startNode() {
        try {
            NodeIdentity id = KeystoreIdentity.loadOrCreate();
            org.androx.join.NetworkMode mode = org.androx.join.NetworkMode.fromName(
                    getSharedPreferences("androx", MODE_PRIVATE).getString(PREF_NET_MODE, null));
            // The chosen network only: no address there means loopback (this phone only), never another network.
            String ip = LanAddress.choose(lanInterfaces(), mode).orElse("127.0.0.1");
            // Every node-to-node connection is TLS 1.3, pinned to the node id of the peer paired at that address.
            java.util.concurrent.atomic.AtomicReference<ClusterNode> self = new java.util.concurrent.atomic.AtomicReference<>();
            org.androx.identity.NodeTls tls = new org.androx.identity.NodeTls(id,
                    a -> self.get() == null ? null : self.get().pinnedNodeId(a));
            TcpNetwork net = new TcpNetwork(32, 5000, tls);
            java.nio.file.Path trustFile = new java.io.File(getFilesDir(), "trust.txt").toPath();
            ClusterNode created;
            try {
                created = new ClusterNode(ip + ":" + DEFAULT_PORT, id, new DeviceBackend(this), Clock.systemUTC(), net, trustFile);
            } catch (IllegalStateException portBusy) {
                created = new ClusterNode(ip + ":0", id, new DeviceBackend(this), Clock.systemUTC(), net, trustFile);
            }
            self.set(created);
            boundIp = ip;
            boundMode = mode;
            network = net;
            node = created;
            startError = null;
            startWeb(created, ip, mode);
            Log.i(TAG, "listening on " + created.address() + " tls=1.3 mode=" + mode + " fingerprint " + created.fingerprint());
        } catch (Exception e) {
            Log.e(TAG, "could not start node", e);
            startError = e.getMessage() == null ? e.toString() : e.getMessage();
            stopSelf();
        }
    }

    private void startWeb(ClusterNode created, String lanIp, org.androx.join.NetworkMode mode) {
        Clock clock = Clock.systemUTC();
        loginCodes = new LoginCodes(clock);
        Sessions sessions = new Sessions(clock);
        StatsHistory history = new StatsHistory(120);
        sampler = new StatsSampler(created, history, clock);
        sampler.start(5000);
        webLocal = listen("127.0.0.1", created, history, sessions);
        boolean lanAllowed = getSharedPreferences("androx", MODE_PRIVATE).getBoolean(PREF_WEB_LAN, false);
        // The plain-HTTP web UI is offered to other devices only on Wi-Fi/Ethernet, never on a VPN or mobile network.
        if (lanAllowed && mode.allowsWebLan() && !lanIp.equals("127.0.0.1")) {
            webLan = listen(lanIp, created, history, sessions);
            webLanAddress = lanIp;
        }
        Log.i(TAG, "web UI on " + webUrl() + (webLan != null ? " and " + webLanUrl() : " (this phone only)"));
    }

    private MiniHttp listen(String host, ClusterNode created, StatsHistory history, Sessions sessions) {
        MiniHttp server = null;
        WebApi[] api = new WebApi[1];
        for (int port : new int[] {WEB_PORT, 0}) {
            try {
                // The handler needs the real port for its Host check, so bind first with a forwarding handler.
                server = new MiniHttp(host, port, r -> api[0].handle(r), 8, 5000);
                break;
            } catch (IllegalStateException busy) {
                Log.w(TAG, "web port " + port + " busy on " + host);
            }
        }
        if (server == null) throw new IllegalStateException("cannot start the web UI");
        int p = server.port();
        java.util.Set<String> hosts = host.equals("127.0.0.1")
                ? java.util.Set.of("127.0.0.1:" + p, "localhost:" + p)
                : java.util.Set.of(host + ":" + p);
        api[0] = new WebApi(created, loginCodes, sessions, history, hosts);
        return server;
    }

    private static Map<String, List<String>> lanInterfaces() {
        Map<String, List<String>> out = new LinkedHashMap<>();
        try {
            for (NetworkInterface ni : Collections.list(NetworkInterface.getNetworkInterfaces())) {
                List<String> ips = new ArrayList<>();
                for (InetAddress a : Collections.list(ni.getInetAddresses())) ips.add(a.getHostAddress());
                out.put(ni.getName(), ips);
            }
        } catch (java.net.SocketException e) {
            Log.w(TAG, "cannot list network interfaces", e);
        }
        return out;
    }

    /** Stops listening and forgets the running node. Call with LOCK held or from onDestroy. */
    private void closeNode() {
        synchronized (LOCK) {
            if (node != null) node.close(); // first: a screen may still hold this node
            if (webLocal != null) webLocal.close();
            if (webLan != null) webLan.close();
            if (sampler != null) sampler.close();
            if (network != null) network.close();
            webLocal = null;
            webLan = null;
            sampler = null;
            loginCodes = null;
            network = null;
            node = null;
        }
    }

    @Override
    public void onDestroy() {
        main.removeCallbacks(rebindCheck);
        closeNode();
        Log.i(TAG, "stopped");
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
