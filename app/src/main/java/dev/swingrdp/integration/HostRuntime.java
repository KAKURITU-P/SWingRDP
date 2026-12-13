// SPDX-License-Identifier: Apache-2.0
package dev.swingrdp.integration;

/** Process-owned state. Activity recreation does not close the transport or listener. */
final class HostRuntime {
    private static final InputDispatcher dispatcher = new InputDispatcher();
    static final RdpController rdp = new RdpController(dispatcher);
    static final LoopbackInputServer legacy = new LoopbackInputServer(dispatcher);
    private static Object interactiveOwner;

    static { dispatcher.setInteractive(false); }

    private HostRuntime() {}

    static void replaceInput() { legacy.disconnectPeer(); }
    static InputDispatcher.Source acquirePanel() { return dispatcher.tryAcquire(); }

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
