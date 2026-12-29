# ADR-0018: WhatsApp 2.11 revival via a FunXMPP ↔ linked-device bridge

- **Status:** accepted; implemented. The engine was replaced by PLE's own in 0.4.0 (see the last update)
- **Date:** 2026-12-11
- **Phase:** 5

## Context

The goal is to revive the **original, unmodified** WhatsApp Android 2.11.234 (2014) client so it can send and
receive 1:1 text with a real account. WhatsApp's 2014 servers are long gone and the registration/login protocol
is obsolete, so the old client cannot reach the live network on its own.

`WhatsappLegacy.apk` (a community client) ships, in `assets/engine-armv7`, a Go binary built on **whatsmeow** that
links to WhatsApp as a **companion (linked) device** using the current protocol. Its Java UI drives that binary
over a local HTTP API. We reuse that binary **unmodified** (its licence is unknown — it is never copied into the
repo or a `.ple`; it is read from the installed APK at runtime).

The bridge therefore has two sides:

- **Old-app side:** terminate the 2.11 client's traffic locally and speak its protocol (FunXMPP + WAUTH-2).
- **Engine side:** run the whatsmeow binary as a linked device and drive it over its local HTTP API.

### Findings from reverse-engineering WhatsApp 2.11.234 (`~/apkstopatch/com.whatsapp_2.11.234-48446`)

Decompiled with jadx/apktool; string arrays are XOR-obfuscated (`com.whatsapp.a7` key `42 79 41 50 44`;
`com.whatsapp.c7` URLs use XOR `0x12`). Protocol classes: `zv` (writer), `fkb` (reader), `rg`/`qg` (login
driver), `rdb` (keystream), `a7` (token dictionaries).

1. **Message stream is raw FunXMPP, not TLS.** `com.whatsapp.messaging.qb` opens a plain `Socket` to
   `c.whatsapp.net:443` (and `e1..e16.whatsapp.net`) and wraps it in `zv`/`fkb` directly — **no SSL**. The engine
   must hand the tweak the **raw decrypted-free TCP stream**, not an HTTP request. The frame format is a 3-byte
   header (4-bit flag nibble — `0x8` = encrypted; 20-bit length) over a token-compressed stanza tree.
2. **Token dictionaries** are `a7.a` (primary, 205 entries, single-byte tokens 3..204) and `a7.b` (secondary, 183
   entries, two-byte token `0xEC lo`). Extracted verbatim into `FunXmppTokens`.
3. **WAUTH-2** (`rg`/`rdb`): four 20-byte keys `key_i = PBKDF2-HMAC-SHA1(password, challenge || i, 2, 20)`,
   `i=1..4`. Each direction has its own RC4 stream (drop 768) and HMAC-SHA1 key; a frame's MAC is the first 4
   bytes of `HMAC(ciphertext || counter_be32)` with a per-direction frame counter. Server→client:
   cipher key3 / MAC key4 / MAC after ciphertext. Client→server: cipher key1 / MAC key2 / MAC before ciphertext.
   The login `<response>` blob is `mac4 || RC4(user || challenge || timestamp)`.
4. **Registration (`v.whatsapp.net/v2/{exist,code,register}`) is HTTPS pinned to a private root.** `com.whatsapp.qf`
   uses an `SSLSocketFactory` (`xb`) whose trust manager (`hb`) accepts **only** an embedded *ValiCert Class 2*
   root (expired 2019-06-26). PLE's CA cannot forge a chain to it, so **registration cannot be MITMed** with
   `ca_trust` — this rules out the "answer `exist/code/register`" plan for an unmodified APK over HTTPS.

### WhatsappLegacy local HTTP API (from its `classes.dex` and `engine-armv7` strings)

- Helper launch (`org.legacychat.local.EngineService`): `engine-armv7 -data <dir> -listen 127.0.0.1:<port>
  -dns <csv>`; env `LEGACYCHAT_TOKEN=<64-hex>`, `SSL_CERT_FILE=<ca-bundle.crt>`, `GOMEMLIMIT=96MiB`,
  `GOMAXPROCS=2`, `TMPDIR=<cache>`. Requires armeabi-v7a/arm64. Stdout is a line protocol: `ENGINE_READY`,
  `NEW_MESSAGE <json>`, `CALL_UPDATE`/`CALL_EVENT`.
- HTTP: `http://127.0.0.1:<port><path>`, header `Authorization: Bearer <token>`; JSON bodies POST, else GET.
  Routes: `/pair` (`{phone}` → `{code}`), `/status` (`{paired,pairReady,...}`), `/chats`, `/contacts`,
  `/messages?chat=<jid>`, `/send` (`{chat,text,replyTo?}`), `/history`, `/activity` (`{active}`), `/refresh`,
  `/avatar?jid=`, `/presence?chat=`, plus media/calls/groups. Message JSON: `{id,sender,text,mine,ts,delivery,...}`.

## Decision

