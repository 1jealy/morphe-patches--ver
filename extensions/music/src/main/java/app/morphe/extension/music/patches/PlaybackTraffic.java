/*
 * Copyright 2026 Morphe.
 * https://github.com/MorpheApp/morphe-patches
 *
 * Modified version: adds the data saver. Not part of the original Morphe patches.
 *
 * See the included NOTICE file for GPLv3 Section 7 terms that apply to this code.
 */

package app.morphe.extension.music.patches;

import android.media.session.PlaybackState;
import android.net.TrafficStats;
import android.os.Process;

import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

import app.morphe.extension.shared.Logger;

/**
 * Lets requests that nobody is waiting for start only while the music is not being received,
 * because on a slow connection both together make the music stop.
 */
final class PlaybackTraffic {

    /** Tells from the counts of received bytes whether the connection is idle. */
    static final class QuietCheck {

        /** Below a sixth of a connection of 400 kbps. */
        static final long QUIET_BYTES_PER_SECOND = 8_000;
        /** The music arrives in parts, with short breaks between the requests for them. */
        static final int QUIET_SAMPLES = 2;

        private long lastBytes = -1;
        private long lastMilliseconds;
        private int quietSamples;

        /**
         * @param receivedBytes What the app received so far, or a negative number if that is not counted.
         * @return Whether nothing much was received for a while.
         */
        boolean isQuiet(long receivedBytes, long milliseconds) {
            final long bytesBefore = lastBytes;
            final long elapsed = milliseconds - lastMilliseconds;
            lastBytes = receivedBytes;
            lastMilliseconds = milliseconds;
            if (receivedBytes < 0) {
                // Without a count only the state of the player is known.
                return true;
            }
            if (bytesBefore < 0 || elapsed <= 0) {
                return false;
            }
            final boolean quiet = (receivedBytes - bytesBefore) * 1000 / elapsed < QUIET_BYTES_PER_SECOND;
            quietSamples = quiet ? quietSamples + 1 : 0;
            return quietSamples >= QUIET_SAMPLES;
        }
    }

    /** Longer than the time that Android keeps a count of received bytes before it reads it again. */
    private static final long SAMPLE_MILLISECONDS = 1200;
    private static final long STATE_MILLISECONDS = 100;

    private static volatile int playbackState = PlaybackState.STATE_NONE;

    private PlaybackTraffic() {
    }

    static void onPlaybackState(int state) {
        playbackState = state;
    }

    static boolean isLoading(int state) {
        return state == PlaybackState.STATE_BUFFERING || state == PlaybackState.STATE_CONNECTING;
    }

    /**
     * Waits until the player no longer waits for the start of the song.
     *
     * @param minimum Songs that are skipped sooner are not worth a request.
     * @return False if it was cancelled.
     */
    static boolean awaitStart(long minimum, long maximum, BooleanSupplier isCancelled) {
        final long start = milliseconds();
        try {
            while (true) {
                if (isCancelled.getAsBoolean()) {
                    return false;
                }
                final long waited = milliseconds() - start;
                if (waited >= maximum || waited >= minimum && !isLoading(playbackState)) {
                    return true;
                }
                Thread.sleep(STATE_MILLISECONDS);
            }
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            return false;
        }
    }

    /**
     * Waits until the player has enough of the song that it stopped receiving more.
     *
     * @return False if that took longer than the maximum, or it was cancelled.
     */
    static boolean awaitQuiet(String name, long maximum, BooleanSupplier isCancelled) {
        final long start = milliseconds();
        final QuietCheck check = new QuietCheck();
        try {
            while (!isCancelled.getAsBoolean()) {
                final long now = milliseconds();
                final boolean quiet = check.isQuiet(TrafficStats.getUidRxBytes(Process.myUid()), now);
                if (quiet && !isLoading(playbackState)) {
                    Logger.printDebug(() -> "Data saver: " + name + " starts after " + (now - start) + "ms");
                    return true;
                }
                if (now - start >= maximum) {
                    Logger.printDebug(() -> "Data saver: no free time for " + name);
                    return false;
                }
                Thread.sleep(SAMPLE_MILLISECONDS);
            }
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
        }
        return false;
    }

    private static long milliseconds() {
        return TimeUnit.NANOSECONDS.toMillis(System.nanoTime());
    }
}
