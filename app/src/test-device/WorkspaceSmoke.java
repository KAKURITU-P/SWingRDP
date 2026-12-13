// SPDX-License-Identifier: Apache-2.0
package dev.swingrdp.test;

import android.app.Activity;
import android.app.Instrumentation;
import android.graphics.Rect;
import android.os.Bundle;
import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.util.List;

final class WorkspaceSmoke {
    static void run(Instrumentation test, Activity activity) throws Exception {
        var loader = activity.getClassLoader();
        var workspace = loader.loadClass("dev.swingrdp.integration.WorkspacePanes");
        var fold = loader.loadClass(workspace.getName() + "$Fold");
        Constructor<?> feature = fold.getDeclaredConstructor(Rect.class, boolean.class);
        feature.setAccessible(true);
        var placement = loader.loadClass(workspace.getName() + "$Placement");
        Object[] modes = placement.getEnumConstants();
        var companion = workspace.getField("Companion").get(null);
        Method resolve = companion.getClass().getDeclaredMethod("resolve",
            int.class, int.class, int.class, int.class, placement, int.class, float.class, Boolean.class, boolean.class, List.class);
        resolve.setAccessible(true);

        Object vertical = resolve.invoke(companion, 560, 980, 6, 32, modes[0], 47, 16f / 9f, null, true, List.of());
        if ((Boolean) get(vertical, "getSideBySide")) throw new AssertionError("Portrait should stack in auto");
        Object horizontal = resolve.invoke(companion, 980, 560, 6, 32, modes[0], 47, 16f / 9f, null, true, List.of());
        if (!(Boolean) get(horizontal, "getSideBySide")) throw new AssertionError("Landscape should use sides in auto");
        Object stacked = resolve.invoke(companion, 980, 560, 6, 32, modes[1], 35, 16f / 9f, null, true, List.of());
        Object sides = resolve.invoke(companion, 560, 980, 6, 32, modes[2], 35, 16f / 9f, null, true, List.of());
        if ((Boolean) get(stacked, "getSideBySide") || !(Boolean) get(sides, "getSideBySide"))
            throw new AssertionError("Selected free placement was not applied");
        Object nearlySquare = resolve.invoke(companion, 997, 1000, 6, 32, modes[0], 47, 4f / 3f, null, true, List.of());
        boolean side = (Boolean) get(nearlySquare, "getSideBySide");
        Object nearlySquareAgain = resolve.invoke(companion, 1001, 999, 6, 32, modes[0], 47, 4f / 3f, side, true, List.of());
        if ((Boolean) get(nearlySquareAgain, "getSideBySide") != side)
            throw new AssertionError("A small resize flipped the near-square automatic layout");

        var verticalHinge = feature.newInstance(new Rect(470, 0, 510, 850), true);
        Object book = resolve.invoke(companion, 1000, 850, 6, 32, modes[1], 60, 4f / 3f, null, true, List.of(verticalHinge));
        assertBounds(book, new Rect(0, 0, 470, 850), new Rect(510, 0, 1000, 850));
        var horizontalHinge = feature.newInstance(new Rect(0, 480, 740, 500), false);
        Object tabletop = resolve.invoke(companion, 740, 1000, 6, 32, modes[2], 35, 4f / 3f, null, true, List.of(horizontalHinge));
        assertBounds(tabletop, new Rect(0, 0, 740, 480), new Rect(0, 500, 740, 1000));
        Object displayOnly = resolve.invoke(companion, 740, 1000, 6, 32, modes[0], 47, 4f / 3f, null, false, List.of(horizontalHinge));
        assertBounds(displayOnly, new Rect(0, 500, 740, 1000), null);
        var foldLine = feature.newInstance(new Rect(0, 500, 740, 500), false);
        Object zeroWidth = resolve.invoke(companion, 740, 1000, 6, 32, modes[2], 35, 4f / 3f, null, true, List.of(foldLine));
        assertBounds(zeroWidth, new Rect(0, 0, 740, 500), new Rect(0, 500, 740, 1000));

        var status = new Bundle();
        status.putString("stream", "PASS: ordinary auto, fixed axes, near-square stability, hinge overrides, display-only and zero-width fold\n");
        test.sendStatus(0, status);
    }

    private static void assertBounds(Object result, Rect display, Rect input) throws Exception {
        if (!display.equals(get(result, "getDisplay")) || !java.util.Objects.equals(input, get(result, "getInput"))
            || !(Boolean) get(result, "getHingeUsed")) throw new AssertionError("Unsafe bounds: " + result);
    }

    private static Object get(Object target, String name) throws Exception {
        var method = target.getClass().getDeclaredMethod(name);
        method.setAccessible(true);
        return method.invoke(target);
    }
}
