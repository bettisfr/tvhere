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
import it.tvhere.app.epg.GuideCountry;
import it.tvhere.app.epg.Program;
import it.tvhere.app.epg.Schedule;
import it.tvhere.app.epg.Titles;
import it.tvhere.app.net.Background;
import it.tvhere.app.sources.EpgRefresh;
import it.tvhere.app.sources.GuideCache;
import it.tvhere.app.ui.Times;
import it.tvhere.app.update.GitHubUpdates;
import it.tvhere.app.views.EpgGrid;

/**
 * The dashboard: the guide's country at the top, with the channel filter and settings; the On now, Grid and
 * Channels tabs. On now shows the favorite channels with what is on and what follows; Grid lays out a day of
 * every shown channel, and scrolls on into the next; Channels lists them in remote order with a star each.
 * A channel opens its schedule, a program its details.
 */
public final class MainActivity extends Activity {
    private static final int SETTINGS = 1;
    private String country;
    private static final long TICK_MS = 30_000;
    private static final int GRID_DAYS_BACK = EpgDatabase.DAYS_BACK;
    private static final int GRID_DAYS_AHEAD = 7;

    private enum Tab { NOW, GRID, CHANNELS, SEARCH, REMINDERS }

    private LinearLayout content;
    private ScrollView scroll;
    private View gridPanel;
    private EpgGrid grid;
    private final List<TextView> gridDayChips = new ArrayList<>();
    private final List<LocalDate> gridDays = new ArrayList<>();
    /** The start of each of {@link #gridDays}, and the end of the last. */
    private long[] gridBounds;
    private LocalDate gridDay;
    private LocalDate displayedGridDay;
    private List<ChannelCatalog.Listed> displayedGridChannels = List.of();
    private final Map<ChannelCatalog.Listed, View> channelRows = new HashMap<>();
    private int gridGeneration;
    private View[] tabViews;
    private Tab tab = Tab.GRID;
    private EpgDatabase.Summary guide;
    private List<ChannelCatalog.Entry> catalog = List.of();
    private List<ChannelCatalog.Listed> channels = new ArrayList<>();
    private Map<String, Schedule.NowNext> nowNext = Map.of();
    private Set<ChannelCatalog.Group> hiddenGroups = EnumSet.noneOf(ChannelCatalog.Group.class);
    private boolean guideLoading;
    /** The {@link GuideCache#generation} the last load started from. */
    private int loadedGeneration;
    private float pullStart = -1;
    private float pullX;
    private boolean favoritesGrid;
    private Set<String> hiddenChannels = new HashSet<>();
    /** A favorite is being dragged in On now: the list is not redrawn under the finger. */
    private boolean dragging;
    /** On now shows what follows on each favorite instead of what is on. */
    private boolean showNext;
    private android.view.GestureDetector swipes;
    private boolean guideFailed;
    private int appliedTheme;
    private int appliedLanguage;
    private Times times;
    private it.tvhere.app.dashboard.Discover discover;
    private ProgramSheet programSheet;
    private ScheduleScreen scheduleScreen;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Runnable tick = new Runnable() {
        @Override public void run() {
            if (loadedGeneration != GuideCache.generation()) loadGuide(false);
            else refreshNow();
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
        country = GuideCountry.selected(this);
        appliedLanguage = TvLanguage.preference(this);
        setContentView(R.layout.main_dashboard);
        times = new Times(this);
        programSheet = new ProgramSheet(this, this::channelName, this::liveLink);
        nowScreen = new NowScreen(this, times, programSheet, this::openChannel, () -> dragging = true);
        discover = new it.tvhere.app.dashboard.Discover(this, programSheet);
        scheduleScreen = new ScheduleScreen(this, programSheet);
        TextView countryHeader = findViewById(R.id.place_header);
        countryHeader.setText(GuideCountry.name(country, getResources().getConfiguration().getLocales().get(0)));
        countryHeader.setOnClickListener(view -> startActivityForResult(
                new Intent(this, SettingsActivity.class).putExtra(SettingsActivity.COUNTRY_ONLY, true), SETTINGS));
        content = findViewById(R.id.dashboard_content);
        scroll = findViewById(R.id.dashboard_scroll);
        gridPanel = findViewById(R.id.grid_panel);
        tabViews = new View[]{findViewById(R.id.tab_now), findViewById(R.id.tab_grid), findViewById(R.id.tab_channels),
                findViewById(R.id.tab_search), findViewById(R.id.tab_reminders)};
        for (Tab each : Tab.values()) tabViews[each.ordinal()].setOnClickListener(view -> selectTab(each));
        findViewById(R.id.open_settings).setOnClickListener(view ->
                startActivityForResult(new Intent(this, SettingsActivity.class), SETTINGS));
        findViewById(R.id.open_filters).setOnClickListener(view -> showFilters());
        hiddenGroups = loadHiddenGroups();
        hiddenChannels.addAll(getPreferences(MODE_PRIVATE).getStringSet(filterKey("hiddenChannels"), new HashSet<>()));
        favoritesGrid = getPreferences(MODE_PRIVATE).getBoolean(filterKey("favoritesGrid"), false);
        findViewById(R.id.refresh_guide).setOnClickListener(v -> loadGuide(true));
        content.setOnDragListener(this::onFavoriteDrag);
        swipes = new android.view.GestureDetector(this, new android.view.GestureDetector.SimpleOnGestureListener() {
            @Override public boolean onFling(android.view.MotionEvent first, android.view.MotionEvent last,
                                             float vx, float vy) {
                if (first == null || tab != Tab.NOW || dragging) return false;
                float dx = last.getX() - first.getX();
                float dy = last.getY() - first.getY();
                float least = 60 * getResources().getDisplayMetrics().density;
                if (Math.abs(dx) < least || Math.abs(dx) < Math.abs(dy) * 2) return false;
                setShowNext(dx < 0);
                return true;
            }
        });
        setUpGrid();
        if (state != null) {
            int saved = state.getInt("tab", Tab.GRID.ordinal());
            tab = saved >= 0 && saved < Tab.values().length ? Tab.values()[saved] : Tab.GRID;
            discover.restore(state);
        } else {
            tab = Tab.valueOf(StartScreen.tab(this));
        }
        if (getResources().getBoolean(R.bool.check_for_release_updates)) GitHubUpdates.checkAutomatically(this);
    }

    @Override protected void onStart() {
        super.onStart();
        loadGuide(false);
    }

    /** A sideways swipe in On now switches between what is on and what follows. */
    @Override public boolean dispatchTouchEvent(android.view.MotionEvent event) {
        if (swipes != null && tab == Tab.NOW) swipes.onTouchEvent(event);
        int action = event.getActionMasked();
        if (action == android.view.MotionEvent.ACTION_DOWN) {
            pullStart = scroll.isShown() && scroll.getScrollY() == 0 && event.getY() >= scroll.getY()
                    ? event.getY() : -1;
            pullX = event.getX();
        } else if (action == android.view.MotionEvent.ACTION_CANCEL || dragging || event.getPointerCount() > 1) {
            pullStart = -1;
        }
        boolean handled = super.dispatchTouchEvent(event);
        if (action == android.view.MotionEvent.ACTION_UP && pullStart >= 0) {
            float dy = event.getY() - pullStart;
            if (dy > 96 * getResources().getDisplayMetrics().density && dy > 2 * Math.abs(event.getX() - pullX)
                    && scroll.getScrollY() == 0 && tab != Tab.GRID) loadGuide(true);
            pullStart = -1;
        }
        return handled;
    }

    private void setShowNext(boolean next) {
        if (showNext == next) return;
        showNext = next;
        render();
        scroll.scrollTo(0, 0);
    }

    @Override protected void onResume() {
        super.onResume();
        it.tvhere.app.reminders.ReminderReceiver.refresh(this);
        if (tab == Tab.REMINDERS) render();
        main.postDelayed(tick, TICK_MS);
    }

    @Override public void onRequestPermissionsResult(int code, String[] permissions, int[] grants) {
        super.onRequestPermissionsResult(code, permissions, grants);
        if (code == it.tvhere.app.reminders.ReminderUi.REQUEST) {
            if (grants.length > 0 && grants[0] == android.content.pm.PackageManager.PERMISSION_GRANTED)
                it.tvhere.app.reminders.ReminderUi.saved(this);
            else it.tvhere.app.reminders.ReminderUi.blocked(this);
        }
    }

    @Override protected void onPause() {
        main.removeCallbacks(tick);
        super.onPause();
    }

    @Override protected void onSaveInstanceState(Bundle state) {
        super.onSaveInstanceState(state);
        state.putInt("tab", tab.ordinal());
        discover.save(state);
    }

    @SuppressWarnings("deprecation") // Activity results without AndroidX.
    @Override protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == SETTINGS && grid != null) grid.reloadScale();
        if (requestCode == SETTINGS && (appliedTheme != TvTheme.preference(this)
                || appliedLanguage != TvLanguage.preference(this)
                || !country.equals(GuideCountry.selected(this)))) recreate();
    }

    /**
     * Shows the guide on the phone at once, then brings it up to date, downloading it only when it changed. The
     * broadcasters' schedules cannot tell whether they changed: unless {@code asked} by the viewer, they are
     * downloaded again only after some hours.
     */
    private void loadGuide(boolean asked) {
        if (guideLoading) return;
        guideLoading = true;
        loadedGeneration = GuideCache.generation();
        findViewById(R.id.refresh_guide).setEnabled(false);
        findViewById(R.id.refresh_progress).setVisibility(View.VISIBLE);
        guideFailed = false;
        render();
        EpgDatabase db = EpgDatabase.get(this, country);
        boolean nothingShown = guide == null;
        Background.IO.execute(() -> {
            EpgDatabase.Summary summary;
            if (nothingShown) {
                summary = db.summary();
                if (summary.programs() > 0) publishGuide(db, channelList(db), summary, false, false);
            }
            try {
                summary = EpgRefresh.refresh(db, country, true);
            } catch (Exception error) {
                android.util.Log.w("TvHere", "Guide refresh failed", error);
                summary = db.summary();
                if (summary.programs() == 0) summary = null;
            }
            List<ChannelCatalog.Entry> entries = channelList(db);
            if (!GuideCountry.ITALY.equals(country)) {
                it.tvhere.app.reminders.ReminderReceiver.refresh(this);
                publishGuide(db, entries, summary, true, true);
                return;
            }
            publishGuide(db, entries, summary, true, false);
            // Then the broadcasters' own schedules, which reach further ahead; the guide shows meanwhile.
            try {
                it.tvhere.app.sources.RaiPlayRefresh.refresh(db, entries, asked);
            } catch (Exception error) {
                android.util.Log.w("TvHere", "RaiPlay refresh failed", error);
            }
            try {
                it.tvhere.app.sources.MediasetRefresh.refresh(db, entries, asked);
            } catch (Exception error) {
                android.util.Log.w("TvHere", "Mediaset refresh failed", error);
            }
            EpgDatabase.Summary now = db.summary();
            it.tvhere.app.reminders.ReminderReceiver.refresh(this);
            publishGuide(db, entries, now.programs() > 0 ? now : summary, true, true);
        });
    }

    private List<ChannelCatalog.Entry> channelList(EpgDatabase db) {
        try {
            return GuideCountry.ITALY.equals(country) ? ChannelCatalog.load(this, country)
                    : ChannelCatalog.fromGuide(db.channels(), getResources().getConfiguration().getLocales().get(0));
        } catch (Exception error) {
            android.util.Log.w("TvHere", "Channel list failed", error);
            return List.of();
        }
    }

    /** Shows the guide as the database has it; {@code again} for a later pass, which keeps the scroll. */
    private void publishGuide(EpgDatabase db, List<ChannelCatalog.Entry> entries, EpgDatabase.Summary summary,
                              boolean again, boolean finished) {
        List<ChannelCatalog.Listed> listed = ChannelCatalog.resolve(entries, db.programCounts(),
                db.onAir(System.currentTimeMillis() / 1000).keySet());
        Map<String, Schedule.NowNext> showing = nowNextOf(db, listed);
        runOnUiThread(() -> {
            if (isDestroyed()) return;
            if (finished) {
                guideLoading = false;
                findViewById(R.id.refresh_guide).setEnabled(true);
                findViewById(R.id.refresh_progress).setVisibility(View.GONE);
            }
            guideFailed = summary == null;
            guide = summary;
            catalog = entries;
            channels = listed;
            nowNext = showing;
            if (again && dragging && loadedGeneration == GuideCache.generation()) return;
            int scrolled = scroll.getScrollY();
            render();
            if (again) scroll.post(() -> scroll.scrollTo(0, scrolled));
            loadGrid();
            // The cache was cleared during the load: part of the guide may be missing.
            if (finished && loadedGeneration != GuideCache.generation()) loadGuide(false);
        });
    }

    private static Map<String, Schedule.NowNext> nowNextOf(EpgDatabase db, List<ChannelCatalog.Listed> listed) {
        Set<String> ids = new HashSet<>();
        for (ChannelCatalog.Listed channel : listed) if (channel.guideId() != null) ids.add(channel.guideId());
        return db.nowNext(ids, System.currentTimeMillis() / 1000);
    }

    /** Reads what is on again, for the progress bars and when a program ends. */
    private void refreshNow() {
        if (channels.isEmpty() || (tab != Tab.NOW && tab != Tab.CHANNELS) || dragging) return;
        List<ChannelCatalog.Listed> listed = channels;
        EpgDatabase db = EpgDatabase.get(this, country);
        Background.IO.execute(() -> {
            Map<String, Schedule.NowNext> showing = nowNextOf(db, listed);
            runOnUiThread(() -> {
                if (isDestroyed() || listed != channels || dragging) return;
                nowNext = showing;
                if (tab == Tab.CHANNELS) {
                    channelRows.forEach(this::bindChannelNow);
                    return;
                }
                if (tab != Tab.NOW) return;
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
        View gridStatus = findViewById(R.id.grid_status);
        boolean showStatus = onGrid && guide == null;
        gridStatus.setVisibility(showStatus ? View.VISIBLE : View.GONE);
        findViewById(R.id.grid_frame).setVisibility(showStatus ? View.GONE : View.VISIBLE);
        findViewById(R.id.grid_days_scroll).setVisibility(showStatus ? View.GONE : View.VISIBLE);
        if (showStatus) {
            ((TextView) findViewById(R.id.grid_status_message)).setText(guideText());
            findViewById(R.id.grid_retry).setVisibility(guideFailed && !guideLoading ? View.VISIBLE : View.GONE);
        }
        channelRows.clear();
        boolean browsing = tab == Tab.SEARCH;
        scroll.setVisibility(onGrid || browsing ? View.GONE : View.VISIBLE);
        discover.display(browsing, visibleChannels(), guideLoading);
        if (browsing) return;
        content.removeAllViews();
        if (onGrid) return;
        if (tab == Tab.REMINDERS) {
            it.tvhere.app.reminders.ReminderUi.list(this, content);
            return;
        }
        if (guide == null || guideFailed) {
            addCard(getString(R.string.guide_title), guideText(), guideFailed ? () -> loadGuide(true) : null);
            if (guide == null) return;
        }
        if (tab == Tab.NOW) addNow();
        else addChannels();
        addFooter(guideText());
    }

    // On now

    private NowScreen nowScreen;

    private void addNow() {
        Map<String, ChannelCatalog.Listed> byName = new HashMap<>();
        for (ChannelCatalog.Listed channel : channels) byName.put(channel.entry().name(), channel);
        long now = System.currentTimeMillis() / 1000;
        int shown = 0;
        List<String> favorites = Favorites.all(this, catalog);
        if (!favorites.isEmpty()) content.addView(favoritesHeader());
        for (String name : favorites) {
            ChannelCatalog.Listed channel = byName.get(name);
            if (channel == null) continue;
            content.addView(nowRow(channel, now));
            shown++;
        }
        if (shown == 0) addCard(getString(R.string.tab_now), getString(R.string.now_no_favorites), null);
        else addFooter(getString(R.string.now_favorites_hint));
    }

    /**
     * Moves the dragged favorite among the others as the finger passes their middles, scrolls near the
     * edges, and keeps the new order when it is let go.
     */
    private boolean onFavoriteDrag(View view, android.view.DragEvent event) {
        if (!(event.getLocalState() instanceof View dragged) || dragged.getParent() != content) return false;
        switch (event.getAction()) {
            case android.view.DragEvent.ACTION_DRAG_STARTED:
                return true;
            case android.view.DragEvent.ACTION_DRAG_LOCATION: {
                float y = event.getY();
                List<View> rows = new ArrayList<>();
                for (int i = 0; i < content.getChildCount(); i++) {
                    View child = content.getChildAt(i);
                    if (child.getTag() instanceof String) rows.add(child);
                }
                int first = content.indexOfChild(rows.get(0));
                int target = first;
                for (View row : rows) {
                    if (row == dragged) continue;
                    if (y > row.getTop() + row.getHeight() / 2f) target = content.indexOfChild(row) + 1;
                }
                int from = content.indexOfChild(dragged);
                if (target > from) target--;
                if (target != from) {
                    content.removeView(dragged);
                    content.addView(dragged, target);
                }
                float edge = 72 * getResources().getDisplayMetrics().density;
                float inView = y - scroll.getScrollY();
                if (inView < edge) scroll.scrollBy(0, -Math.round(edge / 4));
                else if (inView > scroll.getHeight() - edge) scroll.scrollBy(0, Math.round(edge / 4));
                return true;
            }
            case android.view.DragEvent.ACTION_DROP:
                return true;
            case android.view.DragEvent.ACTION_DRAG_ENDED: {
                dragged.setAlpha(1);
                dragging = false;
                List<String> order = new ArrayList<>();
                for (int i = 0; i < content.getChildCount(); i++) {
                    if (content.getChildAt(i).getTag() instanceof String name) order.add(name);
                }
                // Favorites without a row (a channel gone from the catalog) keep their place at the end.
                for (String name : Favorites.all(this, catalog)) if (!order.contains(name)) order.add(name);
                Favorites.save(this, order);
                return true;
            }
            default:
                return true;
        }
    }

    /** "Favorites" with an Edit button that opens the reordering panel. */
    private View favoritesHeader() {
        LinearLayout header = new LinearLayout(this);
        header.setGravity(android.view.Gravity.CENTER_VERTICAL);
        int padding = Math.round(4 * getResources().getDisplayMetrics().density);
        header.setPadding(0, 0, 0, padding * 2);
        LinearLayout modes = new LinearLayout(this);
        int[] names = {R.string.now_mode_now, R.string.now_mode_next};
        for (int i = 0; i < 2; i++) {
            boolean next = i == 1;
            TextView chip = new TextView(this, null, 0, R.style.TvText_ChoiceChip);
            chip.setText(names[i]);
            chip.setSelected(showNext == next);
            chip.setOnClickListener(view -> setShowNext(next));
            LinearLayout.LayoutParams size = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT);
            size.setMarginEnd(Math.round(8 * getResources().getDisplayMetrics().density));
            modes.addView(chip, size);
        }
        header.addView(modes, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        TextView edit = new TextView(this, null, 0, R.style.TvText_Button);
        edit.setText(R.string.favorites_edit);
        edit.setOnClickListener(view -> editFavorites());
        header.addView(edit);
        return header;
    }

    /** The favorites in order, each with up, down and remove; changes are kept at once. */
    private void editFavorites() {
        FavoritesEditor.show(this, catalog, this::render);
    }

    private View nowRow(ChannelCatalog.Listed channel, long now) {
        return nowScreen.row(content, channel, now, showNext, liveNow(channel),
                channel.guideId() == null ? null : nowNext.get(channel.guideId()));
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
            channelRows.put(channel, row);
            bindChannelNow(channel, row);
            TextView star = row.findViewById(R.id.channel_star);
            setStar(star, favorites.contains(channel.entry().name()));
            star.setOnClickListener(view ->
                    setStar(star, Favorites.toggle(this, catalog, channel.entry().name())));
            row.setOnClickListener(view -> openChannel(channel));
            card.addView(row);
        }
        if (group == null) addCard(getString(R.string.tab_channels), getString(R.string.channels_all_hidden), null);
    }

    private void bindChannelNow(ChannelCatalog.Listed channel, View row) {
        Schedule.NowNext showing = channel.guideId() == null ? null : nowNext.get(channel.guideId());
        String now;
        if (channel.guideId() == null) now = getString(R.string.channel_no_guide);
        else if (showing == null || showing.now() == null) now = getString(R.string.channel_off_air);
        else now = getString(R.string.channel_on_air, times.clock(showing.now().start()),
                Titles.clean(showing.now().title()));
        ((TextView) row.findViewById(R.id.channel_now)).setText(now);
        it.tvhere.app.dashboard.LiveLinks.bind(row.findViewById(R.id.channel_live), this, channel.entry().name(),
                liveNow(channel));
    }

    private void setStar(TextView star, boolean favorite) {
        star.setText(favorite ? "★" : "☆");
        star.setContentDescription(getString(favorite ? R.string.favorite_remove : R.string.favorite_add));
    }

    private List<ChannelCatalog.Listed> visibleChannels() {
        List<ChannelCatalog.Listed> shown = new ArrayList<>();
        for (ChannelCatalog.Listed channel : channels) {
            if (!hiddenGroups.contains(channel.entry().group())
                    && !hiddenChannels.contains(channel.entry().name())) shown.add(channel);
        }
        return shown;
    }

    private void openChannel(ChannelCatalog.Listed channel) {
        String name = channel.entry().name();
        scheduleScreen.show(name, channel.guideId(), liveNow(channel), new ScheduleScreen.Favorite() {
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

    /** The live page of the channel a guide id belongs to, when worth opening now; else null. */
    private String liveLink(String guideId) {
        for (ChannelCatalog.Listed channel : channels) {
            if (guideId.equals(channel.guideId())) return liveNow(channel);
        }
        return null;
    }

    // Grid

    private void setUpGrid() {
        findViewById(R.id.grid_retry).setOnClickListener(v -> loadGuide(true));
        grid = new EpgGrid(this);
        ((FrameLayout) findViewById(R.id.grid_frame)).addView(grid, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        grid.setListener(new EpgGrid.Listener() {
            @Override public void onProgram(Program program) {
                programSheet.show(program);
            }

            @Override public void onChannel(int row) {
                List<ChannelCatalog.Listed> shown = displayedGridChannels;
                if (row < shown.size()) openChannel(shown.get(row));
            }

            @Override public void onLive(int row) {
                List<ChannelCatalog.Listed> shown = displayedGridChannels;
                if (row < shown.size()) it.tvhere.app.dashboard.LiveLinks.open(MainActivity.this,
                        liveNow(shown.get(row)));
            }

            @Override public void onScrolled(long moment) {
                int index = gridDays.size() - 1;
                while (index > 0 && moment < gridBounds[index]) index--;
                LocalDate day = gridDays.get(index);
                if (day.equals(gridDay)) return;
                displayedGridDay = day; // The grid is already there: it only needs the programs further on.
                selectGridDay(index);
                TextView chip = gridDayChips.get(index);
                ((HorizontalScrollView) findViewById(R.id.grid_days_scroll))
                        .smoothScrollTo(Math.max(0, chip.getLeft() - chip.getWidth() / 2), 0);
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
            int index = gridDays.size();
            gridDays.add(day);
            chip.setOnClickListener(view -> {
                grid.stop();
                displayedGridDay = null;
                selectGridDay(index);
            });
            LinearLayout.LayoutParams size = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT);
            size.setMarginEnd(Math.round(8 * getResources().getDisplayMetrics().density));
            days.addView(chip, size);
            gridDayChips.add(chip);
        }
        gridBounds = new long[gridDays.size() + 1];
        for (int i = 0; i < gridBounds.length; i++) {
            gridBounds[i] = gridDays.get(0).plusDays(i).atStartOfDay(times.zone()).toEpochSecond();
        }
        grid.setDays(gridBounds);
        // Back to the current time, and to today first when another day is shown.
        TextView nowButton = new TextView(this, null, 0, R.style.TvText_FilledButton);
        nowButton.setText(R.string.grid_now);
        nowButton.setElevation(6 * getResources().getDisplayMetrics().density);
        nowButton.setOnClickListener(view -> {
            TextView todayChip = gridDayChips.get(GRID_DAYS_BACK);
            if (!todayChip.isSelected()) todayChip.performClick(); // Loads today, opening at the current time.
            else grid.scrollToNow();
        });
        int margin = Math.round(16 * getResources().getDisplayMetrics().density);
        FrameLayout.LayoutParams corner = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, android.view.Gravity.BOTTOM | android.view.Gravity.END);
        corner.setMargins(margin, margin, margin, margin);
        ((FrameLayout) findViewById(R.id.grid_frame)).addView(nowButton, corner);
        HorizontalScrollView daysScroll = findViewById(R.id.grid_days_scroll);
        daysScroll.post(() -> daysScroll.scrollTo(gridDayChips.get(GRID_DAYS_BACK).getLeft()
                - gridDayChips.get(0).getWidth() / 2, 0));
    }

    private void selectGridDay(int index) {
        gridDay = gridDays.get(index);
        for (int i = 0; i < gridDayChips.size(); i++) gridDayChips.get(i).setSelected(i == index);
        loadGrid();
    }

    /** The grid shows the shown channels that have a guide. */
    private List<ChannelCatalog.Listed> gridChannels() {
        List<ChannelCatalog.Listed> shown = new ArrayList<>();
        List<String> favorites = Favorites.all(this, catalog);
        for (ChannelCatalog.Listed channel : visibleChannels()) {
            if (channel.guideId() != null && (!favoritesGrid || favorites.contains(channel.entry().name()))) {
                shown.add(channel);
            }
        }
        return shown;
    }

    /**
     * Loads the chosen day and those beside it, for scrolling into them. A newly chosen day opens at its start,
     * today at the current time.
     */
    private void loadGrid() {
        if (guide == null) return;
        List<ChannelCatalog.Listed> shown = gridChannels();
        LocalDate day = gridDay;
        int index = gridDays.indexOf(day);
        long from = gridBounds[Math.max(0, index - 1)];
        long to = gridBounds[Math.min(gridBounds.length - 1, index + 2)];
        int request = ++gridGeneration;
        EpgDatabase db = EpgDatabase.get(this, country);
        Background.IO.execute(() -> {
            List<EpgGrid.Row> rows = new ArrayList<>();
            for (ChannelCatalog.Listed channel : shown) {
                int number = channel.entry().number();
                rows.add(new EpgGrid.Row(number > 0 ? Integer.toString(number) : "", channel.entry().name(),
                        db.programs(channel.guideId(), from, to), liveNow(channel) != null));
            }
            runOnUiThread(() -> {
                if (isDestroyed() || request != gridGeneration) return;
                boolean newDay = !day.equals(displayedGridDay);
                displayedGridDay = day;
                displayedGridChannels = shown;
                grid.setData(rows);
                reportFullyDrawn(); // Logs how long the first guide took to show.
                if (!newDay) return;
                if (index == GRID_DAYS_BACK) grid.scrollToNow();
                else grid.scrollTo(gridBounds[index]);
            });
        });
    }

    // Filters

    private void showFilters() {
        ChannelFilters.show(this, country, channels, hiddenGroups, hiddenChannels, favoritesGrid,
                this::groupName, this::applyFilters);
    }

    private void applyFilters(Set<ChannelCatalog.Group> hidden, Set<String> excluded, boolean favoritesOnly) {
        hiddenChannels = excluded;
        favoritesGrid = favoritesOnly;
        hiddenGroups = hidden.isEmpty() ? EnumSet.noneOf(ChannelCatalog.Group.class) : EnumSet.copyOf(hidden);
        Set<String> names = new HashSet<>();
        for (ChannelCatalog.Group group : hiddenGroups) names.add(group.name());
        getPreferences(MODE_PRIVATE).edit().putStringSet(filterKey("hiddenGroups"), names)
                .putStringSet(filterKey("hiddenChannels"), excluded).putBoolean(filterKey("favoritesGrid"), favoritesOnly).apply();
        render();
        loadGrid();
    }

    private String filterKey(String key) {
        return GuideCountry.ITALY.equals(country) ? key : key + "_" + country;
    }

    private Set<ChannelCatalog.Group> loadHiddenGroups() {
        SharedPreferences prefs = getPreferences(MODE_PRIVATE);
        Set<ChannelCatalog.Group> hidden = EnumSet.noneOf(ChannelCatalog.Group.class);
        for (String name : prefs.getStringSet(filterKey("hiddenGroups"), Set.of())) {
            try {
                hidden.add(ChannelCatalog.Group.valueOf(name));
            } catch (IllegalArgumentException gone) {
                // A group from an older version.
            }
        }
        return hidden;
    }

    // Shared

    /**
     * The channel's live page when it is worth opening now. RaiPlay's streaming-only channels carry events,
     * dark in between: their badge shows only while their schedule has something on.
     */
    private String liveNow(ChannelCatalog.Listed channel) {
        String live = channel.entry().live();
        if (live == null || channel.entry().group() != ChannelCatalog.Group.RAIPLAY) return live;
        Schedule.NowNext showing = channel.guideId() == null ? null : nowNext.get(channel.guideId());
        return showing != null && showing.now() != null ? live : null;
    }

    private int groupName(ChannelCatalog.Group group) {
        if (!GuideCountry.ITALY.equals(country)) return R.string.tab_channels;
        return switch (group) {
            case FREE -> R.string.group_free;
            case RAIPLAY -> R.string.group_raiplay;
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
