package it.tvhere.app.epg;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;
import android.database.sqlite.SQLiteStatement;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** The guide on the phone: channels and their programmes, replaced as a whole by each new download. */
public final class EpgDatabase extends SQLiteOpenHelper {
    private static final String NAME = "guide.db";
    private static final int VERSION = 1;
    /** Programmes are kept for a day after they end, for "what did I miss" and late reminders. */
    public static final long KEEP_ENDED_SECONDS = 24 * 3600;

    public record Summary(int channels, int programmes, long first, long last) {}

    /** The programme a channel is showing: enough for a list row. */
    public record OnAir(String title, long start, long stop) {}

    private static EpgDatabase instance;

    public static synchronized EpgDatabase get(Context context) {
        if (instance == null) instance = new EpgDatabase(context.getApplicationContext());
        return instance;
    }

    private EpgDatabase(Context context) {
        super(context, NAME, null, VERSION);
    }

    @Override public void onCreate(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE channel (id TEXT PRIMARY KEY, name TEXT NOT NULL, logo TEXT, position INTEGER NOT NULL)");
        db.execSQL("CREATE TABLE programme (channel_id TEXT NOT NULL, start INTEGER NOT NULL, stop INTEGER NOT NULL,"
                + " title TEXT NOT NULL, subtitle TEXT, description TEXT, categories TEXT, image TEXT,"
                + " season INTEGER NOT NULL, episode INTEGER NOT NULL, year TEXT, country TEXT, rating TEXT,"
                + " premiere INTEGER NOT NULL, directors TEXT, actors TEXT, PRIMARY KEY (channel_id, start))");
        db.execSQL("CREATE INDEX programme_start ON programme (start)");
        db.execSQL("CREATE TABLE meta (key TEXT PRIMARY KEY, value TEXT)");
    }

    @Override public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) {
        db.execSQL("DROP TABLE IF EXISTS channel");
        db.execSQL("DROP TABLE IF EXISTS programme");
        db.execSQL("DROP TABLE IF EXISTS meta");
        onCreate(db);
    }

    /**
     * Replaces the guide with {@code channels}, in guide order, and their normalized {@code schedules}.
     * Programmes that ended more than a day before {@code now} are left out.
     */
    public void replace(List<Channel> channels, Map<String, List<Programme>> schedules, long now) {
        SQLiteDatabase db = getWritableDatabase();
        long oldest = now - KEEP_ENDED_SECONDS;
        db.beginTransaction();
        try (SQLiteStatement channel = db.compileStatement(
                "INSERT OR REPLACE INTO channel (id, name, logo, position) VALUES (?,?,?,?)");
             SQLiteStatement programme = db.compileStatement("INSERT OR IGNORE INTO programme (channel_id, start, stop,"
                     + " title, subtitle, description, categories, image, season, episode, year, country, rating,"
                     + " premiere, directors, actors) VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)")) {
            db.delete("programme", null, null);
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
            for (List<Programme> schedule : schedules.values()) {
                for (Programme entry : schedule) {
                    if (entry.stop() < oldest) continue;
                    programme.clearBindings();
                    programme.bindString(1, entry.channelId());
                    programme.bindLong(2, entry.start());
                    programme.bindLong(3, entry.stop());
                    programme.bindString(4, entry.title());
                    bindText(programme, 5, entry.subtitle());
                    bindText(programme, 6, entry.description());
                    bindText(programme, 7, joined(entry.categories()));
                    bindText(programme, 8, entry.image());
                    programme.bindLong(9, entry.season());
                    programme.bindLong(10, entry.episode());
                    bindText(programme, 11, entry.year());
                    bindText(programme, 12, entry.country());
                    bindText(programme, 13, entry.rating());
                    programme.bindLong(14, entry.premiere() ? 1 : 0);
                    bindText(programme, 15, joined(entry.directors()));
                    bindText(programme, 16, joined(entry.actors()));
                    programme.executeInsert();
                }
            }
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
    }

    /** Channels that have programmes, the number of programmes, and the time span they cover. */
    public Summary summary() {
        try (Cursor row = getReadableDatabase().rawQuery("SELECT COUNT(DISTINCT channel_id), COUNT(*), MIN(start),"
                + " MAX(stop) FROM programme", null)) {
            row.moveToFirst();
            return new Summary(row.getInt(0), row.getInt(1), row.getLong(2), row.getLong(3));
        }
    }

    /** How many programmes each guide channel has. */
    public Map<String, Integer> programmeCounts() {
        Map<String, Integer> counts = new HashMap<>();
        try (Cursor rows = getReadableDatabase().rawQuery("SELECT channel_id, COUNT(*) FROM programme"
                + " GROUP BY channel_id", null)) {
            while (rows.moveToNext()) counts.put(rows.getString(0), rows.getInt(1));
        }
        return counts;
    }

    /** What each guide channel is showing at {@code now}, in epoch seconds. */
    public Map<String, OnAir> onAir(long now) {
        Map<String, OnAir> showing = new HashMap<>();
        String[] moment = {Long.toString(now), Long.toString(now)};
        try (Cursor rows = getReadableDatabase().rawQuery("SELECT channel_id, title, start, stop FROM programme"
                + " WHERE start <= ? AND stop > ?", moment)) {
            while (rows.moveToNext()) {
                showing.put(rows.getString(0), new OnAir(rows.getString(1), rows.getLong(2), rows.getLong(3)));
            }
        }
        return showing;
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
