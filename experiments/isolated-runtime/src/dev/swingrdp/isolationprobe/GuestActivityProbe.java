// SPDX-License-Identifier: Apache-2.0
package dev.swingrdp.isolationprobe;

import android.app.Activity;
import android.app.Application;
import android.app.Dialog;
import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.os.Bundle;
import android.view.ContextThemeWrapper;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.PopupWindow;
import android.widget.TextView;

/** Separates system Activity launch from the public instrumentation test API. */
public final class GuestActivityProbe {
    static final int WIDTH = 288;
    static final int HEIGHT = 184;

    public static final class LaunchCanary extends Activity {
        @Override protected void onCreate(Bundle state) { super.onCreate(state); finish(); }
    }

    static void run(Context isolated, Class<?> selected, Bundle result) {
        try {
            isolated.startActivity(new Intent(isolated, LaunchCanary.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            result.putString("system-activity", "request returned; launch unconfirmed");
        } catch (RuntimeException error) {
            result.putString("system-activity", reason(error));
        }

        var context = new ContextThemeWrapper(isolated, android.R.style.Theme_Material_Light_NoActionBar);
        String stage = "construct detached Activity";
        try {
            Class<? extends Activity> type = selected.asSubclass(Activity.class);
            var instrumentation = new Instrumentation();
            Activity detached = instrumentation.newActivity(type.getClassLoader(), type.getName(), new Intent());
            result.putString("detached-activity", "constructed · window=" + (detached.getWindow() != null));
            var activityInfo = new ActivityInfo();
            activityInfo.name = type.getName();
            activityInfo.packageName = isolated.getPackageName();
            activityInfo.applicationInfo = isolated.getApplicationInfo();
            activityInfo.theme = android.R.style.Theme_Material_Light_NoActionBar;
            stage = "construct isolated Application";
            Application application = Instrumentation.newApplication(Application.class, context);
            stage = "Instrumentation local attach";
            Activity activity = instrumentation.newActivity(type, context, null, application,
                new Intent(Intent.ACTION_MAIN), activityInfo, "Fixture in isolated service", null, "fixture", null);
            stage = "call onCreate";
            instrumentation.callActivityOnCreate(activity, null);
            View root = activity.findViewById(android.R.id.content);
            if (root == null) {
                result.putString("local-activity", "onCreate returned without content");
            } else {
                result.putString("local-activity", "onCreate succeeded · attached=" + root.isAttachedToWindow());
                render(root, result);
            }
        } catch (ReflectiveOperationException | RuntimeException | LinkageError error) {
            result.putString("local-activity", stage + ": " + reason(error));
        }
        if (!result.containsKey("activity-frame")) {
            try {
                LayoutInflater.from(context).inflate(android.R.layout.simple_list_item_1, null, false);
                result.putString("layout-inflate", "inflated");
            } catch (RuntimeException | LinkageError error) {
                result.putString("layout-inflate", reasonWithCause(error));
            }
            try {
                var text = new TextView(context);
                text.setText("Isolated framework TextView");
                render(text, result);
                result.putString("framework-view", "constructed and rasterized");
            } catch (RuntimeException | LinkageError error) {
                result.putString("framework-view", reasonWithCause(error));
            }
            result.putString("local-dialog", tryDialog(context));
            result.putString("local-popup", tryPopup(context));
            result.putString("local-ime", tryIme(context));
        }
    }

    private static void render(View content, Bundle result) {
        content.measure(View.MeasureSpec.makeMeasureSpec(WIDTH, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(HEIGHT, View.MeasureSpec.EXACTLY));
        content.layout(0, 0, WIDTH, HEIGHT);
        Bitmap bitmap = Bitmap.createBitmap(WIDTH, HEIGHT, Bitmap.Config.ARGB_8888);
        try {
            var canvas = new Canvas(bitmap);
            canvas.drawColor(Color.WHITE);
            content.draw(canvas);
            int[] pixels = new int[WIDTH * HEIGHT];
            bitmap.getPixels(pixels, 0, WIDTH, 0, 0, WIDTH, HEIGHT);
            result.putIntArray("activity-frame", pixels);
        } finally { bitmap.recycle(); }
    }

    private static String tryDialog(Context context) {
        Dialog dialog = null;
        try {
            dialog = new Dialog(context);
            dialog.setContentView(new TextView(context));
            dialog.show();
            return "show returned; native display unconfirmed";
        } catch (RuntimeException error) { return reason(error); }
        finally {
            if (dialog != null && dialog.isShowing()) {
                try { dialog.dismiss(); } catch (RuntimeException ignored) { /* Failed attach has no usable Window. */ }
            }
        }
    }

    private static String tryPopup(Context context) {
        PopupWindow popup = null;
        try {
            popup = new PopupWindow(new TextView(context), 100, 80);
            popup.showAtLocation(new View(context), Gravity.CENTER, 0, 0);
            return "show returned; native display unconfirmed";
        } catch (RuntimeException error) { return reason(error); }
        finally {
            if (popup != null && popup.isShowing()) {
                try { popup.dismiss(); } catch (RuntimeException ignored) { /* Failed attach has no usable Window. */ }
            }
        }
    }

    private static String tryIme(Context context) {
        try {
            var field = new EditText(context);
            var ime = context.getSystemService(InputMethodManager.class);
            return ime == null ? "no InputMethodManager" : "unattached EditText accepted=" + ime.showSoftInput(field, 0);
        } catch (RuntimeException error) { return reason(error); }
    }

    private static String reason(Throwable error) {
        StackTraceElement[] stack = error.getStackTrace();
        String message = error.getMessage();
        String category = message != null && message.toLowerCase(java.util.Locale.ROOT).contains("isolated") ? " (isolated caller)" : "";
        return error.getClass().getSimpleName() + category + (stack.length == 0 ? "" : " at " + stack[0].getClassName() + "." + stack[0].getMethodName());
    }

    private static String reasonWithCause(Throwable error) {
        return error.getCause() == null ? reason(error) : reason(error) + " → " + reason(error.getCause());
    }
}
