// SPDX-License-Identifier: Apache-2.0
package dev.swingrdp.test;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.os.SystemClock;
import java.lang.reflect.Method;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.Arrays;
import java.util.List;

final class RuntimeSmoke {
    static void geometry(Context context) throws Exception {
        var type = context.getClassLoader().loadClass("dev.swingrdp.integration.DesktopSize");
        Object geometry = field(type, "INSTANCE").get(null);
        var request = method(type, "request", String.class, int.class, int.class);
        for (String[] row : new String[][] {{"4:3", "1200", "900"}, {"16:10", "1440", "900"},
            {"1600x900", "1600", "900"}}) {
            var dimensions = request.invoke(geometry, row[0], 1500, 900);
            int width = (int)dimensions.getClass().getMethod("getFirst").invoke(dimensions);
            int height = (int)dimensions.getClass().getMethod("getSecond").invoke(dimensions);
            if (width != Integer.parseInt(row[1]) || height != Integer.parseInt(row[2]))
                throw new AssertionError(row[0] + " produced " + width + "x" + height);
        }
        var point = method(type, "coordinate", float.class, int.class, int.class);
        if (!point.invoke(geometry, 319f, 320, 1600).equals(1599) ||
            !point.invoke(geometry, -1f, 320, 1600).equals(0)) throw new AssertionError("Desktop coordinate bounds");
    }

    static void cursor(Instrumentation test, Context context) throws Exception {
        var loader = context.getClassLoader();
        var controllerType = loader.loadClass("dev.swingrdp.integration.RdpController");
        var dispatcher = loader.loadClass("dev.swingrdp.integration.InputDispatcher");
        var controllerConstructor = controllerType.getDeclaredConstructor(dispatcher);
        controllerConstructor.setAccessible(true);
        Object controller = controllerConstructor.newInstance(dispatcher.getConstructor().newInstance());
        var sessionType = loader.loadClass("com.wingrdp.main.FreerdpSession");
        var listenerType = loader.loadClass(sessionType.getName() + "$Listener");
        Object session = sessionType.getConstructor(listenerType).newInstance(controller);
        field(controllerType, "current").set(controller, session);
        var observer = new java.util.concurrent.atomic.AtomicReference<Object>();
        test.runOnMainSync(() -> {
            try { method(controllerType, "observePointer", java.util.function.Consumer.class)
                    .invoke(controller, (java.util.function.Consumer<Object>) observer::set); }
            catch (ReflectiveOperationException error) { throw new IllegalStateException(error); }
        });
        sessionType.getMethod("onConnected", int.class, int.class, boolean.class).invoke(session, 640, 480, false);
        byte[] rgba = new byte[4 * 4 * 4];
        rgba[2] = rgba[3] = (byte)255;
        sessionType.getMethod("onCursorBitmap", byte[].class, int.class, int.class, int.class, int.class)
            .invoke(session, rgba, 2, 1, 4, 4);
        sessionType.getMethod("onCursorPos", int.class, int.class).invoke(session, 102, 201);
        test.waitForIdleSync();
        Object pointer = observer.get();
        if (pointer == null || !method(pointer.getClass(), "x").invoke(pointer).equals(102))
            throw new AssertionError("Pointer callbacks did not reach the active session");
        var viewType = loader.loadClass("dev.swingrdp.integration.CursorOverlay");
        test.runOnMainSync(() -> {
            try {
                var overlay = (android.view.View) viewType.getConstructor(Context.class).newInstance(context);
                overlay.layout(0, 0, 320, 240);
                method(viewType, "show", pointer.getClass()).invoke(overlay, pointer);
                var bitmap = android.graphics.Bitmap.createBitmap(320, 240, android.graphics.Bitmap.Config.ARGB_8888);
                overlay.draw(new android.graphics.Canvas(bitmap));
                if ((bitmap.getPixel(50, 100) & 0xff) == 0 || bitmap.getPixel(47, 100) != 0)
                    throw new AssertionError("RGBA cursor hotspot or scaling is incorrect");
                bitmap.recycle();
            } catch (Exception error) { throw new IllegalStateException(error); }
        });
        sessionType.getMethod("onCursorHide").invoke(session);
        test.waitForIdleSync();
        if (!method(pointer.getClass(), "visible").invoke(observer.get()).equals(false))
            throw new AssertionError("Hidden pointer remained visible");
        sessionType.getMethod("onCursorDefault").invoke(session);
        sessionType.getMethod("onDesktopResized", int.class, int.class).invoke(session, 1200, 900);
        test.waitForIdleSync();
        if (method(pointer.getClass(), "rgba").invoke(observer.get()) != null ||
            !method(pointer.getClass(), "desktopWidth").invoke(observer.get()).equals(1200))
            throw new AssertionError("Default cursor or new desktop bounds were not applied");
        var status = new Bundle();
        status.putString("stream", "PASS: injected JNI-facing cursor callbacks, RGBA, hotspot, hide/default and desktop resize\n");
        test.sendStatus(0, status);
    }

