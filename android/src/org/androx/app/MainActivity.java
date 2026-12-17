package org.androx.app;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;
import org.androx.join.ClusterNode;

/** Starts the node service and shows what this node is doing. */
public class MainActivity extends Activity {
    private final Handler handler = new Handler(Looper.getMainLooper());
    private TextView view;
    private Button toggle;
    private boolean stoppedByUser;
    private String selfTest = "running";

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(0xFFFFFFFF);
        root.setPadding(48, 420, 48, 48);
        view = new TextView(this);
        view.setTextSize(18f);
        view.setTextColor(0xFF111111);
        toggle = new Button(this);
        toggle.setText("Stop node");
        toggle.setOnClickListener(v -> {
            if (stoppedByUser) {
                stoppedByUser = false;
                startForegroundService(new Intent(this, NodeService.class));
            } else {
                stoppedByUser = true;
                stopService(new Intent(this, NodeService.class));
            }
        });
        root.addView(view);
        root.addView(toggle);
        setContentView(root);

        selfTest = SelfTest.run();
        Log.i("androx-selftest", selfTest);
        startForegroundService(new Intent(this, NodeService.class));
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
        super.onPause();
    }

    private final Runnable refresh = new Runnable() {
        @Override
        public void run() {
            ClusterNode node = NodeService.node();
            StringBuilder sb = new StringBuilder("Androx node\n\n");
            toggle.setText(stoppedByUser ? "Start node" : "Stop node");
            if (node == null) {
                sb.append(stoppedByUser ? "Stopped" : "Starting...");
            } else {
                sb.append("Fingerprint\n").append(node.fingerprint()).append("\n\n")
                        .append("Address\n").append(node.address()).append("\n\n")
                        .append("Paired nodes: ").append(node.peers().size()).append("\n\n");
            }
            sb.append("Self-test: ").append(selfTest);
            view.setText(sb.toString());
            handler.postDelayed(this, 1000);
        }
    };
}
