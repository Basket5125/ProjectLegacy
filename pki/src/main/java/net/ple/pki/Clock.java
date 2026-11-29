package net.ple.pki;

/** Time source; injectable so validity rules can be tested with arbitrary device clocks. */
public interface Clock {

    /** Wall-clock time of the system ({@link System#currentTimeMillis()}). */
    Clock SYSTEM = new Clock() {
        @Override
        public long currentTimeMillis() {
            return System.currentTimeMillis();
        }
    };

    long currentTimeMillis();
}
