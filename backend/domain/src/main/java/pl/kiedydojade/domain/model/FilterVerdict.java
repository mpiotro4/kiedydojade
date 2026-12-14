package pl.kiedydojade.domain.model;

public enum FilterVerdict {
    OK("ok"), STALE("stale"), DUPLICATE("duplicate"), GPS_JUMP("gps_jump");

    private final String code;

    FilterVerdict(String code) {
        this.code = code;
    }

    /** The value stored in the database. */
    public String code() {
        return code;
    }
}
