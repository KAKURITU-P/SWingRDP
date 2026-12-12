// SPDX-License-Identifier: Apache-2.0
package dev.swingrdp.integration;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;

final class InputFrames {
    private static final int MAX_LENGTH = 4096;
    private static final long WINDOW_NANOS = 1_000_000_000L;
    private static final int MAX_FRAMES = 1024;

    static Reader strictReader(InputStream input) {
        var decoder = StandardCharsets.UTF_8.newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT);
        return new BufferedReader(new InputStreamReader(input, decoder));
    }

    static String readLine(Reader reader) throws IOException {
        var frame = new StringBuilder();
        for (int ch; (ch = reader.read()) != -1;) {
            if (ch == '\n') return frame.toString();
            if (frame.length() >= MAX_LENGTH) throw new IOException("input frame exceeds bound");
            frame.append((char) ch);
        }
        return null;
    }

    static final class RateLimit {
        private long windowStart;
        private int count;

        void accept(long now) throws IOException {
            if (count == 0 || now - windowStart >= WINDOW_NANOS) {
                windowStart = now;
                count = 0;
            }
            if (++count > MAX_FRAMES) throw new IOException("event rate exceeded");
        }
    }
}
