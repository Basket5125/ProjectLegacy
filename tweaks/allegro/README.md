# Allegro Revival (`net.ple.allegro`)

Revives the original Allegro 4.0.1 app (`pl.allegro`, 2015) for browsing. The APK is not changed.

## How it works

The app talks only to `https://api.natelefon.pl/` (Allegro's old mobile API, Retrofit + Gson). That host no
longer resolves. The tweak intercepts it (`handle` mode) and answers every call itself:

| Old call | Answer |
|---|---|
| `GET /v1/oauth/token` | local token (the app's own client id is not used) |
| `GET /v1/updates/status` | `LATEST` (no forced update) |
| `GET /v1/allegro/categories?parentCategory=` | `GET api.allegro.pl/sale/categories?parent.id=` |
| `POST /v2/allegro/offers` (search, category, seller's offers) | `GET api.allegro.pl/offers/listing` (phrase, category, seller, offset/limit, sort, search in descriptions / closed) |
| `GET /v1/allegro/offers/{id}` | offer from the last listings (or a listing search by the offer number) + category path from `/sale/categories/{id}` |
| `GET /v1/allegro/users/{id}` | `GET api.allegro.pl/users/{id}/ratings-summary` |
| `/ple-img/<size>/...` (http) | picture from `a.allegroimg.com` (TLS 1.2 only, so the old phone gets it over plain http from the tweak) |
| login, buying, bidding, watching, messages, payments | old-style error with a Polish message (`code` 9000, `userMessage`) |
| everything else (deals, showcases, bargains, suggestions, recommendations, comments, push) | empty answer shaped like the old model |

The old offer parser (`pl.allegro.api.f`) calls `getAsX()` on `id, name, secondsLeft, endingTime, buyNow, auction,
allegroStandard, condition, freeShipping, freeReturn` (and `views, gallery, attributes, categories.breadcrumbs` for
details); a missing one crashes the app, so every translated offer carries all of them. Error bodies are read as
`AllegroApiException` (`error`, `code`, `userMessage`).

## Backends

Setting **Backend**: `auto` (default: edge when a browser cookie is known, otherwise the API when Client ID and Secret
are set, otherwise edge, which asks for verification), `edge` or `api`.

### Edge (`edge.allegro.pl`, no keys)

The API of today's Allegro app (9.98). Search, category listing and category paths use its GraphQL listing
(`POST /graphql/listing`, `listingV2(request: ListingRequestInputV2!)`, fields are a subset of the app's own
`listingPage` query); answers are rewritten to the public API's shapes and then to the old model. Offer details come
from the cached listing item (or a search by the offer number). No seller ratings.

Edge is protected by DataDome. **The tweak never solves, forges or bypasses the check.** It sends the `datadome`
cookie of a browser where *the user himself* passed Allegro's check, with that browser's User-Agent:

1. Without a cookie, or when edge answers with a DataDome check (`403`, `{"url":"https://geo.captcha-delivery.com/
   captcha/..."}`), the old app shows "Allegro wymaga weryfikacji — otwórz powiadomienie PLE" and PLE posts a
   notification (at most one every 10 minutes).
2. Tapping it opens <https://allegro.pl/> in the phone's browser. Pass the check there.
3. `allegro.pl` and `www.allegro.pl` are declared as `passthrough`: the browser talks to the real server, and the
   tweak only looks at the headers (ADR-0017). The `datadome` cookie of a non-403 answer (`Set-Cookie`, or else the
   `Cookie` the browser sent: DataDome's page script sets it, so it shows up from the second page load) is stored
   with the request's User-Agent; the log shows
   `datadome cookie captured from allegro.pl: abcd…wxyz (N chars), browser UA stored (N chars)`.
   Use Chrome or the stock browser: Firefox has its own certificate store and does not trust PLE's CA.
4. Retry the search. Fresh `datadome`/`wdctx` cookies from edge replace the stored ones, as in a browser.

Fallback: paste the cookie (**DataDome cookie**, value or whole `Cookie` header) and the same browser's
**Browser User-Agent** in the settings, e.g. from a desktop browser's developer tools. A captured cookie wins over the
pasted one. Edge may still refuse a browser cookie (it is bound to that browser); the tweak then keeps asking.

### API (`api.allegro.pl`, developer keys)

Today's public API needs an application token. Register a free application at
<https://apps.developer.allegro.pl/> with your Allegro account and paste its **Client ID** and **Client Secret** in
the tweak settings. The tweak gets a `client_credentials` token from `allegro.pl/auth/oauth/token` and keeps it in
memory.

## Limits

- Neither backend gives other sellers' offer descriptions: the offer shows the title and a link to
  `allegro.pl/oferta/<id>`. The gallery holds the listing's pictures.
- `/offers/listing` may be restricted for new applications by Allegro; the tweak then shows "access denied".
- Edge listing items carry no auction data the tweak asks for: every offer shows as "Kup teraz".
- No sign-in: today's Allegro does not accept passwords from old apps.
