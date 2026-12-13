package it.tvhere.app.epg;

import static org.junit.Assert.assertEquals;

import java.util.List;
import org.junit.Test;

public class FavoritesTest {
    private static ChannelCatalog.Entry free(String name, int number) {
        return new ChannelCatalog.Entry(name, number, ChannelCatalog.Group.FREE, List.of(), null);
    }

    @Test public void startsWithTheFirstNineFreeChannels() {
        List<ChannelCatalog.Entry> catalog = List.of(free("Rai 1", 1), free("Rai 2", 2), free("Nove", 9),
                free("Twenty", 20), new ChannelCatalog.Entry("Sky Uno", 0, ChannelCatalog.Group.SKY, List.of(), null));
        assertEquals(List.of("Rai 1", "Rai 2", "Nove"), Favorites.defaults(catalog));
    }
}
