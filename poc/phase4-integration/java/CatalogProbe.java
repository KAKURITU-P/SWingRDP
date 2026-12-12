// SPDX-License-Identifier: Apache-2.0
package dev.swingrdp.integration;

import android.content.Context;
import android.net.Uri;
import android.util.Log;
import java.io.File;
import java.io.IOException;

/** Fixed private fixture. Accessible only through the DUMP-protected validation receiver. */
final class CatalogProbe {
    static final String ACTION = "dev.swingrdp.phase4.integration.TEST_CATALOG";

    static void run(Context context) {
        new Thread(() -> {
            try {
                var app = context.getApplicationContext();
                var fixture = new File(app.getFilesDir(), "catalog-probe-fx.apk");
                var catalog = new InputCatalog(app);
                var entry = catalog.add(Uri.fromFile(fixture));
                if (!catalog.list().contains(entry))
                    throw new IllegalStateException("Imported APK missing from the catalog");
                Log.i("SWingRDP4-Catalog", "stored " + entry.packageName() + " " + entry.version()
                    + " apk=" + entry.sha256() + " signers=" + entry.signers());
            } catch (IOException | RuntimeException error) {
                Log.e("SWingRDP4-Catalog", "fixture import failed", error);
            }
        }, "catalog-fixture").start();
    }
}