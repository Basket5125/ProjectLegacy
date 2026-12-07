package net.ple.sdk;

import java.util.List;
import java.util.Map;

/**
 * Read-only view of one passthrough exchange on a host the tweak declares (see
 * {@link TweakContext#observePassthrough}, ADR-0017). Header names are lower case; values keep their order.
 */
public interface PassthroughObserver {

    /**
     * @param host            the intercepted host (lower case)
     * @param path            request path without the query
     * @param requestHeaders  headers the old app or browser sent
     * @param status          status code of the real server
     * @param responseHeaders headers of the real server's answer (including {@code set-cookie})
     */
    void onPassthrough(String host, String path, Map<String, List<String>> requestHeaders, int status,
            Map<String, List<String>> responseHeaders);
}
