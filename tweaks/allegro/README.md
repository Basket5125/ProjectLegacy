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

## Setup

Today's public API needs an application token. Register a free application at
<https://apps.developer.allegro.pl/> with your Allegro account and paste its **Client ID** and **Client Secret** in
the tweak settings. The tweak gets a `client_credentials` token from `allegro.pl/auth/oauth/token` and keeps it in
memory. Without the keys the app starts and shows its home screen, but search and categories stay empty.

## Limits

- The public API does not give an app token other sellers' offer descriptions: the offer shows the title and a link to
  `allegro.pl/oferta/<id>`. The gallery holds the listing's pictures.
- `/offers/listing` may be restricted for new applications by Allegro; the tweak then shows "access denied".
- Today's mobile API (`edge.allegro.pl`) is behind bot protection and is not used.
- No sign-in: today's Allegro does not accept passwords from old apps.
