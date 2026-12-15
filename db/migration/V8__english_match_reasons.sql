-- Texts stored in the database are English only (Language.STORED). positions.match_reason was written in Polish
-- until now: translate the stored rows the same way, so the agreement page's count of unmatched reasons does not
-- split one reason into a Polish and an English row. The reasons are built from the Message templates, some
-- nested in others (NO_TRIP_AROUND holds TRIPS_SPAN, BEFORE_AND_AFTER and TRIP_CLOSED), so each fragment is
-- replaced on its own, longer phrases before the shorter ones they contain. A reason no pattern knows stays as it is.

CREATE FUNCTION pg_temp.english_reason(r text) RETURNS text LANGUAGE sql IMMUTABLE AS $$
SELECT
  replace(replace(replace(replace(replace(replace(
  regexp_replace(regexp_replace(regexp_replace(regexp_replace(regexp_replace(
  replace(replace(replace(replace(replace(r,
    'kierunek jeszcze niepotwierdzony (pojazd stoi lub dopiero zaczął kurs)',
    'direction not confirmed yet (the vehicle stands still or has just started the trip)'),
    'pojazd cofnął się na trasie poprzedniego kursu, zmieniono kurs',
    'the vehicle moved back along the previous trip''s route, the trip was changed'),
    'pojazd cofnął się na trasie', 'the vehicle moved back along the route'),
    'autobus dojechał do końca i jest następny kurs', 'the bus reached the end and there is a next trip'),
    'minęło okno czasowe kursu', 'the trip''s time window has passed'),
  'brygada (\S+) nie ma kursów w rozkładzie \(GTFS\)', 'brigade \1 has no trips in the timetable (GTFS)', 'g'),
  'poza trasą kursów brygady (\S+) \(najbliżej ', 'off the route of brigade \1''s trips (nearest ', 'g'),
  'brak kursu brygady (\S+) około ', 'no trip of brigade \1 around ', 'g'),
  '; kurs (\S+)–(\S+) zamknięty \(', '; trip \1–\2 closed (', 'g'),
  '(\d+) kursów, ', '\1 trips, ', 'g'),
    '(rozkład tej brygady: ', '(this brigade''s timetable: '),
    'wcześniej brak kursów', 'no earlier trips'),
    'poprzedni kurs do ', 'previous trip until '),
    'dalej brak kursów', 'no later trips'),
    'następny od ', 'next from '),
    'brak pasującego kursu', 'no matching trip')
$$;

UPDATE positions
SET match_reason = pg_temp.english_reason(match_reason)
WHERE match_reason IS NOT NULL
  AND match_reason <> pg_temp.english_reason(match_reason);
