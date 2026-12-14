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
    private String country;
    private static final long TICK_MS = 30_000;
    private static final int GRID_DAYS_BACK = 1;
    private static final int GRID_DAYS_AHEAD = 7;

    private enum Tab { NOW, GRID, CHANNELS, SEARCH, REMINDERS }

    private LinearLayout content;
    private ScrollView scroll;
    private View gridPanel;
    private EpgGrid grid;
    private final List<TextView> gridDayChips = new ArrayList<>();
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
        country = GuideCountry.selected(this);
        appliedLanguage = TvLanguage.preference(this);
        setContentView(R.layout.main_dashboard);
        times = new Times(this);
        programSheet = new ProgramSheet(this, this::channelName, this::liveLink);
        discover = new it.tvhere.app.dashboard.Discover(this, programSheet);
        scheduleScreen = new ScheduleScreen(this, programSheet);
        ((TextView) findViewById(R.id.place_header)).setText(GuideCountry.name(country, getResources().getConfiguration().getLocales().get(0)));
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
        loadGuide(false);
        if (getResources().getBoolean(R.bool.check_for_release_updates)) GitHubUpdates.checkAutomatically(this);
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

    /** Brings the guide on the phone up to date, downloading it only when it changed. */
    private void loadGuide(boolean force) {
        if (guideLoading) return;
        guideLoading = true;
        findViewById(R.id.refresh_guide).setEnabled(false);
        findViewById(R.id.refresh_progress).setVisibility(View.VISIBLE);
        guideFailed = false;
        render();
        EpgDatabase db = EpgDatabase.get(this, country);
        Background.IO.execute(() -> {
            EpgDatabase.Summary summary;
            try {
                summary = EpgRefresh.refresh(db, country, force);
            } catch (Exception error) {
                android.util.Log.w("TvHere", "Guide refresh failed", error);
                summary = db.summary();
                if (summary.programs() == 0) summary = null;
            }
            List<ChannelCatalog.Entry> entries = List.of();
            try {
                entries = GuideCountry.ITALY.equals(country) ? ChannelCatalog.load(this, country)
                        : ChannelCatalog.fromGuide(db.channels(), getResources().getConfiguration().getLocales().get(0));
            } catch (Exception error) {
                android.util.Log.w("TvHere", "Channel list failed", error);
            }
            if (!GuideCountry.ITALY.equals(country)) {
                it.tvhere.app.reminders.ReminderReceiver.refresh(this);
                publishGuide(db, entries, summary, false, true);
                return;
            }
            publishGuide(db, entries, summary, false, false);
            // Then the broadcasters' own schedules, which reach further ahead; the guide shows meanwhile.
            boolean fetched = false;
            try {
                fetched |= it.tvhere.app.sources.RaiPlayRefresh.refresh(db, entries, force);
            } catch (Exception error) {
                android.util.Log.w("TvHere", "RaiPlay refresh failed", error);
            }
            try {
                fetched |= it.tvhere.app.sources.MediasetRefresh.refresh(db, entries, force);
            } catch (Exception error) {
                android.util.Log.w("TvHere", "Mediaset refresh failed", error);
            }
            EpgDatabase.Summary now = db.summary();
            it.tvhere.app.reminders.ReminderReceiver.refresh(this);
            publishGuide(db, entries, now.programs() > 0 ? now : summary, fetched, true);
        });
    }

    /** Shows the guide as the database has it; {@code again} for a second pass after more schedules came. */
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
            if (again && dragging) return;
            int scrolled = scroll.getScrollY();
            render();
            if (again) scroll.post(() -> scroll.scrollTo(0, scrolled));
            loadGrid();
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
        discover.display(browsing, visibleChannels());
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
        Sheet sheet = new Sheet(this, getString(R.string.favorites_edit_title));
        List<String> names = new ArrayList<>(Favorites.all(this, catalog));
        LinearLayout list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        sheet.body().addView(list);
        TextView hint = new TextView(this, null, 0, R.style.TvText_Body_Muted);
        hint.setText(R.string.favorites_edit_hint);
        hint.setPadding(0, sheet.dp(10), 0, 0);
        sheet.body().addView(hint);
        Runnable[] fill = new Runnable[1];
        fill[0] = () -> {
            list.removeAllViews();
            if (names.isEmpty()) {
                TextView empty = new TextView(this, null, 0, R.style.TvText_Subhead_Muted);
                empty.setText(R.string.now_no_favorites);
                list.addView(empty);
                return;
            }
            for (int i = 0; i < names.size(); i++) {
                int index = i;
                String name = names.get(i);
                View row = getLayoutInflater().inflate(R.layout.favorite_edit_row, list, false);
                ((TextView) row.findViewById(R.id.favorite_position)).setText(Integer.toString(i + 1));
                ((TextView) row.findViewById(R.id.favorite_name)).setText(name);
                View up = row.findViewById(R.id.favorite_up);
                View down = row.findViewById(R.id.favorite_down);
                up.setEnabled(i > 0);
                up.setAlpha(i > 0 ? 1 : 0.3f);
                down.setEnabled(i < names.size() - 1);
                down.setAlpha(i < names.size() - 1 ? 1 : 0.3f);
                up.setOnClickListener(view -> {
                    java.util.Collections.swap(names, index, index - 1);
                    Favorites.save(this, names);
                    fill[0].run();
                });
                down.setOnClickListener(view -> {
                    java.util.Collections.swap(names, index, index + 1);
                    Favorites.save(this, names);
                    fill[0].run();
                });
                row.findViewById(R.id.favorite_remove).setOnClickListener(view -> {
                    names.remove(index);
                    Favorites.save(this, names);
                    fill[0].run();
                });
                list.addView(row);
            }
        };
        fill[0].run();
        sheet.button(getString(R.string.favorites_done), true, 1, sheet::dismiss);
        sheet.onDismiss(this::render);
        sheet.show();
    }

    private View nowRow(ChannelCatalog.Listed channel, long now) {
        View row = getLayoutInflater().inflate(R.layout.now_row, content, false);
        int number = channel.entry().number();
        ((TextView) row.findViewById(R.id.now_channel)).setText(
                (number > 0 ? number + "  " : "") + channel.entry().name());
        // What comes next is not on yet: no LIVE badge there.
        it.tvhere.app.dashboard.LiveLinks.bind(row.findViewById(R.id.now_live), this, channel.entry().name(),
                showNext ? null : liveNow(channel));
        Schedule.NowNext showing = channel.guideId() == null ? null : nowNext.get(channel.guideId());
        TextView title = row.findViewById(R.id.now_title);
        TextView next = row.findViewById(R.id.now_next);
        TextView span = row.findViewById(R.id.now_times);
        FrameLayout progressBox = row.findViewById(R.id.now_progress);
        Program on = showing == null ? null : showing.now();
        if (showNext) return nextRow(row, channel, showing == null ? null : showing.next(), now);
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
        // Touch and hold to drag the channel to another place in the list.
        row.setTag(channel.entry().name());
        row.setOnLongClickListener(view -> {
            dragging = true;
            view.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS);
            view.startDragAndDrop(null, new View.DragShadowBuilder(view), view, 0);
            view.setAlpha(0.25f);
            return true;
        });
        row.findViewById(R.id.now_channel).setOnClickListener(view -> openChannel(channel));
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
            soon.setText(wait < 60 ? getString(R.string.now_starting) : getString(R.string.now_starts_in,
                    times.duration(wait)));
            soon.setTextColor(getColor(R.color.tv_accent));
        } else {
            title.setText(channel.guideId() == null ? R.string.channel_no_guide : R.string.channel_off_air);
            title.setTextColor(getColor(R.color.tv_muted));
            soon.setVisibility(View.GONE);
        }
        row.setOnClickListener(view -> {
            if (next != null) programSheet.show(next);
            else openChannel(channel);
        });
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

    /** Lays out the chosen day; today opens at the current time, another day at its start. */
    private void loadGrid() {
        if (guide == null) return;
        List<ChannelCatalog.Listed> shown = gridChannels();
        LocalDate day = gridDay;
        long from = day.atStartOfDay(times.zone()).toEpochSecond();
        long to = day.plusDays(1).atStartOfDay(times.zone()).toEpochSecond();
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
                grid.setData(rows, from, to);
                if (newDay) grid.scrollToNow();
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
        for (ChannelCatalog.Group group : GuideCountry.ITALY.equals(country)
                ? ChannelCatalog.Group.values() : new ChannelCatalog.Group[]{ChannelCatalog.Group.FREE}) {
            sheet.chip(row, getString(groupName(group)), !hidden.contains(group), view -> {
                if (!hidden.remove(group)) hidden.add(group);
                view.setSelected(!hidden.contains(group));
            });
        }
        TextView hint = new TextView(this, null, 0, R.style.TvText_Body_Muted);
        hint.setText(R.string.filters_groups_hint);
        hint.setPadding(0, sheet.dp(10), 0, 0);
        sheet.body().addView(hint);
        Set<String> excluded = new HashSet<>(hiddenChannels);
        android.widget.CheckBox favorites = new android.widget.CheckBox(this);
        favorites.setText(R.string.grid_favorites);
        favorites.setChecked(favoritesGrid);
        sheet.body().addView(favorites);
        android.widget.Button choose = new android.widget.Button(this);
        choose.setText(R.string.choose_channels);
        choose.setOnClickListener(v -> {
            String[] names = channels.stream().map(c -> c.entry().name()).toArray(String[]::new);
            boolean[] selected = new boolean[names.length];
            for (int i = 0; i < names.length; i++) selected[i] = !excluded.contains(names[i]);
            new android.app.AlertDialog.Builder(this).setTitle(R.string.choose_channels)
                    .setMultiChoiceItems(names, selected, (dialog, i, checked) -> selected[i] = checked)
                    .setNegativeButton(android.R.string.cancel, null)
                    .setPositiveButton(android.R.string.ok, (dialog, which) -> {
                        excluded.clear();
                        for (int i = 0; i < names.length; i++) if (!selected[i]) excluded.add(names[i]);
                    }).show();
        });
        sheet.body().addView(choose);
        sheet.button(getString(R.string.filters_show_all), false, 1, () -> {
            sheet.dismiss();
            applyFilters(EnumSet.noneOf(ChannelCatalog.Group.class), new HashSet<>(), false);
        });
        sheet.button(getString(R.string.filters_apply), true, 1, () -> {
            sheet.dismiss();
            applyFilters(hidden, excluded, favorites.isChecked());
        });
        sheet.show();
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
