// SPDX-License-Identifier: Apache-2.0
package dev.swingrdp.test;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Intent;
import android.os.Bundle;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.lang.reflect.Method;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;

public final class LocalSmoke extends Instrumentation {
    private boolean captureScreenshots;
    private String suite = "";
    private Bundle options;

    @Override public void onCreate(Bundle arguments) {
        super.onCreate(arguments);
        options = arguments == null ? new Bundle() : arguments;
        captureScreenshots = arguments != null && "true".equals(arguments.getString("screenshots"));
        if (arguments != null) suite = arguments.getString("suite", "");
        start();
    }

    @Override public void onStart() {
        var result = new Bundle();
        try {
            var app = getTargetContext();
            if ("runtime-install".equals(suite)) {
                RuntimeInstallSmoke.run(this, app, options.getString("expected", ""),
                    "true".equals(options.getString("network")), "true".equals(options.getString("stage")));
                finish(Activity.RESULT_OK, stream("PASS: Runtime installation suite"));
                return;
            }
            if ("standard".equals(suite)) {
                RuntimeSmoke.standardPad(this, app);
                finish(Activity.RESULT_OK, stream("PASS: Standard Input suite"));
                return;
            }
            var display = new Intent().setClassName(app, "dev.swingrdp.integration.DisplayActivity");
            var activity = startActivitySync(display.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            waitForIdleSync();
            if ("fold".equals(suite)) {
                WorkspaceSmoke.run(this, activity);
                finish(Activity.RESULT_OK, stream("PASS: Fold geometry suite"));
                return;
            }
            if ("haptics".equals(suite)) {
                RuntimeSmoke.haptics(this, activity);
                finish(Activity.RESULT_OK, stream("PASS: Haptics controls and keyboard taps"));
                return;
            }
            var owner = app.getClassLoader().loadClass("dev.swingrdp.integration.HostRuntime");
            var controllerField = owner.getDeclaredField("rdp");
            var listenerField = owner.getDeclaredField("legacy");
            controllerField.setAccessible(true);
            listenerField.setAccessible(true);
            Object controller = controllerField.get(null);
            Object listener = listenerField.get(null);
            testProfiles(app);
            android.os.SystemClock.sleep(300);
            capture(activity.getWindow(), "connections");
            testInstalledInputs(app);
            testLegacy(owner, listener);
            RuntimeSmoke.geometry(app);
            RuntimeSmoke.cursor(this, app);
            if ("tls".equals(suite)) {
                testTls(activity, controller);
                finish(Activity.RESULT_OK, stream("PASS: TLS suite"));
                return;
            }
            var recreated = addMonitor("dev.swingrdp.integration.DisplayActivity", null, false);
            testTransport(activity, owner, controller, listener);
            if ("ux".equals(suite)) {
                finish(Activity.RESULT_OK, stream("PASS: inline Input selector suite"));
                return;
            }
            if ("guest-update".equals(suite)) {
                finish(Activity.RESULT_OK, stream("PASS: guest version update suite"));
                return;
            }
            if ("panes".equals(suite)) {
                finish(Activity.RESULT_OK, stream("Finished APK pane suite. See per-package results."));
                return;
            }
            var tlsActivity = waitForMonitorWithTimeout(recreated, 5000);
            if (tlsActivity == null) throw new AssertionError("Display Activity did not recreate");
            sendStatus(0, stream("PASS: TCP ownership, Input handoff, and pending transport survived Activity recreation"));
            testTls(tlsActivity, controller);
            result.putString("stream", "PASS: TCP opt-in, exclusive owner, Input handoff, disable; "
                + "same pending RDP transport after Input handoff and Activity recreation; reconnect and disconnect.\n");
            finish(Activity.RESULT_OK, result);
        } catch (Throwable error) {
            result.putString("stream", android.util.Log.getStackTraceString(error));
            finish(Activity.RESULT_CANCELED, result);
        }
    }

    private void testProfiles(android.content.Context app) throws Exception {
        var loader = app.getClassLoader();
        var store = loader.loadClass("dev.swingrdp.integration.ProfileStore");
        var field = store.getDeclaredField("INSTANCE");
        field.setAccessible(true);
        Object instance = field.get(null);
        var load = method(store, "load", android.content.Context.class);
        var save = method(store, "save", android.content.Context.class, java.util.List.class);
        var original = (java.util.List<?>) load.invoke(instance, app);
        var profile = loader.loadClass(store.getName() + "$Profile")
            .getDeclaredConstructor(String.class, String.class, String.class, String.class, int.class,
                String.class, String.class, String.class);
        profile.setAccessible(true);
        var test = java.util.List.of(profile.newInstance("Loopback smoke", "example.invalid", "mock-user",
            "mock-password", 3389, "", "1024x768", ""));
        try {
            save.invoke(instance, app, test);
            if (!test.equals(load.invoke(instance, app))) throw new AssertionError("Profile round trip failed");
            String blob = app.getSharedPreferences("profiles_secure", 0).getString("encrypted_profiles", "");
            if (blob.isEmpty() || blob.contains("mock-password") || blob.contains("example.invalid"))
                throw new AssertionError("Profile stored as plaintext");
        } finally {
            save.invoke(instance, app, original);
        }
        sendStatus(0, stream("PASS: Profile encryption round trip"));
    }

    private void capture(android.view.Window window, String name) throws Exception {
        if (!captureScreenshots) return;
        var result = new java.util.concurrent.CompletableFuture<android.graphics.Bitmap>();
        runOnMainSync(() -> {
            var decor = window.getDecorView();
            var frame = android.graphics.Bitmap.createBitmap(decor.getWidth(), decor.getHeight(),
                android.graphics.Bitmap.Config.ARGB_8888);
            android.view.PixelCopy.request(window, frame, code -> {
                if (code == android.view.PixelCopy.SUCCESS) result.complete(frame);
                else {
                    frame.recycle();
                    result.completeExceptionally(new IllegalStateException("Window capture failed: " + code));
                }
            }, new android.os.Handler(android.os.Looper.getMainLooper()));
        });
        var bitmap = result.get(4, java.util.concurrent.TimeUnit.SECONDS);
        try (var buffer = new java.io.ByteArrayOutputStream()) {
            if (!bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, buffer)) return;
            var status = new Bundle();
            status.putString("screenshot_" + name, android.util.Base64.encodeToString(buffer.toByteArray(), android.util.Base64.NO_WRAP));
            sendStatus(0, status);
        } catch (java.io.IOException error) {
            throw new IllegalStateException(error);
        } finally {
            bitmap.recycle();
        }
    }

