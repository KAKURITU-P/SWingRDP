// SPDX-License-Identifier: Apache-2.0
package dev.swingrdp.integration;

import android.content.Context;
import android.net.ConnectivityManager;
import android.system.OsConstants;
import android.util.Log;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import org.json.JSONException;
import org.json.JSONObject;

/** Opt-in legacy transport. A peer has no authenticated identity. */
final class LoopbackInputServer implements AutoCloseable {
    private static final String TAG = "SWingRDP3-Input";
    private static final String CONFIG = "{\"t\":\"config\",\"uiLanguage\":\"\",\"keyboardLayout\":\"\","
        + "\"theme\":\"\",\"cursorSpeed\":1.0,\"scrollSpeed\":1.0,\"naturalScroll\":false,\"scrollInertia\":false}\n";
    private final InputDispatcher dispatcher;
    private final ConnectivityManager connectivity;
    private ServerSocket listener;
    private Socket client;
    private InputDispatcher.Source clientSource;

    LoopbackInputServer(Context context, InputDispatcher dispatcher) {
        this.dispatcher = dispatcher;
        connectivity = context.getSystemService(ConnectivityManager.class);
    }

    synchronized void start() throws IOException {
        if (listener != null) return;
        ServerSocket socket = new ServerSocket();
        try {
            socket.setReuseAddress(true);
            socket.bind(new InetSocketAddress("127.0.0.1", 3390));
        } catch (IOException error) {
            socket.close();
            throw error;
        }
        listener = socket;
        new Thread(() -> accept(socket), "wing-input-listener").start();
        Log.i(TAG, "legacy enabled on 127.0.0.1:3390");
    }

    private void accept(ServerSocket socket) {
        try {
            while (!socket.isClosed()) {
                Socket peer = socket.accept();
                synchronized (this) {
                    InputDispatcher.Source source = listener == socket && client == null ? dispatcher.tryAcquire() : null;
                    if (source == null) {
                        closeQuietly(peer);
                        continue;
                    }
                    client = peer;
                    clientSource = source;
                    new Thread(() -> receive(peer, source), "wing-input-peer").start();
                }
            }
        } catch (IOException error) {
            if (!socket.isClosed()) Log.e(TAG, "listener failed", error);
        }
    }

    private void receive(Socket peer, InputDispatcher.Source source) {
        try (peer; var reader = new BufferedReader(new InputStreamReader(peer.getInputStream(), StandardCharsets.UTF_8))) {
            observeTcpOwner(peer);
            peer.getOutputStream().write(CONFIG.getBytes(StandardCharsets.UTF_8));
            long windowStart = System.nanoTime();
            int count = 0;
            for (String line; (line = readLine(reader)) != null;) {
                long now = System.nanoTime();
                if (now - windowStart >= 1_000_000_000L) { windowStart = now; count = 0; }
                if (++count > 1024) throw new IOException("event rate exceeded");
                try { dispatch(source, new JSONObject(line)); }
                catch (JSONException malformed) { /* Skip a malformed frame. */ }
            }
        } catch (IOException error) {
            Log.i(TAG, "peer disconnected: " + error.getClass().getSimpleName());
        } finally {
            source.close();
            synchronized (this) {
                if (client == peer) { client = null; clientSource = null; }
            }
        }
    }

    /** Diagnostic only. An unavailable result never changes the authentication policy. */
    private void observeTcpOwner(Socket peer) {
        if (connectivity == null) return;
        try {
            int uid = connectivity.getConnectionOwnerUid(OsConstants.IPPROTO_TCP,
                (InetSocketAddress) peer.getRemoteSocketAddress(), (InetSocketAddress) peer.getLocalSocketAddress());
            Log.i(TAG, "TCP owner diagnostic uid=" + uid);
        } catch (SecurityException error) {
            Log.i(TAG, "TCP owner diagnostic refused for ordinary Host");
        } catch (RuntimeException error) {
            Log.i(TAG, "TCP owner diagnostic unavailable: " + error.getClass().getSimpleName());
        }
    }

    private static void dispatch(InputDispatcher.Source source, JSONObject message) throws JSONException {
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
            default -> { /* Session control and display-touch events require separate Host policy. */ }
        }
    }

    private static int flag(JSONObject message, String name) { return message.optInt(name) == 1 ? 1 : 0; }

    private static String readLine(Reader reader) throws IOException {
        var builder = new StringBuilder();
        for (int ch; (ch = reader.read()) != -1;) {
            if (ch == '\n') return builder.toString();
            if (builder.length() >= 4096) throw new IOException("input frame exceeds bound");
            builder.append((char) ch);
        }
        return null;
    }

    @Override public synchronized void close() {
        closeQuietly(listener);
        listener = null;
        closeQuietly(client);
        client = null;
        if (clientSource != null) clientSource.close();
        clientSource = null;
    }

    private static void closeQuietly(Closeable resource) {
        if (resource == null) return;
        try { resource.close(); } catch (IOException ignored) {}
    }
}
