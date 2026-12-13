// SPDX-License-Identifier: Apache-2.0
package dev.swingrdp.isolationprobe;

import android.app.Activity;
import android.content.ComponentName;
import android.content.Intent;
import android.content.ServiceConnection;
import android.graphics.Bitmap;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.Message;
import android.os.Messenger;
import android.os.ParcelFileDescriptor;
import android.os.Process;
import android.os.RemoteException;
import android.system.OsConstants;
import android.util.Log;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import dev.swingrdp.integration.BrokerProbeActivity;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.charset.StandardCharsets;
import java.util.UUID;

public final class ProbeActivity extends Activity {
    private static final String TAG = "SwingIsolationProbe";
    private static final String CANARY = "host-canary";
    private static final String PAYLOAD = "probe-payload.dex";
    private static final String FIXTURE = "compatibility-fixture.dex";
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Messenger replies = new Messenger(new Handler(Looper.getMainLooper(), this::receive));
    private final Runnable timeout = () -> finishProbe("TIMEOUT: no valid isolated Binder response");
    private Button run;
    private Button surface;
    private Button software;
    private TextView output;
    private ImageView fixtureView;
    private Path scratch;
    private String nonce;
    private String hostSocket;
    private boolean bound;
    private boolean hasFixture;

    private final ServiceConnection connection = new ServiceConnection() {
        @Override public void onServiceConnected(ComponentName name, IBinder binder) {
            if (bound) send(new Messenger(binder));
        }
        @Override public void onServiceDisconnected(ComponentName name) {
            if (bound) finishProbe("Stopped: isolated service disconnected");
        }
        @Override public void onBindingDied(ComponentName name) {
            if (bound) finishProbe("Stopped: isolated service binding died");
        }
        @Override public void onNullBinding(ComponentName name) {
            if (bound) finishProbe("Stopped: isolated service rejected binding");
        }
    };

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        var panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        run = new Button(this);
        run.setText("Run isolation probe");
        run.setOnClickListener(view -> startProbe());
        surface = new Button(this);
        surface.setText("Open surface probe");
        surface.setEnabled(false);
        surface.setOnClickListener(view -> startActivity(new Intent(this, SurfaceProbeActivity.class)));
        software = new Button(this);
        software.setText("Open software probe");
        software.setEnabled(false);
        software.setOnClickListener(view -> startActivity(new Intent(this, SoftwareProbeActivity.class)));
        output = new TextView(this);
        output.setTextIsSelectable(true);
        panel.addView(run);
        panel.addView(surface);
        panel.addView(software);
        var broker = new Button(this);
        broker.setText("Open broker probe");
        broker.setOnClickListener(view -> startActivity(new Intent(this, BrokerProbeActivity.class)));
        panel.addView(broker);
        panel.addView(output);
        fixtureView = new ImageView(this);
        panel.addView(fixtureView);
        var scroll = new ScrollView(this);
        scroll.addView(panel);
        setContentView(scroll);
    }

    private void startProbe() {
        run.setEnabled(false);
        surface.setEnabled(false);
        software.setEnabled(false);
        output.setText("Waiting for isolated Binder response");
        fixtureView.setImageDrawable(null);
        nonce = UUID.randomUUID().toString();
        try {
            scratch = Files.createTempDirectory(getNoBackupFilesDir().toPath(), "isolation-");
            Path canary = scratch.resolve(CANARY);
            Files.writeString(canary, "synthetic private file");
            if (!"opened".equals(ProbeService.openCanary(canary.toString(), OsConstants.O_RDONLY)) ||
                !"opened".equals(ProbeService.openCanary(canary.toString(), OsConstants.O_WRONLY))) {
                finishProbe("Invalid test: Host could not open its own canary");
                return;
            }
            hostSocket = ProbeService.tryNetworkSocket();
            copyAsset(PAYLOAD);
            hasFixture = java.util.Arrays.asList(getAssets().list("")).contains(FIXTURE);
            if (hasFixture) copyAsset(FIXTURE);
            var intent = new Intent(this, ProbeService.class).putExtra(ProbeService.OWNER, Process.myUid());
            bound = bindIsolatedService(intent, BIND_AUTO_CREATE, "probe_" + nonce.replace("-", ""), getMainExecutor(), connection);
            if (bound) handler.postDelayed(timeout, 8_000);
            else finishProbe("Stopped: bindIsolatedService returned false");
        } catch (IOException | RuntimeException error) {
            finishProbe("Stopped: " + error.getClass().getSimpleName());
        }
    }

    private void copyAsset(String name) throws IOException {
        try (var input = getAssets().open(name)) { Files.copy(input, scratch.resolve(name)); }
    }

    private ParcelFileDescriptor openReadOnly(String name) throws IOException {
        return ParcelFileDescriptor.open(scratch.resolve(name).toFile(), ParcelFileDescriptor.MODE_READ_ONLY);
    }

    private void send(Messenger service) {
        try (ParcelFileDescriptor payload = openReadOnly(PAYLOAD);
             ParcelFileDescriptor fixture = hasFixture ? openReadOnly(FIXTURE) : null) {
            var data = new Bundle();
            data.putString("nonce", nonce);
            data.putString("canary", scratch.resolve(CANARY).toString());
            data.putParcelable("payload", payload);
            data.putParcelable("fixture", fixture);
            if (hasFixture) {
                try (var input = getAssets().open("compatibility-fixture-entry.txt")) {
                    data.putString("fixture-entry", new String(input.readNBytes(256), StandardCharsets.UTF_8));
                }
            }
            Message request = Message.obtain(null, ProbeService.RUN);
            request.replyTo = replies;
            request.setData(data);
            service.send(request);
        } catch (IOException | RemoteException error) {
            finishProbe("Stopped: " + error.getClass().getSimpleName());
        }
    }

    private boolean receive(Message message) {
        if (!bound || message.what != ProbeService.RESULT || message.sendingUid <= 0 || message.sendingUid == Process.myUid()) return true;
        Bundle result = message.getData();
        if (!nonce.equals(result.getString("nonce")) || message.sendingUid != result.getInt("uid", -1)) return true;
        String read = result.getString("read", "unavailable");
        String write = result.getString("write", "unavailable");
        boolean denied = deniedPath(read) && deniedPath(write);
        boolean passed = !result.containsKey("failure") && !result.getBoolean("internet", true) && denied &&
            ("isolated-dex:" + nonce).equals(result.getString("payload"));
        surface.setEnabled(passed);
        software.setEnabled(passed);
        int[] frame = result.getIntArray("activity-frame");
        if (frame != null && frame.length == GuestActivityProbe.WIDTH * GuestActivityProbe.HEIGHT) {
            fixtureView.setImageBitmap(Bitmap.createBitmap(frame, GuestActivityProbe.WIDTH, GuestActivityProbe.HEIGHT, Bitmap.Config.ARGB_8888));
        }
        finishProbe((passed ? "PASS" : "FAIL") + ": isolated Binder, DEX execution, and canary isolation\n" +
            "Host UID " + Process.myUid() + " · worker Binder UID " + message.sendingUid + " · PID " + result.getInt("pid") + "\n" +
            "Synthetic Host file: read " + read + ", write " + write + "\n" +
            "INTERNET permission: " + result.getBoolean("internet", true) + "\n" +
            "AF_INET socket only: Host " + hostSocket + ", worker " + result.getString("socket", "unavailable") + "\n" +
            "Compatibility fixture class: " + result.getString("fixture", "not included") + "\n" +
            "System Activity start: " + result.getString("system-activity", "not tested") + "\n" +
            "Detached Activity object: " + result.getString("detached-activity", "not tested") + "\n" +
            "Local Activity object: " + result.getString("local-activity", "not tested") + "\n" +
            "Framework View: " + result.getString("framework-view", "not tested") + "\n" +
            "Framework XML layout: " + result.getString("layout-inflate", "not tested") + "\n" +
            "Local Dialog: " + result.getString("local-dialog", "not tested") + " · PopupWindow: " + result.getString("local-popup", "not tested") + "\n" +
            "Local IME: " + result.getString("local-ime", "not tested") + "\n" +
            "Worker error: " + result.getString("failure", "none"));
        return true;
    }

    private static boolean deniedPath(String outcome) {
        // An inaccessible mount can hide a path. The Host checked the same file just before binding.
        return "EACCES".equals(outcome) || "EPERM".equals(outcome) || "ENOENT".equals(outcome);
    }

    private void finishProbe(String report) {
        cleanup();
        output.setText(report);
        run.setEnabled(true);
        Log.i(TAG, report);
    }

    private void cleanup() {
        handler.removeCallbacks(timeout);
        if (bound) {
            bound = false;
            unbindService(connection);
        }
        if (scratch != null) {
            try {
                for (String file : new String[]{ CANARY, PAYLOAD, FIXTURE }) Files.deleteIfExists(scratch.resolve(file));
                Files.deleteIfExists(scratch);
            } catch (IOException error) {
                Log.w(TAG, "Could not remove probe scratch files");
            }
            scratch = null;
        }
    }

    @Override protected void onDestroy() {
        cleanup();
        super.onDestroy();
    }
}
