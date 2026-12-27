package it.tvhere.app.reminders;

import android.app.job.JobInfo;
import android.app.job.JobParameters;
import android.app.job.JobScheduler;
import android.app.job.JobService;
import android.content.ComponentName;
import android.content.Context;
import android.os.Handler;
import android.os.Looper;

import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import it.tvhere.app.epg.ChannelCatalog;
import it.tvhere.app.epg.EpgDatabase;
import it.tvhere.app.sources.EpgRefresh;
import it.tvhere.app.sources.MediasetRefresh;
import it.tvhere.app.sources.RaiPlayRefresh;
import it.tvhere.app.sources.RefreshResult;

/** Keeps series reminders supplied with upcoming listings, even when the guide UI stays closed. */
public final class SeriesRefresh extends JobService {
    private static final int JOB_ID = 743;
    private static final ExecutorService WORK = Executors.newSingleThreadExecutor();
    private final Handler main = new Handler(Looper.getMainLooper());
    private Future<?> pending;
    private JobParameters running;

    static Set<String> countries(List<Reminder> reminders) {
        Set<String> countries = new TreeSet<>();
        for (Reminder reminder : reminders) if (reminder.series()) countries.add(reminder.country());
        return countries;
    }

    static void updateSchedule(Context context) {
        JobScheduler jobs = context.getSystemService(JobScheduler.class);
        if (!ReminderUi.active(context) || countries(ReminderReceiver.all(context)).isEmpty()) {
            jobs.cancel(JOB_ID);
        } else if (jobs.getPendingJob(JOB_ID) == null) {
            jobs.schedule(new JobInfo.Builder(JOB_ID, new ComponentName(context, SeriesRefresh.class))
                    .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                    .setPeriodic(TimeUnit.HOURS.toMillis(6))
                    .setBackoffCriteria(TimeUnit.MINUTES.toMillis(30), JobInfo.BACKOFF_POLICY_EXPONENTIAL)
                    .setPersisted(true)
                    .build());
        }
    }

    /** Asks for a new first run, as soon as there is a connection, instead of waiting for the next period. */
    public static void restart(Context context) {
        context.getSystemService(JobScheduler.class).cancel(JOB_ID);
        updateSchedule(context);
    }

    @Override public boolean onStartJob(JobParameters params) {
        running = params;
        pending = WORK.submit(() -> {
            boolean retry = false;
            try {
                if (ReminderUi.active(this)) retry = refreshGuides();
                if (Thread.currentThread().isInterrupted()) return;
                ReminderReceiver.refreshAndWait(this);
            } catch (InterruptedException stopped) {
                Thread.currentThread().interrupt();
                return;
            } catch (Exception error) {
                retry = true;
                android.util.Log.w("TvHere", "Series refresh failed", error);
            }
            boolean needsRetry = retry;
            main.post(() -> {
                if (running != params) return;
                running = null;
                pending = null;
                jobFinished(params, needsRetry);
            });
        });
        return true;
    }

    private boolean refreshGuides() throws InterruptedException {
        boolean retry = false;
        List<Reminder> rules = ReminderReceiver.all(this);
        for (String country : countries(rules)) {
            checkInterrupted();
            EpgDatabase db = EpgDatabase.get(this, country);
            try {
                // The job already controls the frequency and backoff of these checks.
                EpgRefresh.refresh(db, country, true);
            } catch (InterruptedException stopped) {
                throw stopped;
            } catch (Exception error) {
                retry = true;
                android.util.Log.w("TvHere", "Series guide refresh failed: " + country, error);
            }
            checkInterrupted();
            if (!"IT".equals(country)) continue;
            List<ChannelCatalog.Entry> entries;
            try {
                entries = ChannelCatalog.load(this, country).stream()
                        .filter(entry -> rules.stream().anyMatch(rule -> rule.series()
                                && country.equals(rule.country()) && entry.name().equals(rule.channel())))
                        .collect(java.util.stream.Collectors.toList());
            } catch (Exception error) {
                retry = true;
                android.util.Log.w("TvHere", "Series channel catalog failed", error);
                continue;
            }
            try {
                retry |= RaiPlayRefresh.refresh(db, entries, true) == RefreshResult.INCOMPLETE;
            } catch (Exception error) {
                retry = true;
                android.util.Log.w("TvHere", "Series RaiPlay refresh failed", error);
            }
            checkInterrupted();
            try {
                retry |= MediasetRefresh.refresh(db, entries, true) == RefreshResult.INCOMPLETE;
            } catch (Exception error) {
                retry = true;
                android.util.Log.w("TvHere", "Series Mediaset refresh failed", error);
            }
        }
        return retry;
    }

    private static void checkInterrupted() throws InterruptedException {
        if (Thread.currentThread().isInterrupted()) throw new InterruptedException();
    }

    @Override public boolean onStopJob(JobParameters params) {
        running = null;
        if (pending != null) pending.cancel(true);
        pending = null;
        return true;
    }
}
