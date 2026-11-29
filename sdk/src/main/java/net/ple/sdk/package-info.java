/**
 * Public API for tweak authors, {@link net.ple.sdk.Sdk#VERSION sdkVersion} 1.
 *
 * <p>Rules (ADR-0003): Java 7 style signatures only — no default or static interface methods, no
 * {@code java.util.function} types — because tweaks are dexed separately and loaded through
 * {@code DexClassLoader}. Interfaces that only the engine implements (e.g. {@link net.ple.sdk.TweakContext},
 * {@link net.ple.sdk.Request}) may gain methods in later SDK versions; interfaces tweaks implement
 * ({@link net.ple.sdk.Tweak}, {@link net.ple.sdk.Handler}) are frozen once sdkVersion 1 ships.
 *
 * <p>Status: draft until Phase 2 (engine) freezes sdkVersion 1.
 */
package net.ple.sdk;
