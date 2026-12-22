package pl.kiedydojade.domain.bus;

import pl.kiedydojade.domain.enums.MatchStatus;
import pl.kiedydojade.domain.timetable.Trip;

/**
 * Where we think a vehicle is: which trip, how sure, how late. Numbers are null when unknown. {@code delayMin} is
 * against the timetable, so it includes a late start; {@link #enRouteMin} is the part that came up along the way.
 */
public record Status(MatchStatus status, Note reason, Trip trip, Double alongM, Double distM,
                     Passage firstPassage, Passage lastPassage, Double delayMin, Note delayNote) {

    public static Status unmatched(Note reason) {
        return new Status(MatchStatus.UNMATCHED, reason, null, null, null, null, null, null, Note.NONE);
    }

    public Status withReason(Note newReason) {
        return new Status(status, newReason, trip, alongM, distM, firstPassage, lastPassage, delayMin, delayNote);
    }

    /**
     * Minutes lost (negative: made up) on the road: how much longer than the timetable says the ride took from the
     * first measured stop of the trip, usually where it starts, to the last one. Null until two stops are measured.
     */
    public Double enRouteMin() {
        return firstPassage == null || lastPassage == null || firstPassage.index() == lastPassage.index() ? null
                : lastPassage.delayMin() - firstPassage.delayMin();
    }
}
