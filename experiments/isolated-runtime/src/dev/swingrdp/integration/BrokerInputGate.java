// SPDX-License-Identifier: Apache-2.0
package dev.swingrdp.integration;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import org.json.JSONException;
import org.json.JSONObject;

/** A deliberately small legacy JSON subset feeding a non-RDP test sink. */
final class BrokerInputGate implements AutoCloseable {
    private final InputFrames.RateLimit rate = new InputFrames.RateLimit();
    private final InputDispatcher.Source source;

    BrokerInputGate(InputDispatcher dispatcher) { source = dispatcher.tryAcquire(); }

    boolean accept(byte[] encoded) {
        if (source == null || encoded == null || encoded.length == 0 || encoded.length > 192) return false;
        try (var reader = InputFrames.strictReader(new ByteArrayInputStream(encoded))) {
            rate.accept(System.nanoTime());
            var line = InputFrames.readLine(reader);
            if (line == null || reader.read() != -1 || !InputFrames.isFlatObject(line)) return false;
            var event = new JSONObject(line);
            if (event.length() != 3) return false;
            switch (event.optString("t")) {
                case "mouse" -> {
                    if (!(event.opt("dx") instanceof Integer dx) || !(event.opt("dy") instanceof Integer dy) ||
                        dx < -512 || dx > 512 || dy < -512 || dy > 512) return false;
                    source.move(dx, dy);
                }
                case "key" -> {
                    if (!(event.opt("sc") instanceof Integer code) || code < 1 || code > 255 ||
                        !(event.opt("down") instanceof Boolean down)) return false;
                    source.key(code, down, false, 0);
                }
                default -> { return false; }
            }
            return true;
        } catch (IOException | JSONException rejected) { return false; }
    }

    @Override public void close() { if (source != null) source.close(); }
}
