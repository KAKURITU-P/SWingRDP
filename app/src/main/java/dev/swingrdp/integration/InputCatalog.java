// SPDX-License-Identifier: Apache-2.0
package dev.swingrdp.integration;

import android.content.Context;
import android.content.pm.PackageManager;
import android.net.Uri;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

final class InputCatalog {
    private final Context context;
    private final File directory;
    record Entry(String title, String packageName, String version, long versionCode, String sha256, List<String> signers) {}

    InputCatalog(Context context) {
        this.context = context.getApplicationContext();
        directory = new File(context.getFilesDir(), "input-catalog");
    }

    synchronized List<Entry> list() {
        var entries = new ArrayList<Entry>();
        var files = directory.listFiles((parent, name) -> name.matches("[0-9a-f]{64}\\.apk"));
        if (files == null) return entries;
        for (var file : files) {
            try { entries.add(read(file, file.getName().substring(0, 64))); }
            catch (IOException error) { android.util.Log.w("SWingRDP4-Catalog", "Stored APK unavailable"); }
        }
        entries.sort(Comparator.comparing(Entry::title).thenComparing(Entry::sha256));
        return entries;
    }

    synchronized Entry add(Uri uri) throws IOException {
        Files.createDirectories(directory.toPath());
        var files = directory.listFiles((parent, name) -> name.endsWith(".apk"));
        if (files == null || files.length >= 16) throw new IOException("Input catalog is full");
        var staging = Files.createDirectories(directory.toPath().resolve("staging"));
        var staged = Files.createTempFile(staging, "incoming-", ".apk");
        try {
            var digest = sha256();
            try (var input = context.getContentResolver().openInputStream(uri);
                 var output = Files.newOutputStream(staged)) {
                if (input == null) throw new IOException("APK could not be opened");
                byte[] buffer = new byte[65536];
                long total = 0;
                for (int count; (count = input.read(buffer)) != -1;) {
                    total += count;
                    if (total > 64L * 1024 * 1024) throw new IOException("APK exceeds 64 MiB");
                    digest.update(buffer, 0, count);
                    output.write(buffer, 0, count);
                }
            }
            String hash = hex(digest.digest());
            var metadata = read(staged.toFile(), hash);
            var destination = new File(directory, hash + ".apk").toPath();
            if (!Files.exists(destination)) Files.move(staged, destination, StandardCopyOption.ATOMIC_MOVE);
            return metadata;
        } finally {
            Files.deleteIfExists(staged);
        }
    }

    synchronized void remove(Entry entry) throws IOException {
        Files.deleteIfExists(archive(entry).toPath());
    }

    private File archive(Entry entry) throws IOException {
        if (!entry.sha256().matches("[0-9a-f]{64}")) throw new IOException("Invalid catalog hash");
        return new File(directory, entry.sha256() + ".apk");
    }

    synchronized String eligibility(Entry entry) {
        try {
            var apk = archive(entry);
            var info = context.getPackageManager().getPackageArchiveInfo(apk.getPath(),
                PackageManager.PackageInfoFlags.of(PackageManager.GET_ACTIVITIES));
            if (info == null || info.applicationInfo == null) return "APKを読み込めません";
            if (info.applicationInfo.minSdkVersion > android.os.Build.VERSION.SDK_INT)
                return "必要なAndroidバージョンに達していません";
            if (info.activities == null || info.activities.length == 0)
                return "実行可能なActivityがありません。単体で使えるAPKを選んでください";
            if (entry.packageName().equals(context.getPackageName()) ||
                entry.packageName().equals("dev.swingrdp.input.runtime"))
                return "HostとRuntime自身はInputとして適用できません";
            return "";
        } catch (IOException error) { return "APK原本を確認できません"; }
    }

    private Entry read(File apk, String hash) throws IOException {
        var manager = context.getPackageManager();
        var info = manager.getPackageArchiveInfo(apk.getPath(),
            PackageManager.PackageInfoFlags.of(PackageManager.GET_SIGNING_CERTIFICATES));
        if (info == null || info.applicationInfo == null || info.signingInfo == null)
            throw new IOException("Signed APK metadata is unavailable");
        var certificates = info.signingInfo.getApkContentsSigners();
        if (certificates == null || certificates.length == 0) throw new IOException("APK signer is unavailable");
        var signers = new ArrayList<String>();
        for (var certificate : certificates) signers.add(hex(sha256().digest(certificate.toByteArray())));
        info.applicationInfo.sourceDir = apk.getPath();
        info.applicationInfo.publicSourceDir = apk.getPath();
        return new Entry(manager.getApplicationLabel(info.applicationInfo).toString(), info.packageName,
            info.versionName + " (" + info.getLongVersionCode() + ")", info.getLongVersionCode(), hash, List.copyOf(signers));
    }

    static String hash(java.nio.file.Path path) throws IOException {
        var sum = sha256();
        try (var input = new java.security.DigestInputStream(Files.newInputStream(path), sum)) {
            byte[] buffer = new byte[65536];
            while (input.read(buffer) != -1) { /* DigestInputStream updates the digest. */ }
        }
        return hex(sum.digest());
    }

    private static MessageDigest sha256() {
        try { return MessageDigest.getInstance("SHA-256"); }
        catch (NoSuchAlgorithmException impossible) { throw new IllegalStateException(impossible); }
    }

    static String hex(byte[] bytes) {
        var value = new StringBuilder(bytes.length * 2);
        for (byte item : bytes) {
            value.append(Character.forDigit((item >>> 4) & 15, 16));
            value.append(Character.forDigit(item & 15, 16));
        }
        return value.toString();
    }
}
