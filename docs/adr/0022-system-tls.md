# ADR-0022: TLS 1.3 and new root certificates in Android itself

- **Status:** accepted
- **Date:** 2027-01-01
- **Replaces:** the interception of [ADR-0016](0016-system-wide-tls-upgrade.md) on Android 4.1 to 4.4

## Context

TLSFix 0.2.1 repaired HTTPS by standing between the app and the server. That shows PLE all traffic of the chosen apps,
breaks apps that pin certificates, stops when PLE stops, and has to be set up app by app.

## Decision

1. Put Conscrypt 2.5.3 behind Android's own TLS classes, in every app, through the zygote part of
   [ADR-0021](0021-gecko-webview.md). That part moves to `tweaks/zygote`, for both tweaks.
2. Replace single methods in the Dalvik VM. Boot jars stay as they are.
3. Leave the decision about certificates to Android and the apps. Only the transport is new.
4. Add Mozilla's missing roots to `/system/etc/security/cacerts`. Roots that the phone has are left alone.
5. Keep the old TLS for Google's services and the system process, so that a fault cannot lock anybody out of the phone.

## Consequences

- No traffic passes through PLE, and the tweak works while PLE is not running.
- A change needs a restart of the phone.
- Native programs, browsers with their own TLS and the media server are not reached. 0.2.1 could select the media server.
- The replaced methods depend on the layout of `struct Method` in Dalvik, so only the tested Android versions are
  allowed.

## Alternatives

| Option | Why not |
|---|---|
| Replace `libssl.so` | its interface differs from that of BoringSSL and today's OpenSSL, and native programs depend on it |
| Add a security provider only | `HttpsURLConnection` and Apache's client ask Android's own classes directly |
| Change `core.jar` | every preoptimized file on the phone depends on its checksum |
