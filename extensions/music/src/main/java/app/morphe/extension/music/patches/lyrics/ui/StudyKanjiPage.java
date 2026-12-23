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

import android.view.Gravity;
import android.widget.LinearLayout;

import java.util.ArrayList;
import java.util.List;

import app.morphe.extension.music.patches.lyrics.study.KanjiDictionary.Kanji;
import app.morphe.extension.music.patches.lyrics.study.KanjiDictionary.Reading;
import app.morphe.extension.music.patches.lyrics.study.SongVocabulary.SongKanji;
import app.morphe.extension.music.patches.lyrics.study.SongVocabulary.SongWord;
import app.morphe.extension.music.patches.lyrics.study.VocabularyStore;
import app.morphe.extension.music.patches.lyrics.study.VocabularyStore.Kind;
import app.morphe.extension.music.patches.lyrics.study.VocabularyStore.SavedWord;
import app.morphe.extension.shared.ui.Dim;

/** A kanji: how it is written, its Korean name, its readings, and the words that have it. */
final class StudyKanjiPage extends LyricsStudyDialog.Page {

    private static final int SIZE_DP = 180;

    private final LyricsStudyDialog dialog;
    private final Kanji kanji;

    StudyKanjiPage(LyricsStudyDialog dialog, Kanji kanji) {
        this.dialog = dialog;
        this.kanji = kanji;
    }

    @Override
    void fill(LinearLayout content) {
        final StudyViews views = dialog.views;
        final List<int[]> strokes = dialog.kanji == null ? List.of() : dialog.kanji.strokes(kanji.character());
        if (strokes.isEmpty()) {
            views.addBold(content, kanji.character(), 96).setGravity(Gravity.CENTER);
        } else {
            final KanjiStrokeView view = new KanjiStrokeView(dialog.context, strokes);
            view.setContentDescription(kanji.character());
            final LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(Dim.dp(SIZE_DP), Dim.dp(SIZE_DP));
            params.gravity = Gravity.CENTER_HORIZONTAL;
            content.addView(view, params);
            views.addSecondary(content, str("morphe_music_lyrics_study_stroke_hint"), 13).setGravity(Gravity.CENTER);
        }
        views.addBold(content, kanji.meaning(), 24);
        final List<String> facts = new ArrayList<>();
        if (kanji.strokes() > 0) {
            facts.add(str("morphe_music_lyrics_study_strokes", kanji.strokes()));
        }
        if (kanji.level() > 0) {
            facts.add("JLPT N" + kanji.level());
        }
        if (kanji.grade() > 0) {
            facts.add(kanji.grade() <= 6 ? str("morphe_music_lyrics_study_grade", kanji.grade())
                    : str(kanji.grade() == 8 ? "morphe_music_lyrics_study_grade_later"
                    : "morphe_music_lyrics_study_grade_names"));
        }
        views.addSecondary(content, String.join(" · ", facts), 14);
        if (!kanji.oldForm().isEmpty()) {
            views.addText(content, str("morphe_music_lyrics_study_korean_form", kanji.oldForm()), 16);
        }

        final SongKanji used = usedInSong();
        final SavedWord known = VocabularyStore.find(Kind.KANJI, kanji.character());
        final boolean saved = known != null;
        final String line = used != null ? StudyWordsPage.lineOf(dialog, used.words().get(0)) : saved ? known.line() : "";
        views.addAction(views.addActions(content), str(saved ? "morphe_music_lyrics_study_saved"
                : "morphe_music_lyrics_study_save"), saved, () -> StudyMarks.toggleSaved(dialog, kanji, line));

        addReadings(content, "morphe_music_lyrics_study_section_on", kanji.on());
        addReadings(content, "morphe_music_lyrics_study_section_kun", kanji.kun());
        if (used != null) {
            views.addSection(content, str("morphe_music_lyrics_study_section_song"));
            for (SongWord word : used.words()) {
                views.addEntry(content, word.word().word().base() + "  " + word.word().baseReading(),
                        word.word().meaning(), () -> dialog.open(new StudyWordPage(dialog, word.word(), word)));
            }
        }
    }

    private SongKanji usedInSong() {
        if (dialog.vocabulary != null) {
            for (SongKanji used : dialog.vocabulary.kanji()) {
                if (used.character().equals(kanji.character())) {
                    return used;
                }
            }
        }
        return null;
    }

    private void addReadings(LinearLayout content, String title, List<Reading> readings) {
        if (readings.isEmpty()) {
            return;
        }
        dialog.views.addSection(content, str(title));
        for (Reading reading : readings) {
            dialog.views.addText(content, StudyMarks.withHangul(reading.kana()), 16);
            if (!reading.words().isEmpty()) {
                dialog.views.addSecondary(content, reading.words(), 14);
            }
        }
    }
}
