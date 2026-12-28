package pl.kiedydojade.core.bus.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.Map;
import org.junit.jupiter.api.Test;
import pl.kiedydojade.core.bus.tracking.LiveTracking;

class PresenterTest {
    private static final Instant AT = Instant.parse("2026-12-06T11:36:00Z");

    private static LiveTracking.State state(Instant lastPoll, String lastError) {
        return new LiveTracking.State(Map.of(), Map.of(), Map.of(), null, lastPoll, lastError);
    }

    @Test
    void thePositionsCountAsGoneOnlyAfterAMinuteOfFailedPolls() {
        assertThat(Presenter.offline(state(AT, "12:36:15 boom"), AT.plusSeconds(30))).isFalse();
        assertThat(Presenter.offline(state(AT, "12:36:15 boom"), AT.plusSeconds(61))).isTrue();
        assertThat(Presenter.offline(state(null, "12:36:15 boom"), AT)).isTrue();
        assertThat(Presenter.offline(state(AT, null), AT.plusSeconds(600))).isFalse();
    }
}
