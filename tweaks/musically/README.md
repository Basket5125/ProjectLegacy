# musical.ly Revival (`net.ple.musically`)

Revives the unmodified musical.ly 1.1.2 (September 2015, minSdk 18). Its servers are gone, so the tweak answers
the whole API at `http://www.musical.ly/rest/` itself, with public videos from today's TikTok website.

## How it works

- No TikTok account and no request signatures. One visit to `/explore` gives the two cookies the rest needs:
  `ttwid` (lists) and `tt_chain_token` (video files).
- Sources:

  | Screen | TikTok page |
  | --- | --- |
  | Home, popular now, featured musers, leaderboard, banner | `/api/explore/item_list/` |
  | Creator's videos, tag page | `/embed/@user`, `/embed/tag/x` (about 10 videos, no paging) |
  | Profile, video details | `/@user`, `/@/video/<id>` (JSON inside the page) |
  | Home, with a session cookie | `/api/following/item_list/` |
  | Home, "For You" setting | `/api/recommend/item_list/` |
  | Comments | `/api/comment/list/` |

- `Translate` turns TikTok's JSON into the app's DTOs. User numbers are a hash of the user name. The app downloads
  a whole video before it plays, so the smallest H.264 file is used, and videos over 90 seconds, photo posts and
  videos without H.264 are left out.
- Videos and pictures go through `http://www.musical.ly/ple/`, because the old phone cannot open TikTok's https
  links. This route accepts only TikTok's and Apple's media hosts (`Media.allowed`).
- The home feed starts with creators the user follows, then continues with explore.

## Sign-in

Any user name and any password. The password is not read or sent anywhere. The name, likes and follows stay in the
tweak's storage on the phone.

The optional **session cookie** setting puts new videos from the accounts the user follows on TikTok into the home
feed. It also makes the user's own profile show their TikTok picture, counters and newest videos (public accounts only).
The cookie goes out only with `/api/following/item_list/`, `/api/recommend/item_list/`,
`/api/notice/multi/` and `/passport/web/account/info/`; likes and follows made in the app do not reach TikTok. When TikTok refuses the cookie, the tweak logs a warning and home shows the explore list.

With the cookie the messages page shows the newest TikTok notifications: likes, comments, replies and new followers.
TikTok's other kinds (suggestions and the like) are left out, and nothing is marked as read on TikTok.

The **home feed** setting picks Following (default) or For You. The For You list answers with nothing unless the request
has the `X-Bogus` and `X-Gnarly` fields, but does not check what is in them (December 2026), so the tweak sends
placeholders. When that stops working, home falls back to Following and then to explore.

The links in both lists only work with the session cookie. The video servers do not get it, so each of these
videos is looked up on its own page when it plays.

## What does not work

- Choosing a video quality: TikTok offers one H.264 file per video (576p). Everything else is H.265, which phones of
  that time cannot play.
- Lists of TikTok followers and followed accounts: only follows made in the app are listed.
- Uploading, posting comments and fans. The app has no private messages; its messages page is a list of notifications.
- User search finds exact user names only; TikTok's own search needs a signed-in visitor.
- Song search (`api.zhiliaoapp.com`) is not answered.
- The leaderboard says "hearts last week"; the number is the likes of one video from the explore list.
