package it.tvhere.app.ui;

import android.content.Context;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

import it.tvhere.app.R;

/** Times and days of programs, in the phone's time zone and the app's language. */
public final class Times {
    private final Context context;
    private final Locale locale;
    private final ZoneId zone = ZoneId.systemDefault();
    private final DateTimeFormatter clock;
    private final DateTimeFormatter weekday;

    public Times(Context context) {
        this.context = context;
        locale = Locale.forLanguageTag(context.getString(R.string.app_language_tag));
        clock = DateTimeFormatter.ofPattern("HH:mm", locale).withZone(zone);
        weekday = DateTimeFormatter.ofPattern("EEE d", locale);
    }

    public ZoneId zone() {
        return zone;
    }

    public String clock(long epochSecond) {
        return clock.format(Instant.ofEpochSecond(epochSecond));
    }

    /** "Today", "Tomorrow", "Yesterday" or a short weekday and date such as "Tue 15". */
    public String day(LocalDate day) {
        LocalDate today = LocalDate.now(zone);
        if (day.equals(today)) return context.getString(R.string.day_today);
        if (day.equals(today.plusDays(1))) return context.getString(R.string.day_tomorrow);
        if (day.equals(today.minusDays(1))) return context.getString(R.string.day_yesterday);
        String text = weekday.format(day);
        return Character.toUpperCase(text.charAt(0)) + text.substring(1);
    }

    public String day(long epochSecond) {
        return day(Instant.ofEpochSecond(epochSecond).atZone(zone).toLocalDate());
    }

    /** "1 h 40 min", "45 min" or "2 h". */
    public String duration(long seconds) {
        long minutes = Math.round(seconds / 60.0);
        long hours = minutes / 60;
        minutes %= 60;
        if (hours == 0) return context.getString(R.string.duration_minutes, minutes);
        if (minutes == 0) return context.getString(R.string.duration_hours, hours);
        return context.getString(R.string.duration_hours_minutes, hours, minutes);
    }
}
