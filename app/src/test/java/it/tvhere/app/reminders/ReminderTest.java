package it.tvhere.app.reminders;

import org.junit.Test;
import static org.junit.Assert.*;

public class ReminderTest {
    private final Reminder series = new Reminder("Nove", "Nove.it", "Comedy Match - 1^TV", 6000, 10, true, 0);

    @Test public void persistedRulesKeepDeliveryState() throws Exception {
        Reminder sent = series.delivered(7200);
        assertEquals(sent, Reminder.decode(sent.encode()));
        assertEquals(series.key(), sent.key());
        assertFalse(sent.matches("Comedy Match", 7200, 7100));
        assertTrue(sent.matches("Comedy Match", 8100, 7100));
    }

    @Test public void onlyFutureEpisodesFromSelectedAiring() {
        assertFalse(series.matches("Comedy Match", 5999, 5000));
        assertFalse(series.matches("Comedy Match", 6000, 6000));
        assertTrue(series.matches("COMEDY MATCH", 6000, 5999));
        assertFalse(series.matches("Comedy Match Special", 6000, 5999));
    }

    @Test public void independentChannelsAndSingleAirings() {
        assertNotEquals(series.key(), new Reminder("Rai 1", "rai", "Comedy Match", 6000, 10, true, 0).key());
        assertNotEquals(series.key(), new Reminder("Nove", "Nove.it", "Comedy Match", 6000, 10, false, 0).key());
    }

    @Test public void allLeadTimesUseSeconds() {
        for (int minutes : new int[]{5, 10, 15, 30}) {
            Reminder r = new Reminder("Nove", "Nove.it", "Show", 6000, minutes, false, 0);
            assertEquals(6000 - minutes * 60, r.trigger(6000));
        }
    }
}
