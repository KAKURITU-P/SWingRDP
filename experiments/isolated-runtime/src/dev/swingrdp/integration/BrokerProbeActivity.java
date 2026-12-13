// SPDX-License-Identifier: Apache-2.0
package dev.swingrdp.integration;

import android.app.Activity;
import android.content.ComponentName;
import android.content.Intent;
import android.content.ServiceConnection;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.Message;
import android.os.Messenger;
import android.os.Process;
import android.os.RemoteException;
import android.util.Log;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import static dev.swingrdp.integration.BrokerProbeService.*;

/** A fixture broker. Its approved storage scope comes from Host state, never from IPC. */
public final class BrokerProbeActivity extends Activity {
    private static final String TAG = "SwingIsolationProbe";
    private static final String MARKER = "isolated-fixture-record";
    private static final String KEY = "fixture.marker";
    private enum Phase {
        ALPHA_WRITE("probe_guest_alpha", true, "stored"),
        BETA_READ("probe_guest_beta", false, "absent"),
        ALPHA_READ("probe_guest_alpha", false, "present");

        final String scope;
        final boolean write;
        final String expected;
        Phase(String scope, boolean write, String expected) {
            this.scope = scope;
            this.write = write;
            this.expected = expected;
        }
    }

    private final Handler handler = new Handler(Looper.getMainLooper());
    private List<Phase> plan = List.of();
    private int step;
    private Session current;
    private TextView output;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        var panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        addButton(panel, "Run scoped broker", List.of(Phase.ALPHA_WRITE, Phase.BETA_READ, Phase.ALPHA_READ));
        addButton(panel, "Read persisted marker", List.of(Phase.ALPHA_READ));
        output = new TextView(this);
        panel.addView(output);
        setContentView(panel);
    }

    private void addButton(LinearLayout panel, String label, List<Phase> phases) {
        var button = new Button(this);
        button.setText(label);
        button.setOnClickListener(view -> {
            if (current != null) return;
            plan = phases;
            step = 0;
            output.setText("");
            advance();
        });
        panel.addView(button);
    }

    private void advance() {
        if (step == plan.size()) {
            report("PASS: scoped broker sequence complete");
            return;
        }
        current = new Session(plan.get(step++));
        current.bind();
    }

    private void report(String line) {
        Log.i(TAG, line);
        output.append(line + "\n");
    }

    @Override protected void onDestroy() {
        if (current != null) current.close();
        super.onDestroy();
    }

    private final class Session implements ServiceConnection {
        private final Phase phase;
        private final String nonce = UUID.randomUUID().toString();
        private final Messenger endpoint = new Messenger(new Handler(Looper.getMainLooper(), this::receive));
        private final Runnable timeout = () -> fail("timed out");
        private final RecordingSink sink = new RecordingSink();
        private final BrokerInputGate input;
        private Messenger worker;
        private boolean bound;
        private int uid = -1;
        private int sequence;
        private int accepted;
        private int rejected;
        private boolean deniedScope;
        private boolean observed;
        private String status;
        private String value;

        Session(Phase phase) {
            this.phase = phase;
            var dispatcher = new InputDispatcher();
            dispatcher.setSink(sink);
            input = new BrokerInputGate(dispatcher);
        }

        void bind() {
            var intent = new Intent(BrokerProbeActivity.this, BrokerProbeService.class).putExtra(OWNER, Process.myUid());
            bound = bindIsolatedService(intent, BIND_AUTO_CREATE, "broker_" + nonce.replace("-", ""), getMainExecutor(), this);
            if (bound) handler.postDelayed(timeout, 8_000);
            else fail("bind failed");
        }

        @Override public void onServiceConnected(ComponentName name, IBinder binder) {
            if (current != this) return;
            worker = new Messenger(binder);
            var request = Message.obtain(null, BEGIN);
            request.replyTo = endpoint;
            request.getData().putString("nonce", nonce);
            request.getData().putBoolean("write", phase.write);
            try { worker.send(request); }
            catch (RemoteException error) { fail("initial delivery failed"); }
        }

        @Override public void onServiceDisconnected(ComponentName name) { fail("worker disconnected"); }
        @Override public void onBindingDied(ComponentName name) { fail("binding died"); }
        @Override public void onNullBinding(ComponentName name) { fail("binding rejected"); }

        private boolean receive(Message request) {
            if (current != this || worker == null) return true;
            try {
                Bundle data = request.getData();
                if (request.sendingUid <= 0 || request.sendingUid == Process.myUid() ||
                    !nonce.equals(data.getString("nonce")) || request.arg1 != sequence + 1) {
                    fail("invalid sender or sequence");
                    return true;
                }
                if (sequence == 0 && request.what == HELLO) uid = request.sendingUid;
                if (uid != request.sendingUid) {
                    fail("unexpected worker UID");
                    return true;
                }
                sequence++;
                if (sequence == 1 && request.what == HELLO) return true;
                if (sequence == 2 && request.what == STORE) store(data);
                else if (sequence == 3 && request.what == OBSERVED) {
                    observed = Objects.equals(status, data.getString("status")) && Objects.equals(value, data.getString("value"));
                } else if (sequence == 4 && request.what == STORE) {
                    deniedScope = data.containsKey("scope");
                } else if (sequence >= 5 && sequence < 5 + FRAME_COUNT && request.what == INPUT && data.size() == 2) {
                    if (input.accept(data.getByteArray("frame"))) accepted++;
                    else rejected++;
                } else if (sequence == 5 + FRAME_COUNT && request.what == FINISH) complete();
                else fail("unexpected operation");
            } catch (RemoteException | RuntimeException rejectedRequest) { fail("rejected IPC"); }
            return true;
        }

        private void store(Bundle data) throws RemoteException {
            String candidate = data.getString("value");
            var prefs = getSharedPreferences(phase.scope, MODE_PRIVATE);
            if (!KEY.equals(data.getString("key")) || data.size() != (phase.write ? 3 : 2) ||
                data.containsKey("scope") || (phase.write && (candidate == null || candidate.length() > 64))) {
                status = "denied";
            } else if (phase.write) {
                boolean saved = prefs.edit().putString(KEY, candidate).commit();
                status = saved ? "stored" : "write failed";
                value = saved ? candidate : null;
            } else {
                value = prefs.getString(KEY, null);
                status = value == null ? "absent" : "present";
            }
            Message response = Message.obtain(null, STORED, 2, 0);
            response.getData().putString("nonce", nonce);
            response.getData().putString("status", status);
            response.getData().putString("value", value);
            worker.send(response);
        }

        private void complete() {
            var eventsBeforeClose = List.copyOf(sink.events);
            close();
            String expectedValue = "absent".equals(phase.expected) ? null : MARKER;
            boolean delivery = eventsBeforeClose.equals(List.of("move:12,6", "key:30:true:false"));
            boolean release = sink.events.equals(List.of("move:12,6", "key:30:true:false", "key:30:false:false"));
            boolean pass = phase.expected.equals(status) && Objects.equals(expectedValue, value) && observed && deniedScope &&
                accepted == 2 && rejected == 5 && delivery && release;
            report((pass ? "PASS " : "FAIL ") + phase.name() + " host=" + Process.myUid() + " worker=" + uid +
                " storage=" + status + " workerObserved=" + observed + " forgedScopeDenied=" + deniedScope +
                " accepted=" + accepted + " rejected=" + rejected + " keyReleased=" + release);
            if (pass) advance();
        }

        private void fail(String reason) {
            if (current != this) return;
            close();
            report("FAIL " + phase.name() + " " + reason);
        }

        private void close() {
            if (current == this) current = null;
            handler.removeCallbacks(timeout);
            input.close();
            if (bound) {
                bound = false;
                unbindService(this);
            }
        }
    }

    private static final class RecordingSink implements InputDispatcher.Sink {
        final List<String> events = new ArrayList<>();
        @Override public void key(int code, boolean down, boolean extended) { events.add("key:" + code + ":" + down + ":" + extended); }
        @Override public void move(int dx, int dy) { events.add("move:" + dx + "," + dy); }
        @Override public void button(int button, boolean down) { events.add("unexpected button"); }
        @Override public void wheel(int dx, int dy) { events.add("unexpected wheel"); }
        @Override public void unicode(int codePoint) { events.add("unexpected Unicode"); }
    }
}
