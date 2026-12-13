package it.tvhere.app.dashboard;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.net.Uri;
import android.view.View;
import android.widget.TextView;
import android.widget.Toast;

import it.tvhere.app.R;

/** The LIVE badge: opens a channel's free live stream on its broadcaster's own site or app. */
public final class LiveLinks {
    private LiveLinks() {}

    /** Shows {@code badge} when the channel has a live page, and opens it on a tap. */
    public static void bind(TextView badge, Activity activity, String channel, String live) {
        if (live == null) {
            badge.setVisibility(View.GONE);
            return;
        }
        badge.setVisibility(View.VISIBLE);
        badge.setContentDescription(activity.getString(R.string.live_watch, channel));
        badge.setOnClickListener(view -> open(activity, live));
    }

    /** Opens a live page: a broadcaster's app, when installed, may take the link; else the browser does. */
    public static void open(Activity activity, String live) {
        if (live == null) return;
        try {
            activity.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(live)));
        } catch (ActivityNotFoundException none) {
            Toast.makeText(activity, R.string.no_browser, Toast.LENGTH_SHORT).show();
        }
    }
}
