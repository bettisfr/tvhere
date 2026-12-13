package it.tvhere.app;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import it.tvhere.app.dashboard.ProgramSheet;
import it.tvhere.app.dashboard.ScheduleScreen;
import it.tvhere.app.epg.ChannelCatalog;
import it.tvhere.app.epg.EpgDatabase;
import it.tvhere.app.epg.Favorites;
import it.tvhere.app.epg.Program;
import it.tvhere.app.epg.Schedule;
import it.tvhere.app.epg.Titles;
import it.tvhere.app.net.Background;
import it.tvhere.app.sources.EpgRefresh;
import it.tvhere.app.ui.FlowLayout;
import it.tvhere.app.ui.ProgressLine;
import it.tvhere.app.ui.Sheet;
import it.tvhere.app.ui.Times;
import it.tvhere.app.update.GitHubUpdates;
import it.tvhere.app.views.EpgGrid;

/**
 * The dashboard: the guide's country at the top, with the channel filter and settings; the On now, Grid and
 * Channels tabs. On now shows the favorite channels with what is on and what follows; Grid lays out a day of
 * every shown channel; Channels lists them in remote order with a star each. A channel opens its schedule,
 * a program its details.
 */
public final class MainActivity extends Activity {
    private static final int SETTINGS = 1;
    private static final String COUNTRY = "IT";
    private static final long TICK_MS = 30_000;
    private static final int GRID_DAYS_BACK = 1;
    private static final int GRID_DAYS_AHEAD = 4;

    private enum Tab { NOW, GRID, CHANNELS }

    private LinearLayout content;
    private ScrollView scroll;
    private View gridPanel;
    private EpgGrid grid;
    private final List<TextView> gridDayChips = new ArrayList<>();
    private LocalDate gridDay;
    private int gridGeneration;
    private View[] tabViews;
    private Tab tab = Tab.NOW;
    private EpgDatabase.Summary guide;
    private List<ChannelCatalog.Entry> catalog = List.of();
    private List<ChannelCatalog.Listed> channels = new ArrayList<>();
    private Map<String, Schedule.NowNext> nowNext = Map.of();
    private Set<ChannelCatalog.Group> hiddenGroups = EnumSet.noneOf(ChannelCatalog.Group.class);
    private boolean guideLoading;
    private boolean guideFailed;
    private int appliedTheme;
    private int appliedLanguage;
    private Times times;
    private ProgramSheet programSheet;
    private ScheduleScreen scheduleScreen;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Runnable tick = new Runnable() {
        @Override public void run() {
            refreshNow();
            if (grid != null) grid.invalidate();
            main.postDelayed(this, TICK_MS);
        }
    };

