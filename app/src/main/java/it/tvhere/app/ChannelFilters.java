package it.tvhere.app;

import android.app.Activity;
import android.widget.TextView;

import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.ToIntFunction;

import it.tvhere.app.epg.ChannelCatalog;
import it.tvhere.app.epg.GuideCountry;
import it.tvhere.app.ui.FlowLayout;
import it.tvhere.app.ui.Sheet;

/** Filter dialog; only Apply changes the dashboard selection. */
final class ChannelFilters {
    interface Apply { void accept(Set<ChannelCatalog.Group> hidden, Set<String> excluded, boolean favoritesOnly); }
    private ChannelFilters() {}

    static void show(Activity activity, String country, List<ChannelCatalog.Listed> channels,
                     Set<ChannelCatalog.Group> hiddenGroups, Set<String> hiddenChannels,
                     boolean favoritesGrid, ToIntFunction<ChannelCatalog.Group> groupName, Apply apply) {
        Sheet sheet = new Sheet(activity, activity.getString(R.string.filters));
        sheet.section(R.string.filters_groups);
        FlowLayout row = sheet.chips();
        Set<ChannelCatalog.Group> hidden = EnumSet.noneOf(ChannelCatalog.Group.class);
        hidden.addAll(hiddenGroups);
        for (ChannelCatalog.Group group : GuideCountry.ITALY.equals(country)
                ? ChannelCatalog.Group.values() : new ChannelCatalog.Group[]{ChannelCatalog.Group.FREE}) {
            sheet.chip(row, activity.getString(groupName.applyAsInt(group)), !hidden.contains(group), view -> {
                if (!hidden.remove(group)) hidden.add(group);
                view.setSelected(!hidden.contains(group));
            });
        }
        TextView hint = new TextView(activity, null, 0, R.style.TvText_Body_Muted);
        hint.setText(R.string.filters_groups_hint);
        hint.setPadding(0, sheet.dp(10), 0, 0);
        sheet.body().addView(hint);
        Set<String> excluded = new HashSet<>(hiddenChannels);
        android.widget.CheckBox favorites = new android.widget.CheckBox(activity);
        favorites.setText(R.string.grid_favorites);
        favorites.setChecked(favoritesGrid);
        sheet.body().addView(favorites);
        android.widget.Button choose = new android.widget.Button(activity);
        choose.setText(R.string.choose_channels);
        choose.setOnClickListener(v -> {
            String[] names = channels.stream().map(c -> c.entry().name()).toArray(String[]::new);
            boolean[] selected = new boolean[names.length];
            for (int i = 0; i < names.length; i++) selected[i] = !excluded.contains(names[i]);
            new android.app.AlertDialog.Builder(activity).setTitle(R.string.choose_channels)
                    .setMultiChoiceItems(names, selected, (dialog, i, checked) -> selected[i] = checked)
                    .setNegativeButton(android.R.string.cancel, null)
                    .setPositiveButton(android.R.string.ok, (dialog, which) -> {
                        excluded.clear();
                        for (int i = 0; i < names.length; i++) if (!selected[i]) excluded.add(names[i]);
                    }).show();
        });
        sheet.body().addView(choose);
        sheet.button(activity.getString(R.string.filters_show_all), false, 1, () -> {
            sheet.dismiss();
            apply.accept(EnumSet.noneOf(ChannelCatalog.Group.class), new HashSet<>(), false);
        });
        sheet.button(activity.getString(R.string.filters_apply), true, 1, () -> {
            sheet.dismiss();
            apply.accept(hidden, excluded, favorites.isChecked());
        });
        sheet.show();
    }

}
