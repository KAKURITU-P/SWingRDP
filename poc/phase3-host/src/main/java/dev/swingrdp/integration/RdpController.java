// SPDX-License-Identifier: Apache-2.0
package dev.swingrdp.integration;

import android.os.Handler;
import android.os.Looper;
import android.view.Surface;
import com.wingrdp.main.FreerdpSession;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

/** One RDP connection owns the rendering surface; changing input sources never changes that connection. */
final class RdpController implements FreerdpSession.Listener, AutoCloseable {
    private final InputDispatcher dispatcher;
    private final Consumer<String> status;
    private final ExecutorService serial = Executors.newSingleThreadExecutor();
    private final Handler main = new Handler(Looper.getMainLooper());
    private FreerdpSession current;
    private boolean stopping;
    private int sizeX;
    private int sizeY;

    RdpController(InputDispatcher dispatcher, Consumer<String> status) {
        this.dispatcher = dispatcher;
        this.status = status;
    }

    void start(Surface surface, String host, int port, String user, String password, String domain,
               int width, int height, String directory) {
        if (current != null) return;
        try { FreerdpSession.requireNativeLibrary(); }
        catch (LinkageError error) { status.accept("FreeRDP is unavailable on this ABI"); return; }
        var session = new FreerdpSession(this);
        current = session;
        stopping = false;
        sizeX = width;
        sizeY = height;
        status.accept("Connecting…");
        serial.execute(() -> session.connect(surface, host, port, user, password, domain,
            width, height, directory));
    }

    void stop() {
        var session = current;
        if (session == null || stopping) return;
        stopping = true;
        dispatcher.setSink(null);
        status.accept("Disconnecting…");
        serial.execute(session::nativeDisconnect);
    }

    @Override public void connected(FreerdpSession session) {
        main.post(() -> {
            if (session != current || stopping) return;
            dispatcher.setSink(new NativeSink(session, sizeX, sizeY));
            status.accept("Connected");
        });
    }

    @Override public void disconnected(FreerdpSession session, String reason) {
        main.post(() -> {
            if (session != current) return;
            dispatcher.setSink(null);
            current = null;
            stopping = false;
            status.accept("Disconnected: " + reason);
        });
    }

    @Override public void close() { stop(); serial.shutdown(); }

    private static final class NativeSink implements InputDispatcher.Sink {
        private final FreerdpSession session;
        private final int width;
        private final int height;
        private int x;
        private int y;

        NativeSink(FreerdpSession session, int width, int height) {
            this.session = session;
            this.width = width;
            this.height = height;
            x = width / 2;
            y = height / 2;
        }
        public void key(int scanCode, boolean down, boolean extended) {
            session.nativeKey(scanCode, down, extended);
        }
        public void button(int button, boolean down) { session.nativeButton(button, down); }
        public void move(int dx, int dy) {
            x = (int) Math.max(0, Math.min(width - 1, x + 2L * dx));
            y = (int) Math.max(0, Math.min(height - 1, y + 2L * dy));
            session.nativeMouseMove(x, y);
        }
        public void wheel(int dx, int dy) { session.nativeWheel(clampWheel(dx), clampWheel(dy)); }
        public void unicode(int codePoint) { session.nativeUnicodeKey(codePoint); }
        private static int clampWheel(int value) { return Math.max(-2400, Math.min(value, 2400)); }
    }
}
