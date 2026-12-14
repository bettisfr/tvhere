package it.tvhere.app;

import android.content.Context;

/** The tab the app opens on, chosen in the settings: the grid (the default), the channels or On now. */
public final class StartScreen {
    /** MainActivity's tab names, in the order of the settings. */
    static final String[] TABS = {"GRID", "CHANNELS", "NOW"};

    private StartScreen() {}

    static int preference(Context context) {
        int saved = context.getSharedPreferences("appearance", Context.MODE_PRIVATE).getInt("startTab", 0);
        return saved >= 0 && saved < TABS.length ? saved : 0;
    }

    static void savePreference(Context context, int choice) {
        context.getSharedPreferences("appearance", Context.MODE_PRIVATE).edit().putInt("startTab", choice).apply();
    }

    static String tab(Context context) {
        return TABS[preference(context)];
    }
}
