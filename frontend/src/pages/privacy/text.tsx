// The words of the privacy policy, one block per language. It describes what the code does: when a new outside
// service, something kept in the browser, or a log with visitors' addresses is added, say so here.

// who runs the site and who hosts it
const ADMIN = 'Marcin Piotrowski (NIP 9562379883, REGON 523819206)';
// written backwards, so that address harvesters do not find it in the public code or the built script
const CONTACT = 'moc.kooltuo@4ortoipm'.split('').reverse().join('');
const HOSTING = 'cyber_Folks S.A. (ul. Wierzbięcice 1B, 61-569 Poznań)';

const Ext = ({ href, children }: { href: string; children: string }) =>
  <a href={href} target="_blank" rel="noopener">{children}</a>;

const GOATCOUNTER = 'https://www.goatcounter.com/privacy';
const CARTO = 'https://carto.com/privacy';
const OSMF = 'https://osmfoundation.org/wiki/Privacy_Policy';

export const pl = <>
  <p>W skrócie: nie ma kont, reklam ani ciasteczek śledzących. Poniżej wszystko, co dzieje się z danymi osoby
    odwiedzającej tę stronę.</p>

  <h2>Kto odpowiada za dane</h2>
  <p>Administratorem danych, czyli prowadzącym „Kiedy dojedzie”, jest {ADMIN}. Kontakt: {CONTACT}.</p>

  <h2>Serwer</h2>
  <p>Aby wysłać stronę, serwer musi znać Twój adres IP. Używa go też, by ograniczyć liczbę równoczesnych zapytań z jednego
    adresu; do tego trzyma go tylko w pamięci, na czas obsługi zapytania. Dziennik wszystkich odwiedzin nie jest
    prowadzony. Gdy wystąpi błąd, adres IP, adres zapytanej strony i dane przeglądarki mogą trafić do logów
    technicznych. Logi mają ograniczony rozmiar (do 30 MB): najstarsze wpisy są nadpisywane nowymi.</p>
  <p>Serwer utrzymuje {HOSTING}.</p>

  <h2>Licznik odwiedzin</h2>
  <p>Strona używa licznika <Ext href={GOATCOUNTER}>GoatCounter</Ext>. Zlicza on odsłony: adres strony, stronę, z której
    ktoś przyszedł, przeglądarkę i system, język, szerokość ekranu oraz kraj ustalony z adresu IP. Nie ustawia
    ciasteczek i nie zapisuje adresu IP. Aby nie liczyć tej samej osoby kilka razy, przez najwyżej 8 godzin pamięta
    w pamięci serwera połączenie adresu IP i danych przeglądarki. Zbiorcze statystyki są przechowywane bez określonego
    terminu. Serwery GoatCounter są w Niemczech i Finlandii, a jego operator w Irlandii.</p>

  <h2>Mapa</h2>
  <p>Kafelki mapy Twoja przeglądarka pobiera bezpośrednio od <Ext href={CARTO}>CARTO</Ext> (a gdy strona działa bez
    klucza CARTO, z serwerów <Ext href={OSMF}>OpenStreetMap</Ext>). Dostawca widzi przy tym Twój adres IP, dane
    przeglądarki i oglądany fragment mapy. CARTO działa tu na zlecenie administratora: skraca adresy IP przed zapisaniem,
    a logi trzyma 30 dni w USA, na podstawie standardowych klauzul umownych i programu EU-US Data Privacy Framework.
    Fundacja OpenStreetMap (Wielka Brytania) przetwarza dane według własnej polityki prywatności.</p>

  <h2>Dane w Twojej przeglądarce</h2>
  <p>Strona zapisuje w przeglądarce (localStorage) tylko ustawienia: wybrany język, to czy legenda jest rozwinięta,
    szerokość panelu bocznego oraz, jeśli używasz planera podróży, ostatnio wybrane przystanki i opcje. Nie służą do śledzenia
    i możesz je usunąć, czyszcząc dane strony w przeglądarce.</p>

  <h2>Planer podróży i Twoja lokalizacja</h2>
  <p>Aby znaleźć połączenie, przeglądarka wysyła do serwera wybrane przystanki, godzinę i opcje. Nie są zapisywane ani łączone
    z Twoją osobą (poza logiem błędu, opisanym wyżej). O lokalizację przeglądarka zapyta tylko wtedy, gdy klikniesz szukanie
    najbliższych przystanków. Pozycja zostaje w przeglądarce: najbliższe przystanki są wyszukiwane na Twoim urządzeniu,
    a do serwera nie jest wysyłana.</p>

  <h2>Kontakt</h2>
  <p>Jeśli do mnie napiszesz, użyję Twojego adresu i treści wiadomości tylko po to, by odpowiedzieć, i usunę je, gdy
    sprawa będzie zamknięta.</p>

  <h2>Po co i na jakiej podstawie</h2>
  <p>Dane są przetwarzane, żeby strona działała i była bezpieczna, żeby wiedzieć, ile osób z niej korzysta, i żeby
    odpowiadać na wiadomości. Podstawą jest prawnie uzasadniony interes administratora (art. 6 ust. 1 lit. f RODO).
    Danych nie sprzedaję, nie używam do reklam ani do profilowania i nie podejmuję na ich podstawie automatycznych
    decyzji. Podanie ich jest dobrowolne, ale bez adresu IP strony nie da się wyświetlić.</p>

  <h2>Twoje prawa</h2>
  <p>Możesz żądać dostępu do swoich danych, ich sprostowania, usunięcia lub ograniczenia przetwarzania oraz wnieść
    sprzeciw: napisz na adres podany wyżej. Masz też prawo złożyć skargę do Prezesa Urzędu Ochrony Danych Osobowych
    (ul. Stanisława Moniuszki 1A, 00-014 Warszawa, <Ext href="https://uodo.gov.pl">uodo.gov.pl</Ext>).</p>

  <p>Ostatnia zmiana: 29 grudnia 2026 r.</p>
