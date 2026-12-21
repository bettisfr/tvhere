package it.tvhere.app.sources;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import it.tvhere.app.epg.ChannelCatalog;
import it.tvhere.app.epg.EpgDatabase;
import it.tvhere.app.epg.Program;
import it.tvhere.app.epg.Schedule;
import it.tvhere.app.net.HttpText;

/**
 * Schedules of RaiPlay's streaming-only channels, which the XMLTV guide lacks, from RaiPlay's own daily
 * schedule files. A catalog channel takes them with a guide id such as "raiplay:raiplay-sport-1".
 * Blocking: call from {@link it.tvhere.app.net.Background#IO}.
 */
public final class RaiPlayRefresh {
    private static final String BASE = "https://www.raiplay.it/palinsesto/app/";
    private static final ZoneId ROME = ZoneId.of("Europe/Rome");
    private static final DateTimeFormatter FILE_DAY = DateTimeFormatter.ofPattern("dd-MM-yyyy");
    private static final DateTimeFormatter EVENT_TIME = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm");
    private static final long CHECK_INTERVAL_MS = TimeUnit.HOURS.toMillis(6);
    private static final int DAYS_BACK = 1;
    private static final int DAYS_AHEAD = 7;
    private static final int TIMEOUT_MS = 20_000;

    private RaiPlayRefresh() {}

