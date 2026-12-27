package it.tvhere.app;

import android.app.Activity;
import android.app.AlertDialog;
import it.tvhere.app.epg.GuideCountry;
import android.content.Intent;
import android.net.Uri;
import android.provider.Settings;
import it.tvhere.app.reminders.ReminderReceiver;
import it.tvhere.app.reminders.ReminderUi;
import android.content.Context;
import android.os.Bundle;
import android.text.format.Formatter;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.FormatStyle;
import java.util.Locale;
import java.util.function.Consumer;
import java.util.function.IntConsumer;
import java.util.function.IntSupplier;

import it.tvhere.app.net.Background;
import it.tvhere.app.sources.EpgRefresh;
import it.tvhere.app.sources.GuideCache;
import it.tvhere.app.ui.SettingRow;
import it.tvhere.app.update.GitHubUpdates;

public final class SettingsActivity extends Activity {
    /** Opens straight on the guide country page, and closes from there. */
    static final String COUNTRY_ONLY = "countryOnly";

    private ScrollView overview;
    private int overviewOffset;
    private boolean inSubpage;

    @Override protected void attachBaseContext(Context base) {
        super.attachBaseContext(TvTheme.withPreference(base));
    }

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        setResult(RESULT_OK);
        TvTheme.applySystemBars(this);
        showOverview();
        if (getIntent().getBooleanExtra(COUNTRY_ONLY, false)) findViewById(R.id.setting_country).performClick();
    }

    private LinearLayout backgroundPanel;

    @Override protected void onResume() {
        super.onResume();
        SettingRow alerts = findViewById(R.id.setting_alerts);
        if (alerts != null) alerts.setValue(!ReminderUi.active(this) ? R.string.alert_off
                : ReminderReceiver.enabled(this) ? R.string.alert_on : R.string.alert_blocked);
        if (backgroundPanel != null) {
            ReminderReceiver.refresh(this);
            backgroundPanel.removeAllViews();
            background(backgroundPanel);
        }
    }

    private void background(LinearLayout panel) {
        backgroundPanel = panel;
        TextView note = new TextView(this, null, 0, R.style.SettingsText_Note);
        note.setText(R.string.alert_note);
        panel.addView(note);
        LinearLayout rows = (LinearLayout) getLayoutInflater().inflate(R.layout.settings_section, panel, false);
        rows.setClipToOutline(true);
        panel.addView(rows);
        Uri app = Uri.parse("package:" + getPackageName());
        rows.addView(new SettingRow(this).setTitle(R.string.settings_notifications).showArrow(true)
                .setValue(ReminderReceiver.enabled(this) ? R.string.alert_on : R.string.alert_off)
                .onClick(() -> ReminderUi.notificationSettings(this)));
        if (android.os.Build.VERSION.SDK_INT >= 31) {
            rows.addView(new SettingRow(this).setTitle(R.string.exact_alarms).showArrow(true)
                    .setValue(ReminderReceiver.precise(this) ? R.string.alert_on : R.string.alert_off)
                    .onClick(() -> openSystem(new Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, app))));
        }
        boolean free = getSystemService(android.os.PowerManager.class).isIgnoringBatteryOptimizations(getPackageName());
        rows.addView(new SettingRow(this).setTitle(R.string.power).showArrow(true)
                .setValue(free ? R.string.unrestricted : R.string.optimized)
                .onClick(() -> openSystem(new Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))));
        Intent autostart = new Intent().setClassName("com.miui.securitycenter",
                "com.miui.permcenter.autostart.AutoStartManagementActivity");
        if (!getPackageManager().queryIntentActivities(autostart, 0).isEmpty()) {
            rows.addView(new SettingRow(this).setTitle(R.string.autostart).showArrow(true)
                    .onClick(() -> openSystem(autostart)));
        }
        rows.addView(new SettingRow(this).setTitle(R.string.app_details).showArrow(true)
                .onClick(() -> openSystem(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, app))));
    }

    private void openSystem(Intent intent) {
        try { startActivity(intent); }
        catch (android.content.ActivityNotFoundException | SecurityException unavailable) {
            startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + getPackageName())));
        }
    }

    private void showOverview() {
        backgroundPanel = null;
        inSubpage = false;
        View screen = getLayoutInflater().inflate(R.layout.activity_settings, null);
        bindHeader(screen, getString(R.string.settings));
        overview = screen.findViewById(R.id.settings_scroll);
        roundSections(screen);

        choice(screen, R.id.setting_theme, new String[]{
                getString(R.string.theme_system), getString(R.string.theme_light), getString(R.string.theme_dark)
        }, () -> TvTheme.preference(this), index -> {
            TvTheme.savePreference(this, index);
            recreate();
        });
        Locale locale = getResources().getConfiguration().getLocales().get(0);
        subpage(screen, R.id.setting_country, GuideCountry.name(GuideCountry.selected(this), locale),
                panel -> addCountries(panel, locale));
        choice(screen, R.id.setting_language, new String[]{
                getString(R.string.theme_system), getString(R.string.language_italian), getString(R.string.language_english)
        }, () -> TvLanguage.preference(this), index -> {
            TvLanguage.savePreference(this, index);
            recreate();
        });
        choice(screen, R.id.setting_grid_scale, new String[]{
                getString(R.string.grid_scale_compact), getString(R.string.grid_scale_normal),
                getString(R.string.grid_scale_wide), getString(R.string.grid_scale_very_wide)
        }, () -> it.tvhere.app.views.EpgGrid.scaleChoice(this), index -> {
            it.tvhere.app.views.EpgGrid.saveScaleChoice(this, index);
            showOverview();
        });
        // In the order of StartScreen.TABS.
        choice(screen, R.id.setting_start_tab, new String[]{getString(R.string.tab_grid), getString(R.string.tab_channels),
                getString(R.string.tab_now)}, () -> StartScreen.preference(this), index -> {
            StartScreen.savePreference(this, index);
            showOverview();
        });
        String[] statuses = {getString(R.string.alert_off), getString(R.string.alert_on)};
        String summary = !ReminderUi.active(this) ? statuses[0] :
                ReminderReceiver.enabled(this) ? statuses[1] : getString(R.string.alert_blocked);
        subpage(screen, R.id.setting_alerts, summary, panel -> {
            SettingRow system = new SettingRow(this).setTitle(R.string.system_notifications).showArrow(true);
            system.onClick(() -> ReminderUi.notificationSettings(this));
            panel.addView(system);
            addChoices(panel, statuses,
                () -> ReminderUi.active(this) ? 1 : 0, index -> {
                    getSharedPreferences("alerts", 0).edit().putBoolean("enabled", index == 1).apply();
                    ReminderReceiver.refresh(this);
                    if (index == 1 && !ReminderReceiver.enabled(this)) ReminderUi.notificationSettings(this);
                });
        });
        choice(screen, R.id.setting_advance, ReminderUi.choices(this), () -> ReminderUi.advance(this),
                index -> getSharedPreferences("alerts", 0).edit().putInt("advance", index).apply());
        subpage(screen, R.id.setting_background, null, this::background);
        bindCache(screen.findViewById(R.id.setting_clear_cache));
        subpage(screen, R.id.setting_about, null, this::showAbout);
        subpage(screen, R.id.setting_credits, null, this::addCredits);
        setContentView(screen);
        overview.post(() -> overview.scrollTo(0, overviewOffset));
    }

    private void bindCache(SettingRow row) {
        long bytes = GuideCache.size(this);
        String size = Formatter.formatShortFileSize(this, bytes);
        row.setValue(size);
        row.setEnabled(bytes > 0);
        row.onClick(() -> new AlertDialog.Builder(this)
                .setTitle(R.string.cache_clear)
                .setMessage(getString(R.string.cache_clear_message, size))
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(R.string.cache_clear_confirm, (dialog, which) -> clearCache(row))
                .show());
    }

    private void clearCache(SettingRow row) {
        Context app = getApplicationContext();
        row.setEnabled(false);
        row.setValue(R.string.cache_clearing);
        Background.IO.execute(() -> {
            boolean cleared = false;
            try {
                GuideCache.clear(app);
                cleared = true;
            } catch (RuntimeException error) {
                android.util.Log.w("TvHere", "Clearing the cache failed", error);
            }
            int message = cleared ? R.string.cache_cleared : R.string.cache_clear_failed;
            runOnUiThread(() -> {
                if (isDestroyed()) return;
                Toast.makeText(this, message, Toast.LENGTH_SHORT).show();
                // The overview may have been left, or built again, in the meantime.
                SettingRow shown = findViewById(R.id.setting_clear_cache);
                if (shown != null) bindCache(shown);
            });
        });
    }

    private void back() {
        if (inSubpage && !getIntent().getBooleanExtra(COUNTRY_ONLY, false)) showOverview();
        else finish();
    }

    @SuppressWarnings("deprecation")
    @Override public void onBackPressed() {
        back();
    }

    private void bindHeader(View screen, CharSequence heading) {
        View header = screen.findViewById(R.id.settings_header);
        ((TextView) header.findViewById(R.id.header_title)).setText(heading);
        View back = header.findViewById(R.id.header_back);
        back.setContentDescription(getString(R.string.settings_back));
        back.setOnClickListener(view -> back());
    }

    /** Clips the rows' ripples to the rounded corners of each settings section. */
    private static void roundSections(View view) {
        if ("section".equals(view.getTag())) view.setClipToOutline(true);
        if (view instanceof ViewGroup group) {
            for (int i = 0; i < group.getChildCount(); i++) roundSections(group.getChildAt(i));
        }
    }

    private void choice(View screen, int row, String[] values, IntSupplier selected, IntConsumer save) {
        subpage(screen, row, values[selected.getAsInt()], panel -> addChoices(panel, values, selected, save));
    }

    /** Shows {@code value} on the overview row and opens a page filled by {@code populate} when it is tapped. */
    private void subpage(View screen, int id, String value, Consumer<LinearLayout> populate) {
        SettingRow row = screen.findViewById(id);
        row.setValue(value);
        row.onClick(() -> {
            overviewOffset = overview.getScrollY();
            inSubpage = true;
            View page = getLayoutInflater().inflate(R.layout.settings_page, null);
            bindHeader(page, row.title().getText());
            populate.accept(page.findViewById(R.id.settings_panel));
            setContentView(page);
        });
    }

    private void addCountries(LinearLayout panel, Locale locale) {
        RadioGroup options = new RadioGroup(this);
        options.setOrientation(RadioGroup.VERTICAL);
        String selected = GuideCountry.selected(this);
        for (GuideCountry.Continent continent : GuideCountry.Continent.values()) {
            TextView heading = new TextView(this, null, 0, R.style.SettingsText_SectionTitle);
            heading.setText(switch (continent) {
                case EUROPE -> R.string.continent_europe;
                case AFRICA -> R.string.continent_africa;
                case NORTH_AMERICA -> R.string.continent_north_america;
                case SOUTH_AMERICA -> R.string.continent_south_america;
                case ASIA -> R.string.continent_asia;
                case OCEANIA -> R.string.continent_oceania;
            });
            if (android.os.Build.VERSION.SDK_INT >= 28) heading.setAccessibilityHeading(true);
            options.addView(heading);
            for (String code : continent.choices(locale)) {
                RadioButton option = (RadioButton) getLayoutInflater().inflate(R.layout.settings_choice, options, false);
                option.setId(View.generateViewId());
                option.setText(GuideCountry.name(code, locale));
                options.addView(option);
                if (code.equals(selected)) options.check(option.getId());
                option.setOnClickListener(v -> {
                    if (code.equals(selected)) return;
                    GuideCountry.select(this, code);
                    back();
                });
            }
        }
        panel.addView(options);
    }

    private void addChoices(LinearLayout panel, String[] values, IntSupplier selected, IntConsumer save) {
        RadioGroup options = new RadioGroup(this);
        options.setOrientation(RadioGroup.VERTICAL);
        for (String value : values) {
            RadioButton option = (RadioButton) getLayoutInflater().inflate(R.layout.settings_choice, options, false);
            option.setId(View.generateViewId());
            option.setText(value);
            options.addView(option);
        }
        options.check(options.getChildAt(selected.getAsInt()).getId());
        options.setOnCheckedChangeListener((group, checkedId) -> {
            int index = group.indexOfChild(group.findViewById(checkedId));
            if (index >= 0 && index != selected.getAsInt()) save.accept(index);
        });
        panel.addView(options);
    }

    private void showAbout(LinearLayout panel) {
        View card = getLayoutInflater().inflate(R.layout.settings_about, panel, false);
        panel.addView(card);
        Locale locale = Locale.forLanguageTag(getString(R.string.app_language_tag));
        String date = LocalDate.parse(getString(R.string.tv_version_date))
                .format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(locale));
        ((TextView) card.findViewById(R.id.about_version))
                .setText(getString(R.string.app_version, getString(R.string.tv_version_name), date));
        ((TextView) card.findViewById(R.id.about_author))
                .setText(getString(R.string.app_author, "Francesco Betti Sorbelli"));
        if (getResources().getBoolean(R.bool.check_for_release_updates)) {
            SettingRow updates = card.findViewById(R.id.about_updates);
            updates.setVisibility(View.VISIBLE);
            updates.onClick(() -> GitHubUpdates.checkManually(this));
        }
    }

    private void addCredits(LinearLayout panel) {
        LinearLayout links = (LinearLayout) getLayoutInflater().inflate(R.layout.settings_section, panel, false);
        links.setClipToOutline(true);
        panel.addView(links);
        addCredit(links, R.string.guide_credit, EpgRefresh.SOURCE);
        addCredit(links, R.string.font_credit, "https://github.com/googlefonts/roboto-classic");
    }

    private void addCredit(LinearLayout links, int title, String url) {
        links.addView(new SettingRow(this).setTitle(title).setUrl(url));
    }
}
