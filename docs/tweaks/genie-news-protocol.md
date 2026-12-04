# Google News & Weather 1.3.x ("Genie") — wire protocol

Reverse-engineered from `com.google.android.apps.genie.geniewidget` 1.3.11 (minSdk 8) for the
`net.ple.genie-news` tweak. No Google Play services, no TLS, no signing or encryption of payloads.

## Endpoints (`GConfig`, production backend)

| What | Request | Answer |
|---|---|---|
| Dashboard refresh (news + weather) | `POST http://www.google.com/m/appreq`, body = MASF macro request, `Content-Type: application/binary` | MASF macro response, `Content-Type` **must be exactly** `application/binary` (`MobileServiceMux.handleMacroResponse`) |
| Topic list (settings) | `GET http://www.google.com/m/gne/newsTopics?hl=<Locale>` | plain text, one `id,Name` per line (`DataService.requestTopicList`) |

## MASF framing (`com.google.android.news.masf`)

Big-endian (`DataOutputStream`); strings are Java modified UTF-8 (`writeUTF`: u16 length + bytes).

Request (`HeaderRequest` + `PlainRequest`s):

```
u16  version = 2
u8   0
utf  clientVersion        e.g. "newswidget,0.0.0,android,web,en_US"
i64  cookie               from service g:c (0 until obtained)
utf  acceptEncodings      "g"
repeated block:
  i32  bodyLength
  u8   0
  u16  blockType          0x0100 = plain request (others: skip bodyLength bytes)
  body:
    u16 requestId
    utf serviceUri        "g:gne/r" (refresh), "g:gne/l" (click log), "g:c" (cookie)
    u16 serviceVersion
    i32 payloadLength
    payload               protobuf (GENIE_REQUEST for g:gne/r)
```

Response (`ProtocolReader`, `PlainResponse`, `EncodedPayload`):

```
u16  version = 2
repeated block:
  i32  bodyLength
  u16  blockType          0x8100 = plain response (0x8101 multipart, unused here)
  body:
    u16 requestId         must match the request
    u16 status            200 ok; 550 = retry later; others = failure
    utf encoding          "n" (none) or "g" (gzip); comma-separated chain
    i32 payloadLength
    payload
```

`g:c` (cookie) expects an 8-byte big-endian long payload.

## Protobufs (`GenieServiceMessageTypes`, standard protobuf wire format)

The app uses Google's J2ME `ProtoBuf`; the encoding is standard. Our encoder's output was compared byte-for-byte
with the app's own `ProtoBuf.toByteArray()` for a news entry.

GENIE_REQUEST (fields the app sets, `GenieProtoCodec.createGenieRequestProto`):

| Tag | Type | Meaning |
|---|---|---|
| 45 | int64 | always 30000 |
| 33 | text | locale with `-`, e.g. `pl-PL` |
| 32 | text | country, e.g. `PL` |
| 6 | CONFIG | one bool per wanted entry type (15 news, 16 weather); default filter is {14, 4, 8} |
| 44 | NEWS_CONFIG | 1 repeated topic ids, 2 repeated custom topics, 3 int count (10) — sent only if type 15 requested |
| 1 | LOCATION | 1 lat (double), 2 lon (double) |
| 43 | WEATHER_CONFIG | 6 text: user-entered city ("fake location") |
| 7 | text | category restrict |
| 4 | text | session cookie |

GENIE_RESPONSE: 1 repeated GENIE_ENTRY (also 2 EVENT_ID, 3/5 int32, 6 CLIENT_SEARCH_PRIORITY — not needed).

GENIE_ENTRY: 1 int32 type (**15 = news, 16 = weather**, required), 15 NEWS_STORY, 16 WEATHER_FORECAST.

NEWS_STORY (`parseNews`): 1 title, 2 link URL, 4 guid, 6 int64 time **in ms**, 7 topic id, 8 category name,
9 snippet, 10 thumbnail URL (optional; images are fetched separately), 11 source name.

WEATHER_FORECAST (`parseWeather`): 1 city, 2 current WEATHER_CONDITION, 3 repeated daily, 4 repeated hourly.

WEATHER_CONDITION (`buildCondition`): 1 int64 start ms (required), 14 int64 end ms (**required in practice**: read with
`getLong(14)` without `has()`; a missing value throws an NPE that the MASF listener thread swallows, so the app gets
neither success nor failure — empty Weather tab and a never-closing "Searching…" dialog), 2 point in time, 3 description,
4 icon URL, 6 temp, 7 high, 8 low (int32 °C; missing = -999), 9 wind (kph as a number string), 10 humidity,
12 sunrise, 13 sunset (`H:MM` — **must be present on the current condition**, `CurveView` parses them without a null
check), 15 precipitation probability (%).

Icon URLs are not downloaded: the app takes the last path segment, strips `.png`, replaces `SIZE` with
`xl`/`l`/`m`/`s` and looks up its own drawable, e.g. `.../ic_weather_sunny_SIZE.png` → `ic_weather_sunny_xl`.
Available names: sunny, clear_night, partly_cloudy, cloudy, fog, mist, chance_of_rain, rain, heavy_rain,
icy_sleet, snow, flurries, snow_rain, chance_snow, chance_storm, thunderstorm, windy, unknown (with `ic_weather_`).

## Topic ids

Classic Google News section ids, mapped by the tweak to today's RSS sections:
`h` top stories, `w` WORLD, `n` NATION, `b` BUSINESS, `tc` TECHNOLOGY, `e` ENTERTAINMENT, `s` SPORTS,
`snc` SCIENCE, `m` HEALTH. Custom topics become `news.google.com/rss/search?q=...`.

## Tooling used

`apktool d` for resources/smali, jadx 1.5.7 for readable Java, and a small smali scanner that turns the
`ProtoBufType.addElement(optionsAndType, tag, data)` calls into a schema (label = high byte: 1 required,
2 optional, 4 repeated; type = low byte: 0x15 int32, 0x13 int64, 0x18 bool, 0x1b message, 0x1c text, 0x11 double).
Note: jadx's decompilation of `ProtoBuf.parse` is wrong (drops nested fields) — don't use it to validate payloads.
