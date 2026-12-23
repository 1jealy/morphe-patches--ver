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

import java.util.List;

import app.morphe.extension.music.patches.lyrics.study.KanjiDictionary.Kanji;
import app.morphe.extension.music.patches.lyrics.study.ReviewSchedule;
import app.morphe.extension.music.patches.lyrics.study.VocabularyStore;
import app.morphe.extension.music.patches.lyrics.study.VocabularyStore.Kind;
import app.morphe.extension.music.patches.lyrics.study.VocabularyStore.SavedWord;
import app.morphe.extension.shared.Utils;
import app.morphe.extension.shared.ui.SheetBottomDialog;

/** The words and kanji saved from every song. */
final class StudyVocabularyPage extends LyricsStudyDialog.Page {

    private final LyricsStudyDialog dialog;

    StudyVocabularyPage(LyricsStudyDialog dialog) {
        this.dialog = dialog;
    }

    static void open(LyricsStudyDialog dialog, SavedWord word) {
        if (word.kind() == Kind.WORD) {
            dialog.open(StudyWordPage.of(dialog, word));
            return;
        }
        final Kanji kanji = dialog.kanji == null ? null : dialog.kanji.find(word.word());
        if (kanji != null) {
            dialog.open(new StudyKanjiPage(dialog, kanji));
        }
    }

    @Override
    void fill(LinearLayout content) {
        final List<SavedWord> words = VocabularyStore.words();
        if (words.isEmpty()) {
            dialog.views.addEmpty(content, str("morphe_music_lyrics_vocabulary_empty"));
            return;
        }
        final long today = ReviewSchedule.today();
        for (SavedWord word : words) {
            content.addView(SheetBottomDialog.createDivider(dialog.context));
            final String next = word.learned() ? str("morphe_music_lyrics_study_learned")
                    : ReviewSchedule.isDue(word, today) ? str("morphe_music_lyrics_study_review_today")
                    : str("morphe_music_lyrics_study_review_days", word.due() - today);
            dialog.views.addEntry(content, word.form() + "  " + word.reading(),
                    word.meaning().isEmpty() ? next : word.meaning() + " · " + next, () -> open(dialog, word));
        }
    }

    @Override
    void fillActions(LinearLayout actions) {
        final List<SavedWord> words = VocabularyStore.words();
        if (!words.isEmpty()) {
            dialog.views.addAction(actions, str("morphe_music_lyrics_vocabulary_copy"), false, () -> {
                Utils.setClipboard(VocabularyStore.toTabSeparated(words));
                Utils.showToastShort(str("morphe_music_lyrics_copied"));
            });
        }
    }
}
