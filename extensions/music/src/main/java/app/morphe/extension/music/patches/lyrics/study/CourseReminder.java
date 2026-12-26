/*
 * Copyright 2026 Morphe.
 * https://github.com/MorpheApp/morphe-patches
 *
 * Modified version: adds Japanese study tools to the lyrics. Not part of the original Morphe patches.
 *
 * See the included NOTICE file for GPLv3 Section 7 terms that apply to this code.
 */

package app.morphe.extension.music.patches.lyrics.study;

import static app.morphe.extension.shared.StringRef.str;

import android.app.Activity;
import android.app.AlarmManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;

import java.util.Calendar;

import app.morphe.extension.music.settings.Settings;
import app.morphe.extension.shared.Logger;
import app.morphe.extension.shared.ResourceUtils;
import app.morphe.extension.shared.Utils;
import app.morphe.extension.shared.settings.Setting;

/**
 * One notification a day, and only if no card of the course was answered on that day. The alarm is an
 * inexact one, which needs no permission and lets the phone sleep.
 */
public final class CourseReminder extends BroadcastReceiver {

    private static final String ACTION_REMIND = "app.morphe.extension.music.COURSE_REMINDER";
    private static final String CHANNEL_ID = "morphe_course_reminder";
    private static final int NOTIFICATION_ID = 0x6D63_7264; // "mcrd"
    private static final int OFF = -1;

    /** Preferences only keep a weak reference to it. */
    private static final SharedPreferences.OnSharedPreferenceChangeListener SETTINGS_LISTENER =
            (preferences, key) -> {
                if (Settings.LYRICS_COURSE_REMINDER.key.equals(key) || Settings.LYRICS_COURSE_CARD.key.equals(key)
                        || Settings.LYRICS_ENABLED.key.equals(key)) {
                    final Context context = Utils.getContext();
                    schedule(context);
                    if (Settings.LYRICS_COURSE_REMINDER.key.equals(key) && isOn() && !isAllowed(context)) {
                        Utils.showToastLong(str("morphe_music_lyrics_course_reminder_blocked"));
                    }
                }
            };
    private static boolean listening;

    /**
     * Injection point.
     */
    public static void onActivityCreate(Activity activity) {
        try {
            if (!listening) {
                listening = true;
                Setting.preferences.preferences.registerOnSharedPreferenceChangeListener(SETTINGS_LISTENER);
            }
            schedule(activity.getApplicationContext());
        } catch (Exception ex) {
            Logger.printException(() -> "Could not set up the reminder of the course", ex);
        }
    }

    @Override
    public void onReceive(Context context, Intent intent) {
        try {
            // The app may have been started only for this.
            if (!Utils.isContextSet()) {
                Utils.setContext(context.getApplicationContext());
            }
            // The phone forgets its alarms when it restarts, and the other actions are for that.
            if (ACTION_REMIND.equals(intent.getAction()) && shouldRemind(Calendar.getInstance())) {
                show(context);
            }
            schedule(context);
        } catch (Exception ex) {
            Logger.printException(() -> "Could not remind of the course", ex);
        }
    }

    /** The hour of the day, or {@link #OFF}. */
    private static int hour() {
        try {
            final int hour = Integer.parseInt(Settings.LYRICS_COURSE_REMINDER.get());
            return hour >= 0 && hour < 24 ? hour : OFF;
        } catch (NumberFormatException ex) {
            return OFF;
        }
    }

    public static boolean isOn() {
        return hour() != OFF && Settings.LYRICS_ENABLED.get() && Settings.LYRICS_COURSE_CARD.get();
    }

    /** Whether the phone lets the app show notifications of this kind. */
    public static boolean isAllowed(Context context) {
        final NotificationManager manager = context.getSystemService(NotificationManager.class);
        if (manager == null || !manager.areNotificationsEnabled()) {
            return false;
        }
        final NotificationChannel channel = manager.getNotificationChannel(CHANNEL_ID);
        return channel == null || channel.getImportance() != NotificationManager.IMPORTANCE_NONE;
    }

    /** Nobody is reminded of a course they never began, or at night because the alarm came late. */
    static boolean shouldRemind(Calendar now) {
        return isOn() && now.get(Calendar.HOUR_OF_DAY) >= hour()
                && CourseProgress.isStarted() && !CourseProgress.answeredOn(ReviewSchedule.today());
    }

    /** The next time it is this hour where the user is. */
    static long nextTime(Calendar now, int hour) {
        final Calendar next = (Calendar) now.clone();
        next.set(Calendar.HOUR_OF_DAY, hour);
        next.set(Calendar.MINUTE, 0);
        next.set(Calendar.SECOND, 0);
        next.set(Calendar.MILLISECOND, 0);
        if (!next.after(now)) {
            next.add(Calendar.DAY_OF_MONTH, 1);
        }
        return next.getTimeInMillis();
    }

    private static void schedule(Context context) {
        final AlarmManager alarms = context.getSystemService(AlarmManager.class);
        if (alarms == null) {
            return;
        }
        final PendingIntent alarm = PendingIntent.getBroadcast(context, NOTIFICATION_ID,
                new Intent(context, CourseReminder.class).setAction(ACTION_REMIND),
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        if (isOn()) {
            alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, nextTime(Calendar.getInstance(), hour()), alarm);
        } else {
            alarms.cancel(alarm);
        }
    }

    private static void show(Context context) {
        final NotificationManager manager = context.getSystemService(NotificationManager.class);
        final Intent open = context.getPackageManager().getLaunchIntentForPackage(context.getPackageName());
        if (manager == null || open == null) {
            return;
        }
        manager.createNotificationChannel(new NotificationChannel(CHANNEL_ID,
                str("morphe_music_lyrics_course_reminder_title"), NotificationManager.IMPORTANCE_DEFAULT));
        final int waiting = Course.waitingReviews();
        final int icon = ResourceUtils.getDrawableIdentifier("morphe_lyrics_study");
        manager.notify(NOTIFICATION_ID, new Notification.Builder(context, CHANNEL_ID)
                .setSmallIcon(icon == 0 ? android.R.drawable.ic_popup_reminder : icon)
                .setContentTitle(str("morphe_music_lyrics_course_reminder_notif_title"))
                .setContentText(waiting == 0 ? str("morphe_music_lyrics_course_reminder_notif_new")
                        : str("morphe_music_lyrics_course_reminder_notif_reviews", waiting))
                .setContentIntent(PendingIntent.getActivity(context, NOTIFICATION_ID, open,
                        PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE))
                .setAutoCancel(true)
                .build());
    }

    /** Once a card was answered there is nothing left to remind of. */
    public static void dismiss() {
        final NotificationManager manager = Utils.getContext().getSystemService(NotificationManager.class);
        if (manager != null) {
            manager.cancel(NOTIFICATION_ID);
        }
    }
}
