// SPDX-License-Identifier: Apache-2.0
package dev.swingrdp.compatfixture;

import android.app.Activity;
import android.os.Bundle;
import android.util.Log;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;

public final class FixtureActivity extends Activity {
    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        var panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        var metrics = new TextView(this);
        var link = new TextView(this);
        var tap = new Button(this);
        tap.setText("Send RDP input");
        panel.addView(metrics);
        panel.addView(link);
        panel.addView(tap);
        setContentView(panel);
        panel.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
            var dm = getResources().getDisplayMetrics();
            String value = (r-l) + "×" + (b-t) + " px · " + dm.densityDpi + " dpi";
            if (!value.contentEquals(metrics.getText())) {
                metrics.setText(value);
                Log.i("InputFixture", value);
            }
        });
        tap.setOnClickListener(v -> new Thread(() -> {
            try (var socket = new Socket()) {
                socket.connect(new InetSocketAddress("127.0.0.1", 3390), 1000);
                socket.setSoTimeout(1000);
                var line = new BufferedReader(new InputStreamReader(socket.getInputStream(), StandardCharsets.UTF_8)).readLine();
                if (line == null || !line.contains("config")) throw new IOException("No config");
                String event = "{\"t\":\"mouse\",\"dx\":12,\"dy\":6}\n";
                socket.getOutputStream().write(event.getBytes(StandardCharsets.UTF_8));
                runOnUiThread(() -> link.setText("config received · mouse sent"));
                Log.i("InputFixture", "config received and mouse sent");
            } catch (IOException error) {
                runOnUiThread(() -> link.setText("Enable TCP input to send"));
            }
        }).start());
    }
}
