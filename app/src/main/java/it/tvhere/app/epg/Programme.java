package it.tvhere.app.epg;

import java.util.List;

/**
 * One broadcast. Times are epoch seconds. {@code season} and {@code episode} are 0 when unknown;
 * the text fields are null when the guide leaves them out.
 */
public record Programme(String channelId, long start, long stop, String title, String subtitle, String description,
                        List<String> categories, String image, int season, int episode, String year, String country,
                        String rating, boolean premiere, List<String> directors, List<String> actors) {
    public Programme withStop(long newStop) {
        return new Programme(channelId, start, newStop, title, subtitle, description, categories, image, season,
                episode, year, country, rating, premiere, directors, actors);
    }

    public long duration() {
        return stop - start;
    }
}
