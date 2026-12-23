/*
 * Copyright 2026 Morphe.
 * https://github.com/MorpheApp/morphe-patches
 *
 * Modified version: adds Japanese study tools to the lyrics. Not part of the original Morphe patches.
 *
 * See the included NOTICE file for GPLv3 Section 7 terms that apply to this code.
 */

package app.morphe.extension.music.patches.lyrics.study;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

import app.morphe.extension.music.settings.Settings;
import app.morphe.extension.shared.Logger;

/** The words the user saved, newest first. Kept in a setting, so a settings export includes them. */
public final class VocabularyStore {

    /** Settings are read into memory as a whole, so the list cannot grow without end. */
    static final int MAX_WORDS = 1000;

    /** @param song The song the word was saved from. */
    public record SavedWord(String word, String reading, String meaning, String song) {
    }

    private VocabularyStore() {
    }

    public static synchronized List<SavedWord> words() {
        return parse(Settings.LYRICS_VOCABULARY.get());
    }

    public static synchronized boolean contains(String word) {
        for (SavedWord saved : words()) {
            if (saved.word().equals(word)) {
                return true;
            }
        }
        return false;
    }

    /** @return False if the list is full. A word that is already saved is replaced. */
    public static synchronized boolean add(SavedWord word) {
        final List<SavedWord> words = words();
        words.removeIf(saved -> saved.word().equals(word.word()));
        if (words.size() >= MAX_WORDS) {
            return false;
        }
        words.add(0, word);
        Settings.LYRICS_VOCABULARY.save(serialize(words));
        return true;
    }

    public static synchronized void remove(String word) {
        final List<SavedWord> words = words();
        if (words.removeIf(saved -> saved.word().equals(word))) {
            Settings.LYRICS_VOCABULARY.save(serialize(words));
        }
    }

    /** Tab separated lines, which Anki and spreadsheets import as they are. */
    public static String toTabSeparated(List<SavedWord> words) {
        final StringBuilder out = new StringBuilder();
        for (SavedWord word : words) {
            out.append(cell(word.word())).append('\t')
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
                if (entry != null && !entry.optString("w").isEmpty()) {
                    words.add(new SavedWord(entry.optString("w"), entry.optString("r"),
                            entry.optString("m"), entry.optString("s")));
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
                array.put(new JSONObject()
                        .put("w", word.word())
                        .put("r", word.reading())
                        .put("m", word.meaning())
                        .put("s", word.song()));
            }
        } catch (JSONException ex) {
            Logger.printException(() -> "Could not store the saved words", ex);
        }
        return array.toString();
    }
}
