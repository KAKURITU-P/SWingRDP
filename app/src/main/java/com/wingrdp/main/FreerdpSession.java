// SPDX-License-Identifier: Apache-2.0
package com.wingrdp.main;

import android.view.Surface;

/** JNI contract from WingRDP FreerdpSession.kt at f2656aa0. */
public final class FreerdpSession {
    static { System.loadLibrary("wingrdp"); }
    public interface Listener {
        void connected(FreerdpSession session, int width, int height, boolean certificateExceptionUsed);
        void disconnected(FreerdpSession session, String reason);
        void desktopResized(FreerdpSession session, int width, int height);
        void cursorBitmap(FreerdpSession session, byte[] rgba, int hotX, int hotY, int width, int height);
        void cursorPos(FreerdpSession session, int x, int y);
        void cursorVisibility(FreerdpSession session, boolean visible);
        void certificateRejected(FreerdpSession session, String host, int port, String fingerprint,
                                 String subject, String issuer, String notBefore, String notAfter,
                                 int flags, int reasons);
    }
    private final Listener listener;

    public FreerdpSession(Listener listener) { this.listener = listener; }
    public static void requireNativeLibrary() { /* Class initialization verifies the native loader. */ }

    public void connect(Surface surface, String host, int port, String username, String password,
                        String domain, int width, int height, String directory, int quality,
                        int qualityCustom, boolean audio, int audioQuality, int keyboardLayout,
                        int keyboardType, String fingerprint) {
        int status = nativeConnect(surface, host, port, username, password, domain, width, height,
            directory, quality, qualityCustom, audio, audioQuality, false, keyboardLayout,
            keyboardType, fingerprint);
        if (status != 0) onDisconnected("nativeConnect failed (" + status + ")");
    }

    public void onConnected(int width, int height, boolean certificateExceptionUsed) {
        listener.connected(this, width, height, certificateExceptionUsed);
    }
    public void onDisconnected(String reason) { listener.disconnected(this, reason); }
    public void onDesktopResized(int width, int height) { listener.desktopResized(this, width, height); }
    public void onCursorBitmap(byte[] rgba, int hotX, int hotY, int width, int height) {
        listener.cursorBitmap(this, rgba, hotX, hotY, width, height);
    }
    public void onCursorPos(int x, int y) { listener.cursorPos(this, x, y); }
    public void onCursorHide() { listener.cursorVisibility(this, false); }
    public void onCursorDefault() { listener.cursorVisibility(this, true); }
    public void onRemoteClipboardChanged(String text) {}
    public void onCertificateRejected(String host, int port, String fingerprint, String subject,
                                      String issuer, String notBefore, String notAfter,
                                      int flags, int reasons) {
        listener.certificateRejected(this, host, port, fingerprint, subject, issuer,
            notBefore, notAfter, flags, reasons);
    }

    private native int nativeConnect(Surface surface, String host, int port, String username,
        String password, String domain, int width, int height, String directory, int quality,
        int qualityCustom, boolean audio, int audioQuality, boolean udp, int keyboardLayout,
        int keyboardType, String fingerprint);
    public native void nativeDisconnect();
    public native void nativeSetSurface(Surface surface);
    public native void nativeResetInput();
    public native void nativeKey(int scanCode, boolean down, boolean extended);
    public native void nativeUnicodeKey(int codePoint);
    public native void nativeMouseMove(int x, int y);
    public native void nativeWheel(int dx, int dy);
    public native void nativeButton(int button, boolean down);
}
