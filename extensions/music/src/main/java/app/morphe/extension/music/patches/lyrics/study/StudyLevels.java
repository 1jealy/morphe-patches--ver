/*
 * Copyright 2026 Morphe.
 * https://github.com/MorpheApp/morphe-patches
 *
 * Modified version: adds Japanese study tools to the lyrics. Not part of the original Morphe patches.
 *
 * See the included NOTICE file for GPLv3 Section 7 terms that apply to this code.
 */

package app.morphe.extension.music.patches.lyrics.study;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

/** The words and kanji of each JLPT level. docs/japanese-study-data/levels.py writes the file. */
final class StudyLevels {

    private static final int LEVELS = 5;

    private final int[][] words = new int[LEVELS + 1][];
    private final String[] kanji = new String[LEVELS + 1];

    StudyLevels(byte[] data) throws IOException {
        if (data.length < 4 || !"MJL1".equals(new String(data, 0, 4, StandardCharsets.US_ASCII))) {
            throw new IOException("Not a list of levels");
        }
        try {
            int at = 4;
            for (int level = LEVELS; level > 0; level--) {
                words[level] = new int[number(data, at, 2)];
                at += 2;
                for (int i = 0; i < words[level].length; i++, at += 3) {
                    words[level][i] = number(data, at, 3);
                }
                final int length = number(data, at, 2);
                kanji[level] = new String(data, at + 2, length, StandardCharsets.UTF_8);
                at += 2 + length;
            }
        } catch (IndexOutOfBoundsException ex) {
            throw new IOException("The list of levels is cut short", ex);
        }
    }

    private static int number(byte[] data, int at, int bytes) {
        int value = 0;
        for (int i = 0; i < bytes; i++) {
            value = value << 8 | data[at + i] & 0xFF;
        }
        return value;
    }

    /** The numbers of the words in the dictionary, those that are used the most first. */
    int[] words(int level) {
        return words[level];
    }

    String kanji(int level) {
        return kanji[level];
    }
}
