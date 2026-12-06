# Kiedy dojadę: opóźnienia autobusów ZTM Warszawa

Demo dla wybranych linii (na razie **134**, oba kierunki). Plan projektu: [PLAN.md](PLAN.md).
Stan: **etap 1** (opóźnienia na żywo) + zapis pozycji z porównaniem do GTFS-RT.

## Uruchomienie

```bash
python3 -m venv .venv && .venv/bin/pip install -r requirements.txt
export ZTM_API_KEY=...            # albo wpis ZTM_API_KEY=... w pliku .env (nie jest commitowany)
export CARTO_API_KEY=...          # opcjonalnie: podkład CARTO Positron; bez klucza przygaszony OSM
.venv/bin/uvicorn kiedy.app.server:app --port 8134
```

- http://localhost:8134/ – mapa i tabela opóźnień, kliknięcie pojazdu pokazuje przystanki kursu z czasami.
- http://localhost:8134/agreement – zgodność naszego dopasowania kursu z GTFS-RT, przykłady niezgodności.

Dane, których nie ma w repozytorium (`data/` jest w `.gitignore`):

- `data/gtfs/` – rozpakowany GTFS Warszawy z https://mkuran.pl/gtfs/warsaw.zip (aktualizowany co noc).
- `data/cache/` – wycinek rozkładu dla naszych linii na dany dzień (tworzony automatycznie, ~3 s).
- `data/kiedy.db` – SQLite z zapisanymi pozycjami.

