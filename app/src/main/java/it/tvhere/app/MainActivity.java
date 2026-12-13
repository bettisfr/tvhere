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
import java.util.Locale;

import it.tvhere.app.epg.EpgDatabase;
import it.tvhere.app.net.Background;
import it.tvhere.app.sources.EpgRefresh;
import it.tvhere.app.update.GitHubUpdates;

/**
 * The dashboard: the guide's country at the top, the On now and Channels tabs, and settings.
 * The tabs show placeholders until the schedules arrive; a card summarises the guide on the phone.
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
            try {
                summary = EpgRefresh.refresh(db, COUNTRY, force);
            } catch (Exception error) {
                android.util.Log.w("TvHere", "Guide refresh failed", error);
                summary = db.summary();
                if (summary.programmes() == 0) summary = null;
            }
            EpgDatabase.Summary result = summary;
            runOnUiThread(() -> {
                if (isDestroyed()) return;
                guideLoading = false;
                guideFailed = result == null;
                guide = result;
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
            addCard(getString(R.string.channels_coming_title), getString(R.string.channels_coming_body), null);
        }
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
