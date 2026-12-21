package it.tvhere.app.sources;

import android.util.Xml;

import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.Set;
import java.util.TreeSet;
import java.util.zip.GZIPInputStream;

import org.xmlpull.v1.XmlPullParser;

import it.tvhere.app.epg.Channel;
import it.tvhere.app.epg.EpgDatabase;
import it.tvhere.app.epg.Program;
import it.tvhere.app.epg.Schedule;
import it.tvhere.app.net.HttpText;
import it.tvhere.app.net.HttpText.Validators;

/**
 * Keeps the phone's guide current from the epgshare01 XMLTV file of a country. The file is regenerated
 * a few times a day; the phone asks at most every few hours whether it changed.
 * Blocking: call from {@link it.tvhere.app.net.Background#IO}.
 */
public final class EpgRefresh {
    public static final String SOURCE = "https://epgshare01.online/epgshare01/";
    private static final long CHECK_INTERVAL_MS = TimeUnit.HOURS.toMillis(6);
    private static final long COVERAGE_CONFIRMATION_MS = TimeUnit.MINUTES.toMillis(30);
    private static final String PENDING_COVERAGE = "pending_coverage";
    private static final int TIMEOUT_MS = 30_000;
    private static final String USER_AGENT = "TvHere (Android)";

    private EpgRefresh() {}

    static boolean validCoverage(long usable, long previous) {
        return usable > 0 && usable * 2 >= previous;
    }

    static boolean confirmedCoverage(String previous, String candidate, long now) {
        if (previous == null || !previous.endsWith(":" + candidate)) return false;
        long firstSeen = Long.parseLong(previous.substring(0, previous.indexOf(':')));
        return now >= firstSeen && now - firstSeen >= COVERAGE_CONFIRMATION_MS;
    }

    private static void checkInterrupted() throws InterruptedException {
        if (Thread.currentThread().isInterrupted()) throw new InterruptedException();
    }

    /** The guide of a country, such as IT. */
    public static String url(String country) {
        return SOURCE + "epg_ripper_" + country + "1.xml.gz";
    }

    public static synchronized EpgDatabase.Summary refresh(EpgDatabase db, String country, boolean force) throws Exception {
        checkInterrupted();
        long now = System.currentTimeMillis();
        String checked = db.meta("checked_at");
        boolean recent = checked != null && now >= Long.parseLong(checked)
                && now - Long.parseLong(checked) < CHECK_INTERVAL_MS && country.equals(db.meta("country"));
        if (!force && recent && db.summary().programs() > 0) return db.summary();
        boolean reuse = country.equals(db.meta("country")) && db.summary().programs() > 0;
        Validators known = reuse ? new Validators(db.meta("etag"), db.meta("modified")) : Validators.NONE;
        long started = System.nanoTime();
        Validators fresh = HttpText.streamIfChanged(url(country), TIMEOUT_MS, known, (body, validators) -> {
            List<Channel> channels = new ArrayList<>();
            Map<String, List<Program>> schedules = new HashMap<>();
            try (Reader reader = XmltvParser.withoutByteOrderMark(new InputStreamReader(
                    new GZIPInputStream(body, 1 << 16), StandardCharsets.UTF_8))) {
                XmlPullParser xml = Xml.newPullParser();
                xml.setInput(reader);
                XmltvParser.parse(xml, new XmltvParser.Sink() {
                    @Override public void channel(Channel channel) {
                        channels.add(channel);
                    }
                    @Override public void program(Program program) {
                        schedules.computeIfAbsent(program.channelId(), id -> new ArrayList<>()).add(program);
                    }
                });
            }
            Map<String, List<Program>> normalized = new LinkedHashMap<>();
            for (Map.Entry<String, List<Program>> entry : schedules.entrySet()) {
                normalized.put(entry.getKey(), Schedule.normalize(entry.getValue()));
            }
            Set<String> usable = new TreeSet<>();
            for (Channel channel : channels) {
                List<Program> listings = normalized.get(channel.id());
                if (listings != null && listings.stream().anyMatch(p -> p.stop() > now / 1000)) {
                    usable.add(channel.id());
                }
            }
            if (usable.isEmpty()) throw new java.io.IOException("XMLTV guide has no upcoming listings");
            long previous = db.programCounts().keySet().stream()
                    .filter(id -> !"IT".equals(country) || !id.contains(":")).count();
            if (!validCoverage(usable.size(), previous)) {
                // Check the same set of channels on a later fetch before replacing a larger cached guide.
                byte[] digest = java.security.MessageDigest.getInstance("SHA-256")
                        .digest(String.join("\n", usable).getBytes(StandardCharsets.UTF_8));
                String candidate = android.util.Base64.encodeToString(digest, android.util.Base64.NO_WRAP);
                String pending = db.meta(PENDING_COVERAGE);
                if (!confirmedCoverage(pending, candidate, now)) {
                    if (pending == null || !pending.endsWith(":" + candidate)) {
                        db.setMeta(PENDING_COVERAGE, now + ":" + candidate);
                    }
                    throw new java.io.IOException("Awaiting confirmation of reduced XMLTV guide: " + usable.size());
                }
            }
            checkInterrupted();
            db.replace(channels, normalized, now / 1000);
            return validators;
        }, "User-Agent", USER_AGENT);
        if (fresh != null) {
            db.setMeta("etag", fresh.etag());
            db.setMeta("modified", fresh.lastModified());
            db.setMeta("country", country);
            android.util.Log.i("TvHere", "Guide import took "
                    + TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started) + " ms");
        }
        db.setMeta(PENDING_COVERAGE, null);
        db.setMeta("checked_at", Long.toString(now));
        return db.summary();
    }
}
