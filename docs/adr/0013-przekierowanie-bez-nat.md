# ADR-0013: Przekierowanie portów bez tablicy NAT — forwarder z rootem

- **Status:** przyjęty
- **Data:** 2026-11-29
- **Faza:** 2

## Kontekst

Prompt §5.2: ruch na `127.80.0.0/16:443/80` przekierowujemy iptables (`nat`/`REDIRECT`) na porty silnika
(18443/18080). Spike Fazy 2: **żaden emulator (API 10/16/19/22) nie ma w jądrze tablicy `nat`**
(`can't initialize iptables table 'nat': Table does not exist`). Część ROM-ów na prawdziwych telefonach też
może jej nie mieć. Prompt przewiduje fallback: „bind bezpośrednio na 443/80 przez proces z rootem”.

Silnik działa jako uid aplikacji i nie może bindować portów < 1024.

## Decyzja

1. **Silnik zawsze nasłuchuje na adresie hosta:** dla każdego przechwytywanego hosta `127.80.x.y:18443` (TLS)
   i `127.80.x.y:18080` (HTTP) — oprócz tego, że `127.0.0.1` nie jest używane. Lokalny adres gniazda nadal
   identyfikuje host (fallback dla klientów bez SNI).
2. **Tryb `iptables_redirect`** (gdy `Iptables.probe() == AVAILABLE`): reguły `PLE_OUTPUT` jak w §5.2
   (`-d 127.80.0.0/16 --dport 443 -j REDIRECT --to-ports 18443`). `REDIRECT` zachowuje adres docelowy
   `127.80.x.y`, więc trafia w gniazdo z p. 1.
3. **Tryb `root_forwarder`** (gdy NAT niedostępny, root jest): silnik uruchamia przez `su` proces
   `app_process` z klasą `net.ple.engine.forwarder.ForwarderMain` z własnego APK
   (`CLASSPATH=<apk> app_process /system/bin net.ple.engine.forwarder.ForwarderMain`), który:
   - binduje `127.80.x.y:443` i `:80` dla aktualnej listy hostów (tylko adresy z `127.80.0.0/16` — inne odrzuca),
   - każde połączenie przekazuje bajt-w-bajt do **tego samego adresu** na porcie 18443/18080,
   - przyjmuje polecenia (lista hostów, stop) przez `stdin` sesji su, kończy się, gdy silnik zamknie `stdin`,
   - nie ma dostępu do kluczy (nie dotyka TLS — przekazuje surowe bajty), loguje tylko błędy bindowania.
4. Capability `iptables_redirect` z manifestów jest spełniona przez **którykolwiek** z trybów; silnik
   wybiera NAT, jeśli jest, i raportuje w UI („Przekierowanie: iptables” / „Przekierowanie: proces root”).
5. Rekoncyliacja przy starcie: jeśli forwarder nie żyje (np. su zabity), silnik go uruchamia ponownie.

## Rozważane alternatywy

| Opcja | Powód odrzucenia |
|---|---|
| Statyczny iptables z modułem NAT | NAT to moduł **jądra** — binarka userspace go nie doda |
| Przekazanie deskryptora gniazda 443 do aplikacji (SCM_RIGHTS) | brak publicznego API Javy do zrobienia `ServerSocket` z FD na API 9 |
| Cały silnik jako root | klucz CA i kod tweaków w procesie roota — za duże ryzyko |
| Hosts na `127.0.0.1` + jeden port | traci identyfikację hosta dla klientów bez SNI |

## Konsekwencje

- Dodatkowa kopia bajtów w trybie forwardera — pomijalne przy ruchu jednej starej aplikacji.
- `app_process` z `CLASSPATH` działa od Androida 1.x; na 5.x+ może wymagać `/system/bin/app_process32`
  w zależności od ABI — wykrywane przy starcie.
- E2E na emulatorach testuje tryb forwardera; tryb iptables — na Galaxy S4 (jeśli ma NAT) i w testach jednostkowych.

## Uzupełnienia z implementacji (fork E)

- **Wątpliwość do p. 2:** dla pakietów generowanych lokalnie (łańcuch `OUTPUT`) `REDIRECT` zamienia adres docelowy
  na `127.0.0.1`, nie zachowuje `127.80.x.y`. Silnik dlatego nasłuchuje **też** na `127.0.0.1:18443/18080`; przy
  iptables rozpoznanie hosta działa wtedy tylko przez SNI. Do sprawdzenia na Galaxy S4; jeśli się potwierdzi —
  moduł `root` powinien użyć `DNAT --to-destination <ten sam 127.80.x.y>:18443` zamiast `REDIRECT`.
- **Protokół forwardera** (stdin/stdout, jedna odpowiedź na linię): `LISTEN <ip> <port> <targetPort>`,
  `UNLISTEN <ip> <port>`, `PING`, `QUIT`; odpowiedzi `OK …` / `ERR …`; pierwsza linia `OK ready`.
- **SELinux na emulatorach API 19+:** testowe su (ADR-0012) zostawia procesowi kontekst `untrusted_app`, który
  nie może bindować portów < 1024 ani zapisywać `/system`. `scripts/e2e.sh` wykonuje `setenforce 0` **tylko na
  emulatorze** (`ro.kernel.qemu=1`). Prawdziwe SuperSU/Magisk uruchamiają su w kontekście uprzywilejowanym.
