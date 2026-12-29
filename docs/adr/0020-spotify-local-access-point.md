# ADR-0020: Spotify 2014 revival with a local access point and YouTube Music

- **Status:** accepted; implemented (0.3.0)
- **Date:** 2026-12-29
- **Phase:** 5

## Context

Spotify 1.2.0.534 (August 2014) speaks the old access point protocol: a Diffie-Hellman handshake signed by the server,
then packets encrypted with Shannon. The app checks the signature against a public key inside its native library.
Today's Spotify no longer serves this client, so the original app stops at the sign-in screen.

## Decision

The tweak `net.ple.spotify` is the server.

1. `apresolve.spotify.com` points the app to `mobile-ap.spotify.com`, which PLE takes over as a raw stream.
2. **Key.** The tweak makes its own RSA key on the phone. With root it writes the 256-byte public modulus over
   Spotify's in the installed copy of `liborbit-jni-spotify.so`. The APK stays as it is, and turning the tweak off puts
   the original key back. No code is changed.
3. **Any login works.** Nothing is sent to Spotify, and the password is neither used nor logged.
4. **Music** comes from YouTube Music without an account. When YouTube refuses requests, the tweak waits and asks less
   often. It does not try to get around a refusal.
5. **Converter.** The app only streams Ogg Vorbis. A small FFmpeg (LGPL parts only, with libvorbis) is packed into the
   tweak and runs as a separate program. `native/build.sh` builds it from checked source archives.
6. Playlists and saved music are kept on the phone, one set for all login names.

## Alternatives considered

| Option | Reason for rejection |
|---|---|
| A preloaded library that swaps the key in memory | more fragile than 256 bytes of data in a file, and needs a wrapper process |
| Spotify's own servers through librespot | newer accounts cannot use it; it may come later as a second source, chosen in the settings |

## Consequences

- Root mode only, ARMv7 only, one version of the app (version code 1312323).
- Updating or reinstalling Spotify restores its key: turn the tweak off and on again.
- Songs are found by name on YouTube Music, so a version of a song may differ from the one on Spotify.

## Verification

- JVM tests: ids, Ogg headers and layout, playlists.
- Galaxy S4 (4.4.2): sign-in, search over LTE, artists, albums, covers, playback, seeking, next.
- ARM emulator (4.4.2): the three quality settings, seeking, offline downloads.
