/*
 * Copyright 2026 Morphe.
 * https://github.com/MorpheApp/morphe-patches
 *
 * Modified version: adds Japanese study tools to the lyrics. Not part of the original Morphe patches.
 *
 * See the included NOTICE file for GPLv3 Section 7 terms that apply to this code.
 */

package app.morphe.extension.music.patches.lyrics.ui;

import static app.morphe.extension.shared.StringRef.str;

import android.widget.LinearLayout;

import androidx.annotation.Nullable;

import java.util.ArrayList;
import java.util.List;

import app.morphe.extension.music.patches.lyrics.romanizers.HangulPronunciation;
import app.morphe.extension.music.patches.lyrics.romanizers.JapaneseWordAnalyzer.WordType;
import app.morphe.extension.music.patches.lyrics.study.JapaneseDictionary.Entry;
import app.morphe.extension.music.patches.lyrics.study.KanjiDictionary.Kanji;
import app.morphe.extension.music.patches.lyrics.study.KanjiDictionary.Reading;
import app.morphe.extension.music.patches.lyrics.study.KnownWords;
import app.morphe.extension.music.patches.lyrics.study.KnownWords.State;
import app.morphe.extension.music.patches.lyrics.study.SongVocabulary.LineWord;
import app.morphe.extension.music.patches.lyrics.study.SongVocabulary.SongWord;
import app.morphe.extension.music.patches.lyrics.study.VocabularyStore;
import app.morphe.extension.music.patches.lyrics.study.VocabularyStore.Kind;
import app.morphe.extension.music.patches.lyrics.study.VocabularyStore.SavedWord;
import app.morphe.extension.shared.Utils;

/** Words and kanji in lists, and marking them as known or to be learned. */
final class StudyMarks {

    private StudyMarks() {
    }

    /**
     * Adds a word with its buttons to a list. A tap opens everything there is about it.
     *
     * @param inSong Null if the word is only in the vocabulary.
     * @param line   The line the word is saved with.
     * @param after  Shown after the meaning.
     */
    static void addWord(LyricsStudyDialog dialog, LinearLayout list, LineWord word, @Nullable SongWord inSong,
                        String line, String after) {
        final StringBuilder first = new StringBuilder(word.word().surface());
        if (!word.word().reading().isEmpty() && !word.word().reading().equals(word.word().surface())) {
            first.append("  ").append(word.word().reading());
        }
        first.append("  ").append(word.word().hangul());
        final List<String> second = new ArrayList<>();
        second.add(word.expression() ? str("morphe_music_lyrics_study_expression") : typeName(word.word().type()));
        if (!word.grammar() && !word.word().base().equals(word.word().surface())) {
            second.add(str("morphe_music_lyrics_study_base_form", word.word().base()));
        }
        second.add(word.meaning());
        second.add(after);
        second.removeIf(String::isEmpty);
        final LinearLayout row = dialog.views.addEntry(list, first, String.join(" · ", second),
                () -> dialog.open(new StudyWordPage(dialog, word, inSong)));
        if (word.grammar()) {
            return;
        }
        final State state = KnownWords.stateOf(word.key(), word.level());
        dialog.views.addEntryAction(row, str(state == State.KNOWN ? "morphe_music_lyrics_study_known"
                        : "morphe_music_lyrics_study_mark_known"), state == State.KNOWN,
                () -> toggleKnown(dialog, word, state, line));
        if (state != State.KNOWN) {
            dialog.views.addEntryAction(row, str(state == State.LEARNING ? "morphe_music_lyrics_study_saved"
                            : "morphe_music_lyrics_study_save"), state == State.LEARNING,
                    () -> toggleSaved(dialog, word, line));
        }
    }

    static void toggleKnown(LyricsStudyDialog dialog, LineWord word, State state, String line) {
        if (state != State.KNOWN) {
            KnownWords.add(word.key());
        } else {
            KnownWords.remove(word.key());
            if (KnownWords.stateOf(word.key(), word.level()) == State.KNOWN) {
                // Known by its level or from the reviews, so it is put back among the words to learn.
                save(dialog, word, line);
            }
        }
        dialog.refresh();
    }

