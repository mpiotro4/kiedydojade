package pl.kiedydojade.domain.enums;

import java.util.Locale;

/**
 * The texts the server builds for the pages, each in every {@link Language}. {@code %s}, {@code %.0f} and the like
 * take the arguments of a {@link pl.kiedydojade.domain.bus.Note}; numbers are formatted the same in every language.
 */
public enum Message {
    // ---- why a vehicle is not matched to a trip, and what happened to a trip
    NO_BRIGADE_TRIPS("brygada %s nie ma kursów w rozkładzie (GTFS)", "brigade %s has no trips in the timetable (GTFS)"),
    TRIP_WINDOW_PASSED("minęło okno czasowe kursu", "the trip's time window has passed"),
    NO_TRIP_AROUND("brak kursu brygady %s około %s (rozkład tej brygady: %s; %s)%s",
            "no trip of brigade %s around %s (this brigade's timetable: %s; %s)%s"),
    OFF_ROUTE("poza trasą kursów brygady %s (najbliżej %.0f m)", "off the route of brigade %s's trips (nearest %.0f m)"),
    NO_MATCHING_TRIP("brak pasującego kursu", "no matching trip"),
    TRIP_CLOSED("; kurs %s–%s zamknięty (%s)", "; trip %s–%s closed (%s)"),
    TRIPS_SPAN("%s kursów, %s–%s", "%s trips, %s–%s"),
    NO_EARLIER_TRIPS("wcześniej brak kursów", "no earlier trips"),
    PREVIOUS_TRIP("poprzedni kurs do %s", "previous trip until %s"),
    NO_LATER_TRIPS("dalej brak kursów", "no later trips"),
    NEXT_TRIP("następny od %s", "next from %s"),
    BEFORE_AND_AFTER("%s, %s", "%s, %s"),
    TRIP_HANDOVER("autobus dojechał do końca i jest następny kurs", "the bus reached the end and there is a next trip"),
    MOVED_BACK("pojazd cofnął się na trasie", "the vehicle moved back along the route"),
    MOVED_BACK_SWITCHED("pojazd cofnął się na trasie poprzedniego kursu, zmieniono kurs",
            "the vehicle moved back along the previous trip's route, the trip was changed"),

    // ---- the status line of a matched vehicle
    DIRECTION_UNCONFIRMED("kierunek jeszcze niepotwierdzony (pojazd stoi lub dopiero zaczął kurs)",
            "direction not confirmed yet (the vehicle stands still or has just started the trip)"),
    NOT_LEFT_TERMINUS("jeszcze nie odjechał z pętli", "has not left the terminus yet"),
    AT_TERMINUS("na pętli, odjazd %s", "at the terminus, departure %s"),
    AT_TERMINUS_AFTER_LATE_TRIP("na pętli, odjazd %s (poprzedni kurs: %+.1f min)",
            "at the terminus, departure %s (previous trip: %+.1f min)"),
    NO_STOP_PASSED("brak minionego przystanku w obserwacji", "no stop passed in the observations"),
    REACHED_TERMINUS("dojechał do pętli końcowej", "reached the final terminus"),

    // ---- notes on the map's positions
    NO_SCHEDULE_AT("Brak rozkładu zapisanego dla tej chwili.", "No timetable stored for this moment."),
    NO_POSITIONS_AT("Brak zapisanych pozycji w tej chwili.", "No positions stored for this moment."),
    SCHEDULE_AT("Rozkład (nie prognoza): pozycje wyliczone z godzin odjazdów, po prostej między przystankami.",
            "Timetable (not a forecast): positions computed from the departure times, in a straight line between stops."),
    RECORDED_AT("Zapisane pozycje; opóźnienie z ostatniego przystanku przed tą chwilą.",
            "Stored positions; the delay is from the last stop before this moment."),
    PLAYBACK("Odtwarzanie: pozycje zapisane do chwili obecnej, dalej rozkład (nie prognoza).",
            "Playback: stored positions up to now, the timetable after that (not a forecast).");

    private final String pl;
    private final String en;

    Message(String pl, String en) {
        this.pl = pl;
        this.en = en;
    }

    /** The message in {@code lang} with {@code args} filled in. */
    public String text(Language lang, Object... args) {
        return String.format(Locale.ROOT, lang == Language.EN ? en : pl, args);
    }
}
