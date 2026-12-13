// SPDX-License-Identifier: Apache-2.0
package dev.swingrdp.updatefixture;

import android.app.Activity;
import android.os.Bundle;
import android.util.Log;
import android.widget.TextView;

public final class UpdateFixtureActivity extends Activity {
    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        if (FixtureVersion.VALUE == 2) throw new IllegalStateException("Injected guest startup failure");
        var presets = getSharedPreferences("fixture", MODE_PRIVATE);
        String previous = presets.getString("preset", "fresh");
        if (FixtureVersion.VALUE == 1) {
            presets.edit().putString("preset", "preserved-old-preset").commit();
        }
        String result = "version=" + FixtureVersion.VALUE + " previous=" + previous;
        Log.i("SwingGuestUpdateFixture", result);
        var text = new TextView(this);
        text.setText(result);
        setContentView(text);
    }
}
