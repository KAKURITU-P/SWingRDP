// SPDX-License-Identifier: Apache-2.0
package dev.swingrdp.integration;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.os.Bundle;
import android.text.InputType;
import android.view.SurfaceHolder;
import android.view.SurfaceView;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.Switch;
import android.widget.TextView;
import java.io.IOException;
import java.util.function.Consumer;

public final class DisplayActivity extends Activity implements SurfaceHolder.Callback {
    private final RdpController rdp = HostRuntime.rdp;
    private SurfaceView screen;
    private TextView status;
    private Consumer<String> statusObserver;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        var layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);

        var connectionControls = new LinearLayout(this);
        button(connectionControls, "Connect", this::showConnection);
        button(connectionControls, "Disconnect", rdp::stop);
        button(connectionControls, "Reconnect", rdp::reconnect);
        layout.addView(connectionControls);

        var inputControls = new LinearLayout(this);
        button(inputControls, "Inputs", () -> startActivity(new Intent(this, InputCatalogActivity.class)));
        var legacy = new Switch(this);
        legacy.setText("Local TCP (no authentication)");
        legacy.setChecked(HostRuntime.legacy.isEnabled());
        legacy.setOnCheckedChangeListener((view, enabled) -> {
            if (!enabled) {
                HostRuntime.legacy.close();
                return;
            }
            try { HostRuntime.legacy.start(); }
            catch (IOException error) {
                legacy.setChecked(false);
                status.setText("Local TCP port unavailable");
            }
        });
        inputControls.addView(legacy);
        layout.addView(inputControls);

        status = new TextView(this);
        statusObserver = status::setText;
        rdp.observe(statusObserver);
        layout.addView(status);

        screen = new SurfaceView(this);
        screen.getHolder().addCallback(this);
        layout.addView(screen, new LinearLayout.LayoutParams(-1, 0, 1));
        setContentView(layout);
    }

    private void showConnection() {
        var form = new LinearLayout(this);
        form.setOrientation(LinearLayout.VERTICAL);
        form.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS);
        var host = field(form, "Host name or IP address", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        var port = field(form, "Port", InputType.TYPE_CLASS_NUMBER);
        var user = field(form, "Username", InputType.TYPE_CLASS_TEXT);
        var password = field(form, "Password", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        var domain = field(form, "Domain (optional)", InputType.TYPE_CLASS_TEXT);
        var address = rdp.lastAddress();
        host.setText(address.host());
        port.setText(Integer.toString(address.port()));
        user.setText(address.user());
        domain.setText(address.domain());

        var dialog = new AlertDialog.Builder(this).setTitle("RDP connection").setView(form)
            .setNegativeButton(android.R.string.cancel, null).setPositiveButton("Connect", null).create();
        dialog.setOnDismissListener(ignored -> password.setText(""));
        dialog.show();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(view -> {
            String name = host.getText().toString().trim();
            int portNumber;
            try { portNumber = Integer.parseInt(port.getText().toString()); }
            catch (NumberFormatException invalid) { port.setError("Enter a valid port"); return; }
            if (name.isEmpty() || name.length() > 253 || name.codePoints().anyMatch(Character::isWhitespace)) {
                host.setError("Enter a host name or IP address");
                return;
            }
            if (portNumber < 1 || portNumber > 65535) {
                port.setError("Port must be 1–65535");
                return;
            }
            if (!rdp.start(new RdpController.Address(name, portNumber, user.getText().toString(),
                    domain.getText().toString()), password.getText().toString(),
                    screen.getWidth(), screen.getHeight(), getFilesDir().getAbsolutePath())) {
                host.setError("Disconnect the current connection to change its settings");
                return;
            }
            dialog.dismiss();
        });
    }

    private EditText field(LinearLayout parent, String hint, int type) {
        var edit = new EditText(this);
        edit.setHint(hint);
        edit.setInputType(type);
        edit.setSingleLine();
        edit.setSaveEnabled(false);
        parent.addView(edit);
        return edit;
    }

    private void button(LinearLayout parent, String label, Runnable action) {
        var view = new Button(this);
        view.setText(label);
        view.setOnClickListener(ignored -> action.run());
        parent.addView(view, new LinearLayout.LayoutParams(0, -2, 1));
    }

    @Override public void surfaceCreated(SurfaceHolder holder) {}
    @Override public void surfaceChanged(SurfaceHolder holder, int format, int width, int height) {
        rdp.attach(screen, holder.getSurface());
    }
    @Override public void surfaceDestroyed(SurfaceHolder holder) { rdp.detach(screen); }
    @Override protected void onDestroy() {
        rdp.detach(screen);
        rdp.unobserve(statusObserver);
        super.onDestroy();
    }
}
