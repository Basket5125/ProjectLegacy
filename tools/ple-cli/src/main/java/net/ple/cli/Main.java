package net.ple.cli;

/**
 * Entry point of the {@code ple} desktop tool. Commands arrive in Phase 1
 * (init, build, pack, sign, verify, inspect, keygen, repo index).
 */
public final class Main {

    private Main() {
    }

    public static void main(String[] args) {
        System.err.println("ple: no commands implemented yet (Phase 1)");
        System.exit(64); // EX_USAGE
    }
}
