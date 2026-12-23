# Kiedy dojadę: opóźnienia autobusów ZTM Warszawa

Demo dla wybranych linii (na razie **134**, oba kierunki). Zbierane są też linie **326, 226, 132, 112**, które jeżdżą wieloma odcinkami trasy 134: ich przejazdy mówią, jak szybko jedzie się danym odcinkiem (patrz „Odcinki” niżej). Plan projektu: [PLAN.md](PLAN.md).
Stan: **etap 1** (opóźnienia na żywo) + zapis pozycji, rozkładu i przejazdów przez przystanki (początek etapu 2).

## Uruchomienie

Backend: Spring Boot (Java 25) + PostgreSQL/PostGIS. Monorepo:

| Katalog | Co |
|---|---|
| `backend/` | aplikacja Spring Boot (Maven, `./mvnw`), moduły `domain`, `core`, `adapter`, `app` |
| `frontend/` | strony: Vite + TypeScript + Preact, mapa Leaflet; budowane przez Maven do `frontend/dist` i serwowane przez backend jako `/static/**` |
| `db/migration/` | migracje Flyway (SQL) |
| `testdata/` | nagrane odpowiedzi API, wycinek GTFS linii 134, wyniki wzorcowe (`expected/`) |
| `analysis/` | miejsce na późniejszą analizę danych (Python) |
| `reference/python/` | pierwotna implementacja w Pythonie; wzorzec do porównania, zamrożony |

```bash
cp .env.example .env              # wpisz ZTM_API_KEY (i opcjonalnie CARTO_API_KEY); .env nie jest commitowany
docker compose up -d db           # PostgreSQL + PostGIS
cd backend && ./mvnw -pl app -am spring-boot:run
```

### Frontend

`./mvnw package` / `spring-boot:run` same budują stronę (frontend-maven-plugin instaluje własnego Node w `backend/adapter/target`).
Przy pracy nad stronami wygodniej uruchomić serwer Vite z odświeżaniem na żywo (backend musi działać na 8134):

```bash
cd frontend && npm install && npm run dev   # http://localhost:5173/ – te same adresy stron, /api idzie do backendu
```

Układ: `src/shared/` (typy JSON z backendu, formatowanie, kolory opóźnień, nagłówek i wspólne komponenty, `theme.css`),
`src/map/` (mapa i warstwa autobusów), `src/pages/<strona>/` (każda strona osobno). Typy w `src/shared/types.ts`
odpowiadają rekordom `WebJson`, `ScheduleJson`, `DiagJson` – przy zmianie JSON-a zmień oba. `npm run typecheck` sprawdza typy.
Pominięcie budowania strony w Mavenie: `-Dskip.installnodenpm -Dskip.npm`.

### Kolektor non stop (Docker)

```bash
cp .env.example .env              # jak wyżej
docker compose up -d --build      # baza + aplikacja (lokalnie buduje obraz; prod go pobiera z GHCR), restart: unless-stopped
docker compose logs -f app
```

Aplikacja odpytuje API co 15 s przez całą dobę i zapisuje pozycje linii z `kiedy.lines` do tabeli `positions`.
Kontenery wstają same po awarii i po restarcie maszyny (o ile demon Dockera startuje z systemem). Strona działa na
http://127.0.0.1:8134/ (tylko lokalnie; do udostępnienia na zewnątrz użyj reverse proxy).

GTFS: przy pierwszym starcie aplikacja sama pobiera go do `./data/gtfs`, a potem odświeża co noc o 3:30
(`kiedy.gtfs-refresh-cron`, strefa Europe/Warsaw) i bez restartu wczytuje nowy rozkład. Nowy plik jest
sprawdzany przed podmianą; przy błędzie pobierania zostaje poprzedni i błąd trafia do logu.

