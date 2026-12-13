// SPDX-License-Identifier: Apache-2.0
package dev.swingrdp.taskwindow.host;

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
import android.os.RemoteException;
import android.view.SurfaceControlViewHost;
import android.view.SurfaceHolder;
import android.view.SurfaceView;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

public final class OwnershipProbeActivity extends Activity {
    private static final String GUEST = "dev.swingrdp.taskwindow.guest";
    private final Messenger replies = new Messenger(new Handler(Looper.getMainLooper(), this::receive));
    private SurfaceView pane;
    private TextView status;
    private boolean requested;
    private boolean bound;
    private Messenger remote;
    private int generation;

    private final ServiceConnection connection = new ServiceConnection() {
        @Override public void onServiceConnected(ComponentName name, IBinder binder) {
            remote = new Messenger(binder);
            attach();
        }
        @Override public void onServiceDisconnected(ComponentName name) { remote = null; }
    };

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        var column = new LinearLayout(this);
        column.setOrientation(LinearLayout.VERTICAL);
        var launch = new Button(this);
        launch.setText("Load Window fixture");
        launch.setOnClickListener(button -> {
            requested = true;
            startActivity(new Intent().setClassName(GUEST, "dev.swingrdp.compatfixture.SecondaryWindowOwnershipFixture")
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        });
        status = new TextView(this);
        status.setText("Trusted Host region");
        column.addView(launch);
        column.addView(status, new LinearLayout.LayoutParams(-1, 0, 31));
        pane = new SurfaceView(this);
        pane.setZOrderOnTop(true);
        pane.getHolder().addCallback(new SurfaceHolder.Callback() {
            @Override public void surfaceCreated(SurfaceHolder holder) {}
            @Override public void surfaceChanged(SurfaceHolder holder, int format, int width, int height) { attach(); }
            @Override public void surfaceDestroyed(SurfaceHolder holder) { generation++; }
        });
        column.addView(pane, new LinearLayout.LayoutParams(-1, 0, 27));
        setContentView(column);
    }

    @Override protected void onResume() {
        super.onResume();
        if (requested && !bound) {
            bound = bindService(new Intent().setClassName(GUEST, "dev.swingrdp.compatfixture.OwnershipProbeService"),
                connection, BIND_AUTO_CREATE);
        }
    }

    private void attach() {
        if (remote == null || !pane.getHolder().getSurface().isValid() || pane.getWidth() <= 0 || pane.getHeight() <= 0) return;
        var request = Message.obtain(null, 1, ++generation, 0);
        request.replyTo = replies;
        var data = request.getData();
        data.putBinder("hostToken", pane.getHostToken());
        data.putInt("display", pane.getDisplay().getDisplayId());
        data.putInt("width", pane.getWidth());
        data.putInt("height", pane.getHeight());
        try { remote.send(request); }
        catch (RemoteException stopped) { status.setText("Probe service disconnected"); }
    }

    private boolean receive(Message answer) {
        var data = answer.getData();
        var surface = data.getParcelable("surface", SurfaceControlViewHost.SurfacePackage.class);
        if (surface == null) return true;
        try {
            if (answer.what != 2 || answer.arg1 != generation ||
                answer.sendingUid != getPackageManager().getPackageUid(GUEST, 0) ||
                !pane.getHolder().getSurface().isValid()) {
                surface.release();
                return true;
            }
        } catch (android.content.pm.PackageManager.NameNotFoundException unavailable) {
            surface.release();
            return true;
        }
        pane.setChildSurfacePackage(surface);
        status.setText("Trusted Host region · embedded guest ready");
        return true;
    }

    @Override protected void onDestroy() {
        if (bound) unbindService(connection);
        super.onDestroy();
    }
}
