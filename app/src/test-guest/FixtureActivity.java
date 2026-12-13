// SPDX-License-Identifier: Apache-2.0
package dev.swingrdp.compatfixture;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.Dialog;
import android.app.DialogFragment;
import android.content.DialogInterface;
import android.os.Bundle;
import android.util.Log;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.PopupWindow;
import android.widget.Spinner;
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
        var dialog = new Button(this);
        dialog.setText("Open dialog and IME");
        dialog.setOnClickListener(v -> new WindowProbe().show(getFragmentManager(), "window-probe"));
        panel.addView(dialog);
        var popup = new Button(this);
        popup.setText("Open popup and dropdown");
        popup.setOnClickListener(v -> showPopup(popup));
        panel.addView(popup);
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

    private void showPopup(Button anchor) {
        var content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        var choices = new Spinner(this, Spinner.MODE_DROPDOWN);
        choices.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item, new String[]{"Alpha", "Beta"}));
        content.addView(choices);
        var field = new EditText(this);
        field.setHint("Popup text");
        content.addView(field);
        var popup = new PopupWindow(content, anchor.getWidth(), ViewGroup.LayoutParams.WRAP_CONTENT, true);
        popup.setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(android.graphics.Color.WHITE));
        popup.setInputMethodMode(PopupWindow.INPUT_METHOD_NEEDED);
        popup.setOnDismissListener(() -> Log.i("InputFixture", "popup dismissed"));
        popup.showAsDropDown(anchor);
        Log.i("InputFixture", "popup requested");
    }

    public static final class WindowProbe extends DialogFragment {
        @Override public Dialog onCreateDialog(Bundle state) {
            var activity = getActivity();
            var name = new EditText(activity);
            name.setHint("Dialog text");
            var content = new LinearLayout(activity);
            content.setOrientation(LinearLayout.VERTICAL);
            content.addView(name);
            var nested = new Button(activity);
            nested.setText("Open nested alert");
            content.addView(nested);
            nested.setOnClickListener(v -> new AlertDialog.Builder(activity).setTitle("Nested guest alert")
                .setPositiveButton("Close nested", (d, which) -> Log.i("InputFixture", "nested accepted")).show());
            Log.i("InputFixture", "dialog requested");
            return new AlertDialog.Builder(activity).setTitle("Guest dialog")
                .setView(content).setPositiveButton("Save", (d, which) -> {
                    activity.getPreferences(MODE_PRIVATE).edit().putInt("saved_length", name.length()).apply();
                    Log.i("InputFixture", "dialog saved");
                }).setNegativeButton("Cancel", null).create();
        }

        @Override public void onDismiss(DialogInterface dialog) {
            super.onDismiss(dialog);
            Log.i("InputFixture", "dialog dismissed");
        }
    }
}
