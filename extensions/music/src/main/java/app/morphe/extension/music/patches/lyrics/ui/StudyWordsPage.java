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

import app.morphe.extension.music.patches.lyrics.study.KnownWords;
import app.morphe.extension.music.patches.lyrics.study.KnownWords.State;
import app.morphe.extension.music.patches.lyrics.study.SongVocabulary.SongWord;
import app.morphe.extension.music.patches.lyrics.study.VocabularyStore;
import app.morphe.extension.music.patches.lyrics.study.VocabularyStore.SavedWord;
import app.morphe.extension.music.settings.Settings;
import app.morphe.extension.shared.Utils;
import app.morphe.extension.shared.ui.CustomDialog;
import app.morphe.extension.shared.ui.SheetBottomDialog;
import app.morphe.extension.shared.ui.SheetBottomDialog.SlideDialog;

/** The words of the song, the ones the user does not know first of all. */
final class StudyWordsPage extends LyricsStudyDialog.Page {

    private static final int[] LEVELS = {0, 5, 4, 3, 2, 1};

    private final LyricsStudyDialog dialog;
    private boolean unknownOnly = true;

    StudyWordsPage(LyricsStudyDialog dialog) {
        this.dialog = dialog;
    }

    /** Neither known nor saved yet. */
    static List<SongWord> unknown(LyricsStudyDialog dialog) {
        final List<SongWord> unknown = new ArrayList<>();
        if (dialog.vocabulary != null) {
            for (SongWord word : dialog.vocabulary.words()) {
                if (KnownWords.stateOf(word.word().key(), word.word().level()) == State.UNKNOWN) {
                    unknown.add(word);
                }
            }
        }
        return unknown;
    }

    static void saveAll(LyricsStudyDialog dialog, List<SongWord> words) {
        final List<SavedWord> saved = new ArrayList<>(words.size());
        // The list has the newest word first, so the first word of the song goes in last.
        for (int i = words.size() - 1; i >= 0; i--) {
            saved.add(StudyMarks.toSaved(words.get(i).word(), dialog.song, lineOf(dialog, words.get(i))));
        }
        final int count = VocabularyStore.addAll(saved);
        Utils.showToastShort(count < saved.size() ? str("morphe_music_lyrics_vocabulary_full")
                : str("morphe_music_lyrics_study_saved_all", count));
        dialog.refresh();
    }

    static String lineOf(LyricsStudyDialog dialog, SongWord word) {
        return dialog.lyrics.lines().get(word.lines().get(0)).text().trim();
    }

    @Override
    void fill(LinearLayout content) {
        final StudyViews views = dialog.views;
        if (dialog.vocabulary == null) {
            StudyLinePage.fillMissing(dialog, content);
            return;
        }
        final List<SongWord> words = dialog.vocabulary.words();
        if (words.isEmpty()) {
            views.addEmpty(content, str("morphe_music_lyrics_study_no_words"));
            return;
        }
        int known = 0;
        int learning = 0;
        for (SongWord word : words) {
            final State state = KnownWords.stateOf(word.word().key(), word.word().level());
            known += state == State.KNOWN ? 1 : 0;
            learning += state == State.LEARNING ? 1 : 0;
        }
        views.addText(content, str("morphe_music_lyrics_study_progress", words.size(), known, learning), 15);
        views.addProgress(content, (float) known / words.size());

        final LinearLayout filters = views.addActions(content);
        final int left = words.size() - known;
        views.addAction(filters, str("morphe_music_lyrics_study_filter_unknown", left), unknownOnly, () -> show(true));
        views.addAction(filters, str("morphe_music_lyrics_study_filter_all", words.size()), !unknownOnly, () -> show(false));
        final LinearLayout level = views.addActions(content);
        views.addAction(level, str("morphe_music_lyrics_study_level", levelName(KnownWords.knownLevel())), false,
                this::chooseLevel);

        boolean any = false;
        for (SongWord word : words) {
            if (unknownOnly && KnownWords.stateOf(word.word().key(), word.word().level()) == State.KNOWN) {
                continue;
            }
            any = true;
            content.addView(SheetBottomDialog.createDivider(dialog.context));
            StudyMarks.addWord(dialog, content, word.word(), word, lineOf(dialog, word), word.lines().size() < 2 ? ""
                    : str("morphe_music_lyrics_study_times", word.lines().size()));
        }
        if (!any) {
            views.addEmpty(content, str("morphe_music_lyrics_study_all_known"));
        }
    }

    @Override
    void fillActions(LinearLayout actions) {
        final List<SongWord> unknown = unknown(dialog);
        if (!unknown.isEmpty()) {
            dialog.views.addAction(actions, str("morphe_music_lyrics_study_save_all", unknown.size()), true,
                    () -> saveAll(dialog, unknown));
        }
    }

    private void show(boolean unknown) {
        unknownOnly = unknown;
        dialog.scrollToTop();
        dialog.refresh();
    }

    private static String levelName(int level) {
        return level == 0 ? str("morphe_music_lyrics_study_level_none")
                : str("morphe_music_lyrics_study_level_up_to", level);
    }

    /** Beginners would otherwise have to mark hundreds of words one by one. */
    private void chooseLevel() {
        final LinearLayout sheet = SheetBottomDialog.createMainLayout(
                dialog.context, str("morphe_music_lyrics_study_level_title"));
        sheet.addView(CustomDialog.createSecondaryText(
                dialog.context, str("morphe_music_lyrics_study_level_summary"), 14));
        final SlideDialog[] shown = new SlideDialog[1];
        for (int level : LEVELS) {
            sheet.addView(SheetBottomDialog.createActionRow(dialog.context, null, levelName(level),
                    level == KnownWords.knownLevel() ? "✓" : null, () -> {
                        Settings.LYRICS_STUDY_LEVEL.save(Integer.toString(level));
                        shown[0].dismiss();
                        dialog.refresh();
                    }));
        }
        shown[0] = SheetBottomDialog.createSlideDialog(dialog.context, sheet);
        shown[0].show();
    }
}
