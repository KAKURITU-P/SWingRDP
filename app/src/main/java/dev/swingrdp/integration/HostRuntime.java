// SPDX-License-Identifier: Apache-2.0
package dev.swingrdp.integration;

import dev.swingrdp.w2in.InternalInputTransport;

/** Process-owned state. Activity recreation does not close the transport or listener. */
final class HostRuntime {
    private static final InputDispatcher dispatcher = new InputDispatcher();
    static final RdpController rdp = new RdpController(dispatcher);
    static final LoopbackInputServer legacy = new LoopbackInputServer(dispatcher);
    private static Object interactiveOwner;
    private static InternalInputTransport w2in;

    static { dispatcher.setInteractive(false); }

    private HostRuntime() {}

    static void replaceInput() { legacy.disconnectPeer(); }
    static InputDispatcher.Source acquirePanel() { return dispatcher.tryAcquire(); }

    /**
     * Creates the W2IN transport for the current session. Only one is kept:
     * starting a new one stops the previous owner and releases its held input.
     */
    static synchronized InternalInputTransport openW2inInput(InternalInputTransport.Ownership ownership) {
        return openW2inInput(ownership, null);
    }

    static synchronized InternalInputTransport openW2inInput(
        InternalInputTransport.Ownership ownership,
        java.util.function.Function<Boolean, Boolean> displayTouch
    ) {
        closeW2inInput();
        w2in = new InternalInputTransport(
            dispatcher,
            ownership,
            displayTouch == null ? null : enabled -> displayTouch.apply(enabled)
        );
        return w2in;
    }

    /** Stops W2IN input ownership without touching the RDP session. */
    static synchronized void closeW2inInput() {
        InternalInputTransport previous = w2in;
        w2in = null;
        if (previous != null) previous.stop();
    }

    static void resumeInput(Object owner) {
        interactiveOwner = owner;
        dispatcher.setInteractive(true);
    }

    static void pauseInput(Object owner) {
        if (interactiveOwner != owner) return;
        interactiveOwner = null;
        dispatcher.setInteractive(false);
    }
}
