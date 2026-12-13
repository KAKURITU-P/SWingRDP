// SPDX-License-Identifier: Apache-2.0
package dev.swingrdp.test;

import android.app.Instrumentation;
import android.content.Context;
import android.os.Bundle;
import android.os.SystemClock;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.net.URL;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Predicate;

/** Exercises the production updater with packaged local fixtures before the release URL is live. */
final class RuntimeInstallSmoke {
    static void run(Instrumentation test, Context app, String expected, boolean network, boolean stage)
        throws Exception {
        ClassLoader loader = app.getClassLoader();
        var releaseType = loader.loadClass("dev.swingrdp.integration.RuntimeRelease");
        var release = releaseType.getField("INSTANCE").get(null);
        var installed = method(releaseType, "installed", Context.class).invoke(release, app);
        var installedState = method(installed.getClass(), "getState").invoke(installed).toString();
        if (!expected.isEmpty() && !expected.equals(installedState))
            throw new AssertionError("Expected Runtime " + expected + ", found " + installedState);
        for (var item : new Object[][] {
            {2L, true, "OLD"}, {3L, true, "COMPATIBLE"}, {4L, true, "COMPATIBLE"}, {5L, true, "COMPATIBLE"},
            {6L, true, "COMPATIBLE"}, {7L, true, "COMPATIBLE"}, {8L, true, "COMPATIBLE"}, {9L, true, "COMPATIBLE"},
            {10L, true, "CURRENT"}, {11L, true, "NEWER"}, {4L, false, "UNUSABLE"}
        }) {
            var state = method(releaseType, "classify", long.class, boolean.class).invoke(release, item[0], item[1]);
            if (!item[2].equals(state.toString())) throw new AssertionError("Runtime compatibility " + state);
        }
        var url = method(releaseType, "getUrl").invoke(release).toString();
        if (!url.equals("https://github.com/KAKURITU-P/SWingRDP/releases/download/v0.3.1/SWingRDP.InputRuntime.apk"))
            throw new AssertionError("Unexpected Runtime download URL: " + url);
        send(test, "PASS: installed Runtime " + installedState + ", compatibility and canonical v0.3.1 URL");

        var downloadType = loader.loadClass("dev.swingrdp.integration.RuntimeDownload");
        var download = downloadType.getField("INSTANCE").get(null);
        transferRules(loader, downloadType, download);
        send(test, "PASS: streamed progress, cancellation, truncation and download URL allowlist");

        var destination = (File) method(releaseType, "file", Context.class).invoke(release, app);
        Files.createDirectories(destination.toPath().getParent());
        if (network) {
            Files.deleteIfExists(destination.toPath());
            var start = method(downloadType, "start", Context.class);
            test.runOnMainSync(() -> {
                invoke(start, download, app);
                invoke(method(downloadType, "cancel"), download);
            });
            awaitState(test, downloadType, download, state -> state.equals("Idle"));
            for (int attempt = 0; attempt < 2; attempt++) {
                test.runOnMainSync(() -> invoke(start, download, app));
                var failure = awaitState(test, downloadType, download, state -> state.startsWith("Failed"));
                send(test, "PASS: unpublished GitHub asset fails without staging APK: " + failure);
                if (destination.exists()) throw new AssertionError("Failure left an installable file");
            }
            try (var files = Files.list(destination.toPath().getParent())) {
                if (files.anyMatch(f -> f.toString().endsWith(".part")))
                    throw new AssertionError("Cancelled or failed transfer left a partial download");
            }
        }
        var verify = method(releaseType, "verify", Context.class, File.class);
        var verifyPackage = method(releaseType, "verifyPackage", Context.class, File.class);
        var temp = File.createTempFile("verified-runtime-", ".apk", app.getCacheDir());
        try {
            try (var fixture = test.getContext().getAssets().open("Runtime-Candidate.apk")) {
                Files.copy(fixture, temp.toPath(), StandardCopyOption.REPLACE_EXISTING);
            }
            verify.invoke(release, app, temp);
            if (installedState.equals("COMPATIBLE")) {
                var oldPath = app.getPackageManager().getApplicationInfo("dev.swingrdp.input.runtime", 0).sourceDir;
                requireRejected(verifyPackage, release, app, new File(oldPath));
            }
            if (stage) Files.copy(temp.toPath(), destination.toPath(), StandardCopyOption.REPLACE_EXISTING);
            try (var altered = new RandomAccessFile(temp, "rw")) {
                altered.seek(128);
                int value = altered.read();
                altered.seek(128);
                altered.write(value ^ 1);
            }
            requireRejected(verify, release, app, temp);
            send(test, "PASS: signed candidate accepted; byte-modified APK rejected");
        } finally { temp.delete(); }
    }

