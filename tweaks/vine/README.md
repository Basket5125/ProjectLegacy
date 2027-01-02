# Vine Revival (`net.ple.vine`)

Revives the unmodified Vine 2.0.2 (2014, `co.vine.android`, version code 1400175). Vine closed in January 2017 and
`api.vineapp.com` no longer answers. The tweak answers for it with the videos that [diVine](https://divine.video) saved.

## Where things come from

| Screen | diVine (`https://api.divine.video/api/`) |
| --- | --- |
| Home, nobody followed yet | `v2/videos?platform=vine&classic=true`, the videos with the most loops |
| Home, with follows | `v2/videos/by-authors` |
| Popular now, On the rise | `v2/videos?platform=vine&sort=popular` and `sort=watching` |
| Channels | `v2/videos?platform=vine&category=` (see `Explore.CHANNELS`) |
| Tag page | `v2/search?type=video&q=#tag`. Never `tag=` together with `platform=`: their server then fails after 30 seconds |
| Profile, comments, likes | `users/<key>`, `v2/users/<key>/videos`, `v2/videos/<id>/comments`, `videos/<id>/likers` |
| Search for people | `v2/search/profiles`. It knows no number of followers, so the makers of the most watched videos go first |

The API is public and its guide (`https://api.divine.video/llms.txt`) invites other apps to use it. Answers are kept for
five minutes, and only what the app asks for is fetched.

## Details the app insists on

- **Numbers.** Vine's ids are 64-bit numbers, diVine's are 256-bit. `Ids` gives an old post its real Vine number (the
  short id in the link is that number in base 49) and hands out numbers for the rest.
- **Certificate.** Vine accepts only its own server's certificate. With root, `Certificates` writes `return-void` over the
  check in the optimised copy of the code in `/data/dalvik-cache`. The APK stays as it is. Turning the tweak off puts the
  two bytes back.
- **Explore** is a web page (`https://vine.co/explore/android/v3`) whose links start with `vine://`. Gecko WebView leaves
  this app alone, because Gecko runs as another app and would open the real vine.co.
- **Likes** appear only if the answer names somebody who liked the video.
- **Tags after an emoji.** The app puts the end of the link one letter too early when the tag ends the text, so such a text
  gets a space at the end.
- Videos and pictures go through `http://api.vineapp.com/ple/`, because Android 4 cannot open diVine's https links.

## Account

Any e-mail address and any password. Neither is sent anywhere. The part before the @ becomes the name. Likes, revines
and follows stay on the phone (`Me`).
