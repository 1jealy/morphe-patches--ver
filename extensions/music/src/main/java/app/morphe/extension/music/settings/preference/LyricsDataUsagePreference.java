/*
 * Copyright 2026 Morphe.
 * https://github.com/MorpheApp/morphe-patches
 *
 * Modified version: adds Japanese study tools to the lyrics. Not part of the original Morphe patches.
 *
 * See the included NOTICE file for GPLv3 Section 7 terms that apply to this code.
 */

package app.morphe.extension.music.settings.preference;

import static app.morphe.extension.shared.StringRef.str;

import android.content.Context;
import android.preference.Preference;
import android.preference.PreferenceManager;
import android.util.AttributeSet;

import java.util.Locale;

import app.morphe.extension.music.patches.lyrics.study.StudyConnection;

/** Shows how much data the whole app and the automatic lyrics lookup received. */
@SuppressWarnings({"unused", "deprecation"})
public class LyricsDataUsagePreference extends Preference {

    public LyricsDataUsagePreference(Context context, AttributeSet attrs, int defStyleAttr, int defStyleRes) {
        super(context, attrs, defStyleAttr, defStyleRes);
        init();
    }

    public LyricsDataUsagePreference(Context context, AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        init();
    }

    public LyricsDataUsagePreference(Context context, AttributeSet attrs) {
        super(context, attrs);
        init();
    }

    public LyricsDataUsagePreference(Context context) {
        super(context);
        init();
    }

    private void init() {
        setPersistent(false);
        setSelectable(true);
        refreshSummary();
    }

    @Override
    protected void onAttachedToHierarchy(PreferenceManager preferenceManager) {
        super.onAttachedToHierarchy(preferenceManager);
        refreshSummary();
    }

    /** A tap counts again. */
    @Override
    protected void onClick() {
        refreshSummary();
    }

    private void refreshSummary() {
        final long app = StudyConnection.appBytes();
        setSummary(str("morphe_music_lyrics_data_usage_summary", app < 0 ? "?" : megabytes(app),
                megabytes(StudyConnection.lookupBytes()), megabytes(StudyConnection.mobileLookupBytes())));
    }

    private static String megabytes(long bytes) {
        return String.format(Locale.getDefault(), "%.1f", bytes / 1_000_000d);
    }
}