    private static void transferRules(ClassLoader loader, Class<?> type, Object target) throws Exception {
        var trusted = method(type, "trustedDownloadUrl", URL.class);
        if (!(Boolean) trusted.invoke(target, new URL("https://release-assets.githubusercontent.com/a")) ||
            (Boolean) trusted.invoke(target, new URL("https://github.com.example.invalid/a")) ||
            (Boolean) trusted.invoke(target, new URL("http://github.com/a")) ||
            (Boolean) trusted.invoke(target, new URL("https://account@github.com/a")))
            throw new AssertionError("Download redirect rules failed");
        var find = method(type, "assetForPin", String.class, String.class);
        var pin = "a".repeat(64);
        var canonical = "https://github.com/KAKURITU-P/SWingRDP/releases/download/v0.3.1/SWingRDP.InputRuntime.apk";
        var asset = new org.json.JSONObject().put("name", "SWingRDP.InputRuntime.apk")
            .put("digest", "sha256:" + pin).put("browser_download_url", canonical);
        var metadata = new org.json.JSONObject().put("tag_name", "v0.3.1")
            .put("assets", new org.json.JSONArray().put(asset));
        if (!canonical.equals(find.invoke(target, metadata.toString(), pin).toString()))
            throw new AssertionError("Canonical Runtime filename did not resolve by digest");
        requireRejected(find, target, metadata.toString(), "f".repeat(64));
        requireRejected(find, target, metadata.toString().replace("SWingRDP.InputRuntime.apk", "SWingRDP.apk"), pin);
        requireRejected(find, target, metadata.put("tag_name", "v9.9.9").toString(), pin);

        var f0 = loader.loadClass("kotlin.jvm.functions.Function0");
        var f1 = loader.loadClass("kotlin.jvm.functions.Function1");
        var unit = loader.loadClass("kotlin.Unit").getField("INSTANCE").get(null);
        var cancelled = new AtomicBoolean();
        var stop = Proxy.newProxyInstance(loader, new Class<?>[]{f0}, (self, m, values) -> cancelled.get());
        var progress = new java.util.ArrayList<Long>();
        var report = Proxy.newProxyInstance(loader, new Class<?>[]{f1}, (self, m, values) -> {
            progress.add((Long) values[0]);
            return unit;
        });
        var copy = method(type, "copy", java.io.InputStream.class, java.io.OutputStream.class, long.class, f0, f1);
        var bytes = new byte[140_000];
        var output = new ByteArrayOutputStream();
        copy.invoke(target, new ByteArrayInputStream(bytes), output, (long) bytes.length, stop, report);
        if (output.size() != bytes.length || progress.size() < 2 || progress.get(progress.size() - 1) != bytes.length)
            throw new AssertionError("Streaming progress failed");
        requireRejected(copy, target, new ByteArrayInputStream(new byte[1]), output, 2L, stop, report);
        var stopAtProgress = Proxy.newProxyInstance(loader, new Class<?>[]{f1}, (self, m, values) -> {
            cancelled.set(true); return unit;
        });
        var partial = new ByteArrayOutputStream();
        copy.invoke(target, new ByteArrayInputStream(bytes), partial, (long) bytes.length, stop, stopAtProgress);
        if (partial.size() <= 0 || partial.size() >= bytes.length) throw new AssertionError("Transfer cancellation failed");
    }

    private static String awaitState(Instrumentation test, Class<?> type, Object receiver, Predicate<String> match) {
        var state = method(type, "getState");
        var value = new java.util.concurrent.atomic.AtomicReference<>("");
        long deadline = SystemClock.uptimeMillis() + 28000;
        do {
            test.runOnMainSync(() -> value.set(invoke(state, receiver).toString()));
            if (match.test(value.get())) return value.get();
            SystemClock.sleep(100);
        } while (SystemClock.uptimeMillis() < deadline);
        throw new AssertionError("Runtime download did not settle: " + value.get());
    }

    private static void requireRejected(Method target, Object receiver, Object... args) throws Exception {
        try { target.invoke(receiver, args); }
        catch (InvocationTargetException rejected) {
            if (rejected.getCause() instanceof SecurityException || rejected.getCause() instanceof IOException) return;
            throw rejected;
        }
        throw new AssertionError("Expected a rejected Runtime file");
    }

    private static Method method(Class<?> type, String name, Class<?>... args) {
        try {
            var m = type.getDeclaredMethod(name, args);
            m.setAccessible(true);
            return m;
        } catch (ReflectiveOperationException e) { throw new IllegalStateException(e); }
    }

    private static Object invoke(Method m, Object receiver, Object... args) {
        try { return m.invoke(receiver, args); }
        catch (ReflectiveOperationException e) { throw new IllegalStateException(e); }
    }

    private static void send(Instrumentation test, String message) {
        var report = new Bundle();
        report.putString("stream", message + "\n");
        test.sendStatus(0, report);
    }
}
