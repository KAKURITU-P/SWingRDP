// SPDX-License-Identifier: Apache-2.0
package dev.swingrdp.compatfixture;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.os.Bundle;
import android.util.Log;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

/** Changes only the requested window attachment for the same real Android AlertDialog. */
public final class SecondaryWindowOwnershipFixture extends Activity {
    private static final String TAG = "SwingWindowOwnership";
    private enum Route { ACTIVITY, PANEL, TOKEN_ONLY, TOKEN_NO_SHADOW }
    static SecondaryWindowOwnershipFixture ready;
    private AlertDialog current;
    private TextView status;
    private LinearLayout panel;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        status = new TextView(this);
        status.setText("Awaiting dialog test");
        panel.addView(status);
        addButton(panel, "Open Activity-owned dialog", Route.ACTIVITY);
        addButton(panel, "Open embedded panel dialog", Route.PANEL);
        addButton(panel, "Open dialog with token only", Route.TOKEN_ONLY);
        addButton(panel, "Open embedded dialog without shadow", Route.TOKEN_NO_SHADOW);
        setContentView(panel);
        getWindow().getDecorView().post(() -> {
            if (isFinishing()) return;
            ready = this;
            moveTaskToBack(true);
        });
    }

    View takeContent() {
        if (panel.getParent() instanceof android.view.ViewGroup parent) parent.removeView(panel);
        return panel;
    }

    @Override protected void onDestroy() {
        if (current != null) current.dismiss();
        if (ready == this) ready = null;
        super.onDestroy();
    }

    private void addButton(LinearLayout panel, String label, Route route) {
        var button = new Button(this);
        button.setText(label);
        button.setOnClickListener(anchor -> showDialog(anchor, route));
        panel.addView(button);
    }

    private void showDialog(View anchor, Route route) {
        if (current != null) current.dismiss();
        var token = anchor.getWindowToken();
        var activityToken = getWindow().getDecorView().getWindowToken();
        if (token == null || token == activityToken) {
            status.setText("Test requires the content view to be attached to the embedded root");
            return;
        }
        String mode = route.name();
        var dialog = new AlertDialog(this) {
            @Override public boolean dispatchTouchEvent(MotionEvent event) {
                if (event.getActionMasked() != MotionEvent.ACTION_MOVE) {
                    Log.i(TAG, mode + " touch " + event.getActionMasked() + " local=" + event.getX() + "," + event.getY() +
                        " raw=" + event.getRawX() + "," + event.getRawY());
                }
                return super.dispatchTouchEvent(event);
            }
        };
        dialog.setTitle("Secondary Window");
        dialog.setMessage("Android AlertDialog");
        dialog.setButton(DialogInterface.BUTTON_POSITIVE, "Confirm", (DialogInterface.OnClickListener) (d, button) -> {
            status.setText("Confirmed " + mode);
            Log.i(TAG, "confirmed " + mode);
        });
        dialog.setButton(DialogInterface.BUTTON_NEGATIVE, "Cancel", (DialogInterface.OnClickListener) null);
        var window = dialog.getWindow();
        if (route != Route.ACTIVITY) {
            var attributes = window.getAttributes();
            attributes.token = token;
            if (route == Route.PANEL) attributes.type = WindowManager.LayoutParams.TYPE_APPLICATION_PANEL;
            window.setAttributes(attributes);
        }
        if (route == Route.TOKEN_NO_SHADOW) {
            dialog.create();
            window.setElevation(0f);
            window.getDecorView().setZ(0f);
        }
        dialog.setOnDismissListener(ignored -> {
            if (current == dialog) current = null;
            Log.i(TAG, "dismissed " + mode);
        });
        try {
            current = dialog;
            dialog.show();
            var confirm = dialog.getButton(DialogInterface.BUTTON_POSITIVE);
            confirm.addOnLayoutChangeListener((view, x1, y1, x2, y2, oldX1, oldY1, oldX2, oldY2) -> {
                var xy = new int[2];
                confirm.getLocationOnScreen(xy);
                Log.i(TAG, mode + " confirm bounds " + xy[0] + "," + xy[1] + " "
                    + confirm.getWidth() + "x" + confirm.getHeight());
            });
            status.setText("show returned: " + mode);
            Log.i(TAG, "show returned " + mode + "; activity and embedded tokens differ; display="
                + getDisplay().getDisplayId() + " type=" + window.getAttributes().type
                + " decorZ=" + window.getDecorView().getZ());
        } catch (WindowManager.BadTokenException error) {
            current = null;
            status.setText("Rejected token: " + mode);
            Log.i(TAG, "rejected " + mode, error);
        }
    }
}
