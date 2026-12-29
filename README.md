# Kiedy dojedzie?

Aplikacja o punktualności autobusów i tramwajów ZTM Warszawa. Co 15 sekund pobiera ich pozycje GPS z API miasta, sama dopasowuje każdy pojazd do kursu z rozkładu, liczy opóźnienia, zapisuje historię i na jej podstawie prognozuje godziny przyjazdu. Dodatkowo zbiera dane o wolnych miejscach na miejskich parkingach.

Ten dokument opisuje, co aplikacja robi i jak ją utrzymywać. Plan i historia decyzji projektowych są w [PLAN.md](PLAN.md) (miejscami opisuje starszy stan; przy rozbieżności obowiązuje kod).

**Spis treści:** [Funkcje](#funkcje) · [API](#api) · [Jak to liczymy](#jak-to-liczymy) · [Architektura](#architektura) · [Uruchomienie](#uruchomienie-lokalne) · [Konfiguracja](#konfiguracja) · [Baza danych](#baza-danych) · [Testy i CI](#testy-i-ci) · [Wdrożenie i utrzymanie](#wdrożenie-i-utrzymanie) · [Typowe zmiany](#typowe-zmiany-w-kodzie)

## Funkcje

### Strony

| Adres | Strona | Na serwerze | Plik w `frontend/` |
|---|---|---|---|
| `/` | Mapa na żywo | publiczna | `map.html`, `src/pages/map` |
| `/rozklad` | Rozkład jazdy | publiczna | `schedule.html`, `src/pages/schedule` |
| `/heatmapa` | Mapa cieplna | publiczna | `heatmap.html`, `src/pages/heatmap` |
| `/autobus` | Dzień brygady | publiczna | `bus.html`, `src/pages/bus` |
| `/o-projekcie` | O projekcie | publiczna | `about.html`, `src/pages/about` |
| `/polityka-prywatnosci` | Polityka prywatności | publiczna | `privacy.html`, `src/pages/privacy` |
| `/planer` | Planer podróży (`/app` to ta sama strona, za hasłem) | publiczna | `planner.html`, `src/pages/planner` |
| `/dev` | Mapa na żywo, widok deweloperski | hasło | `index.html`, `src/pages/live` |
| `/parkingi` | Miejsca parkingowe | hasło | `parking.html`, `src/pages/parking` |
| `/diagnostyka` | Diagnostyka | hasło | `diagnostics.html`, `src/pages/diagnostics` |
| `/agreement` | Zgodność z GTFS-RT | hasło | `agreement.html`, `src/pages/agreement` |

O tym, co jest publiczne, decyduje [deploy/Caddyfile](deploy/Caddyfile). Lokalnie (bez Caddy) wszystko jest otwarte. Stronę o nowym początku adresu dopisz tam też do listy pod `@unknown`, inaczej odpowie „nie ma takiej strony”.

Strony błędów (404, pozostałe 4xx, 5xx) to samodzielne pliki w `frontend/public/error/`. Spring Boot sam je wybiera dla przeglądarki, a API dalej odpowiada JSON-em.

Wspólne dla stron:

- interfejs po polsku i angielsku (przełącznik PL | EN; bez wyboru jest po polsku), jasny i ciemny motyw według ustawień systemu;
- te same kolory opóźnień: przed czasem (co najmniej 1 min), na czas (poniżej 1 min), 1–3, 3–6 i powyżej 6 min;
- publiczne strony mają zawsze krótkie menu. Widok deweloperski (pełne menu, numery kursów) wynika tylko z adresu: te same strony są pod `/dev/rozklad`, `/dev/heatmapa`, `/dev/autobus` i `/dev/o-projekcie`, za hasłem;
- licznik odwiedzin GoatCounter, dodawany przy budowaniu stron (`vite.config.ts`; nie liczy `localhost`);
- polityka prywatności (`/polityka-prywatnosci`, tekst w `frontend/src/pages/privacy/text.tsx`; link w „o projekcie” i w oknie „źródła danych”). Opisuje to, co robi kod, więc zmienia się razem z nim.

### Mapa na żywo (`/` i `/dev`)

- Autobusy i tramwaje wszystkich zbieranych linii (tramwaj ma czerwoną plakietkę, a numer pojazdu z literą T, bo numery taborowe tramwajów i autobusów się powtarzają). W kółku opóźnienie w minutach, na plakietce numer linii, strzałka pokazuje kierunek jazdy. Osobne oznaczenia mają: kierunek jeszcze niepotwierdzony, pozycja z rozkładu, brak sygnału i autobus niedopasowany do kursu.
- **Wybór linii** z wyszukiwarką i przyciskami „wszystkie” / „żadna”. Filtruje mapę i tabele. Po otwarciu strony widać zawsze wszystkie linie; trasy rysują się przy wyborze do 10 linii.
- **Gdy miasto nie udostępnia pozycji** (odpytania się nie udają i ostatnie udane jest starsze niż minuta), mapa na żywo sama pokazuje autobusy według rozkładu, z czerwonym komunikatem „API ZTM jest offline” w górnym pasku, i wraca do GPS, gdy dane wrócą. Treść błędu widać tylko w diagnostyce.
- **Panel boczny** (na telefonie arkusz wysuwany od dołu): Pojazdy, Niedopasowane (z powodem) i Szczegóły kursu.
- **Szczegóły kursu** po kliknięciu autobusu lub wiersza: trasa i przystanki na mapie, godziny z rozkładu i zmierzone, opóźnienia, prognoza na dalsze przystanki, wykres opóźnienia i link do całego dnia pojazdu. Przy minionych przystankach widać prognozę sprzed ok. 15 min z oceną ✓ lub ✗.
- **Przełącznik „Na żywo”.** Włączony pokazuje dane bieżące, z wyborem „rzeczywiste” albo „wg rozkładu” (gdzie autobusy powinny być teraz). Wyłączony otwiera wybór daty i godziny (czas Warszawy) z przyciskami ±5 min.
- **Odtwarzanie** od wybranej chwili, w tempie od czasu rzeczywistego do 1 s = 5 min. Przeszłość pochodzi z nagranych pozycji, przyszłość z rozkładu. Listą „źródło pozycji” można wymusić sam rozkład.

`/dev` różni się od publicznej mapy tym, że pokazuje numery kursów, porównanie z GTFS-RT, zmierzone godziny z sekundami i sposobem ich ustalenia oraz prognozę dla dowolnego dnia (publicznie tylko dla dziś i wczoraj).

### Rozkład jazdy (`/rozklad`)

Tablica jednej linii, kierunku i przystanku na wybrany dzień i godzinę (albo na żywo, odświeżana co 15 s):

- godziny z rozkładu i rzeczywisty czas przejazdu (pod /dev także sposób jego ustalenia);
- „Wzgl. rozkładu” i „Na trasie” (patrz [Dwa opóźnienia](#dwa-opóźnienia));
- prognoza jako godzina przyjazdu z przedziałem pod nią, a dla minionych kursów ✓ lub ✗;
- wyróżniony najbliższy kurs, podsumowanie dnia (liczba kursów, zmierzone, średnie i największe opóźnienie);
- link z numeru brygady do „Dnia brygady”.

Dane są tylko dla dni, których rozkład zapisano w bazie.

### Mapa cieplna (`/heatmapa`)

Gdzie autobusy tracą czas. Każdy odcinek między dwoma kolejnymi przystankami, wspólny dla wszystkich linii, jest pokolorowany według mediany czasu przejazdu w porównaniu z typowym czasem z całej doby albo z rozkładem. Filtry: typ dnia, godziny (suwak i gotowe przedziały), zakres dat (najwyżej 92 dni), linia. Filtr zapisuje się w adresie, więc widok można wysłać linkiem. Obok jest lista 15 odcinków z największą stratą. Linia przerywana oznacza mniej niż 5 przejazdów.

### Dzień brygady (`/autobus`)

Opóźnienie jednego pojazdu przez cały dzień: wybór dnia, linii i autobusu, wykres ze wszystkimi kursami (przeciągnięciem można przybliżyć), statystyki, trafność prognoz i tabela kursów. Adres `?vehicle=1710&date=2026-12-06` prowadzi prosto do pojazdu. Dzisiejszy dzień odświeża się co 60 s. Linię wybiera się z siatki numerów z wyszukiwarką (tramwaje i autobusy osobno), tak samo jak w rozkładzie i na mapie cieplnej. Gdy wybranego dnia nie ma zapisanych kursów, strona mówi to wprost i proponuje poprzedni dzień.

### Planer podróży (`/planer`)

Połączenia metrem, tramwajem i autobusem między dwoma przystankami, z najwyżej 3 przesiadkami i dojściami pieszo.

- **Wybór przystanku:** wyszukiwarka działa bez polskich znaków, ze skrótami i drobnymi literówkami, a pokazuje rodzaje pojazdów i linie. Przystanek można też wskazać na mapie, wybrać z ostatnich albo poszukać najbliższych (położenie zostaje w przeglądarce).
- **Opcje:** czym jechać (metro, tramwaj, autobus), ile najwyżej przesiadek i ile zapasu na przesiadkę. Ostatnie opcje pamięta przeglądarka.
- **Dwa czasy:** przy każdym połączeniu czas rozkładowy i przewidywany, różnica między nimi i zakres godziny przyjazdu. Szczegóły pokazują każdy odcinek, numer słupka przy każdym przystanku, przystanki po drodze, ostatnią pozycję pojazdu i typowe opóźnienie z poprzednich dni.
- **Adres:** wybór zapisuje się po `#`, więc widok można wysłać linkiem.

Jak to działa (`core.planner`):

1. `GtfsNetworkSource` czyta z GTFS cały rozkład od wczoraj do 7 dni w przód do pamięci (ok. 50 MB). Słupki o wspólnych pierwszych czterech cyfrach numeru to jedno miejsce; przejść można między słupkami jednego miejsca i między miejscami do 300 m.
2. `LiveTimes` nakłada na rozkład prognozę (`Forecaster`) z pozycji pojazdów. Dotyczy to dzisiejszych kursów, a w nocy także najbliższych 3 godzin następnego dnia.
3. `Raptor` szuka po czasach przewidywanych, więc spóźniony autobus, który jeszcze nie przyjechał, jest do złapania, a zerwana przesiadka odpada.

Ograniczenia: metro nie podaje pozycji, a w GTFS ma tylko częstotliwość kursowania, więc jego godziny są przybliżone. Pociągów (SKM, KM, WKD) nie ma. Dla innego dnia jest sam rozkład.

### Parkingi (`/parkingi`)

Wolne miejsca teraz (sortowanie po nazwie, liczbie wolnych, zapełnieniu) oraz wykres dnia: typowy przebieg dla dnia tygodnia z zakresem 10–90 percentyla i rzeczywisty przebieg wybranej daty. Odczyt starszy niż 15 min jest oznaczony jako nieaktualny.

### Diagnostyka (`/diagnostyka`) i zgodność z GTFS-RT (`/agreement`)

Diagnostyka pokazuje: stan odpytywania API, autobusy widziane przez API (online, stary GPS, brak w API), kursy, które powinny jechać, a brygada milczy, ostatnie odpytania, rozmiar bazy i tabel z przyrostem na dobę, załadowany i zapisane dni rozkładu oraz ostatnie 1500 linii logu z pamięci. Historia odpytań i logi znikają po restarcie.

`/agreement` porównuje nasze dopasowanie pojazdu do kursu z niezależnym GTFS-RT z mkuran.pl: odsetek zgodnych, pokrycie, powody braku dopasowania, filtry odczytów i przykłady różnic. GTFS-RT służy tylko do tego porównania.

### O projekcie (`/o-projekcie`)

Krótki opis projektu i link do autora, po polsku i angielsku. Tekst edytuje się w `frontend/src/pages/about/text.tsx`.

### Wyszukiwarki i asystenci AI

Publiczne strony mają w samym HTML (bez JavaScriptu) tytuł, opis, adres kanoniczny, znaczniki Open Graph oraz nagłówek z kilkoma zdaniami i linkami. Teksty są w `seo` w `frontend/src/i18n/pl.ts` i `en.ts`, wstawia je `vite.config.ts`. Adres serwisu (`__ORIGIN__`) uzupełnia serwer z `kiedy.public-url` (w Dockerze `https://DOMAIN`). `/robots.txt` i `/sitemap.xml` generuje `SeoController`. Nową publiczną stronę dopisz w obu miejscach: `publicPages` w `vite.config.ts` i `SeoController`. `/autobus` ma `noindex` i nie ma go w sitemapie, żeby z wyszukiwarki trafiało się na mapę.

### Zadania w tle

| Zadanie | Kiedy | Co robi |
|---|---|---|
| `PollJob` | co 15 s | pobiera pozycje, filtruje, dopasowuje, zapisuje pozycje i przejazdy przez przystanki |
| `ParkingJob` | co 2 min | zapisuje wolne miejsca na parkingach |
| `GtfsRefreshJob` | 3:30 w nocy | pobiera nowy GTFS, podmienia rozkład bez restartu i zapisuje rozkład na 7 dni w przód |
| `GtfsRefreshJob` (naprawa) | co 30 min | gdy załadowany rozkład nie ma kursów na dziś, pobiera GTFS ponownie |
| `ForecastRecordingJob` | co 5 min | zapisuje prognozy na ok. 5, 15, 30 i 60 min w przód, żeby można je było porównać z rzeczywistością |
| `ForecastWarmupJob` | po starcie i przed północą | ładuje do pamięci typowe czasy odcinków (sprawdza co minutę) |
| `PlannerTimetableJob` | po starcie i po każdym nowym rozkładzie | ładuje do pamięci rozkład metra, tramwajów i autobusów dla planera (sprawdza co 20 s, trwa ok. 7 s) |
| `SegmentCrossingsJob` | co 10 min | przygotowuje dane mapy cieplnej (`segment_crossings`) |

## API

Endpointy zwracają JSON z nazwami pól w `snake_case`. Czas bez przesunięcia to czas Warszawy. Język tekstów wynika z nagłówka `Accept-Language`.

| Endpoint | Co zwraca | Dostęp |
|---|---|---|
| `GET /api/live` | flota na żywo | publiczny |
| `GET /api/at?time=&source=` | flota w wybranej chwili (`source`: `recorded` / `schedule`) | publiczny |
| `GET /api/frames?time=&step=&count=&source=` | klatki do odtwarzania (`step` 5–600 s, `count` do 40) | publiczny |
| `GET /api/map`, `GET /api/routes?lines=` | podkład mapy, trasy linii | publiczny |
| `GET /api/vehicle/{id}` | kurs pojazdu na żywo | publiczny |
| `GET /api/vehicle/{id}/day?date=` | cały dzień pojazdu | publiczny |
| `GET /api/vehicles?date=` | pojazdy z danego dnia | publiczny |
| `GET /api/line/{line}/day?date=` | wszystkie brygady linii w danym dniu | publiczny |
| `GET /api/trip?trip_id=&time=` | zapisany kurs w wybranej chwili | publiczny |
| `GET /api/schedule/options`, `GET /api/schedule?line=&direction=&stop=&at=` | tablica przystankowa | publiczny |
| `GET /api/segments`, `GET /api/segments/heat?from=&to=&days=&slot_from=&slot_to=&line=` | mapa cieplna (`days`: `weekday`, `saturday`, `sunday`, `all`; sloty to półgodziny 0–48) | publiczny |
| `GET /api/plan/stops` | przystanki do wyboru w planerze, z liniami i położeniem | publiczny |
| `GET /api/plan?from=&to=&at=&modes=&changes=&margin=` | połączenia między przystankami (`from`, `to`: `id` z listy powyżej; bez `at` od teraz; `modes`: np. `metro,tram`, `changes`: najwyżej tyle przesiadek 0–3, `margin`: minuty zapasu przy przesiadce 1–30): godziny rozkładowe i przewidywane | publiczny |
| `GET /api/plan/usual?line=&direction=&stop=&scheduled=` | opóźnienia tego kursu na tym przystanku w poprzednich dniach (`scheduled`: sekundy epoki) | publiczny |
| `GET /health` | `200 ok`, gdy napływają nowe odczyty, inaczej `503` | publiczny |
| `GET /api/dev/trip`, `GET /api/dev/schedule` | jak wyżej, z prognozą dla dowolnego dnia | hasło |
| `GET /api/parking`, `GET /api/parking/chart?lot=&weekday=&date=` | parkingi | hasło |
| `GET /api/diag`, `GET /api/diag/logs?level=&limit=` | diagnostyka | hasło |
| `GET /api/agreement?since=` | porównanie z GTFS-RT | hasło |

**Ochrona przed przeciążeniem** (`kiedy.web`): ciężkie zapytania są obsługiwane najwyżej po 4 naraz (dalsze dostają `503`) i po 2 z jednego adresu (`429`), oba z `Retry-After`. Strony czytają bazę przez osobną pulę połączeń z limitem 10 s na zapytanie, więc nie blokują zbierania danych. Domyślny widok mapy cieplnej, gotowy w pamięci, nie liczy się do limitu (`UsualHeatmapFilter`). Lista ciężkich ścieżek jest w `HeavyRequestLimit`; lista przystanków planera (`/api/plan/stops`) jest gotowa w pamięci, więc też się nie liczy, a diagnostyka (`/api/diag`) nie jest limitowana, bo jest za hasłem.

## Jak to liczymy

### Źródła danych

| Źródło | Do czego | Klucz |
|---|---|---|
| API Warszawy (`dane.um.warszawa.pl`), pozycje autobusów (`type` 1) i tramwajów (`type` 2) | pozycje GPS | `ZTM_API_KEY` |
| API Warszawy, wolne miejsca na parkingach | parkingi | ten sam |
| [GTFS Warszawy](https://mkuran.pl/gtfs/warsaw.zip) (mkuran.pl) | rozkład i kształty tras | bez klucza |
| GTFS-RT z mkuran.pl | tylko porównanie z naszym dopasowaniem | bez klucza |
| CARTO albo OpenStreetMap | podkład mapy | `CARTO_API_KEY` (opcjonalny) |

### Od odczytu do opóźnienia

1. **Filtr** (`ReadingFilter`): odrzuca duplikaty, odczyty starsze niż 5 min i skoki GPS wymagające ponad 80 km/h.
2. **Dopasowanie** (`VehicleTracker`, `TripChoice`): linia i brygada wskazują kursy, a czas, położenie na trasie i kierunek ruchu wybierają jeden. Wynik to `confirmed`, `tentative` (kierunek niepotwierdzony) albo `unmatched` z powodem.
3. **Przejazdy** (`Passages`): chwila minięcia przystanku to odjazd po postoju, interpolacja między odczytami albo przyjazd na pętlę. Przystanków sprzed rozpoczęcia śledzenia nie uzupełniamy zgadywaniem.
4. **Opóźnienie:** czas rzeczywisty minus rozkładowy na ostatnim miniętym przystanku. Minus oznacza jazdę przed czasem.

Zasady, które łatwo przeoczyć przy zmianach (progi w `kiedy.matching`):

- nowy kurs można wybrać od 20 min przed pierwszym odjazdem do 40 min po ostatnim przyjeździe, ale kurs, na którym autobus już jest, trzyma się do 180 min po przyjeździe, żeby duże opóźnienie go nie zrywało;
- przy wyborze kursu minuta przed czasem waży jak 3 min spóźnienia, a kurs, względem którego autobus byłby ponad 10 min przed czasem, odpada;
- odczyt, który przesunąłby autobus po trasie szybciej niż 80 km/h, jest pomijany;
- gdy trasa dwa razy używa tej samej ulicy, wybierane jest miejsce zgodne z dotychczasową jazdą;
- autobus nie może „zakończyć” kursu, który się jeszcze nie zaczął.

Po zmianie logiki, która zmienia wyniki, podnieś `Processor.MATCHER_VERSION` (teraz 5). Numer jest zapisywany przy każdej pozycji.

### Dwa opóźnienia

- **Wzgl. rozkładu** (`delay_min`): opóźnienie na ostatnim miniętym przystanku, razem ze spóźnionym wyjazdem z pętli.
- **Na trasie** (`en_route_min`): ile przybyło od pierwszego zmierzonego przystanku, czyli o ile dłużej niż w rozkładzie trwa sam przejazd.

### Brak sygnału

Autobus w trasie bez nowej pozycji od ponad 3 min jest na mapie szary ze znakiem „?”, bez prognozy. Po godzinie znika. Postój na pętli się nie liczy, a czas mierzony jest względem ostatniego udanego odpytania, więc awaria API nie oznacza wszystkich autobusów. Przerwy są pamiętane tylko w pamięci.

### Pozycje „z rozkładu”

Dla przyszłości i trybu „wg rozkładu” pozycja jest wyliczana z godzin odjazdów, po zapisanym kształcie trasy (gdy go brak, po prostej między przystankami). To plan, nie prognoza.

### Prognoza

Port `Forecaster` (kurs, przystanek, chwila „as of” → godzina z zakresem p10–p90) ma trzy implementacje w `core.forecast.forecaster`:

| Model | Opis |
|---|---|
| `SegmentForecaster` (`segments-v1`) | używany w aplikacji, wybierany w `Wiring.forecaster()` |
| `NaiveForecaster` (`naive-keep-delay-v1`) | opóźnienie z ostatniego przystanku zostaje do końca; porównanie w backteście |
| `TimetableForecaster` | sam rozkład; punkt odniesienia w backteście |

Model odcinków od ostatniego miniętego przystanku dodaje medianę czasu przejazdu każdego odcinka (wszystkie linie, ostatnie 28 dni, ten sam typ dnia i półgodzina; przy mniej niż 5 przejazdach szerszy przedział, na końcu rozkład). Najbliższe odcinki dostają poprawkę z przejazdów z ostatnich 30 min. Autobus przed czasem czeka do rozkładowego odjazdu. Zakres p10–p90 jest nie węższy niż błąd zmierzony w backteście (`kiedy.forecast.range-bands`). Model widzi tylko dane sprzed chwili „as of”.

Znane uproszczenie: dla kursu, który jeszcze nie wyjechał, zakładany jest punktualny odjazd.

## Architektura

```mermaid
flowchart LR
  ZTM[API ZTM] --> APP[Spring Boot]
  GTFS[GTFS mkuran.pl] --> APP
  RT[GTFS-RT] -. porównanie .-> APP
  APP <--> DB[(PostgreSQL + PostGIS)]
  APP --> CADDY[Caddy: HTTPS i hasło] --> WEB[strony Preact + Leaflet]
```

Backend: Java 25, Spring Boot 4, Flyway, JDBC. Frontend: TypeScript, Preact, Vite, Leaflet. Frontend jest budowany do `frontend/dist`, pakowany do jara i serwowany jako `/static/**`.

| Katalog | Zawartość |
|---|---|
| `backend/` | aplikacja (Maven), moduły `domain`, `core`, `adapter`, `app` |
| `frontend/` | strony |
| `db/migration/` | migracje Flyway |
| `deploy/` | Caddyfile, skrypt wdrożenia, test dostępu |
| `testdata/` | nagrane odpowiedzi API, wycinek GTFS linii 134, wyniki wzorcowe (`expected/`) |
| `analysis/` | miejsce na analizę danych; na razie puste |
| `.github/` | CI, skan bezpieczeństwa, wdrożenie, Dependabot |

### Moduły backendu

Architektura heksagonalna, zależności tylko do środka:

| Moduł | Zależy od | Zawartość (`pl.kiedydojade.*`) |
|---|---|---|
| `domain` | – | rekordy i enumy, geometria, czas (`Times`); bez Springa |
| `core` | `domain` | porty (`core.<funkcja>.port`), śledzenie (`core.bus.tracking`), usługi (`*Service`), modele prognozy, `KiedyProperties` |
| `adapter` | `core`, `domain` | kontrolery (`adapter.web`), baza (`adapter.db`), API miasta, GTFS, harmonogram |
| `app` | `adapter` | `KiedyApplication`, składanie obiektów (`app.config.Wiring`), `application.yml`, backfill i backtest |

Funkcje (`bus`, `parking`, `timetable`, `diagnostics`, `forecast`, `heatmap`, `planner`, `map`) mają w modułach własne pakiety. Granice pilnują Maven i reguły ArchUnit w [backend/app/src/test/java/pl/kiedydojade/architecture](backend/app/src/test/java/pl/kiedydojade/architecture).

Stan bieżący (trackery pojazdów, rozkład, ostatnie odpytania) żyje w pamięci w `LiveTracking`, więc aplikacja jest przewidziana jako **jedna instancja**. Po restarcie śledzenie zaczyna się od nowa.

### Frontend

- `src/shared/`: typy JSON, pobieranie danych, formatowanie, kolory opóźnień, wspólne komponenty, `theme.css`;
- `src/map/`: mapa, warstwy autobusów i odcinków;
- `src/pages/<strona>/`: po katalogu na stronę. Publiczna mapa i `/dev` współdzielą kod z `pages/live`;
- `src/i18n/pl.ts`, `en.ts`: wszystkie teksty. Brak tłumaczenia w `en.ts` to błąd kompilacji.

Typy w `src/shared/types.ts` odpowiadają rekordom `*Json` w `core`. Przy zmianie JSON-a zmień obie strony.

## Uruchomienie lokalne

**Potrzebne:** JDK 25, Docker z Compose, klucz do API Warszawy (darmowy, po rejestracji na https://api.um.warszawa.pl). Node jest potrzebny tylko do pracy nad frontendem z `npm run dev`; Maven pobiera własny.

```bash
cp .env.example .env
```

W `.env` wpisz `ZTM_API_KEY`. Uzupełnij też `DOMAIN`, `AUTH_USER` i `AUTH_HASH` (lokalnie wystarczy np. `localhost`, `dev`, `dev`): Compose sprawdza cały plik i bez nich nie uruchomi nawet samej bazy.

```bash
docker compose up -d db                       # baza
cd backend && ./mvnw -pl app -am spring-boot:run
```

Strona: http://localhost:8134/. Migracje wykonują się przy starcie. Jeśli brakuje `data/gtfs`, aplikacja najpierw pobiera GTFS.

Cała aplikacja w Dockerze, z obrazem zbudowanym lokalnie (bez Caddy):

```bash
docker compose build app && docker compose up -d app
docker compose logs -f app
```

Frontend z odświeżaniem na żywo (backend musi działać na 8134):

```bash
cd frontend && npm install && npm run dev     # http://localhost:5173/
npm run typecheck
```

Gdy `frontend/dist` jest aktualny albo niepotrzebny, budowanie frontendu w Mavenie pomija `-Dskip.installnodenpm -Dskip.npm`.

Historia, prognozy i mapa cieplna potrzebują zebranych danych, więc na świeżej bazie są puste. Rozkład na kolejne dni zapisuje się dopiero w nocy; żeby zapisał się minutę po starcie, ustaw `KIEDY_TIMETABLE_SAVE_AT_START=true`.

## Konfiguracja

Całość w [backend/app/src/main/resources/application.yml](backend/app/src/main/resources/application.yml). Każdy klucz można nadpisać zmienną środowiskową Springa albo argumentem (`--kiedy.poll-interval=30s`).

### Zmienne środowiskowe i `.env`

| Zmienna | Znaczenie |
|---|---|
| `ZTM_API_KEY` | **wymagana**; bez niej aplikacja nie wystartuje |
| `CARTO_API_KEY` | kafelki CARTO; bez niej przygaszone kafelki OpenStreetMap. Klucz trafia do przeglądarki, więc ogranicz go w panelu CARTO do swoich hostów |
| `KIEDY_DB_URL`, `KIEDY_DB_USER`, `KIEDY_DB_PASSWORD` | baza (domyślnie `localhost:5432/kiedy`, `kiedy`/`kiedy`) |
| `KIEDY_GTFS_DIR` | katalog z rozpakowanym GTFS (domyślnie `data/gtfs`) |
| `KIEDY_TIMETABLE_SAVE_AT_START` | zapis przyszłych dni rozkładu także po starcie |
| `DOMAIN`, `AUTH_USER`, `AUTH_HASH` | Caddy: domena i hasło do stron prywatnych |
| `ARCHIVE_REMOTE`, `ARCHIVE_KEEP_DAYS`, `ARCHIVE_KEEP_DAYS_POSITIONS`, `ARCHIVE_KEEP_DAYS_FORECASTS`, `ARCHIVE_PING_URL` | archiwum (pliki CSV.gz) (`deploy/archive.sh`; aplikacja czyta je tylko po to, by napisać na stronach, z ilu dni jest historia) |

`.env` i `data/` nie trafiają do repozytorium.

### Najważniejsze klucze `kiedy.*`

| Klucz | Znaczenie |
|---|---|
| `lines` | zbierane linie (teraz praktycznie wszystkie autobusowe i tramwajowe; numer poniżej 100 to tramwaj). Pierwsza jest domyślna na rozkładzie |
| `collection-hours` | godziny zbierania; pusta lista to cała doba |
| `poll-interval` | co ile odpytywać API |
| `timetable-days-ahead` | ile dni rozkładu zapisywać w przód (7) |
| `gtfs-url`, `gtfs-refresh-cron` | skąd i kiedy pobierać rozkład |
| `filters.*`, `matching.*` | progi filtrów i dopasowania |
| `forecast.*` | model odcinków, pasma niepewności, zapis prognoz |
| `web.*` | limity zapytań |
| `parking.*` | zbieranie parkingów |
| `basemap.*` | podkład mapy |
| `polling-enabled` | `false` wyłącza zadania związane z autobusami (bez wpisu: włączone) |

## Baza danych

PostgreSQL z PostGIS. Schemat zmieniają tylko migracje w [db/migration](db/migration) (`V<n>__opis.sql`). Wykonanej migracji nie edytuj, dodaj następną. Teksty w bazie są po angielsku.

| Tabela lub widok | Zawartość |
|---|---|
| `positions` | każdy unikalny odczyt GPS z wynikiem filtrów, dopasowaniem, powodem, `matcher_version` i kursem z GTFS-RT |
| `stop_passages` | przejazdy przez przystanki: czas rozkładowy i rzeczywisty, opóźnienie, metoda, pewność. **Najcenniejsze dane** |
| `timetable_trips`, `timetable_stop_times` | kopia rozkładu każdego dnia, bo GTFS jest co noc nadpisywany |
| `timetable_shapes` | kształty tras |
| `forecasts` | wydane prognozy |
| `segments`, `segment_traversals` | widoki: odcinki i zmierzone przejazdy (tylko `confirmed`) |
| `segment_crossings`, `segment_crossing_days` | przeliczone przejazdy dla mapy cieplnej (wiersz na dzień, linię i odcinek, przejazdy w tablicach); można odtworzyć |
| `parking_lots`, `parking_readings` | parkingi |

`service_id` kursu niesie rodzaj dnia (`PcS` powszedni, `PtS` piątek, `SbS` sobota, `NdS` niedziela lub święto).

**Retencja:** w bazie zostają pozycje i prognozy z 3 dni, a reszta z 30 (`ARCHIVE_KEEP_DAYS*`), starsze są tylko w archiwum (pliki CSV.gz) (niżej, „Kopie i miejsce na dysku”). Działa dopiero po skonfigurowaniu archiwum na serwerze; bez tego baza tylko rośnie. Tempo widać w diagnostyce.

Przykład zapytania, średnie opóźnienie na przystankach linii 134 w kierunku 0:

```sql
SELECT stop_id, round(avg(delay_min)::numeric, 1) AS avg_delay_min, count(*)
FROM stop_passages WHERE line = '134' AND direction_id = '0'
GROUP BY stop_id ORDER BY avg_delay_min DESC;
```

## Testy i CI

```bash
cd backend && ./mvnw test        # testy
cd backend && ./mvnw verify      # to, co uruchamia CI
```

Testy działają na nagraniach z `testdata/` i nie łączą się z API. Testy bazy używają Testcontainers: bez Dockera są pomijane, więc zielony wynik bez Dockera nie sprawdza SQL.

[ReferenceParityTest](backend/adapter/src/test/java/pl/kiedydojade/ReferenceParityTest.java) odtwarza nagrania i porównuje kursy, filtry, dopasowania, opóźnienia i przystanki z `testdata/expected/*.jsonl`. Wzorzec powstał w pierwotnej implementacji w Pythonie, której nie ma już w repozytorium. Jeśli celowo zmieniasz logikę dopasowania i test przestaje przechodzić, zaktualizuj pliki wzorcowe po przejrzeniu różnic.

| Workflow | Kiedy | Co |
|---|---|---|
| `ci.yml` | PR i push na `main` i `develop` | `mvn verify`, budowa obrazu, start aplikacji, `deploy/check-access.sh`; job `archive` uruchamia `deploy/test-archive.sh` na prawdziwej bazie |
| `security.yml` | PR, push na `main`, co poniedziałek | CodeQL i Trivy (obraz, sekrety, konfiguracja); wyniki w zakładce Security |
| `deploy-dev.yml` | push na `develop` | obraz `:dev` i restart na serwerze deweloperskim |
| `deploy-prod.yml` | publikacja release'u | obraz `:prod`, restart na produkcji, merge release'u do `main` |

Dependabot co tydzień otwiera PR-y z aktualizacjami (Maven, npm, Docker, Compose, Actions). Nowej głównej wersji PostgreSQL nie proponuje, bo wymaga ręcznej migracji danych.

## Wdrożenie i utrzymanie

Pełna instrukcja serwera: [deploy/README.md](deploy/README.md).

**Gałęzie:** funkcje → `develop` (automatycznie na dev) → `release/x.y.z` → opublikowany release (na prod) → `main`.

**Wydanie:** GitHub → Releases → nowy tag `vx.y.z` z gałęzi `release/x.y.z` → Publish release. Obraz buduje GitHub, serwer tylko go pobiera. `deploy/deploy.sh` robi na serwerze `git reset --hard` na swoją gałąź (`prod` albo `develop`), więc ręczne zmiany w plikach śledzonych przez git przepadają. Po zmianie samego `deploy.sh` zainstaluj go na serwerze ponownie.

**Nowa publiczna ścieżka** wymaga dopisania do wyrażenia w `deploy/Caddyfile` i do `deploy/check-access.sh`. Domyślnie wszystko jest za hasłem.

### Monitoring

Zewnętrzny monitor powinien sprawdzać `https://<domena>/health`: `503` pojawia się po 10 minutach bez nowego odczytu.

| Objaw | Gdzie patrzeć |
|---|---|
| `/health` zwraca `503` | `/diagnostyka` (ostatni błąd, odpytania, logi) albo `docker compose logs app`: API miasta, klucz, baza, rozkład |
| brak kursów na dziś, wszystko niedopasowane | rozkład w diagnostyce; aplikacja sama ponawia pobranie co 30 min |
| pojazd niedopasowany | powód w zakładce „Niedopasowane” |
| strony zwracają `429` / `503` | limity `kiedy.web` |
| aplikacja się restartuje | brak pamięci: JVM kończy się przy `OutOfMemoryError` i Docker ją wznawia; limity w `docker-compose.yml` |
| pusta mapa cieplna lub prognozy | za mało danych albo nie działa `SegmentCrossingsJob` (logi) |

### Kopie i miejsce na dysku

Baza leży w wolumenie `pgdata`.

**Archiwum** ([deploy/archive.sh](deploy/archive.sh), cron na serwerze): co noc każdy zakończony dzień jest zapisywany jako CSV.gz do `ARCHIVE_REMOTE` (folder na serwerze, pobierany `deploy/pull.sh`, albo chmura przez rclone), a starsze dane są kasowane z bazy dopiero po sprawdzeniu, że pliki są zapisane i zgadzają się. Strony pokazują tylko dni, które są w bazie. Konfiguracja i odtwarzanie: [deploy/README.md](deploy/README.md), „Archive”.

Archiwum nie obejmuje całej bazy (ostatnie dwa dni i schemat). Pełna kopia ręcznie:

```bash
docker compose exec -T db pg_dump -U kiedy -Fc kiedy > kiedy.dump
```

### Dopasowanie wsteczne (backfill)

Po poprawce matchera można uzupełnić stare, niedopasowane pozycje. Uruchamia się ten sam jar, bez serwera, zadań i migracji:

```bash
docker compose run --rm --no-deps app --kiedy.backfill.day=2026-12-10                                  # sam raport
docker compose run --rm --no-deps app --kiedy.backfill.day=2026-12-08 --kiedy.backfill.to=2026-12-10   # zakres
docker compose run --rm --no-deps app --kiedy.backfill.day=2026-12-10 --kiedy.backfill.apply=true      # zapis
```

Zmieniane są tylko pozycje bez kursu; zmierzone już przystanki zostają. Zapis jest dozwolony tylko dla zakończonych dni, jeden dzień to jedna transakcja, powtórzenie niczego nie psuje. Dzień bez rozkładu jest pomijany.

### Backtest prognozy

```bash
docker compose run --rm --no-deps app --kiedy.evaluate.from=2026-12-08 --kiedy.evaluate.to=2026-12-14 --kiedy.evaluate.lines=134
```

Tylko czyta bazę. Dla horyzontów 5, 15, 30 i 60 min porównuje trzy modele (MAE, średni błąd, odsetek w ±2 min, pokrycie zakresu) i drukuje gotowy blok `range-bands` do wklejenia w `application.yml`. Uruchom po zmianie modelu, po zmianie rozkładu lub sezonu i gdy pokrycie wyraźnie odbiega od 80%.

Poza Dockerem te same argumenty przyjmuje `java -jar backend/app/target/kiedy-*.jar`.

## Typowe zmiany w kodzie

**Nowa linia:** dopisz numer do `kiedy.lines`. Więcej linii to więcej danych w bazie i pamięci; liczba zapytań do API się nie zmienia (są dwa na odpytanie: autobusy i tramwaje).

**Nowy endpoint:** logika w `core.<funkcja>.service`, port w `core.<funkcja>.port`, implementacja w `adapter`, cienki kontroler w `adapter.web`, obiekty w `Wiring`. Ciężkie zapytanie dopisz do `HeavyRequestLimit.HEAVY`, publiczne do `Caddyfile` i `check-access.sh`.

**Nowa strona:** `frontend/<nazwa>.html` i `src/pages/<nazwa>/`, wpis w `pages` w `vite.config.ts`, mapowanie adresu w kontrolerze (`Pages.html`), link w `NAV` (`shared/components.tsx`), teksty w `pl.ts` i `en.ts`.

**Zmiana w bazie:** nowa migracja w `db/migration/`.

**Nowy model prognozy:** implementacja `Forecaster` z własnym `version()`, porównanie w backteście, podmiana w `Wiring.forecaster()`.

**Zmiana dopasowania:** podnieś `MATCHER_VERSION`, uruchom testy, rozważ backfill.

## Licencja

[MIT](LICENSE). Kod osób trzecich w repozytorium zachowuje swoje licencje (np. `frontend/src/map/smoothWheelZoom.js`).
