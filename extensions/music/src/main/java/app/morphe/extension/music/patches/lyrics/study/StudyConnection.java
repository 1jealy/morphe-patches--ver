/*
 * Copyright 2026 Morphe.
 * https://github.com/MorpheApp/morphe-patches
 *
 * Modified version: adds Japanese study tools to the lyrics. Not part of the original Morphe patches.
 *
 * See the included NOTICE file for GPLv3 Section 7 terms that apply to this code.
 */

package app.morphe.extension.music.patches.lyrics.study;

import android.content.Context;
import android.content.SharedPreferences;
import android.net.TrafficStats;
import android.os.Process;

import androidx.annotation.Nullable;

import app.morphe.extension.music.patches.DataSaverPatch;
import app.morphe.extension.shared.Utils;
import app.morphe.extension.shared.requests.MeteredConnection;

/**
 * Keeps the automatic lookup of pages from using up mobile data. Pages of a wiki can be larger than
 * the song that is playing, so there is a limit for each song and for each day.
 */
public final class StudyConnection {

    static final long MOBILE_SONG_BYTES = 500_000;
    /** About five seconds of a connection of 400 kbps. */
    static final long SLOW_SONG_BYTES = 250_000;
    static final long MOBILE_DAY_BYTES = 10_000_000;
    static final long WIFI_SONG_BYTES = 3_000_000;

    private static final String PREFERENCES_NAME = "morphe_lyrics_web_data";
    private static final String DAY = "day";
    private static final String DAY_BYTES = "day_mobile_bytes";
    private static final String TOTAL = "total_bytes";
    private static final String TOTAL_MOBILE = "total_mobile_bytes";

    /** What one lookup may still receive. Only used on the thread of the lookup. */
    static final class Allowance {

        final boolean mobile;
        private long left;
        private long received;
        private boolean limited;

        Allowance(boolean mobile, long usedToday) {
            this(mobile, usedToday, false);
        }

        /** @param saving Whether the connection is slow, and needed for the song. */
        Allowance(boolean mobile, long usedToday, boolean saving) {
            this.mobile = mobile;
            final long song = saving ? SLOW_SONG_BYTES : mobile ? MOBILE_SONG_BYTES : WIFI_SONG_BYTES;
            left = mobile ? Math.max(0, Math.min(song, MOBILE_DAY_BYTES - usedToday)) : song;
        }

        boolean isUsedUp() {
            limited |= left <= 0;
            return left <= 0;
        }

        /** @param bytes The size of a page that is about to be received, or -1 if the site does not say. */
        boolean fits(long bytes) {
            limited |= bytes > left;
            return bytes <= left;
        }

        /** Whether anything was left out. */
        boolean wasLimited() {
            return limited;
        }

        void received(int bytes) {
            left -= bytes;
            received += bytes;
        }

        long received() {
            return received;
        }
    }

    private StudyConnection() {
    }

    /** Whether the connection is one that data is paid for, such as the mobile network or a hotspot. */
    public static boolean isMetered() {
        return MeteredConnection.isMetered();
    }

    static Allowance allowance() {
        final SharedPreferences preferences = preferences();
        return new Allowance(isMetered(), preferences == null || preferences.getLong(DAY, 0) != ReviewSchedule.today()
                ? 0 : preferences.getLong(DAY_BYTES, 0), DataSaverPatch.isActive());
    }

    /** Adds what a lookup received to the counts. */
    static synchronized void save(Allowance allowance) {
        final SharedPreferences preferences = preferences();
        final long bytes = allowance.received();
        if (preferences == null || bytes == 0) {
            return;
        }
        final SharedPreferences.Editor editor = preferences.edit();
        editor.putLong(TOTAL, preferences.getLong(TOTAL, 0) + bytes);
        if (allowance.mobile) {
            final long today = ReviewSchedule.today();
            final long before = preferences.getLong(DAY, 0) == today ? preferences.getLong(DAY_BYTES, 0) : 0;
            editor.putLong(TOTAL_MOBILE, preferences.getLong(TOTAL_MOBILE, 0) + bytes)
                    .putLong(DAY, today).putLong(DAY_BYTES, before + bytes);
        }
        editor.apply();
    }

    /** What the lookups received since the app was installed. */
    public static long lookupBytes() {
        final SharedPreferences preferences = preferences();
        return preferences == null ? 0 : preferences.getLong(TOTAL, 0);
    }

    public static long mobileLookupBytes() {
        final SharedPreferences preferences = preferences();
        return preferences == null ? 0 : preferences.getLong(TOTAL_MOBILE, 0);
    }

    /** What the whole app received since the phone was started, music included. -1 if not counted. */
    public static long appBytes() {
        return TrafficStats.getUidRxBytes(Process.myUid());
    }

    @Nullable
    private static SharedPreferences preferences() {
        final Context context = Utils.getContext();
        return context == null ? null : context.getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE);
    }
}
