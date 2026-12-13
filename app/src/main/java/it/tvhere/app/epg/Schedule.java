package it.tvhere.app.epg;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/** One channel's programmes in time order, and what is on at a given moment. */
public final class Schedule {
    /** The programme on at a moment, or null, and the one after it, or null. */
    public record NowNext(Programme now, Programme next) {}

    private Schedule() {}

    /**
     * Sorts one channel's programmes and makes them follow one another: of two programmes starting together
     * the first listed stays, a programme overlapping the next one or without a stop ends when the next one
     * starts, and programmes still without any duration are dropped. Gaps stay, since nothing is known about them.
     */
    public static List<Programme> normalize(List<Programme> programmes) {
        List<Programme> sorted = new ArrayList<>(programmes);
        sorted.sort(Comparator.comparingLong(Programme::start)); // Stable: ties keep the guide's order.
        List<Programme> result = new ArrayList<>(sorted.size());
        for (int i = 0; i < sorted.size(); i++) {
            Programme programme = sorted.get(i);
            if (!result.isEmpty() && result.get(result.size() - 1).start() == programme.start()) continue;
            Programme next = null;
            for (int j = i + 1; j < sorted.size(); j++) {
                if (sorted.get(j).start() > programme.start()) {
                    next = sorted.get(j);
                    break;
                }
            }
            // An overlap ends at the next start, and so does a programme the guide gave no stop.
            if (next != null && (next.start() < programme.stop() || programme.stop() <= programme.start())) {
                programme = programme.withStop(next.start());
            }
            if (programme.stop() > programme.start()) result.add(programme);
        }
        return result;
    }

    /** What is on at {@code moment} in a normalized schedule, and what follows it. */
    public static NowNext at(List<Programme> schedule, long moment) {
        int low = 0;
        int high = schedule.size() - 1;
        int firstAfter = schedule.size();
        while (low <= high) {
            int middle = (low + high) >>> 1;
            if (schedule.get(middle).start() > moment) {
                firstAfter = middle;
                high = middle - 1;
            } else {
                low = middle + 1;
            }
        }
        Programme now = null;
        if (firstAfter > 0) {
            Programme candidate = schedule.get(firstAfter - 1);
            if (moment < candidate.stop()) now = candidate;
        }
        Programme next = firstAfter < schedule.size() ? schedule.get(firstAfter) : null;
        return new NowNext(now, next);
    }
}
