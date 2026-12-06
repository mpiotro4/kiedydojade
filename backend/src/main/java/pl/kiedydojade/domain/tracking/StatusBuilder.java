package pl.kiedydojade.domain.tracking;

import java.time.Instant;
import java.util.List;
import java.util.Locale;
import pl.kiedydojade.domain.model.MatchStatus;
import pl.kiedydojade.domain.model.Passage;
import pl.kiedydojade.domain.model.Projection;
import pl.kiedydojade.domain.model.Status;
import pl.kiedydojade.domain.model.Times;
import pl.kiedydojade.domain.model.TrackPoint;
import pl.kiedydojade.domain.model.TrackerSettings;
import pl.kiedydojade.domain.model.Trip;

/**
 * Match status and delay of a tracked vehicle. Direction is "confirmed" once the bus has moved forward along
 * the trip by {@code minMoveM} and left the starting terminus area; until then the match is "tentative".
 * Delay = actual - scheduled time at the last passed stop. With no stop passed yet and the bus still at the
 * starting terminus, the delay runs from the scheduled departure. The texts are shown on the page.
 */
final class StatusBuilder {
    private StatusBuilder() {}

    static Status build(Trip trip, Projection proj, List<TrackPoint> history, double maxAlong, List<Passage> passages,
                        boolean arrived, Double previousTripDelay, Instant now, TrackerSettings cfg) {
        boolean moved = maxAlong - history.getFirst().along() >= cfg.minMoveM()
                && TripChoice.leftStart(trip, maxAlong, cfg);
        MatchStatus status = moved ? MatchStatus.CONFIRMED : MatchStatus.TENTATIVE;
        String reason = moved ? "" : "kierunek jeszcze niepotwierdzony (pojazd stoi lub dopiero zaczął kurs)";
        Passage last = null;
        Double delay = null;
        String note = "";
        if (!passages.isEmpty()) {
            last = passages.getLast();
            delay = last.delayMin();
        } else {
            var first = trip.stops().getFirst();
            if (Math.abs(proj.alongM() - first.alongM()) <= cfg.terminusRadiusM()) {
                double late = Times.minutes(first.dep(), now);
                if (late > 0) {
                    delay = late;
                    note = "jeszcze nie odjechał z pętli";
                } else {
                    note = "na pętli, odjazd " + Times.hm(first.dep());
                    if (previousTripDelay != null) {
                        note += String.format(Locale.ROOT, " (poprzedni kurs: %+.1f min)", previousTripDelay);
                    }
                }
            } else {
                note = "brak minionego przystanku w obserwacji";
            }
        }
        if (arrived) {
            note = "dojechał do pętli końcowej";
        }
        return new Status(status, reason, trip, proj.alongM(), proj.distM(), last, delay, note);
    }
}
