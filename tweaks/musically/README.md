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

## What does not work

- Uploading, posting comments, messages, notifications and fans.
- User search finds exact user names only; TikTok's own search needs a signed-in visitor.
- Song search (`api.zhiliaoapp.com`) is not answered.
- The leaderboard says "hearts last week"; the number is the likes of one video from the explore list.
