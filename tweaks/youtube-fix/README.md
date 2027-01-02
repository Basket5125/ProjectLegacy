# YouTubeFix (Root)

Gives the YouTube app a backend that runs inside the app. The app then talks to YouTube's servers itself: no proxy, no
PLE in between, no muxing. Its own ExoPlayer opens YouTube's separate picture and sound streams (H.264 up to 1080p60,
AAC), so every quality, "Auto" and moving anywhere in hours-long videos work. The idea is TubeReplacer's for iOS; no
code is taken from it.

Android 4.1 to 4.4 (Dalvik) with root. App versions: 5.18.5.

## How it works

1. `AppCode` changes a few hundred bytes in the copy of the app's code that Android made (`/data/dalvik-cache`). The APK
   and its signature stay as they are, nothing restarts, and the old bytes are kept to be put back. `tools/patch.py`
   works out the bytes for a version and says what each change does.
2. The app's first line of code then loads `/data/local/ple/youtube-fix.jar`. Should that fail, the app goes on as before.
3. The jar (`app/` and, unchanged, the translators of `../youtube-gdata`) takes over `java.net.URL` and the app's Apache
   client. Requests to services that are closed are answered in the process; all others go straight to their servers,
   with TLS 1.2 turned on.
4. The tweak's settings reach the app in `/data/local/ple/youtube-fix.conf`.

Signing in uses the Google account of the phone: the app gets its token from Play services as always, and
`PhoneAccount` in `../youtube-gdata` sends the account's requests as YouTube's TV client, the one that still takes such a
token. The token is only kept in memory and only goes to `www.youtube.com`.

Comments were written in the Google+ share box of Play services, which is gone. `CommentBox` opens a box of its own when
the app asks for it and sends the text with the phone's account.

Decoders made for 1080p at 30 fps (Galaxy S4) fall behind at 60 and the picture stands still. YouTube has no 1080p30 of
such a video, so `SlowVideo` and `HalfRate` turn the pictures no other picture needs into filler on the way to the player.

With YouTube (GData) Revival on at the same time, the app is still answered by its own backend.

## Build

```sh
sh tools/build_assets.sh      # after changes in app/ or ../youtube-gdata
ple build . && ple pack . --key ...
```

A new app version: run `python3 -I tools/patch.py YouTube.apk` and add what it prints to `AppCode.VERSIONS`.
