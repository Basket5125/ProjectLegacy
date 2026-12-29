package net.ple.call;

import android.content.Context;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioRecord;
import android.media.AudioTrack;
import android.media.MediaRecorder;
import android.media.ToneGenerator;
import android.os.Build;
import android.os.Process;
import android.os.SystemClock;
import android.util.Log;
import java.io.BufferedReader;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.io.FileReader;
import java.io.IOException;
import java.lang.reflect.Constructor;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.TimeUnit;
import org.json.JSONObject;

/**
 * Stands in for the native half of {@code com.whatsapp.Voip} (WhatsApp 2.12.146) inside the app's own process. The
 * app keeps its screens, ringing, notifications and call log; its 2015 media code, which no server or phone
 * understands any more, is never used. pleclock.c loads this class and points Voip's native methods here.
 *
 * <p>Signalling and sound go to the tweak on 127.0.0.1 ("files/plecall": port and secret), which passes them to the
 * linked device. Sound is PCM, 16 kHz, mono, 16 bit, in frames of 60 ms: a type byte, a length and the data. Types:
 * 1 sound, 2 an H.264 picture, 3 "send a complete picture", 4 keep-alive, 5 how the other side's picture is turned.
 * Pictures are the business of {@link VideoPart}. Nothing here logs numbers, names or keys.
 */
public final class PleCall {
    private static final String TAG = "PleCall";
    private static final int RATE = 16000;
    private static final int FRAME = RATE * 60 / 1000;
    private static final int POLL_MS = 400;

    private static final Object LOCK = new Object();
    private static Context app;
    private static Object events;
    private static volatile Call call;
    /** Null below Android 4.1. */
    private static VideoPart video;

    private PleCall() {
    }

    /** One call, from the moment the app shows it until it is over. */
    private static final class Call {
        final String id;
        final String peer;
        final boolean outgoing;
        /** Name of the app's {@code Voip$CallState}. */
        volatile String state;
        /** The linked device's id for this call; null while an outgoing call is being set up. */
        volatile String engineId;
        volatile boolean over;
        volatile boolean endedByMe;
        volatile long activeSince;
        volatile Sound sound;
        ToneGenerator ringback;

        Call(String id, String peer, boolean outgoing, String state) {
            this.id = id;
            this.peer = peer;
            this.outgoing = outgoing;
            this.state = state;
        }
    }

    // ---- called by pleclock.c ------------------------------------------------------------------------------

    public static void init(Context context) {
        app = context;
        try {
            MediaUrls.install();
        } catch (Throwable t) {
            Log.w(TAG, "pictures will not download", t);
        }
        try {
            if (Build.VERSION.SDK_INT >= 16) {
                video = new VideoPart(context);
            }
        } catch (Throwable t) {
            Log.w(TAG, "calls without pictures", t);
        }
        Log.i(TAG, "ready");
    }

    public static void registerEvents(Object callback) {
        events = callback;
    }

    public static void unregisterEvents() {
        events = null;
    }

    public static void startCall(String callId, String jid) {
        final Call c = new Call(callId, jid, true, "CALLING");
        synchronized (LOCK) {
            if (call != null) {
                return;
            }
            call = c;
        }
        changed(c, "NONE", "CALLING");
        run(new Runnable() {
            @Override
            public void run() {
                dial(c);
            }
        });
    }

    /** The app received the offer the tweak sent it. */
    public static void handleOffer(String peer, String callId) {
        final Call c = new Call(callId, peer, false, "RECEIVED_CALL");
        c.engineId = callId;
        synchronized (LOCK) {
            if (call != null) {
                return;
            }
            call = c;
        }
        fire("callOfferReceived");
        changed(c, "NONE", "RECEIVED_CALL");
        run(new Runnable() {
            @Override
            public void run() {
                watch(c);
            }
        });
    }

    public static void acceptCall() {
        final Call c = call;
        if (c == null || c.outgoing || !"RECEIVED_CALL".equals(c.state)) {
            return;
        }
        move(c, "ACCEPT_SENT");
        fire("callAcceptSent");
        run(new Runnable() {
            @Override
            public void run() {
                try {
                    openSound(c);
                    request("/call-action", action(c.engineId, "answer").put("value", false));
                    Sound s = c.sound;
                    if (s != null) {
                        s.talk();
                    }
                } catch (Exception e) {
                    Log.w(TAG, "answer failed: " + e);
                    hangUp(c, "hangup", false);
                }
            }
        });
    }

