#!/usr/bin/env python3
"""Builds SwiftKey language packs for the old Samsung keyboard from the AOSP LatinIME word lists.

    python3 tools/build_packs.py <cache dir>

Downloads <locale>_wordlist.combined.gz (Apache-2.0) from android.googlesource.com into the cache directory and writes
assets/packs/<id>.zip and assets/packs.tsv. The output is reproducible: the same word lists give the same bytes.

The model format ("Fluency language model file") is described in ../README.md.
"""
import base64
import gzip
import hashlib
import io
import json
import math
import os
import re
import struct
import sys
import unicodedata
import urllib.request
import zipfile

SOURCE = ("https://android.googlesource.com/platform/packages/inputmethods/LatinIME/"
          "+/refs/heads/main/dictionaries/%s_wordlist.combined.gz?format=TEXT")
HERE = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))

# AOSP list, pack language, pack country, name in the keyboard's settings, English tag, default layout
PACKS = [
    ("cs", "cs", "CZ", "Čeština", "czech", "qwertz"),
    ("da", "da", "DK", "Dansk", "danish", "qwerty"),
    ("de", "de", "DE", "Deutsch", "german", "qwertz"),
    ("el", "el", "GR", "Ελληνικά", "greek", "qwerty"),
    ("en_GB", "en", "GB", "English (UK)", "english", "qwerty"),
    ("en_US", "en", "US", "English (US)", "english", "qwerty"),
    ("es", "es", "ES", "Español", "spanish", "qwerty"),
    ("fi", "fi", "FI", "Suomi", "finnish", "qwerty"),
    ("fr", "fr", "FR", "Français", "french", "azerty"),
    ("hr", "hr", "HR", "Hrvatski", "croatian", "qwertz"),
    ("it", "it", "IT", "Italiano", "italian", "qwerty"),
    ("iw", "he", "IL", "עברית", "hebrew", "qwerty"),
    ("lt", "lt", "LT", "Lietuvių", "lithuanian", "qwerty"),
    ("lv", "lv", "LV", "Latviešu", "latvian", "qwerty"),
    ("nb", "nb", "NO", "Norsk bokmål", "norwegian", "qwerty"),
    ("nl", "nl", "NL", "Nederlands", "dutch", "qwerty"),
    ("pl", "pl", "PL", "Polski", "polish", "qwerty"),
    ("pt_BR", "pt", "BR", "Português (Brasil)", "portuguese", "qwerty"),
    ("pt_PT", "pt", "PT", "Português (Portugal)", "portuguese", "qwerty"),
    ("ro", "ro", "RO", "Română", "romanian", "qwerty"),
    ("ru", "ru", "RU", "Русский", "russian", "qwerty"),
    ("sl", "sl", "SI", "Slovenščina", "slovenian", "qwertz"),
    ("sr", "sr", "RS", "Српски", "serbian", "qwerty"),
    ("sv", "sv", "SE", "Svenska", "swedish", "qwerty"),
    ("tr", "tr", "TR", "Türkçe", "turkish", "qwerty"),
]

MODEL_WORDS = 65000      # word ids are 16-bit, id 0 is reserved
MODELS = 2               # models per pack: the 130,000 most frequent words
RARE = 200               # quantised probability of words that must be known but never suggested first
FIRST_OFFENSIVE = 255    # as RARE, for words AOSP marks as offensive
# Letters without a canonical decomposition, and the key they are typed with.
BASE = {"ł": "l", "ø": "o", "đ": "d", "ß": "s", "æ": "a", "œ": "o", "ı": "i", "ð": "d", "ъ": "ь"}


def word_list(name, cache):
    path = os.path.join(cache, name + ".gz")
    if not os.path.exists(path):
        with urllib.request.urlopen(SOURCE % name, timeout=60) as r:
            data = base64.b64decode(r.read())
        gzip.decompress(data)
        with open(path, "wb") as f:
            f.write(data)
    best = {}
    date = 0
    with gzip.open(path, "rt", encoding="utf-8") as f:
        for line in f:
            if line.startswith("dictionary="):
                date = int(re.search(r"date=(\d+)", line).group(1))
                continue
            m = re.match(r" word=([^,]+),f=(\d+),(.*)", line)
            if not m or "not_a_word=true" in m.group(3):
                continue
            word = unicodedata.normalize("NFC", m.group(1))
            if " " in word or not 0 < len(word.encode("utf-8")) < 64:
                continue
            # AOSP frequencies are logarithmic; the line was fitted to the Polish and English packs Samsung shipped.
            cost = 190 - 0.72 * int(m.group(2))
            if "possibly_offensive=true" in m.group(3):
                cost = FIRST_OFFENSIVE
            elif int(m.group(2)) <= 1:
                cost = RARE
            if word not in best or cost < best[word]:
                best[word] = cost
    words = sorted(best.items(), key=lambda e: (e[1], e[0]))[:MODEL_WORDS * MODELS]
    # Probabilities are exp(-cost / 10) and must not add up to more than 1.
    total = sum(math.exp(-c / 10) for _, c in words)
    shift = max(0.0, 10 * math.log(total))
    return [(w, min(255, max(1, math.ceil(c + shift)))) for w, c in words], date


