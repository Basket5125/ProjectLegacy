package net.ple.engine.tweak;

import net.ple.sdk.PassthroughObserver;
import net.ple.sdk.RawStreamHandler;

/** Engine services behind {@code TweakContext.observePassthrough} and {@code notifyUser} (ADR-0017). */
public interface TweakHost {

    /** {@code host} is already checked against the tweak's manifest and lower-cased. */
    void observePassthrough(String tweakId, String host, PassthroughObserver observer);

    /** {@code url} is already checked to be http(s); rate limiting is the host's job. */
    boolean notifyUser(String tweakId, String title, String text, String url);

    /** Raw (non-TLS) streams of a declared host go to {@code handler} (ADR-0018). */
    void handleRawStream(String tweakId, String host, RawStreamHandler handler);

    /** Private persistent directory of a tweak. */
    java.io.File dataDir(String tweakId);

    /** {@code sourceDir} of an installed package, or null. */
    String installedPackagePath(String packageName);

    /** Host without the services (tests, tools): observers are dropped, notifications refused. */
    TweakHost NONE = new TweakHost() {
        @Override
        public void observePassthrough(String tweakId, String host, PassthroughObserver observer) {
        }

        @Override
        public boolean notifyUser(String tweakId, String title, String text, String url) {
            return false;
        }

        @Override
        public void handleRawStream(String tweakId, String host, RawStreamHandler handler) {
        }

        @Override
        public java.io.File dataDir(String tweakId) {
            java.io.File d = new java.io.File(System.getProperty("java.io.tmpdir"), "ple-tweak-" + tweakId);
            d.mkdirs();
            return d;
        }

        @Override
        public String installedPackagePath(String packageName) {
            return null;
        }
    };
}
