package net.ple.call;

/**
 * Takes the hiss out of a phone's microphone. Some phones (Galaxy S4) raise the treble for calls so far that every "s"
 * hurts the listener. The sound is split at about 2.6 kHz: the upper part is always turned down a little, and as far as
 * needed when it gets loud compared with the voice itself, which is what an "s" does.
 */
final class VoiceFilter {
    private static final float RATE = 16000;
    private static final float SPLIT = 2600;
    /** The upper part's usual gain, and how loud it may get compared with the voice below the split. */
    private static final float TREBLE = 0.42f;
    private static final float LIMIT = 0.09f;

    private final float b0;
    private final float b1;
    private final float a1;
    private final float a2;
    private float x1;
    private float x2;
    private float y1;
    private float y2;
    /** Loudness (peak envelope) of the voice and of the treble. */
    private float voice = 2000;
    private float hiss;
    private float gain = TREBLE;
    /** For the log: samples in which an "s" was held down. */
    long held;

    VoiceFilter() {
        // Second-order Butterworth low-pass.
        double w = 2 * Math.PI * SPLIT / RATE;
        double alpha = Math.sin(w) / Math.sqrt(2);
        double a0 = 1 + alpha;
        b1 = (float) ((1 - Math.cos(w)) / a0);
        b0 = b1 / 2;
        a1 = (float) (-2 * Math.cos(w) / a0);
        a2 = (float) ((1 - alpha) / a0);
    }

    float next(float x) {
        float low = b0 * x + b1 * x1 + b0 * x2 - a1 * y1 - a2 * y2;
        x2 = x1;
        x1 = x;
        y2 = y1;
        y1 = low;
        float high = x - low;
        // The voice's loudness fades over about a second, so it is still known during an "s"; treble within 15 ms.
        voice = Math.max(Math.max(Math.abs(low), voice * 0.99994f), 500);
        hiss = Math.max(Math.abs(high), hiss * 0.996f);
        float want = Math.min(TREBLE, LIMIT * voice / Math.max(hiss, 1));
        // Down within 1 ms, up again within 20 ms.
        gain += (want - gain) * (want < gain ? 0.2f : 0.004f);
        if (want < TREBLE / 2) {
            held++;
        }
        return low + high * gain;
    }
}
