/*
 * Copyright 2026 Morphe.
 * https://github.com/MorpheApp/morphe-patches
 *
 * Modified version: adds Japanese study tools to the lyrics. Not part of the original Morphe patches.
 *
 * See the included NOTICE file for GPLv3 Section 7 terms that apply to this code.
 */

package app.morphe.extension.music.patches.lyrics.study;

import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.Set;

import app.morphe.extension.music.patches.lyrics.study.VocabularyStore.Kind;
import app.morphe.extension.music.patches.lyrics.study.VocabularyStore.SavedWord;
import app.morphe.extension.music.settings.Settings;

/** Which words the user knows, so that only the other ones are left to learn. */
public final class KnownWords {

    public enum State {
        /** Neither known nor saved. */
        UNKNOWN,
        /** In the vocabulary, and not yet remembered for long. */
        LEARNING,
        KNOWN
    }

    /** Settings are read into memory as a whole. The words marked first are dropped first. */
    static final int MAX_WORDS = 5000;
    private static final String SEPARATOR = "\t";

    private static String read = "";
    private static Set<String> known = new LinkedHashSet<>();

    private KnownWords() {
    }

    /** @param level The JLPT level of the word from 5 to 1, or 0. */
    public static synchronized State stateOf(String key, int level) {
        final SavedWord saved = VocabularyStore.find(Kind.WORD, key);
        if (saved != null) {
            return saved.learned() ? State.KNOWN : State.LEARNING;
        }
        final int knownLevel = knownLevel();
        return words().contains(key) || CourseProgress.isMastered(CourseItems.idOf(Kind.WORD, key))
                || knownLevel > 0 && level >= knownLevel ? State.KNOWN : State.UNKNOWN;
    }

    /** The JLPT level up to which the user knows the words, from 5 to 1. 0 if not chosen. */
    public static int knownLevel() {
        try {
            return Integer.parseInt(Settings.LYRICS_STUDY_LEVEL.get());
        } catch (NumberFormatException ex) {
            return 0;
        }
    }

    /** A word that is known does not need to be reviewed any more. */
    public static synchronized void add(String key) {
        VocabularyStore.remove(Kind.WORD, key);
        addKey(key);
    }

    /** Called by {@link VocabularyStore} when a learned word leaves the vocabulary, avoiding lock inversion. */
    static synchronized void addFromGraduation(String key) {
        addKey(key);
    }

    private static void addKey(String key) {
        final Set<String> words = words();
        words.remove(key);
        words.add(key);
        while (words.size() > MAX_WORDS) {
            words.remove(words.iterator().next());
        }
        save(words);
    }

    public static synchronized void remove(String key) {
        final Set<String> words = words();
        if (words.remove(key)) {
            save(words);
        }
    }

    private static void save(Set<String> words) {
        read = String.join(SEPARATOR, words);
        Settings.LYRICS_KNOWN_WORDS.save(read);
    }

    private static Set<String> words() {
        final String stored = Settings.LYRICS_KNOWN_WORDS.get();
        if (!stored.equals(read)) {
            read = stored;
            known = new LinkedHashSet<>(Arrays.asList(stored.split(SEPARATOR)));
            known.remove("");
        }
        return known;
    }
}