def chunk(tag, header, payload):
    body = struct.pack("<I", len(header)) + header + tag + payload + tag
    return tag + struct.pack("<I", len(body)) + body


def u16s(values):
    return struct.pack("<I%dH" % len(values), len(values), *values)


def u8s(values):
    return struct.pack("<I", len(values)) + bytes(values)


def level(ids, costs, ends):
    return u16s(ids) + u8s(costs) + u16s(ends) + struct.pack("<II", 1, 0)


def varint(n):
    out = b""
    while True:
        if n < 128:
            return out + bytes([n])
        out += bytes([n & 127 | 128])
        n >>= 7


def model(words, date):
    encoded = [w.encode("utf-8") for w, _ in words]
    text = b"".join(encoded)
    vocab = struct.pack("<I", len(text)) + text + u8s([0] + [len(w) for w in encoded])
    n = len(words) + 1
    # Three levels like the original files; the AOSP lists have no word pairs, so levels 2 and 3 hold only entry 0.
    trie = (level(range(n), [0] + [c for _, c in words], [0] * n) + level([0], [0], [0]) + level([0], [0], [0]))
    description = b"\x0a\x08MapChunk\x12\x1cDefault MapChunk description\x20\x04"
    body = (chunk(b"voca", b"\x08\x02", vocab)
            + chunk(b"smap", b"\x0a" + varint(len(description) + 4) + b"\x0a" + varint(len(description))
                    + description + b"\x10\x03", trie))
    return chunk(b"flue", b"\x0a\x1bFluency language model file\x18" + varint(date), body)


def base_of(ch):
    low = ch.lower()
    base = BASE.get(low) or unicodedata.normalize("NFD", low)[0]
    if base == low or not base.isalpha():
        return None
    return base.upper() if ch != low else base


def character_map(words):
    """Which accented letters a plain key may stand for, taken from the letters the common words use."""
    count = {}
    for word, _ in words[:40000]:
        for ch in word:
            count[ch] = count.get(ch, 0) + 1
    result = {}
    for ch in sorted(count):
        if count[ch] >= 20:
            base = base_of(ch)
            if base:
                result.setdefault(base, []).append([ch, 1.0])
    return result


def pack(words, date, language, country, name, tag, layout):
    ident = language + "_" + country
    files = {}
    models = []
    for i in range(0, len(words), MODEL_WORDS):
        file = "%s_aosp_%d.lm3" % (ident, i // MODEL_WORDS + 1)
        files[file] = model(words[i:i + MODEL_WORDS], date)
        models.append({"type": "term", "path": file})
    dump = lambda o: json.dumps(o, ensure_ascii=False, sort_keys=True).encode("utf-8")
    files["charactermap.json"] = dump({"comment": "", "charmap": character_map(words), "name": name,
                                       "variant": [language, country], "version": [0, 3], "local_name": name})
    files["punctuation-SDK1.2.json"] = dump({"version": 2, "lang": ident, "dependency": "default"})
    files["punctuation.json"] = dump({"lang": ident, "dependency": "default"})
    files["ime.json"] = dump({"default-layout": layout})
    files["NOTICE"] = (b"Word list: Android Open Source Project, packages/inputmethods/LatinIME, "
                       b"Apache License 2.0.\nConverted to a SwiftKey model by PLE.\n")
    files[".config"] = dump({"config-version": "3", "models": models,
                             "tags": [tag, language, country, "id:" + ident, "id:" + language, "name:" + name],
                             "character-map": "charactermap.json", "punctuation": "punctuation-SDK1.2.json",
                             "version": "1"})
    out = io.BytesIO()
    with zipfile.ZipFile(out, "w", zipfile.ZIP_DEFLATED, compresslevel=9) as z:
        for file in sorted(files):
            info = zipfile.ZipInfo(file, (2014, 1, 1, 0, 0, 0))
            info.compress_type = zipfile.ZIP_DEFLATED
            info.external_attr = 0o644 << 16
            z.writestr(info, files[file], compresslevel=9)
    return out.getvalue()


def main():
    cache = sys.argv[1]
    os.makedirs(cache, exist_ok=True)
    target = os.path.join(HERE, "assets", "packs")
    os.makedirs(target, exist_ok=True)
    rows = []
    for source, language, country, name, tag, layout in PACKS:
        words, date = word_list(source, cache)
        data = pack(words, date, language, country, name, tag, layout)
        ident = language + "_" + country
        with open(os.path.join(target, ident + ".zip"), "wb") as f:
            f.write(data)
        rows.append("\t".join([language, country, name, layout, hashlib.sha1(data).hexdigest(), str(len(data))]))
        print("%s %6d words %8d bytes  top: %s" % (ident, len(words), len(data), " ".join(w for w, _ in words[:6])))
    with open(os.path.join(HERE, "assets", "packs.tsv"), "w", encoding="utf-8") as f:
        f.write("\n".join(rows) + "\n")


if __name__ == "__main__":
    main()
