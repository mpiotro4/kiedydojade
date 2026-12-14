package pl.kiedydojade.domain.enums;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class EnumsTest {
    @Test
    void fleetSourceFollowsTheRequestThenTheClock() {
        assertThat(FleetSource.choose("schedule", false)).isEqualTo(FleetSource.SCHEDULE);
        assertThat(FleetSource.choose("recorded", true)).isEqualTo(FleetSource.RECORDED);
        assertThat(FleetSource.choose("anything", true)).isEqualTo(FleetSource.RECORDED);
        assertThat(FleetSource.choose(null, true)).isEqualTo(FleetSource.SCHEDULE);
        assertThat(FleetSource.choose(null, false)).isEqualTo(FleetSource.RECORDED);
    }

    @Test
    void presenceSortsHealthiestFirst() {
        assertThat(Presence.of(true, false)).isEqualTo(Presence.ONLINE);
        assertThat(Presence.of(true, true)).isEqualTo(Presence.STALE_GPS);
        assertThat(Presence.of(false, false)).isEqualTo(Presence.MISSING);
        assertThat(Presence.fromCode("stale_gps")).isEqualTo(Presence.STALE_GPS);
        assertThat(Presence.ONLINE).isLessThan(Presence.STALE_GPS).isLessThan(Presence.MISSING);
    }

    @Test
    void precisionRoundsHalfUp() {
        assertThat(Precision.TENTH.round(2.25)).isEqualTo(2.3);
        assertThat(Precision.TENTH.round(-1.04)).isEqualTo(-1.0);
        assertThat(Precision.COORDINATE.round(52.12345649)).isEqualTo(52.123456);
    }

    @Test
    void passageMethodsAreShownInTheChosenLanguage() {
        assertThat(PassageMethod.display("dwell", Language.PL)).isEqualTo("postój");
        assertThat(PassageMethod.display("dwell", Language.EN)).isEqualTo("dwell");
        assertThat(PassageMethod.display("other", Language.PL)).isEqualTo("other");
        assertThat(PassageMethod.display(null, Language.PL)).isNull();
    }

    @Test
    void languageComesFromTheAcceptLanguageHeader() {
        assertThat(Language.fromHeader("en")).isEqualTo(Language.EN);
        assertThat(Language.fromHeader("en-GB,en;q=0.9,pl;q=0.8")).isEqualTo(Language.EN);
        assertThat(Language.fromHeader("de, pl;q=0.5")).isEqualTo(Language.PL);
        assertThat(Language.fromHeader("de")).isEqualTo(Language.DEFAULT);
        assertThat(Language.fromHeader(null)).isEqualTo(Language.DEFAULT);
    }

    @Test
    void messagesFillTheirArgumentsInEveryLanguage() {
        assertThat(Message.AT_TERMINUS_AFTER_LATE_TRIP.text(Language.PL, "12:10", 2.5)).isEqualTo("na pętli, odjazd 12:10 (poprzedni kurs: +2.5 min)");
        assertThat(Message.AT_TERMINUS_AFTER_LATE_TRIP.text(Language.EN, "12:10", 2.5)).isEqualTo("at the terminus, departure 12:10 (previous trip: +2.5 min)");
    }
}
