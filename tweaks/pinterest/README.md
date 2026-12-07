# pinterest (net.ple.pinterest)

Revives the old Pinterest Android app (tested: 3.2.1, versionCode 321, 2014) without modifying it.

## Why it is mostly a proxy

The old app talks to `https://api.pinterest.com/v3/`, and Pinterest still serves that API: today's app (14.x) uses
the same v3 endpoints, the same client id (`1431602`) and the same request signature (HMAC-SHA256 `oauth_signature`
over method, URL and sorted parameters, with `client_id` and `timestamp`). The old app also asks for the exact
fields it parses (`fields=` / `add_fields=`), so the JSON shapes still match. These things broke:

| Problem | Fix in the tweak |
|---|---|
| The old phone cannot reach the API reliably (TLS) | PLE terminates TLS locally; the tweak forwards with the engine's modern client |
| The server now wants every call without an access token signed; the 2014 app signs only sign-in calls | Every forwarded call is re-signed (`Signer`); the app's own signature parameters are dropped |
| `batch/` answers are keyed `GET:/v3/x/`; the old app reads `GET:v3/x/` and crashes (NPE in `UserFragment.handleBatch`) | The tweak runs the batch sub-requests itself, in parallel, and answers under both keys (`Batch`) |
| Image links are `https://i.pinimg.com/...` | Rewritten to `http://` (setting `images_http`, default on). Pinterest's CDN still serves plain HTTP |
| The update check (`passets-cdn.pinterest.com/status/android_status.json`) shows an "update now" banner | Answered with "no update" |

The tweak connects only to `api.pinterest.com`. Unmatched paths on that host (outside `/v3/`) pass through.

## Signing in

The old app opens on a sign-in wall and has no signed-out browsing.

- **Guest mode.** Sign in with the user name `guest` and any password. The app gets the token `ple-guest`. Calls with
  that token are forwarded without a token. The home feed becomes a category feed (setting `guest_feed`, default
  `home_decor`). The account's own lists (boards, likes, notifications) are empty. Pins, likes, comments and follows
  get a "Guest mode" dialog (code 8). The tweak never returns the error codes that make the app sign out (2, 3, 4,
  81), and drops guided-search parameters (`term_meta[]`, `add_refine[]`) that need an account.
- **A real account.** E-mail and password go to Pinterest's `login/` unchanged; the tweak never logs them. Today's
  app sends a reCAPTCHA token with password sign-ins. Whether the server still accepts a sign-in without one is
  untested. A failed sign-in shows Pinterest's message with a hint about guest mode.
- **Access token.** If the password sign-in is refused, paste a v3 access token into the `access_token` setting.
  Any sign-in in the old app then uses it. Facebook, Twitter and Google sign-in are not supported.

## Settings

| Key | Meaning |
|---|---|
| `images_http` | rewrite `https://*.pinimg.com` links to `http://` (default on) |
| `guest_feed` | category used as the guest home feed (today the category feeds act like a search for the name) |
| `access_token` | optional v3 access token (secret) |

## Verified on a Galaxy S4 (Android 4.4.2), guest mode

Home feed with pagination, pin details, related pins, user profiles with boards, boards, the category list and
category feeds, and search. A like attempt shows the guest-mode dialog.

## Build

```
./gradlew :tweaks:pinterest:check
ple build tweaks/pinterest
ple pack  tweaks/pinterest --key <key>
```
