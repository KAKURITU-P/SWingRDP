// SPDX-License-Identifier: Apache-2.0
package dev.swingrdp.integration;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.StringReader;

public final class InputFramesTest {
    @FunctionalInterface interface Read { void run() throws IOException; }

    static void rejects(Read read) throws IOException {
        try { read.run(); }
        catch (IOException expected) { return; }
        throw new AssertionError("Expected IOException");
    }

    public static void main(String[] args) throws IOException {
        String exact = "x".repeat(4096);
        try (var reader = new StringReader(exact + "\nsecond\ntruncated")) {
            if (!exact.equals(InputFrames.readLine(reader))) throw new AssertionError("limit");
            if (!"second".equals(InputFrames.readLine(reader))) throw new AssertionError("second line");
            if (InputFrames.readLine(reader) != null) throw new AssertionError("partial at EOF");
        }
        rejects(() -> InputFrames.readLine(new StringReader(exact + "x\n")));
        rejects(() -> InputFrames.readLine(InputFrames.strictReader(
            new ByteArrayInputStream(new byte[] { (byte) 0xc3, 0x28, '\n' }))));
        var budget = new InputFrames.RateLimit();
        for (int frame = 0; frame < 1024; ++frame) budget.accept(50);
        rejects(() -> budget.accept(50));
        budget.accept(1_000_000_050L);
        System.out.println("frame limit, truncated EOF, strict UTF-8 and frame rate verified");
    }
}
