package it.tvhere.app.reminders;

import org.junit.Test;
import java.util.List;
import java.util.Set;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class SeriesRefreshTest {
    private static Reminder rule(boolean series, String country) {
        return new Reminder("Channel", "channel", "Show", 1, 10, series, 0, country);
    }

    @Test public void singleRemindersDoNotRequireBackgroundDownloads() {
        assertTrue(SeriesRefresh.countries(List.of(rule(false, "IT"))).isEmpty());
        assertTrue(SeriesRefresh.countries(List.of()).isEmpty());
    }

    @Test public void refreshesEachSeriesCountryOnceIncludingInactiveUiCountries() {
        assertEquals(Set.of("IT", "GB"), SeriesRefresh.countries(List.of(
                rule(true, "IT"), rule(true, "IT"), rule(true, "GB"), rule(false, "FR"))));
    }
}
