package it.tvhere.app.dashboard;

import android.app.Activity;
import android.app.Dialog;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

import it.tvhere.app.R;
import it.tvhere.app.TvTheme;
import it.tvhere.app.epg.EpgDatabase;
import it.tvhere.app.epg.Program;
import it.tvhere.app.epg.Titles;
import it.tvhere.app.net.Background;
import it.tvhere.app.ui.ProgressLine;
import it.tvhere.app.ui.Times;

/**
 * One channel's schedule on a full screen: days from yesterday to four days ahead as chips, and the day's
 * programs, scrolled to the one on now, which is highlighted. A star in the header keeps the channel.
 */
public final class ScheduleScreen {
    public interface Favorite {
        boolean is();
        boolean toggle();
    }

    private static final int DAYS_BACK = 1;
    private static final int DAYS_AHEAD = 7; // The broadcasters' own schedules reach a week ahead.

    private final Activity activity;
    private final ProgramSheet details;
    private final Times times;
    private LinearLayout list;
    private ScrollView scroll;
    private final List<TextView> dayChips = new ArrayList<>();
    private int generation;

    public ScheduleScreen(Activity activity, ProgramSheet details) {
        this.activity = activity;
        this.details = details;
        times = new Times(activity);
    }

    public void show(String name, String guideId, String live, Favorite favorite, Runnable dismissed) {
        Dialog dialog = new Dialog(activity, R.style.TvHereTheme);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        View screen = activity.getLayoutInflater().inflate(R.layout.schedule_page, null);
        View header = screen.findViewById(R.id.schedule_header);
        ((TextView) header.findViewById(R.id.header_title)).setText(name);
        header.findViewById(R.id.header_back).setOnClickListener(view -> dialog.dismiss());
        TextView star = screen.findViewById(R.id.schedule_star);
        star.setText(favorite.is() ? "★" : "☆");
        star.setContentDescription(activity.getString(favorite.is() ? R.string.favorite_remove : R.string.favorite_add));
        star.setOnClickListener(view -> {
            boolean now = favorite.toggle();
            star.setText(now ? "★" : "☆");
            star.setContentDescription(activity.getString(now ? R.string.favorite_remove : R.string.favorite_add));
        });
        LiveLinks.bind(screen.findViewById(R.id.schedule_live), activity, name, live);
        list = screen.findViewById(R.id.schedule_list);
        scroll = screen.findViewById(R.id.schedule_scroll);
        LinearLayout days = screen.findViewById(R.id.schedule_days);
        LocalDate today = LocalDate.now(times.zone());
        dayChips.clear();
        for (int offset = -DAYS_BACK; offset <= DAYS_AHEAD; offset++) {
            LocalDate day = today.plusDays(offset);
            TextView chip = new TextView(activity, null, 0, R.style.TvText_ChoiceChip);
            chip.setText(times.day(day));
            chip.setOnClickListener(view -> showDay(guideId, day, (TextView) view));
            LinearLayout.LayoutParams size = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT);
            size.setMarginEnd(Math.round(8 * activity.getResources().getDisplayMetrics().density));
            days.addView(chip, size);
            dayChips.add(chip);
            if (offset == 0) {
                chip.setSelected(true);
                showDay(guideId, day, chip);
                TextView selected = chip;
                ((HorizontalScrollView) screen.findViewById(R.id.schedule_days_scroll)).post(() ->
                        ((HorizontalScrollView) screen.findViewById(R.id.schedule_days_scroll))
                                .smoothScrollTo(Math.max(0, selected.getLeft() - selected.getWidth()), 0));
            }
        }
        dialog.setContentView(screen);
        dialog.setOnDismissListener(ignored -> {
            if (dismissed != null) dismissed.run();
        });
        dialog.show();
        Window window = dialog.getWindow();
        window.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
        TvTheme.applySystemBars(window, activity, activity.getColor(R.color.tv_background));
    }

    private void showDay(String guideId, LocalDate day, TextView chip) {
        for (TextView each : dayChips) each.setSelected(each == chip);
        int request = ++generation;
        list.removeAllViews();
        long from = day.atStartOfDay(times.zone()).toEpochSecond();
        long to = day.plusDays(1).atStartOfDay(times.zone()).toEpochSecond();
        EpgDatabase db = EpgDatabase.get(activity);
        Background.IO.execute(() -> {
            List<Program> programs = guideId == null ? List.of() : db.programs(guideId, from, to);
            activity.runOnUiThread(() -> {
                if (request != generation || activity.isDestroyed()) return;
                fill(programs);
            });
        });
    }

    private void fill(List<Program> programs) {
        list.removeAllViews();
        if (programs.isEmpty()) {
            TextView empty = new TextView(activity, null, 0, R.style.TvText_Subhead_Muted);
            empty.setText(R.string.schedule_empty);
            int pad = Math.round(16 * activity.getResources().getDisplayMetrics().density);
            empty.setPadding(pad, pad, pad, pad);
            list.addView(empty);
            return;
        }
        long now = System.currentTimeMillis() / 1000;
        View onNow = null;
        for (Program program : programs) {
            View row = activity.getLayoutInflater().inflate(R.layout.program_row, list, false);
            ((TextView) row.findViewById(R.id.program_time)).setText(times.clock(program.start()));
            ((TextView) row.findViewById(R.id.program_title)).setText(Titles.clean(program.title()));
            List<String> detail = new ArrayList<>();
            if (Titles.isSeason(program.season()) && program.episode() > 0) {
                detail.add(activity.getString(R.string.program_episode_compact, program.season(), program.episode()));
            } else if (Titles.isSeason(program.season())) {
                detail.add(activity.getString(R.string.program_season, program.season()));
            } else if (program.episode() > 0) {
                detail.add(activity.getString(R.string.program_episode, program.episode()));
            }
            if (program.subtitle() != null) detail.add(program.subtitle());
            if (!program.categories().isEmpty()) detail.add(program.categories().get(0));
            TextView detailView = row.findViewById(R.id.program_detail);
            if (detail.isEmpty()) detailView.setVisibility(View.GONE);
            else detailView.setText(String.join(" · ", detail));
            if (program.episode() > 0 && program.description() != null && !program.description().isBlank()) {
                TextView synopsis = row.findViewById(R.id.program_synopsis);
                synopsis.setText(program.description());
                synopsis.setVisibility(View.VISIBLE);
            }
            boolean ended = program.stop() <= now;
            if (ended) row.setAlpha(0.55f);
            if (program.start() <= now && now < program.stop()) {
                row.setActivated(true);
                ProgressLine progress = new ProgressLine(activity);
                progress.setFraction((float) (now - program.start()) / program.duration());
                LinearLayout.LayoutParams size = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT);
                size.topMargin = Math.round(6 * activity.getResources().getDisplayMetrics().density);
                ((LinearLayout) row.findViewById(R.id.program_text)).addView(progress, size);
                onNow = row;
            }
            row.setOnClickListener(view -> details.show(program));
            list.addView(row);
        }
        View target = onNow;
        if (target != null) scroll.post(() -> scroll.scrollTo(0, Math.max(0, target.getTop() - target.getHeight())));
        else scroll.scrollTo(0, 0);
    }
}
