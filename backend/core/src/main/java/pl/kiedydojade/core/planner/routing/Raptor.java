package pl.kiedydojade.core.planner.routing;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import pl.kiedydojade.core.planner.network.TransitNetwork;
import pl.kiedydojade.core.planner.network.TransitNetwork.Call;
import pl.kiedydojade.core.planner.network.TransitNetwork.Pattern;
import pl.kiedydojade.core.planner.network.TransitNetwork.Trip;
import pl.kiedydojade.core.planner.network.TransitNetwork.Walk;

/**
 * Finds the earliest arrival for each number of rides (RAPTOR: Delling, Pajor, Werneck, "Round-Based Public Transit
 * Routing"). Round k extends what k-1 rides reach by one more ride, scanning each line once. It goes by the expected
 * times ({@link LiveTimes}), so a late bus that can still be caught counts, and a change it would miss does not.
 *
 * <p>Holds working memory for one search at a time: one instance per request.
 */
public final class Raptor {
    private static final int MAX_RIDES = Choice.MOST_CHANGES + 1;
    /** Nobody waits longer than this at a stop. */
    private static final int MAX_WAIT_S = 6 * 3600;
    private static final int NEVER = Integer.MAX_VALUE;

    private final TransitNetwork net;
    private final LiveTimes live;
    private final Choice choice;
    private final int[][] ready = new int[MAX_RIDES + 1][];       // [rides][stop]: earliest one can board there
    private final int[][] cameFrom = new int[MAX_RIDES + 1][];    // ... having got off (or started) at this stop
    private final int[][] ridePattern = new int[MAX_RIDES + 1][]; // [rides][stop]: the last ride to the stop
    private final int[][] rideTrip = new int[MAX_RIDES + 1][];
    private final int[][] rideBoard = new int[MAX_RIDES + 1][];
    private final int[][] rideAlight = new int[MAX_RIDES + 1][];
    private final int[] arrived;                                  // per stop: the earliest arrival by any ride so far
    private final int[] bestReady;
    private final int[] toTarget;                                 // per stop: seconds on foot to the destination
    private final int[] targetStop;
    private final int[] firstCall;                                // per pattern: where to start scanning; -1: not at all

    public Raptor(TransitNetwork net, LiveTimes live, Choice choice) {
        this.net = net;
        this.live = live;
        this.choice = choice;
        int n = net.stops().size();
        for (int k = 0; k <= MAX_RIDES; k++) {
            ready[k] = new int[n];
            cameFrom[k] = new int[n];
            ridePattern[k] = new int[n];
            rideTrip[k] = new int[n];
            rideBoard[k] = new int[n];
            rideAlight[k] = new int[n];
        }
        arrived = new int[n];
        bestReady = new int[n];
        toTarget = new int[n];
        targetStop = new int[n];
        firstCall = new int[net.patterns().size()];
    }

