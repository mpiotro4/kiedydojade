package pl.kiedydojade.domain.bus;

/** What kind of vehicle runs a line. In Warsaw tram lines are the numbers below 100; bus lines start at 100 or with a letter. */
public final class Lines {
    private Lines() {}

    public static boolean isTram(String line) {
        return line.matches("[1-9][0-9]?");
    }
}
