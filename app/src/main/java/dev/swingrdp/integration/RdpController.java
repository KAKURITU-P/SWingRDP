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
    record Address(String host, int port, String user, String domain, String fingerprint) {
        Address(String host, int port, String user, String domain) {
            this(host, port, user, domain, "");
        }
    }
    record Pointer(byte[] rgba, int cursorWidth, int cursorHeight, int hotX, int hotY, int x, int y, boolean visible,
                   int desktopWidth, int desktopHeight) {}
    record ApprovedCertificate(String host, int port, String fingerprint, String subject, String issuer) {}
    private record Attempt(Address address, String password, int width, int height, String directory,
                           int quality, int qualityCustom, boolean audio, int audioQuality,
                           int keyboardLayout, int keyboardType) {}
    private record PendingTrust(String host, int port, String fingerprint, String subject, String issuer) {}

    private final InputDispatcher dispatcher;
    private final SurfaceBinding<Surface> output = new SurfaceBinding<>();
    private final ExecutorService serial = Executors.newSingleThreadExecutor();
    private final Handler main = new Handler(Looper.getMainLooper());
    private Consumer<String> observer;
    private Consumer<Boolean> lifetimeObserver;
    private long transportId;
    private String status = "Disconnected";
    private Address lastAddress = new Address("", 3389, "", "");
    private Attempt lastAttempt;
    private Attempt pending;
    private Attempt certificateRetry;
    private PendingTrust pendingTrust;
    private ApprovedCertificate certificateToSave;
    private CertificateRejection certificateReview;
    private FreerdpSession current;
    private boolean stopping;
    private boolean ready;
    private int desktopWidth = 16;
    private int desktopHeight = 9;
    private Consumer<Pointer> pointerObserver;
    private byte[] pointerBitmap;
    private int cursorWidth, cursorHeight;
    private int hotX, hotY, pointerX, pointerY;
    private boolean pointerVisible;
    private boolean serverPosition;
    private NativeSink sink;

    void observePointer(Consumer<Pointer> listener) { pointerObserver = listener; showPointer(); }
    void unobservePointer(Consumer<Pointer> listener) { if (pointerObserver == listener) pointerObserver = null; }

    private void showPointer() {
        if (pointerObserver != null) pointerObserver.accept(ready ?
            new Pointer(pointerBitmap, cursorWidth, cursorHeight, hotX, hotY, pointerX, pointerY, pointerVisible, desktopWidth, desktopHeight) : null);
    }

    RdpController(InputDispatcher dispatcher) { this.dispatcher = dispatcher; }

    Address lastAddress() { return lastAddress; }
    CertificateRejection certificateReview() { return certificateReview; }
    void dismissCertificate(CertificateRejection review) {
        if (certificateReview == review) certificateReview = null;
    }

    void retryWithCertificate(CertificateRejection review) {
        if (current != null || lastAttempt == null || review == null ||
            certificateReview != review || !review.getCanTrust()) return;
        var address = lastAttempt.address();
        if (!review.matchesEndpoint(address.host(), address.port())) return;
        var approved = new Address(address.host(), address.port(), address.user(),
            address.domain(), review.getNormalizedFingerprint());
        pendingTrust = new PendingTrust(
            CertificateTrust.INSTANCE.normalizeHost(review.getHost()), review.getPort(),
            review.getNormalizedFingerprint(), review.getSubject(), review.getIssuer());
        certificateRetry = new Attempt(approved, lastAttempt.password(), lastAttempt.width(),
            lastAttempt.height(), lastAttempt.directory(), lastAttempt.quality(),
            lastAttempt.qualityCustom(), lastAttempt.audio(), lastAttempt.audioQuality(),
            lastAttempt.keyboardLayout(), lastAttempt.keyboardType());
        certificateReview = null;
        launch(certificateRetry);
    }

    ApprovedCertificate takeCertificateToSave() {
        ApprovedCertificate result = certificateToSave;
        certificateToSave = null;
        return result;
    }
    boolean isActive() { return current != null; }
    boolean isConnected() { return ready; }
    int desktopWidth() { return desktopWidth; }
    int desktopHeight() { return desktopHeight; }
    float desktopAspect() { return (float)desktopWidth / desktopHeight; }
    void observe(Consumer<String> listener) { observer = listener; listener.accept(status); }
    void unobserve(Consumer<String> listener) { if (observer == listener) observer = null; }
    void observeLifetime(Consumer<Boolean> listener) {
        lifetimeObserver = listener;
        listener.accept(isActive());
    }
    void unobserveLifetime(Consumer<Boolean> listener) {
        if (lifetimeObserver == listener) lifetimeObserver = null;
    }
    private void show(String value) {
        status = value;
        if (lifetimeObserver != null) lifetimeObserver.accept(isActive());
        if (observer != null) observer.accept(value);
    }

    void trace(String event) {
        android.util.Log.i("SWingRdpLifecycle", event + " transport=" + transportId + " active=" + isActive());
    }

    void attach(Object owner, Surface target) { output.attach(owner, target, this::renderTo); }
    void detach(Object owner) { output.detach(owner, this::renderTo); }
    private void renderTo(Surface target) { if (current != null) current.nativeSetSurface(target); }

    boolean start(Address address, String password, int width, int height, String directory,
                  int quality, int qualityCustom, boolean audio, int audioQuality,
                  int keyboardLayout, int keyboardType) {
        if (current != null) return false;
        lastAddress = address;
        // Bound negotiated desktop size independently of future device layout changes.
        lastAttempt = new Attempt(address, password, Math.min(3840, Math.max(640, width)),
            Math.min(2160, Math.max(480, height)), directory, quality, qualityCustom,
            audio, audioQuality, keyboardLayout, keyboardType);
        launch(lastAttempt);
        return true;
    }

    void reconnect(int quality, int qualityCustom, boolean audio, int audioQuality,
                   int keyboardLayout, int keyboardType, String trustedFingerprint) {
        if (lastAttempt == null) {
            show("Enter connection settings to connect");
            return;
        }
        var previous = lastAttempt.address();
        var address = new Address(previous.host(), previous.port(), previous.user(),
            previous.domain(), trustedFingerprint == null ? "" : trustedFingerprint);
        lastAttempt = new Attempt(address, lastAttempt.password(),
            lastAttempt.width(), lastAttempt.height(), lastAttempt.directory(),
            quality, qualityCustom, audio, audioQuality, keyboardLayout, keyboardType);
        if (current == null) {
            launch(lastAttempt);
        } else {
            pending = lastAttempt;
            disconnectCurrent();
        }
    }

    void stop() {
        pending = null;
        lastAttempt = null;
        pendingTrust = null;
        certificateReview = null;
        disconnectCurrent();
    }

    private void launch(Attempt attempt) {
        certificateReview = null;
        if (attempt != certificateRetry) {
            certificateRetry = null;
            pendingTrust = null;
        }
        try { FreerdpSession.requireNativeLibrary(); }
        catch (LinkageError error) {
            lastAttempt = null;
            show("FreeRDP is unavailable on this device");
            return;
        }
        var session = new FreerdpSession(this);
        current = session;
        transportId++;
        trace("start");
        pointerBitmap = null;
        hotX = hotY = pointerX = pointerY = 0;
        pointerVisible = true;
        serverPosition = false;
        stopping = false;
        show("Connecting…");
        serial.execute(() -> {
            try {
                var address = attempt.address();
                session.connect(null, address.host(), address.port(), address.user(), attempt.password(),
                    address.domain(), attempt.width(), attempt.height(), attempt.directory(),
                    attempt.quality(), attempt.qualityCustom(), attempt.audio(),
                    attempt.audioQuality(), attempt.keyboardLayout(), attempt.keyboardType(),
                    address.fingerprint());
            } catch (RuntimeException error) {
                disconnected(session, "Connection setup failed");
            }
        });
    }

    private void disconnectCurrent() {
        var session = current;
        if (session == null || stopping) return;
        stopping = true;
        trace("explicit-stop");
        ready = false;
        dispatcher.setSink(null);
        show("Disconnecting…");
        serial.execute(session::nativeDisconnect);
    }

    @Override public void connected(FreerdpSession session, int width, int height, boolean certificateExceptionUsed) {
        main.post(() -> {
            if (session != current || stopping) return;
            desktopWidth = Math.max(1, width);
            desktopHeight = Math.max(1, height);
            output.bindCurrent(this::renderTo);
            pointerX = serverPosition ? clamp(pointerX, desktopWidth) : desktopWidth / 2;
            pointerY = serverPosition ? clamp(pointerY, desktopHeight) : desktopHeight / 2;
            sink = new NativeSink(session, desktopWidth, desktopHeight, pointerX, pointerY);
            dispatcher.setSink(sink);
            ready = true;
            trace("authenticated");
            if (certificateRetry != null && certificateExceptionUsed) {
                lastAttempt = certificateRetry;
                lastAddress = certificateRetry.address();
            }
            if (certificateExceptionUsed && pendingTrust != null) {
                PendingTrust approved = pendingTrust;
                if (CertificateTrust.INSTANCE.normalizeHost(lastAddress.host())
                        .equals(approved.host()) && lastAddress.port() == approved.port()) {
                    certificateToSave = new ApprovedCertificate(
                        approved.host(), approved.port(), approved.fingerprint(),
                        approved.subject(), approved.issuer());
                }
            }
            pendingTrust = null;
            certificateRetry = null;
            show("Connected");
            showPointer();
        });
    }

    @Override public void disconnected(FreerdpSession session, String reason) {
        main.post(() -> {
            if (session != current) return;
            trace(stopping ? "closed-by-client" : "closed-by-engine");
            dispatcher.setSink(null);
            current = null;
            sink = null;
            ready = false;
            stopping = false;
            String prefix = "certificate rejected: ";
            boolean rejected = reason.startsWith(prefix);
            if (rejected) {
                pending = null;
            } else {
                certificateReview = null;
            }
            var next = pending;
            pending = null;
            certificateRetry = null;
            pendingTrust = null;
            showPointer();
            if (next != null) launch(next);
            else show("Disconnected: " + reason);
        });
    }

    @Override public void certificateRejected(FreerdpSession session, String host, int port,
                                             String fingerprint, String subject, String issuer,
                                             String notBefore, String notAfter, int flags,
                                             int reasons) {
        main.post(() -> {
            if (session != current) return;
            certificateReview = new CertificateRejection(
                host, port, fingerprint, subject, issuer, notBefore, notAfter, flags, reasons);
        });
    }

    @Override public void desktopResized(FreerdpSession session, int width, int height) {
        main.post(() -> {
            if (session != current || stopping || width <= 0 || height <= 0) return;
            desktopWidth = width;
            desktopHeight = height;
            pointerX = clamp(pointerX, width);
            pointerY = clamp(pointerY, height);
            if (sink != null) sink.resize(width, height);
            if (ready) show("Connected");
            showPointer();
        });
    }

    @Override public void cursorBitmap(FreerdpSession session, byte[] rgba, int x, int y, int width, int height) {
        if (width < 1 || width > 512 || height < 1 || height > 512 || rgba.length != width * height * 4) return;
        main.post(() -> {
            if (session != current || stopping) return;
            pointerBitmap = rgba;
            cursorWidth = width;
            cursorHeight = height;
            hotX = clamp(x, width);
            hotY = clamp(y, height);
            pointerVisible = true;
            showPointer();
        });
    }

    @Override public void cursorPos(FreerdpSession session, int x, int y) {
        main.post(() -> {
            if (session != current || stopping) return;
            serverPosition = true;
            pointerX = ready ? clamp(x, desktopWidth) : x;
            pointerY = ready ? clamp(y, desktopHeight) : y;
            if (sink != null) sink.serverPosition(pointerX, pointerY);
            showPointer();
        });
    }

    @Override public void cursorVisibility(FreerdpSession session, boolean visible) {
        main.post(() -> {
            if (session != current || stopping) return;
            if (visible) { pointerBitmap = null; hotX = hotY = 0; }
            pointerVisible = visible;
            showPointer();
        });
    }

    private static int clamp(long value, int extent) { return (int)Math.max(0, Math.min(extent - 1, value)); }

    private final class NativeSink implements InputDispatcher.Sink {
        private final FreerdpSession session;
        private int width;
        private int height;
        private int x;
        private int y;

        NativeSink(FreerdpSession session, int width, int height, int x, int y) {
            this.session = session;
            this.width = Math.max(1, width);
            this.height = Math.max(1, height);
            this.x = clamp(x, width);
            this.y = clamp(y, height);
        }

        @Override public boolean resetQueuedInput() { session.nativeResetInput(); return true; }
        public void key(int code, boolean down, boolean extended) { session.nativeKey(code, down, extended); }
        public void button(int button, boolean down) { session.nativeButton(button, down); }
        public synchronized void move(int dx, int dy) {
            position(clamp(x + 2L * dx, width), clamp(y + 2L * dy, height));
        }
        public synchronized void position(int nextX, int nextY) {
            serverPosition(nextX, nextY);
            session.nativeMouseMove(x, y);
            int sentX = x, sentY = y;
            main.post(() -> {
                if (current != session || stopping) return;
                pointerX = clamp(sentX, desktopWidth);
                pointerY = clamp(sentY, desktopHeight);
                showPointer();
            });
        }
        synchronized void serverPosition(int nextX, int nextY) { x = clamp(nextX, width); y = clamp(nextY, height); }
        synchronized void resize(int w, int h) { width = w; height = h; serverPosition(x, y); }
        public void wheel(int dx, int dy) { session.nativeWheel(clampWheel(dx), clampWheel(dy)); }
        public void unicode(int codePoint) { session.nativeUnicodeKey(codePoint); }
        private static int clampWheel(int value) { return Math.max(-2400, Math.min(value, 2400)); }
    }
}
