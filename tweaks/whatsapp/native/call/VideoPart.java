package net.ple.call;

import android.annotation.TargetApi;
import android.app.Activity;
import android.app.Application;
import android.content.Context;
import android.graphics.Color;
import android.graphics.ImageFormat;
import android.graphics.Matrix;
import android.graphics.SurfaceTexture;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.hardware.Camera;
import android.media.AudioManager;
import android.media.MediaCodec;
import android.media.MediaCodecInfo;
import android.media.MediaCodecList;
import android.media.MediaFormat;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;
import android.view.Gravity;
import android.view.OrientationEventListener;
import android.view.Surface;
import android.view.TextureView;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import java.lang.ref.WeakReference;
import java.nio.ByteBuffer;
import java.util.Arrays;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.TimeUnit;

/**
 * Pictures of a call, inside WhatsApp's own call screen: the other side over the whole screen, behind the name and the
 * buttons, the own camera small in a corner, and two buttons, camera on/off and front/back. The camera is off until the user turns it on, and
 * whenever the call screen is not in front. Android 4.1+ only; older versions never load this class.
 */
@TargetApi(16)
final class VideoPart implements Application.ActivityLifecycleCallbacks {
    private static final String TAG = "PleCall";
    private static final String AVC = "video/avc";
    /** What the camera gives and, turned upright, what is sent. */
    private static final int CAM_W = 640;
    private static final int CAM_H = 480;
    private static final int FPS = 15;
    private static final int BIT_RATE = 600000;

    /** The way to the linked device. */
    interface Line {
        void picture(byte[] h264) throws Exception;

        /** Tells the other side that the camera goes on or off. */
        void camera(boolean on);
    }

    private final Handler main = new Handler(Looper.getMainLooper());
    private WeakReference<Activity> screen = new WeakReference<Activity>(null);
    private boolean inFront;

    // The views of the current call screen; only the main thread touches them.
    private TextureView remote;
    private TextureView own;
    private View buttons;
    /** The parts of the call screen that let the video through while there is any, and their usual backgrounds. */
    private final java.util.LinkedHashMap<View, Drawable> covers = new java.util.LinkedHashMap<View, Drawable>();
    private View photo;
    private boolean filled;
    private ImageButton cameraButton;
    private ImageButton turnButton;

    private volatile Line line;
    private volatile boolean active;
    private boolean receiving;
    private boolean wanted;
    private boolean front = true;
    private boolean loud;
    private volatile int turns;
    private volatile int width;
    private volatile int height;
    /** The remote picture's texture outlives the screen, so the decoder can go on when the user comes back. */
    private SurfaceTexture remoteTexture;
    private volatile Surface remoteSurface;
    private volatile Decoder decoder;
    private volatile Sender sender;
    /** One thread for every use of the camera: it must be let go before it can be opened again. */
    private final Handler cameraThread;
    private final OrientationEventListener holding;
    /** How the phone is held: degrees clockwise from upright, in steps of 90. */
    private volatile int held;

    VideoPart(Context app) {
        HandlerThread t = new HandlerThread("PleCallCamera");
        t.start();
        cameraThread = new Handler(t.getLooper());
        holding = new OrientationEventListener(app) {
            @Override
            public void onOrientationChanged(int degrees) {
                // Not at once when the phone is about halfway between two sides, and not when it lies flat.
                int away = Math.abs(degrees - held);
                if (degrees != ORIENTATION_UNKNOWN && Math.min(away, 360 - away) > 60) {
                    held = (degrees + 45) / 90 % 4 * 90;
                }
            }
        };
        ((Application) app.getApplicationContext()).registerActivityLifecycleCallbacks(this);
    }

    // ---- the call ------------------------------------------------------------------------------------------

    /** The sound of a call runs, so its pictures can. */
    void begin(Line to) {
        line = to;
        Decoder d = new Decoder();
        decoder = d;
        d.start();
    }

    /** What the linked device says about the call, several times a second. */
    void status(final boolean isActive, final boolean isReceiving) {
        main.post(new Runnable() {
            @Override
            public void run() {
                if (line == null) {
                    return;
                }
                active = isActive;
                receiving = isReceiving;
                refresh();
            }
        });
    }

