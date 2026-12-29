package it.tvhere.app.epg;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;
import android.database.sqlite.SQLiteStatement;

import java.io.File;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** The guide on the phone: channels and their programs, replaced as a whole by each new download. */
public final class EpgDatabase extends SQLiteOpenHelper {
    private static final String NAME = "guide.db";
    private static final String COUNTRY_PREFIX = "guide-";
    private static final int VERSION = 3;
    /** The past days that can be looked up, for "what did I miss". */
    public static final int DAYS_BACK = 2;
    /** Programs are kept until the first of those days, as a whole, is out of reach. */
    private static final long KEEP_ENDED_SECONDS = (DAYS_BACK + 1) * 24 * 3600;
    /**
     * Guide ids of schedules from broadcasters' own sources rather than the XMLTV guide; such ids have a
     * colon, which XMLTV ids lack.
     */
    public static final String RAIPLAY_PREFIX = "raiplay:";
    public static final String MEDIASET_PREFIX = "mediaset:";

    public record Summary(int channels, int programs, long first, long last) {}

    /** The program a channel is showing: enough for a list row. */
    public record OnAir(String title, long start, long stop) {}

    private static final Map<String, EpgDatabase> instances = new HashMap<>();

    public static EpgDatabase get(Context context) {
        return get(context, GuideCountry.selected(context));
    }

    public static synchronized EpgDatabase get(Context context, String country) {
        return instances.computeIfAbsent(country, code -> new EpgDatabase(context.getApplicationContext(),
                fileName(code)));
    }

    private static String fileName(String country) {
        return GuideCountry.ITALY.equals(country) ? NAME : COUNTRY_PREFIX + country + ".db";
    }

    public static File file(Context context, String country) {
        return context.getDatabasePath(fileName(country));
    }

    /** The countries whose guide is on the phone. */
    public static List<String> stored(Context context) {
        List<String> countries = new ArrayList<>();
        for (String name : context.databaseList()) {
            if (NAME.equals(name)) countries.add(GuideCountry.ITALY);
            else if (name.startsWith(COUNTRY_PREFIX) && name.endsWith(".db")) {
                countries.add(name.substring(COUNTRY_PREFIX.length(), name.length() - ".db".length()));
            }
        }
        return countries;
    }

    private EpgDatabase(Context context, String name) {
        super(context, name, null, VERSION);
    }

    public List<Channel> channels() {
        List<Channel> channels = new ArrayList<>();
        try (Cursor rows = getReadableDatabase().rawQuery("SELECT id, name, logo FROM channel ORDER BY position", null)) {
            while (rows.moveToNext()) channels.add(new Channel(rows.getString(0), rows.getString(1), rows.getString(2)));
        }
        return channels;
    }

    @Override public void onCreate(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE channel (id TEXT PRIMARY KEY, name TEXT NOT NULL, logo TEXT, position INTEGER NOT NULL)");
        db.execSQL("CREATE TABLE program (channel_id TEXT NOT NULL, start INTEGER NOT NULL, stop INTEGER NOT NULL,"
                + " title TEXT NOT NULL, subtitle TEXT, description TEXT, categories TEXT, image TEXT,"
                + " season INTEGER NOT NULL, episode INTEGER NOT NULL, year TEXT, country TEXT, rating TEXT,"
                + " premiere INTEGER NOT NULL, directors TEXT, actors TEXT, replay TEXT, PRIMARY KEY (channel_id, start))");
        db.execSQL("CREATE INDEX program_start ON program (start)");
        db.execSQL("CREATE TABLE meta (key TEXT PRIMARY KEY, value TEXT)");
    }