    @Override protected void attachBaseContext(Context base) {
        super.attachBaseContext(TvTheme.withPreference(base));
    }

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        TvTheme.applySystemBars(this);
        appliedTheme = TvTheme.preference(this);
        appliedLanguage = TvLanguage.preference(this);
        setContentView(R.layout.main_dashboard);
        times = new Times(this);
        programSheet = new ProgramSheet(this, this::channelName);
        scheduleScreen = new ScheduleScreen(this, programSheet);
        ((TextView) findViewById(R.id.place_header)).setText(R.string.country_italy);
        content = findViewById(R.id.dashboard_content);
        scroll = findViewById(R.id.dashboard_scroll);
        gridPanel = findViewById(R.id.grid_panel);
        tabViews = new View[]{findViewById(R.id.tab_now), findViewById(R.id.tab_grid), findViewById(R.id.tab_channels)};
        for (Tab each : Tab.values()) tabViews[each.ordinal()].setOnClickListener(view -> selectTab(each));
        findViewById(R.id.open_settings).setOnClickListener(view ->
                startActivityForResult(new Intent(this, SettingsActivity.class), SETTINGS));
        findViewById(R.id.open_filters).setOnClickListener(view -> showFilters());
        hiddenGroups = loadHiddenGroups();
        setUpGrid();
        if (state != null) tab = Tab.values()[state.getInt("tab", 0)];
        loadGuide(false);
        if (getResources().getBoolean(R.bool.check_for_release_updates)) GitHubUpdates.checkAutomatically(this);
    }

    @Override protected void onResume() {
        super.onResume();
        main.postDelayed(tick, TICK_MS);
    }

    @Override protected void onPause() {
        main.removeCallbacks(tick);
        super.onPause();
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
            List<ChannelCatalog.Entry> entries = List.of();
            List<ChannelCatalog.Listed> listed = new ArrayList<>();
            try {
                summary = EpgRefresh.refresh(db, COUNTRY, force);
            } catch (Exception error) {
                android.util.Log.w("TvHere", "Guide refresh failed", error);
                summary = db.summary();
                if (summary.programs() == 0) summary = null;
            }
            try {
                entries = ChannelCatalog.load(this, COUNTRY);
                listed = ChannelCatalog.resolve(entries, db.programCounts());
            } catch (Exception error) {
                android.util.Log.w("TvHere", "Channel list failed", error);
            }
            Map<String, Schedule.NowNext> showing = nowNextOf(db, listed);
            EpgDatabase.Summary result = summary;
            List<ChannelCatalog.Entry> resultCatalog = entries;
            List<ChannelCatalog.Listed> resultChannels = listed;
            runOnUiThread(() -> {
                if (isDestroyed()) return;
                guideLoading = false;
                guideFailed = result == null;
                guide = result;
                catalog = resultCatalog;
                channels = resultChannels;
                nowNext = showing;
                render();
                loadGrid();
            });
        });
    }

    private static Map<String, Schedule.NowNext> nowNextOf(EpgDatabase db, List<ChannelCatalog.Listed> listed) {
        Set<String> ids = new HashSet<>();
        for (ChannelCatalog.Listed channel : listed) if (channel.guideId() != null) ids.add(channel.guideId());
        return db.nowNext(ids, System.currentTimeMillis() / 1000);
    }

    /** Reads what is on again, for the progress bars and when a program ends. */
    private void refreshNow() {
        if (channels.isEmpty() || tab == Tab.GRID) return;
        List<ChannelCatalog.Listed> listed = channels;
        EpgDatabase db = EpgDatabase.get(this);
        Background.IO.execute(() -> {
            Map<String, Schedule.NowNext> showing = nowNextOf(db, listed);
            runOnUiThread(() -> {
                if (isDestroyed()) return;
                nowNext = showing;
                int scrolled = scroll.getScrollY();
                render();
                scroll.post(() -> scroll.scrollTo(0, scrolled));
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
        for (Tab each : Tab.values()) tabViews[each.ordinal()].setSelected(tab == each);
        boolean onGrid = tab == Tab.GRID;
        gridPanel.setVisibility(onGrid ? View.VISIBLE : View.GONE);
        scroll.setVisibility(onGrid ? View.GONE : View.VISIBLE);
        content.removeAllViews();
        if (onGrid) return;
        if (guide == null || guideFailed) {
            addCard(getString(R.string.guide_title), guideText(), guideFailed ? () -> loadGuide(true) : null);
            if (guide == null) return;
        }
        if (tab == Tab.NOW) addNow();
        else addChannels();
        addFooter(guideText());
    }

    // On now

    private void addNow() {
        Map<String, ChannelCatalog.Listed> byName = new HashMap<>();
        for (ChannelCatalog.Listed channel : channels) byName.put(channel.entry().name(), channel);
        long now = System.currentTimeMillis() / 1000;
        int shown = 0;
        for (String name : Favorites.all(this, catalog)) {
            ChannelCatalog.Listed channel = byName.get(name);
            if (channel == null) continue;
            content.addView(nowRow(channel, now));
            shown++;
        }
        if (shown == 0) addCard(getString(R.string.tab_now), getString(R.string.now_no_favorites), null);
        else addFooter(getString(R.string.now_favorites_hint));
    }

    private View nowRow(ChannelCatalog.Listed channel, long now) {
        View row = getLayoutInflater().inflate(R.layout.now_row, content, false);
        int number = channel.entry().number();
        ((TextView) row.findViewById(R.id.now_channel)).setText(
                (number > 0 ? number + "  " : "") + channel.entry().name());
        Schedule.NowNext showing = channel.guideId() == null ? null : nowNext.get(channel.guideId());
        TextView title = row.findViewById(R.id.now_title);
        TextView next = row.findViewById(R.id.now_next);
        TextView span = row.findViewById(R.id.now_times);
        FrameLayout progressBox = row.findViewById(R.id.now_progress);
        Program on = showing == null ? null : showing.now();
        if (on != null) {
            title.setText(Titles.clean(on.title()));
            span.setText(times.clock(on.start()) + "–" + times.clock(on.stop()));
            ProgressLine progress = new ProgressLine(this);
            progress.setFraction((float) (now - on.start()) / on.duration());
            progressBox.addView(progress, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT));
        } else {
            title.setText(channel.guideId() == null ? R.string.channel_no_guide : R.string.channel_off_air);
            title.setTextColor(getColor(R.color.tv_muted));
            progressBox.setVisibility(View.GONE);
        }
        Program after = showing == null ? null : showing.next();
        if (after != null) {
            next.setText(getString(R.string.now_next, times.clock(after.start()), Titles.clean(after.title())));
        } else {
            next.setVisibility(View.GONE);
        }
        // A tap opens what is on; the channel's whole schedule is one tap away from there.
        row.setOnClickListener(view -> {
            if (on != null) programSheet.show(on);
            else openChannel(channel);
        });
        row.setOnLongClickListener(view -> {
            openChannel(channel);
            return true;
        });
        row.findViewById(R.id.now_channel).setOnClickListener(view -> openChannel(channel));
        return row;
    }

    // Channels

    /** One card per shown group of channels, each row with the number, name, current program and a star. */
    private void addChannels() {
        List<String> favorites = Favorites.all(this, catalog);
        LinearLayout card = null;
        ChannelCatalog.Group group = null;
        for (ChannelCatalog.Listed channel : visibleChannels()) {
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
            Schedule.NowNext showing = channel.guideId() == null ? null : nowNext.get(channel.guideId());
            String now;
            if (channel.guideId() == null) now = getString(R.string.channel_no_guide);
            else if (showing == null || showing.now() == null) now = getString(R.string.channel_off_air);
            else now = getString(R.string.channel_on_air, times.clock(showing.now().start()),
                    Titles.clean(showing.now().title()));
            ((TextView) row.findViewById(R.id.channel_now)).setText(now);
            TextView star = row.findViewById(R.id.channel_star);
            setStar(star, favorites.contains(channel.entry().name()));
            star.setOnClickListener(view ->
                    setStar(star, Favorites.toggle(this, catalog, channel.entry().name())));
            row.setOnClickListener(view -> openChannel(channel));
            card.addView(row);
        }
        if (group == null) addCard(getString(R.string.tab_channels), getString(R.string.channels_all_hidden), null);
    }

    private void setStar(TextView star, boolean favorite) {
        star.setText(favorite ? "★" : "☆");
        star.setContentDescription(getString(favorite ? R.string.favorite_remove : R.string.favorite_add));
    }

    private List<ChannelCatalog.Listed> visibleChannels() {
        List<ChannelCatalog.Listed> shown = new ArrayList<>();
        for (ChannelCatalog.Listed channel : channels) {
            if (!hiddenGroups.contains(channel.entry().group())) shown.add(channel);
        }
        return shown;
    }

    private void openChannel(ChannelCatalog.Listed channel) {
        String name = channel.entry().name();
        scheduleScreen.show(name, channel.guideId(), new ScheduleScreen.Favorite() {
            @Override public boolean is() {
                return Favorites.all(MainActivity.this, catalog).contains(name);
            }

            @Override public boolean toggle() {
                return Favorites.toggle(MainActivity.this, catalog, name);
            }
        }, this::render);
    }

    /** The name a viewer knows for a guide channel: the catalog's, else the guide's id. */
    private String channelName(String guideId) {
        for (ChannelCatalog.Listed channel : channels) {
            if (guideId.equals(channel.guideId())) return channel.entry().name();
        }
        return guideId.replaceAll("\\.it$", "").replace('.', ' ').trim();
    }

    // Grid

    private void setUpGrid() {
        grid = new EpgGrid(this);
        ((FrameLayout) findViewById(R.id.grid_frame)).addView(grid, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        grid.setListener(new EpgGrid.Listener() {
            @Override public void onProgram(Program program) {
                programSheet.show(program);
            }

            @Override public void onChannel(int row) {
                List<ChannelCatalog.Listed> shown = gridChannels();
                if (row < shown.size()) openChannel(shown.get(row));
            }
        });
        LinearLayout days = findViewById(R.id.grid_days);
        LocalDate today = LocalDate.now(times.zone());
        gridDay = today;
        for (int offset = -GRID_DAYS_BACK; offset <= GRID_DAYS_AHEAD; offset++) {
            LocalDate day = today.plusDays(offset);
            TextView chip = new TextView(this, null, 0, R.style.TvText_ChoiceChip);
            chip.setText(times.day(day));
            chip.setSelected(offset == 0);
            chip.setOnClickListener(view -> {
                gridDay = day;
                for (TextView each : gridDayChips) each.setSelected(each == view);
                loadGrid();
            });
            LinearLayout.LayoutParams size = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT);
            size.setMarginEnd(Math.round(8 * getResources().getDisplayMetrics().density));
            days.addView(chip, size);
            gridDayChips.add(chip);
        }
        HorizontalScrollView daysScroll = findViewById(R.id.grid_days_scroll);
        daysScroll.post(() -> daysScroll.scrollTo(gridDayChips.get(GRID_DAYS_BACK).getLeft()
                - gridDayChips.get(0).getWidth() / 2, 0));
    }

    /** The grid shows the shown channels that have a guide. */
    private List<ChannelCatalog.Listed> gridChannels() {
        List<ChannelCatalog.Listed> shown = new ArrayList<>();
        for (ChannelCatalog.Listed channel : visibleChannels()) if (channel.guideId() != null) shown.add(channel);
        return shown;
    }

    /** Lays out the chosen day; today opens at the current time, another day at its start. */
    private void loadGrid() {
        List<ChannelCatalog.Listed> shown = gridChannels();
        LocalDate day = gridDay;
        long from = day.atStartOfDay(times.zone()).toEpochSecond();
        long to = day.plusDays(1).atStartOfDay(times.zone()).toEpochSecond();
        int request = ++gridGeneration;
        EpgDatabase db = EpgDatabase.get(this);
        Background.IO.execute(() -> {
            List<EpgGrid.Row> rows = new ArrayList<>();
            for (ChannelCatalog.Listed channel : shown) {
                int number = channel.entry().number();
                rows.add(new EpgGrid.Row(number > 0 ? Integer.toString(number) : "", channel.entry().name(),
                        db.programs(channel.guideId(), from, to)));
            }
            runOnUiThread(() -> {
                if (isDestroyed() || request != gridGeneration) return;
                grid.setData(rows, from, to);
                grid.scrollToNow();
            });
        });
    }

    // Filters

    private void showFilters() {
        Sheet sheet = new Sheet(this, getString(R.string.filters));
        sheet.section(R.string.filters_groups);
        FlowLayout row = sheet.chips();
        Set<ChannelCatalog.Group> hidden = EnumSet.noneOf(ChannelCatalog.Group.class);
        hidden.addAll(hiddenGroups);
        for (ChannelCatalog.Group group : ChannelCatalog.Group.values()) {
            sheet.chip(row, getString(groupName(group)), !hidden.contains(group), view -> {
                if (!hidden.remove(group)) hidden.add(group);
                view.setSelected(!hidden.contains(group));
            });
        }
        TextView hint = new TextView(this, null, 0, R.style.TvText_Body_Muted);
        hint.setText(R.string.filters_groups_hint);
        hint.setPadding(0, sheet.dp(10), 0, 0);
        sheet.body().addView(hint);
        sheet.button(getString(R.string.filters_show_all), false, 1, () -> {
            sheet.dismiss();
            applyHiddenGroups(EnumSet.noneOf(ChannelCatalog.Group.class));
        });
        sheet.button(getString(R.string.filters_apply), true, 1, () -> {
            sheet.dismiss();
            applyHiddenGroups(hidden);
        });
        sheet.show();
    }

    private void applyHiddenGroups(Set<ChannelCatalog.Group> hidden) {
        hiddenGroups = hidden.isEmpty() ? EnumSet.noneOf(ChannelCatalog.Group.class) : EnumSet.copyOf(hidden);
        Set<String> names = new HashSet<>();
        for (ChannelCatalog.Group group : hiddenGroups) names.add(group.name());
        getPreferences(MODE_PRIVATE).edit().putStringSet("hiddenGroups", names).apply();
        render();
        loadGrid();
    }

    private Set<ChannelCatalog.Group> loadHiddenGroups() {
        SharedPreferences prefs = getPreferences(MODE_PRIVATE);
        Set<ChannelCatalog.Group> hidden = EnumSet.noneOf(ChannelCatalog.Group.class);
        for (String name : prefs.getStringSet("hiddenGroups", Set.of())) {
            try {
                hidden.add(ChannelCatalog.Group.valueOf(name));
            } catch (IllegalArgumentException gone) {
                // A group from an older version.
            }
        }
        return hidden;
    }

    // Shared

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
                String.format(locale, "%,d", guide.programs()), day.format(Instant.ofEpochSecond(guide.first())),
                day.format(Instant.ofEpochSecond(guide.last())));
    }

    private void addFooter(String text) {
        TextView line = new TextView(this, null, 0, R.style.TvText_Body_Muted);
        line.setText(text);
        int padding = Math.round(8 * getResources().getDisplayMetrics().density);
        line.setPadding(padding, padding, padding, padding);
        content.addView(line);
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
