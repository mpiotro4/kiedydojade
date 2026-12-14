package pl.kiedydojade.domain.model;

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
}
