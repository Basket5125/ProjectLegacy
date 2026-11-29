package net.ple.sdk;

/**
 * Handles one intercepted request. Called on an engine worker thread; must be thread-safe. An exception or
 * a timeout produces {@code 502 Bad Gateway} for the old app and an entry in the tweak's log.
 */
public interface Handler {

    Response handle(Request request) throws Exception;
}
