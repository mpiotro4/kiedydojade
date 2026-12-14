package pl.kiedydojade.domain.enums;

/** How a passage time was obtained. The page shows it in its own language. */
public enum PassageMethod {
    DWELL("postój", "dwell"), INTERPOLATED("interpolacja", "interpolated"), ARRIVAL("przyjazd", "arrival");

    private final String pl;
    private final String en;

    PassageMethod(String pl, String en) {
        this.pl = pl;
        this.en = en;
    }

    public String label(Language lang) {
        return lang == Language.EN ? en : pl;
    }

    /** A stored method ("dwell") as the pages show it ("postój"); an unknown one as it is, null as null. */
    public static String display(String stored, Language lang) {
        if (stored == null) {
            return null;
        }
        try {
            return valueOf(stored.toUpperCase(java.util.Locale.ROOT)).label(lang);
        } catch (IllegalArgumentException e) {
            return stored;
        }
    }
}