    @Override public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) {
        if (oldVersion == 2) {
            db.execSQL("ALTER TABLE program ADD COLUMN replay TEXT");
            db.execSQL("DELETE FROM meta WHERE key IN ('raiplay_checked_at','mediaset_checked_at')");
            return;
        }
        db.execSQL("DROP TABLE IF EXISTS channel");
        db.execSQL("DROP TABLE IF EXISTS programme"); // The table's name before version 2.
        db.execSQL("DROP TABLE IF EXISTS program");
        db.execSQL("DROP TABLE IF EXISTS meta");
        onCreate(db);
    }

    /**
     * Replaces the guide with {@code channels}, in guide order, and their normalized {@code schedules}.
     * The XMLTV guides start from yesterday: what a channel showed before its new schedule stays, until it is
     * older than the days kept.
     */
    public void replace(List<Channel> channels, Map<String, List<Program>> schedules, long now) {
        SQLiteDatabase db = getWritableDatabase();
        long oldest = now - KEEP_ENDED_SECONDS;
        db.beginTransaction();
        try (SQLiteStatement channel = db.compileStatement(
                "INSERT OR REPLACE INTO channel (id, name, logo, position) VALUES (?,?,?,?)");
             SQLiteStatement program = db.compileStatement("INSERT OR IGNORE INTO program (channel_id, start, stop,"
                     + " title, subtitle, description, categories, image, season, episode, year, country, rating,"
                     + " premiere, directors, actors, replay) VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)")) {
            // The broadcasters' own schedules are kept: they have their own refresh.
            String own = NAME.equals(getDatabaseName()) ? "channel_id NOT LIKE '%:%'" : "1";
            List<String> stored = new ArrayList<>();
            try (Cursor ids = db.rawQuery("SELECT DISTINCT channel_id FROM program WHERE " + own, null)) {
                while (ids.moveToNext()) stored.add(ids.getString(0));
            }
            for (String id : stored) {
                List<Program> fresh = schedules.get(id);
                if (fresh == null || fresh.isEmpty()) db.delete("program", "channel_id = ?", new String[]{id});
                else db.delete("program", "channel_id = ? AND (stop > ? OR stop < ?)",
                        new String[]{id, Long.toString(fresh.get(0).start()), Long.toString(oldest)});
            }
            db.delete("channel", null, null);
            int position = 0;
            for (Channel entry : channels) {
                channel.clearBindings();
                channel.bindString(1, entry.id());
                channel.bindString(2, entry.name());
                bindText(channel, 3, entry.logo());
                channel.bindLong(4, position++);
                channel.executeInsert();
            }
            insert(program, schedules, oldest);
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
    }

    /** Keep cached intervals outside the received listings, including days whose requests failed. */
    public void replaceSchedules(Map<String, List<Program>> schedules, long now) {
        SQLiteDatabase db = getWritableDatabase();
        db.beginTransaction();
        try (SQLiteStatement program = db.compileStatement("INSERT OR IGNORE INTO program (channel_id, start, stop,"
                + " title, subtitle, description, categories, image, season, episode, year, country, rating,"
                + " premiere, directors, actors, replay) VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)")) {
            db.delete("program", "channel_id LIKE '%:%' AND stop < ?",
                    new String[]{Long.toString(now - KEEP_ENDED_SECONDS)});
            try (SQLiteStatement remove = db.compileStatement(
                    "DELETE FROM program WHERE channel_id = ? AND start < ? AND stop > ?")) {
                for (List<Program> listings : schedules.values()) {
                    for (Program item : listings) {
                        remove.bindString(1, item.channelId());
                        remove.bindLong(2, item.stop());
                        remove.bindLong(3, item.start());
                        remove.executeUpdateDelete();
                    }
                }
            }
            insert(program, schedules, now - KEEP_ENDED_SECONDS);
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
    }

    private static void insert(SQLiteStatement program, Map<String, List<Program>> schedules, long oldest) {
        {
            for (List<Program> schedule : schedules.values()) {
                for (Program entry : schedule) {
                    if (entry.stop() < oldest) continue;
                    program.clearBindings();
                    program.bindString(1, entry.channelId());
                    program.bindLong(2, entry.start());
                    program.bindLong(3, entry.stop());
                    program.bindString(4, entry.title());
                    bindText(program, 5, entry.subtitle());
                    bindText(program, 6, entry.description());
                    bindText(program, 7, joined(entry.categories()));
                    bindText(program, 8, entry.image());
                    program.bindLong(9, entry.season());
                    program.bindLong(10, entry.episode());
                    bindText(program, 11, entry.year());
                    bindText(program, 12, entry.country());
                    bindText(program, 13, entry.rating());
                    program.bindLong(14, entry.premiere() ? 1 : 0);
                    bindText(program, 15, joined(entry.directors()));
                    bindText(program, 16, joined(entry.actors()));
                    bindText(program, 17, entry.replayUrl());
                    program.executeInsert();
                }
            }
        }
    }

    /** Deletes the guide with what is known of its downloads, and gives the space back. */
    public void clear() {
        SQLiteDatabase db = getWritableDatabase();
        db.beginTransaction();
        try {
            db.delete("program", null, null);
            db.delete("channel", null, null);
            db.delete("meta", null, null);
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
        db.execSQL("VACUUM");
    }

    /** Channels that have programs, the number of programs, and the time span they cover. */
    public Summary summary() {
        try (Cursor row = getReadableDatabase().rawQuery("SELECT COUNT(DISTINCT channel_id), COUNT(*), MIN(start),"
                + " MAX(stop) FROM program", null)) {
            row.moveToFirst();
            return new Summary(row.getInt(0), row.getInt(1), row.getLong(2), row.getLong(3));
        }
    }

    /** How many programs each guide channel has. */
    public Map<String, Integer> programCounts() {
        Map<String, Integer> counts = new HashMap<>();
        try (Cursor rows = getReadableDatabase().rawQuery("SELECT channel_id, COUNT(*) FROM program"
                + " GROUP BY channel_id", null)) {
            while (rows.moveToNext()) counts.put(rows.getString(0), rows.getInt(1));
        }
        return counts;
    }

    /** What each guide channel is showing at {@code now}, in epoch seconds. */
    public Map<String, OnAir> onAir(long now) {
        Map<String, OnAir> showing = new HashMap<>();
        String[] moment = {Long.toString(now), Long.toString(now)};
        try (Cursor rows = getReadableDatabase().rawQuery("SELECT channel_id, title, start, stop FROM program"
                + " WHERE start <= ? AND stop > ?", moment)) {
            while (rows.moveToNext()) {
                showing.put(rows.getString(0), new OnAir(rows.getString(1), rows.getLong(2), rows.getLong(3)));
            }
        }
        return showing;
    }

    private static final String PROGRAM_COLUMNS = "channel_id, start, stop, title, subtitle, description,"
            + " categories, image, season, episode, year, country, rating, premiere, directors, actors, replay";

    /** A channel's programs that are on at some time between {@code from} and {@code to}, in time order. */
    public List<Program> programs(String channelId, long from, long to) {
        return programs("channel_id = ? AND start < ? AND stop > ? ORDER BY start",
                channelId, Long.toString(to), Long.toString(from));
    }

    /** What each of {@code channelIds} shows at {@code now}, and what comes after it. */
    public Map<String, Schedule.NowNext> nowNext(java.util.Collection<String> channelIds, long now) {
        Map<String, Schedule.NowNext> result = new HashMap<>();
        if (channelIds.isEmpty()) return result;
        Map<String, List<Program>> listings = new HashMap<>();
        // Bind the time window once and group the rows for the channels the caller wants.
        java.util.Set<String> wanted = new java.util.HashSet<>(channelIds);
        for (Program item : programs("start < ? AND stop > ? ORDER BY start",
                Long.toString(now + 12 * 3600), Long.toString(now))) {
            if (wanted.contains(item.channelId())) {
                listings.computeIfAbsent(item.channelId(), id -> new ArrayList<>()).add(item);
            }
        }
        for (String id : wanted) result.put(id, Schedule.at(listings.getOrDefault(id, List.of()), now));
        return result;
    }

    /**
     * Pictures for a broadcast, best first: its own and those of the same broadcast under the guide's other
     * channels (the same title, once cleaned, starting within five minutes). The guide lists some channels more
     * than once, from sources with different pictures. Then the same title's pictures at other times, its own
     * channel first. Generic placeholders, the same for every program of a kind, are left out.
     */
    public List<String> images(Program program) {
        List<String> images = new ArrayList<>();
        if (program.image() != null && !Titles.isPlaceholderImage(program.image())) images.add(program.image());
        String title = Titles.pictureTitle(program.title());
        try (Cursor rows = getReadableDatabase().rawQuery("SELECT title, image FROM program WHERE start BETWEEN ?"
                + " AND ? AND image IS NOT NULL", new String[]{Long.toString(program.start() - 300),
                Long.toString(program.start() + 300)})) {
            while (rows.moveToNext()) {
                String image = rows.getString(1);
                if (title.equalsIgnoreCase(Titles.pictureTitle(rows.getString(0))) && !images.contains(image)
                        && !Titles.isPlaceholderImage(image)) images.add(image);
            }
        }
        // Then the same title at other times, the program's own channel first: a series keeps its pictures.
        try (Cursor rows = getReadableDatabase().rawQuery("SELECT title, image, channel_id = ? AS own FROM program"
                + " WHERE title LIKE ? AND image IS NOT NULL ORDER BY own DESC, ABS(start - ?) LIMIT 60",
                new String[]{program.channelId(), "%" + title + "%", Long.toString(program.start())})) {
            while (rows.moveToNext() && images.size() < 6) {
                String image = rows.getString(1);
                if (title.equalsIgnoreCase(Titles.pictureTitle(rows.getString(0))) && !images.contains(image)
                        && !Titles.isPlaceholderImage(image)) images.add(image);
            }
        }
        return images;
    }

    /** Other broadcasts of a title from {@code from} on, on any channel, in time order. */
    public List<Program> airings(String title, long from) {
        return programs("title = ? AND stop > ? ORDER BY start LIMIT 40", title, Long.toString(from));
    }

    /** The commonest genres of what is still to air on the given channels, most frequent first. */
    public List<String> topGenres(long now, java.util.Set<String> channels, int limit) {
        if (channels.isEmpty()) return List.of();
        List<String> args = new ArrayList<>();
        args.add(Long.toString(now));
        args.addAll(channels);
        String ids = String.join(",", java.util.Collections.nCopies(channels.size(), "?"));
        Map<String, Integer> counts = new java.util.HashMap<>();
        try (Cursor rows = getReadableDatabase().rawQuery("SELECT categories FROM program WHERE stop > ? AND channel_id IN ("
                + ids + ") AND categories IS NOT NULL AND categories != ''", args.toArray(new String[0]))) {
            while (rows.moveToNext()) {
                for (String genre : split(rows.getString(0))) counts.merge(genre.trim(), 1, Integer::sum);
            }
        }
        return Genres.top(counts, limit);
    }

    /** Bound every user value separately so that percent and underscore are ordinary text. */
    public List<Program> search(String query, long now, Map<String, String> channels) {
        if (channels.isEmpty() || query.isEmpty()) return List.of();
        List<String> args = new ArrayList<>();
        args.add(Long.toString(now));
        args.addAll(channels.keySet());
        String ids = String.join(",", java.util.Collections.nCopies(channels.size(), "?"));
        StringBuilder where = new StringBuilder("stop > ? AND channel_id IN (" + ids + ") AND (");
        for (String column : new String[]{"title", "subtitle", "description", "actors", "directors", "categories"}) {
            where.append("instr(lower(").append(column).append("), lower(?)) > 0 OR ");
            args.add(query);
        }
        for (Map.Entry<String, String> entry : channels.entrySet()) {
            if (entry.getValue().toLowerCase(java.util.Locale.ROOT).contains(query.toLowerCase(java.util.Locale.ROOT))) {
                where.append("channel_id = ? OR ");
                args.add(entry.getKey());
            }
        }
        where.append("0) ORDER BY start, channel_id");
        return programs(where.toString(), args.toArray(new String[0]));
    }

    /** Tries adjacent letters swapped by mistake when an exact search found nothing. */
    public List<Program> searchTransposedTitle(String query, long now, Map<String, String> channels) {
        if (channels.isEmpty() || query.length() < 4 || query.length() > 64) return List.of();
        String ids = String.join(",", java.util.Collections.nCopies(channels.size(), "?"));
        List<String> args = new ArrayList<>();
        args.add(Long.toString(now));
        args.addAll(channels.keySet());
        List<String> matches = new ArrayList<>();
        for (int i = 0; i + 1 < query.length(); i++) {
            char first = query.charAt(i), second = query.charAt(i + 1);
            if (first == second || !Character.isLetter(first) || !Character.isLetter(second)) continue;
            matches.add("instr(lower(title), lower(?)) > 0");
            args.add(query.substring(0, i) + second + first + query.substring(i + 2));
        }
        if (matches.isEmpty()) return List.of();
        return programs("stop > ? AND channel_id IN (" + ids + ") AND ("
                + String.join(" OR ", matches) + ") ORDER BY start, channel_id", args.toArray(new String[0]));
    }

    private List<Program> programs(String where, String... args) {
        List<Program> programs = new ArrayList<>();
        try (Cursor rows = getReadableDatabase().rawQuery("SELECT " + PROGRAM_COLUMNS + " FROM program WHERE "
                + where, args)) {
            while (rows.moveToNext()) {
                programs.add(new Program(rows.getString(0), rows.getLong(1), rows.getLong(2), rows.getString(3),
                        rows.getString(4), rows.getString(5), split(rows.getString(6)), rows.getString(7),
                        rows.getInt(8), rows.getInt(9), rows.getString(10), rows.getString(11),
                        rows.getString(12), rows.getInt(13) == 1, split(rows.getString(14)),
                        split(rows.getString(15)), rows.getString(16)));
            }
        }
        return programs;
    }

    private static List<String> split(String joined) {
        return joined == null || joined.isEmpty() ? List.of() : List.of(joined.split("\n"));
    }

    public String meta(String key) {
        try (Cursor rows = getReadableDatabase().rawQuery("SELECT value FROM meta WHERE key = ?", new String[]{key})) {
            return rows.moveToFirst() ? rows.getString(0) : null;
        }
    }

    public void setMeta(String key, String value) {
        ContentValues row = new ContentValues();
        row.put("key", key);
        row.put("value", value);
        getWritableDatabase().insertWithOnConflict("meta", null, row, SQLiteDatabase.CONFLICT_REPLACE);
    }

    /** Lists stored one item per line; guide text has no line breaks inside names or categories. */
    private static String joined(List<String> values) {
        return values.isEmpty() ? null : String.join("\n", values);
    }

    private static void bindText(SQLiteStatement statement, int index, String value) {
        if (value == null) statement.bindNull(index);
        else statement.bindString(index, value);
    }
}