    /** Reports whether listings were fetched and whether requests failed. */
    public static synchronized RefreshResult refresh(EpgDatabase db, List<ChannelCatalog.Entry> entries, boolean force) {
        if (Thread.currentThread().isInterrupted()) return RefreshResult.SKIPPED;
        long now = System.currentTimeMillis();
        // The channels asked for: a catalog that gained some fetches again at once.
        // The parsing's version too, so a change in how schedules are read fetches them again.
        StringBuilder wanted = new StringBuilder("v2;");
        for (ChannelCatalog.Entry entry : entries) {
            for (String id : entry.guideIds()) if (id.startsWith(EpgDatabase.RAIPLAY_PREFIX)) wanted.append(id).append(',');
        }
        String checked = db.meta("raiplay_checked_at");
        if (!force && checked != null && now >= Long.parseLong(checked) && wanted.toString().equals(db.meta("raiplay_ids"))
                && now - Long.parseLong(checked) < CHECK_INTERVAL_MS) return RefreshResult.SKIPPED;
        LocalDate today = LocalDate.now(ROME);
        long started = System.nanoTime();
        // A few requests at a time: each is small, and one at a time took minutes.
        java.util.concurrent.ExecutorService pool = java.util.concurrent.Executors.newFixedThreadPool(6);
        Map<String, List<java.util.concurrent.Future<List<Program>>>> fetches = new java.util.LinkedHashMap<>();
        for (ChannelCatalog.Entry entry : entries) {
            for (String id : entry.guideIds()) {
                if (!id.startsWith(EpgDatabase.RAIPLAY_PREFIX)) continue;
                String slug = id.substring(EpgDatabase.RAIPLAY_PREFIX.length());
                List<java.util.concurrent.Future<List<Program>>> days = new ArrayList<>();
                for (int offset = -DAYS_BACK; offset <= DAYS_AHEAD; offset++) {
                    String address = BASE + slug + "/" + FILE_DAY.format(today.plusDays(offset)) + ".json";
                    days.add(pool.submit(() -> {
                        try {
                            return parse(id, HttpText.read(address, TIMEOUT_MS, "User-Agent", "TvHere (Android)"));
                        } catch (java.io.FileNotFoundException unpublished) {
                            // Event-only channels may have no schedule for a day.
                            return java.util.Collections.emptyList();
                        } catch (Exception error) {
                            android.util.Log.w("TvHere", "RaiPlay schedule failed: " + address + " " + error);
                            return null;
                        }
                    }));
                }
                fetches.put(id, days);
            }
        }
        if (fetches.isEmpty()) {
            pool.shutdownNow();
            return RefreshResult.SKIPPED;
        }
        boolean incomplete = false;
        Map<String, List<Program>> schedules = new HashMap<>();
        try {
            for (Map.Entry<String, List<java.util.concurrent.Future<List<Program>>>> fetch : fetches.entrySet()) {
                List<Program> programs = new ArrayList<>();
                boolean any = false;
                for (java.util.concurrent.Future<List<Program>> day : fetch.getValue()) {
                    List<Program> got = day.get();
                    if (got == null) {
                        incomplete = true;
                        continue;
                    }
                    programs.addAll(got);
                    any = true;
                }
                if (any && !programs.isEmpty()) schedules.put(fetch.getKey(), Schedule.normalize(programs));
            }
        } catch (InterruptedException stopped) {
            Thread.currentThread().interrupt();
            return RefreshResult.SKIPPED;
        } catch (java.util.concurrent.ExecutionException stopped) {
            incomplete = true;
            android.util.Log.w("TvHere", "RaiPlay schedules stopped: " + stopped);
        } finally {
            pool.shutdownNow();
        }
        if (Thread.currentThread().isInterrupted()) return RefreshResult.SKIPPED;
        if (!schedules.isEmpty()) db.replaceSchedules(schedules, now / 1000);
        android.util.Log.i("TvHere", "RaiPlay schedules took "
                + TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started) + " ms for " + schedules.size() + " channels");
        // Retry failed requests on the next launch after a 30-minute cooldown.
        long checkedAt = incomplete || schedules.isEmpty()
                ? now - CHECK_INTERVAL_MS + TimeUnit.MINUTES.toMillis(30) : now;
        db.setMeta("raiplay_checked_at", Long.toString(checkedAt));
        db.setMeta("raiplay_ids", wanted.toString());
        return incomplete ? RefreshResult.INCOMPLETE : RefreshResult.FETCHED;
    }

    /** One day's schedule file of a channel. Times are Italian. */
    static List<Program> parse(String channelId, String json) throws JSONException {
        JSONArray events = new JSONObject(json).optJSONArray("events");
        List<Program> programs = new ArrayList<>();
        if (events == null) return programs;
        for (int i = 0; i < events.length(); i++) {
            JSONObject event = events.getJSONObject(i);
            String name = text(event, "name");
            if (name == null) continue;
            long start;
            try {
                start = LocalDateTime.parse(event.getString("date") + " " + event.getString("hour"), EVENT_TIME)
                        .atZone(ROME).toEpochSecond();
            } catch (RuntimeException unreadable) {
                continue;
            }
            long stop = start + seconds(event.optString("duration"));
            int season = number(event.optString("season"));
            int episode = number(event.optString("episode"));
            JSONObject program = event.optJSONObject("program");
            String series = program == null ? null : text(program, "name");
            String subtitle = text(event, "episode_title");
            // An episode of a series: the series' name, the episode as the subtitle. Else the full name.
            String title = episode > 0 && series != null && subtitle != null ? series : name;
            if (title.equals(name) && subtitle != null && name.contains(subtitle)) subtitle = null;
            JSONObject dfp = event.optJSONObject("dfp");
            String typology = dfp == null ? null : category(text(dfp, "escaped_typology_name"));
            String image = text(event, "image");
            if (image != null && image.startsWith("/")) image = "https://www.raiplay.it" + image;
            else if (image != null && !image.startsWith("https://")) image = null;
            programs.add(new Program(channelId, start, stop, title, subtitle, text(event, "description"),
                    typology == null ? List.of() : List.of(typology), image, season, episode, null, null, null,
                    false, List.of(), List.of(), replay(event)));
        }
        return programs;
    }

    /**
     * RaiPlay's typology as a viewer reads it: its values are joined words such as "SerieTV". The catch-all
     * "ProgrammiTv" and unknown values say nothing and are left out.
     */
    static String category(String typology) {
        if (typology == null) return null;
        return switch (typology) {
            case "Kids" -> "Bambini";
            case "SerieTV" -> "Serie TV";
            case "Fiction", "Sport", "Documentari", "Film", "Musica", "Teatro" -> typology;
            case "Informazionerubrichespeciali" -> "Informazione";
            default -> null;
        };
    }

    private static String text(JSONObject object, String key) {
        String value = object.optString(key, "").trim();
        return value.isEmpty() || value.equals("null") ? null : value;
    }

    private static String replay(JSONObject event) {
        String path = text(event, "weblink");
        if (!event.optBoolean("has_video") || path == null) return null;
        if (path.startsWith("/video/")) return "https://www.raiplay.it" + path;
        return path.startsWith("https://www.raiplay.it/video/") ? path : null;
    }

    private static int number(String value) {
        try {
            return Integer.parseInt(value.trim());
        } catch (NumberFormatException none) {
            return 0;
        }
    }

    /** "04:20:00" in seconds; 0 when unreadable. */
    static long seconds(String duration) {
        String[] parts = duration.split(":");
        if (parts.length != 3) return 0;
        try {
            return Long.parseLong(parts[0]) * 3600 + Long.parseLong(parts[1]) * 60 + Long.parseLong(parts[2]);
        } catch (NumberFormatException none) {
            return 0;
        }
    }
}
