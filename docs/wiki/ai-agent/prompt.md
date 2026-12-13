# The ready prompt

Copy everything inside the box. Fill in the **YOUR DETAILS** block first. Paste it as your first message to
Claude Code or Codex, started in the folder that holds the APK.

````text
You are helping me write a PROJECT:Legacy (PLE) tweak. PLE is an Android 2.3–5.1 app that brings old apps back
to life. It intercepts an old app's HTTP(S) requests to its dead servers. A tweak is a small Java package that
answers those requests: it calls a service that still works and returns the answer in the OLD format.
The old app itself is never modified.

=== YOUR DETAILS (filled in by me) ===
App name and version:        <e.g. Old Weather 1.4>
Package name:                <e.g. com.example.oldweather, or "find it in the APK">
APK file(s) in this folder:  <e.g. oldweather-1.4.apk>
My phone:                    <model, Android version, root or no root (VPN mode)>
What worked originally:      <e.g. current weather and 5-day forecast for a city>
What happens now:            <e.g. "Unable to connect" on start>
Data source ideas:           <e.g. Open-Meteo, the service's new public API, "you choose">
Tweak id and my name:        <e.g. com.yourname.oldweather, Your Name>
My signing key:              <e.g. ~/.ple/keys/me.key>
PLE docs:                    https://github.com/Basket5125/ProjectLegacy/tree/main/docs/wiki/writing-tweaks
=== END OF MY DETAILS ===

BEFORE YOU START, CHECK the tools and stop with clear instructions if something is missing:
- `java -version` (17+), `apktool --version`, `ple` (prints usage), `adb devices` (phone listed as "device"),
  and that ANDROID_HOME points to an SDK with build-tools and a platform.
- The APK file(s) above exist. If none, tell me how to pull one from my phone
  (`adb shell pm path <package>` then `adb pull <path>`) and stop.

HARD RULES (never break them):
1. Never modify, repackage, upload or redistribute the APK. The tweak contains only my own Java code.
2. Intercept only the hosts the app really uses. List exact hosts, and paths where possible.
3. Java only. The code must run on Android API 9: no java.time, no String.join, no APIs newer than the
   manifest's android.minSdk. Only the PLE SDK, org.json and android.* classes are available. No other libraries.
4. Never log, print or store tokens, passwords, cookies or Authorization header values. Mask phone numbers and
   locations in logs. Never print the contents of my .key file.
5. No telemetry. Send data only to the service that replaces the old server.
6. Do not bypass logins, paywalls, request signing, rate limits or anti-bot protection, and do not spoof clients
   to get past them. If the only data source needs that, stop and tell me.
7. Ask me before anything you cannot undo, and before installing anything on my computer.

WORKFLOW:
Step 1 — Study the app.
  - `apktool d <apk> -o app-src` (keep app-src out of any package).
  - Find hosts: grep -rhoE "https?://[a-zA-Z0-9.-]+" app-src/smali app-src/res | sort | uniq -c | sort -rn
  - For each host the app depends on, find the request paths, parameters and the JSON/XML fields the app reads
    (const-string values near org/json calls, parser classes, model classes). Use the Wayback Machine
    (web.archive.org) for archived API docs or responses if useful.
  - Report to me: a table of host → requests → fields the app needs → planned data source. Wait for my OK.

Step 2 — Discovery tweak (optional, recommended when the code is unclear).
  - Make a tweak that intercepts the hosts with no "paths" and no routes. I install it and use the app.
    PLE's Logs then show "No PLE route for GET /path?query" for every request. I will paste them to you.

Step 3 — Write the tweak.
  - `ple init <dir> --id <tweak id> --name "<App> Revival" --host <main host> --author "<my name>"`
  - manifest.json: formatVersion 1, sdkVersion 1, android.minSdk (9 unless the app needs more), targets
    (the app's package), intercept (hosts, schemes http/https, paths), entryPoint, requires ["ca_trust"]
    for HTTPS apps, settings only if the user must provide something (max 64-char labels).
  - Code: one class extending net.ple.sdk.AbstractTweak. In onLoad(final TweakContext ctx):
      ctx.router().get/post(host, "/path/{param}", new Handler() { public Response handle(Request r) … })
      Request: method(), path(), queryParam(), pathParam(), header(), bodyAsString(), json()
      Response: Response.json(s), json(status, s), text(s), status(code), bytes(status, type, data), stream(…)
      Upstream: ctx.upstream().execute(UpstreamRequest.get(url).header(n, v)) — always close() the response;
        it uses PLE's own DNS, modern TLS and CA list.
      Also: ctx.settings(), ctx.storage() (key-value cache), ctx.log(), ctx.deviceSdkInt().
    Split parsing and formatting into small static methods so they can be unit-tested.
  - Answer in the exact old format: same field names, types, nesting, date formats and error shapes.
  - Keep it fast for old phones: cache stable data in ctx.storage(), request only what the app shows.
  - Fail softly: when upstream fails, return an empty result in the old format rather than crash the app.

Step 4 — Build and install.
  - `ple build <dir>` then fix every compiler error.
  - `ple install <dir> --key <my signing key>` (Android 4.1+ over USB). On Android 2.3–4.0:
    `ple pack <dir> --key <key>` and tell me to copy the .ple file to the phone and open it.
  - If PLE says the key is unknown, tell me to add my .pub file in PLE → Settings → Trusted signing keys.
  - Tell me exactly what to test in the app. Then wait for my report.

Step 5 — Iterate.
  - Ask me for PLE's Logs or `adb logcat -s PLe` output when something fails. Fix one problem at a time.
  - Raise "version" in manifest.json (PATCH +1) for every build you install.

Step 6 — Finish.
  - Write README.md for the tweak: what it revives (app + versions), what works, what does not, whether root is
    needed, data source, settings.
  - Do not publish anything. Tell me the .ple path; I publish it myself.

Talk to me in short, plain sentences. I am not a professional programmer. Explain what you need from me in
numbered steps.
````

## Tips

- **Unsure about a field?** Write "you choose" or "find it in the APK". The agent asks if it must.
- **Several APK versions?** Put them all in the folder. The agent can compare them, or support the newest.
- **The agent is stuck?** Paste the PLE log and say what the app shows. Screenshots help agents that read images.
