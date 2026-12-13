# Study the old app

Before you write the real tweak, answer three questions:

1. **Which hosts** does the app call?
2. **Which requests** does it send (method, path, parameters)?
3. **Which answers** does it expect (fields, format, errors)?

## 1. Get the APK from your own phone

Install the old app on the phone first, from your own backup. Then copy the APK to the computer:

```sh
adb shell pm list packages | grep -i youtube        # find the package name
adb shell pm path com.google.android.youtube        # prints package:/data/app/....apk
adb pull /data/app/com.google.android.youtube-1.apk youtube.apk
```

Keep APKs to yourself. A tweak never includes or links to an APK.

## 2. Unpack it with apktool

```sh
apktool d youtube.apk -o youtube-src
```

You get `youtube-src/smali/` (the code, in a readable assembly form), `res/` and `AndroidManifest.xml`.

## 3. Find the hosts

```sh
grep -rhoE "https?://[a-zA-Z0-9.-]+" youtube-src/smali youtube-src/res | sort | uniq -c | sort -rn | head -30
```

The most common hosts are your candidates. On Windows, use the same command in Git Bash, or search the folder
in VS Code (Ctrl+Shift+F, regex on).

## 4. Find the requests

Search for a path you saw, for example `/feeds/api/`:

```sh
grep -rn "/feeds/api/" youtube-src/smali | head
```

Open the file in VS Code. Smali is verbose but readable:

- `const-string v0, "..."` is a text constant: paths, parameter names, JSON field names.
- `invoke-virtual {...}, Lorg/json/JSONObject;->getString(...)` reads a JSON field. The string just before it is
  the field name. This tells you what the answer must contain.
- Class names such as `Lcom/google/android/youtube/core/model/Video;` show the app's data model.

## 5. Watch the app live (the best method)

Let PLE show you every request.

1. Make a tweak that intercepts the host with **no** `paths` and **no** routes:

   ```json
   "intercept": [ { "host": "api.oldservice.com", "schemes": ["http", "https"] } ]
   ```

2. Install it, turn it on and use the old app.
3. PLE → **Logs** lists every request: `No PLE route for GET /v1/feed?page=1`. The app gets 404.

Now you know exactly what to implement, in the order the app asks for it.

## 6. Find what the answers looked like

- Old API docs: search the web for the host and path, and look on the Wayback Machine
  (<https://web.archive.org>). Old API pages and even old JSON responses are often archived.
- The smali code from step 4: every field the app reads must be in your answer.
- Start small: answer with the fewest fields, see where the app crashes or shows nothing, add the missing
  fields. **Logs** and `adb logcat` show the app's errors.

## 7. Find today's data source

Your tweak needs real data. In order of preference:

1. **An official, public API** of the same service, or of a service with the same data.
2. **Public web pages or feeds** (RSS, JSON used by the website).
3. **A community server** that already speaks the old protocol. Then the tweak only forwards.

Respect each service's terms and limits. Do not work around logins, paywalls or anti-bot protection.

**Next:** [A real tweak](real-tweak.md).
