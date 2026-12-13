// SPDX-License-Identifier: Apache-2.0
package dev.swingrdp.isolationprobe;

import android.app.Service;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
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
    static final int DRAW_SOFTWARE = 7;
    static final int FRAME = 8;
    static final int TAP = 9;
    static final int WIDTH = 224;
    static final int HEIGHT = 80;

    private SurfaceControlViewHost viewHost;
    private boolean used;
    private Messenger softwareHost;
    private String softwareNonce;

    @Override public IBinder onBind(Intent intent) {
        int owner = intent.getIntExtra(ProbeService.OWNER, -1);
        if (owner <= 0 || owner == Process.myUid()) return null;
        return new Messenger(new Handler(Looper.getMainLooper(), request -> {
            if (request.sendingUid != owner) return true;
            if (!used && request.replyTo != null && (request.what == CREATE || request.what == DRAW_SOFTWARE)) {
                used = true;
                if (request.what == CREATE) createSurface(request);
                else {
                    try { createSoftwareFrame(request); }
                    catch (RuntimeException error) {
                        var result = new Bundle();
                        result.putString("error", error.getClass().getSimpleName());
                        reply(request.replyTo, ERROR, request.getData().getString("nonce"), result);
                    }
                }
            } else if (request.what == TAP && softwareHost != null && softwareNonce.equals(request.getData().getString("nonce"))) {
                int x = request.getData().getInt("x", -1);
                int y = request.getData().getInt("y", -1);
                if (x >= 0 && x < WIDTH && y >= 0 && y < HEIGHT) reply(softwareHost, CLICK, softwareNonce, new Bundle());
            }
            return true;
        })).getBinder();
    }

    private void createSoftwareFrame(Message request) {
        String nonce = request.getData().getString("nonce");
        if (nonce == null) return;
        Bitmap bitmap = Bitmap.createBitmap(WIDTH, HEIGHT, Bitmap.Config.ARGB_8888);
        try {
            var canvas = new Canvas(bitmap);
            canvas.drawColor(0xff1565c0);
            var paint = new Paint(Paint.ANTI_ALIAS_FLAG);
            paint.setColor(Color.WHITE);
            paint.setTextSize(17);
            paint.setTextAlign(Paint.Align.CENTER);
            canvas.drawText("Isolated software view", WIDTH / 2f, 46, paint);
            int[] pixels = new int[WIDTH * HEIGHT];
            bitmap.getPixels(pixels, 0, WIDTH, 0, 0, WIDTH, HEIGHT);
            var result = new Bundle();
            result.putIntArray("pixels", pixels);
            softwareHost = request.replyTo;
            softwareNonce = nonce;
            reply(softwareHost, FRAME, softwareNonce, result);
        } finally { bitmap.recycle(); }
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