    // X.224 connection confirm selecting TLS-based RDP security.
    private static final byte[] TLS_NEGOTIATION = { 3, 0, 0, 19, 14, (byte) 0xd0, 0, 0, 0x12, 0x34, 0,
        2, 0, 8, 0, 1, 0, 0, 0 };

    private static javax.net.ssl.SSLSocket openTls(javax.net.ssl.SSLContext context, Socket peer, int port) throws Exception {
        var secure = (javax.net.ssl.SSLSocket) context.getSocketFactory().createSocket(peer, "127.0.0.1", port, false);
        try {
            secure.setUseClientMode(false);
            secure.setEnabledProtocols(new String[] { "TLSv1.2" });
            secure.setSoTimeout(4000);
            secure.startHandshake();
            return secure;
        } catch (Exception error) {
            secure.close();
            throw error;
        }
    }

    private void testTls(Activity activity, Object controller) throws Exception {
        var context = getTargetContext();
        var type = controller.getClass();
        var addressType = context.getClassLoader().loadClass(type.getName() + "$Address");
        var address = addressType.getDeclaredConstructor(String.class, int.class, String.class, String.class, String.class);
        address.setAccessible(true);
        var keyStore = java.security.KeyStore.getInstance("PKCS12");
        char[] pass = "local-test-only".toCharArray();
        try (var input = getContext().getAssets().open("loopback-tls.p12")) { keyStore.load(input, pass); }
        var managers = javax.net.ssl.KeyManagerFactory.getInstance(javax.net.ssl.KeyManagerFactory.getDefaultAlgorithm());
        managers.init(keyStore, pass);
        var tls = javax.net.ssl.SSLContext.getInstance("TLS");
        tls.init(managers.getKeyManagers(), null, null);
        String fingerprint = String.format("%064x", new java.math.BigInteger(1,
            java.security.MessageDigest.getInstance("SHA-256").digest(keyStore.getCertificate("loopback").getEncoded())));
        var renderState = method(activity.getClass(), "renderState", String.class);
        var dialogField = activity.getClass().getDeclaredField("certificateDialog");
        dialogField.setAccessible(true);
        for (String pin : new String[] { "", "0".repeat(64), fingerprint }) {
            var status = new java.util.concurrent.LinkedBlockingQueue<String>();
            java.util.function.Consumer<String> observer = message -> {
                if (pin.isEmpty()) {
                    try { renderState.invoke(activity, message); }
                    catch (ReflectiveOperationException error) { throw new IllegalStateException(error); }
                }
                status.add(message);
            };
            sendStatus(0, stream("Loopback TLS case: " + (pin.isEmpty() ? "confirm" :
                pin.equals(fingerprint) ? "matching fingerprint" : "wrong fingerprint")));
            try (var server = new ServerSocket()) {
                server.bind(new InetSocketAddress("127.0.0.1", 0));
                server.setSoTimeout(4000);
                var endpoint = address.newInstance("127.0.0.1", server.getLocalPort(), "", "", pin);
                invokeMain(method(type, "observe", java.util.function.Consumer.class), controller, observer);
                status.clear();
                invokeMain(method(type, "start", addressType, String.class, int.class, int.class, String.class),
                    controller, endpoint, "", 1200, 900, context.getFilesDir().getAbsolutePath());
                try (var peer = server.accept()) {
                    assertNegotiation(peer);
                    peer.getOutputStream().write(TLS_NEGOTIATION);
                    try (var secure = openTls(tls, peer, server.getLocalPort())) {
                        if (pin.equals(fingerprint)) {
                            assertDesktopRequest(secure, 1200, 900);
                        } else {
                            String finalState = awaitDisconnected(status);
                            if (!finalState.contains("certificate rejected:") ||
                                !finalState.replace(":", "").toLowerCase(java.util.Locale.ROOT).contains(fingerprint))
                                throw new AssertionError("Expected certificate rejection and fingerprint: " + finalState);
                        }
                    }
                }
                if (pin.isEmpty()) {
                    var dialog = (android.app.AlertDialog) dialogField.get(activity);
                    if (dialog == null) throw new AssertionError("Untrusted certificate dialog missing");
                    android.os.SystemClock.sleep(350);
                    capture(dialog.getWindow(), "certificate");
                    runOnMainSync(() -> dialog.getButton(android.app.AlertDialog.BUTTON_POSITIVE).performClick());
                    try (var peer = server.accept()) {
                        assertNegotiation(peer);
                        peer.getOutputStream().write(TLS_NEGOTIATION);
                        try (var secure = openTls(tls, peer, server.getLocalPort())) {
                            assertDesktopRequest(secure, 1200, 900);
                        }
                    }
                    sendStatus(0, stream("Loopback TLS: user-approved retry sent desktop request"));
                    server.close();
                    invokeMain(method(type, "stop"), controller);
                    awaitDisconnected(status);
                    runOnMainSync(() -> {
                        try {
                            if (method(type, "takeCertificateToSave").invoke(controller) != null)
                                throw new AssertionError("A failed RDP attempt persisted its certificate");
                        } catch (Exception error) { throw new IllegalStateException(error); }
                    });
                } else if (pin.equals(fingerprint)) {
                    server.close();
                    invokeMain(method(type, "stop"), controller);
                    awaitDisconnected(status);
                }
            } finally {
                invokeMain(method(type, "unobserve", java.util.function.Consumer.class), controller, observer);
                invokeMain(method(type, "stop"), controller);
            }
        }
        sendStatus(0, stream("PASS: Loopback TLS 1.2, untrusted and wrong SHA-256 rejected, user-approved retry and exact SHA-256 permit post-TLS TPKT; client core requests 1200x900; unauthenticated retry does not save trust"));
    }