Podkład mapy: CARTO od 2026-09-25 wydaje kafelki rastrowe tylko z kluczem (darmowy:
https://carto.com/basemaps/apikey, do 5 mln kafelków/mies. niekomercyjnie). Klucz trafia do przeglądarki,
więc w panelu CARTO ogranicz go do swoich hostów. Bez klucza strona używa kafelków OpenStreetMap
w szarości i przygaszonych. Adresy podkładów i atrybucje są w `config.yaml` (`mapa`).

Konfiguracja: [config.yaml](config.yaml) (linie, interwał, filtry, progi dopasowania). Nic nie jest zaszyte w kodzie.

Testy: `.venv/bin/python -m pytest` – działają na nagranych odpowiedziach API (`tests/fixtures/`), bez sieci.

## Struktura kodu

Zależności tylko do środka (pilnuje tego [tests/test_layers.py](tests/test_layers.py)):

| Warstwa | Co zawiera |
|---|---|
| [kiedy/model](kiedy/model) | wszystkie klasy danych: odczyt i poll (`vehicle`), rozkład (`timetable`), geometria trasy, wyniki śledzenia (`tracking`), parametry logiki (`settings`); tylko dataclassy i czyste metody na własnych polach |
| [kiedy/core](kiedy/core) | czysta logika: filtr odczytów, śledzenie pojazdu (kroki w osobnych modułach), pipeline; bez I/O |
| [kiedy/adapter](kiedy/adapter) | API ZTM, GTFS, GTFS-RT, SQLite, nagrania, strona WWW; obce formaty i czasy → model/UTC. JSON strony to typowane DTO ([web/dto.py](kiedy/adapter/web/dto.py), opis na `/docs`) |
| [kiedy/config](kiedy/config) | `config.yaml` + `.env` → `Config` z parametrami z `model.settings` |
| [kiedy/app](kiedy/app) | składanie całości: serwer na żywo (`server.py`), replay |
| [kiedy/util](kiedy/util) | drobne funkcje bez zależności od projektu (czas UTC/lokalny); wolno ich używać wszędzie |

## Źródła danych i dlaczego takie

| Co | Skąd | Uwagi |
|---|---|---|
| Pozycje pojazdów | oficjalne API `POST https://dane.um.warszawa.pl/api/action/get_ztm_lokalizacja_pojazdow`, body `{"type": 1}`, nagłówek `Authorization: <klucz>` | Zwraca **wszystkie** autobusy (filtr linii po naszej stronie). Pozycja pojedynczego pojazdu odświeża się co ~20–40 s. |
| Rozkład | **GTFS** (mkuran.pl, generowany z danych ZTM) | Kursy, kolejność przystanków, czasy, brygady (`block_short_name`), przebiegi tras (`shapes`). Na 30 dni do przodu. |
| Kontrola dopasowania | GTFS-RT JSON `https://mkuran.pl/gtfs/warsaw/vehicles.json` | Tylko do porównania; łączony po `side_number` = `VehicleNumber`. |

**Dlaczego GTFS, a nie oficjalne API rozkładowe.** Oficjalne `get_ztm_odjazdy_linii_z_przystanku`
zwraca odjazdy jednego słupka (czas, brygada, kierunek, wariant trasy), ale bez identyfikatora kursu,
bez kolejności przystanków i tylko na dziś. Złożenie kursów wymagałoby odpytania każdego słupka linii
i sklejania po brygadzie i czasie. GTFS ma to wprost. Sprawdzone 2026-12-06 na przystanku Tymotki 01:
wszystkie 39 odjazdów linii 134 zgadzają się co do minuty i brygady między GTFS a oficjalnym API.
Ryzyko: GTFS przygotowuje jedna osoba poza miastem, więc (etap 2) zapisujemy własną dzienną kopię rozkładu.

Pułapki API, obsłużone w [kiedy/adapter/ztm_api.py](kiedy/adapter/ztm_api.py) i [kiedy/core/filters.py](kiedy/core/filters.py):

- błąd to `{"message": ...}` z HTTP 403 albo (wg dokumentacji) `result` jako tekst → ponowienie, 3 próby;
- odczyty starsze niż 5 min → odrzucane (`stale`), powtórzone odczyty → pomijane (dedup po pojazd + `Time`);
- skoki GPS > 80 km/h → odrzucane (`gps_jump`); po 3 kolejnych „skokach” nowa pozycja jest przyjmowana
  (to poprzedni punkt był błędny). Przykład z 2026-12-06: autobus 1918 „przeskoczył” 9 km na 2 odczyty.

## Czas

Wewnętrznie wszystkie czasy są **UTC** (datetime ze strefą), w bazie zapisane jako ISO 8601 UTC.
Konwersja tylko na brzegach, w adapterach ([kiedy/adapter/ztm_api.py](kiedy/adapter/ztm_api.py), [kiedy/adapter/gtfs_feed.py](kiedy/adapter/gtfs_feed.py)):

- API podaje czas lokalny (Europe/Warsaw) bez strefy. W godzinie, która przy zmianie czasu jesienią
  występuje dwa razy, przyjmujemy pierwsze wystąpienie.
- GTFS: czasy liczone od „południa minus 12 h” dnia rozkładowego (zgodnie ze specyfikacją; godziny ≥ 24 dla kursów po północy).
- Strona pokazuje czas lokalny.

## Jak liczone jest opóźnienie

Osobny stan dla każdego pojazdu ([kiedy/core/tracker.py](kiedy/core/tracker.py)); każdy krok w osobnym module:
[candidates.py](kiedy/core/candidates.py), [trip_choice.py](kiedy/core/trip_choice.py), [passages.py](kiedy/core/passages.py), [status.py](kiedy/core/status.py).

1. **Dopasowanie do kursu.** Linia + brygada → kursy tej brygady → te, których okno czasowe obejmuje teraz
   (20 min przed pierwszym odjazdem, 40 min po ostatnim przyjeździe; plus najbliższy kurs, jeśli autobus
   stoi na jego przystanku początkowym, bo postoje na pętli trwają nawet 40 min) → te, których trasa
   (shape) przebiega ≤ 150 m od pojazdu → wybór kursu, przy którym pojazd jest najbliżej swojego rozkładu.
   Wybór jest „lepki”: zmienia się dopiero, gdy pojazd stanie na pętli końcowej i jest dostępny kolejny kurs,
   gdy skończy się okno czasowe albo gdy pojazd cofa się po trasie (zły kierunek).
2. **Kierunek.** Każdy odczyt jest rzutowany na trasę kursu (odległość wzdłuż trasy). Kierunek jest
   „potwierdzony”, gdy pojazd przesunął się do przodu ≥ 40 m i opuścił pętlę początkową; wcześniej status to
   „niepotwierdzony” (na stronie kursywa i przerywana obwódka).
3. **Przejazd przez przystanek.** Przystanek jest miniony, gdy pojazd jest > 50 m za nim wzdłuż trasy.
   Czas odjazdu: ostatni odczyt w promieniu 50 m, jeśli autobus tam stał (≥ 2 odczyty, ≥ 20 s); w przeciwnym
   razie interpolacja między odczytami przed i za przystankiem. Liczenie wzdłuż trasy obsługuje
   przystanki na żądanie (większość przystanków 134) i przeskoczenie przystanku między odczytami.
   Pętle: na początku kursu przystanek liczy się za opuszczony dopiero 200 m dalej (autobusy manewrują na
   pętli); na końcu przyjazd jest rejestrowany przy dojechaniu do przystanku albo zatrzymaniu się ≤ 200 m przed nim.
4. **Opóźnienie** = rzeczywisty odjazd z ostatnio minionego przystanku − odjazd rozkładowy (min, ujemne =
   przed czasem). Gdy autobus stoi na pętli po czasie odjazdu: opóźnienie narasta („jeszcze nie odjechał”).

Pojazdy bez dopasowania są pokazywane osobno z powodem (nieznana brygada, brak kursu w oknie czasowym, poza trasą).

## Baza (etap 1)

Tabela `pozycje` ([kiedy/adapter/sqlite_store.py](kiedy/adapter/sqlite_store.py)): każdy unikalny odczyt (pojazd, czas GPS) z wynikiem filtrów,
naszym dopasowaniem (`our_trip_id`, `match_status`, `match_reason`) i `trip_id` z GTFS-RT dla tego samego
pojazdu. Schemat docelowy etapu 2 (`przejazdy_przystankow`, `rozklady`) zostanie zaproponowany osobno.

## Narzędzia

- `python -m kiedy.app.replay data/recordings` – przepuszcza nagrane odpowiedzi API/GTFS-RT przez całą logikę.
