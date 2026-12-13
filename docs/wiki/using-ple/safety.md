# Safety

## The PLE certificate

PLE answers for old servers, so the old apps must trust it. For that, PLE adds its own certificate authority
(CA) to the phone.

- The CA is generated **on your phone**. Every phone has a different one.
- The private key never leaves the phone and is never exported.
- PLE intercepts **only** the hosts that enabled tweaks declare. Other traffic is not touched.

Someone with this key could read the phone's encrypted traffic. That is why it stays on the phone.

## What a tweak can see

A tweak is code. It sees the traffic of the app it revives, including what you type into that app.

- Install tweaks only from repositories you trust.
- The installer shows the intercepted hosts and the signer. Read them.
- Some tweaks call their author's server ("remote mode"). The tweak's page says so and names the server.

## What root mode changes

While a tweak is on, PLE changes:

- entries in `/system/etc/hosts`,
- iptables rules that redirect the tweak's addresses to PLE,
- the system certificate store (adds the PLE CA).

PLE backs up each file first. When the last tweak goes off, it restores them.
Android does not tell an app it is being uninstalled. Use **Clean up system** first: see [Safe uninstall](uninstall.md).

## What VPN mode changes

PLE starts a VPN that carries only the addresses of the revived apps. The CA goes into the user certificate
store. Nothing in `/system` changes.

## Old Android is not safe

Android 2.3 – 5.1 gets no security updates. PLE uses modern TLS for its own connections, but it does not patch
the system. Do not use such a phone for banking or important accounts.

## Network use

PLE sends no telemetry. It connects only to:

- the servers your tweaks call,
- your repositories (refresh every 12 hours),
- `api.github.com`, once every 12 hours, to check for a new PLE version.
