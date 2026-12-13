package it.tvhere.app.epg;

import java.util.regex.Pattern;

/** Guide titles as a viewer reads them. */
public final class Titles {
    /** Some guides put the season in front of the title: "Stag. 2026 - Scena Aperta". */
    private static final Pattern SEASON_PREFIX = Pattern.compile("^Stag\\.\\s*\\d+\\s*-\\s*");
    /** ...or after it: "Uozzap Cinema - Stag. 20 Ep. 19". */
    private static final Pattern SEASON_SUFFIX = Pattern.compile("\\s*-\\s*Stag\\.\\s*\\d+(\\s*Ep\\.\\s*\\d+)?\\s*$");

    private Titles() {}

    public static String clean(String title) {
        if (title == null) return null;
        String cleaned = SEASON_PREFIX.matcher(title).replaceFirst("");
        cleaned = SEASON_SUFFIX.matcher(cleaned).replaceFirst("").trim();
        return cleaned.isEmpty() ? title.trim() : cleaned;
    }

    /** A real season number: guides also put the year there, as season 2026. */
    public static boolean isSeason(int season) {
        return season > 0 && season < 1900;
    }
}