</>;

export const en = <>
  <p>In short: there are no accounts, no ads and no tracking cookies. Below is everything that happens to a visitor’s
    data.</p>

  <h2>Who is responsible</h2>
  <p>The data controller, who runs “Kiedy dojedzie”, is {ADMIN}. Contact: {CONTACT}.</p>

  <h2>The server</h2>
  <p>To send you the page, the server has to know your IP address. It also uses it to limit the number of requests
    handled at once from one address; for that the address is only kept in memory while the request is being served.
    No log of all visits is kept. When an error occurs, your IP address, the address requested and your browser’s
    details may be written to technical logs. The logs are limited in size (up to 30 MB): the oldest entries are
    overwritten by new ones.</p>
  <p>The server is hosted by {HOSTING}.</p>

  <h2>Visit counter</h2>
  <p>The page uses the <Ext href={GOATCOUNTER}>GoatCounter</Ext> counter. It counts page views: the page’s address, the
    page you came from, your browser and system, language, screen width and the country derived from the IP address. It
    sets no cookies and does not store the IP address. So as not to count the same person several times, it keeps the
    combination of IP address and browser details in its server’s memory for at most 8 hours. The aggregate statistics
    are kept with no fixed end date. GoatCounter’s servers are in Germany and Finland, its operator in Ireland.</p>

  <h2>Map</h2>
  <p>Your browser downloads the map tiles straight from <Ext href={CARTO}>CARTO</Ext> (or, when the page runs without a
    CARTO key, from <Ext href={OSMF}>OpenStreetMap</Ext>’s servers). The provider sees your IP address, your browser’s
    details and the part of the map you look at. CARTO acts here on the controller’s behalf: it truncates IP addresses
    before storing them and keeps its logs for 30 days in the USA, under standard contractual clauses and the EU-US Data
    Privacy Framework. The OpenStreetMap Foundation (United Kingdom) processes data under its own privacy policy.</p>

  <h2>Data in your browser</h2>
  <p>The page saves only settings in your browser (localStorage): the chosen language, whether the legend is open, the
    width of the side panel and, if you use the trip planner, the stops and options you chose last. They are not used to track you,
    and clearing the site’s data removes them.</p>

  <h2>The trip planner and your location</h2>
  <p>To find a connection, your browser sends the chosen stops, time and options to the server. They are not stored or linked to you
    (except for the error log described above). Your browser asks for your location only when you click to look for the
    nearest stops. Your position stays in the browser: the nearest stops are found on your device, and it is not sent to
    the server.</p>

  <h2>Getting in touch</h2>
  <p>If you write to me, I use your address and your message only to answer you, and delete them once the matter is
    closed.</p>

  <h2>Why and on what basis</h2>
  <p>The data is processed to make the page work and keep it secure, to know how many people use it, and to answer
    messages. The basis is the controller’s legitimate interest (art. 6(1)(f) GDPR). I do not sell the data or use it for
    ads or profiling, and no automated decisions are made from it. Providing it is voluntary, but the page cannot be
    shown without your IP address.</p>

  <h2>Your rights</h2>
  <p>You can ask for access to your data, to have it corrected, erased or its processing restricted, and you can object:
    write to the address above. You can also lodge a complaint with the President of the Personal Data Protection Office
    (ul. Stanisława Moniuszki 1A, 00-014 Warsaw, <Ext href="https://uodo.gov.pl">uodo.gov.pl</Ext>).</p>

  <p>Last changed: 29 December 2026.</p>
</>;
