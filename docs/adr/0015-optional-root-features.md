# ADR-0015: Optional features and scoped root access for tweaks

- **Status:** accepted
- **Date:** 2026-12-06

## Context

Some fixes need root beyond interception, e.g. YouTube 4.4+ reads a minimum app version that Google Play services
store on the phone (`gservices.db`); no network answer can change it. Requiring root for the whole tweak would lock out
non-root users for whom the rest of the tweak works.

## Decision

1. Manifest `features[]` (format spec §8): optional parts with their own `requires`. Missing capabilities disable the
   feature, never the installation. `withoutNote` tells non-root users, in plain language, what will not work.
2. SDK: `TweakContext.isFeatureEnabled(id)` and `TweakContext.root(id)` → `RootAccess` (null unless that feature
   requires root and is enabled). Tweaks get no root through any other path.
3. Transparency: the install screen lists "Features requiring root" with their descriptions; tweak details show each
   feature with an on/off switch; every root command a tweak runs is logged (masked) under the tweak's source.
4. A tweak must undo its root changes in `onDisable` (e.g. remove the override it wrote).

## Consequences

- A signed, trusted tweak can run arbitrary root commands once the user installs it on a rooted phone with the
  feature on — the same trust level as the interception itself (it already sees decrypted traffic). The install
  screen makes this explicit.
