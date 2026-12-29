# PLE WhatsApp engine

The program behind the `net.ple.whatsapp` tweak. It links to a WhatsApp account as a companion (linked) device and
gives the tweak a local HTTP API on `127.0.0.1`: chats, history, media, receipts, presence, voice and video calls.
Why it exists: [ADR-0018](../../../docs/adr/0018-whatsapp-funxmpp-bridge.md).

- Build: `tweaks/whatsapp/native/build-engine.sh` (Go, no NDK). It writes the ARMv7 binary, the CA bundle and the
  licences of all linked modules to `tweaks/whatsapp/assets/`.
- Test: `go vet . && go test .` in this folder.

## Libraries

- [hypermeow](https://github.com/polymorfa/hypermeow), a fork of whatsmeow: the linked-device protocol.
- [meowcaller](https://github.com/purpshell/meowcaller): calls. `meowcaller/` is a **modified copy** of commit
  `59cb690`. The main change is `relay_fanout.go`: an incoming call is awaited on every relay.
- [modernc.org/sqlite](https://pkg.go.dev/modernc.org/sqlite): storage without cgo.

## Licence

GNU General Public License, version 3 ([LICENSE](LICENSE)), because the engine links the GPL-3 library
`libsignal-protocol-go`. `meowcaller/` keeps its own MIT licence. This covers the engine only, which runs as a
separate program.
