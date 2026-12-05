package net.ple.tweaks.playmusic;

import net.ple.sdk.KeyValueStore;

/** Stand-in for android.content.Context in the ported code: only the tweak's private storage is needed. */
final class Context {

    final KeyValueStore storage;

    Context(KeyValueStore storage) {
        this.storage = storage;
    }

    Context getApplicationContext() {
        return this;
    }
}
