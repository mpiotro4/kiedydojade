package pl.kiedydojade.domain.bus;

import java.time.Instant;
import pl.kiedydojade.domain.enums.PassageMethod;
import pl.kiedydojade.domain.time.Times;
import pl.kiedydojade.domain.timetable.StopTime;

/** The bus passed {@code stop} (the {@code index}-th of its trip) at {@code actual}. */
public record Passage(StopTime stop, int index, Instant actual, PassageMethod method) {

    public Instant scheduled() {
        return method != PassageMethod.ARRIVAL ? stop.dep() : stop.arr();
    }

    public double delayMin() {
        return Times.minutes(scheduled(), actual);
    }
}
