package net.ple.sdk;

/**
 * Entry point of a tweak, named by {@code entryPoint} in {@code manifest.json}. Must have a public
 * no-argument constructor. Extend {@link AbstractTweak} to override only what you need.
 *
 * <p>Lifecycle: {@code onLoad} once after the class is loaded (register routes here), then any number of
 * {@code onEnable}/{@code onDisable} pairs, then {@code onUnload}. All callbacks run on an engine thread and
 * must return quickly; exceptions disable the tweak and are shown to the user.
 */
public interface Tweak {

    void onLoad(TweakContext ctx) throws Exception;

    void onEnable() throws Exception;

    void onDisable() throws Exception;

    void onUnload() throws Exception;
}
