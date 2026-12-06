package pl.kiedydojade.domain.tracking;

import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import pl.kiedydojade.domain.model.FilterSettings;
import pl.kiedydojade.domain.model.FilterVerdict;
import pl.kiedydojade.domain.model.Geo;
import pl.kiedydojade.domain.model.Reading;
import pl.kiedydojade.domain.model.Times;

/** Rejects bad GPS readings: duplicate, stale, or physically impossible jumps. */
public final class ReadingFilter {
    private static final class State {
        Reading last;
        int jumpRejects;
    }

    private final FilterSettings cfg;
    private final Map<String, State> state = new HashMap<>();

    public ReadingFilter(FilterSettings cfg) {
        this.cfg = cfg;
    }

    public FilterVerdict check(Reading r, Instant now) {
        State st = state.computeIfAbsent(r.vehicle(), k -> new State());
        if (st.last != null && !r.time().isAfter(st.last.time())) {
            return FilterVerdict.DUPLICATE;
        }
        if (Times.seconds(r.time(), now) > cfg.maxAgeS()) {
            return FilterVerdict.STALE;
        }
        if (st.last != null) {
            double dt = Times.seconds(st.last.time(), r.time());
            double speedKmh = Geo.distanceM(st.last.lat(), st.last.lon(), r.lat(), r.lon()) / dt * 3.6;
            if (speedKmh > cfg.maxSpeedKmh()) {
                st.jumpRejects++;
                if (st.jumpRejects < cfg.maxConsecutiveJumps()) {
                    return FilterVerdict.GPS_JUMP;
                }
            }
        }
        st.last = r;
        st.jumpRejects = 0;
        return FilterVerdict.OK;
    }
}
