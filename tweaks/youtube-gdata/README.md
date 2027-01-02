# youtube-gdata (net.ple.youtube-gdata)

Revives the old YouTube Android apps (roughly 2.x–5.x) that use the GData v2 API. The app is not modified: PLE
intercepts the hosts it talks to and this tweak answers with Atom feeds built from today's YouTube (InnerTube),
playing from YouTube's own streams (Invidious instances only as a fallback). The 2015-2019 apps (10.x-14.x,
including the 14.38.53 interface) get the protobuf InnerTube API answered the same way. The 2015 builds
5.10-5.18 (tested: the unmodified 5.18.5) already use that API too, on `www.googleapis.com`: home, guide drawer,
subscriptions, channels and watch pages come from the same answers, with a few 5.x-only fields (the account's
identity id in `accounts_list`, `videoDetails` in the player answer) and device registration at
`www.googleapis.com/deviceregistration/v1/devices`; 360p is muxed from YouTube's own streams when it has no single
file. The player answer is the 10.x one (quality menu up to 720p; 5.x knows no
progressive 1080p itag), subtitles use the older captions renderer, and comments come from the Google+ API as in
10.x (the related videos end after one page so the comments under them can be reached). The endpoint code is a port of the viitube proxy
(`~/Downloads/viitube-proxy`, MIT, same author); `NanoHTTPD`, `Log`, `Base64`, `HttpClient`, `Config` and
`DiskCache` are small shims over the PLE SDK (router, engine upstream client, settings, logger).

The 2020-2022 apps (15.33.34-17.34.36) are answered by a separate package, `net.ple.tweaks.ytmodern`: Explore, the
Shorts tab and player, community posts on Home, channel Shorts, dislike counts and a Download button. `LegacyTweak`
is the entry point; it sends requests of those versions there (by the app version in the request) and leaves every
older version to `net.ple.tweaks.ytgdata`.

## Thanks

