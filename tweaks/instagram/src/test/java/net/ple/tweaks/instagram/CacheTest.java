package net.ple.tweaks.instagram;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.HashMap;
import java.util.Map;
import net.ple.sdk.Handler;
import net.ple.sdk.KeyValueStore;
import net.ple.sdk.Request;
import net.ple.sdk.Response;
import net.ple.sdk.TweakContext;
import net.ple.sdk.UpstreamResponse;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

public class CacheTest {
    private final Map<String, String> stored = new HashMap<String, String>();
    private Handler handler;
    private int calls;
    private int status = 200;
    private boolean offline;

    @SuppressWarnings("unchecked")
    private static <T> T fake(Class<T> type, InvocationHandler h) {
        return (T) Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[] {type}, h);
    }

    private Object part(Object proxy, Method m, Object[] a) throws Throwable {
        switch (m.getName()) {
            case "route":
                handler = (Handler) a[3];
                return null;
            case "getBoolean":
            case "isSet":
                return false;
            case "get":
                return stored.get((String) a[0]);
            case "put":
                stored.put((String) a[0], (String) a[1]);
                return null;
            case "execute":
                calls++;
                if (offline) {
                    throw new IOException("offline");
                }
                return fake(UpstreamResponse.class, (p, n, b) -> n.getName().equals("statusCode") ? (Object) status
                        : n.getName().equals("bodyAsString") ? status == 200
                                ? "{\"status\":\"ok\",\"n\":" + calls + ",\"items\":[]}"
                                : "{\"status\":\"fail\",\"message\":\"Please wait a few minutes\"}" : null);
            default:
                return null;
        }
    }

    @BeforeEach
    public void load() throws Exception {
        new InstagramTweak().onLoad(fake(TweakContext.class, (p, m, a) -> m.getReturnType().isInterface()
                ? fake(m.getReturnType(), this::part) : m.getReturnType() == boolean.class ? (Object) false : null));
    }

    private Response ask(String method, String path, String query) throws Exception {
        return handler.handle(fake(Request.class, (p, m, a) -> {
            switch (m.getName()) {
                case "method":
                    return method;
                case "path":
                    return "/api/v1/" + path;
                case "rawQuery":
                    return query;
                case "header":
                    return "Cookie".equals(a[0]) ? "sessionid=99999%3Aabcdef; ds_user_id=99999" : null;
                case "body":
                    return new ByteArrayInputStream(new byte[0]);
                default:
                    return null;
            }
        }));
    }

    @Test
    public void readsOnceUntilSomethingChanges() throws Exception {
        for (int i = 0; i < 3; i++) {
            ask("GET", "users/1234567/info/", "rank_token=" + i);
            ask("GET", "feed/timeline/", "");
        }
        assertEquals(2, calls);
        ask("GET", "feed/timeline/", "max_id=5");
        assertEquals(3, calls);
        ask("POST", "friendships/create/1234567/", "");
        ask("GET", "users/1234567/info/", "");
        ask("GET", "feed/timeline/", "");
        assertEquals(5, calls);
    }

    @Test
    public void stopsWhenInstagramAsks() throws Exception {
        status = 429;
        ask("GET", "users/1234567/info/", "");
        ask("GET", "users/7654321/info/", "");
        ask("POST", "media/1234567_1/like/", "");
        assertEquals(1, calls);
        stored.put("pause_until", "1");
        status = 200;
        ask("GET", "users/7654321/info/", "");
        assertEquals(2, calls);
    }

    @Test
    public void aChatThatCannotBeReadIsAnError() throws Exception {
        offline = true;
        assertEquals(400, ask("GET", "direct_v2/threads/1234567/", "").statusCode());
        assertEquals(200, ask("GET", "users/1234567/info/", "").statusCode());
    }

    @Test
    public void failuresAreNotKept() throws Exception {
        offline = true;
        ask("GET", "users/1234567/info/", "");
        ask("GET", "users/1234567/info/", "");
        assertEquals(2, calls);
    }

    @Test
    public void pauseGrowsAndEnds() {
        KeyValueStore s = fake(KeyValueStore.class, this::part);
        long now = 1000 * Cache.STALE;
        assertEquals(10 * Cache.MINUTE, Pause.start(s, now));
        assertEquals(10 * Cache.MINUTE, Pause.start(s, now));
        now += 11 * Cache.MINUTE;
        assertEquals(0, Pause.left(s, now));
        assertEquals(20 * Cache.MINUTE, Pause.start(s, now));
        assertEquals(10 * Cache.MINUTE, Pause.start(s, now + 2 * Cache.STALE));
        assertEquals(0, Pause.left(s, now - Cache.STALE));
        assertTrue(Pause.asked(400, "{\"message\":\"feedback_required\"}"));
        assertFalse(Pause.asked(200, "wait a few minutes"));
        assertTrue(Pause.asked(400, "{\"message\":\"checkpoint_required\"}"));
        assertFalse(Pause.asked(403, "{\"message\":\"login_required\"}"));
        now += 10 * Cache.STALE;
        assertEquals(60 * Cache.MINUTE, Pause.start(s, now, true, "3600"));
        assertTrue(Pause.message(s, 1).contains("confirm"));
        Pause.end(s);
        assertEquals(0, Pause.left(s, now));
    }

    @Test
    public void aLikeDropsOnlyAnswersWithThePost() {
        Cache c = new Cache(1000);
        c.put("9 false feed/timeline/?", PasswordCrypto.utf8("{\"pk\":1234567}"), 0);
        c.put("9 false feed/timeline/?max_id=2", PasswordCrypto.utf8("{\"pk\":7654321}"), 0);
        c.put("9 false media/1234567_1/comments/?", PasswordCrypto.utf8("{}"), 0);
        c.changed("media/1234567_1/like/");
        assertNull(c.get("9 false feed/timeline/?", 0, 1));
        assertNull(c.get("9 false media/1234567_1/comments/?", 0, 1));
        assertNotNull(c.get("9 false feed/timeline/?max_id=2", 0, 1));
        c.changed("accounts/edit_profile/");
        assertNull(c.get("9 false feed/timeline/?max_id=2", 0, 1));
    }
}
