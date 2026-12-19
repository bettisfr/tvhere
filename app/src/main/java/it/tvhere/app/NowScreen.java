package it.tvhere.app;

import android.app.Activity;
import java.util.function.Consumer;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import it.tvhere.app.dashboard.ProgramSheet;
import it.tvhere.app.epg.ChannelCatalog;
import it.tvhere.app.epg.Program;
import it.tvhere.app.epg.Schedule;
import it.tvhere.app.epg.Titles;
import it.tvhere.app.ui.ProgressLine;
import it.tvhere.app.ui.Times;

/** Renders current and next favorite programs, with navigation supplied by the dashboard. */
final class NowScreen {
    private final Activity activity;
    private final Times times;
    private final ProgramSheet programSheet;
    private final Consumer<ChannelCatalog.Listed> openChannel;
    private final Runnable startDrag;

    NowScreen(Activity activity, Times times, ProgramSheet programSheet,
              Consumer<ChannelCatalog.Listed> openChannel, Runnable startDrag) {
        this.activity = activity;
        this.times = times;
        this.programSheet = programSheet;
        this.openChannel = openChannel;
        this.startDrag = startDrag;
    }

    View row(LinearLayout content, ChannelCatalog.Listed channel, long now,
             boolean showNext, String live, Schedule.NowNext showing) {
        View row = activity.getLayoutInflater().inflate(R.layout.now_row, content, false);
        int number = channel.entry().number();
        ((TextView) row.findViewById(R.id.now_channel)).setText(
                (number > 0 ? number + "  " : "") + channel.entry().name());
        // What comes next is not on yet: no LIVE badge there.
        it.tvhere.app.dashboard.LiveLinks.bind(row.findViewById(R.id.now_live), activity, channel.entry().name(),
                showNext ? null : live);
        TextView title = row.findViewById(R.id.now_title);
        TextView next = row.findViewById(R.id.now_next);
        TextView span = row.findViewById(R.id.now_times);
        FrameLayout progressBox = row.findViewById(R.id.now_progress);
        Program on = showing == null ? null : showing.now();
        if (showNext) return nextRow(row, channel, showing == null ? null : showing.next(), now);
        if (on != null) {
            title.setText(Titles.clean(on.title()));
            span.setText(times.clock(on.start()) + "–" + times.clock(on.stop()));
            ProgressLine progress = new ProgressLine(activity);
            progress.setFraction((float) (now - on.start()) / on.duration());
            progressBox.addView(progress, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT));
        } else {
            title.setText(channel.guideId() == null ? R.string.channel_no_guide : R.string.channel_off_air);
            title.setTextColor(activity.getColor(R.color.tv_muted));
            progressBox.setVisibility(View.GONE);
        }
        Program after = showing == null ? null : showing.next();
        if (after != null) {
            next.setText(activity.getString(R.string.now_next, times.clock(after.start()), Titles.clean(after.title())));
        } else {
            next.setVisibility(View.GONE);
        }
        // A tap opens what is on; the channel's whole schedule is one tap away from there.
        row.setOnClickListener(view -> {
            if (on != null) programSheet.show(on);
            else openChannel.accept(channel);
        });
        // Touch and hold to drag the channel to another place in the list.
        row.setTag(channel.entry().name());
        row.setOnLongClickListener(view -> {
            startDrag.run();
            view.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS);
            view.startDragAndDrop(null, new View.DragShadowBuilder(view), view, 0);
            view.setAlpha(0.25f);
            return true;
        });
        row.findViewById(R.id.now_channel).setOnClickListener(view -> openChannel.accept(channel));
        return row;
    }

    /** The On now card in "Up next": the following program, when it starts and how soon. */
    private View nextRow(View row, ChannelCatalog.Listed channel, Program next, long now) {
        TextView title = row.findViewById(R.id.now_title);
        TextView span = row.findViewById(R.id.now_times);
        TextView soon = row.findViewById(R.id.now_next);
        row.findViewById(R.id.now_progress).setVisibility(View.GONE);
        if (next != null) {
            title.setText(Titles.clean(next.title()));
            span.setText(times.clock(next.start()) + "–" + times.clock(next.stop()));
            long wait = Math.max(0, next.start() - now);
            soon.setText(wait < 60 ? activity.getString(R.string.now_starting) : activity.getString(R.string.now_starts_in,
                    times.duration(wait)));
            soon.setTextColor(activity.getColor(R.color.tv_accent));
        } else {
            title.setText(channel.guideId() == null ? R.string.channel_no_guide : R.string.channel_off_air);
            title.setTextColor(activity.getColor(R.color.tv_muted));
            soon.setVisibility(View.GONE);
        }
        row.setOnClickListener(view -> {
            if (next != null) programSheet.show(next);
            else openChannel.accept(channel);
        });
        return row;
    }

}
