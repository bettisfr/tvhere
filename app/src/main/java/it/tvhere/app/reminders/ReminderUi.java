package it.tvhere.app.reminders;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.Context;
import it.tvhere.app.ui.SettingRow;
import android.net.Uri;
import android.os.Build;
import android.provider.Settings;
import android.view.View;
import android.widget.*;
import java.util.List;

import it.tvhere.app.R;
import it.tvhere.app.epg.Program;
import it.tvhere.app.ui.Times;

public final class ReminderUi {
    private static final int[] MINUTES = {5, 10, 15, 30};
    public static final int REQUEST = 742;
    private ReminderUi() {}

    public static boolean active(Context c) {
        return c.getSharedPreferences("alerts", 0).getBoolean("enabled", true);
    }

    public static int advance(Context c) {
        return c.getSharedPreferences("alerts", 0).getInt("advance", 1);
    }

    public static String[] choices(Context c) {
        String[] result = new String[MINUTES.length];
        for (int i = 0; i < result.length; i++) result[i] = c.getString(R.string.minutes_before, MINUTES[i]);
        return result;
    }

    public static void addButton(Activity a, LinearLayout body, Program p, String channel) {
        if (p.start() <= System.currentTimeMillis() / 1000) return;
        TextView button = new TextView(a, null, 0, R.style.TvText_OutlinedButton);
        button.setCompoundDrawablesRelativeWithIntrinsicBounds(R.drawable.ic_tab_reminders, 0, 0, 0);
        button.setCompoundDrawableTintList(a.getColorStateList(R.color.tv_accent));
        float density = a.getResources().getDisplayMetrics().density;
        button.setCompoundDrawablePadding(Math.round(6 * density));
        button.setFocusable(true);
        LinearLayout.LayoutParams size = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        size.topMargin = Math.round(8 * density);
        size.bottomMargin = Math.round(6 * density);
        body.addView(button, size);
        bind(a, button, p, channel);
    }

    private static void bind(Activity a, TextView button, Program p, String channel) {
        Reminder match = null;
        for (Reminder r : ReminderReceiver.all(a)) {
            if (r.country().equals(it.tvhere.app.epg.GuideCountry.selected(a)) && r.channel().equals(channel) && Reminder.normalized(p.title()).equals(Reminder.normalized(r.title()))
                    && (r.series() ? p.start() >= r.start() : r.start() == p.start())) {
                match = r;
                break;
            }
        }
        Reminder old = match;
        button.setText(old == null ? R.string.remind : R.string.edit_reminder);
        button.setOnClickListener(v -> edit(a, old, new Reminder(channel, p.channelId(), p.title(),
                p.start(), MINUTES[advance(a)], false, 0, it.tvhere.app.epg.GuideCountry.selected(a)), () -> bind(a, button, p, channel)));
    }

