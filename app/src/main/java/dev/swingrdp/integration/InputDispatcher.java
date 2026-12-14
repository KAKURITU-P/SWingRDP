// SPDX-License-Identifier: Apache-2.0
package dev.swingrdp.integration;

import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;

/** Serializes input ownership independently of the RDP transport. */
public final class InputDispatcher {
    public interface Sink {
        default boolean resetQueuedInput() { return false; }
        void key(int scanCode, boolean down, boolean extended);
        void button(int button, boolean down);
        void move(int dx, int dy);
        default void position(int x, int y) {}
        void wheel(int dx, int dy);
        void unicode(int codePoint);
    }
    private record Key(int scanCode, boolean extended) {}
    private static final Key[] MODIFIERS = {
        new Key(29, false), new Key(42, false), new Key(56, false), new Key(91, true)
    };
    private final Map<Key, Integer> heldKeys = new LinkedHashMap<>();
    private final Map<Key, Integer> implied = new LinkedHashMap<>();
    private final LinkedHashSet<Integer> buttons = new LinkedHashSet<>();
    private Sink sink;
    private Source owner;
    private boolean interactive = true;

    public synchronized void setInteractive(boolean interactive) {
        if (this.interactive == interactive) return;
        if (!interactive) releaseHeld();
        this.interactive = interactive;
    }

    public synchronized void setSink(Sink next) {
        releaseHeld();
        sink = next;
    }

    public synchronized Source tryAcquire() {
        if (owner != null) return null;
        owner = new Source();
        return owner;
    }

    public synchronized Source replaceOwner() {
        releaseHeld();
        owner = new Source();
        return owner;
    }

    private void releaseHeld() {
        if (sink != null && !sink.resetQueuedInput()) {
            var keys = new LinkedHashSet<>(heldKeys.keySet());
            keys.addAll(implied.keySet());
            for (Key key : keys) if (!implied.containsKey(key)) emit(key, false);
            for (Key key : implied.keySet()) emit(key, false);
            for (int button : buttons) sink.button(button, false);
        }
        heldKeys.clear();
        implied.clear();
        buttons.clear();
    }

    private void emit(Key key, boolean down) {
        sink.key(key.scanCode(), down, key.extended());
    }

    private boolean held(Key key) {
        return heldKeys.containsKey(key) || implied.containsKey(key);
    }

    public final class Source implements AutoCloseable {
        private Source() {}

        /** Whether this source is still the dispatcher's owner, even if temporarily inactive. */
        public boolean ownsInput() {
            synchronized (InputDispatcher.this) { return this == owner; }
        }

        /** Whether this source currently owns input and can reach RDP. */
        public boolean isActive() {
            synchronized (InputDispatcher.this) { return active(); }
        }

        private boolean active() { return this == owner && sink != null && interactive; }

        /** Returns false when the event was not delivered to the RDP sink. */
        public boolean key(int scanCode, boolean down, boolean extended, int mask) {
            if (scanCode < 1 || scanCode > 255) return false;
            synchronized (InputDispatcher.this) {
                if (!active()) return false;
                Key key = new Key(scanCode, extended);
                if (down) {
                    if (heldKeys.containsKey(key)) { emit(key, true); return true; }
                    for (int i = 0; i < MODIFIERS.length; i++) {
                        Key modifier = MODIFIERS[i];
                        if (modifier.equals(key)) mask &= ~(1 << i);
                        if ((mask & (1 << i)) == 0) continue;
                        if (!held(modifier)) emit(modifier, true);
                        implied.merge(modifier, 1, Integer::sum);
                    }
                    if (!held(key)) emit(key, true);
                    heldKeys.put(key, mask);
                    return true;
                }
                Integer heldMask = heldKeys.remove(key);
                if (heldMask == null) return false;
                if (!held(key)) emit(key, false);
                for (int i = MODIFIERS.length - 1; i >= 0; i--) {
                    if ((heldMask & (1 << i)) == 0) continue;
                    Key modifier = MODIFIERS[i];
                    implied.computeIfPresent(modifier, (ignored, count) -> count > 1 ? count - 1 : null);
                    if (!held(modifier)) emit(modifier, false);
                }
                return true;
            }
        }

        public boolean tapKey(int scanCode, boolean extended) {
            synchronized (InputDispatcher.this) {
                if (!active() || scanCode < 1 || scanCode > 255) return false;
                Key key = new Key(scanCode, extended);
                if (held(key)) return false;
                emit(key, true);
                emit(key, false);
                return true;
            }
        }

        public boolean button(int button, boolean down) {
            synchronized (InputDispatcher.this) {
                if (!active()) return false;
                if (!(down ? buttons.add(button) : buttons.remove(button))) return false;
                sink.button(button, down);
                return true;
            }
        }

        public boolean tap(int button) {
            synchronized (InputDispatcher.this) {
                if (!active() || buttons.contains(button)) return false;
                sink.button(button, true);
                sink.button(button, false);
                return true;
            }
        }

        public boolean move(int dx, int dy) {
            synchronized (InputDispatcher.this) {
                if (!active()) return false;
                sink.move(dx, dy);
                return true;
            }
        }

        public boolean position(int x, int y) {
            synchronized (InputDispatcher.this) {
                if (!active()) return false;
                sink.position(x, y);
                return true;
            }
        }

        public boolean wheel(int dx, int dy) {
            synchronized (InputDispatcher.this) {
                if (!active()) return false;
                sink.wheel(dx, dy);
                return true;
            }
        }

        public boolean unicode(int codePoint) {
            synchronized (InputDispatcher.this) {
                if (!active() || codePoint <= 0 || codePoint > 0xffff ||
                    (codePoint >= 0xd800 && codePoint <= 0xdfff)) return false;
                sink.unicode(codePoint);
                return true;
            }
        }

        @Override public void close() {
            synchronized (InputDispatcher.this) {
                if (this == owner) {
                    releaseHeld();
                    owner = null;
                }
            }
        }
    }
}
