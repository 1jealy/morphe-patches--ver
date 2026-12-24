/*
 * Copyright 2026 Morphe.
 * https://github.com/MorpheApp/morphe-patches
 *
 * Modified version: adds the data saver. Not part of the original Morphe patches.
 *
 * See the included NOTICE file for GPLv3 Section 7 terms that apply to this code.
 */

package app.morphe.extension.music.patches;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;

import app.morphe.extension.music.patches.DataSaverPatch.AudioQuality;
import app.morphe.extension.music.patches.PlaybackTraffic.QuietCheck;
import app.morphe.extension.shared.patches.VideoFormat.FormatInterface;

public class DataSaverPatchTest {

    private record Format(String mimeType, int itag) implements FormatInterface {
        @Override
        public String patch_getMimeType() {
            return mimeType;
        }

        @Override
        public int patch_getWidth() {
            return 0;
        }

        @Override
        public int patch_getHeight() {
            return 0;
        }

        @Override
        public int patch_getItag() {
            return itag;
        }
    }

    private static List<FormatInterface> formats(int... audioItags) {
        final List<FormatInterface> formats = new ArrayList<>();
        formats.add(new Format("video/webm; codecs=\"vp9\"", 243));
        formats.add(new Format(null, 0));
        for (int itag : audioItags) {
            formats.add(new Format(itag == 139 || itag == 140 || itag == 141
                    ? "audio/mp4; codecs=\"mp4a.40.2\"" : "audio/webm; codecs=\"opus\"", itag));
        }
        return formats;
    }

    private static List<Integer> limited(AudioQuality quality, int... audioItags) {
        return DataSaverPatch.limitAudioQuality(formats(audioItags), quality).stream()
                .map(FormatInterface::patch_getItag).collect(Collectors.toList());
    }

    @Test
    public void onlyLargerAudioIsLeftOut() {
        assertEquals(List.of(243, 0, 139, 249, 250),
                limited(AudioQuality.LOW, 139, 140, 141, 249, 250, 251, 774));
        assertEquals(List.of(243, 0, 139, 140, 249, 250, 251),
                limited(AudioQuality.NORMAL, 139, 140, 141, 249, 250, 251, 774));
    }

    @Test
    public void allIsKeptWithoutASmallerOne() {
        // Leaving them out would leave a video without sound, or one of a much lower quality than chosen.
        List<FormatInterface> onlyLarge = formats(140, 251);
        assertSame(onlyLarge, DataSaverPatch.limitAudioQuality(onlyLarge, AudioQuality.LOW));
        List<FormatInterface> noNormal = formats(141, 249, 774);
        assertSame(noNormal, DataSaverPatch.limitAudioQuality(noNormal, AudioQuality.NORMAL));
        List<FormatInterface> any = formats(139, 774);
        assertSame(any, DataSaverPatch.limitAudioQuality(any, AudioQuality.APP));
    }

    @Test
    public void interfaceDoesNotStandStillForDislikes() {
        assertEquals(0, DataSaverPatch.dislikesWait(4000, true, true));
        assertEquals(700, DataSaverPatch.dislikesWait(4000, true, false));
        assertEquals(250, DataSaverPatch.dislikesWait(4000, false, true));
        assertEquals(4000, DataSaverPatch.dislikesWait(4000, false, false));
    }

    @Test
    public void nothingChangesWithoutThePatch() {
        assertFalse(DataSaverPatch.isActive());
        assertEquals(1, DataSaverPatch.lyricsTimeFactor());
        assertEquals(0, DataSaverPatch.lyricsRequestsAtOnce());
        assertEquals(5000, DataSaverPatch.timeout(5000));
        assertEquals(-2, DataSaverPatch.automaticVideoResolution(-2));
        assertTrue(DataSaverPatch.awaitSongStart(() -> true));
        assertTrue(DataSaverPatch.awaitFreeConnection("test", 0, () -> true));
    }

    @Test
    public void connectionIsQuietOnceTheSongIsReceived() {
        final QuietCheck check = new QuietCheck();
        assertFalse("nothing to compare to", check.isQuiet(1_000_000, 0));
        // 400 kbps.
        assertFalse(check.isQuiet(1_060_000, 1200));
        assertFalse(check.isQuiet(1_120_000, 2400));
        // A break between two parts of the song.
        assertFalse(check.isQuiet(1_121_000, 3600));
        assertFalse(check.isQuiet(1_170_000, 4800));
        // All of it is there, and only small answers still come.
        assertFalse(check.isQuiet(1_172_000, 6000));
        assertTrue(check.isQuiet(1_175_000, 7200));
        assertFalse(check.isQuiet(1_235_000, 8400));
    }

    @Test
    public void connectionWithoutCountsIsNotWaitedFor() {
        assertTrue(new QuietCheck().isQuiet(-1, 0));
    }

    @Test
    public void waitForTheStartEndsWhenCancelled() {
        assertFalse(PlaybackTraffic.awaitStart(10_000, 20_000, () -> true));
        assertTrue(PlaybackTraffic.awaitStart(0, 20_000, () -> false));
    }
}
