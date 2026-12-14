package pl.kiedydojade.domain.enums;

/** Where the fleet at a moment comes from: positions stored as they were, or the timetable's plan. */
public enum FleetSource {
    RECORDED("recorded"), SCHEDULE("schedule");

    private final String code;

    FleetSource(String code) {
        this.code = code;
    }

    public String code() {
        return code;
    }

    /**
     * The source for a moment: {@code requested} when it names the schedule; with nothing requested, the schedule for
     * the future and the record for the past. Any other request means the record.
     */
    public static FleetSource choose(String requested, boolean future) {
        return SCHEDULE.code.equals(requested) || (requested == null && future) ? SCHEDULE : RECORDED;
    }
}
