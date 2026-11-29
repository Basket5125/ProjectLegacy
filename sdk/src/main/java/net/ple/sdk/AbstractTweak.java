package net.ple.sdk;

/** {@link Tweak} with no-op callbacks; keeps the context for subclasses. */
public abstract class AbstractTweak implements Tweak {

    private TweakContext context;

    @Override
    public void onLoad(TweakContext ctx) throws Exception {
        this.context = ctx;
    }

    @Override
    public void onEnable() throws Exception {
    }

    @Override
    public void onDisable() throws Exception {
    }

    @Override
    public void onUnload() throws Exception {
    }

    /** The context passed to {@link #onLoad}; {@code null} before it. */
    protected final TweakContext context() {
        return context;
    }
}
