package pl.kiedydojade.domain.timetable;

/** Stop names as riders know them: without the pole code the timetable appends ("Żerań FSO 03" → "Żerań FSO"). */
public final class StopNames {
    private StopNames() {}

    public static String base(String name) {
        return name == null ? "" : name.replaceFirst("\\s+[0-9]{2}$", "").strip();
    }
}
