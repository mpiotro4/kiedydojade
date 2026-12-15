package pl.kiedydojade.domain.enums;

import java.util.Locale;

/** The languages the pages can speak. The texts the server builds (notes, reasons, methods) come in each of them. */
public enum Language {
    PL("pl"), EN("en");

    /** The language of a request that names none we know. */
    public static final Language DEFAULT = PL;

    /** The language of the texts stored in the database: always English, whatever the pages speak. */
    public static final Language STORED = EN;

    private final String code;

    Language(String code) {
        this.code = code;
    }

    public String code() {
        return code;
    }

    public Locale locale() {
        return Locale.forLanguageTag(code);
    }

    /**
     * The language of an {@code Accept-Language} header: the first listed tag we speak (q-values are not weighed,
     * the pages send one language). {@code null}, blank or unknown tags give {@link #DEFAULT}.
     */
    public static Language fromHeader(String header) {
        if (header != null) {
            for (String part : header.split(",")) {
                String tag = part.split(";")[0].trim().toLowerCase(Locale.ROOT);
                for (Language l : values()) {
                    if (tag.equals(l.code) || tag.startsWith(l.code + "-")) {
                        return l;
                    }
                }
            }
        }
        return DEFAULT;
    }
}