    private static void assertDesktopRequest(Socket socket, int width, int height) throws Exception {
        var input = new java.io.BufferedInputStream(socket.getInputStream(), 16_384);
        byte[] header = input.readNBytes(4);
        if (header.length != 4 || header[0] != 3 || header[1] != 0)
            throw new AssertionError("RDP TPKT not received after certificate approval");
        int length = ((header[2] & 255) << 8) | (header[3] & 255);
        if (length < 16 || length > 4096) throw new AssertionError("Unexpected RDP packet length");
        byte[] data = input.readNBytes(length - 4);
        // TS_UD_CS_CORE contains the actual requested client width and height, not the viewport size.
        for (int i = 0; i + 12 <= data.length; i++) {
            if (data[i] != 1 || (data[i + 1] & 255) != 0xc0 || data[i + 6] != 8 || data[i + 7] != 0) continue;
            int actualWidth = (data[i + 8] & 255) | ((data[i + 9] & 255) << 8);
            int actualHeight = (data[i + 10] & 255) | ((data[i + 11] & 255) << 8);
            if (actualWidth == width && actualHeight == height) return;
        }
        throw new AssertionError("Client core data missing requested desktop " + width + "x" + height);
    }
    private static String awaitDisconnected(java.util.concurrent.BlockingQueue<String> status) throws Exception {
        // FreeRDP can wait for the RDP activation deadline after a local TLS peer closes.
        long deadline = android.os.SystemClock.uptimeMillis() + 14000;
        while (android.os.SystemClock.uptimeMillis() < deadline) {
            String message = status.poll(250, java.util.concurrent.TimeUnit.MILLISECONDS);
            if (message != null && message.startsWith("Disconnected:")) return message;
        }
        throw new AssertionError("RDP session did not report disconnect");
    }

