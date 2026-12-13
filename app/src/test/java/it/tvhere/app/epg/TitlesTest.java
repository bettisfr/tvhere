package it.tvhere.app.epg;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class TitlesTest {
    @Test public void dropsTheSeasonInFrontOfTheTitle() {
        assertEquals("Scena Aperta", Titles.clean("Stag. 2026 - Scena Aperta"));
        assertEquals("Uozzap Cinema", Titles.clean("Stag. 19 - Uozzap Cinema"));
        assertEquals("Uozzap Cinema", Titles.clean("Uozzap Cinema - Stag. 20 Ep. 19"));
        assertEquals("Evolution - Il viaggio di Darwin", Titles.clean("Stag. 2026 - Evolution - Il viaggio di Darwin"));
    }

    @Test public void keepsOtherTitles() {
        assertEquals("Tg1", Titles.clean("Tg1"));
        assertEquals("I delitti del BarLume - Il battesimo", Titles.clean("I delitti del BarLume - Il battesimo"));
        assertEquals(null, Titles.clean(null));
    }

    @Test public void spotsGenericCovers() {
        assertTrue(Titles.isPlaceholderImage("https://guidatv.sky.it/uuid/DTT_Cover_aylSk7oKf.png"));
        assertTrue(Titles.isPlaceholderImage("https://guidatv.sky.it/uuid/SportCalcio_Cover_JgZRMKTlp.png"));
        assertFalse(Titles.isPlaceholderImage("https://guidatv.sky.it/uuid/c10bddff-89ad-441f-ba03-4bae33be53dc/cover?territory=IT"));
        assertFalse(Titles.isPlaceholderImage("https://www.raiplay.it/dl/img/2026/12/12/1797071864984_coppa.jpg"));
    }

    @Test public void tellsSeasonsFromYears() {
        assertTrue(Titles.isSeason(3));
        assertFalse(Titles.isSeason(0));
        assertFalse(Titles.isSeason(2026));
    }

    @Test public void pictureTitlesIgnorePremiereLabelsOnlyAtTheEnd() {
        assertEquals("Racconto di una notte", Titles.pictureTitle("Racconto di una notte - PrimaTv"));
        assertEquals("Film", Titles.pictureTitle("Film – Prima TV"));
        assertEquals("Prima TV - Speciale", Titles.pictureTitle("Prima TV - Speciale"));
    }
}
