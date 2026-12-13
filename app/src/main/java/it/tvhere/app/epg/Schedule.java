package it.tvhere.app.epg;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/** One channel's programs in time order, and what is on at a given moment. */
public final class Schedule {
    /** The program on at a moment, or null, and the one after it, or null. */
    public record NowNext(Program now, Program next) {}

    private Schedule() {}

    /**
     * Sorts one channel's programs and makes them follow one another: of two programs starting together
     * the first listed stays, a program overlapping the next one or without a stop ends when the next one
     * starts, and programs still without any duration are dropped. Gaps stay, since nothing is known about them.
     */
    public static List<Program> normalize(List<Program> programs) {
        List<Program> sorted = new ArrayList<>(programs);
        sorted.sort(Comparator.comparingLong(Program::start)); // Stable: ties keep the guide's order.
        List<Program> result = new ArrayList<>(sorted.size());
        for (int i = 0; i < sorted.size(); i++) {
            Program program = sorted.get(i);
            if (!result.isEmpty() && result.get(result.size() - 1).start() == program.start()) continue;
            Program next = null;
            for (int j = i + 1; j < sorted.size(); j++) {
                if (sorted.get(j).start() > program.start()) {
                    next = sorted.get(j);
                    break;
                }
            }
            // An overlap ends at the next start, and so does a program the guide gave no stop.
            if (next != null && (next.start() < program.stop() || program.stop() <= program.start())) {
                program = program.withStop(next.start());
            }
            if (program.stop() > program.start()) result.add(program);
        }
        return result;
    }

    /** What is on at {@code moment} in a normalized schedule, and what follows it. */
    public static NowNext at(List<Program> schedule, long moment) {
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
        Program now = null;
        if (firstAfter > 0) {
            Program candidate = schedule.get(firstAfter - 1);
            if (moment < candidate.stop()) now = candidate;
        }
        Program next = firstAfter < schedule.size() ? schedule.get(firstAfter) : null;
        return new NowNext(now, next);
    }
}
