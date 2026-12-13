package it.tvhere.app.sources;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.List;
import org.junit.Test;

import it.tvhere.app.epg.Program;

public class RaiPlayRefreshTest {
    private static final String JSON = "{\"events\":["
            + "{\"name\":\"Atletica - Europei di Cross 2026\",\"episode_title\":\"Europei di Cross\",\"episode\":\"\","
            + "\"season\":\"2026\",\"description\":\"A Belgrado\",\"date\":\"13/12/2026\",\"hour\":\"23:40\","
            + "\"duration\":\"01:20:00\",\"image\":\"/dl/img/x.jpg\",\"dfp\":{\"escaped_typology_name\":\"Sport\"},"
            + "\"program\":{\"name\":\"Atletica\"}},"
            + "{\"name\":\"Generazione Bellezza - Ostana - S4E3\",\"episode_title\":\"Ostana\",\"episode\":\"3\","
            + "\"season\":\"4\",\"date\":\"13/12/2026\",\"hour\":\"bad\",\"duration\":\"00:25:00\"},"
            + "{\"name\":\"Generazione Bellezza - Ostana - S4E3\",\"episode_title\":\"Ostana\",\"episode\":\"3\","
            + "\"season\":\"4\",\"date\":\"14/12/2026\",\"hour\":\"01:00\",\"duration\":\"00:25:00\","
            + "\"program\":{\"name\":\"Generazione Bellezza\"}}]}";

    @Test public void readsADayOfRaiPlay() throws Exception {
        List<Program> programs = RaiPlayRefresh.parse("raiplay:italiana", JSON);
        assertEquals(2, programs.size());
        Program sport = programs.get(0);
        assertEquals("Atletica - Europei di Cross 2026", sport.title());
        assertNull(sport.subtitle());
        long start = ZonedDateTime.of(2026, 12, 13, 23, 40, 0, 0, ZoneId.of("Europe/Rome")).toEpochSecond();
        assertEquals(start, sport.start());
        assertEquals(start + 80 * 60, sport.stop());
        assertEquals("https://www.raiplay.it/dl/img/x.jpg", sport.image());
        assertEquals(List.of("Sport"), sport.categories());
        Program series = programs.get(1);
        assertEquals("Generazione Bellezza", series.title());
        assertEquals("Ostana", series.subtitle());
        assertEquals(4, series.season());
        assertEquals(3, series.episode());
    }

    @Test public void namesCategoriesForViewers() {
        assertEquals("Serie TV", RaiPlayRefresh.category("SerieTV"));
        assertEquals("Film", RaiPlayRefresh.category("Film"));
        assertNull(RaiPlayRefresh.category("ProgrammiTv"));
        assertNull(RaiPlayRefresh.category("Qualcosaltro"));
    }

    @Test public void readsDurations() {
        assertEquals(4 * 3600 + 20 * 60, RaiPlayRefresh.seconds("04:20:00"));
        assertEquals(0, RaiPlayRefresh.seconds("soon"));
    }

    @Test public void replayRequiresVideoAndBroadcasterHost() throws Exception {
        String feed = JSON.replace("\"season\":",
                "\"has_video\":true,\"weblink\":\"/video/replay.html\",\"season\":");
        assertEquals("https://www.raiplay.it/video/replay.html",
                RaiPlayRefresh.parse("test", feed).get(0).withStop(100).replayUrl());
        assertNull(RaiPlayRefresh.parse("test", feed.replace("true", "false")).get(0).replayUrl());
        assertNull(RaiPlayRefresh.parse("test", feed.replace("/video/replay.html",
                "https://example.org/video/a")).get(0).replayUrl());
    }
}