    /** The best ways from any of the stops {@code from} to any of {@code to}, setting off at {@code at}: fewest rides first. */
    public List<Itinerary> search(int[] from, int[] to, int at) {
        for (int k = 0; k <= MAX_RIDES; k++) {
            Arrays.fill(ready[k], NEVER);
        }
        Arrays.fill(arrived, NEVER);
        Arrays.fill(bestReady, NEVER);
        Arrays.fill(toTarget, NEVER);
        for (int t : to) {
            toTarget[t] = 0;
            targetStop[t] = t;
        }
        for (int t : to) {
            for (Walk w : net.walksFrom(t)) {                     // walks are the same both ways
                if (w.seconds() < toTarget[w.to()]) {
                    toTarget[w.to()] = w.seconds();
                    targetStop[w.to()] = t;
                }
            }
        }
        List<Integer> marked = new ArrayList<>();
        for (int s : from) {
            reach(0, s, s, at, marked);
        }
        for (int s : from) {
            for (Walk w : net.walksFrom(s)) {
                reach(0, w.to(), s, at + w.seconds(), marked);
            }
        }

        List<Itinerary> found = new ArrayList<>();
        int best = NEVER;
        for (int k = 1; k <= choice.maxChanges() + 1 && !marked.isEmpty(); k++) {
            Arrays.fill(firstCall, -1);
            for (int s : marked) {
                for (Call c : net.callsAt(s)) {
                    int now = firstCall[c.pattern()];
                    firstCall[c.pattern()] = now < 0 ? c.position() : Math.min(now, c.position());
                }
            }
            List<Integer> reached = new ArrayList<>();
            int end = -1;
            for (int p = 0; p < firstCall.length; p++) {
                if (firstCall[p] < 0) {
                    continue;
                }
                Pattern pattern = net.patterns().get(p);
                if (!choice.modes().contains(pattern.mode())) {
                    continue;
                }
                int trip = -1;
                int board = -1;
                for (int i = firstCall[p]; i < pattern.stops().length; i++) {
                    if (!pattern.boards()[i]) {
                        continue;
                    }
                    int s = pattern.stops()[i];
                    if (trip >= 0) {
                        int a = live.arrival(p, trip, i);
                        if (a < arrived[s] && a < best) {
                            arrived[s] = a;
                            ridePattern[k][s] = p;
                            rideTrip[k][s] = trip;
                            rideBoard[k][s] = board;
                            rideAlight[k][s] = i;
                            reached.add(s);
                            if (toTarget[s] != NEVER && a + toTarget[s] < best) {
                                best = a + toTarget[s];
                                end = s;
                            }
                        }
                    }
                    int since = ready[k - 1][s];
                    if (since < best && (trip < 0 || since < live.departure(p, trip, i))) {
                        int earlier = earliest(p, pattern, i, since);
                        if (earlier >= 0 && (trip < 0 || live.departure(p, earlier, i) < live.departure(p, trip, i))) {
                            trip = earlier;
                            board = i;
                        }
                    }
                }
            }
            if (end >= 0) {
                found.add(trace(k, end));
            }
            marked = new ArrayList<>();
            for (int s : reached) {
                int off = arrived[s] + choice.changeS();
                reach(k, s, s, off, marked);
                for (Walk w : net.walksFrom(s)) {
                    reach(k, w.to(), s, off + w.seconds(), marked);
                }
            }
        }
        return found;
    }

    private void reach(int k, int stop, int via, int at, List<Integer> marked) {
        if (at < bestReady[stop]) {
            bestReady[stop] = at;
            ready[k][stop] = at;
            cameFrom[k][stop] = via;
            marked.add(stop);
        }
    }

    /** The first trip expected to leave the call at or after {@code since}; -1: none for hours. */
    private int earliest(int p, Pattern pattern, int i, int since) {
        Trip[] trips = pattern.trips();
        int lo = 0;
        int hi = trips.length;
        int from = since - live.latest(p);                        // a trip due before then has left even if it runs late
        while (lo < hi) {
            int mid = (lo + hi) >>> 1;
            if (trips[mid].departure(i) < from) {
                lo = mid + 1;
            } else {
                hi = mid;
            }
        }
        int best = -1;
        int bestAt = since + MAX_WAIT_S;
        for (int t = lo; t < trips.length && trips[t].departure(i) < bestAt; t++) {   // none leaves before its time
            int at = live.departure(p, t, i);
            if (at >= since && at < bestAt) {
                best = t;
                bestAt = at;
            }
        }
        return best;
    }

    /** Back from the last stop to the start. */
    private Itinerary trace(int rides, int lastStop) {
        List<Itinerary.Part> parts = new ArrayList<>();
        if (toTarget[lastStop] > 0) {
            parts.add(new Itinerary.Walk(lastStop, targetStop[lastStop], toTarget[lastStop]));
        }
        int s = lastStop;
        for (int k = rides; k >= 1; k--) {
            int p = ridePattern[k][s];
            parts.add(new Itinerary.Ride(p, rideTrip[k][s], rideBoard[k][s], rideAlight[k][s]));
            int boardedAt = net.patterns().get(p).stops()[rideBoard[k][s]];
            s = cameFrom[k - 1][boardedAt];
            if (s != boardedAt) {
                parts.add(new Itinerary.Walk(s, boardedAt, walk(s, boardedAt)));
            }
        }
        Collections.reverse(parts);
        return new Itinerary(List.copyOf(parts));
    }

    private int walk(int from, int to) {
        for (Walk w : net.walksFrom(from)) {
            if (w.to() == to) {
                return w.seconds();
            }
        }
        throw new IllegalStateException("no walk between stops " + from + " and " + to);
    }
}
