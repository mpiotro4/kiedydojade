package pl.kiedydojade.domain.model;

/** A flat local projection around Warsaw (good to well under 1 m across the city). */
public final class Geo {
    static final double R_EARTH = 6_371_000.0;
    static final double LAT0 = 52.23;
    static final double KX = R_EARTH * Math.cos(Math.toRadians(LAT0)) * Math.PI / 180;
    static final double KY = R_EARTH * Math.PI / 180;

    private Geo() {}

    /** {x, y} in metres. */
    public static double[] toXy(double lat, double lon) {
        return new double[] {lon * KX, lat * KY};
    }

    public static double distanceM(double lat1, double lon1, double lat2, double lon2) {
        return Math.hypot(lon2 * KX - lon1 * KX, lat2 * KY - lat1 * KY);
    }

    /** {lat, lon} of a projected point. */
    public static double[] toLatLon(double x, double y) {
        return new double[] {y / KY, x / KX};
    }
}
