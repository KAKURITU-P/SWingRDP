// SPDX-License-Identifier: Apache-2.0
package dev.swingrdp.windowtest;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.os.SystemClock;
import android.util.Log;
import android.view.View;
import java.io.File;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.file.Files;

/** Shows the real product workspace using a test-only fixture without opening an RDP transport. */
public final class WindowBaseline extends Instrumentation {
    private static final String TAG = "SwingWindowBaseline";
    private static final String GUEST = "dev.swingrdp.compatwindowfixture";

    @Override public void onCreate(Bundle args) { super.onCreate(args); start(); }

    @Override public void onStart() {
        int code = Activity.RESULT_CANCELED;
        String status;
        try {
            runWindowProbe();
            code = Activity.RESULT_OK;
            status = "Workspace fixture observation finished";
        } catch (Exception failure) {
            status = Log.getStackTraceString(failure);
        }
        var result = new Bundle();
        result.putString("stream", status + "\n");
        finish(code, result);
    }

    private void runWindowProbe() throws Exception {
        var host = getTargetContext();
        var activity = startActivitySync(new Intent().setClassName(host, "dev.swingrdp.integration.DisplayActivity")
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        var loader = activity.getClassLoader();
        var controller = field(loader.loadClass("dev.swingrdp.integration.HostRuntime"), "rdp").get(null);
        if ((boolean) method(controller.getClass(), "isActive").invoke(controller))
            throw new IllegalStateException("A live RDP session is already active");
        var catalog = loader.loadClass("dev.swingrdp.integration.InputCatalog");
        var constructor = catalog.getDeclaredConstructor(Context.class);
        constructor.setAccessible(true);
        var store = constructor.newInstance(activity);
        var prefs = activity.getSharedPreferences("interface", Context.MODE_PRIVATE);
        var before = prefs.getAll();
        var approvals = activity.getSharedPreferences("input-approvals", Context.MODE_PRIVATE);
        File scratch = File.createTempFile("window-baseline-", ".apk", host.getCacheDir());
        Object entry;
        try (var apk = getContext().getAssets().open("Window-Fixture.apk")) {
            Files.copy(apk, scratch.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            entry = method(catalog, "add", Uri.class).invoke(store, Uri.fromFile(scratch));
        } finally { Files.deleteIfExists(scratch.toPath()); }
        var type = entry.getClass();
        String hash = (String) method(type, "sha256").invoke(entry);
        if (!GUEST.equals(method(type, "packageName").invoke(entry)))
            throw new IllegalStateException("Unexpected fixture package");
        var existingApproval = approvals.getAll().get(hash);
        approvals.edit().putBoolean(hash, true).commit();
        try {
            var workspace = (View) field(activity.getClass(), "workspace").get(activity);
            var connectionPage = (View) field(activity.getClass(), "profilePage").get(activity);
            var homeHeader = (View) field(activity.getClass(), "homeHeader").get(activity);
            var selector = field(activity.getClass(), "inputSelection").get(activity);
            var launch = method(selector.getClass(), "launch", type);
            var pane = field(activity.getClass(), "runtimePane").get(activity);
            var attached = field(pane.getClass(), "attached");
            var runtimeUid = field(pane.getClass(), "runtimeUid");
            var activeGuest = field(pane.getClass(), "guest");
            runOnMainSync(() -> {
                connectionPage.setVisibility(View.GONE);
                homeHeader.setVisibility(View.GONE);
                workspace.setVisibility(View.VISIBLE);
            });
            waitForIdleSync();
            runOnMainSync(() -> invoke(launch, selector, entry));
            long deadline = SystemClock.uptimeMillis() + 18_000;
            boolean ready = false;
            while (!ready && SystemClock.uptimeMillis() < deadline) {
                // Runtime launch may briefly resume the Host and restore the disconnected form.
                runOnMainSync(() -> {
                    connectionPage.setVisibility(View.GONE);
                    homeHeader.setVisibility(View.GONE);
                    workspace.setVisibility(View.VISIBLE);
                });
                ready = GUEST.equals(activeGuest.get(pane)) && attached.getBoolean(pane) && runtimeUid.getInt(pane) > 0;
                if (!ready) SystemClock.sleep(160);
            }
            if (!ready || runtimeUid.getInt(pane) == android.os.Process.myUid())
                throw new AssertionError("Fixture did not embed under a distinct Runtime UID");
            Log.i(TAG, "FIXTURE_READY host=" + android.os.Process.myUid() + " runtime=" + runtimeUid.getInt(pane));
            SystemClock.sleep(90_000);
        } finally {
            var ed = approvals.edit();
            if (existingApproval instanceof Boolean value) ed.putBoolean(hash, value);
            else ed.remove(hash);
            ed.commit();
            var editor = prefs.edit();
            for (String key : new String[] {"selected_input_hash", "selected_input_package", "selected_input_slot"}) {
                if (before.get(key) instanceof String value) editor.putString(key, value);
                else if (before.get(key) instanceof Integer value) editor.putInt(key, value);
                else editor.remove(key);
            }
            editor.commit();
        }
    }

    private static Field field(Class<?> owner, String name) throws ReflectiveOperationException {
        var result = owner.getDeclaredField(name);
        result.setAccessible(true);
        return result;
    }

    private static Method method(Class<?> owner, String name, Class<?>... types) throws ReflectiveOperationException {
        var result = owner.getDeclaredMethod(name, types);
        result.setAccessible(true);
        return result;
    }

    private static void invoke(Method method, Object receiver, Object... args) {
        try { method.invoke(receiver, args); }
        catch (ReflectiveOperationException failure) { throw new IllegalStateException(failure); }
    }
}
