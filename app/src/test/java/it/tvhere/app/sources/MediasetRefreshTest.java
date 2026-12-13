package it.tvhere.app.sources;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import java.util.List;
import org.junit.Test;

import it.tvhere.app.epg.Program;

public class MediasetRefreshTest {
    private static final String JSON = "{\"response\":{\"entries\":[{\"listings\":["
            + "{\"mediasetlisting$epgTitle\":\"Tg4\",\"description\":\"Notizie\",\"startTime\":1797159600000,"
            + "\"endTime\":1797161220000,\"program\":{\"title\":\"Edizione ore 12.00\",\"mediasetprogram$genres\":[\"Telegiornale\"],"
            + "\"mediasetprogram$displaySeason\":\"0\",\"mediasetprogram$countryProduction\":[\"ITALIA\"],"
            + "\"thumbnails\":{\"image_horizontal_cover\":{\"url\":\"https://static2.mediasetplay.mediaset.it/a.jpg\"}}}},"
            + "{\"mediasetlisting$epgTitle\":\"La signora in giallo\",\"startTime\":1797161220000,\"endTime\":1797164220000,"
            + "\"program\":{\"title\":\"La signora in giallo\",\"description\":\"Jessica indaga\",\"mediasetprogram$displaySeason\":\"7\"}},"
            + "{\"mediasetlisting$epgTitle\":\"Broken\",\"startTime\":5,\"endTime\":4}]}]}}";

    @Test public void readsMediasetListings() throws Exception {
        List<Program> programs = MediasetRefresh.parse("mediaset:R4", JSON);
        assertEquals(2, programs.size());
        Program news = programs.get(0);
        assertEquals("Tg4", news.title());
        assertEquals("Edizione ore 12.00", news.subtitle());
        assertEquals(1797159600L, news.start());
        assertEquals(1797161220L, news.stop());
        assertEquals(List.of("Telegiornale"), news.categories());
        assertEquals("https://static2.mediasetplay.mediaset.it/a.jpg", news.image());
        assertEquals("ITALIA", news.country());
        Program series = programs.get(1);
        assertNull(series.subtitle());
        assertEquals("Jessica indaga", series.description());
        assertEquals(7, series.season());
        assertNull(series.image());
    }

    @Test public void replayRequiresVideoAndBroadcasterHost() throws Exception {
        String feed = JSON.replace("\"mediasetprogram$displaySeason\":",
                "\"mediasetprogram$hasVod\":true,\"mediasetprogram$videoPageUrl\":\"//mediasetinfinity.mediaset.it/video/a/b\",\"mediasetprogram$displaySeason\":");
        assertEquals("https://mediasetinfinity.mediaset.it/video/a/b",
                MediasetRefresh.parse("test", feed).get(0).withStop(100).replayUrl());
        assertNull(MediasetRefresh.parse("test", feed.replace("true", "false")).get(0).replayUrl());
        assertNull(MediasetRefresh.parse("test", feed.replace("//mediasetinfinity.mediaset.it/video/a/b",
                "https://example.org/video/a")).get(0).replayUrl());
    }
}
