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
import android.widget.TextView;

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
    private static final int PAGE_SIZE = 50;

    private final LyricsStudyDialog dialog;
    private boolean unknownOnly = true;
    private int rendered;
    private List<SongWord> visibleWords = List.of();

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
        if (dialog.lyrics == null || word.lines().isEmpty()) {
            return "";
        }
        final int lineIndex = word.lines().get(0);
        if (lineIndex < 0 || lineIndex >= dialog.lyrics.lines().size()) {
            return "";
        }
        final String text = dialog.lyrics.lines().get(lineIndex).text();
        return text == null ? "" : text.trim();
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
        final TextView progressText = views.addText(content, "", 15);
        final LinearLayout progressBar = views.addProgress(content, 0f);

        final LinearLayout filters = views.addActions(content);
        final Button unknownButton = views.addAction(filters, "", unknownOnly, () -> show(true));
        final Button allButton = views.addAction(filters, "", !unknownOnly, () -> show(false));
        final LinearLayout level = views.addActions(content);
        views.addAction(level, str("morphe_music_lyrics_study_level", levelName(KnownWords.knownLevel())), false,
                () -> chooseLevel(dialog, dialog::refresh));

        final Runnable updateSummary = () -> {
            int known = 0;
            int learning = 0;
            for (SongWord word : words) {
                final State state = KnownWords.stateOf(word.word().key(), word.word().level());
                known += state == State.KNOWN ? 1 : 0;
                learning += state == State.LEARNING ? 1 : 0;
            }
            progressText.setText(str("morphe_music_lyrics_study_progress", words.size(), known, learning));
            StudyViews.updateProgress(progressBar, (float) known / words.size());
            unknownButton.setText(str("morphe_music_lyrics_study_filter_unknown", words.size() - known));
            allButton.setText(str("morphe_music_lyrics_study_filter_all", words.size()));
            dialog.refreshActions();
        };
        updateSummary.run();

        final List<SongWord> filtered = new ArrayList<>();
        for (SongWord word : words) {
            if (!unknownOnly || KnownWords.stateOf(word.word().key(), word.word().level()) != State.KNOWN) {
                filtered.add(word);
            }
        }
        if (filtered.isEmpty()) {
            views.addEmpty(content, str("morphe_music_lyrics_study_all_known"));
            return;
        }

        visibleWords = filtered;
        rendered = 0;
        final LinearLayout listContainer = views.column();
        content.addView(listContainer);
        appendNextBatch(listContainer, updateSummary);
        dialog.setOnNearBottom(() -> appendNextBatch(listContainer, updateSummary));
    }

    private void appendNextBatch(LinearLayout listContainer, Runnable onChanged) {
        if (rendered >= visibleWords.size()) {
            return;
        }
        final int end = Math.min(visibleWords.size(), rendered + PAGE_SIZE);
        for (int i = rendered; i < end; i++) {
            final SongWord word = visibleWords.get(i);
            listContainer.addView(SheetBottomDialog.createDivider(dialog.context));
            StudyMarks.addWord(dialog, listContainer, word.word(), word, lineOf(dialog, word),
                    word.lines().size() < 2 ? "" : str("morphe_music_lyrics_study_times", word.lines().size()),
                    onChanged);
        }
        rendered = end;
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

    static String levelName(int level) {
        return level == 0 ? str("morphe_music_lyrics_study_level_none")
                : str("morphe_music_lyrics_study_level_up_to", level);
    }

    /** Beginners would otherwise have to mark hundreds of words one by one. */
    static void chooseLevel(LyricsStudyDialog dialog, Runnable onChosen) {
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
                        onChosen.run();
                    }));
        }
        shown[0] = SheetBottomDialog.createSlideDialog(dialog.context, sheet);
        shown[0].show();
    }
}
