package pl.kiedydojade.domain.enums;

/** How a passage time was obtained. The codes are shown on the page as they are. */
public enum PassageMethod {
    DWELL("postój"), INTERPOLATED("interpolacja"), ARRIVAL("przyjazd");

    private final String code;

    PassageMethod(String code) {
        this.code = code;
    }

    public String code() {
        return code;
    }

    /** A stored method ("dwell") as the pages show it ("postój"); an unknown one as it is, null as null. */
    public static String display(String stored) {
        if (stored == null) {
            return null;
        }
        try {
            return valueOf(stored.toUpperCase(java.util.Locale.ROOT)).code();
        } catch (IllegalArgumentException e) {
            return stored;
        }
    }
}
