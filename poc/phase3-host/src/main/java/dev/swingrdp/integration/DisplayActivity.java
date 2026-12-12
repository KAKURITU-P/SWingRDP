// SPDX-License-Identifier: Apache-2.0
package dev.swingrdp.integration;

import android.app.Activity;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.Bundle;
import android.text.InputType;
import android.util.Log;
import android.view.SurfaceHolder;
import android.view.SurfaceView;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.Switch;
import android.widget.TextView;
import com.wingrdp.main.FreerdpSession;
import java.io.IOException;

public final class DisplayActivity extends Activity implements SurfaceHolder.Callback {
    private final InputDispatcher dispatcher = new InputDispatcher();
    private RdpController rdp;
    private LoopbackInputServer input;
    private SurfaceView screen;
    private Switch legacy;
    // Registered only while this validation Activity is alive. DUMP limits access to diagnostics.
    private final BroadcastReceiver diagnosticTcpControl = new BroadcastReceiver() {
        @Override public void onReceive(Context context, Intent intent) {
            if ("dev.swingrdp.integration.TEST_LOCAL_REFUSAL".equals(intent.getAction())) {
                var surface = screen.getHolder().getSurface();
                if (surface.isValid()) {
                    rdp.start(surface, "127.0.0.1", 1, "", "", "",
                        screen.getWidth(), screen.getHeight(), getFilesDir().getAbsolutePath());
                }
                return;
            }
            legacy.setChecked(intent.getBooleanExtra("enabled", false));
        }
    };
    private TextView status;
    private EditText host, port, user, password, domain;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        var layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        var row = new LinearLayout(this);
        host = field(row, "RDP host", InputType.TYPE_CLASS_TEXT);
        port = field(row, "Port", InputType.TYPE_CLASS_NUMBER);
        port.setText("3389");
        user = field(row, "Username", InputType.TYPE_CLASS_TEXT);
        password = field(row, "Password", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        domain = field(row, "Domain (optional)", InputType.TYPE_CLASS_TEXT);
        row.setImportantForAutofill(android.view.View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS);
        layout.addView(row);

        status = new TextView(this);
        rdp = new RdpController(dispatcher, status::setText);
        input = new LoopbackInputServer(this, dispatcher);
        var controls = new LinearLayout(this);
        var connect = new Button(this);
        var disconnect = new Button(this);
        connect.setText("Connect");
        disconnect.setText("Disconnect");
        connect.setOnClickListener(view -> connect());
        disconnect.setOnClickListener(view -> rdp.stop());
        legacy = new Switch(this);
        legacy.setText("Legacy local TCP (unauthenticated)");
        legacy.setOnCheckedChangeListener((view, checked) -> {
            if (!checked) { input.close(); return; }
            try { input.start(); }
            catch (IOException error) { legacy.setChecked(false); status.setText("Local port unavailable"); }
        });
        controls.addView(connect);
        controls.addView(disconnect);
        controls.addView(legacy);
        layout.addView(controls);
        layout.addView(status);
        screen = new SurfaceView(this);
        screen.getHolder().addCallback(this);
        layout.addView(screen, new LinearLayout.LayoutParams(-1, 0, 1));
        setContentView(layout);
        var diagnostics = new IntentFilter("dev.swingrdp.integration.SET_LEGACY");
        diagnostics.addAction("dev.swingrdp.integration.TEST_LOCAL_REFUSAL");
        registerReceiver(diagnosticTcpControl, diagnostics,
            android.Manifest.permission.DUMP, null, Context.RECEIVER_EXPORTED);
        try {
            FreerdpSession.requireNativeLibrary();
            status.setText("FreeRDP ready");
            Log.i("SWingRDP3", "FreeRDP JNI loaded");
        } catch (LinkageError error) {
            status.setText("FreeRDP unavailable on this ABI");
            Log.e("SWingRDP3", "FreeRDP JNI could not load", error);
        }
    }

    private EditText field(LinearLayout row, String hint, int type) {
        var edit = new EditText(this);
        edit.setHint(hint);
        edit.setContentDescription(hint);
        edit.setInputType(type);
        edit.setSingleLine();
        edit.setSaveEnabled(false);
        row.addView(edit, new LinearLayout.LayoutParams(0, -2, 1));
        return edit;
    }

    private void connect() {
        try {
            int number = Integer.parseInt(port.getText().toString());
            if (number < 1 || number > 65535 || host.getText().toString().isBlank() ||
                !screen.getHolder().getSurface().isValid()) {
                status.setText("Enter a server and valid port");
                return;
            }
            rdp.start(screen.getHolder().getSurface(), host.getText().toString().trim(), number,
                user.getText().toString(), password.getText().toString(), domain.getText().toString(),
                screen.getWidth(), screen.getHeight(), getFilesDir().getAbsolutePath());
            password.getText().clear();
        } catch (NumberFormatException error) {
            status.setText("Enter a valid port");
        }
    }

    @Override public void surfaceCreated(SurfaceHolder holder) {}
    @Override public void surfaceChanged(SurfaceHolder holder, int format, int width, int height) {}
    @Override public void surfaceDestroyed(SurfaceHolder holder) { rdp.stop(); }
    @Override protected void onDestroy() {
        unregisterReceiver(diagnosticTcpControl);
        input.close();
        rdp.close();
        super.onDestroy();
    }
}
