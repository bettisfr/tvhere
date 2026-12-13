package it.tvhere.app.sources;

import org.junit.Test;
import static org.junit.Assert.*;

public class NovePicturesTest {
    @Test public void recognizesPremieresAndLeavesUnknownShowsAlone() {
        assertEquals("che-tempo-che-fa", NovePictures.page("Che tempo che fa - 1^TV"));
        assertEquals("comedy-match", NovePictures.page("Comedy Match - PrimaTV"));
        assertNull(NovePictures.page("Altro programma"));
    }

    @Test public void extractsOnlyBroadcasterArtwork() {
        String image = "https://d2v9mhsiek5lbq.cloudfront.net/show.jpg";
        String html = "<meta property=\"og:image\" content=\"" + image + "\">";
        assertEquals(image, NovePictures.extract(html));
        assertNull(NovePictures.extract(html.replace("cloudfront.net", "example.org")));
    }
}
