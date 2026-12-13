// SPDX-License-Identifier: Apache-2.0
package dev.swingrdp.integration;

import android.app.Service;
import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.Message;
import android.os.Messenger;
import android.os.Process;
import android.os.RemoteException;
import java.nio.charset.StandardCharsets;

/** Drives a fixed test sequence from the isolated side of a one-use Binder session. */
public final class BrokerProbeService extends Service {
    static final int BEGIN = 1, HELLO = 2, STORE = 3, STORED = 4, OBSERVED = 5, INPUT = 6, FINISH = 7;
    static final int FRAME_COUNT = 7;
    static final String OWNER = "owner";
    private Messenger host;
    private String nonce;
    private int sequence;

    @Override public IBinder onBind(Intent intent) {
        int owner = intent.getIntExtra(OWNER, -1);
        if (owner <= 0 || owner == Process.myUid()) return null;
        return new Messenger(new Handler(Looper.getMainLooper(), msg -> {
            if (msg.sendingUid != owner) return true;
            try {
                if (msg.what == BEGIN && host == null && msg.replyTo != null) begin(msg);
                else if (msg.what == STORED && host != null && msg.arg1 == 2 && sequence == 2 &&
                         nonce.equals(msg.getData().getString("nonce"))) finishSequence(msg.getData());
            } catch (RemoteException disconnected) { stopSelf(); }
            return true;
        })).getBinder();
    }

    private void begin(Message msg) throws RemoteException {
        Bundle data = msg.getData();
        nonce = data.getString("nonce");
        if (nonce == null || nonce.length() != 36) return;
        host = msg.replyTo;
        send(HELLO, new Bundle());
        var store = new Bundle();
        store.putString("key", "fixture.marker");
        if (data.getBoolean("write")) store.putString("value", "isolated-fixture-record");
        send(STORE, store);
    }

    private void finishSequence(Bundle result) throws RemoteException {
        var observed = new Bundle();
        observed.putString("status", result.getString("status"));
        observed.putString("value", result.getString("value"));
        send(OBSERVED, observed);
        var forged = new Bundle();
        forged.putString("key", "fixture.marker");
        forged.putString("scope", "alpha");
        send(STORE, forged);
        sendFrame(bytes("{\"t\":\"mouse\",\"dx\":12,\"dy\":6}\n"));
        sendFrame(bytes("{\"t\":\"key\",\"sc\":30,\"down\":true}\n"));
        sendFrame(bytes("{\"t\":\"mouse\",\"dx\":513,\"dy\":0}\n"));
        sendFrame(bytes("{\"t\":\"connect\",\"port\":3390,\"host\":\"127.0.0.1\"}\n"));
        sendFrame(new byte[193]);
        sendFrame(new byte[]{(byte) 0xc3, 0x28, 0x0a});
        sendFrame(bytes("{\"t\":\"mouse\",\"dx\":1,\"dy\":0}\n{\"t\":\"mouse\",\"dx\":1,\"dy\":0}\n"));
        send(FINISH, new Bundle());
    }

    private static byte[] bytes(String line) { return line.getBytes(StandardCharsets.UTF_8); }

    private void sendFrame(byte[] frame) throws RemoteException {
        var data = new Bundle();
        data.putByteArray("frame", frame);
        send(INPUT, data);
    }

    private void send(int what, Bundle data) throws RemoteException {
        data.putString("nonce", nonce);
        Message msg = Message.obtain(null, what, ++sequence, 0);
        msg.setData(data);
        host.send(msg);
    }
}
