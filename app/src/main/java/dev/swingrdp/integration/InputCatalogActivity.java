// SPDX-License-Identifier: Apache-2.0
package dev.swingrdp.integration;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import java.io.IOException;
import java.util.concurrent.Executors;

public final class InputCatalogActivity extends Activity {
    private static final int OPEN_APK = 1;
    private final java.util.concurrent.ExecutorService worker = Executors.newSingleThreadExecutor();
    private Button add;
    private TextView entries;
    private LinearLayout launches;
    private InputCatalog catalog;

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        var layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        add = new Button(this);
        add.setText("Add local Input APK");
        add.setOnClickListener(view -> {
            var pick = new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE);
            startActivityForResult(pick.setType("application/vnd.android.package-archive"), OPEN_APK);
        });
        entries = new TextView(this);
        var scroll = new ScrollView(this);
        scroll.addView(entries);
        layout.addView(add);
        launches = new LinearLayout(this);
        launches.setOrientation(LinearLayout.VERTICAL);
        layout.addView(launches);
        layout.addView(scroll);
        setContentView(layout);
        catalog = new InputCatalog(this);
        refresh(null);
    }

    private void refresh(Uri selected) {
        add.setEnabled(false);
        worker.execute(() -> {
            var message = new StringBuilder();
            try { if (selected != null) catalog.add(selected); }
            catch (IOException | SecurityException error) {
                message.append("Import failed: ").append(error.getMessage()).append("\n\n");
            }
            var inventory = catalog.list();
            for (var item : inventory) {
                message.append(item.title()).append('\n').append(item.packageName()).append('\n')
                    .append(item.version()).append("\nAPK SHA-256: ").append(item.sha256())
                    .append("\nSigner SHA-256: ").append(String.join(", ", item.signers())).append("\n\n");
            }
            runOnUiThread(() -> {
                if (!isDestroyed()) {
                    entries.setText(message.toString());
                    launches.removeAllViews();
                    for (var item : inventory) {

                        if (!InstalledInput.supports(item)) continue;
                        var open = new Button(this);
                        open.setText("Open " + item.title());
                        open.setOnClickListener(view -> launch(item));
                        launches.addView(open);
                    }
                    add.setEnabled(true);
                }
            });
        });
    }

    private void launch(InputCatalog.Entry item) {
        worker.execute(() -> {
            try {
                Intent intent = InstalledInput.verifiedLaunch(this, item);
                runOnUiThread(() -> {
                    if (isDestroyed() || !hasWindowFocus()) return;
                    try {
                        HostRuntime.replaceInput();
                        startActivity(intent);
                    } catch (android.content.ActivityNotFoundException | SecurityException error) {
                        entries.setText("Installed Input cannot be launched");
                    }
                });
            } catch (IOException error) {
                runOnUiThread(() -> { if (!isDestroyed()) entries.setText(error.getMessage()); });
            }
        });
    }

    @Override protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (request == OPEN_APK && result == RESULT_OK && data != null && data.getData() != null)
            refresh(data.getData());
    }

    @Override protected void onDestroy() {
        worker.shutdown();
        super.onDestroy();
    }
}
