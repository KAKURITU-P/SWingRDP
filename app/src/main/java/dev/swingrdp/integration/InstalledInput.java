// SPDX-License-Identifier: Apache-2.0
package dev.swingrdp.integration;

import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import java.io.IOException;

/** Launches Android-installed originals with their own UID and private data. */
final class InstalledInput {
    static boolean supports(InputCatalog.Entry item) {
        return switch (item.packageName()) {
            case "com.kakuritu.wingrdpad.vn" ->
                item.sha256().equals("02a0a78f30f2b2ebed90913ec85fa8f5e31ef49d029d741d9ae3efd942fe7c2b");
            case "com.kakuritu.wingrdpad.vol2" ->
                item.sha256().equals("2f8c8652dc7d19026102afa3d0b20b3e377762559cc3afe3a220a320c9a3b7a8");
            default -> false;
        };
    }

    static Intent verifiedLaunch(Context context, InputCatalog.Entry item) throws IOException {
        if (!supports(item)) throw new IOException("This Input APK is not supported for launch");
        var manager = context.getPackageManager();
        try {
            var app = manager.getApplicationInfo(item.packageName(), PackageManager.ApplicationInfoFlags.of(0));
            if (!InputCatalog.hash(new java.io.File(app.sourceDir).toPath()).equals(item.sha256()))
                throw new IOException("Installed Input does not match the original APK");
        } catch (PackageManager.NameNotFoundException missing) {
            throw new IOException("Install the original APK in Android first");
        }
        var launch = manager.getLaunchIntentForPackage(item.packageName());
        if (launch == null) throw new IOException("Installed Input cannot be launched");
        return launch;
    }
}
