package it.tvhere.app.dashboard;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.provider.CalendarContract;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;

import it.tvhere.app.R;
import it.tvhere.app.epg.EpgDatabase;
import it.tvhere.app.epg.Program;
import it.tvhere.app.epg.Titles;
import it.tvhere.app.net.Background;
import it.tvhere.app.ui.FlowLayout;
import it.tvhere.app.ui.Images;
import it.tvhere.app.ui.ProgressLine;
import it.tvhere.app.ui.Sheet;
import it.tvhere.app.ui.Times;

/** A program's details in a panel from the bottom: when, what, who, a picture, and share, calendar and other airings. */
public final class ProgramSheet {
    private final Activity activity;
    private final Function<String, String> channelName;
    private final Function<String, String> liveLink;
    private final Times times;

    /**
     * {@code channelName} turns a guide channel id into the name the viewer knows; {@code liveLink} into the
     * channel's free live page, or null.
     */
    public ProgramSheet(Activity activity, Function<String, String> channelName, Function<String, String> liveLink) {
        this.liveLink = liveLink;
        this.activity = activity;
        this.channelName = channelName;
        times = new Times(activity);
    }

    public void show(Program program) {
        String title = Titles.clean(program.title());
        Sheet sheet = new Sheet(activity, title);
        LinearLayout body = sheet.body();
        List<String> episode = new ArrayList<>();
        if (Titles.isSeason(program.season())) episode.add(activity.getString(R.string.program_season, program.season()));
        if (program.episode() > 0) episode.add(activity.getString(R.string.program_episode, program.episode()));
        if (program.subtitle() != null) episode.add(program.subtitle());
        if (!episode.isEmpty()) line(body, String.join(" · ", episode), R.style.TvText_Subhead, 6);

        String channel = channelName.apply(program.channelId());
        TextView when = line(body, channel + " · " + times.day(program.start()) + ", "
                + times.clock(program.start()) + "–" + times.clock(program.stop()) + " · "
                + times.duration(program.duration()), R.style.TvText_Body_Muted, 6);
        long now = System.currentTimeMillis() / 1000;
        String live = program.start() <= now && now < program.stop() ? liveLink.apply(program.channelId()) : null;
        it.tvhere.app.reminders.ReminderUi.addButton(activity, body, program, channel);
        if (program.stop() <= now && program.replayUrl() != null) {
            TextView replay = new TextView(activity, null, 0, R.style.TvText_OutlinedButton);
            replay.setText(program.channelId().startsWith(EpgDatabase.RAIPLAY_PREFIX)
                    ? R.string.replay_rai : R.string.replay_mediaset);
            replay.setOnClickListener(v -> LiveLinks.open(activity, program.replayUrl()));
            replay.setFocusable(true);
            LinearLayout.LayoutParams size = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            size.topMargin = sheet.dp(8);
            size.bottomMargin = sheet.dp(6);
            body.addView(replay, size);
        }
        if (live != null) {
            // On now: a LIVE badge beside the time, opening the broadcaster's own stream.
            body.removeView(when);
            LinearLayout row = new LinearLayout(activity);
            row.setGravity(android.view.Gravity.CENTER_VERTICAL);
            row.setBaselineAligned(false);
            when.setPadding(0, 0, 0, 0);
            row.setPadding(0, sheet.dp(2), 0, sheet.dp(6));
            row.addView(when, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
            TextView badge = new TextView(activity, null, 0, R.style.TvText_LiveBadge);
            LinearLayout.LayoutParams badgeSize = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT);
            badgeSize.setMarginStart(sheet.dp(10));
            row.addView(badge, badgeSize);
            body.addView(row);
            LiveLinks.bind(badge, activity, channel, live);
            badge.setOnClickListener(view -> {
                sheet.dismiss();
                LiveLinks.open(activity, live);
            });
        }
        if (program.start() <= now && now < program.stop()) {
            ProgressLine progress = new ProgressLine(activity);
            progress.setFraction((float) (now - program.start()) / program.duration());
            LinearLayout.LayoutParams size = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT);
            size.bottomMargin = sheet.dp(8);
            body.addView(progress, size);
        }

