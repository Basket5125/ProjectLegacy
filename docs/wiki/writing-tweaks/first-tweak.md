# Your first tweak

Goal: a tweak that answers `http://hello.ple.test/hello` on your phone. You test it in the phone's browser.
Commands are the same on every system. On Windows, run them in PowerShell.

## 1. Make your signing key (once)

Every package says who made it. Your key does that.

```sh
ple keygen ~/.ple/keys/me --comment "Your Name"
```

This writes two files:

- `me.key`: **secret**. Never share it, never upload it, never commit it.
- `me.pub`: public. Users add it to trust your tweaks.

## 2. Create the project

```sh
mkdir ~/tweaks && cd ~/tweaks
ple init hello --id com.yourname.hello --name "My first tweak" --host hello.ple.test --author "Your Name"
```

The `id` is reverse-domain style and must be unique. Use your name or website, not `net.ple`.

## 3. Edit the manifest

Open `hello/manifest.json`. Change the `intercept` line so the browser can reach it over plain HTTP:

```json
"intercept": [
  { "host": "hello.ple.test", "schemes": ["http", "https"], "paths": ["/hello"] }
],
```

## 4. Write the handler

Open `hello/src/main/java/com/yourname/hello/HelloTweak.java` and replace the route:

```java
ctx.router().get("hello.ple.test", "/hello", new Handler() {
    @Override
    public Response handle(Request request) {
        String name = request.queryParam("name");
        return Response.text("Hello, " + (name == null ? "world" : name) + "! Android API " + ctx.deviceSdkInt());
    }
});
```

`ctx` is used inside the handler, so mark it `final` in the method header:
`public void onLoad(final TweakContext ctx) throws Exception`.

## 5. Build and pack

```sh
ple build hello
ple pack hello --key ~/.ple/keys/me.key
```

The package is `hello/build/ple/com.yourname.hello-0.1.0.ple`. Errors show the file and line, like any Java compiler.

## 6. Trust your key on the phone (once)

1. Copy `me.pub` to the phone (USB, or `adb push ~/.ple/keys/me.pub /sdcard/`).
2. PLE → **Settings → Trusted signing keys → Add key from .pub file…** → pick `me.pub`.

## 7. Install

- **Android 4.1 and newer**, phone on USB:

  ```sh
  ple install hello --key ~/.ple/keys/me.key
  ```

  This builds, packs and installs in one step.
- **Android 2.3 – 4.0:** copy the `.ple` file to the phone. Open it, or use **Install from file…** in PLE.

## 8. Test

1. PLE → **Tweaks** → turn on *My first tweak*. PLE shows "What PLE will change": tap **Continue**.
2. Open the phone's **built-in** browser ("Internet" or "Browser"): `http://hello.ple.test/hello?name=Ania`.
   Chrome and Firefox may use their own DNS and skip PLE.
3. You see `Hello, Ania! Android API 19`.
4. PLE → **Logs** shows the request. (A failed `/favicon.ico` is normal: the tweak does not declare that path.)

## Change, repeat

Edit the code, raise `version` in the manifest (`0.1.0` → `0.1.1`), then run `ple install hello --key …` again.

**Next:** [Study the old app](study-the-app.md).
