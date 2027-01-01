# Gecko WebView

Replaces Android's WebView with GeckoView 162 in all apps, or in those the user chooses. Android 4.1 to 4.4, root.

## How it works

| Part | Where | What it does |
|---|---|---|
| [`../zygote`](../zygote/README.md) | `/system/lib/libP.so` | Loaded by `app_process`. Has the zygote run our class first. |
| `client/` | `/system/framework/ple-webview.jar` | Runs in each app. Stands in for `WebViewProvider`, the interface behind every `WebView`. |
| `engine-app/` | the app `net.ple.webview` | Runs Gecko once for all apps. Each `WebView` is a session that draws into the app's own surface. |
| `src/` | the PLE tweak | Installs and removes the three above. |

See [ADR-0021](../../docs/adr/0021-gecko-webview.md) for why, and [`../zygote`](../zygote/README.md) for what keeps the
phone able to start.

## Build

```sh
cd engine-app                                  # local.properties: sdk.dir and gecko.engine.dir
./gradlew -Pgecko=arm :app:assembleRelease     # and -Pgecko=x86; each build deletes the other's APK
ENGINE_DIR=/dir/with/engine-armeabi-v7a.apk sh tools/build_assets.sh
ple build . && ple pack . --key ...
```

The engine APK is larger than a tweak package may be. The tweak takes it from the phone's Download folder, or from the
address in `assets/engine.properties`, and checks its SHA-256. Raise `versionCode` whenever the engine app changes.

## Test

`engine-app/testapp` checks what apps expect of a WebView. Start `.MainActivity` for loading, scripts and cookies, and
`.CallsActivity` for what a page asks of the app (`--es only Ssl` runs one test). Read `PLE-TEST` in the log; the last
lines must say `ok    failures` and `done`. Built with `-Psecond` it is another app, to see that one cannot affect the
other. `http://webview.ple.test` shows which engine an app has.

`adb shell input swipe` does not scroll on 4.4, because its events carry a wrong `downTime`. Use `sendevent`.

## Not there

- camera and microphone for pages (the WebView of Android 4.x had none either)
- `shouldInterceptRequest` for what a service worker loads
- `capturePicture` and `draw` give only the part of the page that is on the screen
- `postUrl` sends form data (`a=1&b=2`), no other kind of body
- Android 5.0 and later, where the WebView is an app
