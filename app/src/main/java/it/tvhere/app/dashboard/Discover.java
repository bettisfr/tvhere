package it.tvhere.app.dashboard;

import android.app.Activity;
import android.app.AlertDialog;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.*;

import java.util.*;

import it.tvhere.app.R;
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
    private final TextView message;
    private final ListView list;
    private final Runnable reload = this::load;
    private Map<String, String> channels = Map.of();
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
        panel.addView(message = new TextView(activity));
        panel.addView(list = new ListView(activity), new LinearLayout.LayoutParams(-1, 0, 1));
    }

    public void save(android.os.Bundle state) {
        state.putString("searchTerm", query.getText().toString());
    }

    public void restore(android.os.Bundle state) {
        query.setText(state.getString("searchTerm", ""));
    }

    public void display(boolean visible, List<ChannelCatalog.Listed> entries) {
        generation++;
        panel.removeCallbacks(reload);
        if (!visible && panel.getVisibility() == View.VISIBLE) {
            activity.getSystemService(android.view.inputmethod.InputMethodManager.class)
                    .hideSoftInputFromWindow(query.getWindowToken(), 0);
        }
        panel.setVisibility(visible ? View.VISIBLE : View.GONE);
        if (!visible) return;
        channels = new LinkedHashMap<>();
        for (ChannelCatalog.Listed entry : entries) {
            if (entry.guideId() != null) channels.put(entry.guideId(), entry.entry().name());
        }
        load();
    }

    private void load() {
        if (panel.getVisibility() != View.VISIBLE) return;
        int request = ++generation;
        String term = query.getText().toString().trim();
        list.setAdapter(null);
        message.setVisibility(View.VISIBLE);
        if (term.isEmpty()) {
            message.setText(R.string.search_help);
            return;
        }
        message.setText(R.string.searching);
        Map<String, String> names = new LinkedHashMap<>(channels);
        Background.IO.execute(() -> {
            EpgDatabase db = EpgDatabase.get(activity);
            Map<String, List<Program>> groups = new LinkedHashMap<>();
            for (Program p : db.search(term, System.currentTimeMillis() / 1000, names)) {
                groups.computeIfAbsent(p.title().trim().toLowerCase(Locale.ROOT), k -> new ArrayList<>()).add(p);
            }
            List<List<Program>> results = new ArrayList<>(groups.values());
            activity.runOnUiThread(() -> {
                if (activity.isDestroyed() || request != generation) return;
                message.setText(R.string.discover_empty);
                message.setVisibility(results.isEmpty() ? View.VISIBLE : View.GONE);
                Listings adapter = new Listings(results, names);
                list.setAdapter(adapter);
                list.setOnItemClickListener((parent, view, index, id) -> open(adapter.getItem(index), names));
            });
        });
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
            ((TextView) text.getChildAt(1)).setText(when(p, names));
            return row;
        }
    }
}
