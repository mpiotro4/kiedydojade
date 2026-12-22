package pl.kiedydojade.core.bus.tracking;

import java.time.Instant;
import java.util.List;
import pl.kiedydojade.domain.bus.Note;
import pl.kiedydojade.domain.enums.MatchStatus;
import pl.kiedydojade.domain.enums.Message;
import pl.kiedydojade.domain.bus.Passage;
import pl.kiedydojade.domain.geo.Projection;
import pl.kiedydojade.domain.bus.Status;
import pl.kiedydojade.domain.time.Times;
import pl.kiedydojade.domain.geo.TrackPoint;
import pl.kiedydojade.domain.bus.TrackerSettings;
import pl.kiedydojade.domain.timetable.Trip;

/**
 * Match status and delay of a tracked vehicle. Direction is "confirmed" once the bus has moved forward along
 * the trip by {@code minMoveM} and left the starting terminus area; until then the match is "tentative".
 * Delay = actual - scheduled time at the last passed stop. With no stop passed yet and the bus still at the
 * starting terminus, the delay runs from the scheduled departure. The notes are shown on the page, in its language.
 */
final class StatusBuilder {
    private StatusBuilder() {}

    static Status build(Trip trip, Projection proj, List<TrackPoint> history, double maxAlong, List<Passage> passages,
                        boolean arrived, Double previousTripDelay, Instant now, TrackerSettings cfg) {
        boolean moved = maxAlong - history.getFirst().along() >= cfg.minMoveM()
                && TripChoice.leftStart(trip, maxAlong, cfg);
        MatchStatus status = moved ? MatchStatus.CONFIRMED : MatchStatus.TENTATIVE;
        Note reason = moved ? Note.NONE : Note.of(Message.DIRECTION_UNCONFIRMED);
        Passage last = null;
        Double delay = null;
        Note note = Note.NONE;
        if (!passages.isEmpty()) {
            last = passages.getLast();
            delay = last.delayMin();
        } else {
            var first = trip.stops().getFirst();
            if (Math.abs(proj.alongM() - first.alongM()) <= cfg.terminusRadiusM()) {
                double late = Times.minutes(first.dep(), now);
                if (late > 0) {
                    delay = late;
                    note = Note.of(Message.NOT_LEFT_TERMINUS);
                } else {
                    note = previousTripDelay == null ? Note.of(Message.AT_TERMINUS, Times.hm(first.dep()))
                            : Note.of(Message.AT_TERMINUS_AFTER_LATE_TRIP, Times.hm(first.dep()), previousTripDelay);
                }
            } else {
                note = Note.of(Message.NO_STOP_PASSED);
            }
        }
        if (arrived) {
            note = Note.of(Message.REACHED_TERMINUS);
        }
        return new Status(status, reason, trip, proj.alongM(), proj.distM(),
                passages.isEmpty() ? null : passages.getFirst(), last, delay, note);
    }
}