    private static void edit(Activity a, Reminder old, Reminder selected, Runnable redraw) {
        Reminder initial = old == null ? selected : old;
        LinearLayout form = new LinearLayout(a);
        form.setOrientation(LinearLayout.VERTICAL);
        int inset = Math.round(20 * a.getResources().getDisplayMetrics().density);
        form.setPadding(inset, 0, inset, 0);
        RadioGroup options = new RadioGroup(a);
        form.addView(options);
        for (int minutes : MINUTES) {
            RadioButton radio = new RadioButton(a);
            radio.setId(View.generateViewId());
            radio.setText(a.getString(R.string.minutes_before, minutes));
            options.addView(radio);
            if (initial.minutes() == minutes) options.check(radio.getId());
        }
        CheckBox series = new CheckBox(a);
        series.setText(a.getString(R.string.every_episode, initial.channel()));
        series.setChecked(initial.series());
        form.addView(series);
        if (selected == null && initial.series()) series.setEnabled(false);
        TextView hint = new TextView(a);
        hint.setText(R.string.series_hint);
        form.addView(hint);
        AlertDialog.Builder dialog = new AlertDialog.Builder(a).setTitle(initial.title()).setView(form)
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(R.string.reminder_save, (d, which) -> {
                    RadioButton radio = options.findViewById(options.getCheckedRadioButtonId());
                    int minutes = MINUTES[options.indexOfChild(radio)];
                    Reminder base = series.isChecked() || selected == null ? initial : selected;
                    long now = System.currentTimeMillis() / 1000;
                    if (!series.isChecked() && base.start() <= now) {
                        Toast.makeText(a, R.string.already_started, Toast.LENGTH_SHORT).show();
                        return;
                    }
                    Reminder rule = new Reminder(base.channel(), base.guideId(), base.title(), base.start(),
                            minutes, series.isChecked(), base.sent(), base.country());
                    ReminderReceiver.change(a, old, rule);
                    redraw.run();
                    if (!active(a)) {
                        Toast.makeText(a, R.string.paused, Toast.LENGTH_LONG).show();
                    } else if (!ReminderReceiver.enabled(a)) {
                        if (Build.VERSION.SDK_INT >= 33 && a.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS)
                                != android.content.pm.PackageManager.PERMISSION_GRANTED) {
                            a.requestPermissions(new String[]{android.Manifest.permission.POST_NOTIFICATIONS}, REQUEST);
                        } else blocked(a);
                    } else saved(a);
                });
        if (old != null) dialog.setNeutralButton(R.string.reminder_delete, (d, which) -> {
            ReminderReceiver.change(a, old, null);
            redraw.run();
        });
        dialog.show();
    }

    public static void saved(Activity a) {
        ReminderReceiver.refresh(a);
        Toast.makeText(a, ReminderReceiver.precise(a) ? R.string.reminder_saved : R.string.delay_warning,
                Toast.LENGTH_LONG).show();
    }

    public static void notificationSettings(Activity a) {
        a.startActivity(new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                .putExtra(Settings.EXTRA_APP_PACKAGE, a.getPackageName()));
    }

    public static void blocked(Activity a) {
        new AlertDialog.Builder(a).setTitle(R.string.reminders).setMessage(R.string.notifications_off)
                .setPositiveButton(R.string.settings, (d, which) -> notificationSettings(a))
                .setNegativeButton(android.R.string.cancel, null).show();
    }

    public static void list(Activity a, LinearLayout panel) {
        panel.removeAllViews();
        TextView heading = new TextView(a, null, 0, R.style.TvText_SheetTitle);
        heading.setText(R.string.reminders);
        panel.addView(heading);
        if (!active(a) || !ReminderReceiver.enabled(a)) {
            SettingRow status = new SettingRow(a).setTitle(active(a) ? R.string.notifications_off : R.string.paused);
            status.showArrow(true).onClick(() -> {
                if (active(a)) notificationSettings(a);
                else a.findViewById(R.id.open_settings).performClick();
            });
            panel.addView(status);
        }
        List<Reminder> rules = ReminderReceiver.all(a);
        if (rules.isEmpty()) {
            TextView empty = new TextView(a, null, 0, R.style.TvText_Body_Muted);
            empty.setText(R.string.no_reminders);
            panel.addView(empty);
        }
        Times times = new Times(a);
        for (boolean series : new boolean[]{false, true}) {
            boolean first = true;
            for (Reminder rule : rules) {
                if (rule.series() != series) continue;
                if (first) {
                    TextView label = new TextView(a, null, 0, R.style.SettingsText_SectionTitle);
                    label.setText(series ? R.string.repeating : R.string.upcoming_alerts);
                    panel.addView(label);
                    first = false;
                }
                panel.addView(reminderCard(a, panel, rule, times));
            }
        }
    }

    private static View reminderCard(Activity a, LinearLayout panel, Reminder rule, Times times) {
        View card = a.getLayoutInflater().inflate(R.layout.reminder_card, panel, false);
        ((TextView) card.findViewById(R.id.reminder_title)).setText(rule.title());
        String date = rule.series() ? rule.channel() : rule.channel() + " · " + times.day(rule.start())
                + ", " + times.clock(rule.start());
        ((TextView) card.findViewById(R.id.reminder_date)).setText(date);
        ((TextView) card.findViewById(R.id.reminder_lead)).setText(
                a.getString(R.string.minutes_before, rule.minutes()));
        card.setOnClickListener(v -> edit(a, rule, null, () -> list(a, panel)));
        return card;
    }
}