    void end() {
        line = null;
        active = false;
        Decoder d = decoder;
        decoder = null;
        if (d != null) {
            d.close();
        }
        main.post(new Runnable() {
            @Override
            public void run() {
                if (line != null) {
                    return; // The next call has begun.
                }
                stopCamera();
                wanted = false;
                receiving = false;
                loud = false;
                front = true;
                turns = 0;
                width = 0;
                refresh();
            }
        });
    }

    void received(byte[] picture) {
        Decoder d = decoder;
        if (d != null) {
            d.add(picture);
        }
    }

    void orientation(int quarterTurns) {
        // Seen with a real phone at the other end, held all four ways: the turns are counted anticlockwise.
        turns = -quarterTurns & 3;
        Log.i(TAG, "video announced as turned " + quarterTurns + ", shown turned " + turns);
        fitLater();
    }

    void keyPicture() {
        Sender s = sender;
        if (s != null) {
            s.keyWanted = true;
        }
    }

    // ---- the call screen -----------------------------------------------------------------------------------

    @Override
    public void onActivityResumed(Activity a) {
        if (!a.getClass().getName().equals("com.whatsapp.VoipActivity")) {
            return;
        }
        inFront = true;
        try {
            if (screen.get() != a || remote == null) {
                screen = new WeakReference<Activity>(a);
                build(a);
            }
            refresh();
        } catch (RuntimeException e) {
            Log.w(TAG, "no pictures in the call screen", e);
        }
    }

    @Override
    public void onActivityPaused(Activity a) {
        if (a == screen.get()) {
            inFront = false;
            refresh();
        }
    }

    @Override
    public void onActivityDestroyed(Activity a) {
        if (a == screen.get()) {
            screen = new WeakReference<Activity>(null);
            stopCamera();
            remote = null;
            own = null;
            photo = null;
            covers.clear();
            buttons = null;
            cameraButton = null;
            turnButton = null;
        }
    }

    @Override
    public void onActivityCreated(Activity a, Bundle b) {
    }

    @Override
    public void onActivityStarted(Activity a) {
    }

    @Override
    public void onActivityStopped(Activity a) {
    }

    @Override
    public void onActivitySaveInstanceState(Activity a, Bundle b) {
    }

    private static View find(Activity a, String name) {
        int id = a.getResources().getIdentifier(name, "id", a.getPackageName());
        return id == 0 ? null : a.findViewById(id);
    }

    private void build(final Activity a) {
        View place = find(a, "call_profile_layout");
        if (!(place instanceof FrameLayout)) {
            Log.w(TAG, "the call screen has no place for pictures");
            return;
        }
        FrameLayout to = (FrameLayout) place;
        float dp = a.getResources().getDisplayMetrics().density;

        remote = new TextureView(a);
        if (remoteTexture != null) {
            remote.setSurfaceTexture(remoteTexture);
        }
        remote.setSurfaceTextureListener(new Listener() {
            @Override
            public void onSurfaceTextureAvailable(SurfaceTexture t, int w, int h) {
                if (remoteTexture != t) {
                    remoteTexture = t;
                    remoteSurface = new Surface(t);
                }
                fit();
            }

            @Override
            public void onSurfaceTextureSizeChanged(SurfaceTexture t, int w, int h) {
                fit();
            }

            @Override
            public boolean onSurfaceTextureDestroyed(SurfaceTexture t) {
                return t != remoteTexture;
            }
        });
        remote.setAlpha(0);
        ViewGroup whole = (ViewGroup) to.getParent();
        whole.addView(remote, 0, new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));
        photo = find(a, "profile_picture");
        filled = false;
        covers.clear();
        for (String name : new String[] {"call_status_bar", "name", "call_status", "audio_btns"}) {
            View v = find(a, name);
            if (v != null) {
                covers.put(v, v.getBackground());
            }
        }

