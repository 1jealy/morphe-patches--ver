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

import android.widget.Button;
import android.widget.LinearLayout;

import androidx.annotation.Nullable;

import java.util.ArrayList;
import java.util.List;

import app.morphe.extension.music.patches.lyrics.LyricsAvailability;
import app.morphe.extension.music.patches.lyrics.study.GrammarNotes;
import app.morphe.extension.music.patches.lyrics.study.JapaneseDictionary.Entry;
import app.morphe.extension.music.patches.lyrics.study.KanjiDictionary;
import app.morphe.extension.music.patches.lyrics.study.KanjiDictionary.Kanji;
import app.morphe.extension.music.patches.lyrics.study.KnownWords;
import app.morphe.extension.music.patches.lyrics.study.KnownWords.State;
import app.morphe.extension.music.patches.lyrics.study.SongVocabulary;
import app.morphe.extension.music.patches.lyrics.study.SongVocabulary.LineWord;
import app.morphe.extension.music.patches.lyrics.study.SongVocabulary.SongWord;
import app.morphe.extension.music.patches.lyrics.study.VocabularyStore;
import app.morphe.extension.music.patches.lyrics.study.VocabularyStore.Kind;
import app.morphe.extension.music.patches.lyrics.study.VocabularyStore.SavedWord;
import app.morphe.extension.shared.Logger;
import app.morphe.extension.shared.Utils;
import app.morphe.extension.shared.translation.TextTranslator;

/** Everything there is about a word: its meanings, an example, its kanji, and where the song has it. */
final class StudyWordPage extends LyricsStudyDialog.Page {

    private static final int MAX_OTHERS = 6;

    private final LyricsStudyDialog dialog;
    private final LineWord word;
    /** Not known yet if the page is opened before the lyrics are split into words. */
    @Nullable
    private SongWord inSong;

    StudyWordPage(LyricsStudyDialog dialog, LineWord word, @Nullable SongWord inSong) {
        this.dialog = dialog;
        this.word = word;
        this.inSong = inSong;
    }

    /** For a word of the vocabulary, which may be from another song. */
    static StudyWordPage of(LyricsStudyDialog dialog, SavedWord saved) {
        final SongWord inSong = dialog.vocabulary == null ? null : dialog.vocabulary.find(saved.word());
        return new StudyWordPage(dialog, inSong != null ? inSong.word()
                : SongVocabulary.ofSaved(saved, dialog.dictionary), inSong);
    }

    @Override
    void fill(LinearLayout content) {
        if (inSong == null && dialog.vocabulary != null) {
            inSong = dialog.vocabulary.find(word.key());
        }
        final StudyViews views = dialog.views;
        final Entry entry = word.entry();
        final SavedWord saved = VocabularyStore.find(Kind.WORD, word.key());
        final String base = word.word().base();
        views.addBold(content, base, 30).setTextIsSelectable(true);
        views.addText(content, StudyMarks.withHangul(word.baseReading()), 17);
        final List<String> kinds = new ArrayList<>();
        kinds.add(entry == null ? StudyMarks.typeName(word.word().type()) : StudyMarks.kinds(entry));
        if (word.level() > 0) {
            kinds.add("JLPT N" + word.level());
        }
        if (entry != null && !entry.key().equals(base)) {
            kinds.add(str("morphe_music_lyrics_study_written", String.join(", ", entry.spellings())));
        }
        kinds.removeIf(String::isEmpty);
        views.addSecondary(content, String.join(" · ", kinds), 14);

        final LinearLayout actions = views.addActions(content);
        views.addAction(actions, str("morphe_music_lyrics_study_speak_word"), false, () -> dialog.speaker.speak(base));
        views.addAction(actions, str("morphe_music_lyrics_study_speak_slow"), false,
                () -> dialog.speaker.speak(base, true));
        if (!word.grammar()) {
            final State state = KnownWords.stateOf(word.key(), word.level());
            final String line = inSong != null ? StudyWordsPage.lineOf(dialog, inSong) : saved != null ? saved.line() : "";
            final LinearLayout marks = views.addActions(content);
            views.addAction(marks, str(state == State.KNOWN ? "morphe_music_lyrics_study_known"
                            : "morphe_music_lyrics_study_mark_known"), state == State.KNOWN,
                    () -> StudyMarks.toggleKnown(dialog, word, state, line));
            views.addAction(marks, str(saved != null ? "morphe_music_lyrics_study_saved"
                            : "morphe_music_lyrics_study_save"), saved != null,
                    () -> StudyMarks.toggleSaved(dialog, word, line));
        }

        views.addSection(content, str("morphe_music_lyrics_study_section_meaning"));
        if (entry != null) {
            for (int i = 0; i < entry.senses().size(); i++) {
                views.addText(content, (entry.senses().size() > 1 ? i + 1 + ". " : "") + entry.senses().get(i), 16);
            }
            if (entry.uncertain()) {
                views.addSecondary(content, str("morphe_music_lyrics_study_uncertain"), 13);
            }
        } else if (!word.note().isEmpty()) {
            views.addText(content, word.note(), 16);
        } else {
            addTranslation(content, saved);
        }

        addForm(content);
        if (entry != null && !entry.example().isEmpty()) {
            views.addSection(content, str("morphe_music_lyrics_study_section_example"));
            views.addText(content, entry.example(), 16).setTextIsSelectable(true);
            views.addSecondary(content, entry.exampleMeaning(), 14);
            views.addAction(views.addActions(content), str("morphe_music_lyrics_study_speak_example"), false,
                    () -> dialog.speaker.speak(entry.example()));
        }
        addKanji(content, entry == null || KanjiDictionary.charactersOf(base).size() > 0
                || entry.spellings().isEmpty() ? base : entry.spellings().get(0));
        addLines(content, saved);
        addOthers(content, base, entry);
    }

