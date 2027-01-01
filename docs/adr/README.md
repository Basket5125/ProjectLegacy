# Architecture Decision Records

Every significant architectural decision has its own ADR (template: [0000-template.md](0000-template.md)).
An accepted decision is not edited in substance — it is superseded by a new ADR and its status is changed.

| No. | Title | Status |
|---|---|---|
| [0001](0001-supported-android-versions.md) | Supported Android versions (API 9–22) | accepted |
| [0002](0002-toolchain.md) | Toolchain: AGP 9.5.3 / Gradle 9.6.0 / JDK 17 | accepted |
| [0003](0003-java-language-level-and-api-checks.md) | Java language level and API checks in pure-Java modules | proposed |
| [0004](0004-upstream-tls.md) | Upstream TLS: OkHttp 3.12.13 + Conscrypt 2.5.3 + Mozilla CA bundle | accepted |
| [0005](0005-package-signatures.md) | Package and index signatures: Ed25519 | accepted |
| [0006](0006-cryptography-bouncycastle.md) | Cryptography: relocated BouncyCastle 1.87, BKS-V1 | accepted |
| [0007](0007-streaming-json-parser.md) | Streaming JSON parser | proposed |
| [0008](0008-dex-and-linearalloc-budget.md) | DEX and LinearAlloc budget | proposed |
| [0009](0009-interception-conflicts.md) | Interception conflicts and `extends` | accepted |
| [0010](0010-per-tweak-android-range.md) | A tweak's Android version range and package version selection | accepted |
| [0011](0011-engine-architecture.md) | Engine architecture and module split | accepted |
| [0012](0012-root-e2e-on-emulators.md) | Root-mode E2E on emulators: test su, debug hooks | accepted |
| [0013](0013-redirect-without-nat.md) | Redirection without NAT: root forwarder | accepted |
| [0014](0014-vpn-mode.md) | VPN mode without root | accepted |
| [0015](0015-optional-root-features.md) | Optional features and scoped root access for tweaks | accepted |
| [0016](0016-system-wide-tls-upgrade.md) | System-wide TLS upgrade (TLSFix) | accepted |
| [0017](0017-passthrough-observers-and-user-notifications.md) | Passthrough observers and user notifications for tweaks | accepted |
| [0018](0018-whatsapp-funxmpp-bridge.md) | WhatsApp 2.11 revival via a FunXMPP ↔ linked-device bridge | accepted |
| [0019](0019-per-app-interception-scope.md) | Per-app interception scope (root, iptables mode) | accepted |
| [0020](0020-spotify-local-access-point.md) | Spotify 2014 revival with a local access point and YouTube Music | accepted |
| [0021](0021-gecko-webview.md) | Replacing the system WebView with GeckoView | accepted |
| [0022](0022-system-tls.md) | TLS 1.3 and new root certificates in Android itself | accepted |