- http://localhost:8134/ – publiczna strona: mapa na żywo z wyborem chwili i odtwarzaniem, z panelem bocznym (autobusy, niedopasowane, trasa klikniętego) i wyborem linii (na telefonie panel jest arkuszem wysuwanym od dołu na mapę, a tabele pokazują tylko najważniejsze kolumny). Publiczne są też `/rozklad`, `/heatmapa` i `/autobus`; reszta wymaga na serwerze hasła (deploy/README.md). Przeglądarka, która otworzyła którąś stronę z hasłem, widzi na publicznych pełne menu i numery kursów.
- http://localhost:8134/app – planer podróży dla pasażerów: wybór przystanku początkowego i końcowego (nazwy bez numeru słupka), najbliższe autobusy jadące bez przesiadki z godziną odjazdu i przyjazdu, opóźnieniem i trasą na mapie z bieżącą pozycją autobusu (`GET /api/plan/stops`, `GET /api/plan?from=...&to=...[&at=...]`). Na razie tylko pierwsza linia z `kiedy.lines` (134). Przewidywane godziny liczy model z `Wiring.forecaster()` (`segments-v1`). Przy każdym kursie opóźnienie na przystanku docelowym w dwóch wersjach obok siebie, każda z ±: `naive-keep-delay-v1` (opóźnienie z ostatniego przystanku zostaje; ± = 1,6 × MAE tej metody z backtestu przy danym wyprzedzeniu, czyli ok. 80% przy błędach o rozkładzie normalnym) i `segments-v1` (± = połowa zakresu p10–p90 modelu). „Na żywo” tylko wtedy, gdy tracker ma dane o autobusie: jest na mapie albo minął przystanek w ciągu ostatnich 20 min.
- http://localhost:8134/dev – widok deweloperski: mapa i tabela opóźnień, kliknięcie pojazdu pokazuje przystanki kursu z czasami. Przycisk „Wybierz linie” w nagłówku otwiera listę zbieranych linii: które z nich widać na mapie i w tabelach (na żywo, w wybranej chwili i przy odtwarzaniu). Po otwarciu strony widać zawsze wszystkie linie z `kiedy.lines`, wybór nie jest zapamiętywany; przycisk „wszystkie” / „żadna” zaznacza lub odznacza wszystkie naraz.
- http://localhost:8134/rozklad – rozkład jazdy: wybór linii (na razie tylko 134), kierunku, przystanku, daty i godziny; wszystkie godziny z rozkładu, obok nagrane rzeczywiste czasy i opóźnienia oraz prognoza (dla minionych kursów zapisana ok. 15 min przed przyjazdem, z ✓/✗); publiczne `/api/schedule` liczy nowe prognozy tylko dla dziś i wczoraj, `/api/dev/schedule` dla każdego dnia (`GET /api/schedule/options`, `GET /api/schedule`).
- http://localhost:8134/diagnostyka – diagnostyka: które autobusy API zwraca (online / stary GPS / brak w API), kursy, które powinny jechać, a brygada milczy, historia ostatnich odpytań (z API, zapisane, duplikaty, błędy), stan bazy (w tym zapełnienie: rozmiar bazy i tabel, przyrost na dobę, pozycje według dnia) i rozkładu oraz ostatnie logi aplikacji z pamięci (`GET /api/diag`, `GET /api/diag/logs`). Wszystko od startu aplikacji – po restarcie historia odpytań i logi są puste.
- http://localhost:8134/agreement – zgodność naszego dopasowania kursu z GTFS-RT, przykłady niezgodności.

Dane, których nie ma w repozytorium (`data/` jest w `.gitignore`):

- `data/gtfs/` – rozpakowany GTFS Warszawy z https://mkuran.pl/gtfs/warsaw.zip (aktualizowany co noc).
  Aplikacja pobiera go sama, gdy katalogu brak, i odświeża co noc; można też rozpakować ręcznie.
  Ścieżkę zmienia zmienna `KIEDY_GTFS_DIR`.

