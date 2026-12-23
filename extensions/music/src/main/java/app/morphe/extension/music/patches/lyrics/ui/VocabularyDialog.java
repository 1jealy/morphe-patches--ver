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

import android.content.Context;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.List;

import app.morphe.extension.music.patches.lyrics.study.JapaneseSpeaker;
import app.morphe.extension.music.patches.lyrics.study.LyricsWebSearch;
import app.morphe.extension.music.patches.lyrics.study.VocabularyStore;
import app.morphe.extension.music.patches.lyrics.study.VocabularyStore.SavedWord;
import app.morphe.extension.shared.Utils;
import app.morphe.extension.shared.theme.ThemeUtils;
import app.morphe.extension.shared.ui.CustomDialog;
import app.morphe.extension.shared.ui.Dim;
import app.morphe.extension.shared.ui.SheetBottomDialog;
import app.morphe.extension.shared.ui.SheetBottomDialog.SlideDialog;

/** The saved words. With the answers hidden it is a quiz: a tap on a word shows its answer. */
final class VocabularyDialog {

    private VocabularyDialog() {
    }

    static void show(Context context, JapaneseSpeaker speaker, Runnable onClosed) {
        final LinearLayout sheet = SheetBottomDialog.createMainLayout(context);
        sheet.setPadding(Dim.dp(20), 0, Dim.dp(20), Dim.dp(16));
        sheet.addView(SheetBottomDialog.createTitle(context, str("morphe_music_lyrics_vocabulary_title")));

        final LinearLayout list = new LinearLayout(context);
        list.setOrientation(LinearLayout.VERTICAL);
        final ScrollView scroll = SheetBottomDialog.createCappedScrollView(context, 60);
        scroll.addView(list);
        sheet.addView(scroll);

        final boolean[] quiz = new boolean[1];
        final LinearLayout actions = new LinearLayout(context);
        actions.setPadding(0, Dim.dp12, 0, 0);
        final Button quizButton = button(context, str("morphe_music_lyrics_vocabulary_hide_answers"));
        quizButton.setOnClickListener(v -> {
            quiz[0] = !quiz[0];
            quizButton.setText(str(quiz[0] ? "morphe_music_lyrics_vocabulary_show_answers"
                    : "morphe_music_lyrics_vocabulary_hide_answers"));
            fill(context, list, speaker, quiz[0]);
        });
        actions.addView(quizButton, new LinearLayout.LayoutParams(0, Dim.dp(44), 1));
        final Button copyButton = button(context, str("morphe_music_lyrics_vocabulary_copy"));
        copyButton.setOnClickListener(v -> {
            final List<SavedWord> words = VocabularyStore.words();
            if (!words.isEmpty()) {
                Utils.setClipboard(VocabularyStore.toTabSeparated(words));
                Utils.showToastShort(str("morphe_music_lyrics_copied"));
            }
        });
        final LinearLayout.LayoutParams copyParams = new LinearLayout.LayoutParams(0, Dim.dp(44), 1);
        copyParams.setMarginStart(Dim.dp8);
        actions.addView(copyButton, copyParams);
        sheet.addView(actions);

        fill(context, list, speaker, false);
        final SlideDialog dialog = SheetBottomDialog.createSlideDialog(context, sheet);
        dialog.setOnDismissListener(d -> onClosed.run());
        dialog.show();
    }

    private static void fill(Context context, LinearLayout list, JapaneseSpeaker speaker, boolean quiz) {
        list.removeAllViews();
        final List<SavedWord> words = VocabularyStore.words();
        if (words.isEmpty()) {
            list.addView(CustomDialog.createEmptyText(context, str("morphe_music_lyrics_vocabulary_empty")));
            return;
        }
        for (SavedWord word : words) {
            list.addView(createRow(context, list, speaker, word, quiz));
        }
    }

    private static View createRow(Context context, LinearLayout list, JapaneseSpeaker speaker,
                                  SavedWord word, boolean quiz) {
        final LinearLayout row = new LinearLayout(context);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinimumHeight(Dim.dp(56));
        row.setPadding(0, Dim.dp8, 0, Dim.dp8);

        final LinearLayout texts = new LinearLayout(context);
        texts.setOrientation(LinearLayout.VERTICAL);
        texts.addView(CustomDialog.createBoldText(context, word.word(), 17));
        final String answer = word.meaning().isEmpty() ? word.reading()
                : word.reading() + " · " + word.meaning();
        final TextView answerView = CustomDialog.createSecondaryText(context, answer, 14);
        answerView.setVisibility(quiz ? View.INVISIBLE : View.VISIBLE);
        texts.addView(answerView);
        texts.setBackgroundResource(ThemeUtils.getThemeResourceId(
                context, android.R.attr.selectableItemBackground));
        texts.setOnClickListener(v -> {
            if (answerView.getVisibility() == View.VISIBLE) {
                Utils.openLink(LyricsWebSearch.dictionaryUrl(word.word()));
            } else {
                answerView.setVisibility(View.VISIBLE);
            }
        });
        row.addView(texts, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1));

        final Button speak = button(context, str("morphe_music_lyrics_study_speak_word"));
        speak.setOnClickListener(v -> speaker.speak(word.word()));
        row.addView(speak, buttonParams());
        final Button remove = button(context, str("morphe_music_lyrics_vocabulary_remove"));
        remove.setOnClickListener(v -> {
            VocabularyStore.remove(word.word());
            list.removeView(row);
            if (list.getChildCount() == 0) {
                fill(context, list, speaker, quiz);
            }
        });
        row.addView(remove, buttonParams());
        return row;
    }

    private static LinearLayout.LayoutParams buttonParams() {
        final LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, Dim.dp(44));
        params.setMarginStart(Dim.dp8);
        return params;
    }

    private static Button button(Context context, String label) {
        final Button button = LyricsViewSupport.pillButton(context, label,
                ThemeUtils.getCancelOrNeutralButtonTextColor(),
                ThemeUtils.getCancelOrNeutralButtonBackgroundColor(), () -> { });
        button.setPaddingRelative(Dim.dp12, 0, Dim.dp12, 0);
        return button;
    }
}
