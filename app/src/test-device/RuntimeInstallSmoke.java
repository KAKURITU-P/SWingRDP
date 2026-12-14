// SPDX-License-Identifier: Apache-2.0
package dev.swingrdp.test;

import android.app.Instrumentation;
import android.content.Context;
import android.os.Bundle;
import android.os.SystemClock;
import java.io.File;
import java.io.RandomAccessFile;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;

/** Exercises the bundle staging and cleanup used by Runtime management. */
final class RuntimeInstallSmoke {
    static void run(Instrumentation test, Context app, String expected) throws Exception {
        var releaseType = app.getClassLoader().loadClass("dev.swingrdp.integration.RuntimeRelease");
        var release = releaseType.getField("INSTANCE").get(null);
        var installed = method(releaseType, "installed", Context.class).invoke(release, app);
        var installedState = method(installed.getClass(), "getState").invoke(installed).toString();
        if (!expected.isEmpty() && !expected.equals(installedState))
            throw new AssertionError("Expected Runtime " + expected + ", found " + installedState);
        for (var row : new Object[][] {
            {2L, true, "OLD"}, {3L, true, "COMPATIBLE"}, {9L, true, "COMPATIBLE"},
            {10L, true, "COMPATIBLE"}, {11L, true, "CURRENT"}, {12L, true, "NEWER"}, {11L, false, "UNUSABLE"}
        }) {
            var observed = method(releaseType, "classify", long.class, boolean.class).invoke(release, row[0], row[1]);
            if (!row[2].equals(observed.toString())) throw new AssertionError("Runtime compatibility " + observed);
        }
        var transferType = app.getClassLoader().loadClass("dev.swingrdp.integration.BundledRuntime");
        var transfer = transferType.getField("INSTANCE").get(null);
        var prepare = method(transferType, "prepare", Context.class);
        var state = method(transferType, "getState");
        var finish = method(transferType, "finish", Context.class, String.class);
        var destination = (File) method(releaseType, "file", Context.class).invoke(release, app);
        var verify = method(releaseType, "verify", Context.class, File.class);
        for (int attempt = 1; attempt <= 2; attempt++) {
            test.runOnMainSync(() -> invoke(prepare, transfer, app));
            try {
                long deadline = SystemClock.uptimeMillis() + 5000;
                while (!state.invoke(transfer).toString().equals("Ready") && SystemClock.uptimeMillis() < deadline) {
                    test.waitForIdleSync();
                    SystemClock.sleep(50);
                }
                if (!state.invoke(transfer).toString().equals("Ready")) throw new AssertionError("Bundle staging failed");
                verify.invoke(release, app, destination);
                if (attempt == 1) {
                    try (var altered = new RandomAccessFile(destination, "rw")) {
                        altered.seek(128);
                        int value = altered.read();
                        altered.seek(128);
                        altered.write(value ^ 1);
                    }
                    try {
                        verify.invoke(release, app, destination);
                        throw new AssertionError("Modified Runtime APK accepted");
                    } catch (InvocationTargetException rejected) {
                        if (!(rejected.getCause() instanceof SecurityException)) throw rejected;
                    }
                }
            } finally {
                test.runOnMainSync(() -> invoke(finish, transfer, app, null));
            }
            if (destination.exists()) throw new AssertionError("Runtime APK remains after cleanup");
        }
        var result = new Bundle();
        result.putString("stream", "PASS: installed Runtime " + installedState +
            ", verified bundled APK, rejected tampering, cleaned up and staged again\n");
        test.sendStatus(0, result);
    }

    private static Method method(Class<?> type, String name, Class<?>... args) throws ReflectiveOperationException {
        var method = type.getDeclaredMethod(name, args);
        method.setAccessible(true);
        return method;
    }

    private static void invoke(Method method, Object target, Object... args) {
        try { method.invoke(target, args); }
        catch (ReflectiveOperationException failed) { throw new IllegalStateException(failed); }
    }
}
