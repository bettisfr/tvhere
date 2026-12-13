package it.tvhere.app.dashboard;

import java.util.List;
import org.junit.Test;
import static org.junit.Assert.*;

public class DiscoverTest {
    @Test public void primeFiltersRespectGenreBoundaries() {
        assertTrue(Discover.matches(List.of(), 0));
        assertFalse(Discover.matches(List.of("Telefilm"), 1));
        assertTrue(Discover.matches(List.of("Film", "Commedia"), 1));
        assertTrue(Discover.matches(List.of("Serie TV"), 2));
        assertTrue(Discover.matches(List.of("Sport"), 3));
        assertTrue(Discover.matches(List.of("Game Show"), 4));
        assertTrue(Discover.matches(List.of("Per i bimbi piccoli"), 5));
        assertFalse(Discover.matches(List.of(), 5));
    }
}
