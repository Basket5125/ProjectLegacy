package net.ple.tweaks.spotify;

/** Where the server reports what it does; PLE's log on the phone, the console during development. */
interface Log {
    void info(String message);

    void debug(String message);
}
