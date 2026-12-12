// SPDX-License-Identifier: Apache-2.0
package dev.swingrdp.integration;

import java.util.ArrayList;
import java.util.List;

public final class InputDispatcherTest {
    static final class RecordingSink implements InputDispatcher.Sink {
        final List<String> events = new ArrayList<>();
        public void key(int code, boolean down, boolean ext) { events.add("k" + code + ":" + down + ":" + ext); }
        public void button(int button, boolean down) { events.add("b" + button + ":" + down); }
        public void move(int x, int y) { events.add("m" + x + ":" + y); }
        public void wheel(int x, int y) { events.add("w" + x + ":" + y); }
        public void unicode(int cp) { events.add("u" + cp); }
    }

    public static void main(String[] args) {
        var dispatcher = new InputDispatcher();
        var sink = new RecordingSink();
        dispatcher.setSink(sink);
        var vn = dispatcher.tryAcquire();
        if (dispatcher.tryAcquire() != null) throw new AssertionError("Concurrent input accepted");
        vn.key(29, true, false, 0);
        vn.key(30, true, false, 1);
        vn.key(29, false, false, 0);
        vn.key(46, true, false, 1);
        vn.key(30, false, false, 0);
        vn.button(1, true);
        var fx = dispatcher.replaceOwner();
        vn.move(90, 99);
        vn.close();
        fx.move(2, -4);
        fx.wheel(0, 120);
        fx.unicode(0x3042);
        fx.key(91, true, true, 0);
        fx.close();
        var expected = List.of("k29:true:false", "k30:true:false", "k46:true:false",
            "k30:false:false", "b1:true", "k46:false:false", "k29:false:false", "b1:false",
            "m2:-4", "w0:120", "u12354", "k91:true:true", "k91:false:true");
        if (!expected.equals(sink.events)) throw new AssertionError(sink.events);
        System.out.println("ownership, modifier overlap, held releases, stale input and sink continuity verified");
    }
}
