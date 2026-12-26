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
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.text.TextUtils;
import android.view.Gravity;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.Nullable;

import java.util.ArrayList;
import java.util.List;

import app.morphe.extension.music.patches.lyrics.study.JapaneseSpeaker;
import app.morphe.extension.music.patches.lyrics.study.SongVocabulary.LineWord;
import app.morphe.extension.music.patches.lyrics.study.VocabularyStore;
import app.morphe.extension.music.patches.lyrics.ui.PopupPlace.Span;
import app.morphe.extension.shared.Utils;
import app.morphe.extension.shared.theme.ThemeUtils;
import app.morphe.extension.shared.ui.CustomDialog;
import app.morphe.extension.shared.ui.Dim;

/**
 * What a tapped word of the lyrics means, in a small bubble next to it. It is part of the lyrics
 * panel instead of a window of its own, so nothing behind it is dimmed or stops working.
 */
final class StudyWordPopup extends LinearLayout {

    private static final int WIDTH_DP = 288;
    private static final int ARROW_PX = Dim.dp8;
    private static final int CORNER_PX = Dim.dp16;

    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint edge = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path shape = new Path();
    private final StudyViews views;
    private final JapaneseSpeaker speaker;
    private int arrowX;
    private boolean arrowDown;

    private StudyWordPopup(Context context) {
        super(context);
        views = new StudyViews(context);
        speaker = new JapaneseSpeaker(context);
        setOrientation(VERTICAL);
        setWillNotDraw(false);
        // Touches between the buttons must not reach the lyrics.
        setClickable(true);
        final int background = ThemeUtils.getDialogBackgroundColor();
        // The lyrics can be on the same color.
        fill.setColor(Utils.isDarkModeEnabled() ? Utils.adjustColorBrightness(background, 1.18f) : background);
        edge.setStyle(Paint.Style.STROKE);
        edge.setStrokeWidth(Dim.dp1);
        edge.setColor(ThemeUtils.getDialogFaintColor());
    }

    /**
     * @param play Null if the lyrics have no times.
     * @param more Opens the study screen with the word.
     */
    static StudyWordPopup ofWord(Context context, LineWord word, String song, String line,
                                 @Nullable Runnable play, Runnable more) {
        final StudyWordPopup popup = new StudyWordPopup(context);
        popup.addWord(word);
        final LinearLayout actions = popup.views.addActions(popup);
        popup.addAction(actions, "morphe_music_lyrics_study_speak_word",
                () -> popup.speaker.speak(word.word().surface()));
        if (!word.grammar()) {
            popup.addSave(actions, word, song, line);
        }
        if (play != null) {
            popup.addAction(actions, "morphe_music_lyrics_study_popup_play", play);
        }
        popup.addAction(actions, "morphe_music_lyrics_study_popup_more", more);
        return popup;
    }

    /** The words of a line cannot be told apart before the dictionary is downloaded. */
    static StudyWordPopup ofMissingDictionary(Context context, @Nullable Runnable play, Runnable study) {
        final StudyWordPopup popup = new StudyWordPopup(context);
        popup.views.addText(popup, str("morphe_music_lyrics_study_dictionary_needed"), 14);
        final LinearLayout actions = popup.views.addActions(popup);
        if (play != null) {
            popup.addAction(actions, "morphe_music_lyrics_study_popup_play", play);
        }
        popup.views.addAction(actions, str("morphe_music_lyrics_study_title"), true, study);
        return popup;
    }

    /** An empty bubble for {@link #addItem}. */
    static StudyWordPopup ofMenu(Context context) {
        return new StudyWordPopup(context);
    }