    static void toggleSaved(LyricsStudyDialog dialog, LineWord word, String line) {
        if (VocabularyStore.contains(word.key())) {
            VocabularyStore.remove(word.key());
        } else {
            save(dialog, word, line);
        }
        dialog.refresh();
    }

    private static void save(LyricsStudyDialog dialog, LineWord word, String line) {
        KnownWords.remove(word.key());
        if (!VocabularyStore.add(toSaved(word, dialog.song, line))) {
            Utils.showToastShort(str("morphe_music_lyrics_vocabulary_full"));
        }
    }

    static SavedWord toSaved(LineWord word, String song, String line) {
        return new SavedWord(Kind.WORD, word.key(), word.word().base(), word.baseReading(), word.meaning(),
                song, line, 0, 0, 0);
    }

    static boolean isSaved(Kanji kanji) {
        return VocabularyStore.find(Kind.KANJI, kanji.character()) != null;
    }

    static void toggleSaved(LyricsStudyDialog dialog, Kanji kanji, String line) {
        if (isSaved(kanji)) {
            VocabularyStore.remove(Kind.KANJI, kanji.character());
        } else if (!VocabularyStore.add(new SavedWord(Kind.KANJI, kanji.character(), kanji.character(),
                readings(kanji), kanji.meaning(), dialog.song, line, 0, 0, 0))) {
            Utils.showToastShort(str("morphe_music_lyrics_vocabulary_full"));
        }
        dialog.refresh();
    }

    /** The first readings of each kind, which are the ones to learn. */
    static String readings(Kanji kanji) {
        final List<String> readings = new ArrayList<>();
        for (List<Reading> kind : List.of(kanji.on(), kanji.kun())) {
            for (int i = 0; i < Math.min(2, kind.size()); i++) {
                readings.add(kind.get(i).kana());
            }
        }
        return String.join(", ", readings);
    }

    /** Kana with the Hangul that sounds like it. */
    static String withHangul(String kana) {
        return kana.isEmpty() ? "" : kana + "  " + HangulPronunciation.fromKana(kana.replaceAll("[^ぁ-ゖァ-ヶー]", ""));
    }

    static String typeName(WordType type) {
        return switch (type) {
            case NOUN -> str("morphe_music_lyrics_study_type_noun");
            case PRONOUN -> str("morphe_music_lyrics_study_type_pronoun");
            case VERB -> str("morphe_music_lyrics_study_type_verb");
            case ADJECTIVE -> str("morphe_music_lyrics_study_type_adjective");
            case NA_ADJECTIVE -> str("morphe_music_lyrics_study_type_na_adjective");
            case ADVERB -> str("morphe_music_lyrics_study_type_adverb");
            case PARTICLE -> str("morphe_music_lyrics_study_type_particle");
            case AUXILIARY -> str("morphe_music_lyrics_study_type_auxiliary");
            case OTHER -> str("morphe_music_lyrics_study_type_other");
        };
    }

    /** The parts of speech of an entry, and for a verb whether it takes an object. */
    static String kinds(Entry entry) {
        final List<String> names = new ArrayList<>();
        for (char kind : entry.kinds().toCharArray()) {
            final String name = switch (kind) {
                case 'n' -> "noun";
                case 'r' -> "pronoun";
                case 'v' -> "verb";
                case 'i' -> "adjective";
                case 'a' -> "na_adjective";
                case 'd' -> "adverb";
                case 'p' -> "prenominal";
                case 'e' -> "expression";
                case 'j' -> "interjection";
                case 'c' -> "conjunction";
                case 's' -> "suffix";
                case 'f' -> "prefix";
                case 'u' -> "counter";
                case 'S' -> "suru";
                case 'T' -> "transitive";
                case 'I' -> "intransitive";
                default -> "";
            };
            if (!name.isEmpty()) {
                names.add(str("morphe_music_lyrics_study_type_" + name));
            }
        }
        return String.join(" · ", names);
    }
}
