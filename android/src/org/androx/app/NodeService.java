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

/** Runs this phone's Androx node: identity from the Keystore, TCP listener on the Wi-Fi/LAN address only. */
public class NodeService extends Service {
    private static final String TAG = "androx-node";
    private static final String CHANNEL = "androx-node";
    private static final int DEFAULT_PORT = 8443;

    private static final Object LOCK = new Object();
    private static ClusterNode node;
    private static TcpNetwork network;

    /** The running node, or null if the service is not running. */
    public static ClusterNode node() {
        synchronized (LOCK) {
            return node;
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
        return START_STICKY;
    }

    private void startNode() {
        try {
            NodeIdentity id = KeystoreIdentity.loadOrCreate();
            String ip = LanAddress.choose(lanInterfaces()).orElse("127.0.0.1");
            TcpNetwork net = new TcpNetwork(32, 5000);
            ClusterNode created;
            try {
                created = new ClusterNode(ip + ":" + DEFAULT_PORT, id, new DeviceBackend(this), Clock.systemUTC(), net);
            } catch (IllegalStateException portBusy) {
                created = new ClusterNode(ip + ":0", id, new DeviceBackend(this), Clock.systemUTC(), net);
            }
            network = net;
            node = created;
            Log.i(TAG, "listening on " + created.address() + " fingerprint " + created.fingerprint());
        } catch (Exception e) {
            Log.e(TAG, "could not start node", e);
            stopSelf();
        }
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

    @Override
    public void onDestroy() {
        synchronized (LOCK) {
            if (network != null) network.close();
            network = null;
            node = null;
        }
        Log.i(TAG, "stopped");
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
