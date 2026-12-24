/*
 * Copyright 2026 Morphe.
 * https://github.com/MorpheApp/morphe-patches
 *
 * Modified version: adds Japanese study tools to the lyrics. Not part of the original Morphe patches.
 *
 * See the included NOTICE file for GPLv3 Section 7 terms that apply to this code.
 */

package app.morphe.extension.music.patches.lyrics.ui;

import android.content.Context;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

import app.morphe.extension.shared.theme.ThemeUtils;
import app.morphe.extension.shared.ui.CustomDialog;
import app.morphe.extension.shared.ui.Dim;
import app.morphe.extension.shared.ui.SheetBottomDialog;

/** The parts that the pages of the study screen are made of. */
final class StudyViews {

    private static final int BUTTON_HEIGHT_DP = 44;

    private final Context context;

    private static final int MIN_LABEL_SP = 9;
    private static final int MAX_LABEL_SP = 14;

    StudyViews(Context context) {
        this.context = context;
    }

    LinearLayout row() {
        final LinearLayout row = new LinearLayout(context);
        row.setGravity(Gravity.CENTER_VERTICAL);
        return row;
    }

    LinearLayout column() {
        final LinearLayout column = new LinearLayout(context);
        column.setOrientation(LinearLayout.VERTICAL);
        return column;
    }

    LinearLayout.LayoutParams weighted() {
        return new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1);
    }

    /** For a button as wide as its label. */
    LinearLayout.LayoutParams wrapped() {
        final LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, Dim.dp(BUTTON_HEIGHT_DP));
        params.setMarginEnd(Dim.dp8);
        return params;
    }

    Button pill(String label, boolean accent, Runnable action) {
        final Button button = LyricsViewSupport.pillButton(context, label,
                accent ? ThemeUtils.getOkButtonTextColor() : ThemeUtils.getCancelOrNeutralButtonTextColor(),
                accent ? ThemeUtils.getOkButtonBackgroundColor()
                        : ThemeUtils.getCancelOrNeutralButtonBackgroundColor(), action);
        button.setPaddingRelative(Dim.dp12, 0, Dim.dp12, 0);
        return button;
    }

    /** Buttons in a row share its width. */
    Button addAction(LinearLayout row, String label, boolean accent, Runnable action) {
        final Button button = pill(label, accent, action);
        button.setPaddingRelative(Dim.dp8, 0, Dim.dp8, 0);
        // A long label gets smaller letters rather than a second line, which does not fit the button.
        button.setMaxLines(1);
        button.setAutoSizeTextTypeUniformWithConfiguration(
                MIN_LABEL_SP, MAX_LABEL_SP, 1, TypedValue.COMPLEX_UNIT_SP);
        final LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(0, Dim.dp(BUTTON_HEIGHT_DP), 1);
        if (row.getChildCount() > 0) {
            params.setMarginStart(Dim.dp8);
        }
        row.addView(button, params);
        return button;
    }

    LinearLayout addActions(LinearLayout to) {
        final LinearLayout actions = row();
        actions.setPadding(0, Dim.dp12, 0, Dim.dp4);
        to.addView(actions);
        return actions;
    }

    TextView addText(LinearLayout to, CharSequence text, float sizeSp) {
        return add(to, CustomDialog.createText(context, text, sizeSp));
    }

    TextView addBold(LinearLayout to, CharSequence text, float sizeSp) {
        return add(to, CustomDialog.createBoldText(context, text, sizeSp));
    }

    TextView addSecondary(LinearLayout to, CharSequence text, float sizeSp) {
        return add(to, CustomDialog.createSecondaryText(context, text, sizeSp));
    }

    private TextView add(LinearLayout to, TextView view) {
        view.setPadding(0, Dim.dp4, 0, 0);
        to.addView(view);
        return view;
    }

    void addSection(LinearLayout to, String title) {
        to.addView(SheetBottomDialog.createDivider(context));
        to.addView(CustomDialog.createSectionTitle(context, title));
    }

    void addEmpty(LinearLayout to, String text) {
        to.addView(CustomDialog.createEmptyText(context, text));
    }

    /** A row of a list that opens a page, with room for buttons at its end. */
    LinearLayout addEntry(LinearLayout to, CharSequence first, CharSequence second, Runnable onClick) {
        final LinearLayout row = row();
        row.setMinimumHeight(Dim.dp(56));
        row.setPadding(0, Dim.dp4, 0, Dim.dp4);
        final LinearLayout texts = column();
        texts.setMinimumHeight(Dim.dp48);
        texts.setGravity(Gravity.CENTER_VERTICAL);
        texts.setBackgroundResource(ThemeUtils.getThemeResourceId(
                context, android.R.attr.selectableItemBackground));
        texts.setOnClickListener(v -> onClick.run());
        texts.addView(CustomDialog.createBoldText(context, first, 16));
        if (second.length() > 0) {
            texts.addView(CustomDialog.createSecondaryText(context, second, 14));
        }
        row.addView(texts, weighted());
        to.addView(row);
        return row;
    }

    /** A button at the end of a row. */
    Button addEntryAction(LinearLayout row, String label, boolean accent, Runnable action) {
        final Button button = pill(label, accent, action);
        final LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, Dim.dp(BUTTON_HEIGHT_DP));
        params.setMarginStart(Dim.dp8);
        row.addView(button, params);
        return button;
    }

    /** How much of something is done, from 0 to 1. */
    LinearLayout addProgress(LinearLayout to, float share) {
        final LinearLayout bar = row();
        bar.setBackground(CustomDialog.createRoundedBackground(4, ThemeUtils.getDialogFaintColor()));
        bar.setClipToOutline(true);
        final View done = new View(context);
        done.setBackgroundColor(ThemeUtils.getOkButtonBackgroundColor());
        bar.addView(done, new LinearLayout.LayoutParams(0, Dim.dp8, clampShare(share)));
        bar.addView(new View(context), new LinearLayout.LayoutParams(0, Dim.dp8, 1 - clampShare(share)));
        final LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, Dim.dp8);
        params.setMargins(0, Dim.dp8, 0, Dim.dp8);
        to.addView(bar, params);
        return bar;
    }

    static void updateProgress(LinearLayout bar, float share) {
        if (bar.getChildCount() < 2) {
            return;
        }
        final float clamped = clampShare(share);
        final LinearLayout.LayoutParams doneParams = (LinearLayout.LayoutParams) bar.getChildAt(0).getLayoutParams();
        final LinearLayout.LayoutParams restParams = (LinearLayout.LayoutParams) bar.getChildAt(1).getLayoutParams();
        doneParams.weight = clamped;
        restParams.weight = 1 - clamped;
        bar.requestLayout();
    }

    private static float clampShare(float share) {
        return Math.max(0f, Math.min(1f, share));
    }
}
