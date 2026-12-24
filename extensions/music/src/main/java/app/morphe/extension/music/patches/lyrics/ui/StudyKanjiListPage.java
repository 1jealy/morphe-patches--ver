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

import java.util.ArrayList;
import java.util.List;

import app.morphe.extension.music.patches.lyrics.study.KanjiDictionary.Kanji;
import app.morphe.extension.music.patches.lyrics.study.SongVocabulary.SongKanji;
import app.morphe.extension.music.patches.lyrics.study.SongVocabulary.SongWord;
import app.morphe.extension.shared.ui.SheetBottomDialog;

/** The kanji of the song with the words they are in. */
final class StudyKanjiListPage extends LyricsStudyDialog.Page {

    private static final int MAX_WORDS = 3;

    private final LyricsStudyDialog dialog;

    StudyKanjiListPage(LyricsStudyDialog dialog) {
        this.dialog = dialog;
    }

    @Override
    void fill(LinearLayout content) {
        if (dialog.vocabulary == null || dialog.kanji == null) {
            StudyLinePage.fillMissing(dialog, content);
            return;
        }
        if (dialog.vocabulary.kanji().isEmpty()) {
            dialog.views.addEmpty(content, str("morphe_music_lyrics_study_no_kanji"));
            return;
        }
        dialog.views.addText(content, str("morphe_music_lyrics_study_kanji_count", dialog.vocabulary.kanji().size()), 15);
        for (SongKanji used : dialog.vocabulary.kanji()) {
            final Kanji kanji = dialog.kanji.find(used.character());
            if (kanji == null) {
                continue;
            }
            final List<String> words = new ArrayList<>();
            for (SongWord word : used.words().subList(0, Math.min(MAX_WORDS, used.words().size()))) {
                words.add(word.word().word().base());
            }
            content.addView(SheetBottomDialog.createDivider(dialog.context));
            final LinearLayout row = dialog.views.addEntry(content, kanji.character() + "  " + kanji.meaning(),
                    StudyMarks.readings(kanji) + "\n" + String.join(", ", words),
                    () -> dialog.open(new StudyKanjiPage(dialog, kanji)));
            final android.widget.Button[] buttonRef = new android.widget.Button[1];
            final String line = StudyWordsPage.lineOf(dialog, used.words().get(0));
            buttonRef[0] = dialog.views.addEntryAction(row, "", false, () -> {
                StudyMarks.applyToggleKanji(dialog, kanji, line);
                final boolean nowSaved = StudyMarks.isSaved(kanji);
                buttonRef[0].setText(str(nowSaved ? "morphe_music_lyrics_study_saved"
                        : "morphe_music_lyrics_study_save"));
                app.morphe.extension.shared.ui.CustomDialog.setButtonColors(buttonRef[0], nowSaved);
            });
            final boolean saved = StudyMarks.isSaved(kanji);
            buttonRef[0].setText(str(saved ? "morphe_music_lyrics_study_saved"
                    : "morphe_music_lyrics_study_save"));
            app.morphe.extension.shared.ui.CustomDialog.setButtonColors(buttonRef[0], saved);
        }
    }
}
