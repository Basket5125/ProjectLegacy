package net.ple.ytfix;

import android.content.Context;
import java.lang.reflect.Field;
import java.net.URL;
import java.net.URLStreamHandler;
import java.net.URLStreamHandlerFactory;
import net.ple.tweaks.ytgdata.YouTubeGDataTweak;

/** Runs inside the YouTube app, before its own code: from here on its requests are answered in its own process. */
public final class Start {

    public Start() throws Exception {
        final Net net = new Net(handler("http"), handler("https"));
        new YouTubeGDataTweak().onLoad(new InApp(net));
        net.ready();
        URL.setURLStreamHandlerFactory(new URLStreamHandlerFactory() {
            @Override
            public URLStreamHandler createURLStreamHandler(String protocol) {
                return protocol.equals("http") ? net.handler(80) : protocol.equals("https") ? net.handler(443) : null;
            }
        });
        // The app asks here before it makes an Apache client of its own (see tools/patch.py); otherwise the field is
        // only a lock.
        Field place = Class.forName("org.chromium.base.ApplicationStatus").getDeclaredField("a");
        place.setAccessible(true);
        place.set(null, new Client((Context) Class.forName("android.app.ActivityThread").getMethod("currentApplication")
                .invoke(null)));
        CommentBox.install();
        InApp.LOG.info("YouTubeFix is in the app");
    }

    /** Android's own way to open links, which {@link Net} uses for the real servers. */
    private static URLStreamHandler handler(String protocol) throws Exception {
        Field f = URL.class.getDeclaredField("streamHandler");
        f.setAccessible(true);
        return (URLStreamHandler) f.get(new URL(protocol + "://localhost/"));
    }
}
