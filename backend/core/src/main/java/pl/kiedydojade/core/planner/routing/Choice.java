package pl.kiedydojade.core.planner.routing;

import java.util.Set;
import pl.kiedydojade.domain.enums.TransportMode;

/**
 * What connections someone wants: by which vehicles, with how many changes at most and with how many seconds in hand at
 * every change, on top of the walk.
 */
public record Choice(Set<TransportMode> modes, int maxChanges, int changeS) {
    /** More changes than this are never searched for. */
    public static final int MOST_CHANGES = 3;
    /** The least time in hand at a change. */
    public static final int LEAST_CHANGE_S = 60;
    public static final Choice ANY = new Choice(Set.of(TransportMode.values()), MOST_CHANGES, LEAST_CHANGE_S);

    public Choice {
        modes = Set.copyOf(modes);
        if (modes.isEmpty() || maxChanges < 0 || maxChanges > MOST_CHANGES || changeS < LEAST_CHANGE_S) {
            throw new IllegalArgumentException("no such choice: " + modes + ", " + maxChanges + " changes, " + changeS + " s");
        }
    }
}
