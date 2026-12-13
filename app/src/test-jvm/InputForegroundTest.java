// SPDX-License-Identifier: Apache-2.0
package dev.swingrdp.integration;

import java.util.ArrayList;
import java.util.List;

/** Standalone regression test for release and suppression without replacing a connected source. */
public final class InputForegroundTest {
    public static void main(String[] args) {
        var dispatcher = new InputDispatcher();
        var events = new ArrayList<String>();
        dispatcher.setSink(new InputDispatcher.Sink() {
            @Override public void key(int code, boolean down, boolean extended) { events.add("key " + code + " " + down); }
            @Override public void button(int button, boolean down) { events.add("button " + button + " " + down); }
            @Override public void move(int dx, int dy) { events.add("move"); }
            @Override public void wheel(int dx, int dy) { events.add("wheel"); }
            @Override public void unicode(int codePoint) { events.add("unicode"); }
        });
        try (var source = java.util.Objects.requireNonNull(dispatcher.tryAcquire())) {
            source.key(30, true, false, 1);
            source.button(1, true);
            dispatcher.setInteractive(false);
            source.key(31, true, false, 0);
            source.button(2, true);
            source.move(3, 3);
            source.wheel(1, 1);
            source.unicode('x');
            if (dispatcher.tryAcquire() != null) throw new AssertionError("Backgrounding replaced the input source");
            dispatcher.setInteractive(false);
            dispatcher.setInteractive(true);
            source.move(1, 1);
        }
        var expected = List.of("key 29 true", "key 30 true", "button 1 true", "key 30 false", "key 29 false", "button 1 false", "move");
        if (!events.equals(expected)) throw new AssertionError(events.toString());
        System.out.println("PASS: modifiers and buttons released, background input dropped, same source resumed");
    }
}
