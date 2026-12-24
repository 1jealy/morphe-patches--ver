/*
 * Copyright 2026 Morphe.
 * https://github.com/MorpheApp/morphe-patches
 *
 * Modified version: adds Japanese study tools to the lyrics. Not part of the original Morphe patches.
 *
 * See the included NOTICE file for GPLv3 Section 7 terms that apply to this code.
 */

package app.morphe.extension.music.patches.lyrics.study;

import androidx.annotation.Nullable;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/** The kanji of everyday Japanese with their Korean names, readings and strokes. */
public final class KanjiDictionary {

    /**
     * @param kana  The reading. Kana in brackets are written after the kanji.
     * @param words Words with this reading and their meaning, empty if there are none.
     */
    public record Reading(String kana, String words) {
    }

    /**
     * @param meaning The Korean name, such as 꿈 몽.
     * @param strokes How many strokes it has, 0 if not known.
     * @param grade   School year it is taught in: 1 to 6, 8 for later ones, above that for names only.
     * @param level   JLPT level from 5, the easiest, to 1. 0 if not known.
     * @param oldForm The form used in Korea, empty if it is the same.
     */
    public record Kanji(String character, String meaning, int strokes, int grade, int level, String oldForm,
                        List<Reading> on, List<Reading> kun) {
    }

    /** The side of the square the strokes are drawn in. */
    public static final int GRID = 256;

    private final StudyDataFile kanji;
    private final StudyDataFile strokes;

    KanjiDictionary(StudyDataFile kanji, StudyDataFile strokes) {
        this.kanji = kanji;
        this.strokes = strokes;
    }

    /** The kanji of a text, each once, in order. */
    public static List<String> charactersOf(String text) {
        final Set<String> found = new LinkedHashSet<>();
        text.codePoints().filter(Character::isIdeographic).filter(c -> c > 0x3029)
                .forEach(c -> found.add(new String(Character.toChars(c))));
        return new ArrayList<>(found);
    }

    @Nullable
    public Kanji find(String character) {
        final byte[] record = kanji.find(character);
        if (record == null) {
            return null;
        }
        final String[] fields = new String(record, StandardCharsets.UTF_8).split("\t", -1);
        return new Kanji(character, names(fields[0]), number(fields[1]), number(fields[2]), number(fields[3]), fields[4],
                readings(fields[5]), readings(fields[6]));
    }

    /**
     * The strokes in the order they are written. Each starts with a point, followed by curves of
     * three points each, as x and y.
     */
    public List<int[]> strokes(String character) {
        final List<int[]> found = new ArrayList<>();
        final byte[] record = strokes.find(character);
        if (record == null) {
            return found;
        }
        int at = 1;
        for (int i = 0; i < (record[0] & 0xFF); i++) {
            final int[] stroke = new int[2 + 6 * (record[at] & 0xFF)];
            stroke[0] = record[at + 1] & 0xFF;
            stroke[1] = record[at + 2] & 0xFF;
            at += 3;
            for (int j = 2; j < stroke.length; j++) {
                // Each point is a step from the one before it.
                stroke[j] = stroke[j - 2] + record[at++] & 0xFF;
            }
            found.add(stroke);
        }
        return found;
    }

    /** The names come from two sources, which can both have the same one. */
    static String names(String field) {
        final String[] names = field.split(" / |, ");
        final Set<String> different = new LinkedHashSet<>(List.of(names));
        return different.size() == names.length ? field : String.join(", ", different);
    }

    private static List<Reading> readings(String field) {
        final List<Reading> found = new ArrayList<>();
        for (String reading : field.split("/")) {
            final int colon = reading.indexOf(':');
            final String kana = (colon < 0 ? reading : reading.substring(0, colon)).trim();
            if (!kana.isEmpty()) {
                found.add(new Reading(kana, colon < 0 ? "" : reading.substring(colon + 1).trim()));
            }
        }
        return found;
    }

    private static int number(String field) {
        return field.isEmpty() ? 0 : Integer.parseInt(field);
    }
}
