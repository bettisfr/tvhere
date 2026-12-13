package it.tvhere.app.epg;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.Test;

public class ChannelCatalogTest {
    @Test public void currentListingWinsThenDirectSource() throws Exception {
        var entries = ChannelCatalog.parse(JSON.replace("Rai1.it", "raiplay:rai-1"));
        var counts = Map.of("Rai.1.HD..101.it", 131, "raiplay:rai-1", 50);
        assertEquals("raiplay:rai-1", ChannelCatalog.resolve(entries, counts, counts.keySet()).get(0).guideId());
        assertEquals("Rai.1.HD..101.it", ChannelCatalog.resolve(entries, counts,
                Set.of("Rai.1.HD..101.it")).get(0).guideId());
        assertEquals("raiplay:rai-1", ChannelCatalog.resolve(entries, counts,
                Set.of("raiplay:rai-1")).get(0).guideId());
    }

    private static final String JSON = "{\"groups\":["
            + "{\"id\":\"sky\",\"channels\":[{\"name\":\"Sky Uno\",\"guide\":[\"Sky.Uno.it\"]}]},"
            + "{\"id\":\"free\",\"channels\":[{\"name\":\"Rai 2\",\"number\":2,\"guide\":[\"Rai.2.HD..102.it\",\"Rai2.it\"],"
            + "\"live\":\"https://www.raiplay.it/dirette/rai2\"},"
            + "{\"name\":\"Rai 1\",\"number\":1,\"guide\":[\"Rai.1.HD..101.it\",\"Rai1.it\"]},"
            + "{\"name\":\"QVC\",\"number\":32,\"guide\":[\"QVC.it\"]}]}]}";

    @Test public void ordersByRemoteAndPicksTheFullestGuideChannel() throws Exception {
        List<ChannelCatalog.Listed> listed = ChannelCatalog.resolve(ChannelCatalog.parse(JSON),
                Map.of("Rai.1.HD..101.it", 131, "Rai1.it", 119, "Rai.2.HD..102.it", 10, "Rai2.it", 133, "Sky.Uno.it", 85));
        assertEquals(List.of("Rai 1", "Rai 2", "QVC", "Sky Uno"), listed.stream().map(l -> l.entry().name()).toList());
        assertEquals("Rai.1.HD..101.it", listed.get(0).guideId());
        assertEquals("Rai2.it", listed.get(1).guideId());
        assertNull(listed.get(2).guideId());
        assertEquals(0, listed.get(3).entry().number());
        assertEquals(ChannelCatalog.Group.SKY, listed.get(3).entry().group());
        assertEquals("https://www.raiplay.it/dirette/rai2", listed.get(1).entry().live());
        assertNull(listed.get(0).entry().live());
    }

    @Test public void theShippedCatalogIsConsistent() throws Exception {
        String json = new String(Files.readAllBytes(Path.of("src/main/assets/channels-it.json")), java.nio.charset.StandardCharsets.UTF_8);
        List<ChannelCatalog.Entry> entries = ChannelCatalog.parse(json);
        assertTrue(entries.size() >= 60);
        Set<Integer> numbers = new HashSet<>();
        Set<String> names = new HashSet<>();
        Set<String> ids = new HashSet<>();
        for (ChannelCatalog.Entry entry : entries) {
            assertTrue(entry.name(), names.add(entry.name()));
            assertTrue(entry.name(), !entry.guideIds().isEmpty());
            for (String id : entry.guideIds()) assertTrue(id, ids.add(id));
            if (entry.group() == ChannelCatalog.Group.FREE) assertTrue(entry.name(), numbers.add(entry.number()));
            else assertEquals(entry.name(), 0, entry.number());
        }
        assertTrue(numbers.containsAll(List.of(1, 2, 3, 4, 5, 6, 7, 8, 9)));
        // Live links only for free-to-air channels, on their broadcasters' own sites.
        for (ChannelCatalog.Entry entry : entries) {
            if (entry.live() == null) continue;
            assertTrue(entry.name(), entry.group() == ChannelCatalog.Group.FREE
                    || entry.group() == ChannelCatalog.Group.RAIPLAY);
            assertTrue(entry.live(), entry.live().matches("https://(www\\.raiplay\\.it|mediasetinfinity\\.mediaset\\.it"
                    + "|www\\.la7play\\.it|www\\.tv8\\.it|www\\.cielotv\\.it|tg24\\.sky\\.it"
                    + "|nove\\.tv|realtime\\.it|dmax\\.it|foodnetwork\\.it|giallotv\\.it|discoveryturbo\\.it)/.+"));
        }
    }
}
