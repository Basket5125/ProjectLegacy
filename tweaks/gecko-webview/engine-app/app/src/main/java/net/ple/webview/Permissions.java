package net.ple.webview;

import android.Manifest;
import android.os.Bundle;
import org.mozilla.geckoview.GeckoResult;
import org.mozilla.geckoview.GeckoSession;

/** What a page has to ask for. */
final class Permissions implements GeckoSession.PermissionDelegate {
    private final Page page;

    Permissions(Page page) {
        this.page = page;
    }

    @Override
    public GeckoResult<Integer> onContentPermissionRequest(GeckoSession s, ContentPermission p) {
        switch (p.permission) {
            case PERMISSION_GEOLOCATION:
                if (!page.settings.getBoolean("geo") || !location()) {
                    return GeckoResult.fromValue(ContentPermission.VALUE_PROMPT); // No, but ask again next time.
                }
                GeckoResult<Integer> result = new GeckoResult<>();
                Bundle b = new Bundle();
                b.putString("origin", p.uri);
                page.ask("geo", b, a -> result.complete(a.getBoolean("allow") ? ContentPermission.VALUE_ALLOW
                        : a.getBoolean("retain") ? ContentPermission.VALUE_DENY : ContentPermission.VALUE_PROMPT));
                return result;
            case PERMISSION_AUTOPLAY_INAUDIBLE:
                return GeckoResult.fromValue(ContentPermission.VALUE_ALLOW);
            case PERMISSION_AUTOPLAY_AUDIBLE:
                return GeckoResult.fromValue(page.settings.getBoolean("gesture") ? ContentPermission.VALUE_PROMPT
                        : ContentPermission.VALUE_ALLOW);
            case PERMISSION_LOCAL_DEVICE_ACCESS: // Also our own little server, see Files.
            case PERMISSION_LOCAL_NETWORK_ACCESS:
                return GeckoResult.fromValue(ContentPermission.VALUE_ALLOW); // Android's WebView never asked.
            default:
                return GeckoResult.fromValue(ContentPermission.VALUE_DENY);
        }
    }

    /** The engine may read the location, so it has to make sure that the app itself may. */
    private boolean location() {
        return page.app.may(Manifest.permission.ACCESS_FINE_LOCATION) || page.app.may(Manifest.permission.ACCESS_COARSE_LOCATION);
    }

    @Override
    public void onAndroidPermissionsRequest(GeckoSession s, String[] names, Callback callback) {
        for (String n : names) {
            boolean place = n.equals(Manifest.permission.ACCESS_FINE_LOCATION) || n.equals(Manifest.permission.ACCESS_COARSE_LOCATION);
            if (!place || !location()) {
                callback.reject();
                return;
            }
        }
        callback.grant();
    }
}
