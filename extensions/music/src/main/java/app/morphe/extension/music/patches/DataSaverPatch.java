/*
 * Copyright 2026 Morphe.
 * https://github.com/MorpheApp/morphe-patches
 *
 * Modified version: adds the data saver. Not part of the original Morphe patches.
 *
 * See the included NOTICE file for GPLv3 Section 7 terms that apply to this code.
 */

package app.morphe.extension.music.patches;

import androidx.annotation.Nullable;
import androidx.annotation.VisibleForTesting;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.function.BooleanSupplier;

import app.morphe.extension.music.settings.Settings;
import app.morphe.extension.shared.Logger;
import app.morphe.extension.shared.Utils;
import app.morphe.extension.shared.patches.OfflineVideoExporter;
import app.morphe.extension.shared.patches.VideoFormat.FormatInterface;
import app.morphe.extension.shared.requests.MeteredConnection;

/**
 * Keeps a slow connection, such as one of 400 kbps, free for the music.
 * <p>
 * The song is requested in a smaller quality, and everything the patches request besides it, such as
 * the lyrics, waits for the song and is requested piece by piece instead of all at once.
 */
@SuppressWarnings("unused")
public final class DataSaverPatch {

    public enum Mode {
        METERED,
        ALWAYS,
        OFF
    }

    public enum AudioQuality {
        /** About 50 to 70 kbps. */
        LOW(Set.of(139, 249, 250), Set.of(139, 249, 250)),
        /** About 130 kbps. */
        NORMAL(Set.of(140, 251), Set.of(139, 140, 249, 250, 251)),
        /** What the settings of the app say. */
        APP(Set.of(), Set.of());

        /** The formats of which one is needed to leave out the others. */
        final Set<Integer> neededItags;
        final Set<Integer> keptItags;

        AudioQuality(Set<Integer> neededItags, Set<Integer> keptItags) {
            this.neededItags = neededItags;
            this.keptItags = keptItags;
        }
    }

    /** Video of 360p already needs about the whole connection of 400 kbps. */
    private static final int VIDEO_RESOLUTION = 240;

    /** How much longer the lyrics may take, as they are requested one after the other. */
    private static final int SLOW_TIME_FACTOR = 3;
    /** How many places are asked for the lyrics at once. */
    private static final int SLOW_LYRICS_REQUESTS = 2;
    private static final int SLOW_TIMEOUT_MILLISECONDS = 12_000;

    private static final long LYRICS_MINIMUM_WAIT_MILLISECONDS = 700;
    private static final long LYRICS_MAXIMUM_WAIT_MILLISECONDS = 4_000;

    private static final long SLOW_DISLIKES_WAIT_MILLISECONDS = 700;
    private static final long MAIN_THREAD_DISLIKES_WAIT_MILLISECONDS = 250;

    @Nullable
    private static volatile Boolean activeForTest;

    private DataSaverPatch() {
    }

    /**
     * @return If this patch was included during patching.
     */
    @SuppressWarnings("SameReturnValue")
    public static boolean isPatchIncluded() {
        return false;  // Modified during patching.
    }

    @VisibleForTesting
    public static void setActiveForTest(@Nullable Boolean active) {
        activeForTest = active;
    }

    public static boolean isActive() {
        final Boolean test = activeForTest;
        if (test != null) {
            return test;
        }
        if (!isPatchIncluded()) {
            return false;
        }
        return switch (Settings.DATA_SAVER.get()) {
            case OFF -> false;
            case ALWAYS -> true;
            case METERED -> MeteredConnection.isMetered();
        };
    }

