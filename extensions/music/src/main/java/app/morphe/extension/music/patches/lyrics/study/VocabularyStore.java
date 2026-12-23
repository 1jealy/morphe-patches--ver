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

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

import app.morphe.extension.music.settings.Settings;
import app.morphe.extension.shared.Logger;

/** The words and kanji the user saved, newest first. Kept in a setting, so a settings export includes them. */
public final class VocabularyStore {

    /** Settings are read into memory as a whole, so the list cannot grow without end. */
    static final int MAX_WORDS = 1000;

    public enum Kind {
        WORD, KANJI
    }

    /**
     * @param word    Tells the word from others, whichever way a song writes it.
     * @param form    How the word is written in the song.
     * @param song    The song the word was saved from.
     * @param line    The line it was in.
     * @param step    How far it is in {@link ReviewSchedule}.
     * @param due     The day of the next review, counted from 1970. 0 for a word that is new.
     * @param lapses  How often it was forgotten.
     */
    public record SavedWord(Kind kind, String word, String form, String reading, String meaning, String song,
                            String line, int step, long due, int lapses) {

        public SavedWord(String word, String reading, String meaning, String song) {
            this(Kind.WORD, word, word, reading, meaning, song, "", 0, 0, 0);
        }

        /** Remembered for so long that it counts as known. */
        public boolean learned() {
            return step >= ReviewSchedule.LEARNED_STEP;
        }

        SavedWord reviewed(int newStep, long newDue, int newLapses) {
            return new SavedWord(kind, word, form, reading, meaning, song, line, newStep, newDue, newLapses);
        }
    }

    private static String read = "";
    private static List<SavedWord> parsed = List.of();

    private VocabularyStore() {
    }

    public static synchronized List<SavedWord> words() {
        return new ArrayList<>(stored());
    }

    /** Lists ask for the state of each of their words, so the setting is only read when it changed. */
    private static List<SavedWord> stored() {
        final String json = Settings.LYRICS_VOCABULARY.get();
        if (!json.equals(read)) {
            parsed = parse(json);
            read = json;
        }
        return parsed;
    }

    @Nullable
    public static synchronized SavedWord find(Kind kind, String word) {
        for (SavedWord saved : stored()) {
            if (saved.kind() == kind && saved.word().equals(word)) {
                return saved;
            }
        }
        return null;
    }

    public static boolean contains(String word) {
        return find(Kind.WORD, word) != null;
    }

    /** @return False if the list is full. A word that is already saved is replaced. */
    public static boolean add(SavedWord word) {
        return addAll(List.of(word)) == 1;
    }

    /** @return How many fit into the list. */
    public static synchronized int addAll(List<SavedWord> added) {
        final List<SavedWord> words = words();
        int count = 0;
        for (SavedWord word : added) {
            words.removeIf(saved -> saved.kind() == word.kind() && saved.word().equals(word.word()));
            if (words.size() >= MAX_WORDS) {
                break;
            }
            words.add(0, word);
            count++;
        }
        if (count > 0) {
            save(words);
        }
        return count;
    }

    public static void remove(String word) {
        remove(Kind.WORD, word);
    }

    public static synchronized void remove(Kind kind, String word) {
        final List<SavedWord> words = words();
        if (words.removeIf(saved -> saved.kind() == kind && saved.word().equals(word))) {
            save(words);
        }
    }

    /** Keeps the place of the word in the list. A word that was removed meanwhile stays removed. */
    static synchronized void update(SavedWord word) {
        final List<SavedWord> words = words();
        words.replaceAll(saved -> saved.kind() == word.kind() && saved.word().equals(word.word()) ? word : saved);
        save(words);
    }

    private static void save(List<SavedWord> words) {
        final String json = serialize(words);
        Settings.LYRICS_VOCABULARY.save(json);
        parsed = List.copyOf(words);
        read = json;
    }

    /** Tab separated lines, which Anki and spreadsheets import as they are. */
    public static String toTabSeparated(List<SavedWord> words) {
        final StringBuilder out = new StringBuilder();
        for (SavedWord word : words) {
            out.append(cell(word.form())).append('\t')
                    .append(cell(word.reading())).append('\t')
                    .append(cell(word.meaning())).append('\n');
        }
        return out.toString();
    }

    private static String cell(String text) {
        return text.replace('\t', ' ').replace('\n', ' ').trim();
    }

    static List<SavedWord> parse(String json) {
        final List<SavedWord> words = new ArrayList<>();
        if (json == null || json.isEmpty()) {
            return words;
        }
        try {
            final JSONArray array = new JSONArray(json);
            for (int i = 0; i < array.length(); i++) {
                final JSONObject entry = array.optJSONObject(i);
                final String word = entry == null ? "" : entry.optString("w");
                if (!word.isEmpty()) {
                    // Words saved by an earlier version have no more than the first four.
                    words.add(new SavedWord("k".equals(entry.optString("k")) ? Kind.KANJI : Kind.WORD, word,
                            entry.optString("f", word), entry.optString("r"), entry.optString("m"),
                            entry.optString("s"), entry.optString("l"),
                            Math.max(0, Math.min(entry.optInt("n"), ReviewSchedule.LAST_STEP)),
                            entry.optLong("d"), entry.optInt("x")));
                }
            }
        } catch (JSONException ex) {
            Logger.printInfo(() -> "Could not read the saved words", ex);
        }
        return words;
    }

    static String serialize(List<SavedWord> words) {
        final JSONArray array = new JSONArray();
        try {
            for (SavedWord word : words) {
                final JSONObject entry = new JSONObject()
                        .put("w", word.word())
                        .put("r", word.reading())
                        .put("m", word.meaning())
                        .put("s", word.song());
                if (word.kind() == Kind.KANJI) {
                    entry.put("k", "k");
                }
                if (!word.form().equals(word.word())) {
                    entry.put("f", word.form());
                }
                if (!word.line().isEmpty()) {
                    entry.put("l", word.line());
                }
                if (word.due() != 0) {
                    entry.put("n", word.step()).put("d", word.due()).put("x", word.lapses());
                }
                array.put(entry);
            }
        } catch (JSONException ex) {
            Logger.printException(() -> "Could not store the saved words", ex);
        }
        return array.toString();
    }
}
