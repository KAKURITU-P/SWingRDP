// SPDX-License-Identifier: Apache-2.0
package com.wingrdp.main;

import android.view.Surface;

/** JNI contract from WingRDP FreerdpSession.kt at f2656aa0. */
public final class FreerdpSession {
    static { System.loadLibrary("wingrdp"); }
    public interface Listener {
        void connected(FreerdpSession session, int width, int height);
        void disconnected(FreerdpSession session, String reason);
    }
    private final Listener listener;

    public FreerdpSession(Listener listener) { this.listener = listener; }
    public static void requireNativeLibrary() { /* Class initialization verifies the native loader. */ }

    public void connect(Surface surface, String host, int port, String username, String password,
                        String domain, int width, int height, String directory) {
        int status = nativeConnect(surface, host, port, username, password, domain, width, height,
            directory, 0, 0, false, 0, false);
        if (status != 0) onDisconnected("nativeConnect failed (" + status + ")");
    }

    public void onConnected(int width, int height) { listener.connected(this, width, height); }
    public void onDisconnected(String reason) { listener.disconnected(this, reason); }
    public void onCursorBitmap(byte[] rgba, int hotX, int hotY, int width, int height) {}
    public void onCursorPos(int x, int y) {}
    public void onCursorHide() {}
    public void onCursorDefault() {}
    public void onRemoteClipboardChanged(String text) {}

    private native int nativeConnect(Surface surface, String host, int port, String username,
        String password, String domain, int width, int height, String directory, int quality,
        int qualityCustom, boolean audio, int audioQuality, boolean udp);
    public native void nativeDisconnect();
    public native void nativeSetSurface(Surface surface);
    public native void nativeResetInput();
    public native void nativeKey(int scanCode, boolean down, boolean extended);
    public native void nativeUnicodeKey(int codePoint);
    public native void nativeMouseMove(int x, int y);
    public native void nativeWheel(int dx, int dy);
    public native void nativeButton(int button, boolean down);
}