Build the tweak `net.ple.whatsapp` (`net.ple.tweaks.whatsapp`). It **requires WhatsappLegacy to be installed**
and runs in **root mode**. Architecture:

1. **Transport.** The old app's `c.whatsapp.net:443` stream is **raw FunXMPP**. DNAT it (per-host, `iptables_redirect`)
   to an engine listener that does **not** do TLS and hands the tweak a bidirectional byte stream. This needs a
   new engine capability — a **raw-TCP stream handler** — because the current `EngineServer` only terminates TLS
   and serves HTTP/1.1 (SDK `Router`/`Handler` are request/response only). See "Consequences / engine work".
2. **FunXMPP server.** The tweak speaks FunXMPP over that stream: stream-start, `<stream:features>` + `<challenge>`,
   WAUTH-2 with a password **the tweak itself chose and remembers**, then presence/receipts/ping and
   `<message><body>`. Because the tweak owns both the password and the server, it only has to match the *client's*
   crypto, not the real WhatsApp servers.
3. **Registration without MITM.** Since `v.whatsapp.net` HTTPS is pinned, **do not** intercept it. Instead, in root
   mode, **pre-seed the old app's registration state** by writing its private files directly (like restoring a
   backup, no app modification): `files/me` (Java-serialised `com.whatsapp.App$Me` {cc, number, jabber_id},
   `serialVersionUID -0x1b17522e531f9a56`), `com.whatsapp_preferences` `registration_state=2` (+ `cc`, `ph`; the app
   then shows only the "your name" screen), and `files/pw` in the client's format (`com.whatsapp.nx`):
   `00 01 || salt(4) || iv(16) || AES-128/OFB(pw20)`, AES key = `PBKDF2-HMAC-SHA1(utf8(c7.a + jabber_id), salt, 16,
   128 bit)` where `c7.a` is a 20-char constant from the APK. The 20-byte `pw` is chosen by the tweak and is the
   WAUTH-2 password (`rob.m`, user = `jabber_id`). The old
   app then boots straight into the registered state. (Alternative if file-seeding proves brittle: a tiny engine
   capability to DNAT `v.whatsapp.net` is useless given the pin, so file-seeding is the chosen path.)
