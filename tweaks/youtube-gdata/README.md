# youtube-gdata (net.ple.youtube-gdata)

Revives the old YouTube Android apps (roughly 2.x–5.x) that use the GData v2 API. The app is not modified: PLE
intercepts the hosts it talks to and this tweak answers with Atom feeds built from today's YouTube (InnerTube),
with Invidious instances as a stream fallback. The endpoint code is a port of the viitube proxy
(`~/Downloads/viitube-proxy`, MIT, same author); `NanoHTTPD`, `Log`, `Base64`, `HttpClient`, `Config` and
`DiskCache` are small shims over the PLE SDK (router, engine upstream client, settings, logger).

## Hosts and routes

| Host | Paths | Mode |
|---|---|---|
| `gdata.youtube.com` | whole host | handle |
| `gdatav2.truehosting.net` | whole host (re-hosted 4.x builds point here) | handle |
| `www.google.com` | `/youtube/accounts/registerDevice` (the app does not start without it) | handle; other paths go to Google |
| `www.youtube.com` | `/get_video`, `/channel_fh264_getvideo`, `/get_480`, `/exp_hd`, `/api/timedtext`, `/timedtext` | handle; the rest passes through |

GData routes (same table as the proxy's `ProxyServer`): standard feeds (`most_popular` and friends), video
categories, search (`/feeds/api/videos?q=`), related videos, comments, captions, single video entries
(`/feeds/api/videos/ID`, `/feeds/player/videos/ID`), channels and channel search, uploads, user playlists,
playlists, activity/events, `/complete/search` suggestions, `registerDevice`. Playback: `/video/ID` (and
`/get_video`, `/getraw?id=` from feeds cached by the truehosting server) answer `302` to a googlevideo.com progressive
MP4 (itag 18) from InnerTube `player`; `select`/`mux1080` modes mux higher qualities from separate streams like the
proxy.

## Settings

| Key | Meaning |
|---|---|
| `hl`, `gl` | language and region for InnerTube (default `en` / `PL`) |
| `playback_mode` | `360p` (progressive, default), `select`, `mux1080` |
| `youtube_api_key` | optional YouTube Data API v3 key (secret) |
| `invidious_instance` | optional Invidious instance tried first for streams |

## Limits

- Signing in, subscriptions, ratings and favourites are not supported (account endpoints answer "not supported" or
  empty feeds).
- No disk cache unless the engine process has a writable `java.io.tmpdir`; answers are then cached in memory only.
- Stream URLs from InnerTube without a PO token may stop after about a minute for adaptive formats; the default
  progressive 360p file is not affected in testing (full-file ranges answered 206).
- DEX: 967 method references.

## Build

```sh
ple build tweaks/youtube-gdata && ple pack tweaks/youtube-gdata --key <key>
```
