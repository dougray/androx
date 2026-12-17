package org.androx.app;

import android.app.Activity;
import android.os.Bundle;
import android.util.Log;
import android.widget.TextView;

/** Milestone 2B step 1: prove the core runs on the phone by running the self-test and showing the result. */
public class MainActivity extends Activity {
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        String result = SelfTest.run();
        Log.i("androx-selftest", result);
        TextView view = new TextView(this);
        view.setTextSize(20f);
        view.setTextColor(0xFF111111);
        view.setBackgroundColor(0xFFFFFFFF);
        view.setPadding(48, 420, 48, 48);
        view.setText("Androx self-test\n\n" + result);
        setContentView(view);
    }
}