    public static void rejectCall() {
        hangUp(call, "reject", true);
    }

    public static void endCall() {
        Call c = call;
        hangUp(c, c != null && "RECEIVED_CALL".equals(c.state) ? "reject" : "hangup", true);
    }

    public static void muteCall(boolean on) {
        Call c = call;
        Sound s = c == null ? null : c.sound;
        if (s != null) {
            s.muted = on;
        }
    }

    public static Object getCallInfo() {
        Call c = call;
        return c == null ? null : info(c, c.state);
    }

    public static Object getState() {
        Call c = call;
        return state(c == null ? "NONE" : c.state);
    }

    public static String getCallId() {
        Call c = call;
        return c == null ? null : c.id;
    }

    public static String getPeer() {
        Call c = call;
        return c == null ? null : c.peer;
    }

    public static boolean isCaller() {
        Call c = call;
        return c != null && c.outgoing;
    }

    public static long getActiveTime() {
        Call c = call;
        return c == null ? 0 : c.activeSince;
    }

    /** The app fills this object in and drops it; it must not be null when a call ends. */
    public static Object getFieldStats() {
        try {
            return loader().loadClass("com.whatsapp.fieldstats.Events$Call").getConstructor().newInstance();
        } catch (Exception e) {
            Log.w(TAG, "field stats: " + e);
            return null;
        }
    }

    // ---- the course of a call ------------------------------------------------------------------------------

    private static void dial(Call c) {
        try {
            JSONObject r = request("/start-call", new JSONObject().put("jid", c.peer).put("video", false));
            c.engineId = r.getString("id");
        } catch (Exception e) {
            Log.w(TAG, "call not started: " + e);
            finish(c, false);
            return;
        }
        if (c.over) { // Hung up before the linked device had an id for it.
            tell(c.engineId, "hangup");
            return;
        }
        fire("callOfferSent");
        fire("callOfferAckedWithRelayInfo");
        watch(c);
    }

    /** Follows the linked device's view of the call until it is over. */
    private static void watch(Call c) {
        int failures = 0;
        while (!c.over) {
            try {
                JSONObject s = request("/call-status", null);
                failures = 0;
                if (!c.engineId.equals(s.optString("id")) || terminal(s)) {
                    Log.i(TAG, "over: " + s.optString("state") + " " + s.optString("reason"));
                    finish(c, false);
                    return;
                }
                String state = s.optString("state");
                boolean active = state.equals("active");
                if (video != null) {
                    video.status(active && c.sound != null, s.optBoolean("receivingVideo"));
                }
                if (c.outgoing) {
                    // The linked device says "connecting" from dialling until the answer, also while it rings there.
                    boolean answered = active || s.optBoolean("accepted") || s.optLong("accepted") > 0;
                    ringback(c, !answered && (state.equals("ringing") || state.equals("connecting")));
                    if (state.equals("connecting") || active) {
                        openSound(c);
                        // Not while it still rings there: what is said before the answer would be heard late.
                        Sound sound = c.sound;
                        if (sound != null && answered) {
                            sound.talk();
                        }
                    }
                }
                if (active && c.activeSince == 0 && (c.outgoing || "ACCEPT_SENT".equals(c.state))) {
                    if (c.outgoing) {
                        move(c, "ACCEPT_RECEIVED");
                        fire("callAcceptReceived");
                    }
                    c.activeSince = System.currentTimeMillis();
                    move(c, "ACTIVE");
                    fire("audioStreamStarted");
                    fire("rxTrafficStarted");
                }
            } catch (Exception e) {
                if (++failures >= 5) {
                    Log.w(TAG, "lost the tweak: " + e);
                    hangUp(c, "hangup", false);
                    return;
                }
            }
            sleep(POLL_MS);
        }
    }

    private static boolean terminal(JSONObject s) {
        String state = s.optString("state");
        return s.optLong("ended") > 0 || state.equals("ended") || state.equals("failed") || state.equals("declined")
                || state.equals("missed") || state.equals("answered_elsewhere");
    }