    private void testInstalledInputs(android.content.Context app) throws Exception {
        var loader = app.getClassLoader();
        var entry = loader.loadClass("dev.swingrdp.integration.InputCatalog$Entry");
        var installed = loader.loadClass("dev.swingrdp.integration.InstalledInput");
        var constructor = entry.getDeclaredConstructor(String.class, String.class, String.class,
            long.class, String.class, java.util.List.class);
        constructor.setAccessible(true);
        var verify = method(installed, "verifiedLaunch", android.content.Context.class, entry);
        String[] names = { "com.kakuritu.wingrdpad.vn", "com.kakuritu.wingrdpad.vol2" };
        String[] hashes = {
            "02a0a78f30f2b2ebed90913ec85fa8f5e31ef49d029d741d9ae3efd942fe7c2b",
            "2f8c8652dc7d19026102afa3d0b20b3e377762559cc3afe3a220a320c9a3b7a8"
        };
        var manager = app.getPackageManager();
        for (int i = 0; i < names.length; i++) {
            String name = names[i];
            android.content.pm.ApplicationInfo info;
            try { info = manager.getApplicationInfo(name, 0); }
            catch (android.content.pm.PackageManager.NameNotFoundException absent) { continue; }
            var archive = new java.io.File(info.sourceDir).toPath();
            var digest = java.security.MessageDigest.getInstance("SHA-256");
            try (var input = java.nio.file.Files.newInputStream(archive)) {
                byte[] buffer = new byte[65536];
                for (int count; (count = input.read(buffer)) != -1;) digest.update(buffer, 0, count);
            }
            String actual = String.format("%064x", new java.math.BigInteger(1, digest.digest()));
            Object reference = constructor.newInstance(name, name, "1.0.1", 3L, hashes[i], java.util.List.of());
            try {
                var intent = (Intent) verify.invoke(null, app, reference);
                if (!actual.equals(hashes[i]) || intent == null || info.uid == android.os.Process.myUid())
                    throw new AssertionError("Input identity mismatch");
                sendStatus(0, stream("Verified separate-UID original: " + name));
            } catch (java.lang.reflect.InvocationTargetException rejected) {
                if (actual.equals(hashes[i]) || !(rejected.getCause() instanceof java.io.IOException))
                    throw rejected;
                sendStatus(0, stream("Rejected different installed APK: " + name));
            }
        }
    }

    private static Bundle stream(String value) {
        var status = new Bundle();
        status.putString("stream", value + "\n");
        return status;
    }

    private void testLegacy(Class<?> owner, Object listener) throws Exception {
        try (var first = new Socket()) {
            try {
                first.connect(new InetSocketAddress("127.0.0.1", 3390), 750);
                throw new AssertionError("Legacy TCP should be disabled initially");
            } catch (java.net.ConnectException expected) {}
        }
        var type = listener.getClass();
        method(type, "start").invoke(listener);
        try (var peer = new Socket("127.0.0.1", 3390)) {
            peer.setSoTimeout(1500);
            assertConfig(peer);
            try (var extra = new Socket("127.0.0.1", 3390)) {
                extra.setSoTimeout(1500);
                assertClosed(extra);
            }
            method(owner, "replaceInput").invoke(null);
            assertClosed(peer);
            try (var replacement = new Socket("127.0.0.1", 3390)) {
                replacement.setSoTimeout(1500);
                assertConfig(replacement);
                method(type, "close").invoke(listener);
                assertClosed(replacement);
            }
        } finally {
            method(type, "close").invoke(listener);
        }
    }

