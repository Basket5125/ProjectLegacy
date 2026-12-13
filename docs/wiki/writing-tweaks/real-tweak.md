# A real tweak: call today's API

This page builds a complete tweak for a made-up old app, *Old Weather 1.x*. It is short, but it has every part
a real tweak has: a route, an upstream call, a cache, a setting and the old answer format.

## What the old app did

From [Study the old app](study-the-app.md) we know:

- Request: `GET https://api.oldweather.example/v1/current?city=Warsaw`
- Answer: `{"city": "Warsaw", "temp": -2, "desc": "Cloudy"}`
- The server is gone. [Open-Meteo](https://open-meteo.com) has free, public weather data without a key.

## manifest.json

```json
{
  "formatVersion": 1,
  "id": "com.yourname.oldweather",
  "name": "Old Weather Revival",
  "version": "0.1.0",
  "author": { "name": "Your Name" },
  "description": "Brings back Old Weather 1.x with data from Open-Meteo.",
  "sdkVersion": 1,
  "android": { "minSdk": 9 },
  "targets": [ { "package": "com.example.oldweather" } ],
  "intercept": [
    { "host": "api.oldweather.example", "schemes": ["http", "https"] }
  ],
  "entryPoint": "com.yourname.oldweather.OldWeatherTweak",
  "requires": ["ca_trust"],
  "settings": [
    { "key": "units", "type": "string", "label": "Units (celsius or fahrenheit)", "default": "celsius", "maxLength": 16 }
  ]
}
```

| Field | Why |
|---|---|
| `targets` | the old app's package. In root mode, only this app is intercepted. |
| `intercept` | the old host. No `paths`: the tweak owns the whole host, unknown paths get 404. |
| `requires: ca_trust` | the app uses HTTPS, so it must trust the PLE certificate. |
| `settings` | shown on the tweak's page in PLE. Read with `ctx.settings()`. |

## The code

`src/main/java/com/yourname/oldweather/OldWeatherTweak.java`:

```java
package com.yourname.oldweather;

import java.net.URLEncoder;
import net.ple.sdk.AbstractTweak;
import net.ple.sdk.Handler;
import net.ple.sdk.Request;
import net.ple.sdk.Response;
import net.ple.sdk.TweakContext;
import net.ple.sdk.UpstreamRequest;
import net.ple.sdk.UpstreamResponse;
import org.json.JSONObject;

/** Old Weather 1.x asked GET /v1/current?city=NAME and read {"city", "temp", "desc"}. */
public final class OldWeatherTweak extends AbstractTweak {

    static final String HOST = "api.oldweather.example";

    @Override
    public void onLoad(final TweakContext ctx) throws Exception {
        super.onLoad(ctx);
        ctx.router().get(HOST, "/v1/current", new Handler() {
            @Override
            public Response handle(Request request) throws Exception {
                String city = request.queryParam("city");
                if (city == null || city.length() == 0) {
                    return Response.json(400, "{\"error\":\"city missing\"}");
                }
                String cached = ctx.storage().get("place:" + city);
                JSONObject place = cached != null ? new JSONObject(cached) : findCity(ctx, city);
                if (place == null) {
                    return Response.json(404, "{\"error\":\"unknown city\"}");
                }
                ctx.storage().put("place:" + city, place.toString());

                String units = ctx.settings().getString("units");
                JSONObject now = getJson(ctx, "https://api.open-meteo.com/v1/forecast?latitude="
                        + place.getDouble("latitude") + "&longitude=" + place.getDouble("longitude")
                        + "&current=temperature_2m,weather_code&temperature_unit=" + units)
                        .getJSONObject("current");

                JSONObject old = new JSONObject();
                old.put("city", place.getString("name"));
                old.put("temp", Math.round(now.getDouble("temperature_2m")));
                old.put("desc", describe(now.getInt("weather_code")));
                return Response.json(old.toString());
            }
        });
    }

    static JSONObject findCity(TweakContext ctx, String city) throws Exception {
        JSONObject found = getJson(ctx, "https://geocoding-api.open-meteo.com/v1/search?count=1&name="
                + URLEncoder.encode(city, "UTF-8"));
        return found.has("results") ? found.getJSONArray("results").getJSONObject(0) : null;
    }

    static JSONObject getJson(TweakContext ctx, String url) throws Exception {
        UpstreamResponse r = ctx.upstream().execute(UpstreamRequest.get(url));
        try {
            if (r.statusCode() != 200) {
                throw new java.io.IOException("HTTP " + r.statusCode() + " from " + url);
            }
            return new JSONObject(r.bodyAsString());
        } finally {
            r.close();
        }
    }

    /** WMO weather codes to the old app's words. */
    static String describe(int code) {
        if (code == 0) {
            return "Sunny";
        }
        if (code <= 3) {
            return "Cloudy";
        }
        if (code <= 67 || (code >= 80 && code <= 82)) {
            return "Rain";
        }
        if (code <= 77 || code == 85 || code == 86) {
            return "Snow";
        }
        return "Storm";
    }
}
```

## What each part does

- **`ctx.router().get(host, path, handler)`** registers a route. Use `{name}` for path parts:
  `/v1/users/{id}`, then `request.pathParam("id")`.
- **`ctx.upstream()`** calls today's servers. It uses PLE's own DNS (so it reaches the real host, not PLE), modern
  TLS and an up-to-date CA list. Always `close()` the response.
- **`ctx.storage()`** is a small key-value store that survives restarts. Here it caches city coordinates, so
  each request needs one upstream call instead of two.
- **`org.json`** is part of Android and fine for small answers. For big ones, use the streaming
  `net.ple.sdk.json.JsonReader` / `JsonWriter`.
- **Exceptions** become a `502` answer and a log entry. A handler that runs too long gets `504`. Return the old API's own error format where the app
  expects one.

## Build, install, test

```sh
ple install oldweather --key ~/.ple/keys/me.key
adb logcat -s PLe        # PLE's log, live
```

Open the old app. In PLE → **Logs** you see each request, the upstream calls and their timing.

## Good habits

- **Match the old format exactly.** Field names, number vs. string, date format. Old apps crash on surprises.
- **Keep it fast.** Old phones are slow. Cache what does not change, ask upstream only for what the app shows.
- **Fail softly.** If upstream is down, return an empty list in the old format, not a crash.
- **Never log secrets.** No tokens, passwords, cookies or `Authorization` headers. Mask phone numbers and places.
- **Android API 9 classes only.** Java 8 syntax works (lambdas are converted), but `java.time`,
  `String.join` and other newer classes do not exist on old phones. The crash shows only on the device.
- **Raise `version`** for every release, or phones will not update.

**Next:** [Publish](publish.md).