    /**
     * Injection point.
     * <p>
     * Leaves out the audio of a higher quality than the one of the settings, if there is any other.
     */
    public static List<FormatInterface> limitAudioQuality(String videoId, List<FormatInterface> adaptiveFormats) {
        try {
            final AudioQuality quality = Settings.DATA_SAVER_AUDIO_QUALITY.get();
            if (quality == AudioQuality.APP || !isActive()) {
                return adaptiveFormats;
            }
            final List<FormatInterface> limited = limitAudioQuality(adaptiveFormats, quality);
            // A saved song needs no connection, and only has the format it was saved in.
            if (limited.size() == adaptiveFormats.size() || OfflineVideoExporter.isExportable(videoId)) {
                return adaptiveFormats;
            }
            Logger.printDebug(() -> "Data saver: left out " + (adaptiveFormats.size() - limited.size())
                    + " audio formats of: " + videoId);
            return limited;
        } catch (Exception ex) {
            Logger.printException(() -> "limitAudioQuality failure", ex);
        }
        return adaptiveFormats;
    }

    static List<FormatInterface> limitAudioQuality(List<FormatInterface> formats, AudioQuality quality) {
        boolean hasNeeded = false;
        final List<FormatInterface> limited = new ArrayList<>(formats.size());
        for (FormatInterface format : formats) {
            final String mimeType = format.patch_getMimeType();
            final int itag = format.patch_getItag();
            if (mimeType == null || !mimeType.startsWith("audio") || quality.keptItags.contains(itag)) {
                limited.add(format);
                hasNeeded |= quality.neededItags.contains(itag);
            }
        }
        return hasNeeded ? limited : formats;
    }

    /**
     * @param automatic The value of the automatic quality.
     * @return The resolution of videos the user did not choose a quality for.
     */
    static int automaticVideoResolution(int automatic) {
        return isActive() ? VIDEO_RESOLUTION : automatic;
    }

    /** @param state State of {@link android.media.session.PlaybackState}. */
    public static void onPlaybackState(int state) {
        PlaybackTraffic.onPlaybackState(state);
    }

    /** By how much the time that the lyrics may take is multiplied. */
    public static int lyricsTimeFactor() {
        return isActive() ? SLOW_TIME_FACTOR : 1;
    }

    /** How many places may be asked for the lyrics at once, or 0 for all of them. */
    public static int lyricsRequestsAtOnce() {
        return isActive() ? SLOW_LYRICS_REQUESTS : 0;
    }

    public static int timeout(int milliseconds) {
        return isActive() ? Math.max(milliseconds, SLOW_TIMEOUT_MILLISECONDS) : milliseconds;
    }

    /**
     * Lets the song start before its lyrics are requested.
     *
     * @return False if it was cancelled.
     */
    public static boolean awaitSongStart(BooleanSupplier isCancelled) {
        return !isActive() || PlaybackTraffic.awaitStart(
                LYRICS_MINIMUM_WAIT_MILLISECONDS, LYRICS_MAXIMUM_WAIT_MILLISECONDS, isCancelled);
    }

    /**
     * Waits until the player has received enough of the song, for a request that nobody is waiting for.
     *
     * @param name What is requested, for the log.
     * @return False if the connection had no time for it, or it was cancelled.
     */
    public static boolean awaitFreeConnection(String name, long maximumMilliseconds, BooleanSupplier isCancelled) {
        return !isActive() || PlaybackTraffic.awaitQuiet(name, maximumMilliseconds, isCancelled);
    }

    /**
     * The interface stands still while it waits for the dislikes, which takes long on a slow connection.
     *
     * @param milliseconds How long it waits otherwise.
     */
    static long dislikesWait(long milliseconds) {
        return dislikesWait(milliseconds, isActive(), Utils.isCurrentlyOnMainThread());
    }

    static long dislikesWait(long milliseconds, boolean saving, boolean mainThread) {
        if (mainThread) {
            return saving ? 0 : Math.min(milliseconds, MAIN_THREAD_DISLIKES_WAIT_MILLISECONDS);
        }
        return saving ? Math.min(milliseconds, SLOW_DISLIKES_WAIT_MILLISECONDS) : milliseconds;
    }
}