        FlowLayout tags = new FlowLayout(activity, sheet.dp(6));
        if (program.premiere()) tag(tags, activity.getString(R.string.program_premiere));
        for (String category : program.categories()) tag(tags, category);
        if (program.year() != null) tag(tags, program.year());
        if (program.country() != null) tag(tags, program.country());
        if (program.rating() != null) tag(tags, program.rating());
        if (tags.getChildCount() > 0) {
            LinearLayout.LayoutParams size = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT);
            size.bottomMargin = sheet.dp(10);
            body.addView(tags, size);
        }

        {
            ImageView picture = new ImageView(activity);
            picture.setAdjustViewBounds(true);
            picture.setScaleType(ImageView.ScaleType.CENTER_CROP);
            picture.setClipToOutline(true);
            picture.setBackgroundResource(R.drawable.tv_tag);
            LinearLayout.LayoutParams size = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                    sheet.dp(180));
            size.bottomMargin = sheet.dp(10);
            body.addView(picture, size);
            int width = activity.getResources().getDisplayMetrics().widthPixels;
            EpgDatabase db = EpgDatabase.get(activity);
            Background.IO.execute(() -> {
                // The guide's picture first, then the same broadcast's pictures from its other listings.
                List<String> candidates = Images.candidates(db, program);
                picture.post(() -> Images.showFirst(picture, candidates, width));
            });
        }
        if (program.description() != null) line(body, program.description(), R.style.TvText_Subhead, 8);
        if (!program.directors().isEmpty()) {
            line(body, activity.getString(R.string.program_directors, String.join(", ", program.directors())),
                    R.style.TvText_Body_Muted, 4);
        }
        if (!program.actors().isEmpty()) {
            List<String> cast = program.actors().subList(0, Math.min(6, program.actors().size()));
            line(body, activity.getString(R.string.program_cast, String.join(", ", cast)), R.style.TvText_Body_Muted, 4);
        }

        sheet.button(activity.getString(R.string.program_other_airings), true, 1, () -> otherAirings(program));

        TextView calendar = sheet.button("📅", false, 0, () -> addToCalendar(program, channel));
        calendar.setContentDescription(activity.getString(R.string.program_calendar));
        TextView share = sheet.button("⤴", false, 0, () -> share(program, channel));
        share.setContentDescription(activity.getString(R.string.program_share));
        share.setTextSize(20);
        sheet.show();
    }

    private void otherAirings(Program program) {
        EpgDatabase db = EpgDatabase.get(activity);
        long now = System.currentTimeMillis() / 1000;
        Background.IO.execute(() -> {
            List<Program> found = db.airings(program.title(), now);
            activity.runOnUiThread(() -> {
                if (activity.isDestroyed()) return;
                Sheet list = new Sheet(activity, Titles.clean(program.title()));
                list.section(R.string.program_other_airings);
                boolean any = false;
                for (Program airing : found) {
                    if (airing.channelId().equals(program.channelId()) && airing.start() == program.start()) continue;
                    any = true;
                    View row = activity.getLayoutInflater().inflate(R.layout.program_row, list.body(), false);
                    ((TextView) row.findViewById(R.id.program_time)).setText(times.clock(airing.start()));
                    ((TextView) row.findViewById(R.id.program_title)).setText(times.day(airing.start()) + " · "
                            + channelName.apply(airing.channelId()));
                    TextView detail = row.findViewById(R.id.program_detail);
                    if (airing.subtitle() != null) detail.setText(airing.subtitle());
                    else detail.setVisibility(View.GONE);
                    row.setOnClickListener(view -> {
                        list.dismiss();
                        show(airing);
                    });
                    list.body().addView(row);
                }
                if (!any) line(list.body(), activity.getString(R.string.program_no_other_airings), R.style.TvText_Subhead_Muted, 8);
                list.show();
            });
        });
    }

    private void addToCalendar(Program program, String channel) {
        Intent insert = new Intent(Intent.ACTION_INSERT, CalendarContract.Events.CONTENT_URI)
                .putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, program.start() * 1000)
                .putExtra(CalendarContract.EXTRA_EVENT_END_TIME, program.stop() * 1000)
                .putExtra(CalendarContract.Events.TITLE, Titles.clean(program.title()))
                .putExtra(CalendarContract.Events.EVENT_LOCATION, channel)
                .putExtra(CalendarContract.Events.DESCRIPTION, program.description());
        try {
            activity.startActivity(insert);
        } catch (ActivityNotFoundException none) {
            android.widget.Toast.makeText(activity, R.string.program_no_calendar, android.widget.Toast.LENGTH_SHORT).show();
        }
    }

    private void share(Program program, String channel) {
        String text = Titles.clean(program.title()) + "\n" + channel + " · " + times.day(program.start()) + ", "
                + times.clock(program.start());
        Intent send = new Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text);
        activity.startActivity(Intent.createChooser(send, activity.getString(R.string.program_share)));
    }

    private void tag(FlowLayout tags, String text) {
        TextView tag = new TextView(activity, null, 0, R.style.TvText_Tag);
        tag.setText(text);
        tags.addView(tag);
    }

    private TextView line(LinearLayout body, String text, int style, int bottomDp) {
        TextView line = new TextView(activity, null, 0, style);
        line.setText(text);
        line.setPadding(0, 0, 0, Math.round(bottomDp * activity.getResources().getDisplayMetrics().density));
        body.addView(line);
        return line;
    }
}
