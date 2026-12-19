// SPDX-License-Identifier: AGPL-3.0-only
// Copyright (C) 2026 dugcanlift
package org.androx.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.os.Bundle;
import android.text.InputType;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import org.androx.join.ClusterNode;
import org.androx.join.PendingPeer;

/**
 * Pairs this node with another: enter the one-time code from the other phone, then
 * compare fingerprints out loud. Nothing is trusted until Confirm is pressed.
 */
public class PairActivity extends Activity {
    static final String EXTRA_ADDRESS = "address";
    private PendingPeer pending;
    private LinearLayout root;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE); // codes stay out of screenshots
        root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(0xFFFFFFFF);
        root.setPadding(48, 420, 48, 48);
        setContentView(root);
        showCodeEntry(getIntent().getStringExtra(EXTRA_ADDRESS));
    }

    private TextView text(String s) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(18f);
        t.setTextColor(0xFF111111);
        return t;
    }

    private void showCodeEntry(String address) {
        root.removeAllViews();
        root.addView(text("Pair with " + address + "\n\nEnter the one-time code shown on the other phone."));
        EditText code = new EditText(this);
        code.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        code.setTextColor(0xFF111111);
        code.setHint("Pairing code");
        code.setImeOptions(android.view.inputmethod.EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING);
        root.addView(code);
        Button go = new Button(this);
        go.setText("Pair");
        go.setOnClickListener(v -> {
            ClusterNode node = NodeService.node();
            if (node == null) { showResult("The node is not running."); return; }
            go.setEnabled(false);
            String c = code.getText().toString().trim();
            code.setText("");
            new Thread(() -> {
                try {
                    PendingPeer p = node.joinPending(address, c);
                    runOnUiThread(() -> {
                        if (isDestroyed() || isFinishing()) node.decline(p); // nobody is left to compare fingerprints
                        else showConfirm(node, p);
                    });
                } catch (RuntimeException e) {
                    android.util.Log.w("androx-pair", "pairing failed: " + e);
                    runOnUiThread(() -> {
                        if (!isDestroyed()) showResult("Pairing failed. Check the code and try again.");
                    });
                }
            }).start();
        });
        root.addView(go);
    }

    private void showConfirm(ClusterNode node, PendingPeer p) {
        pending = p;
        root.removeAllViews();
        root.addView(text("Does this match the other phone?\n\nTheir fingerprint:\n" + p.fingerprint()
                + "\n\nOnly confirm if it is identical to what the other phone shows for itself."));
        Button yes = new Button(this);
        yes.setText("Confirm - it matches");
        yes.setOnClickListener(v -> {
            try {
                node.confirm(p);
                pending = null;
                showResult("Paired.");
            } catch (IllegalStateException e) {
                pending = null;
                String why = e.getMessage() == null ? "" : e.getMessage();
                showResult(why.startsWith("node is revoked")
                        ? "This node was revoked on this phone earlier, so it cannot be trusted again."
                        : "Not paired: " + why + ". Try pairing again.");
            }
        });
        Button no = new Button(this);
        no.setText("Decline - it differs");
        no.setOnClickListener(v -> { node.decline(p); pending = null; showResult("Declined. This phone did not trust the other one. If it already trusts this phone, ask its owner to revoke this phone there."); });
        root.addView(yes);
        root.addView(no);
    }

    private void showResult(String msg) {
        root.removeAllViews();
        root.addView(text(msg));
        Button done = new Button(this);
        done.setText("Back");
        done.setOnClickListener(v -> finish());
        root.addView(done);
    }

    @Override
    protected void onDestroy() {
        ClusterNode node = NodeService.node();
        if (pending != null && node != null) node.decline(pending);
        super.onDestroy();
    }
}
