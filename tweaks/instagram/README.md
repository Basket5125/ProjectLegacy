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
- Renamed calls: `feed/timeline/` (GET) to POST `feed/timeline/`; `feed/popular/` to `discover/topical_explore/`;
  `feed/tag/{tag}/` to POST `tags/{tag}/sections/` (the page number travels in `next_max_id` as `<max_id>~<page>`).
- Local answers: `qe/`, `si/`, `megaphone/`, `push/`, `filters/` (ok); `direct_share/`, `news`, uploads,
  suggestions (empty). HTML, 404 and 5xx answers become an empty list instead of a crash.

## Fewer calls

- `Cache` keeps answers in memory (up to 3 MB): home feed 2 minutes, comments 3, posts, profile grids and explore 10,
  users, follows and later pages of lists 30, search and tags 60. Two equal calls at once become one. A like, comment
  or follow drops the answers it changes.
- `Pause`: when Instagram answers 429, `feedback_required`, `rate_limit` or "wait a few minutes", the tweak sends nothing
  for 10 minutes, doubled each time up to 6 hours. During a pause, or without a connection, answers up to a day old are
  shown. Signing in is not held back.
- New pages of the home feed still cost one call each: scrolling for days can still draw a limit.

## Sign-in

`accounts/login/` answers `needs_upgrade` ("Your version of Instagram is out of date") for every app version
(checked with 457 and 269; today's app signs in through a Bloks flow). The tweak still sends the password there
(as `#PWD_INSTAGRAM:4`, RSA + AES-GCM built from AES/ECB, see `PasswordCrypto`) and shows a message pointing to
the **session cookie** setting: sign in on instagram.com in a browser, copy the `sessionid` cookie, paste it into
the tweak's settings, then sign in in the old app with the user name and any password.
Two-factor and challenge answers get their own message.