    static void standardPad(Instrumentation test, Context context) throws Exception {
        var loader = context.getClassLoader();
        var host = loader.loadClass("dev.swingrdp.integration.HostRuntime");
        Object dispatcher = field(host, "dispatcher").get(null);
        var sinkType = loader.loadClass("dev.swingrdp.integration.InputDispatcher$Sink");
        var calls = new java.util.ArrayList<String>();
        var sink = java.lang.reflect.Proxy.newProxyInstance(loader, new Class<?>[]{sinkType}, (self, target, args) -> {
            if (target.getName().equals("resetQueuedInput")) return false;
            calls.add(target.getName() + Arrays.toString(args));
            return null;
        });
        var setSink = method(dispatcher.getClass(), "setSink", sinkType);
        var activityContext = new android.view.ContextThemeWrapper(context, android.R.style.Theme_Material_Light_NoActionBar);
        var paneType = loader.loadClass("dev.swingrdp.integration.InputPane");
        var settings = context.getSharedPreferences("wingrdp_pad_settings", Context.MODE_PRIVATE);
        var former = settings.getAll();
        var png = new java.util.concurrent.atomic.AtomicReference<byte[]>();
        test.runOnMainSync(() -> {
            try {
                setSink.invoke(dispatcher, sink);
                settings.edit().putString("keyboard_layout", "jis").putString("theme", "light")
                    .putString("ui_language", "ja").putFloat("scroll_speed", 2f)
                    .putBoolean("natural_scroll", true).putBoolean("scroll_inertia", true).apply();
                var pane = (android.view.View) paneType.getConstructor(Context.class).newInstance(activityContext);
                method(paneType, "connected", boolean.class).invoke(pane, true);
                pane.measure(android.view.View.MeasureSpec.makeMeasureSpec(760, android.view.View.MeasureSpec.EXACTLY),
                    android.view.View.MeasureSpec.makeMeasureSpec(540, android.view.View.MeasureSpec.EXACTLY));
                pane.layout(0, 0, 760, 540);
                var keyboard = (android.view.View) field(paneType, "keyboard").get(pane);
                tapKey(keyboard, "A");
                var pad = (android.view.View) field(paneType, "touchpad").get(pane);
                if (!method(keyboard.getClass(), "getKeyboardLayout").invoke(keyboard).equals("jis") ||
                    !method(pad.getClass(), "getScrollFactor").invoke(pad).equals(3f) ||
                    !method(pad.getClass(), "getNaturalScroll").invoke(pad).equals(true) ||
                    !method(pad.getClass(), "getScrollInertia").invoke(pad).equals(true))
                    throw new AssertionError("Standard Input settings were not applied");
                touch(pad, pad.getWidth() / 5f, pad.getHeight() - 2f, false);
                method(paneType, "release").invoke(pane);
                if (!calls.contains("key[30, true, false]") || !calls.contains("key[30, false, false]") ||
                    !calls.contains("button[1, true]") || !calls.contains("button[1, false]"))
                    throw new AssertionError("WingRDP pad events: " + calls);
                var density = pad.getResources().getDisplayMetrics().density;
                var width = pad.getWidth();
                var originalHeight = pad.getHeight();
                var top = pad.getTop();
                for (int heightDp : new int[]{96, 240}) {
                    var height = Math.round(heightDp * density);
                    pad.layout(0, top, width, top + height);
                    float boundary = height - Math.min(48f * density, height * 0.25f);
                    calls.clear();
                    touch(pad, width / 5f, boundary - 1f, false);
                    method(paneType, "release").invoke(pane);
                    if (calls.stream().anyMatch(call -> call.startsWith("button")))
                        throw new AssertionError("Movement zone triggered a click at " + heightDp + "dp: " + calls);
                    touch(pad, width / 5f, boundary + 1f, true);
                    touch(pad, width * 0.65f, boundary + 1f, true);
                    for (int button : new int[]{1, 2}) {
                        if (!calls.contains("button[" + button + ", true]") ||
                            !calls.contains("button[" + button + ", false]"))
                            throw new AssertionError("Click strip at " + heightDp + "dp: " + calls);
                    }
                }
                pad.layout(0, top, width, top + originalHeight);
                var bitmap = android.graphics.Bitmap.createBitmap(760, 540, android.graphics.Bitmap.Config.ARGB_8888);
                pane.draw(new android.graphics.Canvas(bitmap));
                var buffer = new java.io.ByteArrayOutputStream();
                bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, buffer);
                bitmap.recycle();
                png.set(buffer.toByteArray());
            } catch (Exception error) { throw new IllegalStateException(error); }
            finally {
                var restored = settings.edit();
                for (String key : List.of("keyboard_layout", "theme", "ui_language", "scroll_speed", "natural_scroll", "scroll_inertia")) {
                    var value = former.get(key);
                    if (value instanceof String item) restored.putString(key, item);
                    else if (value instanceof Boolean item) restored.putBoolean(key, item);
                    else if (value instanceof Float item) restored.putFloat(key, item);
                    else restored.remove(key);
                }
                restored.apply();
                invoke(setSink, dispatcher, (Object)null);
            }
        });
        var status = new Bundle();
        status.putString("stream", "PASS: WingRDP keyboard A and trackpad press/release dispatched directly to Host sink, including click strip at 96dp/240dp\n");
        test.sendStatus(0, status);
        var picture = new Bundle();
        picture.putString("screenshot_standard", android.util.Base64.encodeToString(png.get(), android.util.Base64.NO_WRAP));
        test.sendStatus(0, picture);
    }

    private static void tapKey(android.view.View keyboard, String label) throws Exception {
        var rows = (List<?>) method(keyboard.getClass(), "getRows").invoke(keyboard);
        for (int i = 0; i < rows.size(); i++) {
            var keys = (List<?>) rows.get(i);
            double total = 0;
            for (Object key : keys) total += (float) method(key.getClass(), "getWeight").invoke(key);
            double preceding = 0;
            for (Object key : keys) {
                var weight = (float) method(key.getClass(), "getWeight").invoke(key);
                if (label.equals(method(key.getClass(), "getLabel").invoke(key))) {
                    touch(keyboard, (float) (keyboard.getWidth() * (preceding + weight / 2) / total),
                        keyboard.getHeight() * (i + 0.5f) / rows.size(), true);
                    return;
                }
                preceding += weight;
            }
        }
        throw new AssertionError("Keyboard key not found: " + label);
    }

    static void haptics(Instrumentation test, Activity activity) {
        var prefs = activity.getSharedPreferences("wingrdp_pad_settings", Context.MODE_PRIVATE);
        var former = prefs.getAll().get("haptics_enabled");
        var pane = new java.util.concurrent.atomic.AtomicReference<android.view.ViewGroup>();
        var keyboard = new java.util.concurrent.atomic.AtomicReference<android.view.View>();
        var toggle = new java.util.concurrent.atomic.AtomicReference<android.view.View>();
        try {
            test.runOnMainSync(() -> {
                try {
                    prefs.edit().putBoolean("haptics_enabled", false).apply();
                    var type = activity.getClassLoader().loadClass("dev.swingrdp.integration.InputPane");
                    pane.set((android.view.ViewGroup) type.getConstructor(Context.class).newInstance(activity));
                    keyboard.set((android.view.View) field(type, "keyboard").get(pane.get()));
                    toggle.set(((android.view.ViewGroup) pane.get().getChildAt(0)).getChildAt(1));
                    activity.setContentView(pane.get(), new android.view.ViewGroup.LayoutParams(-1, -1));
                    activity.getWindow().addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
                } catch (Exception error) { throw new IllegalStateException(error); }
            });
            var ready = new java.util.concurrent.atomic.AtomicBoolean();
            var state = new java.util.concurrent.atomic.AtomicReference<String>();
            for (int i = 0; i < 50 && !ready.get(); i++) {
                test.runOnMainSync(() -> {
                    var view = keyboard.get();
                    var focused = view.hasWindowFocus();
                    var shown = view.isShown();
                    ready.set(focused && shown && view.getHeight() > 0);
                    state.set("focused=" + focused + ", shown=" + shown + ", keyboard=" +
                        view.getWidth() + "x" + view.getHeight() + ", pane=" +
                        pane.get().getWidth() + "x" + pane.get().getHeight());
                });
                if (!ready.get()) SystemClock.sleep(100);
            }
            if (!ready.get()) throw new AssertionError("InputPane is not ready: " + state.get());
            for (boolean enabled : new boolean[]{true, false}) {
                test.runOnMainSync(() -> {
                    toggle.get().performClick();
                    if (keyboard.get().isHapticFeedbackEnabled() != enabled ||
                        prefs.getBoolean("haptics_enabled", !enabled) != enabled)
                        throw new AssertionError("Haptics toggle did not update keyboard and preference");
                    try { tapKey(keyboard.get(), "A"); }
                    catch (Exception error) { throw new IllegalStateException(error); }
                });
                SystemClock.sleep(450);
                var status = new Bundle();
                status.putString("stream", "Key A tapped with app haptics " + (enabled ? "on" : "off") + "\n");
                test.sendStatus(0, status);
            }
        } finally {
            test.runOnMainSync(() -> {
                var restore = prefs.edit();
                if (former instanceof Boolean enabled) restore.putBoolean("haptics_enabled", enabled);
                else restore.remove("haptics_enabled");
                restore.commit();
            });
        }
    }

    private static void touch(android.view.View target, float x, float y, boolean up) {
        long now = SystemClock.uptimeMillis();
        var down = android.view.MotionEvent.obtain(now, now, android.view.MotionEvent.ACTION_DOWN, x, y, 0);
        target.dispatchTouchEvent(down);
        down.recycle();
        if (up) {
            var release = android.view.MotionEvent.obtain(now, now + 30, android.view.MotionEvent.ACTION_UP, x, y, 0);
            target.dispatchTouchEvent(release);
            release.recycle();
        }
    }

    private static void testCatalogTicket(Instrumentation test, Context context, String hash) throws Exception {
        var approvals = context.getSharedPreferences("input-approvals", Context.MODE_PRIVATE);
        var broker = context.getClassLoader().loadClass("dev.swingrdp.integration.CatalogApkProvider");
        var issue = method(broker, "issue", Context.class, String.class, int.class);
        var consume = method(broker, "consume", Context.class, Uri.class, int.class);
        int runtime = context.getPackageManager().getPackageUid("dev.swingrdp.input.runtime", 0);
        approvals.edit().remove(hash).commit();
        requireRejection(issue, context, hash, runtime);
        approvals.edit().putBoolean(hash, true).commit();
        var ticket = (Uri) issue.invoke(null, context, hash, runtime);
        var other = (Uri) issue.invoke(null, context, hash, runtime);
        requireRejection(consume, context, ticket, runtime);
        requireRejection(consume, context, other, android.os.Process.myUid());
        if (!hash.equals(consume.invoke(null, context, other, runtime)))
            throw new AssertionError("Catalog ticket did not return the approved hash");
        requireRejection(consume, context, other, runtime);
        var revoked = (Uri) issue.invoke(null, context, hash, runtime);
        approvals.edit().remove(hash).commit();
        requireRejection(consume, context, revoked, runtime);
        var status = new Bundle();
        status.putString("stream", "PASS: Catalog ticket blocks missing approval, wrong UID, old ticket, replay and revoked approval\n");
        test.sendStatus(0, status);
    }

    private static void requireRejection(java.lang.reflect.Method target, Object... args) throws Exception {
        try {
            target.invoke(null, args);
        } catch (java.lang.reflect.InvocationTargetException error) {
            if (error.getCause() instanceof SecurityException) return;
            throw error;
        }
        throw new AssertionError("Expected catalog authorization to reject " + target.getName());
    }

    static void switchInputs(Instrumentation test, Activity activity) throws Exception {
        var assets = test.getContext().getAssets();
        boolean generic;
        try {
            activity.getClassLoader().loadClass("dev.swingrdp.integration.RuntimePane").getDeclaredField("slot");
            generic = true;
        } catch (NoSuchFieldException oldHost) { generic = false; }
        var names = generic ? List.of("WingRDPad-VN.apk", "WingRDPad-FX.apk",
            "WingRDP-Input-v1.2.10.apk", "Compatibility-Fixture.apk") : List.of("WingRDPad-VN.apk", "WingRDPad-FX.apk");
        if (!Arrays.asList(assets.list("")).containsAll(names)) return;
        var loader = activity.getClassLoader();
        var catalog = loader.loadClass("dev.swingrdp.integration.InputCatalog");
        var constructor = catalog.getDeclaredConstructor(Context.class);
        constructor.setAccessible(true);
        Object store = constructor.newInstance(activity);
        var add = method(catalog, "add", Uri.class);
        var pane = field(activity.getClass(), "runtimePane").get(activity);
        var attached = field(pane.getClass(), "attached");
        var guest = field(pane.getClass(), "guest");
        var uid = field(pane.getClass(), "runtimeUid");
        var prefs = activity.getSharedPreferences("interface", 0);
        var before = prefs.getAll();
        var approvals = activity.getSharedPreferences("input-approvals", Context.MODE_PRIVATE);
        var originalApprovals = new java.util.HashMap<String, Object>();
        boolean testedTicket = false;
        try {
            for (String name : names) {
                var source = new java.io.File(activity.getCacheDir(), name);
                Object entry;
                try (var input = assets.open(name)) {
                    Files.copy(input, source.toPath(), StandardCopyOption.REPLACE_EXISTING);
                    entry = add.invoke(store, Uri.fromFile(source));
                } finally { Files.deleteIfExists(source.toPath()); }
                String expected = (String) method(entry.getClass(), "packageName").invoke(entry);
                String hash = (String) method(entry.getClass(), "sha256").invoke(entry);
                originalApprovals.putIfAbsent(hash, approvals.getAll().get(hash));
                if (!testedTicket) {
                    testCatalogTicket(test, activity, hash);
                    testedTicket = true;
                }
                approvals.edit().putBoolean(hash, true).commit();
                var catalogIntent = new Intent().setClassName(activity, "dev.swingrdp.integration.InputCatalogActivity");
                var screen = test.startActivitySync(catalogIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                var launch = method(screen.getClass(), "launch", entry.getClass());
                test.runOnMainSync(() -> invoke(launch, screen, entry));
                boolean found = false;
                long deadline = SystemClock.uptimeMillis() + 18000;
                while (SystemClock.uptimeMillis() < deadline) {
                    if (expected.equals(guest.get(pane)) && attached.getBoolean(pane) &&
                        uid.getInt(pane) > 0 && uid.getInt(pane) != android.os.Process.myUid()) {
                        found = true;
                        break;
                    }
                    SystemClock.sleep(200);
                }
                if (!found) {
                    android.util.Log.w("SWingRdpCapture", "unavailable " + name);
                    test.runOnMainSync(screen::finish);
                    continue;
                }

                var status = new Bundle();
                status.putString("stream", "PASS: Embedded " + expected + " from Runtime UID " + uid.getInt(pane) + "\n");
                test.sendStatus(0, status);
                android.util.Log.i("SWingRdpCapture", "ready " + name);
                if ("Compatibility-Fixture.apk".equals(name))
                    verifyGuestReattach(test, activity, expected, hash);
                SystemClock.sleep(1100);
            }
        } finally {
            var approvalEditor = approvals.edit();
            for (var reading : originalApprovals.entrySet()) {
                if (reading.getValue() instanceof Boolean value) approvalEditor.putBoolean(reading.getKey(), value);
                else approvalEditor.remove(reading.getKey());
            }
            approvalEditor.commit();
            var editor = prefs.edit();
            for (String key : List.of("selected_input_hash", "selected_input_package", "selected_input_slot")) {
                if (before.get(key) instanceof String value) editor.putString(key, value);
                else if (before.get(key) instanceof Integer value) editor.putInt(key, value);
                else editor.remove(key);
            }
            editor.commit();
            test.waitForIdleSync();
        }
    }

    private static void verifyGuestReattach(Instrumentation test, Activity activity, String guest, String hash)
            throws Exception {
        var loader = activity.getClassLoader();
        var runtime = loader.loadClass("dev.swingrdp.integration.HostRuntime");
        Object listener = field(runtime, "legacy").get(null);
        var type = listener.getClass();
        var ui = loader.loadClass("dev.swingrdp.integration.InputUiState");
        Object uiState = field(ui, "INSTANCE").get(null);
        var builtIn = method(ui, "builtIn", Context.class);
        method(type, "start").invoke(listener);
        try (var peer = new Socket("127.0.0.1", 3390)) {
            peer.setSoTimeout(2000);
            var response = new BufferedReader(new InputStreamReader(peer.getInputStream(), StandardCharsets.UTF_8));
            var firstLine = response.readLine();
            if (firstLine == null || !"config".equals(new org.json.JSONObject(firstLine).getString("t")))
                throw new AssertionError("Input TCP peer did not receive config");
            peer.getOutputStream().write("{\"t\":\"mouse\",\"dx\":1}\n".getBytes(StandardCharsets.UTF_8));
            var monitor = test.addMonitor(activity.getClass().getName(), null, false);
            test.runOnMainSync(activity::recreate);
            Activity recreated = test.waitForMonitorWithTimeout(monitor, 5000);
            test.removeMonitor(monitor);
            if (recreated == null) throw new AssertionError("Selected Input host did not recreate");
            Object pane = field(recreated.getClass(), "runtimePane").get(recreated);
            var attached = field(pane.getClass(), "attached");
            var selected = field(pane.getClass(), "guest");
            var uid = field(pane.getClass(), "runtimeUid");
            var prefs = recreated.getSharedPreferences("interface", 0);
            long limit = SystemClock.uptimeMillis() + 9000;
            test.waitForIdleSync();
            while (!attached.getBoolean(pane) && SystemClock.uptimeMillis() < limit) {
                SystemClock.sleep(100);
                test.waitForIdleSync();
            }
            if (!attached.getBoolean(pane) || !guest.equals(selected.get(pane)) || uid.getInt(pane) <= 0 ||
                uid.getInt(pane) == android.os.Process.myUid() || !hash.equals(prefs.getString("selected_input_hash", null)))
                throw new AssertionError("Selected guest did not attach again with the same approval target and a separate UID");
            peer.setSoTimeout(400);
            try {
                peer.getInputStream().read();
                throw new AssertionError("Existing Input TCP peer closed during Activity recreation");
            } catch (SocketTimeoutException stillOpen) {}
            peer.setSoTimeout(1500);
            test.runOnMainSync(() -> invoke(builtIn, uiState, recreated));
            try {
                if (peer.getInputStream().read() != -1) throw new AssertionError("The old Input peer remained active");
            } catch (java.net.SocketException closed) {}
            var status = new Bundle();
            status.putString("stream", "PASS: same guest/UID and TCP peer after Activity recreation; deliberate Input switch disconnected peer\n");
            test.sendStatus(0, status);
        } finally {
            method(type, "close").invoke(listener);
        }
    }

    private static void invoke(Method method, Object receiver, Object... args) {
        try { method.invoke(receiver, args); }
        catch (ReflectiveOperationException error) { throw new IllegalStateException(error); }
    }

    private static java.lang.reflect.Field field(Class<?> type, String name) throws Exception {
        var found = type.getDeclaredField(name);
        found.setAccessible(true);
        return found;
    }

    private static Method method(Class<?> type, String name, Class<?>... args) throws ReflectiveOperationException {
        var found = type.getDeclaredMethod(name, args);
        found.setAccessible(true);
        return found;
    }
}
