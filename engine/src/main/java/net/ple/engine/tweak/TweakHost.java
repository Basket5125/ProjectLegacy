package net.ple.engine.tweak;

import net.ple.sdk.PassthroughObserver;

/** Engine services behind {@code TweakContext.observePassthrough} and {@code notifyUser} (ADR-0017). */
public interface TweakHost {

    /** {@code host} is already checked against the tweak's manifest and lower-cased. */
    void observePassthrough(String tweakId, String host, PassthroughObserver observer);

    /** {@code url} is already checked to be http(s); rate limiting is the host's job. */
    boolean notifyUser(String tweakId, String title, String text, String url);

    /** Host without the services (tests, tools): observers are dropped, notifications refused. */
    TweakHost NONE = new TweakHost() {
        @Override
        public void observePassthrough(String tweakId, String host, PassthroughObserver observer) {
        }

        @Override
        public boolean notifyUser(String tweakId, String title, String text, String url) {
            return false;
        }
    };
}
