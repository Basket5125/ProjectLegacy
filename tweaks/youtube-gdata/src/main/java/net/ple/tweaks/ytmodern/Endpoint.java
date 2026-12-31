/*
 * Part of the YouTube 15.33-17.34 support added by Bloxxer, based on youtubelocalproxy-v15 (MIT, see
 * assets/LICENSE-youtubelocalproxy-v15.txt). Recovered from the published tweak, so local names are plain.
 */
package net.ple.tweaks.ytmodern;

import net.ple.tweaks.ytmodern.NanoHTTPD;

public interface Endpoint {
    NanoHTTPD.Response handle(NanoHTTPD.IHTTPSession iHTTPSession, String[] strArr, Config config, Context context) throws Exception;
}
