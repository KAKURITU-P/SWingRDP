// SPDX-License-Identifier: Apache-2.0
package dev.swingrdp.integration;

import android.os.Handler;
import android.os.Looper;
import android.view.Surface;
import com.wingrdp.main.FreerdpSession;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

/** Main-thread control of a process-owned RDP connection. A rendering target is optional. */
final class RdpController implements FreerdpSession.Listener {
    record Address(String host, int port, String user, String domain) {}
    private record Attempt(Address address, String password, int width, int height, String directory) {}

    private final InputDispatcher dispatcher;
    private final SurfaceBinding<Surface> output = new SurfaceBinding<>();
    private final ExecutorService serial = Executors.newSingleThreadExecutor();
    private final Handler main = new Handler(Looper.getMainLooper());
    private Consumer<String> observer;
    private String status = "Disconnected";
    private Address lastAddress = new Address("", 3389, "", "");
    private Attempt lastAttempt;
    private Attempt pending;
    private FreerdpSession current;
    private boolean stopping;

    RdpController(InputDispatcher dispatcher) { this.dispatcher = dispatcher; }

    Address lastAddress() { return lastAddress; }
    void observe(Consumer<String> listener) { observer = listener; listener.accept(status); }
    void unobserve(Consumer<String> listener) { if (observer == listener) observer = null; }
    private void show(String value) { status = value; if (observer != null) observer.accept(value); }

    void attach(Object owner, Surface target) { output.attach(owner, target, this::renderTo); }
    void detach(Object owner) { output.detach(owner, this::renderTo); }
    private void renderTo(Surface target) { if (current != null) current.nativeSetSurface(target); }

    boolean start(Address address, String password, int width, int height, String directory) {
        if (current != null) return false;
        lastAddress = address;
        // Bound negotiated desktop size independently of future device layout changes.
        lastAttempt = new Attempt(address, password, Math.min(3840, Math.max(640, width)),
            Math.min(2160, Math.max(480, height)), directory);
        launch(lastAttempt);
        return true;
    }

    void reconnect() {
        if (lastAttempt == null) {
            show("Enter connection settings to connect");
        } else if (current == null) {
            launch(lastAttempt);
        } else {
            pending = lastAttempt;
            disconnectCurrent();
        }
    }

    void stop() {
        pending = null;
        lastAttempt = null;
        disconnectCurrent();
    }

    private void launch(Attempt attempt) {
        try { FreerdpSession.requireNativeLibrary(); }
        catch (LinkageError error) {
            lastAttempt = null;
            show("FreeRDP is unavailable on this device");
            return;
        }
        var session = new FreerdpSession(this);
        current = session;
        stopping = false;
        show("Connecting…");
        serial.execute(() -> {
            try {
                var address = attempt.address();
                session.connect(null, address.host(), address.port(), address.user(), attempt.password(),
                    address.domain(), attempt.width(), attempt.height(), attempt.directory());
            } catch (RuntimeException error) {
                disconnected(session, "Connection setup failed");
            }
        });
    }

    private void disconnectCurrent() {
        var session = current;
        if (session == null || stopping) return;
        stopping = true;
        dispatcher.setSink(null);
        show("Disconnecting…");
        serial.execute(session::nativeDisconnect);
    }

    @Override public void connected(FreerdpSession session, int width, int height) {
        main.post(() -> {
            if (session != current || stopping) return;
            output.bindCurrent(this::renderTo);
            dispatcher.setSink(new NativeSink(session, width, height));
            show("Connected");
        });
    }

    @Override public void disconnected(FreerdpSession session, String reason) {
        main.post(() -> {
            if (session != current) return;
            dispatcher.setSink(null);
            current = null;
            stopping = false;
            var next = pending;
            pending = null;
            if (next != null) launch(next);
            else show("Disconnected: " + reason);
        });
    }

    private static final class NativeSink implements InputDispatcher.Sink {
        private final FreerdpSession session;
        private final int width;
        private final int height;
        private int x;
        private int y;

        NativeSink(FreerdpSession session, int width, int height) {
            this.session = session;
            this.width = Math.max(1, width);
            this.height = Math.max(1, height);
            x = width / 2;
            y = height / 2;
        }

        @Override public boolean resetQueuedInput() { session.nativeResetInput(); return true; }
        public void key(int code, boolean down, boolean extended) { session.nativeKey(code, down, extended); }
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
