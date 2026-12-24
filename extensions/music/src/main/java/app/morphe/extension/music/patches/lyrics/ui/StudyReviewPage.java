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
import android.widget.Button;
import android.widget.LinearLayout;

import androidx.annotation.Nullable;

import java.util.List;

import app.morphe.extension.music.patches.lyrics.study.ReviewSchedule;
import app.morphe.extension.music.patches.lyrics.study.ReviewSchedule.Answer;
import app.morphe.extension.music.patches.lyrics.study.ReviewSchedule.Session;
import app.morphe.extension.music.patches.lyrics.study.SongVocabulary.SongWord;
import app.morphe.extension.music.patches.lyrics.study.VocabularyStore;
import app.morphe.extension.music.patches.lyrics.study.VocabularyStore.Kind;
import app.morphe.extension.music.patches.lyrics.study.VocabularyStore.SavedWord;
import app.morphe.extension.music.settings.Settings;
import app.morphe.extension.shared.ui.Dim;

/** Asks for the saved words whose day has come, one card at a time, with undo and optional auto-speak. */
final class StudyReviewPage extends LyricsStudyDialog.Page {

    private final LyricsStudyDialog dialog;
    @Nullable
    private Session session;
    private boolean answerShown;

    StudyReviewPage(LyricsStudyDialog dialog) {
        this.dialog = dialog;
    }

    @Override
    void fill(LinearLayout content) {
        skipRemoved();
        if (session == null) {
            fillOverview(content);
        } else if (session.isFinished()) {
            dialog.views.addEmpty(content, str("morphe_music_lyrics_study_review_done", session.done()));
        } else {
            fillCard(content, session.current());
        }
    }

    @Override
    void fillActions(LinearLayout actions) {
        if (session == null) {
            return;
        }
        final StudyViews views = dialog.views;
        if (session.canUndo()) {
            views.addAction(actions, str("morphe_music_lyrics_study_review_undo"), false, () -> {
                if (session != null && session.undo()) {
                    answerShown = false;
                    dialog.scrollToTop();
                    dialog.refresh();
                }
            });
        }
        if (session.isFinished()) {
            views.addAction(actions, str("morphe_music_lyrics_study_review_finish"), true, () -> {
                session = null;
                dialog.refresh();
            });
        } else if (!answerShown) {
            views.addAction(actions, str("morphe_music_lyrics_study_review_show"), true, () -> {
                answerShown = true;
                if (Settings.LYRICS_STUDY_REVIEW_AUTO_SPEAK.get() && session != null && !session.isFinished()) {
                    dialog.speaker.speak(session.current().form());
                }
                dialog.refresh();
            });
        } else {
            addAnswer(actions, "morphe_music_lyrics_study_review_forgot", Answer.FORGOT);
            addAnswer(actions, "morphe_music_lyrics_study_review_unsure", Answer.UNSURE);
            addAnswer(actions, "morphe_music_lyrics_study_review_knew", Answer.KNEW);
        }
    }

    private void addAnswer(LinearLayout actions, String label, Answer answer) {
        final long days = ReviewSchedule.daysUntilNext(session.current(), answer);
        final Button button = dialog.views.addAction(actions, str(label) + "\n" + (days == 0 ? str("morphe_music_lyrics_study_review_soon")
                : str("morphe_music_lyrics_study_review_days", days)), answer == Answer.KNEW, () -> {
            session.answer(answer);
            answerShown = false;
            dialog.scrollToTop();
            dialog.refresh();
        });
        // Two lines need more room than the other buttons have.
        button.getLayoutParams().height = Dim.dp(60);
    }

    /** The page of a word can be opened from its card, where it may be removed. */
    private void skipRemoved() {
        while (session != null && !session.isFinished()
                && VocabularyStore.find(session.current().kind(), session.current().word()) == null) {
            session.dropCurrent();
            answerShown = false;
        }
    }

    private void fillOverview(LinearLayout content) {
        final StudyViews views = dialog.views;
        final List<SavedWord> words = VocabularyStore.words();
        final long today = ReviewSchedule.today();
        if (words.isEmpty()) {
            views.addEmpty(content, str("morphe_music_lyrics_study_review_empty"));
            final List<SongWord> unknown = StudyWordsPage.unknown(dialog);
            if (!unknown.isEmpty()) {
                views.addAction(views.addActions(content), str("morphe_music_lyrics_study_save_all", unknown.size()),
                        true, () -> StudyWordsPage.saveAll(dialog, unknown));
            }
            return;
        }
        int due = 0;
        int learned = 0;
        long next = Long.MAX_VALUE;
        for (SavedWord word : words) {
            due += ReviewSchedule.isDue(word, today) ? 1 : 0;
            learned += word.learned() ? 1 : 0;
            next = Math.min(next, word.due());
        }
        views.addBold(content, due > 0 ? str("morphe_music_lyrics_study_review_due", due)
                : str("morphe_music_lyrics_study_review_none", next - today), 20);
        views.addText(content, str("morphe_music_lyrics_study_review_progress", words.size(), learned), 15);
        views.addProgress(content, (float) learned / words.size());
        views.addSecondary(content, str("morphe_music_lyrics_study_review_hint"), 14);
        final boolean autoSpeak = Settings.LYRICS_STUDY_REVIEW_AUTO_SPEAK.get();
        final boolean anyDue = due > 0;
        final LinearLayout controls = views.addActions(content);
        views.addAction(controls, str(anyDue ? "morphe_music_lyrics_study_review_start"
                : "morphe_music_lyrics_study_review_early"), anyDue, () -> {
            session = new Session(words, anyDue, today);
            answerShown = false;
            dialog.refresh();
        });
        views.addAction(controls, str("morphe_music_lyrics_study_review_auto_speak"), autoSpeak, () -> {
            Settings.LYRICS_STUDY_REVIEW_AUTO_SPEAK.save(!autoSpeak);
            dialog.refresh();
        });
    }

    private void fillCard(LinearLayout content, SavedWord word) {
        final StudyViews views = dialog.views;
        final Session current = session;
        dialog.setTitle(str("morphe_music_lyrics_study_tab_review") + "  " + (current.done() + 1) + "/" + current.size());
        views.addProgress(content, (float) current.done() / current.size());
        views.addBold(content, word.form(), word.kind() == Kind.KANJI ? 72 : 40).setGravity(Gravity.CENTER);
        if (!word.line().isEmpty()) {
            views.addSecondary(content, word.line(), 15).setGravity(Gravity.CENTER);
        }
        if (!answerShown) {
            return;
        }
        views.addText(content, word.kind() == Kind.KANJI ? word.reading() : StudyMarks.withHangul(word.reading()), 18)
                .setGravity(Gravity.CENTER);
        views.addBold(content, word.meaning(), 20).setGravity(Gravity.CENTER);
        if (!word.song().isEmpty()) {
            views.addSecondary(content, word.song(), 13).setGravity(Gravity.CENTER);
        }
        final boolean autoSpeak = Settings.LYRICS_STUDY_REVIEW_AUTO_SPEAK.get();
        final LinearLayout more = views.addActions(content);
        views.addAction(more, str("morphe_music_lyrics_study_speak_word"), false,
                () -> dialog.speaker.speak(word.form()));
        views.addAction(more, str("morphe_music_lyrics_study_review_auto_speak"), autoSpeak, () -> {
            Settings.LYRICS_STUDY_REVIEW_AUTO_SPEAK.save(!autoSpeak);
            dialog.refresh();
        });
        views.addAction(more, str("morphe_music_lyrics_study_details"), false,
                () -> StudyVocabularyPage.open(dialog, word));
    }
}
