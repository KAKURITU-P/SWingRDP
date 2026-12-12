// SPDX-License-Identifier: Apache-2.0
package dev.swingrdp.integration;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.net.Uri;
import android.widget.Toast;

final class ForegroundInput {
    static final String VN = "02a0a78f30f2b2ebed90913ec85fa8f5e31ef49d029d741d9ae3efd942fe7c2b";
    static final String FX = "2f8c8652dc7d19026102afa3d0b20b3e377762559cc3afe3a220a320c9a3b7a8";

    static void open(Activity source, String hash) {
        String input = switch (hash) { case VN -> "vn"; case FX -> "fx"; default -> null; };
        if (input == null) return;
        var uri = Uri.parse("content://dev.swingrdp.foreground.host.input/" + hash);
        var intent = new Intent().setClassName("dev.swingrdp.foreground.runtime",
            "com.nextvm.app.SwingRdpStageOneActivity").setData(uri).putExtra("input", input)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        try { source.startActivity(intent); }
        catch (ActivityNotFoundException | SecurityException error) {
            Toast.makeText(source, "Matching Input Runtime is unavailable", Toast.LENGTH_LONG).show();
        }
    }
}
