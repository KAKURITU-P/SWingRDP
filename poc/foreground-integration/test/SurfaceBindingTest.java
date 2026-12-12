// SPDX-License-Identifier: Apache-2.0
package dev.swingrdp.integration;

import java.util.ArrayList;
import java.util.Arrays;

public final class SurfaceBindingTest {
    public static void main(String[] args) {
        var output = new SurfaceBinding<String>();
        var applied = new ArrayList<String>();
        Object first = new Object();
        Object replacement = new Object();
        output.attach(first, "first", applied::add);
        output.attach(replacement, "replacement", applied::add);
        output.detach(first, applied::add);
        output.bindCurrent(applied::add);
        output.detach(replacement, applied::add);
        output.bindCurrent(applied::add);
        var expected = Arrays.asList("first", "replacement", "replacement", null, null);
        if (!expected.equals(applied)) throw new AssertionError(applied);
        System.out.println("Surface replacement, stale destruction and detach verified");
    }
}