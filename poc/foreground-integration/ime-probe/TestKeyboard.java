// SPDX-License-Identifier: Apache-2.0
package dev.swingrdp.foreground.imeprobe;

import android.inputmethodservice.InputMethodService;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.widget.Button;
import android.widget.LinearLayout;

public final class TestKeyboard extends InputMethodService {
    @Override public boolean onEvaluateInputViewShown() { return true; }

    @Override public void onStartInputView(EditorInfo info, boolean restarting) {
        super.onStartInputView(info, restarting);
        android.util.Log.i("SWingImeProbe", "editor package=" + (info == null ? "(none)" : info.packageName));
    }

    @Override public View onCreateInputView() {
        var row = new LinearLayout(this);
        row.setBackgroundColor(0xffeeeeee);
        var key = new Button(this);
        key.setText("K");
        int height = (int)(86 * getResources().getDisplayMetrics().density);
        row.addView(key, new LinearLayout.LayoutParams(-1, height));
        key.setOnClickListener(view -> {
            EditorInfo editor = getCurrentInputEditorInfo();
            var connection = getCurrentInputConnection();
            if (editor != null && connection != null && ("com.kakuritu.wingrdpad.vn".equals(editor.packageName)
                || "dev.swingrdp.foreground.runtime".equals(editor.packageName))) {
                android.util.Log.i("SWingImeProbe", "key tap commit=" + connection.commitText("K", 1));
            }
        });
        return row;
    }
}
