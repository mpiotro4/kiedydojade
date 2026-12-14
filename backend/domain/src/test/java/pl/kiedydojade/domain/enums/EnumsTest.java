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
    void passageMethodsAreShownInPolish() {
        assertThat(PassageMethod.display("dwell")).isEqualTo("postój");
        assertThat(PassageMethod.display("other")).isEqualTo("other");
        assertThat(PassageMethod.display(null)).isNull();
    }
}
