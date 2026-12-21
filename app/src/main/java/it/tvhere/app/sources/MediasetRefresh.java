package it.tvhere.app.sources;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.time.LocalDate;
import java.time.ZoneId;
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
 * Schedules of Mediaset's channels from Mediaset's own listings feed, which reaches further ahead than the
 * XMLTV guide. A catalog channel takes them with a guide id such as "mediaset:C5", by Mediaset's call sign.
 * The feed serves at most a day of one channel a request. Blocking: call from
 * {@link it.tvhere.app.net.Background#IO}.
 */
public final class MediasetRefresh {
    private static final String FEED = "https://api-ott-prod-fe.mediaset.net/PROD/play/feed/allListingFeedEpg/v2.0";
    private static final ZoneId ROME = ZoneId.of("Europe/Rome");
    private static final long CHECK_INTERVAL_MS = TimeUnit.HOURS.toMillis(6);
    private static final int DAYS_BACK = 1;
    private static final int DAYS_AHEAD = 7;
    private static final int TIMEOUT_MS = 20_000;

    private static final java.util.regex.Pattern EPISODE_TITLE = java.util.regex.Pattern.compile(
            "^S(\\d+)\\s*EP?\\s*(\\d+)(?:\\s*[-–—:]\\s*|\\s+|$)(.*)$",
            java.util.regex.Pattern.CASE_INSENSITIVE);

    private MediasetRefresh() {}

    /** Reports whether listings were fetched and whether requests failed. */
    public static synchronized RefreshResult refresh(EpgDatabase db, List<ChannelCatalog.Entry> entries, boolean force) {
        if (Thread.currentThread().isInterrupted()) return RefreshResult.SKIPPED;
        long now = System.currentTimeMillis();
        // The channels asked for: a catalog that gained some fetches again at once.
        StringBuilder wanted = new StringBuilder();
        for (ChannelCatalog.Entry entry : entries) {
            for (String id : entry.guideIds()) if (id.startsWith(EpgDatabase.MEDIASET_PREFIX)) wanted.append(id).append(',');
        }
        String checked = db.meta("mediaset_episode_details_checked_at");
        if (!force && checked != null && now >= Long.parseLong(checked) && wanted.toString().equals(db.meta("mediaset_ids"))
                && now - Long.parseLong(checked) < CHECK_INTERVAL_MS) return RefreshResult.SKIPPED;
        LocalDate today = LocalDate.now(ROME);
        long started = System.nanoTime();
        // A few requests at a time: each is small, and one at a time took minutes.
        java.util.concurrent.ExecutorService pool = java.util.concurrent.Executors.newFixedThreadPool(6);
        Map<String, List<java.util.concurrent.Future<List<Program>>>> fetches = new java.util.LinkedHashMap<>();
        for (ChannelCatalog.Entry entry : entries) {
            for (String id : entry.guideIds()) {
                if (!id.startsWith(EpgDatabase.MEDIASET_PREFIX)) continue;
                String callSign = id.substring(EpgDatabase.MEDIASET_PREFIX.length());
                List<java.util.concurrent.Future<List<Program>>> days = new ArrayList<>();
                for (int offset = -DAYS_BACK; offset <= DAYS_AHEAD; offset++) {
                    long from = today.plusDays(offset).atStartOfDay(ROME).toEpochSecond() * 1000;
                    long to = today.plusDays(offset + 1).atStartOfDay(ROME).toEpochSecond() * 1000;
                    String address = FEED + "?byListingTime=" + from + "~" + to + "&byCallSign=" + callSign;
                    days.add(pool.submit(() -> {
                        try {
                            return parse(id, HttpText.read(address, TIMEOUT_MS, "User-Agent", "TvHere (Android)"));
                        } catch (Exception error) {
                            android.util.Log.w("TvHere", "Mediaset schedule failed: " + callSign + " " + error);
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
            android.util.Log.w("TvHere", "Mediaset schedules stopped: " + stopped);
        } finally {
            pool.shutdownNow();
        }
        if (Thread.currentThread().isInterrupted()) return RefreshResult.SKIPPED;
        if (!schedules.isEmpty()) db.replaceSchedules(schedules, now / 1000);
        android.util.Log.i("TvHere", "Mediaset schedules took "
                + TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started) + " ms for " + schedules.size() + " channels");
        // Retry failed requests on the next launch after a 30-minute cooldown.
        long checkedAt = incomplete || schedules.isEmpty()
                ? now - CHECK_INTERVAL_MS + TimeUnit.MINUTES.toMillis(30) : now;
        db.setMeta("mediaset_episode_details_checked_at", Long.toString(checkedAt));
        db.setMeta("mediaset_ids", wanted.toString());
        return incomplete ? RefreshResult.INCOMPLETE : RefreshResult.FETCHED;
    }

    /** One response of the listings feed. */
    static List<Program> parse(String channelId, String json) throws JSONException {
        List<Program> programs = new ArrayList<>();
        JSONObject response = new JSONObject(json).optJSONObject("response");
        JSONArray entries = response == null ? null : response.optJSONArray("entries");
        if (entries == null) return programs;
        for (int e = 0; e < entries.length(); e++) {
            JSONArray listings = entries.getJSONObject(e).optJSONArray("listings");
            if (listings == null) continue;
            for (int i = 0; i < listings.length(); i++) {
                JSONObject listing = listings.getJSONObject(i);
                JSONObject program = listing.optJSONObject("program");
                String title = text(listing, "mediasetlisting$epgTitle");
                if (title == null && program != null) title = text(program, "title");
                long start = listing.optLong("startTime") / 1000;
                long stop = listing.optLong("endTime") / 1000;
                if (title == null || start <= 0 || stop <= start) continue;
                String subtitle = null;
                List<String> genres = new ArrayList<>();
                String image = null;
                int season = 0;
                int episode = 0;
                String country = null;
                if (program != null) {
                    String programTitle = text(program, "title");
                    // An episode's own title, such as an edition or an episode name, when it adds something.
                    if (programTitle != null && !programTitle.equalsIgnoreCase(title)) subtitle = programTitle;
                    JSONArray kinds = program.optJSONArray("mediasetprogram$genres");
                    if (kinds != null) for (int k = 0; k < kinds.length(); k++) genres.add(kinds.getString(k));
                    JSONObject thumbnails = program.optJSONObject("thumbnails");
                    if (thumbnails != null) {
                        for (String kind : new String[]{"image_horizontal_cover", "image_keyframe_poster"}) {
                            JSONObject picture = thumbnails.optJSONObject(kind);
                            String url = picture == null ? null : text(picture, "url");
                            if (url != null && url.startsWith("https://")) {
                                image = url;
                                break;
                            }
                        }
                    }
                    season = number(program.optString("mediasetprogram$displaySeason"));
                    JSONArray countries = program.optJSONArray("mediasetprogram$countryProduction");
                    if (countries != null && countries.length() > 0) country = countries.optString(0, null);
                }
                String shortDescription = text(listing, "mediasetlisting$shortDescription");
                var details = EPISODE_TITLE.matcher(shortDescription == null ? "" : shortDescription);
                if (!details.matches()) details = EPISODE_TITLE.matcher(subtitle == null ? "" : subtitle);
                if (details.matches()) {
                    season = number(details.group(1));
                    episode = number(details.group(2));
                    subtitle = details.group(3).trim();
                    if (subtitle.isEmpty()) subtitle = null;
                }
                String description = text(listing, "description");
                if (description == null && program != null) description = text(program, "description");
                programs.add(new Program(channelId, start, stop, title, subtitle, description, genres, image,
                        season, episode, null, country, null, false, List.of(), List.of(), replay(program)));
            }
        }
        return programs;
    }

    private static String text(JSONObject object, String key) {
        String value = object.optString(key, "").trim();
        return value.isEmpty() || value.equals("null") ? null : value;
    }

    private static String replay(JSONObject program) {
        if (program == null || !program.optBoolean("mediasetprogram$hasVod")) return null;
        String link = text(program, "mediasetprogram$videoPageUrl");
        if (link == null) return null;
        if (link.startsWith("//")) link = "https:" + link;
        return link.startsWith("https://mediasetinfinity.mediaset.it/video/") ? link : null;
    }

    private static int number(String value) {
        try {
            return Integer.parseInt(value.trim());
        } catch (NumberFormatException none) {
            return 0;
        }
    }
}
