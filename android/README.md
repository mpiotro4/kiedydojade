# Aplikacja dla kierowców (Android)

Prowadzi kierowcę po trasie kursów jego brygady: mapa z trasą, następny przystanek, minuty przed lub po rozkładzie. Komunikatów skrętu jeszcze nie ma.

## Jak działa

1. Kierowca wybiera dzień, linię i brygadę. Aplikacja pobiera cały dzień brygady (`/api/driver/day`) i zapisuje go w telefonie.
2. Od tej chwili wszystko liczy telefon, z GPS i pobranego rozkładu, także bez zasięgu. Bez internetu trasa i przystanki są na gładkim tle, bez podkładu mapy.
3. Położenie kierowcy nigdzie nie jest wysyłane.

**Postój i odjazd** są wykrywane z GPS. Przyciski „Stoję na przystanku” i „Odjazd” to tylko poprawka i działają wyłącznie na postoju, tak samo jak wybór następnego przystanku na liście.

**Minuty względem rozkładu:** na odcinku między przystankami porównywane są z czasem rozkładowym wyliczonym proporcjonalnie do drogi. Kolory i progi są takie jak na stronie.

## Budowa

| Moduł | Zawartość |
|---|---|
| `core` | logika bez Androida: dane z serwera (`Api`), geometria trasy (`Route`), śledzenie kursu (`TripTracker`), udawany przejazd (`Simulation`) |
| `app` | ekrany (Compose), mapa (MapLibre), GPS, pobieranie i zapis dnia |

Rekordy w `core/.../Api.kt` odpowiadają `DriverJson` w backendzie. Zmieniaj oba razem.

## Uruchomienie

Potrzebne: Android Studio (otwórz katalog `android/`) albo JDK 17+ i Android SDK (`ANDROID_HOME`).

```bash
./gradlew :core:test          # testy logiki
./gradlew :app:installDebug   # na podłączony telefon lub emulator
```

**Bez telefonu i bez autobusu:** w wersji debug na pierwszym ekranie jest „Przejazd próbny”. Odtwarza kurs linii 134 z dołączonego rozkładu, 5 razy szybciej, bez serwera i bez GPS.

**Z własnym backendem** (emulator widzi komputer pod adresem `10.0.2.2`):

```bash
./gradlew :app:installDebug -PserverUrl=http://10.0.2.2:8134
```

Domyślnie aplikacja łączy się z `https://kiedydojedzie.pl`, więc działa z nim dopiero po wdrożeniu `/api/driver/*`. Gotowy plik APK z każdego PR jest w GitHub Actions, w artefaktach joba `android`.

## Ograniczenia

- Prowadzi tylko przy włączonym ekranie (aplikacja go nie wygasza); w tle nie śledzi trasy.
- Brygada, która w ciągu dnia zmienia linię (np. 102 i 202), ma osobny dzień na każdej z nich: po zmianie linii trzeba wybrać ją ponownie.
- Objazdu nie zna: pokazuje „Poza trasą kursu” i sama wraca do prowadzenia, gdy autobus wróci na trasę.
- Podkład mapy to publiczny serwer [OpenFreeMap](https://openfreemap.org), bez gwarancji dostępności.
