package it.tvhere.app.sources;

import android.content.Context;

import it.tvhere.app.epg.EpgDatabase;
import it.tvhere.app.reminders.SeriesRefresh;
import it.tvhere.app.ui.Images;

/** What the app can download again: the guides of every country and the pictures. */
public final class GuideCache {
    /** A database without a guide still has its empty tables, a few pages; a guide takes far more. */
    private static final long EMPTY_DATABASE_BYTES = 64 * 1024;
    private static volatile int generation;

    private GuideCache() {}

    /** Changes at each clearing, so that a screen can tell that the guide it loaded is gone. */
    public static int generation() {
        return generation;
    }

    /** The space the stored guides take, in bytes; 0 when there is none to clear. */
    public static long size(Context context) {
        long size = 0;
        for (String country : EpgDatabase.stored(context)) {
            long bytes = EpgDatabase.file(context, country).length();
            if (bytes > EMPTY_DATABASE_BYTES) size += bytes;
        }
        return size;
    }

    /**
     * Empties the cache; favorites, reminders and settings stay. Blocking: it waits for a refresh in progress,
     * which would otherwise record as current a guide that was just deleted.
     */
    public static void clear(Context context) {
        synchronized (EpgRefresh.class) {
            synchronized (RaiPlayRefresh.class) {
                synchronized (MediasetRefresh.class) {
                    try {
                        for (String country : EpgDatabase.stored(context)) EpgDatabase.get(context, country).clear();
                    } finally {
                        generation++;
                    }
                }
            }
        }
        Images.clear();
        NovePictures.clear();
        // Series reminders find their next episode in the guide, also in countries other than the one shown.
        SeriesRefresh.restart(context);
    }
}