Huge thanks to Bloxxer ([u/PwnedByTelamonXD](https://www.reddit.com/user/PwnedByTelamonXD) on Reddit) for working out
the Shorts support and adding the whole 15.33-17.34 part to this tweak. It is based on
[youtubelocalproxy-v15](https://github.com/userunknown358/youtubelocalproxy-v15) (MIT, licence in
`assets/LICENSE-youtubelocalproxy-v15.txt`).

## Hosts and routes

| Host | Paths | Mode |
|---|---|---|
| `gdata.youtube.com` | whole host | handle |
| `gdatav2.truehosting.net` | whole host (re-hosted 4.x builds point here) | handle |
| `www.google.com` | `/youtube/accounts/registerDevice` (the app does not start without it) | handle; other paths go to Google |
| `www.youtube.com` | `/get_video`, `/channel_fh264_getvideo`, `/get_480`, `/exp_hd`, `/api/timedtext`, `/timedtext` | handle; the rest passes through |
| `s.youtube.com` | `/api/stats/playback`, `/api/stats/watchtime` (watch history of 15.33 and newer) | handle; the rest passes through |

GData routes (same table as the proxy's `ProxyServer`): standard feeds (`most_popular` and friends), video
categories, search (`/feeds/api/videos?q=`), related videos, comments, captions, single video entries
(`/feeds/api/videos/ID`, `/feeds/player/videos/ID`), channels and channel search, uploads, user playlists,
playlists, activity/events, `/complete/search` suggestions, `registerDevice`. Channel pages: profile (`/feeds/api/users/NAME`),
uploads, playlists, activity, and favorites (the channel's old public `FL` playlist, empty when it has none); the
account routes (`/feeds/api/users`, `users/default/...`) answer as the proxy does signed out (empty feeds, 401 for
edits). Feeds carry the channel's display name (in `media:credit` and `yt:username`) instead of its id; the tweak maps
names back to ids (memory + disk cache, `+`-for-space and unencoded UTF-8 paths handled, exact-title channel search as
a last resort). Playback: `/video/ID` (and
`/get_video`, `/getraw?id=` from feeds cached by the truehosting server) answer `302` to a googlevideo.com progressive
MP4 (itag 18) from InnerTube `player` when YouTube still hands one out. Since December 2026 it often does not; 360p is
then muxed by the tweak out of the separate H.264 and AAC streams of YouTube's `IOS_PRODUCER` client, whose links play
to the end without a PO token or the player script. `select`/`mux1080` mux 720p/1080p from the same streams. An
Invidious instance is asked only when YouTube refuses a video's links.

`/proxy/icon/*` on `gdata.youtube.com` serves the pictures the 2017-2019 answers point at (Trending category icons,
the Library "+", Subscriptions icons, the signed-out profile picture); they are drawn in pure Java or embedded, since a
tweak ships one DEX and has no `android.graphics`.

## Settings

| Key | Meaning |
|---|---|
| `hl`, `gl` | language and region for InnerTube (default `en` / `PL`) |
| `shorts_tab`, `shorts_tab_old` | the Shorts tab on 17.33 and newer (default on) / on 15.33-17.32 in place of Explore (default off) |
| `explore_style` | Explore buttons: `tiles` (default) or `list` |
| `bar_icons` | bottom bar icons on 16.x: `auto` (default), `filled`, `thin` |
| `home_community_posts` | community posts on Home, 12.x and newer (default on) |
| `shorts_buttons`, `shorts_dislikes_title` | buttons on Shorts: `full` (default) or `basic`; dislike count in the title (default on) |
| `channel_shorts_layout` | Shorts tab on channels: `grid` (default) or `list` |
| `record_history` | add what is played to the account's watch history, needs sign-in (default on) |
| `playback_mode` | `360p` (default), `select`, `mux1080` |
| `youtube_streams` | play from YouTube's own streams (default on); off = Invidious first |
| `audio_quality` | `high` (default), `normal` (~128 kbps), `low` (~48 kbps) |
| `show_captions`, `show_comments` | subtitles in the player, comments under videos (default on) |
| `home_music_originals` | 14.38.53: Music/Originals buttons and Premium branding (default on) |
| `new_account_menu`, `second_create_menu` | 14.38.53: newer account menu / create menu (default off) |
| `youtube_api_key` | optional YouTube Data API v3 key (secret) |
| `invidious_instance` | optional Invidious instance, used only when YouTube refuses a video |

## Device registration

`/youtube/accounts/registerDevice` answers `DeviceId=…` / `DeviceKey=…` like the proxy. The app decrypts `DeviceKey`
with its own developer secret (AES/ECB) and keeps 20 bytes as its signing key. 2.x builds use PKCS5 padding and reject
the proxy's fixed key (`BadPaddingException`), so for developer keys read from the apps (2.3.x, 4.x, Android Player
API) the tweak encrypts a fresh 20-byte key with that app's secret; unknown keys get the proxy's constant.

## "A new version is available" (Google Play) screen

YouTube 4.4.x and 5.x compare their version with `youtube:min_app_version` (and `youtube:main:min_app_version`) from
**Gservices** — settings Google pushes to the phone through Play services check-in (on the test S4: `101756000` /
`115199999`). The app reads them locally. `bypass-update-check` sets
them to 0 in the reply to Google's check-in, without root; it applies at the next check-in (dial `*#*#2432546#*#*`).
`update-check-root` also writes them at once into the `overrides` table of
`/data/data/com.google.android.gsf/databases/gservices.db`. YouTube 2.x
and the re-hosted 4.1.23 build do not have this check.

## Crash when opening a video (YouTube 4.x, signed in)

YouTube 4.x bundles a 2013 Google Play services client library. With a Google account signed in, the watch screen
connects a Google+ "+1" client: it binds the implicit action `com.google.android.gms.plus.service.START`, today's
Play services `PlusService` answers the broker call with an error and a `null` resolution bundle, and the old library
reads `bundle.getParcelable("pendingIntent")` from it (`com.google.android.gms.common.a.g.a`) — a
`NullPointerException` on the main thread, so every video crashes the app. This is process-to-process on the phone,
not network traffic.

The optional root feature `disable-gms-plus` (class `PlusServiceBlock`) runs
`pm disable com.google.android.gms/com.google.android.gms.plus.service.PlusService`. The bind then resolves to nothing,
`bindService` returns `false`, the old client stays disconnected and the +1 button is hidden. Impact: only callers of
the Google+ service (shut down in 2019) are affected; modern apps do not use it. It checks the component state first
(`pm disable` restarts Play services) and turning the tweak or the feature off re-enables the component, but only if
PLE disabled it. Without root, signing out in YouTube avoids the crash (the +1 client is only created for a signed-in
account). YouTube 2.x has no Play services library and is not affected. Verified on the Galaxy S4 (4.4.2, Play services
23.30.13) with YouTube 4.4.11.

## YouTube 14.38.53 on Android 4.4

- **"There was a problem signing in".** 14.x looks up the account it lists (`accounts_list`) among the phone's
  accounts. The tweak learns that account from the `Email` field of the Play services `/auth` requests it answers
  (YouTube's own requests win over other apps) and keeps it as `gms_account`, so the list names a real account
  instead of `me@youtube.local`.
- **Library crash.** 14.38.53 calls `ImageView.setImageTintList` (API 21) on every account link row that shows an
  image instead of an icon (`NoSuchMethodError` on Android 4.4). When the app's user agent names Android 4.x or
  older, the tweak sends such rows ("New playlist") as compact rows instead.
- **Black video.** 14.x hands the muxed MP4 link to Android's MediaPlayer, which runs in the media server
  (uid 1013): the `gdata.youtube.com` rule lists `@mediaserver` in `apps`, or that request goes to the real host
  (404). YouTube's own links answer HTTP 401 to every request of a player answer once about a hundred range
  requests arrive at sixteen or more at a time; `Mp4Mux` keeps at most six requests to googlevideo in flight.
- **Feed ads.** Ads in the WEB home feed (`feedAdMetadataViewModel` lockups) are shown as normal cards: headline,
  advertiser, its logo and "Sponsored".

Verified on the Galaxy S4 (4.4.2) with the unmodified YouTube 14.38.53 (Google signature): sign-in, Home, Trending,
Subscriptions, Inbox, Library and playback.

## Speed on old phones

The InnerTube answers behind a channel page run to several megabytes of JSON, and on a 2013 phone the time went into
reading them and into Dalvik's garbage collector, which stops every thread while it walks the heap:

- `FastJson` reads the answers into the same org.json objects, but from a char array, with shared field names, and
  skips the logging, accessibility, colour-palette and hover-button fields (about half of a channel page) without
  building them.
- The caches that hold many objects are kept small (24 player answers, 3 mux layouts; both are cheap to rebuild or
  are on disk), and the tweak's thread pools end their threads when idle, so an update does not leave the previous
  version's classes and caches in memory. `onUnload` empties the in-memory caches.
- The home feed's sources (searches, related videos, watched channels) load side by side; metadata read ahead for a
  page not shown yet runs on a few low-priority threads.

On the Galaxy S4 a channel page went from about 10 s to under 4 s; garbage-collection pauses dropped from about
200 ms to about 50 ms.

## Muxed playback check

Every muxed MP4 (720p and other DASH pairs) is checked before it is served, with no decoding: classic layout (the
fragmented one shows a black picture on the players these apps use), an H.264 video track with its `avcC` and an
audio track, sample tables pointing at where the data really is, both tracks ending at about the same time, and the
first video bytes in the source being an H.264 NAL unit (one 16-byte range request). A plan that fails is not served:
the video plays as 360p with sound instead of sound over a black picture, and the same video is not muxed again for
an hour.

While a muxed file streams, a failed range read is tried again after 0.3, 0.8, 1.5, 3 and 5 s. A 401/403 first
renews the links (the same format and length from YouTube, or from the instance), and the stream ends only when the
refusals keep coming (an IP ban). A run that still fails is fetched once more as a whole before the player is told
the file ended.

## Limits

- Signing in, subscriptions, ratings and favourites are not supported (account endpoints answer "not supported" or
  empty feeds).
- No disk cache unless the engine process has a writable `java.io.tmpdir`; answers are then cached in memory only.
- Adaptive links of most InnerTube clients stop after about a minute without a PO token; the tweak uses
  `IOS_PRODUCER`'s, checked to reach their last byte before use. There is no JavaScript engine (the viitube app's
  GeckoView solver), so the browser clients' signed links are never used.
- `LivePlaybackTest` checks playback against the real YouTube: `YT_LIVE=1 ./gradlew :tweaks:youtube-gdata:test`.

## Build

```sh
ple build tweaks/youtube-gdata && ple pack tweaks/youtube-gdata --key <key>
```
