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
        return readLine(reader, reader.read(), 0L);
    }

    static String readLine(Reader reader, int first, long deadline) throws IOException {
        var frame = new StringBuilder();
        for (int ch = first; ch != -1; ch = reader.read()) {
            if (deadline != 0L && System.nanoTime() - deadline >= 0)
                throw new IOException("input frame timed out");
            if (ch == '\n') return frame.toString();
            if (frame.length() >= MAX_LENGTH) throw new IOException("input frame exceeds bound");
            frame.append((char) ch);
        }
        return null;
    }

    /** Legacy message fields are scalars. Limit JSON depth before invoking the platform parser. */
    static boolean isFlatObject(String frame) {
        boolean inString = false;
        boolean escaped = false;
        int depth = 0;
        boolean hasObject = false;
        for (int i = 0; i < frame.length(); i++) {
            char ch = frame.charAt(i);
            if (inString) {
                if (escaped) escaped = false;
                else if (ch == '\\') escaped = true;
                else if (ch == '"') inString = false;
            } else if (ch == '"') {
                inString = true;
            } else if (ch == '[' || ch == ']') {
                return false;
            } else if (ch == '{') {
                if (hasObject) return false;
                hasObject = true;
                depth++;
            } else if (ch == '}') {
                if (--depth < 0) return false;
            }
        }
        return hasObject && depth == 0 && !inString;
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
