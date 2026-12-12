// SPDX-License-Identifier: Apache-2.0
package dev.swingrdp.phase4.windows;

import android.app.Activity;
import android.app.ActivityManager;
import android.app.ActivityOptions;
import android.app.AlertDialog;
import android.app.Presentation;
import android.content.Intent;
import android.graphics.Color;
import android.hardware.display.DisplayManager;
import android.hardware.display.VirtualDisplay;
import android.os.Bundle;
import android.util.Log;
import android.view.MotionEvent;
import android.view.SurfaceHolder;
import android.view.SurfaceView;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

public final class DisplayProbe extends Activity implements SurfaceHolder.Callback {
    private static final String TAG = "SWingRDP4-Windows";
    private VirtualDisplay secondary;
    private SurfaceView pane;
    private Presentation presentation;

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        var root = new FrameLayout(this);
        root.setBackgroundColor(0xff142034);
        pane = new SurfaceView(this);
        root.addView(pane);
        root.addOnLayoutChangeListener((view, left, top, right, bottom, ol, ot, or, ob) -> {
            if (right - left == or - ol && bottom - top == ob - ot) return;
            int scale = Math.min((right - left) / 27, (bottom - top - 80) / 31);
            if (scale < 1) return;
            var params = new FrameLayout.LayoutParams(27 * scale, 31 * scale,
                android.view.Gravity.BOTTOM | android.view.Gravity.CENTER_HORIZONTAL);
            pane.setLayoutParams(params);
        });
        pane.setOnTouchListener((view, event) -> {
            if (event.getActionMasked() == MotionEvent.ACTION_UP) Log.i(TAG, "physical display parent received UP");
            return true;
        });
        pane.getHolder().addCallback(this);
        setContentView(root);
    }

    @Override public void surfaceCreated(SurfaceHolder holder) {}
    @Override public void surfaceChanged(SurfaceHolder holder, int format, int width, int height) {
        if (width * 31 != height * 27 || width < 27) return;
        if (secondary != null) {
            secondary.resize(width, height, getResources().getDisplayMetrics().densityDpi);
            return;
        }
        var dm = getSystemService(DisplayManager.class);
        secondary = dm.createVirtualDisplay("SWingRDP4-WindowProbe", width, height,
            getResources().getDisplayMetrics().densityDpi, holder.getSurface(),
            DisplayManager.VIRTUAL_DISPLAY_FLAG_OWN_CONTENT_ONLY | DisplayManager.VIRTUAL_DISPLAY_FLAG_PRESENTATION);
        if (secondary == null) {
            Log.e(TAG, "virtual display unavailable");
            return;
        }
        int id = secondary.getDisplay().getDisplayId();
        Log.i(TAG, "private display=" + id + " size=" + width + "x" + height);
        var foreign = new Intent().setClassName("com.kakuritu.wingrdpad.vn", "com.kakuritu.wingrdpad.vn.MainActivity");
        Log.i(TAG, "unmodified installed VN start allowed=" +
            getSystemService(ActivityManager.class).isActivityStartAllowedOnDisplay(this, id, foreign));
        var local = new Intent(this, DialogActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        if (getIntent().getBooleanExtra("presentation", false)) {
            presentation = new Presentation(this, secondary.getDisplay());
            var title = new TextView(presentation.getContext());
            title.setBackgroundColor(Color.WHITE);
            title.setText("Separate Presentation window");
            title.setGravity(android.view.Gravity.CENTER);
            presentation.setContentView(title);
            presentation.setOnShowListener(dialog -> Log.i(TAG, "presentation shown display=" + id));
            presentation.setOnDismissListener(dialog -> Log.i(TAG, "presentation dismissed"));
            presentation.show();
            return;
        }
        var options = ActivityOptions.makeBasic().setLaunchDisplayId(id);
        startActivity(local, options.toBundle());
    }

    @Override public void surfaceDestroyed(SurfaceHolder holder) {
        if (presentation != null) { presentation.dismiss(); presentation = null; }
        if (secondary != null) { secondary.release(); secondary = null; }
    }

    public static final class DialogActivity extends Activity {
        @Override protected void onCreate(Bundle state) {
            super.onCreate(state);
            var content = new LinearLayout(this);
            content.setOrientation(LinearLayout.VERTICAL);
            content.setBackgroundColor(Color.WHITE);
            var status = new TextView(this);
            status.setText("Virtual Display control activity");
            var show = new Button(this);
            show.setText("Open preset dialog");
            show.setOnClickListener(view -> {
                var input = new EditText(this);
                input.setHint("Test preset name");
                var dialog = new AlertDialog.Builder(this).setTitle("Separate Android Window")
                    .setView(input).setPositiveButton("Save", (d, w) -> status.setText(input.getText()))
                    .setNegativeButton("Cancel", null).create();
                dialog.setOnShowListener(d -> {
                    Log.i(TAG, "dialog shown display=" + getDisplay().getDisplayId());
                    input.requestFocus();
                    dialog.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE);
                });
                dialog.setOnDismissListener(d -> Log.i(TAG, "dialog dismissed"));
                dialog.show();
            });
            content.addView(status);
            content.addView(show);
            setContentView(content);
            Log.i(TAG, "control activity display=" + getDisplay().getDisplayId());
            show.postDelayed(show::performClick, 400);
        }

        @Override public boolean dispatchTouchEvent(MotionEvent event) {
            if (event.getActionMasked() == MotionEvent.ACTION_UP) Log.i(TAG, "secondary Activity received UP");
            return super.dispatchTouchEvent(event);
        }
    }
}
