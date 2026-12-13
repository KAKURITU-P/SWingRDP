// SPDX-License-Identifier: Apache-2.0
package dev.swingrdp.test;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.os.SystemClock;
import android.view.accessibility.AccessibilityNodeInfo;
import java.io.File;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.function.BooleanSupplier;

final class GuestUpdateSmoke {
    static void run(Instrumentation test, Activity display) throws Exception {
        var storeType = display.getClassLoader().loadClass("dev.swingrdp.integration.InputCatalog");
        var create = storeType.getDeclaredConstructor(Context.class);
        create.setAccessible(true);
        var store = create.newInstance(display);
        var add = method(storeType, "add", Uri.class);
        var approvals = display.getSharedPreferences("input-approvals", Context.MODE_PRIVATE);
        var preferences = display.getSharedPreferences("interface", Context.MODE_PRIVATE);
        Object[] originals = new Object[3];
        String[] hashes = new String[3];
        for (int index = 0; index < originals.length; index++) {
            var name = "Guest-Update-v" + (index + 1) + ".apk";
            var file = new File(display.getCacheDir(), name);
            try (var bytes = test.getContext().getAssets().open(name)) {
                Files.copy(bytes, file.toPath(), StandardCopyOption.REPLACE_EXISTING);
                originals[index] = add.invoke(store, Uri.fromFile(file));
                hashes[index] = (String) method(originals[index].getClass(), "sha256").invoke(originals[index]);
            } finally { Files.deleteIfExists(file.toPath()); }
        }

        var type = originals[0].getClass();
        var old = open(test, display);
        var launch = method(old.getClass(), "launch", type);
        approvals.edit().putBoolean(hashes[0], true).commit();
        test.runOnMainSync(() -> invoke(launch, old, originals[0]));
        waitFor(() -> hashes[0].equals(preferences.getString("selected_input_hash", null)) && attached(display),
            15000, "Old Input did not attach");
        int oldSlot = preferences.getInt("selected_input_slot", -1);
        send(test, "PASS: update fixture v1 selected and drawn");

        var bad = open(test, display);
        var approve = method(bad.getClass(), "approveVersion", type, type);
        approvals.edit().remove(hashes[1]).remove(hashes[2]).commit();
        test.runOnMainSync(() -> invoke(approve, bad, originals[0], originals[1]));
        if (approvals.getBoolean(hashes[1], false)) throw new AssertionError("Candidate approved before user action");
        press(test, "この新版を承認して試す", 5000);
        waitFor(() -> approvals.getBoolean(hashes[1], false), 5000, "Approval was not persisted for the candidate hash");
        send(test, "PASS: crashing v2 has its own explicit SHA-256 approval");
        var ui = display.getClassLoader().loadClass("dev.swingrdp.integration.InputUiState");
        var singleton = ui.getField("INSTANCE").get(null);
        var snapshot = method(ui, "snapshot");
        var updating = method(snapshot.getReturnType(), "getUpdating");
        waitFor(() -> !booleanValue(updating, snapshot, singleton), 26000, "Version trial never completed");
        test.runOnMainSync(bad::finish);
        waitFor(() -> hashes[0].equals(preferences.getString("selected_input_hash", null)) &&
            oldSlot == preferences.getInt("selected_input_slot", -1) && attached(display), 12000,
            "Old Input did not automatically reattach after crashing candidate");
        send(test, "PASS: old Input and slot restored after a real v2 startup failure");

        var good = open(test, display);
        test.runOnMainSync(() -> invoke(approve, good, originals[0], originals[2]));
        if (approvals.getBoolean(hashes[2], false)) throw new AssertionError("Different hash inherited v2 approval");
        var accessibility = test.getUiAutomation();
        waitFor(() -> {
            var dialog = accessibility.getRootInActiveWindow();
            return dialog != null && !dialog.findAccessibilityNodeInfosByText("旧版の設定・プリセットは新版へ引き継がれません。").isEmpty();
        }, 5000, "No warning for existing guest data");
        send(test, "PASS: update approval warns that the existing preset is not migrated");
        press(test, "この新版を承認して試す", 5000);
        waitFor(() -> hashes[2].equals(preferences.getString("selected_input_hash", null)) && attached(display),
            27000, "New Input was not selected after its preview");
        if (!approvals.getBoolean(hashes[2], false) || oldSlot == preferences.getInt("selected_input_slot", -1))
            throw new AssertionError("Expected approved version in a distinct trial slot");
        send(test, "PASS: independent approval, v3 preview drawn, commit and selected slot switched");
    }

    private static Activity open(Instrumentation test, Activity display) {
        return test.startActivitySync(new Intent().setClassName(display, "dev.swingrdp.integration.InputCatalogActivity")
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
    }

    private static void press(Instrumentation test, String text, long timeout) throws Exception {
        var automation = test.getUiAutomation();
        waitFor(() -> {
            var window = automation.getRootInActiveWindow();
            if (window == null) return false;
            for (var node : window.findAccessibilityNodeInfosByText(text)) {
                if (text.contentEquals(node.getText()) && node.performAction(AccessibilityNodeInfo.ACTION_CLICK)) return true;
            }
            return false;
        }, timeout, "Dialog button unavailable: " + text);
    }

    private static boolean booleanValue(Method getter, Method snapshot, Object singleton) {
        try { return (Boolean) getter.invoke(snapshot.invoke(singleton)); }
        catch (ReflectiveOperationException error) { throw new IllegalStateException(error); }
    }
    private static boolean attached(Activity display) {
        try {
            var pane = display.getClass().getDeclaredField("runtimePane");
            pane.setAccessible(true);
            Object value = pane.get(display);
            var attached = value.getClass().getDeclaredField("attached");
            attached.setAccessible(true);
            return attached.getBoolean(value);
        } catch (ReflectiveOperationException error) { throw new IllegalStateException(error); }
    }

    private static void waitFor(BooleanSupplier condition, long ms, String problem) throws Exception {
        long deadline = SystemClock.uptimeMillis() + ms;
        do {
            if (condition.getAsBoolean()) return;
            SystemClock.sleep(125);
        } while (SystemClock.uptimeMillis() < deadline);
        throw new AssertionError(problem);
    }

    private static Method method(Class<?> type, String name, Class<?>... parameters) throws Exception {
        var method = type.getDeclaredMethod(name, parameters);
        method.setAccessible(true);
        return method;
    }

    private static void invoke(Method method, Object instance, Object... arguments) {
        try { method.invoke(instance, arguments); }
        catch (ReflectiveOperationException error) { throw new IllegalStateException(error); }
    }

    private static void send(Instrumentation test, String text) {
        var status = new Bundle();
        status.putString("stream", text + "\n");
        test.sendStatus(0, status);
    }
}
