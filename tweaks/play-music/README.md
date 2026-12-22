# Google Play Music Revival (`net.ple.play-music`)

Brings the **unmodified, Google-signed** Google Play Music app back to life (tested with
`com.google.android.music` 5.1.1109K.772337 on a Galaxy S4, Android 4.4.2): account linking, All Access mode,
search and playback, backed by YouTube Music.

The request handling is ported from the viitube proxy (MIT, `~/Downloads/viitube-proxy`: `GpmEndpoint`,
`GpmResponses`, `GpmStream`, `MusicSearch`, `TasteProfile`, `Mp4Mux`; the proxy's `InvidiousLookup` was dropped in
0.2.0). The proxy served a
*patched* app on `localhost`; this tweak serves the original app on its real hosts through PLE.

## What it intercepts

| Host | Paths | Mode |
|---|---|---|
| `www.googleapis.com` | `/sj/` (the "skyjam" API: `config`, `signup/offers`, `query`, `tabs`, `genres`, radio) | handle |
| `android.clients.google.com` | `/music/` (`mplay` stream, `ple-art/<videoId>` covers) | handle |
| both hosts | everything else | passthrough to Google |

The app's Google account token (`Authorization: GoogleLogin auth=…`) is obtained normally from the phone's
account and is not used by the tweak.

## How it works

- **Account / All Access:** `signup/offers` answers `accountStatus: 4` (paid All Access) and `config` answers
  `isNautilusUser: true`, so the app searches and streams from the cloud. (The proxy's patched app had this
  flag patched in.)
- **Search, Explore, radio:** YouTube Music InnerTube (`music.youtube.com/youtubei/v1`, `WEB_REMIX` client),
  dressed up as skyjam JSON. Track ids are YouTube video ids prefixed with `T`.
- **Playback:** straight from YouTube, from the phone; no Invidious or other third-party server. The tweak asks
  YouTube's `player` as `IOS_PRODUCER` (YouTube's creator app for iPhone; its links play to the end without a PO
  token), then `ANDROID_VR`, `ANDROID` and `IOS`. The AAC track is downloaded in 1 MB ranges; when a client's
  links are refused (403) or cut off, the next client is asked. The
  fragmented MP4 (DASH) is remuxed into one classic MP4 that Android 4.4's `MediaPlayer` can prepare, and is
  served with exact `Content-Length` and `Range` support.
- **Content type:** the original app accepts only the stream types listed in Gservices `music_supported_audio`
  (default `mpeg,mp3`), so the MP4 is served as `audio/mpeg`; the platform player detects the real container.
- **Seeking:** past what it has downloaded, the app asks `mplay?...&start=<ms>` and writes the answer into
  its file at a proportional offset. The tweak answers with a complete classic MP4 of the same in-memory audio
  that starts at that time (cut on ~chunk boundaries), so playback continues there without a new download.
- **Covers:** served from `http://android.clients.google.com/music/ple-art/<videoId>` (the app fetches art
  with POST): the square YouTube Music art (`=w544-h544-l90-rj`, JPEG), else the video thumbnail.

All network requests use the engine's upstream client (`ctx.upstream()`: Conscrypt TLS on old phones, own DNS).

## Settings

`music_language` / `music_region` (YouTube Music `hl`/`gl`, default `pl`/`PL`), `audio_quality`
(`high` = highest bitrate, `normal` = 128 kbit/s itag 140, `low` = 48 kbit/s itag 139).

## Limitations

- The first play of a track waits for the whole audio file to download and remux (≈3–5 MB; 10–30 s on the S4's
  link). The app may time out once and retry; the built file is cached in memory for the retry. The proxy also
  pre-built the top search result in the background; that path is kept (`GpmStream.warm`).
- No disk cache: a tweak has no file area in SDK v1, so audio and covers are cached in memory only.
- Playback fails only when every client is refused, e.g. when YouTube blocks the phone's IP.
- Account linking: if PLE was not intercepting when the account was first linked, the app keeps a stale state;
  re-select the account in the app's settings (Settings → Google account) with the tweak enabled.

- **Side effect on other apps:** `www.googleapis.com` is shared by many Google apps. With the tweak enabled,
  their traffic to that host goes through PLE's passthrough; clients that insist on TLS 1.3 fail the local
  handshake (`protocol_version` seen on the S4 from a Google Play services component).

## Build

```sh
ple build tweaks/play-music
ple pack tweaks/play-music --key <your.key>
```

Size: about 540 method references in `classes.dex`.
