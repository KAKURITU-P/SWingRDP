// SPDX-License-Identifier: Apache-2.0
package dev.swingrdp.integration;

import android.util.Log;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import org.json.JSONException;
import org.json.JSONObject;

/** Opt-in legacy transport. A peer has no authenticated identity. */
final class LoopbackInputServer implements AutoCloseable {
    private static final String TAG = "SWingRDP-Input";
    private static final String CONFIG = "{\"t\":\"config\",\"uiLanguage\":\"\",\"keyboardLayout\":\"\","
        + "\"theme\":\"\",\"cursorSpeed\":1.0,\"scrollSpeed\":1.0,\"naturalScroll\":false,\"scrollInertia\":false}\n";
    private final InputDispatcher dispatcher;
    private ServerSocket listener;
    private Socket client;
    private InputDispatcher.Source clientSource;
    private boolean clientSentInput;
    private boolean trialPaused;
    enum Connection { OFF, LISTENING, CONNECTED, ACTIVE, PAUSED }

    synchronized void setTrialPaused(boolean paused) {
        trialPaused = paused;
        if (paused) disconnectPeer();
        else connectionChanged();
    }
    private volatile Runnable connectionObserver;

    synchronized Connection connection() {
        if (listener == null) return Connection.OFF;
        if (trialPaused) return Connection.PAUSED;
        if (client == null) return Connection.LISTENING;
        return clientSentInput ? Connection.ACTIVE : Connection.CONNECTED;
    }

    void setConnectionObserver(Runnable observer) { connectionObserver = observer; }

    private void connectionChanged() {
        var observer = connectionObserver;
        if (observer != null) observer.run();
    }

    LoopbackInputServer(InputDispatcher dispatcher) { this.dispatcher = dispatcher; }

    synchronized boolean isEnabled() { return listener != null; }

    synchronized void disconnectPeer() {
        if (clientSource != null) clientSource.close();
        closeQuietly(client);
        client = null;
        clientSource = null;
        connectionChanged();
    }

    synchronized void start() throws IOException {
        if (listener != null) return;
        ServerSocket socket = new ServerSocket();
        try {
            socket.setReuseAddress(true);
            socket.bind(new InetSocketAddress("127.0.0.1", 3390), 4);
        } catch (IOException error) {
            socket.close();
            throw error;
        }
        listener = socket;
        new Thread(() -> accept(socket), "wing-input-listener").start();
        Log.i(TAG, "legacy enabled on 127.0.0.1:3390");
        connectionChanged();
    }

    private void accept(ServerSocket socket) {
        try {
            while (!socket.isClosed()) {
                Socket peer = socket.accept();
                synchronized (this) {
                    InputDispatcher.Source source = listener == socket && client == null && !trialPaused ? dispatcher.tryAcquire() : null;
                    if (source == null) {
                        closeQuietly(peer);
                        continue;
                    }
                    client = peer;
                    clientSource = source;
                    clientSentInput = false;
                    connectionChanged();
                    new Thread(() -> receive(peer, source), "wing-input-peer").start();
                }
            }
        } catch (IOException error) {
            synchronized (this) {
                if (listener == socket) {
                    Log.e(TAG, "listener failed", error);
                    close();
                }
            }
        }
    }

    private void receive(Socket peer, InputDispatcher.Source source) {
        try (peer; var reader = InputFrames.strictReader(peer.getInputStream())) {
            peer.getOutputStream().write(CONFIG.getBytes(StandardCharsets.UTF_8));
            var rate = new InputFrames.RateLimit();
            final long firstMessageDeadline = System.nanoTime() + 8_000_000_000L;
            boolean established = false;
            for (;;) {
                long now = System.nanoTime();
                long remaining = firstMessageDeadline - now;
                if (!established && remaining <= 0)
                    throw new IOException("initial Input message timed out");
                peer.setSoTimeout(established ? 180_000 : Math.max(1, (int)(remaining / 1_000_000)));
                int first = reader.read();
                if (first < 0) break;
                peer.setSoTimeout(8000);
                long deadline = established ? System.nanoTime() + 8_000_000_000L : firstMessageDeadline;
                String line = InputFrames.readLine(reader, first, deadline);
                if (line == null) break;
                rate.accept(System.nanoTime());
                if (!InputFrames.isFlatObject(line)) continue;
                try {
                    var message = new JSONObject(line);
                    if (dispatch(source, message)) {
                        established = true;
                        if (!"hello".equals(message.optString("t"))) {
                            synchronized (this) {
                                if (client == peer && !clientSentInput) {
                                    clientSentInput = true;
                                    connectionChanged();
                                }
                            }
                        }
                    }
                } catch (JSONException malformed) { /* Skip a malformed frame. */ }
            }
        } catch (IOException error) {
            Log.i(TAG, "peer disconnected: " + error.getClass().getSimpleName());
        } finally {
            source.close();
            synchronized (this) {
                if (client == peer) {
                    client = null;
                    clientSource = null;
                    connectionChanged();
                }
            }
        }
    }

    private static boolean dispatch(InputDispatcher.Source source, JSONObject message) throws JSONException {
        int button = "right".equals(message.optString("btn")) ? 2 : 1;
        boolean extended = message.optInt("e") == 1;
        switch (message.optString("t")) {
            case "key" -> source.key(message.getInt("sc"), message.getBoolean("down"), extended,
                flag(message, "c") | flag(message, "s") << 1 | flag(message, "a") << 2 | flag(message, "w") << 3);
            case "tapmod" -> source.tapKey(message.getInt("sc"), extended);
            case "btn" -> source.button(button, message.getBoolean("down"));
            case "tap" -> source.tap(button);
            case "mouse" -> source.move(message.optInt("dx"), message.optInt("dy"));
            case "scroll" -> source.wheel(message.optInt("dx"), message.optInt("dy"));
            case "unicode" -> source.unicode(message.getInt("cp"));
            case "hello" -> { return true; }
            default -> { return false; }
        }
        return true;
    }

    private static int flag(JSONObject message, String name) { return message.optInt(name) == 1 ? 1 : 0; }

    @Override public synchronized void close() {
        closeQuietly(listener);
        listener = null;
        disconnectPeer();
    }

    private static void closeQuietly(Closeable resource) {
        if (resource == null) return;
        try { resource.close(); } catch (IOException ignored) {}
    }
}
