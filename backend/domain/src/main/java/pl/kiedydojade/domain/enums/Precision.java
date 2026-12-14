package pl.kiedydojade.domain.enums;

/** How many decimal places a number keeps when it is shown or sent to the pages. */
public enum Precision {
    /** Delays, minutes, averages: 0.1. */
    TENTH(1),
    /** Coordinates: about 0.1 m. */
    COORDINATE(6);

    private final double scale;

    Precision(int decimals) {
        this.scale = Math.pow(10, decimals);
    }

    public double round(double v) {
        return Math.round(v * scale) / scale;
    }
}
