package it.tvhere.app.epg;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONException;

import java.util.ArrayList;
import java.util.List;

/**
 * The favorite channels, by catalog name, in the viewer's order. Until the viewer changes them they are
 * the free-to-air channels 1 to 9, the ones most people watch.
 */
public final class Favorites {
    private static final String FILE = "favorites";
    private static final String KEY = "channels";
    static final int DEFAULT_LAST_NUMBER = 9;

    private Favorites() {}

    public static List<String> all(Context context, List<ChannelCatalog.Entry> catalog) {
        String stored = prefs(context).getString(KEY, null);
        if (stored == null) return defaults(catalog);
        List<String> names = new ArrayList<>();
        try {
            JSONArray list = new JSONArray(stored);
            for (int i = 0; i < list.length(); i++) names.add(list.getString(i));
        } catch (JSONException broken) {
            return defaults(catalog);
        }
        return names;
    }

    /** Adds the channel at the end, or takes it away; returns whether it is a favorite now. */
    public static boolean toggle(Context context, List<ChannelCatalog.Entry> catalog, String name) {
        List<String> names = all(context, catalog);
        boolean added = !names.remove(name);
        if (added) names.add(name);
        save(context, names);
        return added;
    }

    public static void save(Context context, List<String> names) {
        prefs(context).edit().putString(KEY, new JSONArray(names).toString()).apply();
    }

    static List<String> defaults(List<ChannelCatalog.Entry> catalog) {
        List<String> names = new ArrayList<>();
        for (ChannelCatalog.Entry entry : catalog) {
            if (entry.group() == ChannelCatalog.Group.FREE && entry.number() >= 1
                    && entry.number() <= DEFAULT_LAST_NUMBER) names.add(entry.name());
        }
        return names;
    }

    private static SharedPreferences prefs(Context context) {
        String country = GuideCountry.selected(context);
        return context.getSharedPreferences(GuideCountry.ITALY.equals(country) ? FILE : FILE + "_" + country,
                Context.MODE_PRIVATE);
    }
}