    private static void hangUp(Call c, final String how, boolean byMe) {
        if (c == null) {
            return;
        }
        final String id = c.engineId;
        if (finish(c, byMe) && id != null) {
            run(new Runnable() {
                @Override
                public void run() {
                    tell(id, how);
                }
            });
        }
    }

    private static void tell(String id, String how) {
        try {
            request("/call-action", action(id, how));
        } catch (Exception e) {
            Log.w(TAG, how + " failed: " + e);
        }
    }

    /** Ends the call for the app, once. The app reads the call while {@code callEnding} runs, so it goes last. */
    private static boolean finish(Call c, boolean byMe) {
        synchronized (LOCK) {
            if (c.over) {
                return false;
            }
            c.over = true;
            c.endedByMe = byMe;
        }
        ringback(c, false);
        Sound s;
        synchronized (c) {
            s = c.sound;
            c.sound = null;
        }
        if (s != null) {
            if (video != null) {
                video.end();
            }
            s.close();
        }
        fire("callEnding");
        String old = c.state;
        c.state = "NONE";
        synchronized (LOCK) {
            if (call == c) {
                call = null;
            }
        }
        changed(c, old, "NONE");
        return true;
    }

    private static void move(Call c, String to) {
        String old;
        synchronized (LOCK) {
            if (c.over || c.state.equals(to)) {
                return;
            }
            old = c.state;
            c.state = to;
        }
        changed(c, old, to);
    }

    private static void ringback(Call c, boolean on) {
        synchronized (c) {
            if (on && c.ringback == null && !c.over) {
                try {
                    c.ringback = new ToneGenerator(AudioManager.STREAM_VOICE_CALL, 70);
                    c.ringback.startTone(ToneGenerator.TONE_SUP_RINGTONE);
                } catch (RuntimeException e) {
                    Log.w(TAG, "no ringback tone: " + e);
                }
            } else if (!on && c.ringback != null) {
                c.ringback.stopTone();
                c.ringback.release();
                c.ringback = null;
            }
        }
    }

    // ---- the app's classes ---------------------------------------------------------------------------------

