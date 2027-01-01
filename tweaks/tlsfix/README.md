# TLSFix

Gives Android 4.1 to 4.4 itself TLS 1.3 and today's root certificates. Needs root. Up to 0.2.1 this tweak passed the
traffic of chosen apps through PLE ([ADR-0016](../../docs/adr/0016-system-wide-tls-upgrade.md)). Since 0.3.0 nothing is
intercepted ([ADR-0022](../../docs/adr/0022-system-tls.md)).

## How it works

| Part | Where | What it does |
|---|---|---|
| `client/` | `/system/framework/ple-tls.jar` | Conscrypt 2.5.3, and the classes that put it behind Android's own sockets. |
| Conscrypt's library | `/system/lib/libple_tls.so` | BoringSSL. Renamed, because Android 4 takes libraries with one name for the same. |
| `assets/cacerts` | `/system/etc/security/cacerts` | Mozilla's roots that the phone lacks. The list of them is `/system/etc/ple-tls.cacerts`. |
| `src/` | the PLE tweak | Installs and removes these files. |

[`../zygote`](../zygote/README.md) runs `net.ple.hook.tls.Install` before any app starts. It replaces the methods with
which Android makes its TLS socket factory and engine.

- `client/template/Bridge.java` extends Android's own socket class, because apps and Android cast to it.
- Certificates are still checked by Android, or by the app's own trust manager. Pinning keeps working.
- Apps that ask only for old protocols or ciphers get the new ones as well.
- Google Play services, the Play Store, the system process and PLE keep the old TLS. The setting `except` adds more.

## Out of reach

- programs with their own TLS, such as Firefox and Chrome
- streams that Android's media server opens
- web pages inside apps: the [Gecko WebView](../gecko-webview/README.md) tweak does those
- servers that know only SSL 3 or RC4: they no longer connect

## Build

```sh
sh tools/build_assets.sh     # from Conscrypt's AAR and the CA list in engine-core
ple build . && ple pack . --key ...
```

## Test

`sh tools/test.sh <serial>` connects with six kinds of clients to good and bad sites, in a process of its own.
With `old` it uses the phone's TLS for comparison. With `app` an ordinary app does it, after the tweak is on and the
phone restarted. The last line must be `done, wrong: 0`.
