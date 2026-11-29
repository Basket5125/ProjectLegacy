# ADR-0013: Przekierowanie portów 443/80 bez tablicy NAT — forwarder z rootem

- **Status:** przyjęty
- **Data:** 2026-11-29
- **Faza:** 2

## Kontekst

Prompt §5.2 zakłada przekierowanie `127.80.0.0/16:443 → 18443` przez iptables (`-t nat ... REDIRECT`).
Pomiary Fazy 2 (moduł `root`, zrzuty w `root/src/test/resources/iptables/`): **żaden emulator API 10/16/19/22 nie ma
tablicy `nat` w jądrze** (`can't initialize iptables table 'nat': Table does not exist`). Część ROM-ów na prawdziwych
urządzeniach też jej nie ma. Prompt przewiduje fallback: nasłuch bezpośrednio na 443/80 przez proces z rootem.

Dodatkowa obserwacja: `REDIRECT` zamienia adres docelowy na adres główny interfejsu (`127.0.0.1` dla `lo`). Po
przekierowaniu silnik **traci** informację, z którym `127.80.x.y` łączył się klient — rozpoznanie hosta bez SNI
(np. Apache `HttpClient` na 2.3) przestaje działać. `DNAT --to-destination <ten sam adres>:18443` zachowuje adres.

## Decyzja

1. **Forwarder z rootem** (`net.ple.engine.forwarder.ForwarderMain`) — czysta Java, uruchamiana przez su:
   `su` → `CLASSPATH=<apk> exec app_process /system/bin net.ple.engine.forwarder.ForwarderMain`.
   Protokół liniowy na stdin/stdout: `LISTEN <ip> <port> <targetPort>`, `UNLISTEN <ip> <port>`, `PING`, `QUIT`;
   odpowiedzi `OK …` / `ERR …`. Dla każdego `LISTEN` wiąże `<ip>:<port>` i każde połączenie przekazuje do
   **tego samego** `<ip>:<targetPort>` — silnik widzi więc prawdziwy adres lokalny i działa mapowanie bez SNI.
   Koniec stdin (śmierć procesu silnika) = forwarder zamyka gniazda i kończy się — nic nie zostaje w systemie.
2. Silnik nasłuchuje na `127.80.x.y:18443/18080` dla każdego włączonego hosta **oraz** na `127.0.0.1:18443/18080`
   (ścieżka iptables).
3. Capability `iptables_redirect`: jeśli `Iptables.probe()` = `AVAILABLE` → reguły iptables, w przeciwnym razie
   forwarder. Status pokazuje, który mechanizm działa.
4. Na emulatorach API 19+ test-su zostawia aplikacji kontekst SELinux `untrusted_app`; `scripts/e2e.sh` wyłącza
   SELinux (`setenforce 0`) **tylko na emulatorze** (`ro.kernel.qemu=1`). Prawdziwe SuperSU/Magisk uruchamiają
   su w kontekście z uprawnieniami.

## Rozważane alternatywy

| Opcja | Powód odrzucenia |
|---|---|
| Tylko iptables | nie działa na emulatorach ani ROM-ach bez NAT |
| Przekazanie deskryptora gniazda (SCM_RIGHTS) z procesu root | brak publicznego API Javy do zrobienia `ServerSocket` z FD |
| Natywny forwarder (C) | wymaga NDK i budowania per-ABI; Java przez `app_process` działa na API 9+ |

## Konsekwencje

- Ruch przez forwarder kosztuje jedną dodatkową kopię w pamięci (lokalnie, pomijalne).
- **Do zrobienia:** ścieżka iptables powinna używać `DNAT` z zachowaniem adresu zamiast `REDIRECT`
  (moduł `root`), inaczej klienci bez SNI nie zadziałają przy iptables. Do sprawdzenia na Galaxy S4.