4. **Engine bridge.** At enable, extract `assets/engine-armv7` from the **installed** WhatsappLegacy APK
   (`PackageManager.sourceDir`; no redistribution) into PLE's private dir, run it unmodified with the exact same
   args/env WhatsappLegacy uses (so the server sees only WhatsappLegacy — no extra spoofing), keep it alive, stop
   it on disable. Data dir is PLE-private (separate from WhatsappLegacy's). This needs a new engine capability —
   **run a helper binary** (app-private `exec`, or `root` exec) — plus a way for a tweak to read the installed
   APK's `sourceDir` (not in SDK 1 today).
5. **Pairing.** Call the engine's `/pair`, show the code/QR to the user via `notifyUser`/status text. **The user
   links it from their main phone** (WhatsApp → Linked devices). PLE never uses any account itself.
6. **Translation.** Map FunXMPP contacts-sync → `/contacts`; incoming `NEW_MESSAGE` → `<message><body>` +
   receipts; outgoing `<message>` → `/send`; delivery/read receipts both ways; presence/ping locally. Media and
   groups are phase 2. Unknown stanzas → safe acks.

7. **Build-expiry clock window (blocker).** 2.11.234 hard-codes `com.whatsapp.i.b = 2014-08-10`. `App.Sb()`
   (`now > i.b`) makes `messaging/qb` refuse to connect (`not-allowed/software-expired`); `App.Ub()` shows "clock
   wrong" when `now < i.b - 92 d` or `now > i.b + 365 d`. The unmodified app therefore only works with its clock in
   **2014-05-10 … 2014-08-10**. Chosen approach: a **per-app clock shift**, not a device clock change. Root sets the
   system property `wrap.com.whatsapp` to `LD_PRELOAD=<shim.so>`; Zygote then starts that one app through a wrapper
   with a tiny native shim that offsets `gettimeofday`/`clock_gettime(CLOCK_REALTIME)`/`time` into the window
   (offset re-based every ~80 days; the bridge maps `t` timestamps by the same offset). Verified on the Galaxy S4
   4.4.2 user build: root can set `wrap.*` and Zygote honours it for the non-debuggable 2.11.234 (process ran
   under `/system/bin/logwrapper`). The shim (`tweaks/whatsapp/native/pleclock.c`, NDK 25.2 per ADR-0002, embedded as
   `ClockShim.java`) was verified on the S4: loaded via `WrapperInit`, the app's own log showed the shifted date.
   The offset is whole weeks (weekday and time of day stay right) and is kept while the app's date stays inside
   the window. Note: `files/pw` is the blob above wrapped as a Java-serialised `byte[]` (`nx.a([B,File)`).

## Consequences

- **Verified now (this change):** the FunXMPP codec (`funxmpp`: `Node`, `FunXmppReader`, `FunXmppWriter`, the
  extracted `FunXmppTokens`) and the WAUTH-2 keystream (`wauth`: `Rc4`, `Pbkdf2`, `KeyStream`), with JVM
  known-answer tests (RC4, RFC 6070 PBKDF2) and codec round-trip tests. These are transport-independent and reused
  whatever the engine wiring looks like.
- **Needs confirmation against a live capture:** the WAUTH-2 direction→key mapping and MAC placement, the exact
  handshake ordering, the challenge/nonce source, and the login-blob layout. Static RE is consistent but not
  proof; a single recorded 2.11 handshake would settle it.
- **Milestone 1 (1:1 text), implemented in 0.1.0:** raw-TCP streams for declared hosts (`e1..e16.whatsapp.net`,
  SDK `handleRawStream`), `dataDir`/`installedPackagePath`, the engine-helper runner (`EngineHelper`), root seeding
  (`Registration`, `OldAppSetup`, feature `registration`), the clock shift (feature `clock-shift`, property cleared
  on disable, `t` mapped by the offset) and the FunXMPP server (`FunXmppServer`: login, `<message>` →
  `/send` + `<ack class="message">`, `NEW_MESSAGE` → `<message><body>`, contact sync, ping, empty results for other
  `iq`). Not yet: delivery receipts from the engine, groups, media, messages sent from the main phone.
- **Not doing:** intercepting the pinned `v.whatsapp.net` HTTPS; copying WhatsappLegacy's binary/code into the repo
  or `.ple`; forging anti-abuse checks; using any account during development.
- Per-tweak Android range `minSdk 9, maxSdk 19` (ADR-0010): 2.11 targets old Androids; the S4 4.4.2 (API 19) is the
  reference device.

## Update 2026-12-12: engine packed into the tweak

At the user's request the engine no longer has to come from an installed WhatsappLegacy. The user decided to ship
WhatsappLegacy's `engine-armv7`, `ca-bundle.crt` and `THIRD_PARTY_NOTICES.txt` unmodified in the tweak's
`assets/`. `tweaks/whatsapp/native/fetch-engine.sh` copies them from the APK before `ple pack`. They are not kept
in git. At runtime `EngineHelper.engineSource()` reads them from the tweak's own package and falls back to an
installed WhatsappLegacy APK.

History import is now authoritative. Within the time span the server returned for a chat, rows it does not know are
removed, and known rows take the server's time. A chat whose `_id` order differs from its time order is rewritten
in time order, because WhatsApp 2.11 shows rows by `_id`.

## Update 2026-12-21: Android 4.0 minimum, shim initialises lazily

- `wrap.<package>` and `WrapperInit` exist only from Android 4.0 (API 14). On 2.3 Zygote ignores the property, the
  app keeps the real date and loops on its "clock wrong" screen (reported on a Galaxy Mini 2, 2.3.6, issue #6).
  The tweak's range is now `minSdk 14, maxSdk 19`.
- The Android 4.1 linker does not run `DT_INIT_ARRAY` of `LD_PRELOAD` libraries. The shim resolved libc in its
  constructor only, so on 4.1 every pointer stayed NULL: `ioctl()` returned -1, binder failed and WhatsApp died
  before its first frame (black screen, Galaxy S3 mini 4.1.2, issue #6). `pleclock.c` now initialises lazily from
  every wrapper (constructor kept for 4.4). Verified on the x86 4.1.2 emulator with an x86 build of the same source:
  `date` shows the offset and a wrapped app starts normally.

## Update 2026-12-29: PLE's own engine (0.4.0)

This replaces the decision to reuse WhatsappLegacy's binary (above and in the update of 2026-12-12).

- **Why:** the binary could not be changed. It had no video calls, and it gave the tweak no way to pass on
  receipts under the old app's own message ids.
- **What:** `tweaks/whatsapp/engine/` is a Go program with a local HTTP API, built on hypermeow (linked device) and a
  modified copy of meowcaller (calls). `native/build-engine.sh` builds it and collects the licences of the linked
  modules; it replaces `fetch-engine.sh`. The binary stays out of git and ships in the `.ple`.
- **Licence:** the engine links a GPL-3 library, so the engine is GPL-3 and its source is in this repository. It
  runs as a separate process and talks to the tweak over HTTP.
- **Receipts:** the old app's message id is stored before a message is sent. The tweak long-polls `GET /updates`
  for receipts and presence. Read receipts go out only for messages that arrived live since 0.4.0, so opening old
  chats does not send a burst. The account's own privacy setting for read receipts is respected.
- **Versions:** calls, blue ticks and message info need 2.12.146. 2.11.234 shows delivery ticks outside groups.
- **Verified** on the Galaxy S4 (4.4.2): login without pairing again, history, messages, media, voice and video
  calls (calls with the 0.3.0 test build); receipts passed in both directions according to the log. **Not verified by a person yet:** blue ticks on
  the other phone, last seen, the message info screen, and receipts in groups.
