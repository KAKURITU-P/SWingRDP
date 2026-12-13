// SPDX-License-Identifier: Apache-2.0
package dev.swingrdp.isolationprobe;

import android.Manifest;
import android.app.Service;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Bundle;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.IBinder;
import android.os.Looper;
import android.os.Message;
import android.os.Messenger;
import android.os.ParcelFileDescriptor;
import android.os.Process;
import android.os.RemoteException;
import android.system.ErrnoException;
import android.system.Os;
import android.system.OsConstants;
import dalvik.system.InMemoryDexClassLoader;
import java.io.IOException;
import java.nio.ByteBuffer;

/** One diagnostic call per isolated instance. No trusted storage or network broker. */
public final class ProbeService extends Service {
    static final int RUN = 1;
    static final int RESULT = 2;
    static final String OWNER = "probe.owner";
    static final String PAYLOAD_CLASS = "dev.swingrdp.isolationpayload.ProbePayload";
    static final int MAX_DEX_BYTES = 1024 * 1024;

    private HandlerThread worker;
    private boolean used;

    @Override public IBinder onBind(Intent intent) {
        int expectedOwner = intent.getIntExtra(OWNER, -1);
        if (expectedOwner <= 0 || expectedOwner == Process.myUid()) return null;
        worker = new HandlerThread("isolation-probe");
        worker.start();
        return new Messenger(new Handler(worker.getLooper(), msg -> handle(msg, expectedOwner))).getBinder();
    }

    private boolean handle(Message request, int expectedOwner) {
        if (request.sendingUid != expectedOwner || request.what != RUN || request.replyTo == null || used) return true;
        used = true;
        Bundle response = new Bundle();
        Bundle data = request.getData();
        response.putString("nonce", data.getString("nonce"));
        response.putInt("uid", Process.myUid());
        response.putInt("pid", Process.myPid());
        Class<?> fixtureClass = null;
        try (ParcelFileDescriptor payload = data.getParcelable("payload", ParcelFileDescriptor.class);
             ParcelFileDescriptor fixture = data.getParcelable("fixture", ParcelFileDescriptor.class)) {
            response.putString("read", openCanary(data.getString("canary"), OsConstants.O_RDONLY));
            response.putString("write", openCanary(data.getString("canary"), OsConstants.O_WRONLY));
            response.putBoolean("internet", checkSelfPermission(Manifest.permission.INTERNET) == PackageManager.PERMISSION_GRANTED);
            response.putString("socket", tryNetworkSocket());
            Class<?> code = load(payload, PAYLOAD_CLASS);
            response.putString("payload", (String) code.getMethod("respond", String.class).invoke(null, data.getString("nonce")));
            if (fixture != null) {
                try {
                    fixtureClass = load(fixture, data.getString("fixture-entry"));
                    response.putString("fixture", fixtureClass.getName());
                } catch (ReflectiveOperationException | IOException | LinkageError | RuntimeException error) {
                    response.putString("fixture", error.getClass().getSimpleName());
                }
            }
        } catch (ReflectiveOperationException | IOException | LinkageError | RuntimeException error) {
            response.putString("failure", error.getClass().getSimpleName());
        }
        Class<?> loaded = fixtureClass;
        Messenger receiver = request.replyTo;
        new Handler(Looper.getMainLooper()).post(() -> {
            if (loaded != null) GuestActivityProbe.run(this, loaded, response);
            Message reply = Message.obtain(null, RESULT);
            reply.setData(response);
            try { receiver.send(reply); }
            catch (RemoteException ignored) { /* The Host stopped waiting. */ }
        });
        return true;
    }

    private Class<?> load(ParcelFileDescriptor descriptor, String name) throws IOException, ClassNotFoundException {
        if (descriptor == null) throw new IOException("Missing payload");
        // The caller owns the received descriptors. The input stream takes ownership of a duplicate.
        try (var input = new ParcelFileDescriptor.AutoCloseInputStream(ParcelFileDescriptor.dup(descriptor.getFileDescriptor()))) {
            byte[] dex = input.readNBytes(MAX_DEX_BYTES + 1);
            if (dex.length == 0 || dex.length > MAX_DEX_BYTES) throw new IOException("Unsupported DEX size");
            var loader = new InMemoryDexClassLoader(ByteBuffer.wrap(dex), getClassLoader());
            Class<?> loaded = Class.forName(name, false, loader);
            if (loaded.getClassLoader() != loader) throw new ClassNotFoundException("Fixture present in parent class path");
            return loaded;
        }
    }

    static String openCanary(String path, int flags) {
        if (path == null) return "invalid path";
        try {
            var fd = Os.open(path, flags | OsConstants.O_CLOEXEC | OsConstants.O_NOFOLLOW, 0);
            Os.close(fd);
            return "opened";
        } catch (ErrnoException error) {
            return OsConstants.errnoName(error.errno);
        }
    }

    static String tryNetworkSocket() {
        try {
            var fd = Os.socket(OsConstants.AF_INET, OsConstants.SOCK_STREAM, 0);
            Os.close(fd);
            return "created";
        } catch (ErrnoException error) {
            return OsConstants.errnoName(error.errno);
        }
    }

    @Override public void onDestroy() {
        if (worker != null) worker.quitSafely();
        super.onDestroy();
    }
}
