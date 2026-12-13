package it.tvhere.app.epg;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import org.junit.Test;

public class ScheduleTest {
    private static final ZoneId ROME = ZoneId.of("Europe/Rome");

    private static Programme programme(String title, long start, long stop) {
        return new Programme("Rai1.it", start, stop, title, null, null, List.of(), null, 0, 0, null, null, null,
                false, List.of(), List.of());
    }

    private static long rome(String local) {
        return LocalDateTime.parse(local).atZone(ROME).toEpochSecond();
    }

    @Test public void sortsAndKeepsTheFirstOfProgrammesStartingTogether() {
        List<Programme> schedule = Schedule.normalize(List.of(
                programme("Tg1", 2000, 2600),
                programme("UnoMattina", 1000, 2000),
                programme("Duplicate", 1000, 1800)));
        assertEquals(2, schedule.size());
        assertEquals("UnoMattina", schedule.get(0).title());
        assertEquals("Tg1", schedule.get(1).title());
    }

    @Test public void endsOverlapsAtTheNextStartAndKeepsGaps() {
        List<Programme> schedule = Schedule.normalize(List.of(
                programme("Film", 1000, 2500),
                programme("Tg", 2000, 2300),
                programme("After a gap", 3000, 3600)));
        assertEquals(2000, schedule.get(0).stop());
        assertEquals(2300, schedule.get(1).stop());
        assertEquals(3000, schedule.get(2).start());
    }

    @Test public void givesProgrammesWithoutStopTheNextStartAndDropsTheLastOne() {
        List<Programme> schedule = Schedule.normalize(List.of(
                programme("Open", 1000, 1000),
                programme("Next", 1500, 2000),
                programme("Open at the end", 2000, 2000)));
        assertEquals(2, schedule.size());
        assertEquals(1500, schedule.get(0).stop());
    }

    @Test public void findsWhatIsOnAndNext() {
        List<Programme> schedule = Schedule.normalize(List.of(
                programme("A", 1000, 2000), programme("B", 2000, 3000), programme("C", 4000, 5000)));
        assertEquals("A", Schedule.at(schedule, 1000).now().title());
        assertEquals("B", Schedule.at(schedule, 1000).next().title());
        assertEquals("B", Schedule.at(schedule, 2000).now().title());
        // In the gap nothing is on, and C comes next.
        Schedule.NowNext gap = Schedule.at(schedule, 3500);
        assertNull(gap.now());
        assertEquals("C", gap.next().title());
        assertNull(Schedule.at(schedule, 500).now());
        assertEquals("A", Schedule.at(schedule, 500).next().title());
        assertNull(Schedule.at(schedule, 5000).now());
        assertNull(Schedule.at(schedule, 5000).next());
    }

    @Test public void spansMidnightAndTheEndOfSummerTime() {
        // On 25 October 2026 Italian clocks go back from 03:00 to 02:00: this film lasts three hours.
        long start = rome("2026-10-25T01:00");
        long stop = rome("2026-10-25T03:00");
        assertEquals(3 * 3600, stop - start);
        List<Programme> schedule = Schedule.normalize(List.of(
                programme("Late show", rome("2026-10-24T23:30"), start),
                programme("Night film", start, stop)));
        long secondTwoThirty = Instant.parse("2026-10-25T01:30:00Z").getEpochSecond(); // 02:30 winter time.
        assertEquals("Night film", Schedule.at(schedule, secondTwoThirty).now().title());
        assertEquals("Late show", Schedule.at(schedule, rome("2026-10-25T00:10")).now().title());
    }
}
