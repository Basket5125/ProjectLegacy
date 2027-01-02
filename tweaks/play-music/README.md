# Google Play Music Revival (`net.ple.play-music`)

Brings the original Google Play Music app (`com.google.android.music` 5.x) back: the subscription is active, and the music
comes from YouTube Music. Tested with 5.1.1104K on a Galaxy S4 (Android 4.4.2). User guide: `docs/play-music.md` in
ple-official.

## What it answers

| Host | Paths | What |
|---|---|---|
| `www.googleapis.com` | `/sj/` | the app's API: settings, search, artists, albums, Explore, radio, library, playlists |
| `android.clients.google.com` | `/music/` | `mplay` (sound) and `ple-art/` (pictures) |

Everything else on these hosts goes to Google. There is no `/` passthrough rule, because youtube-gdata answers other paths
on `www.googleapis.com`. The app's Google token is never used, logged or sent on.

## How it works

- **Subscription** (`Subscription`, root): rows in the app's `config.db` and the date of the last check in its
  preferences. `config` answers the same to phones without root.
- **API** (`Skyjam`): ids are a letter and YouTube's id: `T` song, `L` song in the library, `B` album, `BT` a song that has
  no album, `A` artist. **Long numbers must be sent as text**, or the app drops the whole answer.
- **Library** (`Library`): `library.json` in the tweak's folder. One library for the phone, not one for each account.
- **Sound** (`Streams`, `Adts`): YouTube's AAC arrives in parts and is turned into ADTS while it is downloaded, so a song
  starts after its first part. The exact length is known beforehand from the index of the file. `start=<ms>` starts at a
  frame. The best search result is fetched ahead. It is served as `audio/mpeg`, the only type the app takes.
- **No music videos** (`Catalog`): charts and many playlists of YouTube Music hold videos. The recording is looked for when
  a cover comes into view or the song is played, one at a time, and kept in `recordings.txt`. Do not look for a whole list
  at once: about 25 searches in a few seconds made YouTube answer 403 for a good while.
- **Covers** (`Art`): an address on `android.clients.google.com` with the real one inside. The app makes a playlist's cover
  of four pictures, so it gets the four quarters of one.
- **Changes in the app's code** (`AppCode`, root, Android 4.x, 5.1.1104K and 5.2.1224L), in `/data/dalvik-cache`:
  - a song tapped in the search goes on as the app's own endless mix, filled with YouTube Music's queue;
  - in a loaded song, the app starts at the next AAC frame and not in the middle of one.

  Turning the tweak off puts the original bytes back.

## Tests

`./gradlew :tweaks:play-music:test`. `LiveTest` asks YouTube and runs only with `YT_LIVE=<folder>`; `calls.txt` in that
folder has lines `name|path|query|body`.
