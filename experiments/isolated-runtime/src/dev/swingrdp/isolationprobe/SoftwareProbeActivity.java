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
import android.os.Process;
import android.os.RemoteException;
import android.util.Log;
import android.view.MotionEvent;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.util.UUID;

public final class SoftwareProbeActivity extends Activity {
    private final String nonce = UUID.randomUUID().toString();
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Messenger replies = new Messenger(new Handler(Looper.getMainLooper(), this::receive));
    private final Runnable timeout = () -> report("SOFTWARE TIMEOUT: no verified frame");
    private ImageView image;
    private TextView status;
    private Messenger worker;
    private boolean bound;
    private int workerUid = -1;

    private final ServiceConnection connection = new ServiceConnection() {
        @Override public void onServiceConnected(ComponentName name, IBinder binder) {
            if (!bound) return;
            worker = new Messenger(binder);
            send(SurfaceProbeService.DRAW_SOFTWARE, new Bundle());
        }
        @Override public void onServiceDisconnected(ComponentName name) { worker = null; report("SOFTWARE STOPPED: service disconnected"); }
        @Override public void onBindingDied(ComponentName name) { worker = null; report("SOFTWARE STOPPED: binding died"); }
        @Override public void onNullBinding(ComponentName name) { report("SOFTWARE STOPPED: service rejected binding"); }
    };

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        var panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        status = new TextView(this);
        status.setText("Waiting for isolated software frame");
        panel.addView(status);
        image = new ImageView(this);
        image.setScaleType(ImageView.ScaleType.FIT_XY);
        image.setContentDescription("Software probe frame");
        image.setOnTouchListener((view, event) -> {
            if (workerUid < 0 || worker == null) return false;
            if (event.getActionMasked() == MotionEvent.ACTION_UP) {
                int x = (int) (event.getX() * SurfaceProbeService.WIDTH / image.getWidth());
                int y = (int) (event.getY() * SurfaceProbeService.HEIGHT / image.getHeight());
                var tap = new Bundle();
                tap.putInt("x", x);
                tap.putInt("y", y);
                send(SurfaceProbeService.TAP, tap);
            }
            return true;
        });
        panel.addView(image, new LinearLayout.LayoutParams(-1, Math.round(112 * getResources().getDisplayMetrics().density)));
        setContentView(panel);
        try {
            var intent = new Intent(this, SurfaceProbeService.class).putExtra(ProbeService.OWNER, Process.myUid());
            bound = bindIsolatedService(intent, BIND_AUTO_CREATE, "software_" + nonce.replace("-", ""), getMainExecutor(), connection);
            if (bound) handler.postDelayed(timeout, 8_000);
            else report("SOFTWARE STOPPED: could not bind isolated service");
        } catch (RuntimeException error) { report("SOFTWARE STOPPED: " + error.getClass().getSimpleName()); }
    }

    private void send(int kind, Bundle payload) {
        payload.putString("nonce", nonce);
        var message = Message.obtain(null, kind);
        message.replyTo = replies;
        message.setData(payload);
        try { worker.send(message); }
        catch (RemoteException error) { report("SOFTWARE STOPPED: Binder send failed"); }
    }

    private boolean receive(Message reply) {
        var data = reply.getData();
        if (!bound || reply.sendingUid <= 0 || reply.sendingUid == Process.myUid() || !nonce.equals(data.getString("nonce"))) return true;
        if (reply.what == SurfaceProbeService.FRAME && workerUid == -1) {
            int[] pixels = data.getIntArray("pixels");
            int width = SurfaceProbeService.WIDTH;
            int height = SurfaceProbeService.HEIGHT;
            if (pixels == null || pixels.length != width * height) { report("SOFTWARE STOPPED: invalid frame size"); return true; }
            image.setImageBitmap(Bitmap.createBitmap(pixels, width, height, Bitmap.Config.ARGB_8888));
            workerUid = reply.sendingUid;
            report("SOFTWARE FRAME READY: Host UID " + Process.myUid() + " · worker Binder UID " + workerUid + ". Tap the frame.");
        } else if (reply.what == SurfaceProbeService.CLICK && workerUid == reply.sendingUid) {
            report("SOFTWARE TOUCH PASS: coordinate handled by isolated UID " + workerUid);
        } else if (reply.what == SurfaceProbeService.ERROR) {
            report("SOFTWARE STOPPED: worker " + data.getString("error"));
        }
        return true;
    }

    private void report(String result) {
        handler.removeCallbacks(timeout);
        status.setText(result);
        Log.i("SwingIsolationProbe", result);
    }

    @Override protected void onDestroy() {
        handler.removeCallbacks(timeout);
        if (bound) {
            bound = false;
            unbindService(connection);
        }
        worker = null;
        super.onDestroy();
    }
}
