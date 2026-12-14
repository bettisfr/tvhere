package it.tvhere.app.epg;

import static org.junit.Assert.assertEquals;

import java.util.List;
import java.util.Map;
import org.junit.Test;

public class GenresTest {
    @Test
    public void commonestFirstTiesByNameWithoutCatchAlls() {
        assertEquals(List.of("Film", "Calcio", "Sport"),
                Genres.top(Map.of("Sport", 5, "Film", 9, "Altri", 20, "Calcio", 5, " ", 30, "Musica", 1), 3));
    }
}
