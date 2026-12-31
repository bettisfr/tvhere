package it.tvhere.app.dashboard;

import android.app.Activity;
import android.app.Dialog;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;

import java.time.Instant;
import java.time.LocalDate;
import android.widget.*;

import java.util.*;

import it.tvhere.app.R;
import it.tvhere.app.TvTheme;
import it.tvhere.app.epg.Titles;
import it.tvhere.app.epg.ChannelCatalog;
import it.tvhere.app.epg.EpgDatabase;
import it.tvhere.app.epg.Program;
import it.tvhere.app.net.Background;
import it.tvhere.app.ui.Images;
import it.tvhere.app.ui.Times;

/** Search: programs in the local guide by title, grouped by title. */
public final class Discover {
    private final Activity activity;
    private final ProgramSheet details;
    private final Times times;
    private final LinearLayout panel;
    private final EditText query;
    private final View clear;
    private final View start;
    private final ViewGroup genres;
    private final TextView message;
    private final ListView list;
    private final Runnable reload = this::load;
    private Map<String, String> channels = Map.of();
    private boolean guideLoading;
    private int generation;

    public Discover(Activity activity, ProgramSheet details) {
        this.activity = activity;
        this.details = details;
        times = new Times(activity);
        panel = activity.findViewById(R.id.discover);
        activity.getLayoutInflater().inflate(R.layout.discover, panel, true);
        query = panel.findViewById(R.id.search_query);
        clear = panel.findViewById(R.id.search_clear);
        start = panel.findViewById(R.id.search_start);
        genres = panel.findViewById(R.id.search_genres);
        message = panel.findViewById(R.id.search_message);
        list = panel.findViewById(R.id.search_results);
        query.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            public void onTextChanged(CharSequence s, int start, int before, int count) {}
            public void afterTextChanged(Editable s) {
                clear.setVisibility(s.length() == 0 ? View.GONE : View.VISIBLE);
                generation++;
                panel.removeCallbacks(reload);
                panel.postDelayed(reload, 300);
            }
        });
        query.setOnEditorActionListener((view, action, event) -> {
            rememberSearch(query.getText().toString().trim());
            hideKeyboard();
            return true;
        });
        clear.setOnClickListener(view -> {
            query.setText("");
            query.requestFocus();
            activity.getSystemService(android.view.inputmethod.InputMethodManager.class)
                    .showSoftInput(query, 0);
        });
        list.setOnScrollListener(new AbsListView.OnScrollListener() {
            public void onScrollStateChanged(AbsListView view, int state) {
                if (state == SCROLL_STATE_TOUCH_SCROLL) hideKeyboard();
            }
            public void onScroll(AbsListView view, int first, int visible, int total) {}
        });
    }

    private void hideKeyboard() {
        activity.getSystemService(android.view.inputmethod.InputMethodManager.class)
                .hideSoftInputFromWindow(query.getWindowToken(), 0);
        query.clearFocus();
    }

    public void save(android.os.Bundle state) {
        state.putString("searchTerm", query.getText().toString());
    }

    public void restore(android.os.Bundle state) {
        query.setText(state.getString("searchTerm", ""));
    }

    public void display(boolean visible, List<ChannelCatalog.Listed> entries, boolean guideLoading) {
        this.guideLoading = guideLoading;
        generation++;
        panel.removeCallbacks(reload);
        if (!visible && panel.getVisibility() == View.VISIBLE) hideKeyboard();
        panel.setVisibility(visible ? View.VISIBLE : View.GONE);
        if (!visible) return;
        channels = new LinkedHashMap<>();
        for (ChannelCatalog.Listed entry : entries) {
            if (entry.guideId() != null) channels.put(entry.guideId(), entry.entry().name());
        }
        if (!guideLoading) loadGenres();
        load();
    }

    /** Fills the suggested genres, the commonest in what is still to air on the visible channels. */
    private void loadGenres() {
        java.util.Set<String> ids = new LinkedHashSet<>(channels.keySet());
        Background.IO.execute(() -> {
            List<String> top = EpgDatabase.get(activity).topGenres(System.currentTimeMillis() / 1000, ids, 10);
            activity.runOnUiThread(() -> {
                if (activity.isDestroyed()) return;
                genres.removeAllViews();
                for (String genre : top) {
                    TextView chip = new TextView(activity, null, 0, R.style.TvText_ChoiceChip);
                    chip.setText(genre);
                    chip.setOnClickListener(view -> {
                        query.setText(genre);
                        query.setSelection(genre.length());
                        hideKeyboard();
                    });
                    genres.addView(chip, new ViewGroup.LayoutParams(-2, -2));
                }
                int shown = top.isEmpty() ? View.GONE : View.VISIBLE;
                panel.findViewById(R.id.search_genres_title).setVisibility(shown);
                genres.setVisibility(shown);
            });
        });
    }

    private void load() {
        if (panel.getVisibility() != View.VISIBLE) return;
        int request = ++generation;
        String term = query.getText().toString().trim();
        list.setAdapter(null);
        start.setVisibility(term.isEmpty() ? View.VISIBLE : View.GONE);
        message.setVisibility(term.isEmpty() ? View.GONE : View.VISIBLE);
        if (term.isEmpty()) {
            showRecentSearches();
            return;
        }
        message.setText(R.string.searching);
        if (guideLoading) return;
        Map<String, String> names = new LinkedHashMap<>(channels);
        Background.IO.execute(() -> {
            EpgDatabase db = EpgDatabase.get(activity);
            Map<String, List<Program>> groups = new LinkedHashMap<>();
            long now = System.currentTimeMillis() / 1000;
            List<Program> matches = db.search(term, now, names);
            boolean corrected = matches.isEmpty();
            if (corrected) matches = db.searchTransposedTitle(term, now, names);
            for (Program p : matches) {
                groups.computeIfAbsent(p.title().trim().toLowerCase(Locale.ROOT), k -> new ArrayList<>()).add(p);
            }
            List<List<Program>> results = new ArrayList<>(groups.values());
            activity.runOnUiThread(() -> {
                if (activity.isDestroyed() || request != generation) return;
                message.setText(results.isEmpty() ? activity.getString(R.string.discover_empty)
                        : corrected ? activity.getString(R.string.search_similar_titles)
                        : results.size() == 1 ? activity.getString(R.string.search_results_one)
                        : activity.getString(R.string.search_results_count, results.size()));
                Listings adapter = new Listings(results, names);
                list.setAdapter(adapter);
                list.setOnItemClickListener((parent, view, index, id) -> {
                    rememberSearch(term);
                    hideKeyboard();
                    open(adapter.getItem(index), names);
                });
            });
        });
    }

    private List<String> recentSearches() {
        String saved = activity.getPreferences(Activity.MODE_PRIVATE).getString("recentGuideSearches", "[]");
        List<String> terms = new ArrayList<>();
        try {
            org.json.JSONArray array = new org.json.JSONArray(saved);
            for (int i = 0; i < array.length(); i++) terms.add(array.getString(i));
        } catch (org.json.JSONException ignored) {
            return List.of();
        }
        return terms;
    }

    private void rememberSearch(String term) {
        if (term.isEmpty()) return;
        List<String> terms = new ArrayList<>(recentSearches());
        terms.removeIf(term::equalsIgnoreCase);
        terms.add(0, term);
        org.json.JSONArray saved = new org.json.JSONArray(terms.subList(0, Math.min(5, terms.size())));
        activity.getPreferences(Activity.MODE_PRIVATE).edit().putString("recentGuideSearches", saved.toString()).apply();
    }

    private void showRecentSearches() {
        ViewGroup recent = panel.findViewById(R.id.search_recent);
        recent.removeAllViews();
        List<String> terms = recentSearches();
        int visibility = terms.isEmpty() ? View.GONE : View.VISIBLE;
        panel.findViewById(R.id.search_recent_title).setVisibility(visibility);
        recent.setVisibility(visibility);
        for (String term : terms) {
            TextView chip = new TextView(activity, null, 0, R.style.TvText_ChoiceChip);
            chip.setText(term);
            chip.setBackgroundTintList(activity.getColorStateList(R.color.tv_subtle));
            chip.setCompoundDrawablesRelativeWithIntrinsicBounds(R.drawable.ic_search_history, 0, 0, 0);
            chip.setCompoundDrawableTintList(activity.getColorStateList(R.color.tv_accent));
            chip.setCompoundDrawablePadding(dp(6));
            chip.setMaxLines(1);
            chip.setEllipsize(android.text.TextUtils.TruncateAt.END);
            chip.setOnClickListener(view -> {
                query.setText(term);
                query.setSelection(term.length());
                hideKeyboard();
            });
            recent.addView(chip, new ViewGroup.LayoutParams(-2, -2));
        }
    }

    private String when(Program p, Map<String, String> names) {
        return names.get(p.channelId()) + " · " + times.day(p.start()) + " · "
                + times.clock(p.start()) + "–" + times.clock(p.stop());
    }

    private void open(List<Program> programs, Map<String, String> names) {
        if (programs.size() == 1) {
            details.show(programs.get(0));
            return;
        }
        Dialog page = new Dialog(activity, R.style.TvHereTheme);
        page.requestWindowFeature(Window.FEATURE_NO_TITLE);
        View screen = activity.getLayoutInflater().inflate(R.layout.schedule_page, null);
        screen.findViewById(R.id.schedule_days_scroll).setVisibility(View.GONE);
        screen.findViewById(R.id.schedule_live).setVisibility(View.GONE);
        screen.findViewById(R.id.schedule_star).setVisibility(View.GONE);
        ((TextView) screen.findViewById(R.id.header_title)).setText(Titles.clean(programs.get(0).title()));
        screen.findViewById(R.id.header_back).setOnClickListener(v -> page.dismiss());

        // One list instead of the days' pages.
        ViewGroup sections = (ViewGroup) screen;
        View days = screen.findViewById(R.id.schedule_pager);
        View all = activity.getLayoutInflater().inflate(R.layout.schedule_day, sections, false);
        int place = sections.indexOfChild(days);
        sections.removeView(days);
        sections.addView(all, place, days.getLayoutParams());
        LinearLayout rows = all.findViewById(R.id.schedule_list);
        LocalDate previous = null;
        for (Program p : programs) {
            LocalDate day = Instant.ofEpochSecond(p.start()).atZone(times.zone()).toLocalDate();
            if (!day.equals(previous)) {
                TextView heading = new TextView(activity, null, 0, R.style.TvText_Subhead);
                heading.setText(times.day(day));
                heading.setTextColor(activity.getColor(R.color.tv_accent));
                heading.setPadding(dp(10), dp(14), dp(10), dp(4));
                rows.addView(heading);
                previous = day;
            }
            View row = activity.getLayoutInflater().inflate(R.layout.program_row, rows, false);
            ((TextView) row.findViewById(R.id.program_time)).setText(times.clock(p.start()));
            String episode = episode(p);
            ((TextView) row.findViewById(R.id.program_title)).setText(
                    episode.isEmpty() ? Titles.clean(p.title()) : episode);
            ((TextView) row.findViewById(R.id.program_detail)).setText(
                    names.get(p.channelId()) + " · " + times.clock(p.start()) + "–" + times.clock(p.stop()));
            if (p.description() != null && !p.description().isBlank()) {
                TextView synopsis = row.findViewById(R.id.program_synopsis);
                synopsis.setText(p.description());
                synopsis.setVisibility(View.VISIBLE);
            }
            row.setFocusable(true);
            row.setOnClickListener(v -> details.show(p));
            rows.addView(row);
        }
        page.setContentView(screen);
        page.show();
        Window window = page.getWindow();
        window.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
        TvTheme.applySystemBars(window, activity, activity.getColor(R.color.tv_background));
    }

    private String episode(Program p) {
        List<String> parts = new ArrayList<>();
        if (p.episode() > 0 && Titles.isSeason(p.season())) {
            parts.add(activity.getString(R.string.program_episode_compact, p.season(), p.episode()));
        } else if (p.episode() > 0) {
            parts.add(activity.getString(R.string.program_episode, p.episode()));
        }
        if (p.subtitle() != null) parts.add(p.subtitle());
        return String.join(" · ", parts);
    }

    private int dp(int size) {
        return Math.round(size * activity.getResources().getDisplayMetrics().density);
    }

    private final class Listings extends BaseAdapter {
        private final List<List<Program>> rows;
        private final Map<String, String> names;

        Listings(List<List<Program>> results, Map<String, String> names) {
            rows = results;
            this.names = names;
        }

        public int getCount() { return rows.size(); }
        public List<Program> getItem(int i) { return rows.get(i); }
        public long getItemId(int i) { return i; }

        public View getView(int i, View recycled, ViewGroup parent) {
            View row = recycled != null ? recycled
                    : activity.getLayoutInflater().inflate(R.layout.discover_row, parent, false);
            List<Program> group = getItem(i);
            Program p = group.get(0);
            ImageView picture = row.findViewById(R.id.result_picture);
            picture.setClipToOutline(true);
            Images.thumbnail(picture, p, dp(120));
            ((TextView) row.findViewById(R.id.result_title)).setText(p.title());
            ((TextView) row.findViewById(R.id.result_when)).setText(when(p, names));
            TextView episode = row.findViewById(R.id.result_episode);
            String label = episode(p);
            episode.setText(label);
            episode.setVisibility(label.isEmpty() ? View.GONE : View.VISIBLE);
            long now = System.currentTimeMillis() / 1000;
            row.findViewById(R.id.result_live).setVisibility(p.start() <= now && now < p.stop() ? View.VISIBLE : View.GONE);
            TextView genre = row.findViewById(R.id.result_genre);
            genre.setText(p.categories().isEmpty() ? "" : p.categories().get(0));
            genre.setVisibility(p.categories().isEmpty() ? View.GONE : View.VISIBLE);
            TextView more = row.findViewById(R.id.result_more);
            more.setText(activity.getString(R.string.search_more_airings, group.size() - 1));
            more.setVisibility(group.size() > 1 ? View.VISIBLE : View.GONE);
            return row;
        }
    }
}