    private void testTransport(Activity activity, Class<?> owner, Object controller, Object listener) throws Exception {
        var type = controller.getClass();
        var addressClass = getTargetContext().getClassLoader().loadClass(type.getName() + "$Address");
        var address = addressClass.getDeclaredConstructor(String.class, int.class, String.class, String.class);
        address.setAccessible(true);
        try (var server = new ServerSocket()) {
            server.bind(new InetSocketAddress("127.0.0.1", 0));
            server.setSoTimeout(4000);
            var endpoint = address.newInstance("127.0.0.1", server.getLocalPort(), "", "");
            invokeMain(method(type, "start", addressClass, String.class, int.class, int.class, String.class),
                controller, endpoint, "", 1024, 768, getTargetContext().getFilesDir().getAbsolutePath());
            try (var first = server.accept()) {
                assertNegotiation(first);
                waitForIdleSync();
                android.os.SystemClock.sleep(250);
                capture(activity.getWindow(), "workspace");
                if ("guest-update".equals(suite)) {
                    GuestUpdateSmoke.run(this, activity);
                    first.setSoTimeout(450);
                    try {
                        first.getInputStream().read();
                        throw new AssertionError("Original RDP transport changed during guest update");
                    } catch (SocketTimeoutException stillOpen) {}
                    server.setSoTimeout(350);
                    try (var duplicate = server.accept()) {
                        throw new AssertionError("Guest update opened another RDP transport");
                    } catch (SocketTimeoutException noNewSocket) {}
                    sendStatus(0, stream("PASS: original pending RDP transport survived rollback and commit"));
                    return;
                }
                if ("ux".equals(suite)) {
                    testSelector(activity, listener, first);
                    return;
                }
                if (!"core".equals(suite)) RuntimeSmoke.switchInputs(this, activity);
                if ("panes".equals(suite)) return;
                testInputHandoff(owner, listener);
                runOnMainSync(activity::recreate);
                waitForIdleSync();
                first.setSoTimeout(450);
                try {
                    first.getInputStream().read();
                    throw new AssertionError("Unexpected traffic or disconnect after Activity recreation");
                } catch (SocketTimeoutException stillOpen) {}
                server.setSoTimeout(350);
                try (var duplicate = server.accept()) {
                    throw new AssertionError("Activity recreation opened a second transport");
                } catch (SocketTimeoutException noNewSocket) {}
                server.setSoTimeout(4000);
                invokeMain(method(type, "reconnect"), controller);
                first.setSoTimeout(3000);
                awaitTransportClose(first);
                try (var second = server.accept()) {
                    assertNegotiation(second);
                    invokeMain(method(type, "stop"), controller);
                    awaitTransportClose(second);
                }
            } finally {
                invokeMain(method(type, "stop"), controller);
            }
        }
    }

