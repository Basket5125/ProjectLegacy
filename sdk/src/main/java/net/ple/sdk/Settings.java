package net.ple.sdk;

/**
 * User-configured values of the manifest's {@code settings}. Unset values fall back to the manifest default;
 * reading a key not declared in the manifest throws {@link IllegalArgumentException}.
 */
public interface Settings {

    /** STRING, SECRET or ENUM value, or {@code null} if unset without default. */
    String getString(String key);

    /** BOOL value; {@code false} if unset without default. */
    boolean getBoolean(String key);

    /** INT value; {@code 0} if unset without default. */
    long getLong(String key);

    /** True if the user set a value (defaults do not count). */
    boolean isSet(String key);
}
