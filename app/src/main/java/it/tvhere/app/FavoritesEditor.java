package it.tvhere.app;

import android.app.Activity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

import it.tvhere.app.epg.ChannelCatalog;
import it.tvhere.app.epg.Favorites;
import it.tvhere.app.ui.Sheet;

/** Edits and persists favorite order independently of dashboard rendering. */
final class FavoritesEditor {
    private FavoritesEditor() {}

    static void show(Activity activity, List<ChannelCatalog.Entry> catalog, Runnable changed) {
        Sheet sheet = new Sheet(activity, activity.getString(R.string.favorites_edit_title));
        List<String> names = new ArrayList<>(Favorites.all(activity, catalog));
        LinearLayout list = new LinearLayout(activity);
        list.setOrientation(LinearLayout.VERTICAL);
        sheet.body().addView(list);
        TextView hint = new TextView(activity, null, 0, R.style.TvText_Body_Muted);
        hint.setText(R.string.favorites_edit_hint);
        hint.setPadding(0, sheet.dp(10), 0, 0);
        sheet.body().addView(hint);
        Runnable[] fill = new Runnable[1];
        fill[0] = () -> {
            list.removeAllViews();
            if (names.isEmpty()) {
                TextView empty = new TextView(activity, null, 0, R.style.TvText_Subhead_Muted);
                empty.setText(R.string.now_no_favorites);
                list.addView(empty);
                return;
            }
            for (int i = 0; i < names.size(); i++) {
                int index = i;
                String name = names.get(i);
                View row = activity.getLayoutInflater().inflate(R.layout.favorite_edit_row, list, false);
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
                    Favorites.save(activity, names);
                    fill[0].run();
                });
                down.setOnClickListener(view -> {
                    java.util.Collections.swap(names, index, index + 1);
                    Favorites.save(activity, names);
                    fill[0].run();
                });
                row.findViewById(R.id.favorite_remove).setOnClickListener(view -> {
                    names.remove(index);
                    Favorites.save(activity, names);
                    fill[0].run();
                });
                list.addView(row);
            }
        };
        fill[0].run();
        sheet.button(activity.getString(R.string.favorites_done), true, 1, sheet::dismiss);
        sheet.onDismiss(changed);
        sheet.show();
    }

}
