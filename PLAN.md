# Opóźnienia autobusów ZTM Warszawa: plan projektu

Plan dla Claude Code. Realizuj **jeden etap naraz**. Po każdym etapie zatrzymaj się, pokaż wynik i poczekaj na akceptację przed następnym.

## Stan obecny (2026-12-11)

Legenda: ✅ zrobione · 🟡 zrobione częściowo lub niezweryfikowane · ⬜ do zrobienia

| Etap | Status | Uwagi |
|---|---|---|
| Etap 1: opóźnienia na żywo (linia 134) | ✅ czeka na akceptację | druga linia: wpis w `application.yml` |
| Refaktoryzacja | 🟡 kroki 1 i 2 ✅, krok 3 (opcjonalny) ⬜ | |
| Etap 2: zbieranie i przechowywanie danych | 🟡 w trakcie | patrz lista przy etapie 2; brakuje raportu pokrycia i retencji `positions` (rozkład zapisywany także 14 dni w przód) |
| Etap 3: prognoza A → B | 🟡 model odcinków `SegmentForecaster` wpięty w `Wiring.forecaster()`, backtest (`ForecastEvaluation`), zakres skalibrowany z błędów, zapis prognoz do `forecasts`; brak widoku A → B i `forecast_errors` | model bije rozkład i naiwną prognozę na wszystkich horyzontach; patrz „Stan z 2026-12-17" w etapie 3 |
| Etap 4: widok czasu (rozkład + prognoza + accuracy) | 🟡 widok czasu ✅ (selektor, odtwarzanie, rozkład kursu, wybór linii), prognoza i accuracy ⬜ | znane problemy: pętla, luki w danych, autobusy na żywo bez numeru linii; patrz etap 4 |
| Poza planem: wolne miejsca na parkingach | 🟡 zbieranie i strona `/parkingi` | patrz „Poza planem: parkingi" niżej |
| Nowe funkcje (2026-12-15): alert, kopia bazy, mapa odcinków, punktualność, rozkład kontra rzeczywistość, skaner podatności | ⬜ | patrz „Nowe funkcje” niżej |

