/*
 * Part of the YouTube 15.33-17.34 support added by Bloxxer, based on youtubelocalproxy-v15 (MIT, see
 * assets/LICENSE-youtubelocalproxy-v15.txt). Recovered from the published tweak, so local names are plain.
 */
package net.ple.tweaks.ytmodern;

import java.util.Random;
import net.ple.sdk.KeyValueStore;
import net.ple.tweaks.ytmodern.NanoHTTPD;

public class RegisterDeviceEndpoint implements Endpoint {
    private static final String CHARSET = "qwertyuiopasdfghjklzxcvbnm1234567890";

    public static synchronized String getPersistentDeviceId(Context context) {
        KeyValueStore store = Host.storage;
        String id = store != null ? store.get("modern_device_id") : null;
        if (id != null && !id.isEmpty()) {
            return id;
        }
        Random random = new Random();
        StringBuilder made = new StringBuilder();
        for (int i = 0; i < 9; i++) {
            made.append(CHARSET.charAt(random.nextInt(CHARSET.length())));
        }
        id = made.toString();
        if (store != null) {
            store.put("modern_device_id", id);
        }
        return id;
    }

    @Override
    public NanoHTTPD.Response handle(NanoHTTPD.IHTTPSession iHTTPSession, String[] strArr, Config config, Context context) {
        return NanoHTTPD.newFixedLengthResponse(NanoHTTPD.Response.Status.OK, "text/plain", "DeviceId=" + getPersistentDeviceId(context) + "\nDeviceKey=ULxlVAAVMhZ2GeqZA/X1GgqEEIP1ibcd3S+42pkWfmk=");
    }

    private String randomId(int i) {
        Random random = new Random();
        StringBuilder sb = new StringBuilder();
        for (int i2 = 0; i2 < i; i2++) {
            sb.append(CHARSET.charAt(random.nextInt(CHARSET.length())));
        }
        return sb.toString();
    }
}
