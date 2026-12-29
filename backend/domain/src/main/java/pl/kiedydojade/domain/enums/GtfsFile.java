package pl.kiedydojade.domain.enums;

/** The files of a GTFS feed that the timetable is read from. */
public enum GtfsFile {
    TRIPS("trips.txt"), STOP_TIMES("stop_times.txt"), STOPS("stops.txt"), SHAPES("shapes.txt"),
    CALENDAR("calendar.txt"), CALENDAR_DATES("calendar_dates.txt"), ROUTES("routes.txt"),
    FEED_INFO("feed_info.txt"), FREQUENCIES("frequencies.txt");

    private final String fileName;

    GtfsFile(String fileName) {
        this.fileName = fileName;
    }

    public String fileName() {
        return fileName;
    }
}
