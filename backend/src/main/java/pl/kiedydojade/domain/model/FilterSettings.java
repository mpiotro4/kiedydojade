package pl.kiedydojade.domain.model;

/** Reading filter parameters. After {@code maxConsecutiveJumps} jumps in a row the new position is trusted. */
public record FilterSettings(double maxAgeS, double maxSpeedKmh, int maxConsecutiveJumps) {
    public static FilterSettings defaults() {
        return new FilterSettings(300, 80, 3);
    }
}