    /** How the word came to look the way it does in the line. */
    private void addForm(LinearLayout content) {
        final List<String> endings = word.word().endings();
        if (endings.isEmpty()) {
            return;
        }
        dialog.views.addSection(content, str("morphe_music_lyrics_study_section_form"));
        final StringBuilder parts = new StringBuilder(word.word().surface()).append(" = ").append(word.word().base());
        for (String ending : endings) {
            parts.append(" + ").append(ending);
        }
        dialog.views.addText(content, parts, 16);
        for (String ending : endings) {
            final String note = GrammarNotes.ofEnding(ending);
            if (!note.isEmpty()) {
                dialog.views.addSecondary(content, ending + "  " + note, 14);
            }
        }
    }

    private void addKanji(LinearLayout content, String written) {
        final List<Kanji> found = new ArrayList<>();
        for (String character : KanjiDictionary.charactersOf(written)) {
            final Kanji kanji = dialog.kanji == null ? null : dialog.kanji.find(character);
            if (kanji != null) {
                found.add(kanji);
            }
        }
        if (found.isEmpty()) {
            return;
        }
        dialog.views.addSection(content, str("morphe_music_lyrics_study_tab_kanji"));
        for (Kanji kanji : found) {
            dialog.views.addEntry(content, kanji.character() + "  " + kanji.meaning(), StudyMarks.readings(kanji),
                    () -> dialog.open(new StudyKanjiPage(dialog, kanji)));
        }
    }

    private void addLines(LinearLayout content, @Nullable SavedWord saved) {
        if (inSong != null) {
            dialog.views.addSection(content, str("morphe_music_lyrics_study_section_song"));
            final List<String> shown = new ArrayList<>();
            for (int number : inSong.lines()) {
                final String text = dialog.lyrics.lines().get(number).text().trim();
                if (shown.contains(text)) {
                    continue;
                }
                shown.add(text);
                final String translation = dialog.host.translationAt(dialog.lyrics.lines().get(number), number);
                dialog.views.addEntry(content, text, translation == null ? "" : translation, () -> {
                    dialog.at = Math.max(0, dialog.lineNumbers.indexOf(number));
                    dialog.open(LyricsStudyDialog.Tab.LINE);
                    dialog.scrollToTop();
                });
            }
        } else if (saved != null && !saved.line().isEmpty()) {
            dialog.views.addSection(content, saved.song());
            dialog.views.addText(content, saved.line(), 16);
        }
    }

    /** Kana alone do not tell which of several words is meant, so the other ones are listed. */
    private void addOthers(LinearLayout content, String base, @Nullable Entry entry) {
        if (dialog.dictionary == null || entry == null) {
            return;
        }
        final List<Entry> others = new ArrayList<>(dialog.dictionary.lookUp(base));
        others.remove(entry);
        if (others.isEmpty()) {
            return;
        }
        dialog.views.addSection(content, str("morphe_music_lyrics_study_section_others"));
        for (Entry other : others.subList(0, Math.min(MAX_OTHERS, others.size()))) {
            dialog.views.addEntry(content, other.key() + "  " + other.readings().get(0), other.brief(),
                    () -> dialog.open(new StudyWordPage(dialog, SongVocabulary.ofEntry(other), null)));
        }
    }

    /** Names and slang are in no dictionary. Asked for by the user, as it needs the network. */
    private void addTranslation(LinearLayout content, @Nullable SavedWord saved) {
        if (saved != null && !saved.meaning().isEmpty()) {
            dialog.views.addText(content, saved.meaning(), 16);
            return;
        }
        dialog.views.addSecondary(content, str("morphe_music_lyrics_study_not_in_dictionary"), 14);
        final Button[] button = new Button[1];
        button[0] = dialog.views.addAction(dialog.views.addActions(content),
                str("morphe_music_lyrics_study_translate_word"), false, () -> {
            button[0].setEnabled(false);
            Utils.runOnBackgroundThread(() -> {
                String answer = null;
                try {
                    final List<TextTranslator.Translation> answers = TextTranslator.translateTexts(
                            List.of(word.word().base()), LyricsAvailability.translationLanguage());
                    answer = answers == null || answers.size() != 1 ? null : answers.get(0).text();
                } catch (Exception ex) {
                    Logger.printInfo(() -> "Could not translate a word", ex);
                }
                final String translated = answer;
                Utils.runOnMainThread(() -> button[0].setText(
                        translated != null ? translated : str("morphe_music_lyrics_study_no_translation")));
            });
        });
    }
}