Podkład mapy: CARTO od 2026-09-25 wydaje kafelki rastrowe tylko z kluczem (darmowy:
https://carto.com/basemaps/apikey, do 5 mln kafelków/mies. niekomercyjnie). Klucz trafia do przeglądarki,
więc w panelu CARTO ogranicz go do swoich hostów. Bez klucza strona używa kafelków OpenStreetMap
w szarości i przygaszonych.

Konfiguracja: [backend/app/src/main/resources/application.yml](backend/app/src/main/resources/application.yml)
(linie, interwał, filtry, progi dopasowania). Nic nie jest zaszyte w kodzie.

Testy: `cd backend && ./mvnw test` – działają na nagraniach z `testdata/`, bez sieci. Test z PostgreSQL
(`JdbcObservationStoreTest`, Testcontainers) wymaga Dockera i bez niego jest pomijany.

## Dwa opóźnienia

Mapa na żywo pokazuje osobno „Wzgl. rozkładu” (`delay_min`: rzeczywista minus rozkładowa godzina na ostatnim miniętym przystanku, razem ze spóźnionym wyjazdem z pętli) i „Na trasie” (`en_route_min`: ile z tego przybyło od pierwszego zmierzonego przystanku kursu, czyli o ile dłużej niż w rozkładzie trwa sam przejazd). Szczegóły kursu rozkładają pierwszą liczbę na opóźnienie przy odjeździe i stratę na trasie, także dla przeszłości. Gdy początku kursu nie zmierzono (np. po restarcie aplikacji), „Na trasie” liczy się od pierwszego zmierzonego przystanku i dymek to mówi.

## Brak sygnału

Autobus w trasie, od którego od ponad 3 min nie ma pozycji (`matching.signal-lost-s`), jest na mapie na żywo szary ze znakiem „?”, a tabela i szczegóły kursu pokazują „brak sygnału od …”, bez prognozy. Zostaje tak do godziny od ostatniej pozycji (`matching.signal-lost-shown-min`), potem znika. Gdy wróci na ten sam kurs, szczegóły pokazują, kiedy milczał. Postój na pętli się nie liczy, a czas liczony jest względem ostatniego udanego odpytania, więc awaria API nie oznacza wszystkich autobusów. Przerwy są pamiętane tylko na żywo, nie w bazie.

## Duże opóźnienia

Nowy kurs jest dopasowywany tylko w oknie od 20 min przed pierwszym odjazdem do 40 min po ostatnim przyjeździe (`matching.pre-min`, `post-min`). Kurs, na którym autobus już jedzie, zostaje jednak dopasowany dłużej: do `matching.sticky-post-min` (180 min) po rozkładowym przyjeździe na pętlę końcową. Dzięki temu autobus spóźniony o ponad 40 min nie wypada z kursu i nie robi się szary. Zmiana podnosi `MATCHER_VERSION` do 2, więc pozycje zapisane wcześniej mają wersję 1.

## Fałszywe „przed czasem”

`MATCHER_VERSION` 4. Trzy błędy dawały opóźnienia rzędu -40 min:

- autobus widziany na przystanku końcowym kursu, który się jeszcze nie zaczął (np. dojazd na początek trasy), „kończył” ten kurs; przyjazd liczy się teraz dopiero od planowej godziny rozpoczęcia kursu;
- autobus spóźniony o ponad pół odstępu między kursami trafiał na następny kurs jako „przed czasem”; przy wyborze kursu minuta przed czasem liczy się jak 3 min spóźnienia (`matching.early-weight`), a na kurs, względem którego autobus w trasie byłby ponad 10 min przed czasem (`matching.max-early-min`), nie trafia wcale;
- skok pozycji o kilka km dopisywał przystanki po drodze; odczyt dalej na trasie, niż pozwala `matching.max-progress-kmh`, jest pomijany.

Zapisane wcześniej pozycje i przejazdy zostają bez zmian (backfill uzupełnia tylko niedopasowane).

## Trasy „tam i z powrotem”

`MATCHER_VERSION` 5. Trasa, która wjeżdża w ulicę i wraca tą samą (np. 126 przy Marcelinie), ma tam dwa miejsca o kilka metrów od siebie. Tracker bierze to, które kontynuuje dotychczasową jazdę, a nie po prostu najbliższe; dla kursu, na którym autobus jeszcze nie jest, to, które najlepiej pasuje do rozkładu. Kurs porzucony z powodu cofania wraca do gry po `matching.backwards-window-s`, chyba że autobus ukończył już późniejszy. Autobus, który odjechał z pętli bez postoju, też przechodzi na następny kurs.

## Selektor czasu

Obok tytułu jest przełącznik „Na żywo” (włączony = widok na żywo, z czerwoną pulsującą kropką obok, wyłączony = szara nieruchoma kropka; wyłączenie przechodzi do widoku wybranej chwili, od bieżącej minuty). Dalej jest pole daty i godziny (czas Warszawy), przyciski ±5 min, odtwarzanie (▶) z suwakiem tempa (od czasu rzeczywistego do 1 s = 5 min).
Wyczyszczenie pola albo włączenie przełącznika „Na żywo” wraca do widoku na żywo; przyciski ±5 min, odtwarzanie, tempo i źródło pokazują się dopiero po wybraniu daty. Wybrany czas pokazuje:

- **przeszłość**: ostatnią zapisaną pozycję każdego autobusu (nie starszą niż 2 min) z tabeli `positions`, z opóźnieniem
  z ostatniego przystanku przed tą chwilą (`stop_passages`). Poza zakresem zebranych danych: „brak pozycji";
- **przyszłość**: rozkład z `timetable_*` (aplikacja zapisuje go na `kiedy.timetable-days-ahead` = 14 dni w przód: godzinę po starcie (domyślnie wyłączone, włącza `KIEDY_TIMETABLE_SAVE_AT_START=true` w `.env`; bez tego zapis dopiero po nocnym odświeżeniu) i po każdym nocnym odświeżeniu GTFS; dalsze dni pokażą „brak rozkładu") (białe kółko z numerem linii), a nie prognozę. Pozycja jest wyliczona z godzin
  odjazdów, po prostej między przystankami (tabele nie przechowują kształtu trasy).

Lista „dane: nagrane / tylko rozkład" pozwala pokazać rozkład także dla przeszłości. Endpoint: `GET /api/at?time=2026-12-06T12:00[&source=schedule]`
(bez przesunięcia = czas Warszawy). Odtwarzanie pobiera klatki co 30 s z `GET /api/frames?time=...&step=30&count=40` (do 120 klatek naraz) i płynnie przesuwa autobusy między nimi; wyliczone klatki za „teraz" to rozkład. W widoku „Na żywo” obok przełącznika jest wybór „rzeczywiste / wg rozkładu”: drugi tryb pokazuje, gdzie autobusy powinny być w tej chwili według rozkładu (na kształcie trasy, ze strzałką kierunku jazdy; kształty zapisują się do bazy razem z rozkładem, więc dla dni zapisanych przed tą zmianą autobus jedzie po prostej między przystankami do najbliższego nocnego odświeżenia) (odświeżane co 10 s, kropka jest wtedy szara, bo to nie są dane z GPS). Klik w autobus (lub wiersz tabeli) pokazuje rozkład jego kursu: przystanki, godziny z rozkładu i to, co autobus zmierzył do wybranej chwili (`GET /api/trip?trip_id=...&time=...`); trasa jest prosta między przystankami.

## Prognoza (model odcinków)

Port `Forecaster` (kurs + przystanek + chwila „as of" → przewidywana godzina z zakresem p10–p90) ma implementację `SegmentForecaster` (`core.forecast`, wpięty w `Wiring.forecaster()`, parametry w `kiedy.forecast` w `application.yml`). Trasa kursu to ciąg odcinków (dwa kolejne przystanki). Od ostatniego minionego przystanku (albo od odjazdu z pierwszego) model dodaje typowy czas przejazdu każdego odcinka: medianę z `segment_traversals` wszystkich zbieranych linii z ostatnich 28 dni przed dniem prognozy, dla typu dnia i półgodziny; przy zbyt małej liczbie przejazdów bierze szerszy przedział (półgodzina dowolnego dnia, typ dnia o dowolnej porze, całość), a w ostateczności czas z rozkładu. Odcinki, do których autobus zaraz dojedzie, dostają poprawkę na żywo: o ile wolniej lub szybciej niż zwykle przejechały je autobusy w ostatnich 30 min (waga maleje z odległością odcinka w czasie). Autobus przed czasem czeka na przystanku do odjazdu z rozkładu, a przystanek jeszcze nie miniony nie dostaje prognozy wcześniejszej niż „as of". Zakres p10–p90 sumuje rozrzuty odcinków jak niezależne, co daje go za wąski (opóźnienia sąsiednich odcinków idą razem), więc jest poszerzany do błędu zmierzonego w backteście dla danego wyprzedzenia (`kiedy.forecast.range-bands`; backtest drukuje gotowy blok do wklejenia, bez niego zakres jest tylko z rozrzutów odcinków). Model używa tylko danych sprzed chwili „as of", więc działa też dla przeszłości. Wydane prognozy zapisuje `ForecastRecordingService` (zadanie co 5 min, `kiedy.forecast.recording`): dla każdego autobusu na kursie prognozuje przystanki przed nim i zapisuje w tabeli `forecasts` (V4) te, do których zostało ok. 5, 15, 30 i 60 min, więc przystanek dostaje mniej więcej jedną prognozę na horyzont. Dzięki temu po przejeździe można porównać prognozę z `stop_passages`.

### Ocena prognozy (backtest)

Jednorazowe uruchomienie tego samego jara, jak backfill (tylko baza, tylko odczyt, raport w logu):

```bash
java -jar kiedy.jar --kiedy.evaluate.from=2026-12-08 --kiedy.evaluate.to=2026-12-14 [--kiedy.evaluate.lines=134]
```

Dla każdego przystanku zmierzonego z pewnym dopasowaniem i dla horyzontów 5, 15, 30 i 60 min przed rzeczywistym przejazdem pyta trzy modele z `core.forecast.forecaster`, co by wtedy prognozowały (widzą tylko przejazdy zmierzone do tej chwili): rozkład (`timetable`), naiwny (`naive-keep-delay-v1`, ten sam `NaiveForecaster` co w planerze: opóźnienie z ostatniego przystanku zostaje do końca; nie prognozuje, gdy autobus nie minął jeszcze żadnego przystanku albo ostatni pomiar jest starszy niż 20 min, więc ma mniej prognoz niż pozostałe) i model odcinków (`segments-v1`, z parametrami z `kiedy.forecast`). Raport: MAE, średni błąd (dodatni = prognoza za późna), odsetek w ±2 min, za wcześnie (czekasz) i za późno (autobus ucieka), a dla modelu z zakresem: jaki odsetek rzeczywistych czasów mieści się w p10–p90 (dobrze, gdy ok. 80%) i średnia szerokość zakresu. Wiersze dla wszystkich linii (`*`) i dla każdej osobno.

## Dopasowanie wsteczne (backfill)

Zapisane pozycje mają dopasowanie z chwili zapisu; tryb odtwarzania go nie liczy od nowa. Po poprawce matchera stare dziury (autobus „niedopasowany") można wypełnić jednorazowym uruchomieniem tego samego jara. Startuje tylko baza i rozkład (bez serwera, jobów, migracji i kluczy API) i kończy działanie:

```bash
java -jar kiedy.jar --kiedy.backfill.day=2026-12-10                      # sam raport, nic nie zapisuje
java -jar kiedy.jar --kiedy.backfill.day=2026-12-08 --kiedy.backfill.to=2026-12-10
java -jar kiedy.jar --kiedy.backfill.day=2026-12-10 --kiedy.backfill.apply=true   # zapis
```

Każdy pojazd z danego dnia (czas lokalny, doba 00:00–24:00) przechodzi od nowa przez tracker w kolejności czasu. Zmieniane są tylko wiersze `positions` bez `our_trip_id` (dostają kurs, status, powód i `matcher_version` = bieżąca); wiersze już dopasowane zostają. Do `stop_passages` trafiają przejazdy przystanków, których jeszcze nie było (zmierzony przystanek zachowuje pomiar). Zapis jest dozwolony tylko dla zakończonych dni, a jeden dzień to jedna transakcja; powtórzenie niczego nie psuje. Rozkład dnia pochodzi z kopii zapisanej w bazie (`timetable_*`, razem z kształtami tras); gdy jej brak, z pliku GTFS na dysku (`KIEDY_GTFS_DIR`). Kursy, których kształtu trasy nie zapisano (dni sprzed V5), są pomijane. Dzień bez rozkładu jest pomijany z ostrzeżeniem.

## Struktura kodu

Heksagonalnie, w czterech modułach Mavena (`backend/<moduł>`), z zależnościami tylko do środka:

| Moduł | Zależy od | Pakiety |
|---|---|---|
| `domain` | – | `domain`: tylko czysty model domenowy (rekordy, enumy, wartości), bez Springa |
| `core` | `domain` | `core`: porty, śledzenie, usługi `*Service`, konfiguracja |
| `adapter` | `core`, `domain` | `adapter`: kontrolery i strony, baza i migracje, API miasta, GTFS, harmonogram |
| `app` | `adapter` | `app`: uruchamialna aplikacja: `KiedyApplication` (main), `app.config` (składanie obiektów), zewnętrzna konfiguracja `application.yml` |

Granice modułów pilnuje Maven, a reguły w pakietach ArchUnit
([backend/app/src/test/java/pl/kiedydojade/architecture](backend/app/src/test/java/pl/kiedydojade/architecture)):
`DomainArchitectureRules` (`domain` nie zależy od `core`, adapterów, Springa, REST ani JPA; klasy z sufiksem
`Domain` leżą w `domain`), `CoreArchitectureRules` (`core` nie zależy od adapterów, REST, JPA ani Feign; porty i
śledzenie to czysta Java; `@Service` kończy się na `Service`), `AdapterArchitectureRules`.

Wewnątrz modułów pakiety są pogrupowane według funkcji: `bus` (autobusy na żywo i z historii), `parking`,
`timetable` (rozkład), `diagnostics`, `forecast`, `map`.

| Pakiet | Co zawiera |
|---|---|
| `domain.bus` | odczyt, pojazd, status dopasowania, przejazd przystanku, poll, statystyki zgodności, parametry logiki |
| `domain.parking` | parking, próbka wolnych miejsc, profil dnia |
| `domain.timetable` | kurs, przystanek kursu, rozkład dnia, tablica przystanku |
| `domain.geo`, `domain.time`, `domain.forecast` | geometria trasy, czas (`Times`), prognoza |
| `domain.enums` | wszystkie enumy domeny, także powtarzające się wartości: `MatchStatus`, `FilterVerdict`, `PassageMethod`, `FleetSource`, `Presence`, `GtfsFile`, `TimeFormat`, `Precision` |
| `core.bus.tracking` | filtr odczytów, śledzenie pojazdu (kroki: kandydaci, wybór kursu, przejazdy, status), `Processor`, `LiveTracking` (stan dnia, jeden poll), `Backfill` |
| `core.<funkcja>.port` | porty, np. `core.bus.port.PositionSource`, `core.parking.port.ParkingStore`, `core.timetable.port.TimetableSource`, `core.forecast.port.Forecaster` |
| `core.<funkcja>.service` | logika stron: klasy `*Service` i modele odpowiedzi, np. `core.bus.service.FleetService` (`WebJson` = dokładnie to, co czyta frontend), `core.parking.service.ParkingService` |
| `core.timetable` | `TimetableAhead` (rozkład na dziś i kolejne dni) |
| `core.forecast.forecaster` | wszystkie modele prognozy, każdy implementuje `core.forecast.port.Forecaster`: `TimetableForecaster` (sam rozkład), `NaiveForecaster` (opóźnienie zostaje), `SegmentForecaster` (model odcinków) |
| `core.forecast` | to, czego modele potrzebują i czym są oceniane: `SegmentBaseline` (typowe czasy odcinków), `ForecastEvaluation` (backtest), `PreloadedSegmentHistory` |
| `core.config` | `KiedyProperties` (`application.yml` → właściwości) |
| `adapter.cityapi.{bus,parking}` | API ZTM + GTFS-RT (na żywo) oraz nagrania; API parkingów |
| `adapter.gtfs` | rozkład z plików GTFS |
| `adapter.db.{bus,parking,timetable,diagnostics}` | PostgreSQL/PostGIS (JDBC) |
| `adapter.scheduler.{bus,parking}` | cykliczny poll autobusów i parkingów |
| `adapter.web.{bus,parking,planner,timetable,diagnostics}` | cienkie kontrolery: mapowanie HTTP, parametry, delegowanie do `core.<funkcja>.service` |
| `app` | `KiedyApplication`: `main`, start Springa nad wszystkimi modułami |
| `app.config` | składanie obiektów `core` i adapterów (`Wiring`), jednorazowy backfill |

Zgodność z implementacją w Pythonie sprawdza [ReferenceParityTest](backend/adapter/src/test/java/pl/kiedydojade/ReferenceParityTest.java):
te same nagrania i ten sam GTFS dają te same kursy, filtry, dopasowania, opóźnienia i przystanki co wzorzec
(`testdata/expected/*.jsonl`, generowane przez `reference/python/tools/export_golden.py`).

Pojazdy bez dopasowania są pokazywane osobno z powodem (nieznana brygada, brak kursu w oknie czasowym, poza trasą).

## Baza

Migracje w [db/migration](db/migration) (Flyway).

**Archiwum** ([deploy/archive.sh](deploy/archive.sh), cron na serwerze): co noc każdy zakończony dzień idzie jako CSV.gz na Google Drive, a dni starsze niż `ARCHIVE_KEEP_DAYS` (domyślnie 60) są kasowane z bazy dopiero po sprawdzeniu, że pliki dotarły. Konfiguracja i odtwarzanie: [deploy/README.md](deploy/README.md), „Archive”.

Trzy grupy tabel:

**`positions`** ([V1](db/migration/V1__positions.sql)): każdy unikalny odczyt (pojazd, czas GPS) z punktem
`geometry(Point, 4326)`, wynikiem filtrów, naszym dopasowaniem (`our_trip_id`, `match_status`, `match_reason`),
wersją logiki dopasowania (`matcher_version`, patrz `Processor.MATCHER_VERSION`) i `trip_id` z GTFS-RT dla tego
samego pojazdu. Surowiec; po `ARCHIVE_KEEP_DAYS` (60) dniach trafia już tylko do archiwum na Google Drive (niżej).

**`timetable_trips` + `timetable_stop_times`** ([V2](db/migration/V2__timetable_and_passages.sql), [V3](db/migration/V3__service_id_and_match_status.sql)): rozkład
każdego dnia (kursy, przystanki, godziny, położenie na trasie). GTFS jest co noc nadpisywany, więc historię
trzeba odczytywać względem własnej kopii. Każdy kurs ma `service_id` z feedu (np. `2026-12-06:NdS`; po
dwukropku rodzaj dnia: `PcS` powszedni, `PtS` piątek, `SbS` sobota, `NdS` niedziela lub święto), bo sama data nie
odróżnia święta w środku tygodnia od zwykłego dnia. Zapisywane przy każdym wczytaniu rozkładu dnia (start, północ,
nocne odświeżenie); ten sam dzień jest wtedy podmieniany na najnowszą wersję.

**`stop_passages`** (V2): po jednym wierszu na każdy przystanek, który autobus minął: kurs, przystanek, godzina
z rozkładu, godzina rzeczywista, opóźnienie w minutach, sposób ustalenia czasu (`dwell` / `interpolated` /
`arrival`) i pewność dopasowania kursu w chwili pomiaru (`match_status`: `confirmed` / `tentative`), żeby
prognoza mogła pominąć niepewne pomiary. Dane docelowe do prognoz, przechowywane bezterminowo (w bazie 60 dni, starsze w archiwum). Zapis razem z pozycjami w jednej transakcji.
Przystanek kursu jest mierzony raz (pierwszy pomiar zostaje). Przystanki minięte, zanim zaczęliśmy śledzić
pojazd (np. po restarcie aplikacji), nie mają wiersza, bo nie zmyślamy czasów.

**`segments` + `segment_traversals`** ([V7](db/migration/V7__segment_views.sql)): widoki, nic nowego nie jest
zbierane. Odcinek to dwa kolejne przystanki kursu (A → B); jeżdżą nim wszystkie linie, które mają te przystanki po sobie.
`segments` to graf odcinków z zapisanych rozkładów (długość, linie). `segment_traversals` to każdy zmierzony przejazd
odcinka: dwa kolejne przystanki kursu ze `stop_passages`, oba z `match_status = 'confirmed'`, z czasem przejazdu
`travel_s` (porównywalnym między liniami, w przeciwieństwie do opóźnienia) i typem dnia. Plan modelu: PLAN.md, etap 3,
„Model odcinków”.

```sql
SELECT from_stop, to_stop, extract(hour FROM started_at AT TIME ZONE 'Europe/Warsaw') AS h,
       percentile_cont(0.5) WITHIN GROUP (ORDER BY travel_s) AS median_s, count(*), array_agg(DISTINCT line)
FROM segment_traversals WHERE day_type = 'PcS'
GROUP BY 1, 2, 3 ORDER BY 1, 2, 3;
```

Przykład, średnie opóźnienie na przystankach kursów linii 134 w kierunku 0:

```sql
SELECT stop_id, round(avg(delay_min)::numeric, 1) AS avg_delay_min, count(*)
FROM stop_passages WHERE line = '134' AND direction_id = '0'
GROUP BY stop_id ORDER BY avg_delay_min DESC;
```

## Wzorzec w Pythonie

`reference/python/` – pierwotna implementacja (FastAPI + SQLite). Testy: `cd reference/python && ../../.venv/bin/python -m pytest`.
Wyniki wzorcowe odtwarza `python tools/export_golden.py` (z `--check` tylko porównuje).