    private void testSelector(Activity activity, Object listener, Socket rdpPeer) throws Exception {
        var selectorField = activity.getClass().getDeclaredField("inputSelection");
        var workspaceField = activity.getClass().getDeclaredField("workspace");
        var screenField = activity.getClass().getDeclaredField("screen");
        for (var field : java.util.List.of(selectorField, workspaceField, screenField)) field.setAccessible(true);
        var selector = selectorField.get(activity);
        var workspace = (android.view.View) workspaceField.get(activity);
        var screen = (android.view.SurfaceView) screenField.get(activity);
        var popupField = selector.getClass().getDeclaredField("popup");
        popupField.setAccessible(true);
        var show = method(selector.getClass(), "show", android.view.View.class, android.graphics.Rect.class);
        var dismiss = method(selector.getClass(), "dismiss");
        var area = method(workspace.getClass(), "inputSelectorRegion");
        var initialSize = new android.util.Size(screen.getWidth(), screen.getHeight());
        var surfaceChanges = new java.util.concurrent.atomic.AtomicInteger();
        var callback = new android.view.SurfaceHolder.Callback() {
            @Override public void surfaceCreated(android.view.SurfaceHolder holder) { surfaceChanges.incrementAndGet(); }
            @Override public void surfaceDestroyed(android.view.SurfaceHolder holder) { surfaceChanges.incrementAndGet(); }
            @Override public void surfaceChanged(android.view.SurfaceHolder holder, int format, int width, int height) {
                surfaceChanges.incrementAndGet();
            }
        };
        runOnMainSync(() -> screen.getHolder().addCallback(callback));
        method(listener.getClass(), "start").invoke(listener);
        try (var peer = new Socket("127.0.0.1", 3390)) {
            peer.setSoTimeout(1500);
            assertConfig(peer);
            peer.getOutputStream().write("{\"t\":\"hello\"}\n".getBytes(StandardCharsets.UTF_8));
            runOnMainSync(() -> {
                try { show.invoke(selector, workspace, area.invoke(workspace)); }
                catch (ReflectiveOperationException error) { throw new IllegalStateException(error); }
            });
            var popup = (android.widget.PopupWindow) popupField.get(selector);
            if (popup == null || !popup.isShowing()) throw new AssertionError("No inline Input selector");
            invokeMain(dismiss, selector);
            if (popup.isShowing()) throw new AssertionError("Input selector did not dismiss");
            if (!screen.getHolder().getSurface().isValid() ||
                surfaceChanges.get() != 0 ||
                !initialSize.equals(new android.util.Size(screen.getWidth(), screen.getHeight())))
                throw new AssertionError("Input selector disturbed the RDP display");
            for (var socket : java.util.List.of(peer, rdpPeer)) {
                socket.setSoTimeout(400);
                try { socket.getInputStream().read(); throw new AssertionError("Unexpected traffic or disconnect"); }
                catch (SocketTimeoutException stillOpen) {}
            }
            sendStatus(0, stream("PASS: Input selector open/cancel preserved Display Surface, TCP peer and pending RDP transport"));
        } finally {
            runOnMainSync(() -> screen.getHolder().removeCallback(callback));
            method(listener.getClass(), "close").invoke(listener);
        }
    }

    private static void testInputHandoff(Class<?> owner, Object listener) throws Exception {
        var type = listener.getClass();
        method(type, "start").invoke(listener);
        try (var input = new Socket("127.0.0.1", 3390)) {
            input.setSoTimeout(1500);
            assertConfig(input);
            method(owner, "replaceInput").invoke(null);
            assertClosed(input);
            try (var next = new Socket("127.0.0.1", 3390)) {
                next.setSoTimeout(1500);
                assertConfig(next);
            }
        } finally {
            method(type, "close").invoke(listener);
        }
    }

    private static void assertNegotiation(Socket socket) throws Exception {
        socket.setSoTimeout(3000);
        var header = socket.getInputStream().readNBytes(4);
        if (header.length != 4 || header[0] != 3 || header[1] != 0)
            throw new AssertionError("Expected the FreeRDP TPKT connection request");
        int size = ((header[2] & 0xff) << 8) | (header[3] & 0xff);
        if (size < 5 || size > 2048 || socket.getInputStream().readNBytes(size - 4).length != size - 4)
            throw new AssertionError("Incomplete TPKT connection request");
    }

    private static void assertConfig(Socket socket) throws Exception {
        var reader = new BufferedReader(new InputStreamReader(socket.getInputStream(), StandardCharsets.UTF_8));
        var line = reader.readLine();
        if (line == null || !"config".equals(new org.json.JSONObject(line).getString("t")))
            throw new AssertionError("No config received");
    }

    private static void awaitTransportClose(Socket socket) throws Exception {
        socket.setSoTimeout(3000);
        try {
            for (int i = 0; i < 256; i++) {
                if (socket.getInputStream().read() == -1) return;
            }
            throw new AssertionError("The old transport remained open");
        } catch (java.net.SocketException peerReset) {}
    }

    private static void assertClosed(Socket socket) throws Exception {
        try {
            if (socket.getInputStream().read() != -1) throw new AssertionError("Expected EOF");
        } catch (java.net.SocketException peerReset) {}
    }

    private static Method method(Class<?> type, String name, Class<?>... parameters) throws Exception {
        Method result = type.getDeclaredMethod(name, parameters);
        result.setAccessible(true);
        return result;
    }

    private void invokeMain(Method method, Object receiver, Object... arguments) {
        runOnMainSync(() -> {
            try { method.invoke(receiver, arguments); }
            catch (ReflectiveOperationException error) { throw new IllegalStateException(error); }
        });
    }
}
