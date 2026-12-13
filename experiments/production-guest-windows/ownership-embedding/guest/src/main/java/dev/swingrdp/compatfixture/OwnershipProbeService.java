// SPDX-License-Identifier: Apache-2.0
package dev.swingrdp.compatfixture;

import android.app.Service;
import android.content.Intent;
import android.hardware.display.DisplayManager;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.Message;
import android.os.Messenger;
import android.os.RemoteException;
import android.util.Log;
import android.view.SurfaceControlViewHost;

public final class OwnershipProbeService extends Service {
    private final Messenger messenger = new Messenger(new Handler(Looper.getMainLooper(), this::receive));
    private SurfaceControlViewHost host;

    @Override public IBinder onBind(Intent intent) { return messenger.getBinder(); }

    private boolean receive(Message message) {
        if (message.what != 1 || message.replyTo == null) return true;
        try {
            if (message.sendingUid != getPackageManager().getPackageUid("dev.swingrdp.taskwindow.host", 0)) return true;
        } catch (android.content.pm.PackageManager.NameNotFoundException unavailable) {
            return true;
        }
        var guest = SecondaryWindowOwnershipFixture.ready;
        var args = message.getData();
        var display = getSystemService(DisplayManager.class).getDisplay(args.getInt("display"));
        var token = args.getBinder("hostToken");
        int width = args.getInt("width"), height = args.getInt("height");
        if (guest == null || display == null || token == null || width < 1 || height < 1 || width > 8192 || height > 8192) return true;
        release();
        try {
            host = new SurfaceControlViewHost(this, display, token);
            host.setView(guest.takeContent(), width, height);
            var answer = Message.obtain(null, 2, message.arg1, 0);
            var surface = host.getSurfacePackage();
            answer.getData().putParcelable("surface", surface);
            try { message.replyTo.send(answer); }
            finally { if (surface != null) surface.release(); }
            Log.i("SwingWindowOwnership", "embedded root display=" + display.getDisplayId() + " size=" + width + "x" + height);
        } catch (RemoteException | RuntimeException failure) {
            Log.e("SwingWindowOwnership", "embedded root unavailable", failure);
            release();
        }
        return true;
    }

    private void release() {
        if (host != null) {
            host.release();
            host = null;
        }
    }

    @Override public boolean onUnbind(Intent intent) { release(); return false; }
    @Override public void onDestroy() { release(); super.onDestroy(); }
}
