package it.tvhere.app.reminders;

import org.json.JSONArray;
import org.json.JSONException;

import java.util.Locale;
import it.tvhere.app.epg.Titles;

/** Epoch seconds. A series keeps its original lower bound and the last airing already notified. */
public record Reminder(String channel, String guideId, String title, long start, int minutes,
                       boolean series, long sent, String country) {
    public Reminder(String channel, String guideId, String title, long start, int minutes, boolean series, long sent) {
        this(channel, guideId, title, start, minutes, series, sent, "IT");
    }
    public String key() {
        return ("IT".equals(country) ? "" : country + "\n") + channel + "\n" + normalized(title) + "\n" + (series ? "series" : start);
    }

    static String normalized(String title) {
        return Titles.pictureTitle(title).trim().toLowerCase(Locale.ROOT);
    }

    boolean matches(String candidate, long time, long now) {
        return time >= start && time > now && time > sent && normalized(title).equals(normalized(candidate));
    }

    long trigger(long airing) { return airing - minutes * 60L; }

    Reminder delivered(long airing) {
        return new Reminder(channel, guideId, title, start, minutes, series, airing, country);
    }

    String encode() {
        return new JSONArray().put(channel).put(guideId).put(title).put(start).put(minutes).put(series).put(sent).put(country).toString();
    }

    static Reminder decode(String raw) throws JSONException {
        JSONArray data = new JSONArray(raw);
        return new Reminder(data.getString(0), data.getString(1), data.getString(2), data.getLong(3),
                data.getInt(4), data.getBoolean(5), data.getLong(6), data.optString(7, "IT"));
    }
}
