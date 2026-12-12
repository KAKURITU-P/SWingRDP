// SPDX-License-Identifier: Apache-2.0
package dev.swingrdp.phase2.host;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.util.Log;
import java.io.IOException;

/** Test-only control protected by the shell's DUMP permission. */
public final class ExternalInputControl extends BroadcastReceiver {
    @Override public void onReceive(Context context, Intent intent) {
        if (!"dev.swingrdp.phase2.SET_EXTERNAL".equals(intent.getAction()) || !intent.hasExtra("enabled")) return;
        try {
            LoopbackProbe.setEnabled(intent.getBooleanExtra("enabled", false));
        } catch (IOException error) {
            Log.e("SWingRdpExternal", "Could not change external input", error);
        }
    }
}
