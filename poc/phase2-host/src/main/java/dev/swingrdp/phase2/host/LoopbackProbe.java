// SPDX-License-Identifier: Apache-2.0
package dev.swingrdp.phase2.host;

import android.util.Log;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashSet;
import org.json.JSONException;
import org.json.JSONObject;

/** Diagnostic sink for the external-input contract. It never invokes an RDP or Android input API. */
final class LoopbackProbe {
    private static final String TAG = "SWingRdpExternal";
    private static final String CONFIG = "{\"t\":\"config\",\"uiLanguage\":\"\",\"keyboardLayout\":\"us\","
        + "\"theme\":\"\",\"cursorSpeed\":1.0,\"scrollSpeed\":1.0,\"naturalScroll\":false,\"scrollInertia\":false}";
    private static ServerSocket listener;
    private static Socket owner;

    private LoopbackProbe() {}

    static synchronized void setEnabled(boolean enabled) throws IOException {
        if (enabled == (listener != null)) return;
        if (!enabled) {
            ServerSocket previous = listener;
            listener = null;
            previous.close();
            if (owner != null) owner.close();
            Log.i(TAG, "external disabled");
            return;
        }
        var socket = new ServerSocket();
        try {
            socket.setReuseAddress(true);
            socket.bind(new InetSocketAddress("127.0.0.1", 3390));
        } catch (IOException error) {
            socket.close();
            throw error;
        }
        listener = socket;
        new Thread(() -> accept(socket), "phase2-listener").start();
        Log.i(TAG, "external enabled on 127.0.0.1:3390");
    }

    private static void accept(ServerSocket socket) {
        try {
            while (!socket.isClosed()) {
                var peer = socket.accept();
                synchronized (LoopbackProbe.class) {
                    if (listener != socket || owner != null) {
                        peer.close();
                        Log.i(TAG, "rejected additional client");
                    } else {
                        owner = peer;
                        new Thread(() -> receive(peer), "phase2-client").start();
                    }
                }
            }
        } catch (IOException error) {
            if (!socket.isClosed()) Log.w(TAG, "listener failed", error);
        }
    }

    private static void receive(Socket peer) {
        var held = new LinkedHashSet<String>();
        try (peer;
             var input = new BufferedReader(new InputStreamReader(peer.getInputStream(), StandardCharsets.UTF_8));
             var output = new BufferedWriter(new OutputStreamWriter(peer.getOutputStream(), StandardCharsets.UTF_8))) {
            output.write(CONFIG);
            output.write('\n');
            output.flush();
            Log.i(TAG, "config sent");
            String line;
            while ((line = readBoundedLine(input)) != null) {
                try {
                    JSONObject event = new JSONObject(line);
                    switch (event.optString("t")) {
                        case "hello" -> Log.i(TAG, "hello app=" + clientName(event));
                        case "key" -> {
                            int code = event.getInt("sc");
                            if (code < 1 || code > 255) break;
                            boolean down = event.getBoolean("down");
                            int extended = event.optInt("e") == 1 ? 1 : 0;
                            int mods = (event.optInt("c") == 1 ? 1 : 0) | (event.optInt("s") == 1 ? 2 : 0)
                                | (event.optInt("a") == 1 ? 4 : 0) | (event.optInt("w") == 1 ? 8 : 0);
                            track(held, "key:" + code + ":" + extended, down);
                            Log.i(TAG, "key sc=" + code + " down=" + down + " e=" + extended + " mods=" + mods);
                        }
                        case "btn" -> {
                            String button = event.optString("btn").equals("right") ? "right" : "left";
                            boolean down = event.getBoolean("down");
                            track(held, "btn:" + button, down);
                            Log.i(TAG, "btn=" + button + " down=" + down);
                        }
                        case "tap", "tapmod", "mouse", "scroll", "unicode", "display_touch", "disconnect" ->
                            Log.i(TAG, "event=" + event.optString("t"));
                        default -> { }
                    }
                } catch (JSONException malformed) {
                    Log.i(TAG, "ignored malformed frame");
                }
            }
        } catch (IOException error) {
            Log.i(TAG, "client socket ended");
        } finally {
            for (String token : held) Log.i(TAG, "release " + token);
            synchronized (LoopbackProbe.class) { if (owner == peer) owner = null; }
            Log.i(TAG, "input disconnected; display retained");
        }
    }

    private static String clientName(JSONObject event) {
        String name = event.optString("app");
        return name.substring(0, Math.min(name.length(), 48)).replaceAll("[^a-zA-Z0-9_.-]", "_");
    }

    private static void track(LinkedHashSet<String> held, String key, boolean down) {
        if (down) held.add(key);
        else held.remove(key);
    }

    private static String readBoundedLine(Reader input) throws IOException {
        var line = new StringBuilder();
        for (int value; (value = input.read()) != -1;) {
            if (value == '\n') return line.toString();
            if (line.length() >= 4096) throw new IOException("input frame too large");
            line.append((char)value);
        }
        return null;
    }
}
