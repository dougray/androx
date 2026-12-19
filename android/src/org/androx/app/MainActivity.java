// SPDX-License-Identifier: AGPL-3.0-only
// Copyright (C) 2026 dugcanlift
package org.androx.app;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.util.Log;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import java.util.HashMap;
import java.util.Map;
import org.androx.join.ClusterNode;
import org.androx.join.Peer;
import org.androx.node.NodeStats;

/** Starts the node service; shows this node, pairing controls, nearby nodes and trusted peers. */
public class MainActivity extends Activity {
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Map<String, String> statusByNodeId = new HashMap<>();
    private LinearLayout dynamic;
    private Button toggle;
    private EditText manual;
    private Discovery discovery;
    private boolean stoppedByUser;
    private android.content.SharedPreferences prefs;
    private String selfTest = "running";
    private String pairingCode;
    private String webCode;
    private String lastSignature = "";

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE); // codes stay out of screenshots
        prefs = getSharedPreferences("androx", MODE_PRIVATE);
        stoppedByUser = prefs.getBoolean("stopped", false);
        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(0xFFFFFFFF);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(48, 420, 48, 48);
        scroll.addView(root);

        dynamic = new LinearLayout(this);
        dynamic.setOrientation(LinearLayout.VERTICAL);
        root.addView(dynamic);

        root.addView(label("Pair with a node by address"));
        manual = new EditText(this);
        manual.setHint("host:port");
        manual.setTextColor(0xFF111111);
        manual.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        root.addView(manual);
        root.addView(button("Pair...", v -> {
            String a = manual.getText().toString().trim();
            if (org.androx.join.TcpNetwork.isHostPort(a)) startPair(a);
            else manual.setError("Type it as host:port, for example mynode.local:8443");
        }));

        toggle = button("Stop node", v -> {
            if (stoppedByUser) {
                stoppedByUser = false;
                prefs.edit().putBoolean("stopped", false).apply();
                startForegroundService(new Intent(this, NodeService.class));
            } else {
                stoppedByUser = true;
                prefs.edit().putBoolean("stopped", true).apply();
                pairingCode = null;
                webCode = null;
                stopDiscovery();
                stopService(new Intent(this, NodeService.class));
            }
        });
        root.addView(toggle);
        setContentView(scroll);

        selfTest = SelfTest.run();
        Log.i("androx-selftest", selfTest);
        if (!stoppedByUser) startForegroundService(new Intent(this, NodeService.class));
    }

    private TextView label(String s) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(16f);
        t.setTextColor(0xFF111111);
        t.setPadding(0, 32, 0, 8);
        return t;
    }

    private Button button(String s, View.OnClickListener l) {
        Button b = new Button(this);
        b.setText(s);
        b.setOnClickListener(l);
        return b;
    }

    private void startPair(String address) {
        Intent i = new Intent(this, PairActivity.class);
        i.putExtra(PairActivity.EXTRA_ADDRESS, address);
        startActivity(i);
    }

    private void stopDiscovery() {
        if (discovery != null) discovery.stop();
        discovery = null;
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (!stoppedByUser) startForegroundService(new Intent(this, NodeService.class));
        refresh.run();
    }

    @Override
    protected void onPause() {
        handler.removeCallbacks(refresh);
        stopDiscovery();
        super.onPause();
    }

    private void refreshStatus(ClusterNode node, Peer p) {
        statusByNodeId.put(p.nodeId(), "checking...");
        new Thread(() -> {
            String s;
            try {
                NodeStats st = node.statusOf(p.nodeId());
                s = "online, battery " + st.batteryPercent() + "%";
            } catch (RuntimeException e) {
                s = "unreachable";
            }
            String result = s;
            runOnUiThread(() -> statusByNodeId.put(p.nodeId(), result));
        }).start();
    }

    private static String signature(View v) {
        StringBuilder sb = new StringBuilder();
        if (v instanceof TextView t) sb.append(t.getText()).append('|');
        if (v instanceof LinearLayout g) {
            for (int i = 0; i < g.getChildCount(); i++) sb.append(signature(g.getChildAt(i)));
        }
        return sb.toString();
    }

    /** Codes expire after two minutes; stop showing one at that point so a dead code is never read out. */
    private void expireShownCode(boolean pairing, String shown) {
        new android.os.Handler(android.os.Looper.getMainLooper()).postDelayed(() -> {
            if (pairing && shown.equals(pairingCode)) pairingCode = null;
            if (!pairing && shown.equals(webCode)) webCode = null;
        }, 120_000);
    }

    private boolean confirmMobile;

    /** One explicit step to the chosen network (never passing through another), then restart the node on it. */
    private void setNetworkMode(org.androx.join.NetworkMode m) {
        prefs.edit().putString(NodeService.PREF_NET_MODE, m.name()).apply();
        confirmMobile = false;
        webCode = null;
        pairingCode = null;
        if (discovery != null) {
            discovery.stop();
            discovery = null;
        }
        stopService(new Intent(MainActivity.this, NodeService.class));
        handler.postDelayed(() -> startForegroundService(new Intent(MainActivity.this, NodeService.class)), 1000);
    }

    private static String modeLabel(org.androx.join.NetworkMode m) {
        switch (m) {
            case VPN: return "VPN";
            case MOBILE: return "Mobile data";
            default: return "Wi-Fi / Ethernet";
        }
    }

    private final Runnable refresh = new Runnable() {
        @Override
        public void run() {
            ClusterNode node = NodeService.node();
            LinearLayout out = new LinearLayout(MainActivity.this);
            out.setOrientation(LinearLayout.VERTICAL);
            toggle.setText(stoppedByUser ? "Start node" : "Stop node");
            out.addView(label("Androx node"));
            if (node == null) {
                String err = NodeService.startError();
                out.addView(label(stoppedByUser ? "Stopped"
                        : err != null ? "Could not start: " + err : "Starting..."));
            } else {
                org.androx.join.NetworkMode curMode = org.androx.join.NetworkMode.fromName(prefs.getString(NodeService.PREF_NET_MODE, null));
                if (discovery == null && curMode == org.androx.join.NetworkMode.WIFI) { // local discovery is a Wi-Fi/LAN feature only
                    discovery = new Discovery(MainActivity.this);
                    discovery.start(Integer.parseInt(node.address().substring(node.address().lastIndexOf(':') + 1)));
                }
                out.addView(label("Fingerprint: " + node.fingerprint() + "\nAddress: " + node.address()));
                out.addView(label(org.androx.node.AvfSupport.of(android.os.Build.VERSION.SDK_INT,
                        getPackageManager().hasSystemFeature("android.software.virtualization_framework")).message()));
                if (pairingCode == null) {
                    out.addView(button("Show pairing code", v -> {
                        pairingCode = node.issuePairingCode();
                        expireShownCode(true, pairingCode);
                        // Only in a debuggable build, so the two-emulator check can read the code. Never in a release build.
                        if ((getApplicationInfo().flags & android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE) != 0) {
                            Log.i("androx-pairing-debug", pairingCode);
                        }
                    }));
                } else {
                    out.addView(label("Pairing code: " + pairingCode
                            + "\nThis phone's fingerprint: " + node.fingerprint()
                            + "\nThe other phone must show this same fingerprint after it enters the code."));
                    out.addView(button("Cancel pairing codes", v -> { node.cancelPairingCodes(); pairingCode = null; }));
                }
                out.addView(label("Web UI: " + NodeService.webUrl()
                        + (NodeService.webLanUrl() != null ? "\nAlso on your network: " + NodeService.webLanUrl() : "\n(only on this phone)")));
                if (webCode == null) {
                    out.addView(button("Show web login code", v -> {
                        org.androx.web.LoginCodes lc = NodeService.loginCodes();
                        if (lc == null) return;
                        webCode = lc.issue();
                        expireShownCode(false, webCode);
                        if ((getApplicationInfo().flags & android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE) != 0) {
                            Log.i("androx-web-debug", webCode);
                        }
                    }));
                } else {
                    out.addView(label("Web login code: " + webCode + "\nIt works once and expires in 2 minutes."));
                    out.addView(button("Hide web login code", v -> webCode = null));
                }
                boolean lan = prefs.getBoolean(NodeService.PREF_WEB_LAN, false) && curMode.allowsWebLan();
                if (curMode.allowsWebLan()) {
                    out.addView(label(lan
                            ? "Other devices on this network can open the web UI. It is NOT encrypted: anyone on the network could read it."
                            : "Only this phone can open the web UI."));
                    out.addView(button(lan ? "Stop allowing other devices" : "Allow other devices on this network (unencrypted)", v -> {
                        prefs.edit().putBoolean(NodeService.PREF_WEB_LAN, !lan).apply();
                        webCode = null;
                        stopService(new Intent(MainActivity.this, NodeService.class));
                        handler.postDelayed(() -> startForegroundService(new Intent(MainActivity.this, NodeService.class)), 1000);
                    }));
                } else {
                    out.addView(label("The web UI is available on this phone only while the node network is not Wi-Fi."));
                }
                org.androx.join.NetworkMode mode = curMode;
                boolean loopbackOnly = node.address().startsWith("127.");
                out.addView(label("Node network: " + modeLabel(mode)
                        + (loopbackOnly ? "\nNo address on that network, so this node is reachable on this phone only."
                                : "\nNode traffic is encrypted (TLS 1.3) and pinned to each paired node.")
                        + (mode == org.androx.join.NetworkMode.MOBILE
                                ? "\nMobile data may cost money. Carrier networks can hold strangers who can try to connect to this node; they cannot pair without a code you show."
                                : mode == org.androx.join.NetworkMode.VPN
                                        ? "\nOther people on the same VPN network can reach this node and try to connect (they cannot pair without a code you show). A commercial VPN is a shared network. Nodes are found by typing host:port."
                                        : "")));
                for (org.androx.join.NetworkMode m : org.androx.join.NetworkMode.values()) {
                    if (m == mode) continue;
                    if (m == org.androx.join.NetworkMode.MOBILE && !confirmMobile) {
                        out.addView(button("Use mobile data...", v -> confirmMobile = true));
                    } else if (m == org.androx.join.NetworkMode.MOBILE) {
                        out.addView(label("Mobile data may cost money, and strangers on the carrier network could reach this node. Switch anyway?"));
                        out.addView(button("Yes, use mobile data", v -> setNetworkMode(m)));
                        out.addView(button("No, keep " + modeLabel(mode), v -> confirmMobile = false));
                    } else {
                        out.addView(button("Use " + modeLabel(m), v -> setNetworkMode(m)));
                    }
                }
                out.addView(label(discovery == null ? "Nearby nodes (local discovery works on Wi-Fi only; pair by typing host:port)" : "Nearby nodes"));
                int shown = 0;
                if (discovery != null) {
                    for (Discovery.Found f : discovery.found()) {
                        if (f.self()) continue;
                        shown++;
                        out.addView(button("Pair with " + f.address(), v -> startPair(f.address())));
                    }
                }
                if (shown == 0) out.addView(label("None found"));
                out.addView(label("Trusted nodes"));
                if (node.peers().isEmpty()) out.addView(label("None yet"));
                for (Peer p : node.peers()) {
                    String st = statusByNodeId.getOrDefault(p.nodeId(), "status unknown");
                    out.addView(label(org.androx.join.Fingerprint.of(p.nodeId()) + "\n" + p.address() + "\n" + st));
                    LinearLayout row = new LinearLayout(MainActivity.this);
                    row.addView(button("Refresh", v -> refreshStatus(node, p)));
                    row.addView(button("Revoke", v -> {
                        try {
                            node.revoke(p.nodeId());
                            statusByNodeId.remove(p.nodeId());
                        } catch (IllegalStateException e) {
                            statusByNodeId.put(p.nodeId(), "could not save the revoke; it was NOT applied. Free some storage and retry");
                        }
                    }));
                    out.addView(row);
                }
            }
            out.addView(label("Self-test: " + selfTest));
            // Replace the views only when what they show has changed, so a tap is never lost to a rebuild.
            String sig = signature(out);
            if (!sig.equals(lastSignature)) {
                lastSignature = sig;
                dynamic.removeAllViews();
                dynamic.addView(out);
            }
            handler.postDelayed(this, 2000);
        }
    };
}
