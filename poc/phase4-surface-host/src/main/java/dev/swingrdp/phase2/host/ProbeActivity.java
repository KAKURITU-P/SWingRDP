// SPDX-License-Identifier: Apache-2.0
package dev.swingrdp.phase4.host;

import android.app.Activity;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.graphics.Color;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.Message;
import android.os.Messenger;
import android.os.Process;
import android.os.RemoteException;
import android.util.Log;
import android.view.Gravity;
import android.view.SurfaceControlViewHost;
import android.view.SurfaceHolder;
import android.view.SurfaceView;
import android.widget.FrameLayout;
import android.widget.TextView;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.io.File;
import java.util.UUID;

public final class ProbeActivity extends Activity implements SurfaceHolder.Callback, ServiceConnection {
    private static final String TAG = "SWingRdpPhase2Host";
    private static final String RUNTIME = "dev.swingrdp.phase4.runtime";
    private static final int OPEN = 1;
    private static final int CLOSE = 2;
    private static final int READY = 3;
    private static final int FAILED = 4;
    private static final int ATTACH_RETRIES = 8;

    private final Handler main = new Handler(Looper.getMainLooper(), this::receive);
    private final Messenger replies = new Messenger(main);
    private int runtimeUid = -1;
    private int attemptsRemaining;
    private SurfaceView surface;
    private TextView status;
    private Messenger remote;
    private boolean bound;
    private boolean valid;
    private int generation;
    private int paneWidth;
    private int paneHeight;

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        createSentinel();
        var root = new FrameLayout(this);
        root.setBackgroundColor(Color.rgb(13, 19, 29));
        status = new TextView(this);
        status.setGravity(Gravity.CENTER);
        status.setTextColor(Color.WHITE);
        status.setBackgroundColor(Color.rgb(24, 37, 58));
        status.setText("SWingRDP Display • connecting");
        root.addView(status, new FrameLayout.LayoutParams(-1, -1, Gravity.TOP));
        surface = new SurfaceView(this);
        surface.setZOrderOnTop(true);
        surface.getHolder().addCallback(this);
        root.addView(surface, new FrameLayout.LayoutParams(0, 0, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL));
        root.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
            int height = b - t;
            int minTop = Math.min(height / 2, Math.round(80 * getResources().getDisplayMetrics().density));
            int scale = Math.min((r - l) / 27, (height - minTop) / 31);
            if (27 * scale == paneWidth && 31 * scale == paneHeight) return;
            paneWidth = 27 * scale;
            paneHeight = 31 * scale;
            surface.setLayoutParams(new FrameLayout.LayoutParams(
                paneWidth, paneHeight, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL));
            status.setLayoutParams(new FrameLayout.LayoutParams(-1, height - paneHeight, Gravity.TOP));
        });
        setContentView(root);
        try {
            runtimeUid = getPackageManager().getPackageUid(RUNTIME, 0);
        } catch (android.content.pm.PackageManager.NameNotFoundException missing) {
            status.setText("SWingRDP Display • runtime unavailable");
            return;
        }
        var intent = new Intent().setComponent(new ComponentName(RUNTIME,
            "com.nextvm.core.virtualization.engine.RemoteGuestSurfaceService"));
        bound = bindService(intent, this, Context.BIND_AUTO_CREATE);
        if (!bound) status.setText("SWingRDP Display • runtime unavailable");
    }

    private void createSentinel() {
        try {
            var file = new File(getFilesDir(), "phase2-sentinel");
            if (!file.exists()) {
                try (var output = openFileOutput(file.getName(), MODE_PRIVATE)) {
                    output.write(UUID.randomUUID().toString().getBytes(StandardCharsets.UTF_8));
                }
            }
            Log.i(TAG, "private sentinel present; hostUid=" + Process.myUid());
        } catch (IOException error) {
            throw new IllegalStateException("Could not create private test file", error);
        }
    }

    @Override public void surfaceCreated(SurfaceHolder holder) { valid = true; }
    @Override public void surfaceChanged(SurfaceHolder holder, int format, int width, int height) {
        valid = true;
        requestAttach();
    }
    @Override public void surfaceDestroyed(SurfaceHolder holder) {
        valid = false;
        generation++;
        send(CLOSE);
    }
    @Override public void onServiceConnected(ComponentName name, IBinder binder) {
        remote = new Messenger(binder);
        requestAttach();
    }
    @Override public void onServiceDisconnected(ComponentName name) {
        remote = null;
        generation++;
        status.setText("SWingRDP Display • runtime disconnected");
    }

    @Override protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        requestAttach();
    }

    private void requestAttach() {
        attemptsRemaining = ATTACH_RETRIES;
        send(OPEN);
    }

    @SuppressWarnings("deprecation")
    private void send(int what) {
        if (remote == null) return;
        if (what == OPEN && (!valid || paneWidth <= 0 || paneHeight <= 0 ||
                surface.getHostToken() == null)) return;
        var message = Message.obtain(null, what);
        message.replyTo = replies;
        message.arg1 = what == OPEN ? ++generation : generation;
        var data = new Bundle();
        if (what == OPEN) {
            data.putBinder("hostToken", surface.getHostToken());
            data.putInt("displayId", surface.getDisplay().getDisplayId());
            data.putInt("width", paneWidth);
            data.putInt("height", paneHeight);
        }
        message.setData(data);
        try { remote.send(message); }
        catch (RemoteException error) { onServiceDisconnected(null); }
    }

    private boolean receive(Message message) {
        if (runtimeUid < 0 || message.sendingUid != runtimeUid) return true;
        var data = message.getData();
        if (message.what == FAILED && message.arg1 == generation) {
            status.setText("SWingRDP Display • " + data.getString("reason"));
            String reason = data.getString("reason", "Runtime rejected surface");
            Log.w(TAG, reason);
            if ("guest or surface unavailable".equals(reason) && attemptsRemaining > 0) {
                --attemptsRemaining;
                int failedGeneration = generation;
                main.postDelayed(() -> {
                    if (failedGeneration == generation && !isDestroyed()) send(OPEN);
                }, 350);
            }
        }
        if (message.what != READY) return true;
        var child = data.getParcelable("surface", SurfaceControlViewHost.SurfacePackage.class);
        if (child == null) return true;
        if (!valid || message.arg1 != generation) {
            child.release();
            return true;
        }
        surface.setChildSurfacePackage(child);
        status.setText("SWingRDP Display • runtime UID " + data.getInt("runtimeUid"));
        Log.i(TAG, "attached remote surface; hostUid=" + Process.myUid() +
            " runtimeUid=" + data.getInt("runtimeUid") + " pane=" + paneWidth + "x" + paneHeight +
            " sentinel=" + data.getString("sentinel"));
        return true;
    }

    @Override protected void onDestroy() {
        send(CLOSE);
        main.removeCallbacksAndMessages(null);
        if (bound) unbindService(this);
        super.onDestroy();
    }
}
