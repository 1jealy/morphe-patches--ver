/*
 * Copyright 2026 Morphe.
 * https://github.com/MorpheApp/morphe-patches
 *
 * Modified version: adds Japanese study tools to the lyrics. Not part of the original Morphe patches.
 *
 * See the included NOTICE file for GPLv3 Section 7 terms that apply to this code.
 */

package app.morphe.extension.music.patches.lyrics.storage;

import android.content.SharedPreferences;

import java.nio.charset.StandardCharsets;
import java.util.UUID;

/** Songs that no page has, so that they are not searched for again each time the app is opened. */
public final class WebLookupMisses {

    private static final String PREFERENCES_NAME = "morphe_lyrics_web_misses";

    private WebLookupMisses() {
    }

    public static boolean contains(String song) {
        final SharedPreferences preferences = TrackLruPrefs.open(PREFERENCES_NAME);
        return preferences != null && preferences.getLong(key(song), 0) > System.currentTimeMillis();
    }

    public static void put(String song, long durationMs) {
        final SharedPreferences preferences = TrackLruPrefs.open(PREFERENCES_NAME);
        if (preferences == null) {
            return;
        }
        final String key = key(song);
        final SharedPreferences.Editor editor = preferences.edit();
        editor.putLong(key, System.currentTimeMillis() + durationMs);
        TrackLruPrefs.updateOrder(preferences, editor, key, true);
        editor.apply();
    }

    /** Short, and says nothing about what was played. */
    private static String key(String song) {
        return UUID.nameUUIDFromBytes(song.getBytes(StandardCharsets.UTF_8)).toString();
    }
}
