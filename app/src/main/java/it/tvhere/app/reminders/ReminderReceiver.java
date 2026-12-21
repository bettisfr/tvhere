package it.tvhere.app.reminders;

import android.app.*;
import android.content.*;
import android.database.Cursor;
import android.os.Build;

import java.util.*;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import it.tvhere.app.MainActivity;
import it.tvhere.app.R;
import it.tvhere.app.TvLanguage;
import it.tvhere.app.epg.ChannelCatalog;
import it.tvhere.app.epg.EpgDatabase;
import it.tvhere.app.ui.Times;

/** One OS alarm for the next deadline, including all reminders due at that time. */
public final class ReminderReceiver extends BroadcastReceiver {
    private static final String TICK = "it.tvhere.app.REMINDER_DUE";
    static final String CHANNEL = "program_reminders";
    private static final ExecutorService WORK = Executors.newSingleThreadExecutor();

    @Override public void onReceive(Context context, Intent intent) {
        String action = intent.getAction();
        if (!TICK.equals(action) && !Intent.ACTION_BOOT_COMPLETED.equals(action)
                && !Intent.ACTION_MY_PACKAGE_REPLACED.equals(action) && !Intent.ACTION_TIME_CHANGED.equals(action)
                && !AlarmManager.ACTION_SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED.equals(action)) return;
        PendingResult result = goAsync();
        Context app = context.getApplicationContext();
        WORK.execute(() -> {
            try { schedule(app); }
            finally { result.finish(); }
        });
    }

