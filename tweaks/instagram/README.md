# Instagram Revival (`net.ple.instagram`)

Revives the unmodified Instagram 6.11.1 (2014, minSdk 9). Intercepts only `i.instagram.com/api/v1/` (http and
https; the old app uses http for most calls unless its "ssl_everywhere" pref is set) and talks only to
`https://i.instagram.com/api/v1/`.

## How it works

- Every call is forwarded with today's app headers (`User-Agent: Instagram 457.0.0.55.73 Android (...)`,
  `X-IG-App-ID: 567067343352427`, device ids kept in tweak storage, `X-MID`).
- The session lives in the app's own cookies (`sessionid`, `ds_user_id`); the tweak turns them into
  `Authorization: Bearer IGT:2:<base64 {"ds_user_id","sessionid"}>` and writes refreshed tokens
  (`ig-set-authorization`) back as cookies.
- Old `signed_body=<hmac>.<json>` bodies are re-wrapped as `signed_body=SIGNATURE.<json>`.
- Responses: 6.11.1 already parses `image_versions2.candidates` and `video_versions`, so items mostly pass. The
  tweak turns carousels (`media_type` 8) into their first item, drops ads and any other media type (the old enum
  only knows 1 and 2), maps `preview_comments` to `comments`, and flattens `feed_items[].media_or_ad` to `items`.
- Renamed calls: `feed/timeline/` (GET) to POST `feed/timeline/`; `feed/popular/` (7.x: `discover/popular/`) to `discover/topical_explore/`;
  `feed/tag/{tag}/` to POST `tags/{tag}/sections/` (the page number travels in `next_max_id` as `<max_id>~<page>`).
- Activity tab: `news/inbox/`, where every story gets one of the four row kinds of 2014 (`Activity`), because the app
  crashes on unknown kinds. Announcements without a picture are left out. Nothing is marked as seen on Instagram.
- Direct messages (`Direct`, app versions with `direct_v2`, tested against 7.5.2): the home feed carries
  `is_direct_v2_enabled`, which switches the app to its newer Direct. Inbox, requests and threads are read from
  `direct_v2/`; shared posts and reels become the app's own kind of shared post, made
  from the preview in the message and completed by one `media/infos/` call per opened chat (`Posts`), so reels play; other kinds it does not know become a short text. Texts, hearts, posts and profiles
  can be sent (`broadcast/`); the message number is made from the app's own, so a second try is not a second message.
  Photos, videos and other changes are refused, and read marks stay on the phone. End-to-end encrypted chats are not in this API.
- Local answers: `qe/`, `si/`, `megaphone/`, `push/`, `filters/` (ok); `direct_share/`, `news/` (what friends do; Instagram dropped it in 2019), uploads,
  suggestions (empty). HTML, 404 and 5xx answers become an empty list instead of a crash. For Direct they become an error, because there the empty list is the crash.

## Fewer calls, and an account that stays usable

- `Cache` keeps answers in memory (up to 3 MB): chats half a minute, home feed 2 minutes, comments 3, explore 5, posts
  and profile grids 10, users, follows and later pages of lists 30, search and tags 60. Two equal calls at once become
  one. A like, comment or follow drops the answers it changes.
- `Limit` (setting **limit calls**, on by default): after a burst of 10 about one call in 1.2 seconds, at most 300 an hour
  and 2000 a day; 50 likes, follows and comments and 100 messages an hour. Instagram does not publish its limits, so
  the numbers are a careful guess.
- `Pause`: when Instagram answers 429, `feedback_required`, `rate_limit`, "wait a few minutes" or asks to confirm the
  account, the tweak sends nothing for 10 minutes (or as long as Instagram says), doubled each time up to 6 hours.
- During a pause, at the limit or without a connection, answers up to a day old are shown. Signing in is not held back.
- This lowers the risk of a limited account. It does not remove it: the app is still not Instagram's own.

## New posts first

`Seen` remembers the last 800 posts shown in the home feed and in explore. They are left out of later pages, and
the newest of them are named to Instagram (`seen_posts`). Refreshes are sent as refreshes, not as a first start. When a
page has fewer than 4 new posts, older ones fill it up, because a short page makes the app ask for the next at once.

Most of today's home feed is suggested posts (`explore_story`); `suggested_posts` turns them off. Ads never pass.

`Slim` cuts every post down to the fields the old parsers read and to four picture sizes.

## Sign-in

`accounts/login/` answers `needs_upgrade` ("Your version of Instagram is out of date") for every app version
(checked with 457 and 269; today's app signs in through a Bloks flow). The tweak still sends the password there
(as `#PWD_INSTAGRAM:4`, RSA + AES-GCM built from AES/ECB, see `PasswordCrypto`) and shows a message pointing to
the **Instagram account** setting. Its button opens instagram.com in PLE (`WebLoginActivity`, PLE 0.1.7), which puts the
`sessionid` cookie into `session_cookie`. Without a current WebView the cookie can be pasted there. Then sign in in the
old app with the user name and any password.
Two-factor and challenge answers get their own message.