        own = new TextureView(a);
        own.setVisibility(View.GONE);
        own.setSurfaceTextureListener(new Listener() {
            @Override
            public void onSurfaceTextureAvailable(SurfaceTexture t, int w, int h) {
                startCamera();
            }

            @Override
            public boolean onSurfaceTextureDestroyed(SurfaceTexture t) {
                stopCamera();
                return true;
            }
        });
        FrameLayout.LayoutParams small = new FrameLayout.LayoutParams((int) (96 * dp), (int) (128 * dp),
                Gravity.BOTTOM | Gravity.RIGHT);
        small.setMargins(0, 0, (int) (12 * dp), (int) (12 * dp));
        to.addView(own, small);

        LinearLayout row = new LinearLayout(a);
        cameraButton = button(a, android.R.drawable.ic_menu_camera, "Camera", dp, row);
        turnButton = button(a, android.R.drawable.ic_menu_rotate, "Front or back camera", dp, row);
        cameraButton.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                wanted = !wanted;
                refresh();
            }
        });
        turnButton.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                front = !front;
                stopCamera();
                startCamera();
            }
        });
        FrameLayout.LayoutParams corner = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM | Gravity.LEFT);
        corner.setMargins((int) (12 * dp), 0, 0, (int) (12 * dp));
        to.addView(row, corner);
        buttons = row;
    }

    private static ImageButton button(Context c, int icon, String what, float dp, LinearLayout row) {
        ImageButton b = new ImageButton(c);
        b.setImageResource(icon);
        b.setContentDescription(what);
        GradientDrawable round = new GradientDrawable();
        round.setShape(GradientDrawable.OVAL);
        round.setColor(0x99000000);
        b.setBackgroundDrawable(round);
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams((int) (56 * dp), (int) (56 * dp));
        p.rightMargin = (int) (12 * dp);
        row.addView(b, p);
        return b;
    }

    /** Makes the screen and the camera match the state of the call. */
    private void refresh() {
        if (remote == null || buttons == null) {
            return;
        }
        boolean seen = active && receiving && width > 0;
        remote.setAlpha(seen ? 1 : 0);
        fill(seen);
        buttons.setVisibility(active ? View.VISIBLE : View.GONE);
        boolean film = active && wanted && inFront;
        own.setVisibility(film ? View.VISIBLE : View.GONE);
        turnButton.setVisibility(film && Camera.getNumberOfCameras() > 1 ? View.VISIBLE : View.GONE);
        cameraButton.setColorFilter(wanted ? Color.rgb(80, 220, 120) : Color.WHITE);
        remote.setKeepScreenOn(seen || film);
        if (film) {
            startCamera();
        } else {
            stopCamera();
        }
        if ((seen || film) && !loud) {
            loud = true;
            speaker();
        }
    }

    /** Clears the way for the video, or puts the call screen back as it was. */
    private void fill(boolean on) {
        if (on == filled) {
            return;
        }
        filled = on;
        if (photo != null) {
            photo.setAlpha(on ? 0 : 1);
        }
        ((View) remote.getParent()).setBackgroundColor(on ? Color.BLACK : Color.TRANSPARENT);
        for (java.util.Map.Entry<View, Drawable> e : covers.entrySet()) {
            View v = e.getKey();
            // A new background brings its own padding.
            int[] p = {v.getPaddingLeft(), v.getPaddingTop(), v.getPaddingRight(), v.getPaddingBottom()};
            v.setBackgroundDrawable(on ? new ColorDrawable(0x66000000) : e.getValue());
            v.setPadding(p[0], p[1], p[2], p[3]);
        }
    }

    /** Nobody holds a video call to the ear. Pressing WhatsApp's own button keeps it in step with the sound. */
    private void speaker() {
        Activity a = screen.get();
        View b = a == null ? null : find(a, "speaker_btn");
        AudioManager m = a == null ? null : (AudioManager) a.getSystemService(Context.AUDIO_SERVICE);
        if (b != null && m != null && !m.isSpeakerphoneOn() && !m.isWiredHeadsetOn() && !m.isBluetoothScoOn()) {
            b.performClick();
        }
    }

    private void fitLater() {
        main.post(new Runnable() {
            @Override
            public void run() {
                refresh();
                fit();
            }
        });
    }

    /** Turns the other side's picture upright and fills the screen with it; a wide one is shown whole instead. */
    private void fit() {
        TextureView v = remote;
        if (v == null || width == 0 || v.getWidth() == 0) {
            return;
        }
        float vw = v.getWidth();
        float vh = v.getHeight();
        boolean sideways = (turns & 1) == 1;
        float pw = sideways ? height : width;
        float ph = sideways ? width : height;
        float scale = pw > ph == vw > vh ? Math.max(vw / pw, vh / ph) : Math.min(vw / pw, vh / ph);
        Matrix m = new Matrix();
        // The view stretches the picture over itself: undo that, turn it, make it fit.
        m.postScale(width * scale / vw, height * scale / vh, vw / 2, vh / 2);
        m.postRotate(90 * turns, vw / 2, vh / 2);
        v.setTransform(m);
        v.invalidate();
    }

    private abstract static class Listener implements TextureView.SurfaceTextureListener {
        @Override
        public void onSurfaceTextureSizeChanged(SurfaceTexture t, int w, int h) {
        }

        @Override
        public void onSurfaceTextureUpdated(SurfaceTexture t) {
        }
    }

    // ---- the own camera ------------------------------------------------------------------------------------

    private void startCamera() {
        Line to = line;
        if (sender != null || to == null || !wanted || !inFront || !active || own == null || !own.isAvailable()) {
            return;
        }
        holding.enable();
        Sender s = new Sender(to, own.getSurfaceTexture(), front);
        sender = s;
        s.start();
    }

    private void stopCamera() {
        Sender s = sender;
        sender = null;
        if (s != null) {
            holding.disable();
            s.close();
        }
    }

    /** Camera, encoder and the way out, all on one thread. */
    private final class Sender implements Camera.PreviewCallback {
        private final Line to;
        private final SurfaceTexture preview;
        private final boolean useFront;
        private volatile boolean closed;
        volatile boolean keyWanted;
        private Camera camera;
        /** How the camera sits in the phone, and how its pictures are turned now. */
        private int sensor;
        private int turn;
        private MediaCodec codec;
        private ByteBuffer[] in;
        private ByteBuffer[] out;
        private boolean planar;
        private byte[] upright;
        private byte[] head = new byte[0];
        private long next;
        private long lastKey;
        private int sent;
        private int late;

        Sender(Line to, SurfaceTexture preview, boolean useFront) {
            this.to = to;
            this.preview = preview;
            this.useFront = useFront;
        }

        void start() {
            cameraThread.post(new Runnable() {
                @Override
                public void run() {
                    if (closed) {
                        return;
                    }
                    try {
                        open();
                        to.camera(true);
                    } catch (Exception e) {
                        failed(e);
                    }
                }
            });
        }

        private void failed(Exception e) {
            Log.w(TAG, "camera: " + e);
            main.post(new Runnable() {
                @Override
                public void run() {
                    if (sender == Sender.this) {
                        wanted = false;
                        refresh();
                    }
                }
            });
        }

        void close() {
            closed = true;
            cameraThread.post(new Runnable() {
                @Override
                public void run() {
                    release();
                    if (line == to && sender == null) {
                        to.camera(false); // Not when only the camera changed.
                    }
                }
            });
        }

        private void open() throws Exception {
            Camera.CameraInfo info = new Camera.CameraInfo();
            int id = 0;
            for (int i = 0; i < Camera.getNumberOfCameras(); i++) {
                Camera.getCameraInfo(i, info);
                if ((info.facing == Camera.CameraInfo.CAMERA_FACING_FRONT) == useFront) {
                    id = i;
                    break;
                }
            }
            Camera.getCameraInfo(id, info);
            camera = Camera.open(id);
            Camera.Parameters p = camera.getParameters();
            p.setPreviewSize(CAM_W, CAM_H);
            p.setPreviewFormat(ImageFormat.NV21);
            if (p.getSupportedFocusModes() != null
                    && p.getSupportedFocusModes().contains(Camera.Parameters.FOCUS_MODE_CONTINUOUS_VIDEO)) {
                p.setFocusMode(Camera.Parameters.FOCUS_MODE_CONTINUOUS_VIDEO);
            }
            camera.setParameters(p);
            boolean mirrored = info.facing == Camera.CameraInfo.CAMERA_FACING_FRONT;
            sensor = info.orientation;
            turn = upright();
            // The call screen is always upright.
            camera.setDisplayOrientation(mirrored ? (360 - info.orientation) % 360 : info.orientation);
            encoder();
            upright = new byte[CAM_W * CAM_H * 3 / 2];
            for (int i = 0; i < 3; i++) {
                camera.addCallbackBuffer(new byte[CAM_W * CAM_H * 3 / 2]);
            }
            camera.setPreviewCallbackWithBuffer(this);
            camera.setPreviewTexture(preview);
            camera.startPreview();
            Log.i(TAG, "camera on, turned " + turn + (planar ? ", planar" : ""));
        }

        /** Degrees clockwise that turn the camera's pictures upright, the way the phone is held now. */
        private int upright() {
            return (useFront ? sensor - held + 360 : sensor + held) % 360;
        }

        private void encoder() throws Exception {
            int w = turn % 180 != 0 ? CAM_H : CAM_W;
            int h = turn % 180 != 0 ? CAM_W : CAM_H;
            MediaCodecInfo best = null;
            int color = 0;
            for (int i = 0; i < MediaCodecList.getCodecCount() && best == null; i++) {
                MediaCodecInfo c = MediaCodecList.getCodecInfoAt(i);
                if (!c.isEncoder() || !Arrays.asList(c.getSupportedTypes()).contains(AVC)) {
                    continue;
                }
                for (int f : c.getCapabilitiesForType(AVC).colorFormats) {
                    if (f == MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420SemiPlanar
                            || f == MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Planar) {
                        best = c;
                        color = f;
                        break;
                    }
                }
            }
            if (best == null) {
                throw new IllegalStateException("no H.264 encoder");
            }
            planar = color == MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Planar;
            MediaFormat f = MediaFormat.createVideoFormat(AVC, w, h);
            f.setInteger(MediaFormat.KEY_COLOR_FORMAT, color);
            f.setInteger(MediaFormat.KEY_BIT_RATE, BIT_RATE);
            f.setInteger(MediaFormat.KEY_FRAME_RATE, FPS);
            f.setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 2);
            codec = MediaCodec.createByCodecName(best.getName());
            codec.configure(f, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE);
            codec.start();
            in = codec.getInputBuffers();
            out = codec.getOutputBuffers();
        }

        @Override
        public void onPreviewFrame(byte[] data, Camera c) {
            if (data == null || closed) {
                return;
            }
            try {
                long now = SystemClock.elapsedRealtime();
                if (now >= next) {
                    next = Math.max(next + 1000 / FPS, now - 1000 / FPS);
                    int t = upright();
                    if (t != turn) {
                        boolean reshape = (t - turn) % 180 != 0;
                        turn = t;
                        Log.i(TAG, "camera turned " + turn);
                        if (reshape) {
                            drain();
                            stopEncoder();
                            encoder();
                        }
                    }
                    encode(data, now);
                }
                drain();
                c.addCallbackBuffer(data);
            } catch (Exception e) {
                failed(e);
            }
        }

        private void encode(byte[] nv21, long now) {
            int i = codec.dequeueInputBuffer(5000);
            if (i < 0) {
                late++;
                return;
            }
            // At most twice a second: complete pictures are large.
            if (keyWanted && Build.VERSION.SDK_INT >= 19 && now - lastKey > 500) {
                keyWanted = false;
                lastKey = now;
                Kitkat.key(codec);
            }
            turnUpright(nv21, upright, turn, planar);
            in[i].clear();
            in[i].put(upright);
            codec.queueInputBuffer(i, 0, upright.length, now * 1000, 0);
        }

        private void drain() throws Exception {
            MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
            while (true) {
                int i = codec.dequeueOutputBuffer(info, 0);
                if (i == MediaCodec.INFO_OUTPUT_BUFFERS_CHANGED) {
                    out = codec.getOutputBuffers();
                } else if (i >= 0) {
                    byte[] b = new byte[info.size];
                    out[i].position(info.offset);
                    out[i].limit(info.offset + info.size);
                    out[i].get(b);
                    out[i].clear();
                    codec.releaseOutputBuffer(i, false);
                    if ((info.flags & MediaCodec.BUFFER_FLAG_CODEC_CONFIG) != 0) {
                        head = b; // Given once, but whoever joins later needs it: it goes before each complete picture.
                    } else if (b.length > 0) {
                        if ((info.flags & MediaCodec.BUFFER_FLAG_SYNC_FRAME) != 0 && nal(b, 7) == null) {
                            byte[] whole = Arrays.copyOf(head, head.length + b.length);
                            System.arraycopy(b, 0, whole, head.length, b.length);
                            b = whole;
                        }
                        to.picture(b);
                        sent++;
                    }
                } else if (i != MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    return;
                }
            }
        }

        private void release() {
            if (camera != null) {
                try {
                    camera.setPreviewCallbackWithBuffer(null);
                    camera.stopPreview();
                } catch (RuntimeException e) {
                    Log.w(TAG, "camera: " + e);
                }
                camera.release();
                camera = null;
            }
            stopEncoder();
            Log.i(TAG, "camera off, " + sent + " pictures sent, " + late + " left out");
        }

        private void stopEncoder() {
            if (codec != null) {
                try {
                    codec.stop();
                } catch (IllegalStateException e) {
                    Log.w(TAG, "encoder: " + e);
                }
                codec.release();
                codec = null;
            }
        }
    }

    /**
     * Turns a camera picture (NV21, {@code CAM_W} x {@code CAM_H}) clockwise by {@code turn} degrees into the encoder's
     * layout: NV12, or separate U and V when {@code planar}.
     */
    static void turnUpright(byte[] from, byte[] to, int turn, boolean planar) {
        int w = CAM_W;
        int h = CAM_H;
        int size = w * h;
        // Where the first point of the result comes from, and the steps along its rows and columns.
        int start;
        int right;
        int down;
        int columns = turn % 180 != 0 ? h : w;
        int rows = size / columns;
        if (turn == 90) {
            start = (h - 1) * w;
            right = -w;
            down = 1;
        } else if (turn == 180) {
            start = size - 1;
            right = -1;
            down = -w;
        } else if (turn == 270) {
            start = w - 1;
            right = w;
            down = -1;
        } else {
            start = 0;
            right = 1;
            down = w;
        }
        int o = 0;
        for (int y = 0; y < rows; y++) {
            int i = start + y * down;
            for (int x = 0; x < columns; x++, i += right) {
                to[o++] = from[i];
            }
        }
        // The colours: pairs of V and U, half as many each way.
        int cw = w / 2;
        int ch = h / 2;
        if (turn == 90) {
            start = (ch - 1) * w;
            right = -w;
            down = 2;
        } else if (turn == 180) {
            start = (ch - 1) * w + 2 * (cw - 1);
            right = -2;
            down = -w;
        } else if (turn == 270) {
            start = 2 * (cw - 1);
            right = w;
            down = -2;
        } else {
            start = 0;
            right = 2;
            down = w;
        }
        int u = size;
        int v = planar ? size + size / 4 : size + 1;
        int step = planar ? 1 : 2;
        for (int y = 0; y < rows / 2; y++) {
            int i = size + start + y * down;
            for (int x = 0; x < columns / 2; x++, i += right, u += step, v += step) {
                to[v] = from[i];
                to[u] = from[i + 1];
            }
        }
    }

    /** The first unit of the given type in an Annex B picture, without its start code; null when there is none. */
    static byte[] nal(byte[] b, int type) {
        for (int i = 0; i + 3 < b.length; i++) {
            if (b[i] == 0 && b[i + 1] == 0 && b[i + 2] == 1 && (b[i + 3] & 31) == type) {
                int end = i + 3;
                while (end < b.length && !(end + 2 < b.length && b[end] == 0 && b[end + 1] == 0 && b[end + 2] <= 1
                        && b[end + 2] >= 0)) {
                    end++;
                }
                return Arrays.copyOfRange(b, i + 3, end);
            }
        }
        return null;
    }

    /** Android 4.4+ only, so it is a class of its own. */
    @TargetApi(19)
    private static final class Kitkat {
        static void key(MediaCodec c) {
            Bundle b = new Bundle();
            b.putInt(MediaCodec.PARAMETER_KEY_REQUEST_SYNC_FRAME, 0);
            c.setParameters(b);
        }
    }

    // ---- the other side's pictures -------------------------------------------------------------------------

    /** Decodes onto the screen. A new size means a new decoder: old ones do not all survive the change. */
    private final class Decoder extends Thread {
        private final ArrayBlockingQueue<byte[]> queue = new ArrayBlockingQueue<byte[]>(45);
        private volatile boolean closed;
        private volatile boolean broken = true;
        private MediaCodec codec;
        private ByteBuffer[] in;
        private byte[] size;
        private int shown;
        private int lost;

        Decoder() {
            super("PleCallVideo");
            setDaemon(true);
        }

        void add(byte[] picture) {
            // Pictures build on each other: after a lost one, wait for the next that stands alone.
            if (broken && nal(picture, 7) == null && nal(picture, 5) == null) {
                lost++;
                return;
            }
            broken = !queue.offer(picture);
        }

        void close() {
            closed = true;
            interrupt();
        }

        @Override
        public void run() {
            int failures = 0;
            while (!closed) {
                try {
                    if (remoteSurface == null) {
                        Thread.sleep(50); // The call screen is not up yet; the queue keeps the first pictures.
                        continue;
                    }
                    byte[] p = queue.poll(20, TimeUnit.MILLISECONDS);
                    if (p != null) {
                        feed(p);
                    }
                    if (codec != null) {
                        drain();
                    }
                } catch (InterruptedException e) {
                    break;
                } catch (RuntimeException e) {
                    Log.w(TAG, "decoder: " + e);
                    free();
                    broken = true;
                    if (++failures > 20) {
                        break;
                    }
                } catch (java.io.IOException e) {
                    Log.w(TAG, "no decoder: " + e);
                    break;
                }
            }
            free();
            Log.i(TAG, "video: " + shown + " pictures shown, " + lost + " lost");
        }

        private void feed(byte[] p) throws java.io.IOException {
            byte[] sps = nal(p, 7);
            if (sps != null && !Arrays.equals(sps, size)) {
                free();
                MediaFormat f = MediaFormat.createVideoFormat(AVC, CAM_W, CAM_H);
                f.setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 1 << 19);
                codec = MediaCodec.createDecoderByType(AVC);
                codec.configure(f, remoteSurface, null, 0);
                codec.start();
                in = codec.getInputBuffers();
                size = sps;
            }
            if (codec == null) {
                lost++;
                return;
            }
            for (int tries = 0; tries < 10 && !closed; tries++) {
                int i = codec.dequeueInputBuffer(20000);
                if (i >= 0) {
                    in[i].clear();
                    if (p.length > in[i].capacity()) {
                        codec.queueInputBuffer(i, 0, 0, 0, 0);
                        break;
                    }
                    in[i].put(p);
                    codec.queueInputBuffer(i, 0, p.length, SystemClock.elapsedRealtime() * 1000, 0);
                    return;
                }
                drain();
            }
            lost++;
            broken = true;
        }

        private void drain() {
            MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
            while (true) {
                int i = codec.dequeueOutputBuffer(info, 0);
                if (i == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    MediaFormat f = codec.getOutputFormat();
                    boolean crop = f.containsKey("crop-right") && f.containsKey("crop-bottom");
                    width = crop ? f.getInteger("crop-right") + 1 - f.getInteger("crop-left") : f.getInteger("width");
                    height = crop ? f.getInteger("crop-bottom") + 1 - f.getInteger("crop-top") : f.getInteger("height");
                    Log.i(TAG, "video " + width + "x" + height + ", turned " + turns);
                    fitLater();
                } else if (i >= 0) {
                    codec.releaseOutputBuffer(i, info.size > 0);
                    shown++;
                } else if (i != MediaCodec.INFO_OUTPUT_BUFFERS_CHANGED) {
                    return;
                }
            }
        }

        private void free() {
            size = null;
            if (codec != null) {
                try {
                    codec.stop();
                } catch (IllegalStateException e) {
                    Log.w(TAG, "decoder: " + e);
                }
                codec.release();
                codec = null;
            }
        }
    }
}
