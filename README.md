<div align="center">

<img src="app/src/main/res/drawable-xxhdpi/ic_launcher.png" width="96" alt="PLE icon">

# PROJECT:Legacy

**Old Android apps, working again.**

Android 2.3 – 5.1 · root or VPN mode · ARMv6, ARMv7, x86

[**Download**](https://github.com/Basket5125/ProjectLegacy/releases/latest) ·
[Wiki](docs/wiki/README.md) ·
[Write a tweak](docs/wiki/writing-tweaks/README.md) ·
[Official tweaks](https://github.com/Basket5125/ple-official)

<img src="docs/images/main.png" width="250" alt="Tweak list">&nbsp;
<img src="docs/images/browse.png" width="250" alt="Browse tweaks">&nbsp;
<img src="docs/images/details.png" width="250" alt="Tweak details">

</div>

## What it does

Many old apps stopped working because their servers shut down. PLE runs a small server on the phone. A
**tweak** tells it how to answer one app: it takes the app's old request, calls today's service, and replies in
the old format.

- **The apps stay original.** PLE never modifies or redistributes APKs.
- **Only declared hosts.** A tweak intercepts only the servers listed in its manifest.
- **Modern TLS on old phones.** TLS 1.2 and 1.3 to current servers, even on Android 2.3.
- **Signed repositories.** Install and update tweaks inside the app. *PLE Official* is built in.
- **No telemetry.** The only automatic requests are repository refreshes and the new-version check on GitHub.

## Tweaks in PLE Official

| App | Tweak |
|---|---|
| YouTube 4.x – 5.x, 10.x – 14.x and 15.33 – 17.39 with Shorts | YouTube (GData) Revival |
| Instagram 6.x | Instagram Revival |
| Pinterest | Pinterest Revival |
| WhatsApp 2.11 and 2.12 | WhatsApp Revival |
| Spotify 1.2.0 (2014), with music from YouTube Music | Spotify Revival |
| Samsung keyboard (Android 4.x): downloadable languages with autocorrection | Samsung Keyboard: languages |
| Google News & Weather | Google News & Weather |
| AccuWeather, Samsung weather widget | AccuWeather Revival |
| Allegro | Allegro Revival |
| Google Maps 7.x | Kill switch bypass |
| Any app with old HTTPS (root) | TLSFix |

Docs for each tweak: [ple-official](https://github.com/Basket5125/ple-official/tree/main/docs).

## Quick start

1. Download `PLE-x.y.z.apk` from [Releases](https://github.com/Basket5125/ProjectLegacy/releases/latest) and install it.
2. Open PLE and follow the setup (about one minute).
3. Open **Browse**, pick a tweak, tap **Install**, then turn it on.
4. Open the old app.

Step by step: [Install and use PLE](docs/wiki/using-ple/install.md).
Before you remove PLE: [Safe uninstall](docs/wiki/using-ple/uninstall.md).

## Safety in short

PLE adds its own certificate authority (CA) to the phone, so it can answer for the old servers. The CA is made on
your phone, and its key never leaves it. PLE intercepts only the hosts of enabled tweaks. A tweak sees the
traffic of the app it revives, so install tweaks only from repositories you trust.
More: [Safety](docs/wiki/using-ple/safety.md).

**Error reports.** When a tweak or PLE fails, PLE sends an anonymous report: the error and its stack, recent PLE
log lines with e-mails, phone numbers and tokens removed, the phone model, the Android version, the PLE, tweak and
app versions, and a random install id. It sends no account names, contacts or messages. Reports are kept for 90 days.
This is on by default. Turn it off on the first setup screen or in Settings ("Share anonymous error reports").
Settings also has "Show what is sent".

## For developers

- [Write your first tweak](docs/wiki/writing-tweaks/README.md): Windows, macOS and Linux, from zero.
- [Write a tweak with an AI agent](docs/wiki/ai-agent/README.md): a ready prompt for Claude Code or Codex.
- [Build PLE from source](docs/wiki/development/building.md) · [Architecture decisions](docs/adr/README.md) ·
  [`.ple` format](docs/format/ple-format-spec.md) · [`ple` tool](docs/ple-cli.md)
