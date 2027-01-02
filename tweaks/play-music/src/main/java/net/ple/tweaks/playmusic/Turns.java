package net.ple.tweaks.playmusic;

/** Locks by name: who asks for the same thing at the same time waits for the first one's answer. */
final class Turns {
    private final Object[] locks = new Object[32];

    Turns() {
        for (int i = 0; i < locks.length; i++) {
            locks[i] = new Object();
        }
    }

    Object of(String name) {
        return locks[(name.hashCode() & 0x7fffffff) % locks.length];
    }
}
