package it.tvhere.app.dashboard;

import android.app.Activity;
import android.app.AlertDialog;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.*;

import java.time.LocalDate;
import java.util.*;

import it.tvhere.app.R;
import it.tvhere.app.epg.ChannelCatalog;
import it.tvhere.app.epg.EpgDatabase;
import it.tvhere.app.epg.Program;
import it.tvhere.app.net.Background;
import it.tvhere.app.ui.Images;
import it.tvhere.app.ui.Times;

/** Prime time and search share a scrolling list backed by the local guide. */
public final class Discover {
    private final Activity activity;
    private final ProgramSheet details;
    private final Times times;
    private final LinearLayout panel;
    private final EditText query;
    private final LinearLayout filters;
    private final TextView message;
    private final ListView list;
    private final Runnable reload = this::load;
    private final CheckBox favorites;
    private final Spinner days;
    private final Spinner genres;
    private Map<String, String> channels = Map.of();
    private List<String> preferred = List.of();
    private boolean search;
    private int generation;

    public Discover(Activity activity, ProgramSheet details) {
        this.activity = activity;
        this.details = details;
        times = new Times(activity);
        panel = activity.findViewById(R.id.discover);
        query = new EditText(activity);
        query.setHint(R.string.search_hint);
        query.setSingleLine();
        query.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH);
        query.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            public void onTextChanged(CharSequence s, int start, int before, int count) {}
            public void afterTextChanged(Editable s) {
                generation++;
                panel.removeCallbacks(reload);
                panel.postDelayed(reload, 300);
            }
        });
        panel.addView(query);
        filters = new LinearLayout(activity);
        filters.setOrientation(LinearLayout.VERTICAL);
        TextView heading = new TextView(activity, null, 0, R.style.TvText_Subhead);
        heading.setText(R.string.prime_heading);
        filters.addView(heading);
        LinearLayout row = new LinearLayout(activity);
        filters.addView(row);
        String[] dates = new String[8];
        LocalDate today = LocalDate.now(times.zone());
        for (int i = 0; i < dates.length; i++) dates[i] = times.day(today.plusDays(i));
        days = spinner(row, dates);
        genres = spinner(row, new String[]{activity.getString(R.string.prime_all),
                activity.getString(R.string.prime_movies), activity.getString(R.string.prime_series),
                activity.getString(R.string.prime_sports), activity.getString(R.string.prime_shows),
                activity.getString(R.string.prime_kids)});
        favorites = new CheckBox(activity);
        favorites.setText(R.string.prime_favorites);
        favorites.setOnCheckedChangeListener((button, checked) -> load());
        filters.addView(favorites);
        panel.addView(filters);
        panel.addView(message = new TextView(activity));
        panel.addView(list = new ListView(activity), new LinearLayout.LayoutParams(-1, 0, 1));
    }

    public void save(android.os.Bundle state) {
        state.putString("searchTerm", query.getText().toString());
        state.putInt("primeDay", days.getSelectedItemPosition());
        state.putInt("primeGenre", genres.getSelectedItemPosition());
        state.putBoolean("primeFavorites", favorites.isChecked());
    }

    public void restore(android.os.Bundle state) {
        query.setText(state.getString("searchTerm", ""));
        days.setSelection(state.getInt("primeDay"));
        genres.setSelection(state.getInt("primeGenre"));
        favorites.setChecked(state.getBoolean("primeFavorites"));
    }

    private Spinner spinner(LinearLayout row, String[] labels) {
        Spinner spinner = new Spinner(activity);
        ArrayAdapter<String> adapter = new ArrayAdapter<>(activity, android.R.layout.simple_spinner_item, labels);
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        spinner.setAdapter(adapter);
        spinner.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            public void onNothingSelected(AdapterView<?> parent) {}
            public void onItemSelected(AdapterView<?> parent, View v, int position, long id) { load(); }
        });
        row.addView(spinner, new LinearLayout.LayoutParams(0, dp(48), 1));
        return spinner;
    }

    public void display(boolean visible, boolean searching, List<ChannelCatalog.Listed> entries, List<String> names) {
        generation++;
        panel.removeCallbacks(reload);
        panel.setVisibility(visible ? View.VISIBLE : View.GONE);
        if (search && !searching) {
            activity.getSystemService(android.view.inputmethod.InputMethodManager.class)
                    .hideSoftInputFromWindow(query.getWindowToken(), 0);
        }
        search = searching;
        if (!visible) return;
        channels = new LinkedHashMap<>();
        for (ChannelCatalog.Listed entry : entries) {
            if (entry.guideId() != null) channels.put(entry.guideId(), entry.entry().name());
        }
        preferred = names;
        filters.setVisibility(search ? View.GONE : View.VISIBLE);
        query.setVisibility(search ? View.VISIBLE : View.GONE);
        load();
    }

    private void load() {
        if (panel.getVisibility() != View.VISIBLE) return;
        int request = ++generation;
        boolean grouped = search;
        String term = query.getText().toString().trim();
        list.setAdapter(null);
        message.setVisibility(View.VISIBLE);
        if (grouped && term.isEmpty()) {
            message.setText(R.string.search_help);
            return;
        }
        message.setText(R.string.searching);
        LocalDate date = LocalDate.now(times.zone()).plusDays(days.getSelectedItemPosition());
        long from = date.atTime(20, 30).atZone(times.zone()).toEpochSecond();
        long to = date.atTime(23, 30).atZone(times.zone()).toEpochSecond();
        int genre = genres.getSelectedItemPosition();
        Map<String, String> names = new LinkedHashMap<>(channels);
        if (!grouped && favorites.isChecked()) names.values().retainAll(preferred);
        Background.IO.execute(() -> {
            EpgDatabase db = EpgDatabase.get(activity);
            List<List<Program>> results = new ArrayList<>();
            if (grouped) {
                Map<String, List<Program>> groups = new LinkedHashMap<>();
                for (Program p : db.search(term, System.currentTimeMillis() / 1000, names)) {
                    groups.computeIfAbsent(p.title().trim().toLowerCase(Locale.ROOT), k -> new ArrayList<>()).add(p);
                }
                results.addAll(groups.values());
            } else {
                for (String id : names.keySet()) {
                    for (Program p : db.programs(id, from, to)) {
                        if (matches(p.categories(), genre)) results.add(List.of(p));
                    }
                }
            }
            activity.runOnUiThread(() -> {
                if (activity.isDestroyed() || request != generation) return;
                message.setText(R.string.discover_empty);
                message.setVisibility(results.isEmpty() ? View.VISIBLE : View.GONE);
                Listings adapter = new Listings(results, names, grouped);
                list.setAdapter(adapter);
                list.setOnItemClickListener((parent, view, index, id) -> open(adapter.getItem(index), names));
            });
        });
    }

    static boolean matches(List<String> categories, int genre) {
        String value = String.join(" ", categories).toLowerCase(Locale.ROOT);
        return switch (genre) {
            case 1 -> value.matches("(?s).*\\b(film|movie|cinema)\\b.*");
            case 2 -> value.matches("(?s).*(serie|fiction|telefilm|sitcom|soap).*");
            case 3 -> value.matches("(?s).*(sport|calcio|football|tennis|motori).*");
            case 4 -> value.matches("(?s).*(intrattenimento|entertainment|show|reality|variet|game).*");
            case 5 -> value.matches("(?s).*(bambin|bimbi|ragazz|carton|kids|children|animaz|anime|junior|yoyo).*");
            default -> true;
        };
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
        String[] labels = new String[programs.size()];
        for (int i = 0; i < labels.length; i++) {
            Program p = programs.get(i);
            labels[i] = when(p, names) + (p.subtitle() == null ? "" : "\n" + p.subtitle());
        }
        new AlertDialog.Builder(activity).setTitle(programs.get(0).title())
                .setItems(labels, (dialog, i) -> details.show(programs.get(i))).show();
    }

    private int dp(int size) {
        return Math.round(size * activity.getResources().getDisplayMetrics().density);
    }

    private final class Listings extends BaseAdapter {
        private record Row(List<Program> programs, boolean heading) {}
        private final List<Row> rows = new ArrayList<>();
        private final boolean searchResults;
        private final Map<String, String> names;

        Listings(List<List<Program>> results, Map<String, String> names, boolean searchResults) {
            this.searchResults = searchResults;
            String previous = null;
            for (List<Program> group : results) {
                String channel = group.get(0).channelId();
                if (!searchResults && !channel.equals(previous)) rows.add(new Row(group, true));
                rows.add(new Row(group, false));
                previous = channel;
            }
            this.names = names;
        }

        public int getCount() { return rows.size(); }
        public List<Program> getItem(int i) { return rows.get(i).programs(); }
        public long getItemId(int i) { return i; }

        @Override public int getViewTypeCount() { return 2; }
        @Override public int getItemViewType(int i) { return rows.get(i).heading() ? 1 : 0; }
        @Override public boolean areAllItemsEnabled() { return searchResults; }
        @Override public boolean isEnabled(int i) { return !rows.get(i).heading(); }

        public View getView(int i, View recycled, ViewGroup parent) {
            if (rows.get(i).heading()) {
                LinearLayout header = (LinearLayout) recycled;
                if (header == null) {
                    header = new LinearLayout(activity);
                    header.setGravity(Gravity.CENTER_VERTICAL);
                    TextView label = new TextView(activity, null, 0, R.style.SettingsText_SectionTitle);
                    label.setPaddingRelative(0, dp(14), dp(12), dp(8));
                    if (android.os.Build.VERSION.SDK_INT >= 28) label.setAccessibilityHeading(true);
                    header.addView(label, new LinearLayout.LayoutParams(-2, -2));
                    View rule = new View(activity);
                    rule.setBackgroundResource(R.color.tv_card_outline);
                    header.addView(rule, new LinearLayout.LayoutParams(0, dp(1), 1));
                }
                ((TextView) header.getChildAt(0)).setText(names.get(getItem(i).get(0).channelId()));
                return header;
            }
            LinearLayout row = (LinearLayout) recycled;
            if (row == null) {
                row = new LinearLayout(activity);
                row.setGravity(Gravity.CENTER_VERTICAL);
                row.setPadding(0, dp(12), 0, dp(12));
                ImageView picture = new ImageView(activity);
                picture.setScaleType(ImageView.ScaleType.CENTER_CROP);
                LinearLayout.LayoutParams size = new LinearLayout.LayoutParams(dp(88), dp(56));
                size.setMarginEnd(dp(12));
                row.addView(picture, size);
                LinearLayout text = new LinearLayout(activity);
                text.setOrientation(LinearLayout.VERTICAL);
                text.addView(new TextView(activity, null, 0, R.style.TvText_Subhead));
                text.addView(new TextView(activity, null, 0, R.style.TvText_Body_Muted));
                row.addView(text, new LinearLayout.LayoutParams(0, -2, 1));
            }
            List<Program> group = getItem(i);
            Program p = group.get(0);
            ImageView image = (ImageView) row.getChildAt(0);
            Images.thumbnail(image, p, dp(120));
            LinearLayout text = (LinearLayout) row.getChildAt(1);
            String title = p.title() + (group.size() > 1 ? " (" + group.size() + ")" : "");
            ((TextView) text.getChildAt(0)).setText(title);
            String time = searchResults ? when(p, names) : times.clock(p.start()) + "–" + times.clock(p.stop());
            ((TextView) text.getChildAt(1)).setText(time);
            return row;
        }
    }
}
