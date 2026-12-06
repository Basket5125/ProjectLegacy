package net.ple.tweaks.playmusic;

/** Cache sizes follow the heap the engine process got (32 MB on the Xperia Arc S, much more on newer phones). */
final class MemoryBudget {

    static final boolean SMALL_HEAP = Runtime.getRuntime().maxMemory() <= 64L * 1024 * 1024;

    private MemoryBudget() {
    }

    static int entries(int normal) {
        return SMALL_HEAP ? Math.max(8, normal / 4) : normal;
    }
}