    private static ClassLoader loader() {
        return app.getClassLoader();
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static Object state(String name) {
        try {
            return Enum.valueOf((Class<? extends Enum>) loader().loadClass("com.whatsapp.Voip$CallState"), name);
        } catch (ClassNotFoundException e) {
            throw new IllegalStateException(e);
        }
    }

    private static Object info(Call c, String state) {
        try {
            Constructor<?> k = loader().loadClass("com.whatsapp.Voip$CallInfo").getConstructor(
                    loader().loadClass("com.whatsapp.Voip$CallState"), String.class, String.class, boolean.class,
                    boolean.class, boolean.class, boolean.class, long.class, long.class, long.class, long.class);
            long since = c.activeSince;
            Sound s = c.sound;
            return k.newInstance(state(state), c.id, c.peer, c.outgoing, c.endedByMe, false, false, since,
                    since == 0 ? 0 : System.currentTimeMillis() - since, s == null ? 0 : s.sent,
                    s == null ? 0 : s.received);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private static void changed(Call c, String from, String to) {
        Log.i(TAG, from + " -> " + to);
        Object target = events;
        if (target == null) {
            Log.w(TAG, "nobody listens to the call");
            return;
        }
        try {
            Class<?> state = loader().loadClass("com.whatsapp.Voip$CallState");
            Method m = callback().getMethod("callStateChanged", state, loader().loadClass("com.whatsapp.Voip$CallInfo"));
            m.invoke(target, state(from), info(c, to));
        } catch (InvocationTargetException e) {
            Log.e(TAG, "callStateChanged", e.getCause());
        } catch (Exception e) {
            Log.e(TAG, "callStateChanged", e);
        }
    }

    private static void fire(String name) {
        Object target = events;
        if (target == null) {
            return;
        }
        try {
            callback().getMethod(name).invoke(target);
        } catch (InvocationTargetException e) {
            Log.e(TAG, name, e.getCause());
        } catch (Exception e) {
            Log.e(TAG, name, e);
        }
    }

    private static Class<?> callback() throws ClassNotFoundException {
        return loader().loadClass("com.whatsapp.Voip$EventCallback");
    }

    // ---- the tweak -----------------------------------------------------------------------------------------

    private static JSONObject action(String id, String what) throws Exception {
        return new JSONObject().put("id", id).put("action", what);
    }

    /** Opens a connection to the tweak, asks for {@code path} and leaves the answer to the caller. */
    private static Socket connect(String path, String body, int timeout) throws IOException {
        String port;
        String secret;
        BufferedReader r = new BufferedReader(new FileReader(new File(app.getFilesDir(), "plecall")));
        try {
            port = r.readLine();
            secret = r.readLine();
        } finally {
            r.close();
        }
        if (port == null || secret == null) {
            throw new IOException("the tweak is off");
        }
        Socket s = new Socket();
        boolean ok = false;
        try {
            s.connect(new InetSocketAddress("127.0.0.1", Integer.parseInt(port.trim())), 3000);
            s.setTcpNoDelay(true);
            s.setSoTimeout(timeout);
            DataOutputStream out = new DataOutputStream(s.getOutputStream());
            java.io.ByteArrayOutputStream whole = new java.io.ByteArrayOutputStream();
            DataOutputStream w = new DataOutputStream(whole);
            w.writeUTF(secret.trim());
            w.writeUTF(path);
            w.writeUTF(body == null ? "" : body);
            out.write(whole.toByteArray());
            out.flush();
            ok = true;
            return s;
        } finally {
            if (!ok) {
                s.close();
            }
        }
    }

    private static JSONObject request(String path, JSONObject body) throws Exception {
        Socket s = connect(path, body == null ? null : body.toString(), path.equals("/start-call") ? 45000 : 20000);
        try {
            DataInputStream in = new DataInputStream(s.getInputStream());
            if (!in.readBoolean()) {
                throw new IOException(in.readUTF());
            }
            return new JSONObject(in.readUTF());
        } finally {
            s.close();
        }
    }

    private static void openSound(Call c) throws IOException {
        synchronized (c) {
            if (c.sound != null || c.over) {
                return;
            }
        }
        Sound s = new Sound(c);
        s.open();
        synchronized (c) {
            if (!c.over && c.sound == null) {
                c.sound = s;
                if (video != null) {
                    video.begin(new Pictures(c, s));
                }
                return;
            }
        }
        s.close();
    }

    /** Takes the camera's pictures to the linked device. */
    private static final class Pictures implements VideoPart.Line {
        private final Call call;
        private final Sound sound;

        Pictures(Call call, Sound sound) {
            this.call = call;
            this.sound = sound;
        }

        @Override
        public void picture(byte[] h264) throws IOException {
            if (!sound.closed) {
                sound.send(2, h264);
            }
        }

        @Override
        public void camera(boolean on) {
            if (call.over) {
                return;
            }
            try {
                request("/call-action", action(call.engineId, "video").put("value", on));
            } catch (Exception e) {
                Log.w(TAG, "camera " + (on ? "on" : "off") + ": " + e);
            }
        }
    }

    private static void run(Runnable r) {
        Thread t = new Thread(r, "PleCall");
        t.setDaemon(true);
        t.start();
    }

    private static void sleep(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    // ---- sound ---------------------------------------------------------------------------------------------

    /** Microphone and earpiece of one call. The app itself sets the audio mode and switches the speaker. */
    private static final class Sound {
        final Call call;
        volatile boolean muted;
        volatile boolean closed;
        volatile long sent;
        volatile long received;
        private boolean talking;
        private Socket socket;
        private DataInputStream in;
        private DataOutputStream out;
        private AudioRecord mic;
        private int micRate;
        private AudioTrack track;
        private Object[] effects;
        /** Sound waiting to be played; when the phone falls behind, the oldest is dropped, not delayed. */
        private final ArrayBlockingQueue<byte[]> queue = new ArrayBlockingQueue<byte[]>(5);
        private int dropped;
        /** Samples given to the earpiece; compared with how many it has played. */
        private int written;
        /** Usual peak of the speaker's voice and the gain it leads to. */
        private float level = 14000;
        private float gain = 1;
        // For the summary in the log: how good the microphone's own sound is.
        private int clipped;
        private int speech;
        private long speechPeaks;
        private int skipped;
        private final VoiceFilter filter = new VoiceFilter();
        private final float[] clean = new float[FRAME];

        Sound(Call call) {
            this.call = call;
        }

        void open() throws IOException {
            boolean ok = false;
            try {
                openMicrophone();
                int min = AudioTrack.getMinBufferSize(RATE, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT);
                track = new AudioTrack(AudioManager.STREAM_VOICE_CALL, RATE, AudioFormat.CHANNEL_OUT_MONO,
                        AudioFormat.ENCODING_PCM_16BIT, Math.max(min, RATE / 5 * 2), AudioTrack.MODE_STREAM);
                if (track.getState() != AudioTrack.STATE_INITIALIZED) {
                    throw new IOException("no earpiece");
                }
                socket = connect("/call-media?id=" + java.net.URLEncoder.encode(call.engineId, "UTF-8"), null, 15000);
                in = new DataInputStream(new java.io.BufferedInputStream(socket.getInputStream(), 8192));
                out = new DataOutputStream(new java.io.BufferedOutputStream(socket.getOutputStream(), 8192));
                if (!in.readBoolean()) {
                    throw new IOException(in.readUTF());
                }
                in.readUTF();
                thread("PleCallIn", new Runnable() {
                    @Override
                    public void run() {
                        receive();
                    }
                });
                thread("PleCallOut", new Runnable() {
                    @Override
                    public void run() {
                        play();
                    }
                });
                thread("PleCallKeep", new Runnable() {
                    @Override
                    public void run() {
                        keepAlive();
                    }
                });
                ok = true;
            } finally {
                if (!ok) {
                    close();
                }
            }
        }

        private void openMicrophone() throws IOException {
            int[] sources = {MediaRecorder.AudioSource.VOICE_COMMUNICATION, MediaRecorder.AudioSource.MIC};
            for (int rate : new int[] {RATE, 48000, 44100, 8000}) {
                int min = AudioRecord.getMinBufferSize(rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT);
                if (min <= 0) {
                    continue;
                }
                for (int source : sources) {
                    AudioRecord r;
                    try {
                        r = new AudioRecord(source, rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT,
                                Math.max(min, rate * 60 / 1000 * 2 * 6));
                    } catch (IllegalArgumentException e) {
                        continue;
                    }
                    if (r.getState() == AudioRecord.STATE_INITIALIZED) {
                        mic = r;
                        micRate = rate;
                        if (Build.VERSION.SDK_INT >= 16) {
                            effects = Effects.on(r.getAudioSessionId());
                        }
                        return;
                    }
                    r.release();
                }
            }
            throw new IOException("no microphone");
        }

        /** Starts sending the microphone; before that only keep-alives go out. */
        synchronized void talk() throws IOException {
            if (talking || closed) {
                return;
            }
            mic.startRecording();
            if (mic.getRecordingState() != AudioRecord.RECORDSTATE_RECORDING) {
                throw new IOException("the microphone is busy");
            }
            talking = true;
            thread("PleCallMic", new Runnable() {
                @Override
                public void run() {
                    capture();
                }
            });
        }

        private void capture() {
            Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO);
            short[] raw = new short[micRate * 60 / 1000];
            byte[] pcm = new byte[FRAME * 2];
            long counted = SystemClock.elapsedRealtime();
            float ahead = 0;
            try {
                while (!closed) {
                    int n = 0;
                    while (n < raw.length && !closed) {
                        int r = mic.read(raw, n, raw.length - n);
                        if (r <= 0) {
                            throw new IOException("microphone read " + r);
                        }
                        n += r;
                    }
                    for (int i = 0; i < FRAME; i++) {
                        int v = 0;
                        if (!muted) {
                            // Linear interpolation; a plain copy when the microphone runs at 16 kHz.
                            long at = (long) i * raw.length * 256 / FRAME;
                            int k = (int) (at >> 8);
                            int next = raw[Math.min(k + 1, raw.length - 1)];
                            v = raw[k] + (int) ((next - raw[k]) * (at & 255) >> 8);
                        }
                        pcm[2 * i] = (byte) v;
                        pcm[2 * i + 1] = (byte) (v >> 8);
                    }
                    // The linked device plays one frame every 60 ms and never catches up, so whatever it gets too
                    // early stays as delay. When it must have frames waiting, a quiet one is left out, or any one if
                    // there are many.
                    long now = SystemClock.elapsedRealtime();
                    ahead = Math.max(0, ahead - (now - counted) / 60f);
                    counted = now;
                    if (ahead > 5 || ahead > 1.5f && quiet(pcm)) {
                        skipped++;
                        continue;
                    }
                    ahead++;
                    amplify(pcm);
                    send(1, pcm);
                    sent += pcm.length;
                }
            } catch (Exception e) {
                failed("microphone", e);
            }
        }

        private boolean quiet(byte[] pcm) {
            for (int i = 0; i < FRAME; i++) {
                if (Math.abs(sample(pcm, i)) > level / 12) {
                    return false;
                }
            }
            return true;
        }

        /**
         * Brings a quiet microphone up to a normal level, at most four times. The gain follows the speaker over seconds,
         * not syllables, and moves evenly within a frame: quick changes make a voice sound rough. The few peaks that
         * end up too high are rounded off. Background noise does not count as speech.
         */
        private void amplify(byte[] pcm) {
            float peak = 0;
            for (int i = 0; i < FRAME; i++) {
                int v = sample(pcm, i);
                if (Math.abs(v) >= 32700) {
                    clipped++;
                }
                clean[i] = filter.next(v);
                peak = Math.max(peak, Math.abs(clean[i]));
            }
            if (peak > 600) {
                level += (peak - level) * (peak > level ? 0.15f : 0.02f);
                speech++;
                speechPeaks += (long) peak;
            }
            float from = gain;
            gain += (Math.max(1, Math.min(4, 14000 / level)) - gain) * 0.1f;
            for (int i = 0; i < FRAME; i++) {
                float v = clean[i] * (from + (gain - from) * i / FRAME);
                float over = Math.abs(v) - 24000;
                if (over > 0) {
                    v = Math.signum(v) * (24000 + 8000 * over / (over + 8000));
                }
                pcm[2 * i] = (byte) (int) v;
                pcm[2 * i + 1] = (byte) ((int) v >> 8);
            }
        }

        private void receive() {
            try {
                while (!closed) {
                    int type = in.readUnsignedByte();
                    int length = in.readInt();
                    if (length < 0 || length > 1 << 20) {
                        throw new IOException("bad frame of " + length);
                    }
                    byte[] data = new byte[length];
                    in.readFully(data);
                    if (type == 1 && length > 0) {
                        received += length;
                        while (!queue.offer(data)) {
                            queue.poll();
                            dropped++;
                        }
                    } else if (video != null && type == 2) {
                        video.received(data);
                    } else if (video != null && type == 3) {
                        video.keyPicture();
                    } else if (video != null && type == 5 && length == 1) {
                        video.orientation(data[0]);
                    }
                }
            } catch (Exception e) {
                failed("sound from the tweak", e);
            }
        }

        /**
         * Keeps the earpiece fed without a pause, with silence when there is nothing to play: some phones (Galaxy S4)
         * switch the whole voice path off when it runs dry, microphone included, and need 0.4 s to switch it back.
         * Silence goes in only when what is left lasts 40 ms, so late sound has until then to arrive.
         */
        private void play() {
            Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO);
            int gaps = 0;
            int drops = 0;
            try {
                boolean silent = true;
                int last = 0;
                silence(80);
                track.play();
                while (!closed) {
                    byte[] data = queue.poll(Math.max(0, buffered() - 40), TimeUnit.MILLISECONDS);
                    boolean jump = false;
                    if (data == null) {
                        data = new byte[RATE / 50 * 2];
                        if (!silent) {
                            gaps++;
                            silent = true;
                            jump = true;
                        }
                    } else if (silent || drops != dropped) {
                        if (silent) {
                            silence(80 - buffered());
                            last = 0;
                        }
                        silent = false;
                        drops = dropped;
                        jump = true;
                    }
                    if (jump) {
                        smooth(data, last);
                    }
                    last = sample(data, data.length / 2 - 1);
                    write(data);
                }
            } catch (Exception e) {
                failed("earpiece", e);
            }
            Log.i(TAG, "sound: " + gaps + " gaps, " + dropped + " frames dropped, " + received / (FRAME * 2) + " received, "
                    + sent / (FRAME * 2) + " sent, " + skipped + " skipped; microphone: " + clipped + " samples clipped, speech peak "
                    + (speech == 0 ? 0 : speechPeaks / speech) + ", gain " + gain + ", hiss held "
                    + filter.held * 1000 / RATE + " ms, " + micRate + " Hz");
        }

        /** How long the sound handed to the phone will still last, in ms. */
        private int buffered() {
            return Math.max(0, written - track.getPlaybackHeadPosition()) * 1000 / RATE;
        }

        private void silence(int ms) throws IOException {
            if (ms > 0) {
                write(new byte[RATE * ms / 1000 * 2]);
            }
        }

        private void write(byte[] data) throws IOException {
            int at = 0;
            while (at < data.length && !closed) {
                int n = track.write(data, at, data.length - at);
                if (n <= 0) {
                    throw new IOException("earpiece write " + n);
                }
                at += n;
                written += n / 2;
            }
        }

        private static int sample(byte[] pcm, int i) {
            return (short) ((pcm[2 * i] & 0xFF) | pcm[2 * i + 1] << 8);
        }

        /** Takes the step between {@code last} and the first sample away over 5 ms; a step is heard as a click. */
        private static void smooth(byte[] pcm, int last) {
            int n = Math.min(RATE / 200, pcm.length / 2);
            int step = n == 0 ? 0 : last - sample(pcm, 0);
            for (int i = 0; i < n; i++) {
                int v = sample(pcm, i) + step * (n - i) / n;
                v = Math.max(Short.MIN_VALUE, Math.min(Short.MAX_VALUE, v));
                pcm[2 * i] = (byte) v;
                pcm[2 * i + 1] = (byte) (v >> 8);
            }
        }

        private void keepAlive() {
            try {
                while (!closed) {
                    Thread.sleep(2000);
                    if (!talking) {
                        send(4, new byte[0]);
                    }
                }
            } catch (Exception e) {
                failed("keep-alive", e);
            }
        }

        private void send(int type, byte[] data) throws IOException {
            synchronized (out) {
                out.writeByte(type);
                out.writeInt(data.length);
                out.write(data);
                out.flush();
            }
        }

        private void failed(String what, Exception e) {
            if (!closed) {
                Log.w(TAG, what + ": " + e);
                hangUp(call, "hangup", false);
            }
        }

        synchronized void close() {
            if (closed) {
                return;
            }
            closed = true;
            try {
                if (socket != null) {
                    socket.close();
                }
            } catch (IOException e) {
                // Already gone.
            }
            if (Build.VERSION.SDK_INT >= 16) {
                Effects.off(effects);
            }
            // Stopped first and freed a moment later: a thread may still be inside read() or write().
            try {
                if (mic != null && talking) {
                    mic.stop();
                }
                if (track != null) {
                    track.pause();
                    track.flush();
                }
            } catch (IllegalStateException e) {
                Log.w(TAG, "closing sound: " + e);
            }
            final AudioRecord m = mic;
            final AudioTrack t = track;
            thread("PleCallFree", new Runnable() {
                @Override
                public void run() {
                    PleCall.sleep(1500);
                    if (m != null) {
                        m.release();
                    }
                    if (t != null) {
                        t.release();
                    }
                }
            });
        }

        private static void thread(String name, Runnable r) {
            Thread t = new Thread(r, name);
            t.setDaemon(true);
            t.start();
        }
    }

    /** Android 4.1+ only, so it is a class of its own: 4.0 never loads it. */
    private static final class Effects {
        static Object[] on(int session) {
            Object[] on = new Object[2];
            try {
                if (android.media.audiofx.AcousticEchoCanceler.isAvailable()) {
                    android.media.audiofx.AcousticEchoCanceler e = android.media.audiofx.AcousticEchoCanceler.create(session);
                    if (e != null) {
                        e.setEnabled(true);
                    }
                    on[0] = e;
                }
                if (android.media.audiofx.NoiseSuppressor.isAvailable()) {
                    android.media.audiofx.NoiseSuppressor e = android.media.audiofx.NoiseSuppressor.create(session);
                    if (e != null) {
                        e.setEnabled(true);
                    }
                    on[1] = e;
                }
            } catch (RuntimeException e) {
                Log.w(TAG, "no echo cancelling: " + e);
            }
            return on;
        }

        static void off(Object[] on) {
            for (int i = 0; on != null && i < on.length; i++) {
                if (on[i] != null) {
                    ((android.media.audiofx.AudioEffect) on[i]).release();
                }
            }
        }
    }
}
