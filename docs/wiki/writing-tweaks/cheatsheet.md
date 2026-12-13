# Cheat sheet: manifest and SDK

Full specification: [`.ple` format](../../format/ple-format-spec.md). Tool: [`ple` reference](../../ple-cli.md).

## manifest.json

```json
{
  "formatVersion": 1,
  "id": "com.yourname.mytweak",          // unique, reverse-domain
  "name": "My Tweak",
  "version": "1.2.0",                    // raise for every release
  "author": { "name": "Your Name", "contact": "https://github.com/you" },
  "description": "What it revives, in one sentence.",
  "sdkVersion": 1,
  "android": { "minSdk": 9, "maxSdk": 22 },
  "targets": [ { "package": "com.old.app" } ],
  "intercept": [
    { "host": "api.old.com", "schemes": ["https"], "paths": ["/v2/"] }
  ],
  "entryPoint": "com.yourname.mytweak.MyTweak",
  "requires": ["ca_trust"],
  "settings": [
    { "key": "server", "type": "string", "label": "Server", "default": "", "maxLength": 128 }
  ]
}
```

(Comments are for this page only. JSON does not allow them.)

| Field | Required | Notes |
|---|---|---|
| `formatVersion`, `sdkVersion` | yes | `1` |
| `id`, `name`, `version`, `author` | yes | `version` is `MAJOR.MINOR.PATCH` |
| `intercept` | yes | hosts, schemes, optional path prefixes. No `paths` = the whole host. |
| `entryPoint` | yes | your class that extends `AbstractTweak` |
| `targets` | no | old app packages. Limits interception to them (root mode). |
| `android` | no | `minSdk` / `maxSdk` the tweak supports |
| `requires` | no | `ca_trust` for HTTPS apps |
| `settings` | no | user settings, shown in PLE |
| `depends`, `conflicts`, `provides` | no | other tweaks; see the spec |

## SDK in one screen

```java
public final class MyTweak extends AbstractTweak {
    @Override
    public void onLoad(final TweakContext ctx) throws Exception {
        super.onLoad(ctx);
        ctx.router().get("api.old.com", "/v2/items/{id}", new Handler() {
            @Override
            public Response handle(Request req) throws Exception {
                String id = req.pathParam("id");
                return Response.json("{\"id\":\"" + id + "\"}");
            }
        });
    }
}
```

| You need | Call |
|---|---|
| Route | `ctx.router().get/post/put/delete(host, pattern, handler)`, `route(method, …)` |
| Request data | `req.method()`, `path()`, `queryParam(n)`, `pathParam(n)`, `header(n)`, `bodyAsString()`, `json()` |
| Answer | `Response.json(s)`, `json(status, s)`, `text(s)`, `status(code)`, `bytes(status, type, data)`, `stream(…)` |
| Today's API | `ctx.upstream().execute(UpstreamRequest.get(url).header(n, v))`, `postJson(url, json)`; always `close()` |
| Settings | `ctx.settings().getString(k)`, `getBoolean(k)`, `getLong(k)`, `isSet(k)` |
| Storage | `ctx.storage().get(k)`, `put(k, v)`, `remove(k)`, `keys()` |
| Log | `ctx.log().debug/info/warn/error(msg)` (never secrets) |
| Device | `ctx.deviceSdkInt()`, `ctx.installedPackagePath(pkg)` |
| Notify the user | `ctx.notifyUser(title, text, url)` |

## `ple` commands you use daily

```sh
ple init DIR --id ID --host HOST     # new project
ple build DIR                        # compile
ple pack DIR --key KEY               # signed .ple
ple install DIR --key KEY            # build + pack + install over USB (Android 4.1+)
ple inspect FILE.ple                 # what a package intercepts
ple repo add REPO FILE.ple           # publish
```

## Debugging

- `adb logcat -s PLe` shows PLE's log live. **Logs** in the app shows the same per tweak.
- `No PLE route for GET /x`: the app asked for a path you have no route for.
- `Tweak … failed: JSONException`: your answer or parsing broke. The stack trace is in logcat.
- `NoSuchMethodError` / `NoClassDefFoundError` on the phone: you used an API newer than the phone.