**Następne kroki (decyzja z 2026-12-11, szczegóły w etapie 3, „Model odcinków"):**

1. 🟡 **Pilne:** zbierać linie dzielące odcinki z 134 (326, 226, 132, 112). Dane przybywają tylko z czasem, a każdy tydzień zwłoki przepada. Wpisane w `kiedy.lines`; zacznie działać po wdrożeniu.
2. 🟡 Widok `segment_traversals` i przegląd prawdziwych danych: czy idea się sprawdza. Widoki `segments` i `segment_traversals` gotowe (migracja V7); przegląd danych ⬜.
3. 🟡 Typowe czasy odcinków: zamiast tabeli `segment_baseline` liczone zapytaniem z `segment_traversals` raz na dzień prognozy i trzymane w pamięci (`JdbcSegmentHistory.typicalTimes`). Tabela, jeśli zapytanie okaże się wolne.
4. ✅ Warstwa na żywo i prognoza: `SegmentForecaster`; porównanie z rozkładem i naiwną prognozą (backtest, `NaiveForecaster`) zrobione, model wygrywa (patrz „Stan z 2026-12-17" w etapie 3).
5. ⬜ Poprawka dla kursów, które jeszcze nie wyjechały (dziś zakładamy odjazd punktualnie), widok `forecast_errors`, przeliczenie pasm niepewności po 2–3 tygodniach danych.

**Odstępstwo od planu:** projekt jest w **Javie (Spring Boot) i PostgreSQL/PostGIS**, a nie w Pythonie z SQLite, jak
mówią „Zasady pracy" niżej. Implementacja w Pythonie jest zamrożona w `reference/python/` jako wzorzec
(`ReferenceParityTest`). Nazwy tabel są angielskie: `positions`, `stop_passages`, `timetable_trips`,
`timetable_stop_times` zamiast `pozycje`, `przejazdy_przystankow`, `rozklady`.

Poniżej szczegóły etapu 1 (stan z 2026-12-06).

**Etap 1 zrobiony dla linii 134** (commit `bf90d5b`, gałąź `stage1/live-delays`); druga linia do dopisania w `application.yml`.

- **Źródła (decyzja użytkownika, wariant 1):** pozycje z oficjalnego API, rozkład z GTFS (mkuran.pl), dopasowanie własne po brygadzie, czasie i kierunku ruchu. GTFS-RT (mkuran.pl) zapisywany tylko do porównania (`rt_trip_id` w tabeli `pozycje`, strona `/agreement`). Uzasadnienie w README.
- **API się zmieniło** względem opisu niżej: `POST https://dane.um.warszawa.pl/api/action/<nazwa>`, klucz w nagłówku `Authorization`, parametry w JSON. Pozycje: `get_ztm_lokalizacja_pojazdow` z `{"type": 1}`, zwraca gołą listę wszystkich autobusów (bez filtra linii). Błąd: HTTP 403 z `{"message": ...}`. Pozycja pojazdu odświeża się co ~20–40 s.
- **Dopasowanie i przystanki:** opisane w README (okna czasowe kursu, postój na pętli do 40 min, strefa pętli 200 m, przekazanie kursu po zatrzymaniu na pętli końcowej, interpolacja przy przeskoczonych przystankach).
- **Weryfikacja:** ręcznie 2 autobusy (oficjalny rozkład słupka + surowy GPS) zgodne; na 15 min nagrań zgodność z GTFS-RT 104/106 (2 różnice: autobus na postoju, my wskazujemy już następny kurs). 24 testy na nagranych odpowiedziach.
- **Otwarte:**
  - raport zgodności z GTFS-RT po kilku godzinach pracy (serwer trzeba uruchomić ponownie z `ZTM_API_KEY` w środowisku);
  - ✅ schemat tabel etapu 2 zaproponowany i wdrożony (migracje V2 i V3, patrz etap 2);
  - rozkład z poprzedniego dnia jest pusty w obecnym GTFS (kursy po północy): od etapu 2 każdy dzień ma własną kopię rozkładu w bazie (`timetable_*`), ale kursy po północy z dnia sprzed uruchomienia kolektora nadal nie mają kopii;
  - etap 1 czeka na akceptację.

## Refaktoryzacja (przed etapem 2)

Status: 🟡 kroki 1 i 2 zrobione, krok 3 opcjonalny. Warstwy w Javie: `domain` ← `core` (porty, śledzenie, usługi) ← `adapter` ← `app` (pilnują reguły ArchUnit w `architecture/`).

Cel: wyraźne warstwy. Zależności tylko do środka: `model` ← `core` ← `adapter`/`config` ← `app`.

| Warstwa | Zawartość | Zasada |
|---|---|---|
| `kiedy/model` | typy danych: odczyt, rozkład (kurs, przystanek), trasa (geometria), przejazd, status, obserwacja | nie zależy od niczego |
| `kiedy/core` | filtr odczytów, śledzenie pojazdu (dopasowanie, przystanki, opóźnienie), pipeline | czysta logika, bez I/O, bez plików i konfiguracji |
| `kiedy/adapter` | API ZTM, GTFS, GTFS-RT, SQLite, nagrania, strona WWW | całe I/O i obce formaty; czasy zamieniane na UTC na wejściu |
| `kiedy/config` | wczytanie `config.yaml` i `.env` do typowanych ustawień | |
| `kiedy/app` | składanie całości: serwer na żywo, replay (później kolektor) | |

Kolejność, testy zielone po każdym kroku:

1. ✅ (`9355f87`) Przeniesienie kodu do warstw bez zmiany zachowania (pipeline zwraca typowane obserwacje zamiast wierszy SQL, formatowanie dla strony w adapterze WWW).
2. ✅ Podział `VehicleTracker.update()` (moduły `candidates`, `trip_choice`, `passages`, `status`; wynik replay identyczny odczyt po odczycie) na: kandydaci, wybór kursu (lepkość, przekazanie, cofanie), przejazdy przez przystanki, status.
3. ⬜ Opcjonalnie: core zwraca kody powodów, polskie teksty powstają w adapterze WWW.

## Cel

Proste demo dla **2 wybranych linii autobusowych (oba kierunki)**:

1. **Live:** widzę każdy autobus tych linii na bieżąco i wiem, o ile minut jest opóźniony względem rozkładu.
2. **Historia:** dane o realnych przejazdach są zbierane i przechowywane niezawodnie, przez tygodnie.
3. **Prognoza:** dla wybranej pary przystanków A → B na jednej z tych linii widzę prognozowany czas przyjazdu do B. Prognoza powstaje z **historycznej średniej** dla tej pory dnia i dnia tygodnia oraz z **opóźnień, które złapały poprzednie autobusy** tej linii na tej trasie.

**Poza zakresem:** wyszukiwanie tras, przesiadki, inne linie, aplikacja mobilna, ML.
Wyjątek (2026-12-11): linie jadące tymi samymi odcinkami co linie demo są **zbierane** jako źródło danych o ruchu na odcinkach (patrz etap 3, „Model odcinków"), nawet jeśli strona ich nie pokazuje.

## Konfiguracja (do uzupełnienia przez użytkownika)

Wszystko w jednym pliku konfiguracyjnym (np. `config.yaml`). Nic nie jest zaszyte w kodzie.

```yaml
linie:
  - numer: "XXX"        # np. "175"
  - numer: "YYY"
pary_przystankow:        # dla etapu 3
  - linia: "XXX"
    start: "Nazwa przystanku 01"   # zespół + słupek (konkretna strona ulicy)
    cel:   "Nazwa przystanku 02"
godziny_zbierania:       # puste = całą dobę
  - ["06:00", "10:00"]
  - ["14:30", "19:30"]
interwal_odpytywania_s: 15
```

Klucz API w `.env` (`ZTM_API_KEY=...`). Nigdy nie commituj go do repozytorium.

## Źródła danych

Publiczne API Warszawy: https://api.um.warszawa.pl (darmowy klucz po rejestracji).

- **Pozycje pojazdów na żywo:** `busestrams_get`, `resource_id=f2e5503e-927d-4ad3-9500-4ab9e55deb59`, parametry `type=1` (autobusy) i `line=<numer>`. Zwraca `Lines, Brigade, VehicleNumber, Lat, Lon, Time`. Nie ma w nim kierunku, przystanku ani opóźnienia.
- **Przystanki:** słownik przystanków z API (zespół, słupek, nazwa, współrzędne).
- **Rozkład:** endpointy rozkładowe API (linie na przystanku, rozkład linii na słupku, z polem brygady). Alternatywa: plik GTFS dla Warszawy z niezależnego źródła, wygodniejszy, bo zawiera kursy, kolejność przystanków i przebiegi tras.

**Pierwsze zadanie etapu 1:** sprawdź aktualne endpointy, `resource_id` i formaty odpowiedzi (mogły się zmienić). Na tej podstawie zdecyduj: oficjalne API rozkładowe czy GTFS. Uzasadnij wybór w README. Kluczowe kryterium: czy da się niezawodnie dopasować pojazd (linia + brygada + czas) do konkretnego kursu z listą przystanków i planowych godzin.

Znane pułapki API:

- Przy błędzie pole `result` jest **tekstem**, nie listą. Obsłuż to i ponów zapytanie.
- Część pojazdów ma przestarzały `Time` (nawet sprzed godzin lub dni). Odrzucaj odczyty starsze niż ok. 5 min względem bieżącego czasu.
- Ten sam odczyt wraca w kolejnych zapytaniach. Deduplikuj po (pojazd, Time).
- GPS potrafi „skakać”. Odrzucaj punkty wymagające nierealnej prędkości (> 80 km/h między odczytami).
- Czas w API jest lokalny (Europe/Warsaw). Uważaj na zmianę czasu.

## Etap 1: opóźnienia na żywo

**Status: ✅ zrobiony dla linii 134, czeka na akceptację.** Logika, mapa, tabela i lista pojazdów niedopasowanych (z powodem) działają. Dodatkowo strona `/agreement` (zgodność z GTFS-RT) i ciemny motyw. Otwarte: raport zgodności po kilku godzinach pracy, druga linia.

**Logika:**

1. Co `interwal_odpytywania_s` pobieraj pozycje pojazdów obu linii.
2. Dopasuj pojazd do kursu z rozkładu: linia + brygada → kursy tej brygady danego dnia → kurs trwający teraz. Kierunek potwierdź ruchem pojazdu względem kolejnych przystanków trasy.
3. Wykrywaj **przejazd przez przystanek**: pojazd w promieniu ok. 50 m od słupka. Interpoluj między kolejnymi odczytami GPS: przy 15 s odstępu autobus może „przeskoczyć” przystanek. Gdy pojazd stoi na przystanku przez kilka odczytów, czas odjazdu = ostatni odczyt przy przystanku.
4. **Opóźnienie** = rzeczywisty czas odjazdu z ostatnio minionego przystanku − czas rozkładowy na tym przystanku (w minutach, ujemne = przed czasem).

**Widok (prosta strona WWW, odświeżana automatycznie):**

- Mapa (np. Leaflet + OpenStreetMap) z pojazdami obu linii, kolor zależny od opóźnienia (na czas / 1–3 min / 3–6 min / > 6 min).
- Tabela: linia, kierunek, brygada, nr pojazdu, ostatni miniony przystanek, opóźnienie, wiek danych w sekundach.
- Pojazdy, których nie udało się dopasować do kursu, pokazuj osobno z powodem (nie ukrywaj ich).

**Gotowe, gdy:** strona działa lokalnie, pokazuje oba kierunki obu linii, a opóźnienia zgadzają się z ręczną weryfikacją kilku autobusów (porównanie z rozkładem i realnym położeniem).

## Etap 2: zbieranie i przechowywanie danych

**Status: 🟡 w trakcie.**

| Element | Status | Gdzie / uwagi |
|---|---|---|
| Kolektor działający non stop | 🟡 | `docker compose up -d --build`: usługi `db` i `app` z `restart: unless-stopped`; poll co 15 s, ponawianie zapytań do API (3 próby), błąd pollu trafia do logu i nie zatrzymuje zadania. Konfiguracja Dockera nie była uruchomiona w tym środowisku (brak demona), więc niezweryfikowana |
| Zbieranie tylko w `godziny_zbierania` | ✅ | `kiedy.collection-hours` w `application.yml` (puste = całą dobę) |
| Start po restarcie maszyny | 🟡 | zależy od uruchamiania demona Dockera przy starcie systemu |
| `pozycje` (surowe odczyty) | ✅ | tabela `positions` (V1) |
| Retencja i archiwum danych | 🟡 | `deploy/archive.sh`: codziennie CSV.gz (folder na serwerze lub rclone), w bazie 30 dni, pozycje i prognozy 3; do uruchomienia na serwerze (deploy/README.md, „Archive”) |
| `przejazdy_przystankow` | ✅ | tabela `stop_passages` (V2, V3): kurs, przystanek, czas rozkładowy i rzeczywisty, opóźnienie, metoda, `match_status`. Trzymane bezterminowo |
| `rozklady` (snapshot na każdy dzień) | ✅ | tabele `timetable_trips` (z `service_id`) i `timetable_stop_times` (V2, V3), zapis przy każdym wczytaniu rozkładu dnia |
| Rozkład zapisywany 14 dni w przód (poza planem) | ✅ | `TimetableAhead`: godzinę po starcie i po nocnym odświeżeniu GTFS; `kiedy.timetable-days-ahead` (14), flaga `KIEDY_TIMETABLE_SAVE_AT_START=false` wyłącza zapis przy starcie. Nie mierzono czasu na prawdziwym pliku GTFS |
| Nocne odświeżanie GTFS (poza planem) | ✅ | pobieranie przy pierwszym starcie i co noc o 3:30, podmiana po walidacji, bez restartu |
| Linie dzielące odcinki z 134: 326, 226, 132, 112 | 🟡 | wpisane w `kiedy.lines`, działa po wdrożeniu. Kod nie miał zaszytej linii 134 (strony biorą listę z konfiguracji). Rozkład 5 linii z pełnego GTFS wczytuje się tak samo szybko jak samej 134 (ok. 1,3 s, 1212 kursów zamiast 188 na 2026-12-11). Nie sprawdzone na żywo: dopasowanie nowych linii (nagrania testowe mają tylko 134), czytelność mapy z 5 liniami, przyrost bazy (spodziewane ok. 6× więcej `positions` i `stop_passages`). API i tak zwraca wszystkie autobusy, więc zapytań nie przybywa. Uzasadnienie w etapie 3 |
| Raport kontroli jakości (pokrycie kursów) | ⬜ | ile kursów dziennie zarejestrowano vs ile było w rozkładzie, przerwy w danych |
| **Gotowe, gdy** kolektor działa kilka dni bez opieki i pokrycie > 90% | ⬜ | niezweryfikowane: nie było jeszcze wielodniowego uruchomienia ani raportu pokrycia |

**Kolektor:** osobny proces działający non stop (np. usługa systemd albo kontener Docker na VPS lub Raspberry Pi).

- Odporny na błędy sieci i API: ponawianie, nie kończy pracy przy błędzie, loguje problemy.
- Uruchamia się automatycznie po restarcie maszyny.
- Zbiera tylko w `godziny_zbierania`.

**Baza** (na start SQLite, schemat gotowy na przejście do PostgreSQL):

- `pozycje`: surowe odczyty GPS (pojazd, linia, brygada, czas, lat, lon). Retencja np. 30 dni, potem można usuwać.
- `przejazdy_przystankow`: **dane docelowe, trzymane bezterminowo**. Każdy wiersz to data, linia, kierunek, brygada, identyfikator kursu, przystanek, kolejność na trasie, czas rozkładowy, czas rzeczywisty i opóźnienie.
- `rozklady`: snapshot rozkładu na każdy dzień (rozkłady się zmieniają, a historia musi odnosić się do rozkładu obowiązującego danego dnia).

**Kontrola jakości:** prosty raport lub strona: ile kursów na dzień zarejestrowano vs ile było w rozkładzie, gdzie były przerwy w danych.

**Gotowe, gdy:** kolektor działa kilka dni bez opieki, raport pokazuje pokrycie > 90% kursów w godzinach zbierania.

## Etap 3: prognoza czasu przyjazdu A → B

**Status: 🟡 model odcinków, backtest, kalibracja zakresu i zapis prognoz gotowe; brakuje widoku A → B, widoku `forecast_errors` i poprawki dla kursów przed odjazdem.** Port `Forecaster` (`core.forecast.port`: kurs + przystanek + „as of" → prognoza) ma trzy implementacje w `core.forecast.forecaster`, po jednej w pliku: `SegmentForecaster` (nasz model, wpięty w `Wiring.forecaster()`), `NaiveForecaster` (autobus zachowuje bieżące opóźnienie; ten sam model co w planerze) i `TimetableForecaster` (rozkład). Pole `forecast` przy przystankach jest w `/api/trip` i `/api/vehicle`, a zapisane prognozy w tabeli `forecasts` (V4).

Dla autobusu danej linii jadącego (lub mającego odjechać) z A do B prognozuj czas przyjazdu do B. Model **deterministyczny**, bez ML:

1. Podziel trasę A → B na odcinki między kolejnymi przystankami.
2. **Historia:** dla każdego odcinka mediana (oraz p10 i p90) czasu przejazdu w przedziale 15 min dla typu dnia (pn–pt / sobota / niedziela-święto). Licz **wyłącznie z dni wcześniejszych** niż prognozowany.
3. **Dane na żywo:** czasy przejazdu tych samych odcinków przez ostatnie 1–3 autobusy tej linii w tym samym kierunku, jeśli są świeże (np. < 30 min).
4. **Mieszanka:** dla każdego odcinka średnia ważona historii i danych na żywo. Waga danych na żywo maleje ze wzrostem horyzontu (jak daleko w przód leży odcinek) i z wiekiem danych. Wagi jako parametry w konfiguracji.
5. Jeśli autobus jeszcze nie dojechał do A, doliczaj też prognozę jego przyjazdu do A (ten sam mechanizm od jego bieżącej pozycji).
6. Wynik: prognozowana godzina przyjazdu do B, zakres (p10–p90) i porównanie z czasem rozkładowym.

### Model odcinków (doprecyzowanie z 2026-12-11)

Kroki 2–4 wyżej liczone na **odcinkach wspólnych dla wszystkich linii**, nie tylko dla linii prognozowanej. Korki są cechą drogi, nie linii.

- **Graf:** węzły to słupki (`stop_id`), krawędzie to skierowane odcinki A → B (kolejne przystanki kursu). Kurs to ścieżka w grafie, prognoza to suma wag krawędzi od bieżącej pozycji. Trasa jest stała, więc nie trzeba wyszukiwania ścieżek, biblioteki grafowej ani bazy grafowej.
- **Dlaczego więcej linii:** 63 z 70 odcinków 134 obsługuje też inna linia, a na tych odcinkach inne linie robią ok. 3× więcej kursów niż 134 (pełny GTFS z 2026-12-06; najwięcej: 326, 226, 132, 112). Świeższa informacja o odcinku tuż przed autobusem i więcej przykładów do historii.
- **Miara: czas przejazdu odcinka, nie opóźnienie.** Opóźnienie na B to suma całej dotychczasowej jazdy, różne linie mają różne czasy rozkładowe tego samego odcinka, a autobus przed czasem czeka na przystanku. Zamiast tego: `czas_przejazdu = actual_B − actual_A` oraz `nadwyżka = czas_przejazdu − typowy(odcinek, pora dnia, typ dnia)`. Nadwyżka jest porównywalna między liniami.
- **Typowy czas przejazdu:** mediana (nie średnia, odporna na pojedynczy autobus stojący w korku) oraz p10 i p90 z naszych pomiarów, nie z rozkładu. Za mało przejazdów: szerszy przedział (godzina, wszystkie typy dni), w ostateczności czas z rozkładu.
- **Mieszanka:** waga danych na żywo zależy od tego, **jak szybko autobus dojedzie do odcinka** (nie od tego, czy kurs zaraz rusza), np. `exp(−czas_do_odcinka / τ)`. τ dopasować do danych (jak długo nadwyżka odcinka utrzymuje się w czasie), zacząć od jednego globalnego, rozdzielić na porę dnia lub odcinek tylko gdy dane pokażą różnicę.
- **Postój przed czasem:** jeśli prognoza wypada przed odjazdem z rozkładu, autobus raczej poczeka: `max(prognoza, rozkład)`.
- **Prognoza odniesienia:** naiwna (autobus zachowuje bieżące opóźnienie do końca). Model odcinków musi ją wyraźnie bić na dalszych horyzontach.

**Co dodać do modelu danych:**

| Element | Co | Rodzaj |
|---|---|---|
| `segments` | `(from_stop, to_stop, length_m)` i linie, które jadą odcinkiem; z `timetable_stop_times`, kolejny przystanek wg kolejności `seq` (nie zakładać `seq + 1`, GTFS nie gwarantuje ciągłości) | ✅ widok (V7) |
| `segment_traversals` | dwa kolejne (wg zapisanego rozkładu) zmierzone przystanki tego samego kursu w `stop_passages`: odcinek, chwila, czas przejazdu, czas z rozkładu, typ dnia, linia; tylko `match_status = 'confirmed'`. Ekspres pomijający B ma własny odcinek A → C. Dzień bez zapisanego rozkładu nie ma przejazdów | ✅ widok (V7); tabela, jeśli będzie wolny |
| `segment_baseline` | odcinek + typ dnia (z `timetable_trips.service_id`) + przedział 30 min → mediana, p10, p90, liczba przejazdów; liczona co noc | **nowa tabela**, odtwarzalna od zera |
| stan na żywo | odcinek → bieżąca nadwyżka, czas ostatniej aktualizacji, liczba świeżych przejazdów; aktualizowany przy każdym poll, pusty po restarcie | tylko w pamięci |
| prognoza | implementacja portu `Forecaster` (`core.forecast.forecaster`), zapis do `forecasts` | kod |

**Znane ograniczenia danych:** przy poll co 15 s krótkie odcinki są zaszumione (błąd interpolacji to duża część czasu przejazdu); czas przejazdu zawiera postój na B, bo czas przejazdu przystanku to odjazd z niego (`dwell`) albo chwila mijania (przystanki na żądanie); luki po restartach po prostu wypadają.

**Ewaluacja** (skrypt na zebranych danych, wynik jako tabela lub raport HTML):

- Prognozy porównywane: (a) rozkład, (b) sama historia, (c) sam poprzedni autobus, (d) mieszanka.
- Prognozy symulowane w momentach 5, 15, 30 i 60 min przed przyjazdem do B, tylko z danymi dostępnymi w tamtym momencie (bez zaglądania w przyszłość).
- Metryki: średni błąd bezwzględny w minutach (MAE), % prognoz w ±2 min, osobno niedoszacowania i przeszacowania, kalibracja p90 (czy w ok. 90% przypadków rzeczywisty czas ≤ p90).
- Podział wyników: linia, kierunek, godzina, horyzont.

**Widok:** na stronie z etapu 1 wybór pary A → B. Lista najbliższych autobusów z czasem rozkładowym, prognozą i zakresem.

**Gotowe, gdy:** po co najmniej 3 tygodniach danych raport ewaluacji pokazuje, czy i o ile mieszanka bije rozkład dla każdego horyzontu.

### Stan z 2026-12-17

**Model (`segments-v1`).** Od ostatniego minionego przystanku (albo odjazdu) dodaje mediany czasów odcinków (wszystkie linie, 28 dni przed dniem prognozy, typ dnia i półgodzina, z poziomami zapasowymi, min. 5 przejazdów), korekta na żywo z przejazdów z ostatnich 30 min (waga `exp(−wiek/10 min)`, przycięcie do 0,5×–3× mediany, wygasa z odległością odcinka `exp(−t/15 min)`), czekanie na odjazd z rozkładu. Parametry w `kiedy.forecast`; τ (10 i 15 min) to zgadnięte wartości, jeszcze niedopasowane do danych.

**Backtest** (`ForecastEvaluation`, uruchamiany `docker compose run --rm --no-deps app --kiedy.evaluate.from=… --kiedy.evaluate.to=… --kiedy.evaluate.lines=134`): dla każdego zmierzonego przystanku i horyzontów 5/15/30/60 min pyta modele „jak za horyzont przed przyjazdem", z danymi znanymi wtedy. Linia 134, 8–14 grudnia (11 076 prognoz na wiersz):

| horyzont | rozkład MAE | naiwny MAE | odcinki MAE (±2 min) |
|---|---|---|---|
| 5 min | 3,41 | 1,20 | **1,12** (92%) |
| 15 min | 3,41 | 2,33 | **1,71** (78%) |
| 30 min | 3,41 | 4,51 | **2,23** (69%) |
| 60 min | 3,41 | 26,8 (14 prognoz) | **3,01** (66%) |

Rozkład jest średnio 2,7 min za wcześnie (autobusy jadą później). Naiwny model traci dane po 20 min, więc dalej prawie nie prognozuje.

**Zakres niepewności.** Sam zakres z rozrzutów odcinków (jak niezależnych) pokrywał tylko 29–40% przypadków zamiast 80%. Poprawka: `kiedy.forecast.range-bands`, czyli p10 i p90 różnicy (rzeczywistość − prognoza) zmierzone przez backtest dla każdego horyzontu (backtest drukuje gotowy blok do wklejenia); zakres modelu nie jest węższy niż to pasmo (interpolacja między horyzontami). Pasma z tygodnia 8–14 grudnia (5 min: −1,41/+1,00; 15: −1,95/+2,43; 30: −1,94/+4,52; 60: −1,88/+6,88 min). Na dniach 15–16 grudnia, nieużytych do liczenia pasm, pokrycie wyszło **85 / 84 / 85 / 88%** (szerokość 2,8 / 4,7 / 6,7 / 8,9 min). Pasma przeliczać po zmianie modelu, po 2–3 tygodniach danych i po zmianie sezonu lub rozkładu; sygnał do przeliczenia to pokrycie wyraźnie poza ok. 80%.

**Przeliczenie 2026-12-26.** Z zapisanych prognoz wszystkich linii (22–25 grudnia, 2 dni zwykłe i 2 świąteczne) dawne pasma pokrywały **80 / 79 / 73 / 62%** (horyzonty 5/15/30/60 min), głównie przez za wąski dół. Błąd p10/p90: −1,52/+1,10; −2,26/+2,16; −3,06/+3,90; −5,28/+6,36 min. Nowe pasma: dół z tego pomiaru, góra 1,10 dla 5 min i bez zmian dalej (2,43 / 4,52 / 6,88). To wartości przejściowe: przeliczyć po kilku zwykłych tygodniach.

**Zapis prognoz.** `ForecastRecordingService` (zadanie `ForecastRecordingJob`, co 5 min, `kiedy.forecast.recording`: `enabled`, `interval`, `horizons-min`) prognozuje przystanki przed każdym autobusem na kursie i zapisuje do `forecasts` te, do których zostało ok. 5, 15, 30 i 60 min, więc przystanek ma mniej więcej jedną prognozę na horyzont (dla linii 134 kilka tysięcy wierszy dziennie).

**UI.** Mapa na żywo pokazuje w tabeli kursu sam zakres (nie pojedynczą godzinę). Dla przystanku miniętego komórka pokazuje zakres prognozy sprzed ok. 15 min i ✓/✗, czy autobus się w nim zmieścił; po najechaniu lista wszystkich zapisanych prognoz przystanku (`issued` w `/api/vehicle`). Widok zapisanego kursu (`/api/trip`) nie ma jeszcze zapisanych prognoz.

**Do zrobienia:**
- Kursy, które jeszcze nie wyjechały: model zakłada punktualny odjazd, więc przy 60 min jest średnio ok. 1 min za wcześnie. Dodać typowe opóźnienie odjazdu (np. odziedziczone po poprzednim kursie brygady) i większą niepewność.
- Zakres jest jednakowy dla całej sieci i zależy tylko od horyzontu; później można dodać pasma osobno dla pory dnia, linii lub długości trasy.
- Waga świeżego przejazdu jest względna, więc jedyny stary przejazd ma pełną wagę; rozważyć wagę bezwzględną i dopasować τ do danych.
- Widok SQL `forecast_errors` (`forecasts` ze `stop_passages`) i ocena zapisanych prognoz zamiast odtwarzanych wstecz; rozstrzygnąć retencję `forecasts`.
- Widok A → B (lista najbliższych autobusów z prognozą i zakresem).

## Etap 4: selektor czasu i widok porównawczy (rozkład + prognoza + accuracy)

**Status: 🟡 widok czasu zrobiony bez prognozy i accuracy; prognoza i accuracy zależą od etapu 3.**

Cel: na jednej mapie i jednej liście widać **naraz** rozkład, prognozę i to, co faktycznie się stało, wraz z oceną trafności.

| Element | Status | Gdzie / uwagi |
|---|---|---|
| Selektor czasu (data i godzina, ±5 min, „Teraz") | ✅ | nagłówek strony; `GET /api/at?time=...[&source=schedule]`; czas bez przesunięcia = Warszawa |
| Przeszłość: pozycje i opóźnienia z tamtej chwili | ✅ | `JdbcFleetHistory.recordedAt`: ostatnia pozycja autobusu nie starsza niż 2 min, opóźnienie z ostatniego przystanku przed tą chwilą |
| Przyszłość: rozkład (nie prognoza) | ✅ | `scheduledAt`: pozycja wyliczona z godzin odjazdów, po prostej między przystankami; rozkład zapisany 14 dni w przód |
| Lista źródła „nagrane / rozkład wg czasu" i „tylko rozkład" | ✅ | rozkład można pokazać także dla przeszłości |
| Płynne odtwarzanie z suwakiem tempa | ✅ | `GET /api/frames` (klatki co 30 s, do 120 naraz), animacja między klatkami, tempo od czasu rzeczywistego do 1 s = 5 min, przejście z nagranych na rozkład za „teraz" |
| Klik w autobus: rozkład jego kursu | ✅ | `GET /api/trip`: przystanki, godziny z rozkładu, to co zmierzono do wybranej chwili; trasa prosta między przystankami (kształtu nie ma w bazie) |
| Tabela kursu: rozkład obok rzeczywistości i opóźnienia | ✅ | kolumny Rozkład, Prognoza, Rzecz., Metoda, Opóźnienie |
| Wybór linii na mapie (2026-12-11) | ✅ | przełączniki „linie" w nagłówku strony głównej: filtrują trasy, autobusy i obie tabele (na żywo, w wybranej chwili, przy odtwarzaniu); wybór zapamiętany w przeglądarce (`localStorage`), domyślnie tylko pierwsza linia z `kiedy.lines`; ukrycie linii zaznaczonego autobusu zamyka jego kurs; kolor trasy wg kierunku. Sprawdzone w przeglądarce na widoku rozkładu (API ZTM było niedostępne z tej maszyny), nie na danych na żywo |
| Kolumna „Prognoza" w tabeli kursu | ✅ | na żywo: zakres p10–p90 (bez pojedynczej godziny), dla minionych przystanków zakres prognozy sprzed ok. 15 min z ✓/✗, po najechaniu lista zapisanych prognoz; widok zapisanego kursu i strona rozkładu: jeszcze bez zapisanych prognoz |
| Tabela `forecasts` | ✅ | `ForecastRecordingService` co 5 min zapisuje prognozy na horyzonty 5/15/30/60 min (`kiedy.forecast.recording`), widoczne w tabeli kursu na żywo; widok `forecast_errors` jeszcze nie |
| Prognoza na mapie i w liście autobusów (trzecia warstwa) | 🟡 | zakres w tabeli kursu na żywo gotowy; sama warstwa na mapie (np. kolor wg niepewności) i lista autobusów ⬜ |
| Accuracy (MAE, % w ±2 min, kalibracja p90, rozkład vs prognoza) | ⬜ | decyzja: **nie osobna tabela**, tylko widok SQL `forecast_errors` łączący `forecasts` ze `stop_passages` (błąd, horyzont, trafienie); backtest z etapu 3 jako raport, `evaluation_runs` tylko jeśli potrzebna historia porównań; odłożone |
| Retencja i archiwum (30 dni w bazie, pozycje i prognozy 3) | 🟡 | `deploy/archive.sh`; ogranicza odtwarzanie ruchu i historię na stronach, całość zostaje w archiwum |

**Znane problemy:**

- Autobus czekający na pętli znika z mapy po ok. 2 minutach bez nowej pozycji (próby poprawek oparte na domysłach zostały cofnięte; potrzebne dane z bazy dla konkretnego autobusu: `positions` i `stop_passages`).
- Luki w danych nie są obsługiwane: puste klatki, autobus stoi do 2 minut w ostatniej pozycji, potem znika, bez komunikatu o luce. Pomysły: komunikat o luce, przeskakiwanie luk, autobus bez danych półprzezroczysty.
- Odtwarzanie: po błędzie pobierania klatek ponowna próba odpala się w każdej klatce animacji; potrzebne opóźnienie między próbami.
- Test `JdbcFleetHistoryTest` i zapytania na prawdziwym PostGIS nie były uruchamiane (brak Dockera); zapytania sprawdzono na zwykłym PostgreSQL.
- Odrzucone: wielka kolorowa plakietka trybu i ramka mapy (cofnięte na prośbę użytkownika).
- Przy kilku liniach autobusy na żywo pokazują opóźnienie, nie numer linii, a trasy wszystkich linii mają te same dwa kolory kierunków: linie rozróżnia się tylko po najechaniu albo w tabeli. Pomysł: mały numer linii przy autobusie.

**Selektor czasu, docelowo:**

| Wybrany czas | Co widać | Źródło |
|---|---|---|
| przeszłość | pozycje i opóźnienia z tamtej chwili; rozkład; prognoza, jaką system wydałby wtedy; błąd prognozy | `positions`, `stop_passages`, `timetable_*`, `forecasts` |
| teraz | żywe pozycje; rozkład; bieżąca prognoza | API ZTM, `timetable_*`, model |
| przyszłość | rozkład i prognoza (do etapu 3 tylko rozkład, opisany jako „rozkład, nie prognoza") | `timetable_*`, model |

**Widok porównawczy** dla wybranego kursu lub pary A → B: rozkład, prognoza (z zakresem p10–p90), rzeczywistość z błędem każdej prognozy w minutach i oznaczeniem trafień ±2 min i p90. Pod listą zbiorcze accuracy dla wybranego zakresu (linia, kierunek, godzina, horyzont).

**Gotowe, gdy:** dla dowolnego kursu z ostatnich ~30 dni widać rozkład, prognozę, rzeczywistość i błąd naraz, a zbiorcze accuracy zgadza się z raportem ewaluacji z etapu 3.

**Widok „Rozkład jazdy” (`/rozklad`)** – gotowy: osobna strona z tablicą jednej linii/kierunku/przystanku dla wybranej daty i godziny (albo na żywo): godziny z rozkładu, nagrane czasy (z metodą) i opóźnienia, kolumna prognozy (na razie „–”), podsumowanie dnia, podświetlony najbliższy kurs. Dane tylko z zapisanych kopii rozkładu (14 dni w przód). Zapytania SQL sprawdzone na zwykłym Postgresie, nie na PostGIS/Docker.

## Poza planem: parkingi

**Status: 🟡 scalone do `main` 2026-12-11, poza celem projektu (autobusy).** Wolne miejsca na parkingach z otwartych danych Warszawy (`get_m_parkingi_wolne_miejsca`, ten sam klucz `ZTM_API_KEY`), odpytywane co 2 min (`kiedy.parking.poll-interval`, wyłączane `kiedy.parking.enabled`). Tabele `parking_lots` i `parking_readings` (migracja V6), strona `/parkingi` z typowym dniem dla każdego dnia tygodnia. Zbiera od 2026-12-11.

**Uwaga do migracji:** V6 to parkingi, V7 to widoki odcinków. Obie gałęzie miały najpierw V6 i wspólna baza odrzuciła drugą (inna suma kontrolna). Nowe migracje numerować dopiero po sprawdzeniu `flyway_schema_history` w bazie i innych otwartych gałęzi.

## Nowe funkcje (decyzja z 2026-12-15)

Wybrane z burzy mózgów. Kolejność: najpierw dwie rzeczy, które chronią zebrane dane (małe, a każda przerwa
w zbieraniu albo utrata bazy to dane stracone na zawsze), potem trzy widoki z tych danych.

| # | Funkcja | Status | Koszt |
|---|---|---|---|
| 1 | Alert, gdy kolektor nie zbiera | 🟡 | mały |
| 2 | Kopia zapasowa bazy | ⬜ | mały |
| 3 | Mapa gorących odcinków (heatmapa) | 🟡 | średni |
| 4 | Punktualność kursów | ⬜ | średni |
| 5 | Rozkład kontra rzeczywistość | ⬜ | średni |
| 6 | Skaner podatności | ⬜ | mały |

### 1. Alert, gdy kolektor nie zbiera

Zrobione: publiczny `/health` (503 po 10 min bez nowych odczytów) dla zewnętrznego monitora, `deploy/README.md`, „Monitoring”.

- Powiadomienie na telefon, gdy przez N minut (np. 10, w konfiguracji) nie przybyła żadna pozycja w `positions`,
  gdy poll kończy się błędem kilka razy z rzędu albo gdy rozkład dnia się nie wczytał. Drugie powiadomienie, gdy
  zbieranie wróci (z długością przerwy).
- Kanał: ntfy.sh albo bot Telegrama (do wyboru; adres/token w `.env`, nie w repo). Port `Alerter` w domenie,
  adapter dla wybranego kanału, łatwo dodać drugi.
- Sprawdzanie wewnątrz aplikacji nie wykryje, że padła cała aplikacja albo maszyna. Do tego zewnętrzny
  strażnik: endpoint zdrowia (np. `/api/health`: czas ostatniej zapisanej pozycji) odpytywany z zewnątrz
  (np. darmowy monitor uptime albo zaplanowany workflow GitHub Actions).
- Uwzględnia `kiedy.collection-hours` i noc (mało autobusów, przerwa nie jest awarią).
- Gotowe, gdy: zatrzymanie kontenera `app` albo odcięcie API daje powiadomienie w ciągu N minut, a powrót drugie.

### 2. Kopia zapasowa bazy

- Najcenniejsze są `stop_passages` i `timetable_*` (trzymane bezterminowo, nie do odtworzenia). `positions`
  też, dopóki nie ma retencji (cechy wymyślone później liczy się tylko z surowych danych).
- Codzienny `pg_dump -Fc` (np. osobna usługa w `docker-compose.yml` albo cron na VPS), rotacja (np. 7 dziennych,
  4 tygodniowe, kilka miesięcznych) i kopia **poza VPS** (np. bucket S3/B2 albo inna maszyna). Kopia na tym
  samym dysku nie chroni przed utratą serwera.
- Klucze dostępu do miejsca kopii w `.env`/sekretach, nie w repo. Kopia może być szyfrowana (np. `age`).
- Nieudana kopia daje powiadomienie przez alert z punktu 1.
- Gotowe, gdy: kopia powstaje sama co noc, leży poza VPS, a odtworzenie jej do czystej bazy zostało raz
  sprawdzone i opisane w `deploy/README.md`.

### 3. Mapa gorących odcinków (heatmapa)

- Gdzie autobusy tracą czas: odcinki trasy kolorowane wg nadwyżki czasu przejazdu nad typowym (mediana
  z `segment_traversals`) albo nad rozkładem, w wybranym przedziale: pora dnia (np. co 30 min), typ dnia
  (pn–pt / sobota / niedziela-święto), zakres dat.
- Dane już są: widoki `segments` i `segment_traversals` (V7). Wszystkie zbierane linie liczą się razem
  (korki to cecha drogi, nie linii), z możliwością filtrowania po linii.
- Widoki: mapa (odcinki na kształcie trasy, kolor od zielonego do czerwonego, klik pokazuje medianę, p10, p90,
  liczbę przejazdów) i tabela/siatka „odcinek × godzina” (klasyczna heatmapa).
- Pokrewne: warstwa mapy z **bieżącą** nadwyżką odcinków w backlogu („Dodatkowe cechy dla modelu odcinków”).
  Ta funkcja pokazuje historię, tamta stan na żywo; mogą dzielić kod rysowania.
- Uwaga: przy małej liczbie przejazdów pokazywać to wprost (np. przygaszony kolor), żeby jeden autobus w korku
  nie robił czerwonego odcinka.

**Stan z 2026-12-17 (krok 1, historia):**

- Strona `/heatmapa` (w grupie dev): odcinki z dzisiejszego rozkładu w pamięci (`SegmentShapes`, kształt trasy
  wycięty między `along_m` przystanków; bez kształtu linia prosta), kolor wg mediany z wybranych godzin względem
  całodobowej mediany tych samych dni (domyślnie) albo czasu z rozkładu. Skala jak opóźnienia: ±10% zielony,
  10–25% żółty, 25–50% pomarańczowy, ponad 50% czerwony, szybciej o ponad 10% niebieski. Mniej niż
  `kiedy.forecast.min-crossings` przejazdów: linia przerywana. Lista 15 odcinków z największą stratą w sekundach.
  Filtr w adresie strony.
- `GET /api/segments` (geometria i linie) i `GET /api/segments/heat?from&to&days&slot_from&slot_to&line`
  (jedno zapytanie na `segment_traversals` z `FILTER`, liczone w puli stron, w `HeavyRequestLimit`, wynik
  w pamięci na 10 min, okres do 92 dni).
- Dalej: (2) tryb „Teraz” z bieżącą nadwyżką (`SegmentForecaster.live()` wydzielone do wspólnej klasy),
  (3) siatka „odcinek × godzina”. Do sprawdzenia na prodzie: czas zapytania dla 28 dni (EXPLAIN); jeśli wolne,
  tabela `segment_baseline` liczona co noc. Znane ograniczenia: odcinek, którego dziś nikt nie jedzie, nie jest
  rysowany; odcinki A→B i B→A po tej samej jezdni nakładają się.

### 4. Punktualność kursów

- Dla każdego kursu z rozkładu (linia, kierunek, godzina odjazdu z pętli) i przystanku: jak często i o ile się
  spóźnia, z historii `stop_passages`. Np. „kurs 7:42 z pętli: w dni robocze spóźniony > 5 min w 40% dni,
  mediana opóźnienia na wybranym przystanku +4 min”.
- Pytanie odwrotne dla pasażera: „chcę być na przystanku B przed 8:00 z pewnością 90%: którym kursem jechać
  z A?” (p90 rzeczywistego przyjazdu do B dla kursów z tej pory dnia i typu dnia).
- To czysta statystyka z historii, nie prognoza na żywo; nie zastępuje modelu z etapu 3.
- Kurs identyfikować po godzinie odjazdu z pętli i typie dnia, nie po `trip_id` (ten zmienia się między
  wersjami GTFS); zmiany rozkładu rozdzielają historię.
- Odsetek kursów, które w ogóle nie zostały zarejestrowane (wypadły albo brak danych), pokazywać osobno.
  Pokrewne: raport pokrycia z etapu 2.

### 5. Rozkład kontra rzeczywistość

- Na których odcinkach i o jakiej porze rozkład jest nierealny: porównanie czasu przejazdu z rozkładu
  z rzeczywistym (mediana i p90) dla każdej linii, odcinka, pory i typu dnia. Też na całej trasie: czas jazdy
  pętla–pętla z rozkładu kontra rzeczywisty.
- Wynik: lista odcinków, gdzie rozkład systematycznie zakłada za mało czasu (autobus prawie zawsze traci)
  albo za dużo (autobus czeka na przystankach, bo jest przed czasem).
- Te same dane co punkt 3 (`segment_traversals` ma czas z rozkładu), więc najlepiej robić razem
  i pokazać jako drugą miarę na tej samej mapie/tabeli.
- Możliwy raport do pokazania na zewnątrz (np. ZTM), gdy danych będzie kilka tygodni.

### 6. Skaner podatności

- Dziś CI (`.github/workflows/ci.yml`) tylko testuje i buduje obraz; nic nie sprawdza znanych podatności
  w zależnościach ani w obrazie Dockera, a aplikacja jest wystawiona na VPS przez Caddy.
- Zależności: Dependabot (`.github/dependabot.yml`) dla Mavena (`backend/`), npm (`frontend/`), GitHub Actions
  i obrazów bazowych w Dockerfile (`eclipse-temurin`, `postgis`, `caddy`): alerty i PR-y z aktualizacjami.
- Obraz i pliki: Trivy w CI na zbudowanym obrazie `kiedy-app` (podatności systemu i bibliotek w jarze) oraz na
  repo (`trivy fs`: zależności, sekrety, błędy w Dockerfile/compose). Na start raport bez blokowania,
  potem blokowanie PR przy podatnościach CRITICAL/HIGH, dla których jest poprawka.
- Kod: CodeQL dla Javy i TypeScriptu (repo jest publiczne, więc darmowy; gdyby stało się prywatne,
  wymaga GitHub Advanced Security, wtedy zastąpić np. Semgrepem).
- Wyniki w zakładce Security repo (SARIF), żeby nie ginęły w logach CI.
- Okresowo (np. co tydzień, zaplanowany workflow) skan obrazu działającego na prod, bo nowe podatności
  pojawiają się bez zmian w kodzie; wynik przez alert z punktu 1.
- Gotowe, gdy: PR z podatną zależnością dostaje czerwony status albo ostrzeżenie, Dependabot otwiera PR-y
  z aktualizacjami, a cotygodniowy skan prod działa i raportuje.

## Backlog (pomysły, nie zaplanowane na żaden etap)

Rzeczy, które mają sens, ale nie są pilne. Zrobić, gdy będą potrzebne albo gdy ktoś o to poprosi.

**Architektura i stan** (stan na 2026-12-07; odczyt i zapis stanu są dziś bezpieczne wątkowo dzięki jednemu zamkowi w `LiveTracking`, ale nie ma testu współbieżności):

| Pomysł | Po co | Koszt |
|---|---|---|
| Interfejs odczytu zamiast konkretnej klasy `LiveTracking` w `WebController` (`state()`, `progress()`) | testy kontrolera z prostą atrapą zamiast budowania śledzenia z nagrań | mały |
| Niezmienna migawka stanu publikowana przez `AtomicReference` zamiast zamka | odczyty bez blokowania, mniej ryzyka błędów synchronizacji | średni |
| Wstrzykiwanie `Processor` / `ReadingFilter` (fabryka) zamiast `new` w `LiveTracking` | podmiana w testach, krótszy konstruktor (dziś 7 parametrów) | mały |
| Wydzielenie stanu z `LiveTracking` (orkiestracja odpytywania, zmiana rozkładu i trzymanie stanu w jednej klasie) | porządek, gdy klasa zacznie rosnąć | mały |
| Odtworzenie stanu trackerów z ostatnich minut `positions` po restarcie | autobusy nie zaczynają od zera, brak pustych godzin przystanków po restarcie | średni |
| `Processor.trackers()` nie wystawia wewnętrznej mapy | nic nie wymusza dziś użycia tylko pod zamkiem | mały |
| Test współbieżności: odpytywanie w jednym wątku, `state()` i `progress()` w kilku innych | sprawdzenie, a nie tylko wnioskowanie z kodu | mały |
| Wczytywanie GTFS o północy nie koliduje z nocnym podmienianiem plików | możliwość odczytu części starych i części nowych plików (mało prawdopodobna) | mały |

**Dane i ocena prognoz:**

- Widok SQL `forecast_errors` (łączy `forecasts` ze `stop_passages`: błąd prognozy, błąd rozkładu, horyzont, trafienie w ±2 min, p90). Odłożone na życzenie; dodać razem z pierwszym modelem. Nie osobna tabela z wynikami (patrz etap 4).
- Tabela `evaluation_runs` (data, wersja modelu, metryki) tylko jeśli będzie potrzebna historia porównań modeli.
- Ukrycie kolumny „Metoda" w tabeli kursu (w bazie zostaje).

**Dodatkowe cechy dla modelu odcinków** (2026-12-11; dochodzą jako dodatkowe kolumny podziału w `segment_baseline`):

- Dzień tygodnia i święta **nie** jako osobne kolumny: wynikają z `service_date` i `service_id` (święto w środę ma `NdS`).
- Tabela `calendar_days(date, school_break, bridge_day, note)` wypełniana ręcznie: ferie, wakacje, przerwa świąteczna, dni między świętem a weekendem. Tego GTFS nie ma, a rano ruch wyraźnie spada przy tym samym `PcS`.
- Pogoda: tabela godzinowa dla jednego punktu w Warszawie (opady, śnieg, temperatura). Historia do uzupełnienia wstecz z archiwum Open-Meteo (bez klucza), więc nie jest pilna. Uwaga: w chwili prognozy znana jest tylko prognoza pogody, nie pogoda rzeczywista; dla uczciwej oceny zapisywać migawki prognozy pogody na bieżąco (tych nie da się odtworzyć później).
- Scalanie słupków w jeden węzeł grafu (np. `Żerań FSO 03` i `04`), gdy linie jadą tą samą drogą, ale stają przy innych słupkach; najpierw sprawdzić, jak często to występuje.
- Migawki stanu na żywo odcinków, do odtwarzania i oceny prognoz.
- Warstwa mapy: odcinki kolorowane wg bieżącej nadwyżki (od zielonego do czerwonego), do sprawdzenia warstwy na żywo przed zaufaniem prognozom.
- Dłuższa retencja `positions` (lub jej skrót): cechy wymyślone później da się policzyć tylko z zachowanych surowych danych.

**Wdrożenie** (2026-12-16):

- Budowanie obrazu Dockera w GitHub Actions zamiast na VPS. Dziś `deploy.sh` robi `docker compose up -d --build` na serwerze z 1,7 GB RAM i bez swapu. Obok działającej aplikacji (~760 MB) build Mavena wyczerpuje pamięć, serwer się zawiesza (load ~19, `docker stats` nie odpowiada) i deploy wisi na kroku `mvn package`. Plan: workflow buduje obraz (cache warstw i `~/.m2`), wypycha do GHCR, a serwer tylko robi `docker compose pull && up -d`. Wtedy deploy jest szybszy, a build nie dotyka produkcji.
- Doraźnie: 2 GB swapu na VPS (`/swapfile` w `/etc/fstab`) i limit sterty Mavena (`MAVEN_OPTS=-Xmx512m`), jeśli build zostaje na serwerze.

Znane problemy widoku czasu (znikanie autobusu na pętli, luki w danych, ponawianie pobierania klatek) są opisane w etapie 4.

## Zasady pracy

- Python (np. FastAPI dla backendu), prosty frontend bez ciężkich frameworków.
- Testy jednostkowe dla wykrywania przejazdu przez przystanek, dopasowania do kursu i liczenia opóźnienia. Testy na **nagranych odpowiedziach API** (fixtures), nie na żywym API.
- README z instrukcją: klucz API, konfiguracja, uruchomienie lokalnie, wdrożenie kolektora.
- Wszystkie czasy wewnętrznie w strefie Europe/Warsaw albo UTC, konsekwentnie i opisane w README.
- Przy decyzjach, które trudno odwrócić (wybór źródła rozkładu, schemat bazy), przedstaw opcje i zapytaj przed wdrożeniem.
