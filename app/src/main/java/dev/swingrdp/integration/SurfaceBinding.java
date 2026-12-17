// SPDX-License-Identifier: Apache-2.0
package dev.swingrdp.integration;

import java.util.function.Consumer;

/** Main-thread state. The owner guards against callbacks from a replaced renderer. */
final class SurfaceBinding<T> {
    private Object owner;
    private T target;

    void attach(Object owner, T target, Consumer<T> render) {
        if (this.owner == owner && this.target == target) return;
        this.owner = owner;
        this.target = target;
        render.accept(target);
    }

    void detach(Object owner, Consumer<T> render) {
        if (this.owner != owner) return;
        this.owner = null;
        target = null;
        render.accept(null);
    }

    void bindCurrent(Consumer<T> render) { render.accept(target); }
}
