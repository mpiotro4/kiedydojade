package pl.kiedydojade.domain.bus;

import pl.kiedydojade.domain.enums.MatchStatus;
import pl.kiedydojade.domain.timetable.Trip;

/** Where we think a vehicle is: which trip, how sure, how late. Numbers are null when unknown. */
public record Status(MatchStatus status, Note reason, Trip trip, Double alongM, Double distM,
                     Passage lastPassage, Double delayMin, Note delayNote) {

    public static Status unmatched(Note reason) {
        return new Status(MatchStatus.UNMATCHED, reason, null, null, null, null, null, Note.NONE);
    }

    public Status withReason(Note newReason) {
        return new Status(status, newReason, trip, alongM, distM, lastPassage, delayMin, delayNote);
    }
}
