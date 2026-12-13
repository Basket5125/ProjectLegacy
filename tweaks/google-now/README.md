# google-now (net.ple.google-now)

Brings Google Now cards back to the old Google Search app (3.x; tested with 3.1.24 on Android 4.4). The app is not
modified. PLE answers the retired Now backend, `POST https://android.googleapis.com/tg/fe/request`, and nothing from
that endpoint goes to Google. The cards are built from free public sources.

## Protocol

Requests and responses are protobuf (the app's `com.google.geo.sidekick.Sidekick$*` classes, protobuf-micro, field
names readable in the APK). `Pb` is a minimal encoder and decoder. The tweak answers these parts of `RequestPayload`:

| Request field | Answer |
|---|---|
| 9 configurationQuery, 14 fetchConfigurationQuery | `Configuration`: opted in, predictive UI enabled, locale allowed, metric units |
| 10 entryQuery | `EntryResponse` with an `EntryTree` of cards, expiring after 30 minutes |
| 11 actionsQuery | records "Customize" answers (`answeredTrainingQuestion`) |
| 25 trainingModeDataQuery, 26 trainingModeClosetQuery | question strings, templates and groups for "Customize Google Now" |

Entry queries with `entryTypeRestrict` (notification and widget requests) get an empty tree, so cards do not turn into
status bar notifications. Queries with `constraintLevel=1` are "More" requests: the app appends their result, so only
the extra news items are returned.

## Cards

| Card | Source | Notes |
|---|---|---|
| Weather | Open-Meteo forecast, BigDataCloud reverse geocoding | see "Location" below |
| News | Google News RSS | 4 items, "More" shows up to 12; entry type 24 is required by the app |
| Football scores | Wikidata + TheSportsDB (local clubs), ESPN scoreboard API (leagues) | local clubs: last result (up to 5 days back) and next match (up to 10 days ahead) of the best known clubs within 15 km; leagues: matches from 36 h back to 36 h ahead |
| Stock quotes | Yahoo Finance chart API and predefined screeners | the `stocks` watchlist, then `stock_movers` random picks among the 16 biggest of today's US gainers and losers |
| Exchange rates | NBP table A | priced in `home_currency`; with no `currencies` list, a random pick from 20 currencies on every refresh |
| Photo spots | Wikipedia geosearch (pl/en) | articles with a photo within 1.5 km, up to 8 |

Local clubs: a Wikidata SPARQL query lists football clubs whose stadium (P115) or seat (P159) lies within 15 km,
ordered by the number of Wikipedia articles; women's and reserve sides and small clubs next to a big one are dropped.
TheSportsDB (free key `123`) maps each name to a team and gives its last and next event. Club lists are cached for a
week per 0.1° square, team ids for 30 days.

## Location

The first available of: the newest position in the request's sensor signals; the phone's last known location
(feature `phone-location`, root: parsed from `dumpsys location`, GPS before network; Android 2.3 and 4.x formats);
the `city` setting (Open-Meteo geocoding); the last position seen, rounded to about 1 km. Positions are never logged.

Every card carries a yes/no training question, so the three-dot menu on the card works. "Customize Google Now" groups
the questions like the 2014 screen: Sports, Stocks, Places (weather, photo spots), Everything else (news, exchange
rates). A "No" answer hides that card type. Upstream results are cached for 15 minutes.

Android 4.4 does not trust some image hosts (for example `a.espncdn.com`). Team logos and photos are therefore served
through `https://android.googleapis.com/tg/ple/img?u=…`. That route only fetches from `a.espncdn.com`,
`upload.wikimedia.org`, `thumb.wikimedia.org`, `r2.thesportsdb.com` and `www.thesportsdb.com`.

## Opt-in ("Unlock Google Now", needs root)

The app decides locally whether Now may run (`NowOptInSettingsImpl.userCanRunNow`). Current Google Play services
report the retired Location Reporting as not allowed, so an account that never opted in is refused before any request
is made. The `now-opt-in` feature reads `app_shared_prefs/StartupSettings.bin` with root and adds
`opted_in_version_<account>` = 1 for the accounts listed there. If the file changes, it stops the app and writes the
file back. It remembers which keys it added and removes only those when the feature or the tweak is turned off.
Account names are never logged.

If cards do not refresh after an incompatible change, clear the app's card cache (`files/entry_provider`).

## Settings

| Key | Meaning |
|---|---|
| `city` | city used when there is no location from the app or the phone |
| `news_enabled` | news cards on or off |
| `home_currency` | currency the rates are shown in, default `PLN` |
| `currencies` | fixed currency codes; empty (default) = random ones |
| `currency_count` | how many random currencies, default 2 |
| `stocks` | watchlist of Yahoo symbols, empty by default |
| `stock_movers` | how many of today's movers, default 4 |
| `sports_local` | local clubs on or off, default on |
| `sports_leagues` | ESPN league codes, default `eng.1,uefa.champions` |
| `sports_teams` | optional team-name filter for the leagues |

## Not done yet

Adding a team or stock from "Customize" (entity search), Home/Work places and commute cards, TV and video cards,
voice actions.
