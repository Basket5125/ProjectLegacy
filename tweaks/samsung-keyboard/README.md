# Samsung Keyboard: languages (`net.ple.samsung-keyboard`)

The Samsung keyboard of Android 4.x (`com.sec.android.inputmethod`) corrects words with the SwiftKey SDK. It downloads
its list of languages and the language packs over plain HTTP. The server still exists, but the list is gone (404), so
only the preinstalled languages are left. This tweak answers in its place with 25 packs made from the word lists of the
Android Open Source Project. It needs no root and no certificate.

## Addresses found in the keyboard

| Engine | List |
|---|---|
| 1.4 (Galaxy S4, Android 4.4.2) | `http://skslm.swiftkey.net/samsung/downloads/v1.2/languagePacks.json`, Canada: `v1.2-CA` |
| 1.3 | `http://touchtype-fluency.com/samsung/downloads/languagePacks-Samsung-v1.1.json`, Canada: `-CA-v1.1` |
| 1.2 | `http://www.touchtype-fluency.com/samsung/downloads/languagePacks-Samsung-v1.0.json` |

Only engine 1.4 was tested. The other two are served the same packs.

## The list

A JSON array of `language`, `country`, `name`, `default-layout`, `archive` (absolute URL), `sha1` (of the zip), `beta`
and `version`. The keyboard keeps the `ETag` and asks with `If-None-Match`.

It offers an update when the server's `version` is higher than its own. Samsung's packs start at 0, so the tweak sends
`-100`: missing languages appear and the packs on the phone stay. The setting "Also replace languages already on the
phone" sends 1000 instead. It is also the way out for a phone that remembers the old list and tries to download from
the old addresses.

## A pack

A zip with `.config` (models, tags, version), `charactermap.json` (which accented letters a plain key may mean),
`punctuation*.json`, `ime.json` and the models.

### Model file (`.lm3`)

Little endian. A chunk is `tag, u32 length, u32 header length, header (protobuf), tag, payload, tag`; the length counts
everything after itself. Tags have 4 bytes.

- `flue`: the file. Its payload is one `voca` and one `smap` chunk.
- `voca`: `u32 n, n bytes` with all words joined, then `u32 count, count × u8` word lengths in UTF-8 bytes. Word 0 is
  empty. In some original files a word starts with `ff` and a 16-bit number (compression); packs work without it.
- `smap`: a trie of word sequences with three levels. Each level is
  `u32 n, n × u16` word ids, `u32 n, n × u8` probabilities, `u32 n, n × u16` child ends, `u32 k, k × u32` indexes at
  which the 16-bit child end overflows. The children of entry `i` are the entries `end[i-1]+1 … end[i]` of the next
  level. Entry 0 is unused. The last level has one child end.
- A probability byte `v` means `exp(-v / 10)`. The single words of an original file add up to 1.00.

AOSP frequencies are logarithmic as well. `v = 190 - 0.72 f` was fitted to the words that the lists share with Samsung's
Polish and English packs.

## Limits

- The AOSP lists have no word pairs, so the packs complete and correct words, but the next word is suggested only from
  what the keyboard has learned from the user.
- 130,000 words per language (two models of 65,000, because word ids have 16 bits).

## Building

The packs are generated and not kept in git:

```sh
python3 tools/build_packs.py ~/.cache/ple-aosp-wordlists   # writes assets/, about 20 MB
ple build . && ple pack . --key <key>
```

The word lists are © The Android Open Source Project, Apache License 2.0. Every pack contains a `NOTICE`.
