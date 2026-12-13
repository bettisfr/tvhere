package it.tvhere.app;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import it.tvhere.app.epg.ChannelCatalog;
import it.tvhere.app.epg.EpgDatabase;
import it.tvhere.app.net.Background;
import it.tvhere.app.sources.EpgRefresh;
import it.tvhere.app.update.GitHubUpdates;

/**
 * The dashboard: the guide's country at the top, the On now and Channels tabs, and settings.
 * Channels lists the main channels in remote order with what each is showing; a card summarises the guide.
 */
public final class MainActivity extends Activity {
    private static final int SETTINGS = 1;
    private static final String COUNTRY = "IT";

    private enum Tab { NOW, CHANNELS }

    private LinearLayout content;
    private ScrollView scroll;
    private View nowTab;
    private View channelsTab;
    private Tab tab = Tab.NOW;
    private EpgDatabase.Summary guide;
    private List<ChannelCatalog.Listed> channels = new ArrayList<>();
    private Map<String, EpgDatabase.OnAir> onAir = Map.of();
    private boolean guideLoading;
    private boolean guideFailed;
    private int appliedTheme;
    private int appliedLanguage;

    @Override protected void attachBaseContext(Context base) {
        super.attachBaseContext(TvTheme.withPreference(base));
    }

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        TvTheme.applySystemBars(this);
        appliedTheme = TvTheme.preference(this);
        appliedLanguage = TvLanguage.preference(this);
        setContentView(R.layout.main_dashboard);
        ((TextView) findViewById(R.id.place_header)).setText(R.string.country_italy);
        content = findViewById(R.id.dashboard_content);
        scroll = findViewById(R.id.dashboard_scroll);
        nowTab = findViewById(R.id.tab_now);
        channelsTab = findViewById(R.id.tab_channels);
        findViewById(R.id.open_settings).setOnClickListener(view ->
                startActivityForResult(new Intent(this, SettingsActivity.class), SETTINGS));
        nowTab.setOnClickListener(view -> selectTab(Tab.NOW));
        channelsTab.setOnClickListener(view -> selectTab(Tab.CHANNELS));
        if (state != null) tab = Tab.values()[state.getInt("tab", 0)];
        loadGuide(false);
        if (getResources().getBoolean(R.bool.check_for_release_updates)) GitHubUpdates.checkAutomatically(this);
    }

    @Override protected void onSaveInstanceState(Bundle state) {
        super.onSaveInstanceState(state);
        state.putInt("tab", tab.ordinal());
    }

    @SuppressWarnings("deprecation") // Activity results without AndroidX.
    @Override protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == SETTINGS && (appliedTheme != TvTheme.preference(this)
                || appliedLanguage != TvLanguage.preference(this))) recreate();
    }

    /** Brings the guide on the phone up to date, downloading it only when it changed. */
    private void loadGuide(boolean force) {
        if (guideLoading) return;
        guideLoading = true;
        guideFailed = false;
        render();
        EpgDatabase db = EpgDatabase.get(this);
        Background.IO.execute(() -> {
            EpgDatabase.Summary summary;
            List<ChannelCatalog.Listed> listed = new ArrayList<>();
            Map<String, EpgDatabase.OnAir> showing = Map.of();
            try {
                summary = EpgRefresh.refresh(db, COUNTRY, force);
            } catch (Exception error) {
                android.util.Log.w("TvHere", "Guide refresh failed", error);
                summary = db.summary();
                if (summary.programmes() == 0) summary = null;
            }
            try {
                listed = ChannelCatalog.resolve(ChannelCatalog.load(this, COUNTRY), db.programmeCounts());
                showing = db.onAir(System.currentTimeMillis() / 1000);
            } catch (Exception error) {
                android.util.Log.w("TvHere", "Channel list failed", error);
            }
            EpgDatabase.Summary result = summary;
            List<ChannelCatalog.Listed> resultChannels = listed;
            Map<String, EpgDatabase.OnAir> resultOnAir = showing;
            runOnUiThread(() -> {
                if (isDestroyed()) return;
                guideLoading = false;
                guideFailed = result == null;
                guide = result;
                channels = resultChannels;
                onAir = resultOnAir;
                render();
            });
        });
    }

    private void selectTab(Tab selected) {
        if (tab == selected) return;
        tab = selected;
        render();
        scroll.scrollTo(0, 0);
    }

    private void render() {
        nowTab.setSelected(tab == Tab.NOW);
        channelsTab.setSelected(tab == Tab.CHANNELS);
        content.removeAllViews();
        addCard(getString(R.string.guide_title), guideText(), guideFailed ? () -> loadGuide(true) : null);
        if (tab == Tab.NOW) {
            addCard(getString(R.string.now_coming_title), getString(R.string.now_coming_body), null);
        } else {
            addChannels();
        }
    }

    /** One card per group of channels, each row with the channel's number, name and current programme. */
    private void addChannels() {
        DateTimeFormatter time = DateTimeFormatter.ofPattern("HH:mm").withZone(ZoneId.systemDefault());
        LinearLayout card = null;
        ChannelCatalog.Group group = null;
        for (ChannelCatalog.Listed channel : channels) {
            if (channel.entry().group() != group) {
                group = channel.entry().group();
                card = (LinearLayout) getLayoutInflater().inflate(R.layout.dashboard_card, content, false);
                ((TextView) card.findViewById(R.id.card_title)).setText(groupName(group));
                card.removeView(card.findViewById(R.id.card_body));
                card.removeView(card.findViewById(R.id.card_action));
                content.addView(card);
            }
            View row = getLayoutInflater().inflate(R.layout.channel_row, card, false);
            int number = channel.entry().number();
            ((TextView) row.findViewById(R.id.channel_number)).setText(number > 0 ? Integer.toString(number) : "");
            ((TextView) row.findViewById(R.id.channel_name)).setText(channel.entry().name());
            EpgDatabase.OnAir showing = channel.guideId() == null ? null : onAir.get(channel.guideId());
            String now;
            if (channel.guideId() == null) now = getString(R.string.channel_no_guide);
            else if (showing == null) now = getString(R.string.channel_off_air);
            else now = getString(R.string.channel_on_air, time.format(Instant.ofEpochSecond(showing.start())),
                    showing.title());
            ((TextView) row.findViewById(R.id.channel_now)).setText(now);
            card.addView(row);
        }
    }

    private int groupName(ChannelCatalog.Group group) {
        return switch (group) {
            case FREE -> R.string.group_free;
            case SKY -> R.string.group_sky;
            case DAZN -> R.string.group_dazn;
        };
    }

    private String guideText() {
        if (guideLoading && guide == null) return getString(R.string.guide_loading);
        if (guideFailed || guide == null) return getString(R.string.guide_failed);
        Locale locale = Locale.forLanguageTag(getString(R.string.app_language_tag));
        DateTimeFormatter day = DateTimeFormatter.ofPattern("d MMM", locale).withZone(ZoneId.systemDefault());
        return getString(R.string.guide_summary, String.format(locale, "%,d", guide.channels()),
                String.format(locale, "%,d", guide.programmes()), day.format(Instant.ofEpochSecond(guide.first())),
                day.format(Instant.ofEpochSecond(guide.last())));
    }

    /** Adds a card with {@code title} and {@code body}, and a Retry action when {@code retry} is not null. */
    private void addCard(String title, String body, Runnable retry) {
        View card = getLayoutInflater().inflate(R.layout.dashboard_card, content, false);
        ((TextView) card.findViewById(R.id.card_title)).setText(title);
        ((TextView) card.findViewById(R.id.card_body)).setText(body);
        if (retry != null) {
            TextView action = card.findViewById(R.id.card_action);
            action.setText(R.string.retry);
            action.setVisibility(View.VISIBLE);
            action.setOnClickListener(view -> retry.run());
        }
        content.addView(card);
    }
}
