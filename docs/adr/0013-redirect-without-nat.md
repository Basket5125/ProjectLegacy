# ADR-0013: Port redirection without the NAT table — root forwarder

- **Status:** accepted
- **Date:** 2026-11-29
- **Phase:** 2

## Context

Prompt §5.2: traffic to `127.80.0.0/16:443/80` is redirected with iptables (`nat`/`REDIRECT`) to the engine's
ports (18443/18080). Phase 2 spike: **no emulator (API 10/16/19/22) has the `nat` table in its kernel**
(`can't initialize iptables table 'nat': Table does not exist`). Some ROMs on real phones may lack it too.
The prompt provides a fallback: "bind directly to 443/80 through a process with root".

The engine runs as the app uid and cannot bind ports < 1024.

## Decision

1. **The engine always listens on the host's address:** for every intercepted host `127.80.x.y:18443` (TLS)
   and `127.80.x.y:18080` (HTTP) — apart from that, `127.0.0.1` is not used. The local socket address still
   identifies the host (fallback for clients without SNI).
2. **`iptables_redirect` mode** (when `Iptables.probe() == AVAILABLE`): `PLE_OUTPUT` rules as in §5.2
   (`-d 127.80.0.0/16 --dport 443 -j REDIRECT --to-ports 18443`). `REDIRECT` keeps the destination address
   `127.80.x.y`, so it hits the socket from item 1.
3. **`root_forwarder` mode** (when NAT is unavailable and root is present): the engine starts through `su` an
   `app_process` process with the class `net.ple.engine.forwarder.ForwarderMain` from its own APK
   (`CLASSPATH=<apk> app_process /system/bin net.ple.engine.forwarder.ForwarderMain`), which:
   - binds `127.80.x.y:443` and `:80` for the current list of hosts (only addresses from `127.80.0.0/16` — it rejects others),
   - forwards every connection byte-for-byte to **the same address** on port 18443/18080,
   - accepts commands (host list, stop) through the `stdin` of the su session, exits when the engine closes `stdin`,
   - has no access to keys (does not touch TLS — it forwards raw bytes), logs only binding errors.
4. The `iptables_redirect` capability from manifests is satisfied by **either** mode; the engine
   picks NAT if available and reports it in the UI ("Redirection: iptables" / "Redirection: root process").
5. Reconciliation at start: if the forwarder is not alive (e.g. su was killed), the engine starts it again.

## Alternatives considered

| Option | Reason for rejection |
|---|---|
| Static iptables with the NAT module | NAT is a **kernel** module — a userspace binary will not add it |
| Passing the port-443 socket descriptor to the app (SCM_RIGHTS) | no public Java API to make a `ServerSocket` from an FD on API 9 |
| The whole engine as root | CA key and tweak code in a root process — too much risk |
| Hosts on `127.0.0.1` + one port | loses host identification for clients without SNI |

## Consequences

- An extra copy of bytes in forwarder mode — negligible for the traffic of one old app.
- `app_process` with `CLASSPATH` works since Android 1.x; on 5.x+ it may require `/system/bin/app_process32`
  depending on the ABI — detected at start.
- E2E on emulators tests forwarder mode; iptables mode — on the Galaxy S4 (if it has NAT) and in unit tests.