    private static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences("program_reminders", Context.MODE_PRIVATE);
    }

    static List<Reminder> all(Context context) {
        List<Reminder> rules = new ArrayList<>();
        long now = System.currentTimeMillis() / 1000;
        for (Object value : prefs(context).getAll().values()) {
            try {
                Reminder r = Reminder.decode((String) value);
                if (r.series() || r.start() > now) rules.add(r);
            } catch (org.json.JSONException malformed) {
                android.util.Log.w("TvHere", "Unreadable reminder", malformed);
            }
        }
        rules.sort(Comparator.comparingLong(Reminder::start));
        return rules;
    }

    static synchronized void change(Context context, Reminder old, Reminder replacement) {
        SharedPreferences.Editor edit = prefs(context).edit();
        if (old != null) edit.remove(old.key());
        if (replacement != null) {
            for (Reminder existing : all(context)) {
                if (existing.country().equals(replacement.country()) && existing.channel().equals(replacement.channel())
                        && Reminder.normalized(existing.title()).equals(Reminder.normalized(replacement.title()))
                        && replacement.series() && !existing.series()
                        && existing.start() >= replacement.start()) edit.remove(existing.key());
            }
            edit.putString(replacement.key(), replacement.encode());
        }
        edit.apply();
        refresh(context);
    }

    public static void refresh(Context context) {
        Context app = context.getApplicationContext();
        WORK.execute(() -> schedule(app));
    }

    static void refreshAndWait(Context context) throws InterruptedException, java.util.concurrent.ExecutionException {
        Context app = context.getApplicationContext();
        WORK.submit(() -> schedule(app)).get();
    }

    public static boolean precise(Context c) {
        return Build.VERSION.SDK_INT < 31 || c.getSystemService(AlarmManager.class).canScheduleExactAlarms();
    }

    public static boolean enabled(Context c) {
        NotificationManager manager = c.getSystemService(NotificationManager.class);
        NotificationChannel channel = manager.getNotificationChannel(CHANNEL);
        return manager.areNotificationsEnabled() && (channel == null || channel.getImportance() != NotificationManager.IMPORTANCE_NONE);
    }

    private static void schedule(Context app) {
        while (scheduleNext(app)) {
            // Re-evaluate consecutive episodes before returning to the caller.
        }
    }

    private static boolean scheduleNext(Context app) {
        Context c = TvLanguage.withPreference(app);
        SeriesRefresh.updateSchedule(c);
        Map<String, ?> snapshot = prefs(c).getAll();
        AlarmManager alarms = c.getSystemService(AlarmManager.class);
        PendingIntent alarm = PendingIntent.getBroadcast(c, 0, new Intent(c, ReminderReceiver.class).setAction(TICK),
                PendingIntent.FLAG_IMMUTABLE);
        if (!ReminderUi.active(c)) {
            alarms.cancel(alarm);
            return false;
        }
        long now = System.currentTimeMillis() / 1000;
        long next = Long.MAX_VALUE;
        boolean deliveredSeries = false;
        Map<String, String> sources = new HashMap<>();
        for (Map.Entry<String, ?> item : snapshot.entrySet()) {
            Reminder r;
            try { r = Reminder.decode((String) item.getValue()); }
            catch (org.json.JSONException invalid) { continue; }
            long airing = r.start();
            if (r.series()) {
                EpgDatabase db = EpgDatabase.get(c, r.country());
                if ("IT".equals(r.country()) && sources.isEmpty()) {
                    try {
                        for (ChannelCatalog.Listed entry : ChannelCatalog.resolve(ChannelCatalog.load(c, "IT"),
                                db.programCounts(), db.onAir(now).keySet())) {
                            if (entry.guideId() != null) sources.put(entry.entry().name(), entry.guideId());
                        }
                    } catch (java.io.IOException | org.json.JSONException error) {
                        android.util.Log.w("TvHere", "Using saved series channel", error);
                    }
                }
                String id = "IT".equals(r.country()) ? sources.getOrDefault(r.channel(), r.guideId()) : r.guideId();
                airing = nextEpisode(db, id, r, now);
                if (airing == 0) continue;
            }
            synchronized (ReminderReceiver.class) {
                if (!item.getValue().equals(prefs(c).getString(item.getKey(), null))) continue;
                if (airing <= now) {
                    prefs(c).edit().remove(item.getKey()).apply();
                    continue;
                }
                if (r.trigger(airing) > now) {
                    next = Math.min(next, r.trigger(airing));
                    continue;
                }
                if (!enabled(c)) {
                    next = Math.min(next, airing);
                    continue;
                }
                try { post(c, r, airing); }
                catch (SecurityException denied) { continue; }
                if (r.series()) {
                    prefs(c).edit().putString(r.key(), r.delivered(airing).encode()).apply();
                    deliveredSeries = true;
                } else {
                    prefs(c).edit().remove(r.key()).apply();
                }
            }
        }
        if (deliveredSeries) return true;
        if (next == Long.MAX_VALUE) {
            alarms.cancel(alarm);
            return false;
        }
        if (precise(c)) {
            try {
                alarms.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next * 1000, alarm);
                return false;
            } catch (SecurityException revoked) {
                // Permission may have changed since the check.
            }
        }
        alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next * 1000, alarm);
        return false;
    }

    private static long nextEpisode(EpgDatabase db, String id, Reminder r, long now) {
        try (Cursor rows = db.getReadableDatabase().rawQuery(
                "SELECT title,start FROM program WHERE channel_id=? AND start>? ORDER BY start",
                new String[]{id, Long.toString(Math.max(now, r.sent()))})) {
            while (rows.moveToNext()) {
                if (r.matches(rows.getString(0), rows.getLong(1), now)) return rows.getLong(1);
            }
        }
        return 0;
    }

    @android.annotation.SuppressLint("MissingPermission")
    private static void post(Context c, Reminder r, long airing) {
        NotificationManager manager = c.getSystemService(NotificationManager.class);
        manager.createNotificationChannel(new NotificationChannel(CHANNEL, c.getString(R.string.reminders),
                NotificationManager.IMPORTANCE_HIGH));
        PendingIntent open = PendingIntent.getActivity(c, 0, new Intent(c, MainActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP), PendingIntent.FLAG_IMMUTABLE);
        Notification notification = new Notification.Builder(c, CHANNEL)
                .setSmallIcon(R.drawable.ic_tv_notification).setContentTitle(r.title())
                .setContentText(r.channel() + " · " + new Times(c).clock(airing))
                .setCategory(Notification.CATEGORY_REMINDER).setContentIntent(open).setAutoCancel(true)
                .setTimeoutAfter(Math.max(1000, airing * 1000 - System.currentTimeMillis())).build();
        manager.notify(r.key(), 1, notification);
    }
}
