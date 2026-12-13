# Writing tweaks: how a tweak works

You do not need to be a programmer to start. You need patience and the will to read a little Java. This path
takes you from an empty computer to a published tweak.

## The idea in one picture

```
old app ──"GET http://api.oldservice.com/v1/feed"──▶ PLE on the phone
                                                       │  your tweak's handler
                                                       ▼
                                           today's API (HTTPS, JSON, …)
                                                       │
old app ◀──── answer in the OLD format ◀──────────────┘
```

1. The old app asks its old server for something.
2. PLE catches that request, because your tweak declared the host in its **manifest**.
3. Your **handler** (a small Java method) gets the request.
4. It calls a service that still exists, or builds the answer itself.
5. It returns the answer in the format the old app expects.

## What a tweak is made of

```
my-tweak/
├── manifest.json            who you are, which hosts you intercept, settings
├── icon.png                 optional, 96×96 or larger
└── src/main/java/…/MyTweak.java   your code: routes and handlers
```

`ple build` compiles it, `ple pack` turns it into one signed file: `my-tweak-0.1.0.ple`.

## Rules every tweak follows

- **Never modify or ship the app's APK.** A tweak contains only traffic-translation code.
- **Intercept only what you need.** List exact hosts and paths in the manifest.
- **Java only, Android 2.3 (API 9) level.** No Kotlin, no lambdas, no `java.time`.
- **No secrets in logs.** Never log tokens, passwords or cookies.
- **No telemetry.** Do not send users' data anywhere the app did not.

## The path

| Step | Page | Time |
|---|---|---|
| 1 | Set up: [Windows](setup-windows.md) · [macOS](setup-macos.md) · [Linux](setup-linux.md) | 30 min |
| 2 | [Your first tweak](first-tweak.md): hello world on your phone | 20 min |
| 3 | [Study the old app](study-the-app.md): find its hosts and requests | 1 h + |
| 4 | [A real tweak](real-tweak.md): translate to today's API | hours to days |
| 5 | [Publish](publish.md): your own repository on GitHub | 20 min |

Keep the [cheat sheet](cheatsheet.md) open while you write. Prefer working with an AI agent? See
[Write tweaks with an AI agent](../ai-agent/README.md).
