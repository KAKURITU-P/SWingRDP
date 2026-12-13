// SPDX-License-Identifier: Apache-2.0
package dev.swingrdp.isolationpayload;

/** Compiled into an APK asset, outside the application class path. */
public final class ProbePayload {
    private ProbePayload() {}

    public static String respond(String nonce) {
        return "isolated-dex:" + nonce;
    }
}
