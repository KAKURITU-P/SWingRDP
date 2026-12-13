// SPDX-License-Identifier: Apache-2.0
package dev.swingrdp.isolationprobe;

import android.app.Service;
import android.content.Intent;
import android.hardware.display.DisplayManager;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.Message;
import android.os.Messenger;
import android.os.Process;
import android.os.RemoteException;
import android.view.ContextThemeWrapper;
import android.view.SurfaceControlViewHost;
import android.widget.Button;

/** Hosts one visible button. Its only outbound messages are a SurfacePackage and a tap acknowledgement. */
public final class SurfaceProbeService extends Service {
    static final int CREATE = 3;
    static final int READY = 4;
    static final int CLICK = 5;
    static final int ERROR = 6;

    private SurfaceControlViewHost viewHost;
    private boolean used;

    @Override public IBinder onBind(Intent intent) {
        int owner = intent.getIntExtra(ProbeService.OWNER, -1);
        if (owner <= 0 || owner == Process.myUid()) return null;
        return new Messenger(new Handler(Looper.getMainLooper(), request -> {
            if (!used && request.sendingUid == owner && request.what == CREATE && request.replyTo != null) {
                used = true;
                createSurface(request);
            }
            return true;
        })).getBinder();
    }

    @SuppressWarnings("deprecation")
    private void createSurface(Message request) {
        Bundle data = request.getData();
        String nonce = data.getString("nonce");
        Bundle result = new Bundle();
        try {
            var display = getSystemService(DisplayManager.class).getDisplay(data.getInt("display", -1));
            IBinder token = data.getBinder("token");
            int width = data.getInt("width");
            int height = data.getInt("height");
            if (display == null || token == null || width <= 0 || height <= 0 || width > 8192 || height > 8192) {
                throw new IllegalArgumentException("Invalid surface request");
            }
            viewHost = new SurfaceControlViewHost(this, display, token);
            var themed = new ContextThemeWrapper(this, android.R.style.Theme_Material_Light_NoActionBar);
            var button = new Button(themed);
            button.setText("Isolated surface button");
            button.setOnClickListener(view -> reply(request.replyTo, CLICK, nonce, new Bundle()));
            viewHost.setView(button, width, height);
            var surface = viewHost.getSurfacePackage();
            if (surface == null) throw new IllegalStateException("No surface package");
            try {
                result.putParcelable("surface", surface);
                reply(request.replyTo, READY, nonce, result);
            } finally { surface.release(); }
        } catch (RuntimeException error) {
            releaseSurface();
            result.clear();
            result.putString("error", error.getClass().getSimpleName());
            reply(request.replyTo, ERROR, nonce, result);
        }
    }

    private static void reply(Messenger target, int kind, String nonce, Bundle result) {
        result.putString("nonce", nonce);
        Message reply = Message.obtain(null, kind);
        reply.setData(result);
        try { target.send(reply); }
        catch (RemoteException ignored) { /* Host is gone. */ }
    }

    private void releaseSurface() {
        if (viewHost != null) viewHost.release();
        viewHost = null;
    }

    @Override public void onDestroy() {
        releaseSurface();
        super.onDestroy();
    }
}