    void addItem(String label, Runnable action) {
        final TextView item = CustomDialog.createText(getContext(), label, 16);
        item.setGravity(Gravity.CENTER_VERTICAL);
        item.setMinHeight(Dim.dp48);
        item.setBackgroundResource(ThemeUtils.getThemeResourceId(
                getContext(), android.R.attr.selectableItemBackground));
        item.setOnClickListener(v -> action.run());
        addView(item, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
    }

    private void addWord(LineWord word) {
        final LinearLayout head = views.row();
        head.setBaselineAligned(true);
        head.setGravity(Gravity.TOP);
        head.addView(CustomDialog.createBoldText(getContext(), word.word().surface(), 20));
        final TextView reading = CustomDialog.createSecondaryText(getContext(), word.word().hangul(), 15);
        reading.setPaddingRelative(Dim.dp8, 0, 0, 0);
        head.addView(reading, views.weighted());
        addView(head);

        final String meaning = word.meaning();
        final TextView shown = views.addText(this, meaning.isEmpty()
                ? str("morphe_music_lyrics_study_not_in_dictionary") : meaning, meaning.isEmpty() ? 14 : 16);
        shown.setMaxLines(3);
        shown.setEllipsize(TextUtils.TruncateAt.END);

        final List<String> about = new ArrayList<>();
        about.add(StudyMarks.typeName(word.word().type()));
        if (!word.grammar() && !word.word().base().equals(word.word().surface())) {
            about.add(str("morphe_music_lyrics_study_base_form", word.word().base()));
        }
        if (word.level() > 0) {
            about.add("JLPT N" + word.level());
        }
        views.addSecondary(this, String.join(" · ", about), 12);
    }

    private void addSave(LinearLayout actions, LineWord word, String song, String line) {
        final Button[] button = new Button[1];
        button[0] = addAction(actions, "morphe_music_lyrics_study_save", () -> {
            StudyMarks.applyToggleSaved(word, song, line);
            showSaved(button[0], word);
        });
        showSaved(button[0], word);
    }

    private static void showSaved(Button button, LineWord word) {
        final boolean saved = VocabularyStore.contains(word.key());
        button.setText(str(saved ? "morphe_music_lyrics_study_saved" : "morphe_music_lyrics_study_save"));
        CustomDialog.setButtonColors(button, saved);
    }

    private Button addAction(LinearLayout actions, String label, Runnable action) {
        final Button button = views.addAction(actions, str(label), false, action);
        button.setPaddingRelative(Dim.dp4, 0, Dim.dp4, 0);
        return button;
    }

    /**
     * Sets the size and the place in the panel. Uses left margins, as x does not depend on the
     * direction of the language.
     *
     * @param touchX  Where the word was tapped.
     * @param line    The line with the word, which stays visible with its translation.
     * @param singing The line being sung, which stays visible too if there is room. Null if there is none.
     * @param free    Where the bubble may be.
     */
    void place(int panelWidth, int touchX, Span line, @Nullable Span singing, Span free) {
        final int width = Math.min(Dim.dp(WIDTH_DP), panelWidth - 2 * Dim.dp8);
        final int padding = Dim.dp16;
        setPadding(padding, Dim.dp12 + ARROW_PX, padding, Dim.dp12);
        measure(MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED));
        final int height = getMeasuredHeight();
        final int top = PopupPlace.topFor(height, line, singing, free);
        arrowDown = top < line.top();
        if (arrowDown) {
            setPadding(padding, Dim.dp12, padding, Dim.dp12 + ARROW_PX);
        }
        final int left = Math.max(Dim.dp8, Math.min(panelWidth - width - Dim.dp8, touchX - width / 2));
        arrowX = Math.max(CORNER_PX + ARROW_PX, Math.min(width - CORNER_PX - ARROW_PX, touchX - left));
        final FrameLayout.LayoutParams params =
                new FrameLayout.LayoutParams(width, height, Gravity.TOP | Gravity.LEFT);
        params.leftMargin = left;
        params.topMargin = top;
        setLayoutParams(params);
    }

    @Override
    protected void onSizeChanged(int width, int height, int oldWidth, int oldHeight) {
        super.onSizeChanged(width, height, oldWidth, oldHeight);
        final float inset = Dim.dp1 / 2f;
        final float top = arrowDown ? inset : ARROW_PX;
        final float bottom = arrowDown ? height - ARROW_PX : height - inset;
        shape.reset();
        shape.addRoundRect(inset, top, width - inset, bottom, CORNER_PX, CORNER_PX, Path.Direction.CW);
        final Path arrow = new Path();
        final float base = arrowDown ? bottom - 1 : top + 1;
        arrow.moveTo(arrowX - ARROW_PX, base);
        arrow.lineTo(arrowX, arrowDown ? height - inset : inset);
        arrow.lineTo(arrowX + ARROW_PX, base);
        arrow.close();
        shape.op(arrow, Path.Op.UNION);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        canvas.drawPath(shape, fill);
        canvas.drawPath(shape, edge);
        super.onDraw(canvas);
    }

    @Override
    protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        speaker.shutdown();
    }
}
