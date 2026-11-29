# ADR-0012: Testy E2E trybu root na emulatorach — testowe `su` i haki debug

- **Status:** przyjęty
- **Data:** 2026-11-29
- **Faza:** 2

## Kontekst

Kryterium Fazy 2: E2E na API 10, 16, 19, 22 w trybie root. Emulatory (obrazy `default`) mają `adb root`, ale
systemowe `su` z AOSP wpuszcza tylko uid `root` i `shell` („su: uid N not allowed to su”) — **aplikacja nie
dostanie roota**. Fizyczne urządzenia: Galaxy S4 (4.4.2, root), Xperia Arc S (2.3.4, bez roota).
UI menedżera powstaje dopiero w Fazie 3, a E2E musi zainstalować i włączyć tweak bez klikania.

## Decyzja

1. **Testowe `su` dla emulatorów** (`testing/su/su.c`): minimalny program (`setgid(0)`, `setuid(0)`,
   `execv("/system/bin/sh", ...)` z przekazaniem argumentów `-c`), kompilowany statycznie dla `x86`
   kompilatorem krzyżowym **Zig** (`zig cc -target x86-linux-musl -static`) — mały, jednoplikowy toolchain,
   bez pobierania NDK. `scripts/e2e.sh` po `adb root && adb remount` podmienia `/system/xbin/su`
   (z kopią oryginału) i nadaje `06755`. **Wyłącznie emulatory** — skrypt odmawia, jeśli
   `ro.kernel.qemu != 1`.
2. **Haki testowe tylko w buildzie debug:** `engine/src/debug/AndroidManifest.xml` deklaruje
   `TestControlReceiver` (akcje: `INSTALL_FILE`, `ENABLE`, `DISABLE`, `UNINSTALL`, `STATUS`), chroniony
   uprawnieniem `android.permission.DUMP` (ma je `adb shell`, nie mają zwykłe aplikacje). W buildzie release
   klasa i wpis manifestu nie istnieją.
3. **Klucz testowy:** `testing/keys/e2e.pub` zaufany wyłącznie w buildzie debug (`engine/src/debug/assets`);
   `testing/keys/e2e.key` jest w repo **celowo** (klucz testowy, bez wartości poza E2E), wyjątek
   w `.gitignore` udokumentowany.
4. Fizyczne S4 (prawdziwe su) — ten sam skrypt z flagą `--device`, bez podmiany su.

## Rozważane alternatywy

| Opcja | Powód odrzucenia |
|---|---|
| NDK r15c/r16b do zbudowania su | ~800 MB pobierania dla 20 linii C; NDK i tak wróci przy statycznym iptables (osobny ADR) |
| Obrazy z Google APIs + SuperSU | instalacja SuperSU na emulatorach 2.3–5.1 jest ręczna i krucha |
| E2E przez UI Automator | UI dopiero w Fazie 3; UI Automator nie istnieje na API < 16 |
| Haki testowe w release za flagą | powierzchnia ataku w produkcji |

## Konsekwencje

- Test-su daje roota **każdej** aplikacji na emulatorze — akceptowalne wyłącznie na jednorazowych AVD `ple*`.
- Zig staje się narzędziem deweloperskim (tylko do zbudowania testowego su); binarka trafia do repo w
  `testing/su/bin/su-x86` z sumą SHA-256 i skryptem odtworzenia.
