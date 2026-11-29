# ADR-0009: Konflikty przechwytywania i rozszerzanie (`extends`)

- **Status:** przyjęty
- **Data:** 2026-11-29
- **Faza:** 1

## Kontekst

Silnik ma jednego właściciela portów i reguł (prompt §3). Dwa włączone tweaki deklarujące ten sam ruch w trybie
`handle` dawałyby niedeterministyczne zachowanie. Jednocześnie realny jest wzorzec „biblioteka + rozszerzenie”:
np. `core-pinterest` obsługuje logowanie i feed, a osobny tweak dokłada obsługę tablic na tym samym hoście.

## Decyzja

**Nakładanie się dwóch wpisów `intercept`** (A z paczki P, B z paczki Q, P ≠ Q) zachodzi, gdy jednocześnie:

1. hosty się nakładają: równe; albo wildcard `*.d` pokrywa host kończący się na `.d`; albo dwa wildcardy,
   z których jeden jest sufiksem drugiego (`*.a.d` i `*.d`),
2. przecięcie `schemes` jest niepuste i przecięcie `ports` jest niepuste,
3. któryś prefiks z `paths` A jest prefiksem któregoś prefiksu z `paths` B lub odwrotnie
   (porównanie na granicy segmentu: `/v3` pokrywa `/v3/x` i `/v3`, ale nie `/v35`).

**Reguły dla włączonych paczek:**

| A \ B | `handle` | `passthrough` |
|---|---|---|
| `handle` | konflikt, chyba że rozszerzenie | konflikt, chyba że rozszerzenie |
| `passthrough` | konflikt, chyba że rozszerzenie | dozwolone (te same skutki) |

**Rozszerzenie:** wpis B rozszerza wpis A, gdy wpis B ma `"extends": "<id P>"` **i** Q ma P w `depends`
(bezpośrednio). Wtedy nakładanie jest dozwolone, a w runtime (Faza 2) router stosuje kolejność:
najdokładniejsza trasa wygrywa; przy remisie wygrywa trasa rozszerzającego (Q). Ruch na nakładających się hostach,
którego Q nie obsłuży, trafia do P.

Konflikt raportowany jako: obie paczki, oba wpisy (`$.intercept[i]`), część wspólna (host, schematy, porty, ścieżki).

## Rozważane alternatywy

| Opcja | Powód odrzucenia |
|---|---|
| Priorytety liczbowe w manifeście | wyścig autorów o „najwyższy priorytet”, brak jawnej relacji |
| Konflikt tylko na poziomie hosta (bez `paths`) | blokuje rozsądne współistnienie tweaków dla różnych części jednego API |
| Ostatnio włączony wygrywa | niedeterministyczne, trudne do zrozumienia dla użytkownika |
| `extends` bez wymogu `depends` | rozszerzenie bez gwarancji obecności bazowej paczki |

## Konsekwencje

- `paths` w manifeście to deklaracja na potrzeby konfliktów; Faza 2 MUSI odrzucać rejestrację trasy spoza
  zadeklarowanych `host`/`paths` (inaczej deklaracja byłaby pustą obietnicą).
- Resolver sprawdza konflikty przechwytywania dla **docelowego** zbioru włączonych paczek planu.
