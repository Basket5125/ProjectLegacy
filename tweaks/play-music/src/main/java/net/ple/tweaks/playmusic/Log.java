package net.ple.tweaks.playmusic;

/** Where the server reports what it does; PLE's log on the phone, the console during development. */
interface Log {
    void info(String message);

    void debug(String message);

    /** Something the user should know: a notification on the phone. */
    void tell(String title, String text);
}
