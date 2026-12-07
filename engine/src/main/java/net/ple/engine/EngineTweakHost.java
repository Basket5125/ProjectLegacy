package net.ple.engine;

import android.content.Context;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import net.ple.engine.core.http.RequestImpl;
import net.ple.engine.log.EngineLogImpl;
import net.ple.engine.tweak.TweakHost;
import net.ple.sdk.PassthroughObserver;
import net.ple.sdk.Response;

/**
 * Passthrough observers and user notifications of tweaks (ADR-0017). Observers see only passthrough exchanges of
 * hosts their tweak declares (checked by the tweak context), get headers only, and cannot change anything; their
 * failures are logged and swallowed so they never break the forwarded traffic.
 */
final class EngineTweakHost implements TweakHost {

    static final long NOTIFY_INTERVAL_MS = 10 * 60 * 1000L;

    private final Context context;
    private final EngineLogImpl log;
    private final Map<String, CopyOnWriteArrayList<Entry>> observers =
            new ConcurrentHashMap<String, CopyOnWriteArrayList<Entry>>();
    private final Map<String, Long> lastNotice = new HashMap<String, Long>();

    EngineTweakHost(Context context, EngineLogImpl log) {
        this.context = context;
        this.log = log;
    }

    private static final class Entry {
        final String tweakId;
        final PassthroughObserver observer;

        Entry(String tweakId, PassthroughObserver observer) {
            this.tweakId = tweakId;
            this.observer = observer;
        }
    }

    @Override
    public void observePassthrough(String tweakId, String host, PassthroughObserver observer) {
        CopyOnWriteArrayList<Entry> list = observers.get(host);
        if (list == null) {
            synchronized (observers) {
                list = observers.get(host);
                if (list == null) {
                    list = new CopyOnWriteArrayList<Entry>();
                    observers.put(host, list);
                }
            }
        }
        list.add(new Entry(tweakId, observer));
        log.info(tweakId, "observing passthrough of " + host);
    }

    /** Drops every observer of an unloaded tweak. */
    void forget(String tweakId) {
        for (List<Entry> list : observers.values()) {
            for (Entry e : list) {
                if (e.tweakId.equals(tweakId)) {
                    list.remove(e);
                }
            }
        }
        synchronized (lastNotice) {
            lastNotice.remove(tweakId);
        }
    }

    /** Called after a passthrough answer is ready (headers known, body not read yet). */
    void passedThrough(RequestImpl request, Response response) {
        String host = request.host().toLowerCase(Locale.US);
        List<Entry> list = observers.get(host);
        if (list == null || list.isEmpty()) {
            return;
        }
        Map<String, List<String>> req = new LinkedHashMap<String, List<String>>();
        for (String name : request.headerNames()) {
            add(req, name, request.headers(name));
        }
        Map<String, List<String>> res = new LinkedHashMap<String, List<String>>();
        for (String[] h : response.headerList()) {
            add(res, h[0], Collections.singletonList(h[1]));
        }
        req = Collections.unmodifiableMap(req);
        res = Collections.unmodifiableMap(res);
        String path = request.path();
        for (Entry e : list) {
            try {
                e.observer.onPassthrough(host, path, req, response.statusCode(), res);
            } catch (Throwable t) {
                log.warn(e.tweakId, "passthrough observer failed", t);
            }
        }
    }

    private static void add(Map<String, List<String>> map, String name, List<String> values) {
        String key = name.toLowerCase(Locale.US);
        List<String> list = map.get(key);
        if (list == null) {
            list = new ArrayList<String>();
            map.put(key, list);
        }
        list.addAll(values);
    }

    @Override
    public boolean notifyUser(String tweakId, String title, String text, String url) {
        long now = System.currentTimeMillis();
        synchronized (lastNotice) {
            Long last = lastNotice.get(tweakId);
            if (last != null && now - last < NOTIFY_INTERVAL_MS && now >= last) {
                return false;
            }
            lastNotice.put(tweakId, now);
        }
        try {
            Notifications.link(context, tweakId.hashCode(), title, text, url);
            log.info(tweakId, "notification shown: " + title + " -> " + url);
            return true;
        } catch (RuntimeException e) {
            log.warn(tweakId, "notification failed", e);
            return false;
        }
    }
}
