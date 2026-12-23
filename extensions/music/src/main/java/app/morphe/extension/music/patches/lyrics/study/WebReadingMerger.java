/*
 * Copyright 2026 Morphe.
 * https://github.com/MorpheApp/morphe-patches
 *
 * Modified version: imports translations and readings from web pages. Not part of the original Morphe patches.
 *
 * See the included NOTICE file for GPLv3 Section 7 terms that apply to this code.
 */

package app.morphe.extension.music.patches.lyrics.study;

import app.morphe.extension.music.patches.lyrics.romanizers.HangulPronunciation;

/**
 * Corrects the reading of a line with one a person wrote. A Korean spelling cannot tell か from が,
 * so a word the two agree on keeps the dictionary's reading, and only a different word is replaced.
 */
public final class WebReadingMerger {

    /** A line further off than this belongs to other lyrics. Low, as a misread line is what is corrected. */
    private static final double MIN_SIMILARITY = 0.4;
    /** Cost up to which a word is the same word in another spelling. */
    private static final double SAME_WORD_COST = 0.35;

    private WebReadingMerger() {
    }

    /**
     * @param imported The reading in Hangul.
     * @param local    The reading in Hepburn with its words apart. Empty if there is none.
     * @return The reading in Hepburn.
     */
    public static String merge(String imported, String local) {
        final String text = HangulPhonetics.writeHeldVowels(imported);
        final String written = HangulPhonetics.syllables(text);
        final String[] words = local.trim().split("\\s+");
        final StringBuilder spoken = new StringBuilder();
        final int[] ends = new int[words.length];
        for (int i = 0; i < words.length; i++) {
            spoken.append(HangulPhonetics.syllables(HangulPronunciation.fromRomaji(words[i], null)));
            ends[i] = spoken.length();
        }
        if (spoken.length() == 0) {
            return HangulPhonetics.toRomaji(text).trim();
        }
        if (written.isEmpty() || HangulPhonetics.similarity(written, spoken.toString()) < MIN_SIMILARITY) {
            return local;
        }

        final double[][] costs = HangulPhonetics.align(written, spoken.toString());
        final int[] offsets = HangulPhonetics.offsetsInFirst(written, spoken.toString(), costs);
        final StringBuilder out = new StringBuilder();
        int start = 0;
        int replacedFrom = -1;
        for (int i = 0; i < words.length; i++) {
            final int end = ends[i];
            final int from = offsets[start];
            final int to = offsets[end];
            final boolean same = end == start || to == from
                    || costs[to][end] - costs[from][start] <= SAME_WORD_COST;
            if (!same && replacedFrom < 0) {
                replacedFrom = from;
            }
            // Words replaced in a row are taken over together, as the two rarely break at the same places.
            if (replacedFrom >= 0 && (same || i == words.length - 1)) {
                append(out, HangulPhonetics.toRomaji(slice(text, replacedFrom, same ? from : to)));
                replacedFrom = -1;
            }
            if (same) {
                append(out, words[i]);
            }
            start = end;
        }
        return out.toString();
    }

    private static void append(StringBuilder out, String word) {
        if (out.length() > 0 && !word.isEmpty()) {
            out.append(' ');
        }
        out.append(word);
    }

    /** The syllables from one count to another, with the spaces the text has between them. */
    private static String slice(String text, int from, int to) {
        final StringBuilder out = new StringBuilder();
        int count = 0;
        for (int i = 0; i < text.length() && count < to; i++) {
            final char c = text.charAt(i);
            if (HangulPhonetics.isSyllable(c)) {
                if (count++ >= from) {
                    out.append(c);
                }
            } else if (Character.isWhitespace(c) && count > from && count < to) {
                out.append(' ');
            }
        }
        return out.toString();
    }
}
