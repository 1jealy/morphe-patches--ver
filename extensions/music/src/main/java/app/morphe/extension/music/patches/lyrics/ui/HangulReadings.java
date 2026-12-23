/*
 * Copyright 2026 Morphe.
 * https://github.com/MorpheApp/morphe-patches
 *
 * Modified version: adds Hangul readings of Japanese lyrics. Not part of the original Morphe patches.
 *
 * See the included NOTICE file for GPLv3 Section 7 terms that apply to this code.
 */

package app.morphe.extension.music.patches.lyrics.ui;

import androidx.annotation.Nullable;

import java.util.ArrayList;
import java.util.List;

import app.morphe.extension.music.patches.lyrics.LyricsManager;
import app.morphe.extension.music.patches.lyrics.model.Lyrics;
import app.morphe.extension.music.patches.lyrics.model.LyricsLine;
import app.morphe.extension.music.patches.lyrics.romanizers.HangulPronunciation;
import app.morphe.extension.music.patches.lyrics.romanizers.ScriptDetector;

/** Rewrites the finished Latin readings of Japanese lines in Hangul, and moves their word timings along. */
final class HangulReadings {

    /** The last lyrics asked about, as every line of a song asks the same question. */
    @Nullable
    private static volatile SongScript lastSong;

    private record SongScript(Lyrics lyrics, boolean japanese) {
    }

    private HangulReadings() {
    }

    static boolean appliesTo(LyricsLine line) {
        if (!HangulPronunciation.isEnabled()) {
            return false;
        }
        final String text = line.text();
        if (ScriptDetector.containsKana(text)) {
            return true;
        }
        // A line of only kanji could as well be Chinese, so the rest of the song decides.
        return ScriptDetector.contains(text, Character.UnicodeScript.HAN)
                && isJapanese(LyricsManager.getInstance().getCurrentLyrics());
    }

    static boolean isJapanese(@Nullable Lyrics lyrics) {
        if (lyrics == null || lyrics.lines() == null) {
            return false;
        }
        final SongScript cached = lastSong;
        if (cached != null && cached.lyrics() == lyrics) {
            return cached.japanese();
        }
        boolean japanese = false;
        for (LyricsLine line : lyrics.lines()) {
            if (ScriptDetector.containsKana(line.text())) {
                japanese = true;
                break;
            }
        }
        lastSong = new SongScript(lyrics, japanese);
        return japanese;
    }

    static String convert(String reading, LyricsLine line) {
        return HangulPronunciation.fromRomaji(reading, line.text());
    }

    /** @param wholeLine The reading of the line as a whole, which knows where its words end. */
    static LyricsReadingCalc.Reading convert(LyricsReadingCalc.Reading reading, LyricsLine line,
                                             @Nullable String wholeLine) {
        if (reading.text() == null) {
            return reading;
        }
        final String latin = HangulPronunciation.joinSyllables(reading.text(), wholeLine);
        final HangulPronunciation.Converted converted =
                HangulPronunciation.convert(latin, line.text());
        final List<WordTiming> spans = reading.spans();
        if (spans == null) {
            return new LyricsReadingCalc.Reading(converted.text(), null);
        }
        final List<WordTiming> moved = new ArrayList<>(spans.size());
        for (WordTiming span : spans) {
            final int start = converted.offsets()[clamp(span.start(), latin.length())];
            final int end = converted.offsets()[clamp(span.end(), latin.length())];
            if (end > start) {
                moved.add(new WordTiming(start, end, span.startMs(), span.endMs(), span.romaji(),
                        span.hasTrailingSpace(), span.ruby(), span.averaged(), span.wordGroup()));
            } else {
                extendLast(moved, span.endMs());
            }
        }
        return new LyricsReadingCalc.Reading(converted.text(), moved);
    }

    /**
     * Rewrites the readings drawn under each syllable. An ん or a small っ closes the syllable
     * before it, so that one takes it over and the kana itself is left without a reading.
     */
    static List<WordTiming> convertSyllables(List<WordTiming> timings) {
        final List<WordTiming> out = new ArrayList<>(timings);
        int at = 0;
        while (at < timings.size()) {
            final List<String> pieces = new ArrayList<>();
            int end = at;
            while (end < timings.size()) {
                final String piece = timings.get(end).romaji();
                if (piece == null || end > at && timings.get(end).start() != timings.get(end - 1).end()) {
                    break;
                }
                pieces.add(piece.trim());
                end++;
                if (piece.endsWith(" ")) {
                    break;
                }
            }
            if (pieces.isEmpty()) {
                at++;
                continue;
            }
            final String[] hangul = HangulPronunciation.convertPieces(pieces);
            for (int i = 0; i < hangul.length; i++) {
                final WordTiming timing = timings.get(at + i);
                final boolean space = timing.romaji() != null && timing.romaji().endsWith(" ");
                out.set(at + i, new WordTiming(timing.start(), timing.end(), timing.startMs(), timing.endMs(),
                        hangul[i].isEmpty() ? null : hangul[i] + (space ? " " : ""),
                        timing.hasTrailingSpace(), timing.ruby(), timing.averaged(), timing.wordGroup()));
            }
            at = end;
        }
        return out;
    }

    private static void extendLast(List<WordTiming> spans, long endMs) {
        if (spans.isEmpty()) {
            return;
        }
        final WordTiming last = spans.get(spans.size() - 1);
        if (endMs > last.endMs()) {
            spans.set(spans.size() - 1, new WordTiming(last.start(), last.end(), last.startMs(), endMs,
                    last.romaji(), last.hasTrailingSpace(), last.ruby(), last.averaged(), last.wordGroup()));
        }
    }

    private static int clamp(int offset, int length) {
        return Math.max(0, Math.min(offset, length));
    }
}
