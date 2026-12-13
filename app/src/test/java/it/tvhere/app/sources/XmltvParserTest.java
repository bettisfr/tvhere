package it.tvhere.app.sources;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import org.junit.Before;
import org.junit.Test;
import org.kxml2.io.KXmlParser;
import org.xmlpull.v1.XmlPullParser;

import it.tvhere.app.epg.Channel;
import it.tvhere.app.epg.Program;

public class XmltvParserTest {
    private final List<Channel> channels = new ArrayList<>();
    private final List<Program> programs = new ArrayList<>();

    @Before public void parseFixture() throws Exception {
        try (Reader reader = XmltvParser.withoutByteOrderMark(new InputStreamReader(
                XmltvParserTest.class.getResourceAsStream("/xmltv-italy.xml"), StandardCharsets.UTF_8))) {
            // android.util.Xml.newPullParser() returns a namespace-aware KXmlParser.
            XmlPullParser parser = new KXmlParser();
            parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, true);
            parser.setInput(reader);
            XmltvParser.parse(parser, new XmltvParser.Sink() {
                @Override public void channel(Channel channel) { channels.add(channel); }
                @Override public void program(Program program) { programs.add(program); }
            });
        }
    }

    private static long epoch(String instant) {
        return Instant.parse(instant).getEpochSecond();
    }

    @Test public void readsChannelsWithTheirFirstLogo() {
        assertEquals(3, channels.size());
        assertEquals("Sky Uno", channels.get(0).name());
        assertTrue(channels.get(0).logo().startsWith("https://guidatv.sky.it/logo/477skyuno"));
        assertEquals("Sky Uno +", channels.get(1).name());
        assertNull(channels.get(1).logo());
    }

    @Test public void readsEveryProgramDetail() {
        Program lastOfUs = programs.get(2);
        assertEquals("Sky.Atlantic.it", lastOfUs.channelId());
        assertEquals("The Last of Us", lastOfUs.title());
        assertEquals("Convergenza", lastOfUs.subtitle());
        assertTrue(lastOfUs.description().startsWith("Nel mezzo della battaglia"));
        assertEquals(List.of("Intrattenimento", "Fiction"), lastOfUs.categories());
        assertEquals(2, lastOfUs.season());
        assertEquals(7, lastOfUs.episode());
        assertEquals("2025", lastOfUs.year());
        assertEquals("USA", lastOfUs.country());
        assertEquals("14", lastOfUs.rating());
        assertEquals(List.of("Nina Lopez-Corrado"), lastOfUs.directors());
        assertEquals(List.of("Pedro Pascal", "Bella Ramsey", "Kaitlyn Dever"), lastOfUs.actors());
        assertFalse(lastOfUs.premiere());
        assertNull(lastOfUs.image());
        assertTrue(programs.get(3).premiere());
        assertTrue(programs.get(0).image().contains("&version="));
    }

    @Test public void appliesEachTimestampOffset() {
        assertEquals(epoch("2026-12-12T08:00:00Z"), programs.get(0).start());
        assertEquals(epoch("2026-12-12T09:25:00Z"), programs.get(0).stop());
        // +0100 in the same file: 05:30 in Italy is 04:30 UTC.
        assertEquals(epoch("2026-12-12T04:30:00Z"), programs.get(1).start());
    }

    @Test public void keepsProgramsWithoutStopAndDropsUnreadableStarts() {
        assertEquals(5, programs.size());
        Program open = programs.get(4);
        assertEquals("Buon Weekend", open.title());
        // No offset means UTC; without a stop it lasts until normalizing gives it one.
        assertEquals(epoch("2026-12-12T06:30:00Z"), open.start());
        assertEquals(open.start(), open.stop());
        // xmltv_ns counts from zero.
        assertEquals(5, open.season());
        assertEquals(12, open.episode());
    }

    @Test public void readsEpisodeNumbersInBothSystems() {
        assertArrayEquals(new int[]{16, 2}, XmltvParser.episode("onscreen", "S16 E2"));
        assertArrayEquals(new int[]{1, 2}, XmltvParser.episode("onscreen", "s1e2"));
        assertArrayEquals(new int[]{0, 5}, XmltvParser.episode("onscreen", "E5"));
        assertArrayEquals(new int[]{15, 2}, XmltvParser.episode("xmltv_ns", "14.1.0/1"));
        assertArrayEquals(new int[]{0, 3}, XmltvParser.episode("xmltv_ns", ".2."));
        assertNull(XmltvParser.episode("onscreen", "Puntata speciale"));
    }

    @Test public void readsShortTimestamps() {
        assertEquals(epoch("2026-03-29T00:30:00Z"), XmltvParser.time("202603290230 +0200"));
        assertEquals(Long.MIN_VALUE, XmltvParser.time("2026"));
    }

    @Test public void refusesEmptyOrSeverelyReducedGuide() {
        assertFalse(EpgRefresh.validCoverage(0, 0));
        assertFalse(EpgRefresh.validCoverage(49, 100));
        assertTrue(EpgRefresh.validCoverage(50, 100));
        assertTrue(EpgRefresh.validCoverage(80, 0));
    }

    @Test public void reducedCoverageRequiresTheSameChannelsOnALaterFetch() {
        long first = 60_000L;
        long confirmation = first + 30 * 60_000L;
        assertFalse(EpgRefresh.confirmedCoverage(null, "same", confirmation));
        assertFalse(EpgRefresh.confirmedCoverage(first + ":different", "same", confirmation));
        assertFalse(EpgRefresh.confirmedCoverage(first + ":same", "same", confirmation - 1));
        assertTrue(EpgRefresh.confirmedCoverage(first + ":same", "same", confirmation));
    }
}
