// SPDX-License-Identifier: Apache-2.0
package dev.swingrdp.isolationprobe;

import android.app.Activity;
import android.content.ComponentName;
import android.content.Intent;
import android.content.ServiceConnection;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.Message;
import android.os.Messenger;
import android.os.Process;
import android.os.RemoteException;
import android.util.Log;
import android.view.SurfaceControlViewHost;
import android.view.SurfaceHolder;
import android.view.SurfaceView;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.util.UUID;

public final class SurfaceProbeActivity extends Activity implements SurfaceHolder.Callback {
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Messenger replies = new Messenger(new Handler(Looper.getMainLooper(), this::receive));
    private final Runnable timeout = () -> report("SURFACE TIMEOUT: no verified SurfacePackage");
    private SurfaceView surface;
    private TextView status;
    private String nonce;
    private boolean bound;
    private int workerUid = -1;

    private final ServiceConnection connection = new ServiceConnection() {
        @Override public void onServiceConnected(ComponentName name, IBinder binder) {
            if (bound) requestSurface(new Messenger(binder));
        }
        @Override public void onServiceDisconnected(ComponentName name) { report("SURFACE STOPPED: service disconnected"); }
        @Override public void onBindingDied(ComponentName name) { report("SURFACE STOPPED: binding died"); }
        @Override public void onNullBinding(ComponentName name) { report("SURFACE STOPPED: service rejected binding"); }
    };

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        var panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        status = new TextView(this);
        status.setText("Waiting for isolated surface");
        panel.addView(status);
        surface = new SurfaceView(this);
        surface.setZOrderOnTop(true);
        surface.getHolder().addCallback(this);
        panel.addView(surface, new LinearLayout.LayoutParams(-1, Math.round(176 * getResources().getDisplayMetrics().density)));
        setContentView(panel);
    }

    @Override public void surfaceCreated(SurfaceHolder holder) {}

    @Override public void surfaceChanged(SurfaceHolder holder, int format, int width, int height) {
        if (bound || width <= 0 || height <= 0) return;
        nonce = UUID.randomUUID().toString();
        Intent intent = new Intent(this, SurfaceProbeService.class).putExtra(ProbeService.OWNER, Process.myUid());
        try {
            bound = bindIsolatedService(intent, BIND_AUTO_CREATE, "surface_" + nonce.replace("-", ""), getMainExecutor(), connection);
            if (bound) handler.postDelayed(timeout, 8_000);
            else report("SURFACE STOPPED: could not bind isolated service");
        } catch (RuntimeException error) { report("SURFACE STOPPED: " + error.getClass().getSimpleName()); }
    }

    @SuppressWarnings("deprecation")
    private void requestSurface(Messenger remote) {
        IBinder token = surface.getHostToken();
        if (token == null || surface.getDisplay() == null) { report("SURFACE STOPPED: missing Host token or display"); return; }
        var payload = new Bundle();
        payload.putString("nonce", nonce);
        payload.putBinder("token", token);
        payload.putInt("display", surface.getDisplay().getDisplayId());
        payload.putInt("width", surface.getWidth());
        payload.putInt("height", surface.getHeight());
        Message request = Message.obtain(null, SurfaceProbeService.CREATE);
        request.replyTo = replies;
        request.setData(payload);
        try { remote.send(request); }
        catch (RemoteException error) { report("SURFACE STOPPED: Binder send failed"); }
    }

    private boolean receive(Message reply) {
        var data = reply.getData();
        if (!bound || reply.sendingUid <= 0 || reply.sendingUid == Process.myUid() || !nonce.equals(data.getString("nonce"))) return true;
        if (reply.what == SurfaceProbeService.READY && workerUid == -1) {
            var remote = data.getParcelable("surface", SurfaceControlViewHost.SurfacePackage.class);
            if (remote == null) { report("SURFACE STOPPED: no SurfacePackage"); return true; }
            try {
                // SurfaceView takes ownership after a successful attachment.
                surface.setChildSurfacePackage(remote);
                workerUid = reply.sendingUid;
                report("SURFACE READY: Host UID " + Process.myUid() + " · worker Binder UID " + workerUid + ". Tap the isolated button.");
            } catch (RuntimeException error) {
                remote.release();
                report("SURFACE STOPPED: " + error.getClass().getSimpleName());
            }
        } else if (reply.what == SurfaceProbeService.CLICK && workerUid == reply.sendingUid) {
            report("SURFACE TOUCH PASS: tap handled by isolated UID " + workerUid);
        } else if (reply.what == SurfaceProbeService.ERROR) {
            report("SURFACE STOPPED: worker " + data.getString("error"));
        }
        return true;
    }

    private void report(String result) {
        handler.removeCallbacks(timeout);
        status.setText(result);
        Log.i("SwingIsolationProbe", result);
    }

    @Override public void surfaceDestroyed(SurfaceHolder holder) { detach(); }

    private void detach() {
        handler.removeCallbacks(timeout);
        if (bound) {
            bound = false;
            unbindService(connection);
        }
        workerUid = -1;
    }

    @Override protected void onDestroy() {
        detach();
        super.onDestroy();
    }
}
