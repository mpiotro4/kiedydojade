package pl.kiedydojade.domain.enums;

/** Whether a vehicle is reporting now, in display order: the healthiest first. */
public enum Presence {
    /** In the latest poll, GPS fresh. */
    ONLINE("online"),
    /** In the latest poll, but its GPS time is old. */
    STALE_GPS("stale_gps"),
    /** Not in the latest poll. */
    MISSING("missing");

    private final String code;

    Presence(String code) {
        this.code = code;
    }

    public String code() {
        return code;
    }

    public static Presence of(boolean inLatestPoll, boolean gpsStale) {
        return !inLatestPoll ? MISSING : gpsStale ? STALE_GPS : ONLINE;
    }

    /** By code; an unknown code sorts last, as {@link #MISSING}. */
    public static Presence fromCode(String code) {
        for (Presence p : values()) {
            if (p.code.equals(code)) {
                return p;
            }
        }
        return MISSING;
    }
}
