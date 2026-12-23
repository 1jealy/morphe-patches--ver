/*
 * Copyright 2026 Morphe.
 * https://github.com/MorpheApp/morphe-patches
 *
 * Modified version: adds Japanese study tools to the lyrics. Not part of the original Morphe patches.
 *
 * See the included NOTICE file for GPLv3 Section 7 terms that apply to this code.
 */

package app.morphe.extension.music.patches.lyrics.ui;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PathMeasure;
import android.view.View;
import android.view.animation.LinearInterpolator;

import java.util.ArrayList;
import java.util.List;

import app.morphe.extension.music.patches.lyrics.study.KanjiDictionary;
import app.morphe.extension.shared.theme.ThemeUtils;

/** Draws a kanji stroke by stroke, in the order it is written. A tap starts it again. */
final class KanjiStrokeView extends View {

    private static final long STROKE_MS = 550;
    /** The strokes are drawn as thick as the ones of KanjiVG, on a square of 109. */
    private static final float STROKE_WIDTH = KanjiDictionary.GRID * 4f / 109;

    private final List<Path> strokes = new ArrayList<>();
    private final float[] lengths;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path partial = new Path();
    private final PathMeasure measure = new PathMeasure();
    private final ValueAnimator animator;
    /** How many strokes are drawn, with the part of the one being drawn. */
    private float drawn;

    /** @param points From {@link KanjiDictionary#strokes}. */
    KanjiStrokeView(Context context, List<int[]> points) {
        super(context);
        lengths = new float[points.size()];
        for (int[] stroke : points) {
            final Path path = new Path();
            path.moveTo(stroke[0], stroke[1]);
            for (int i = 2; i < stroke.length; i += 6) {
                path.cubicTo(stroke[i], stroke[i + 1], stroke[i + 2], stroke[i + 3], stroke[i + 4], stroke[i + 5]);
            }
            measure.setPath(path, false);
            lengths[strokes.size()] = measure.getLength();
            strokes.add(path);
        }
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setStrokeJoin(Paint.Join.ROUND);
        paint.setStrokeWidth(STROKE_WIDTH);
        drawn = strokes.size();
        animator = ValueAnimator.ofFloat(0, strokes.size());
        animator.setDuration(STROKE_MS * strokes.size());
        animator.setInterpolator(new LinearInterpolator());
        animator.addUpdateListener(animation -> {
            drawn = (float) animation.getAnimatedValue();
            invalidate();
        });
        setOnClickListener(v -> play());
    }

    void play() {
        animator.cancel();
        animator.start();
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        play();
    }

    @Override
    protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        animator.cancel();
        drawn = strokes.size();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        final float side = Math.min(getWidth(), getHeight());
        canvas.save();
        canvas.translate((getWidth() - side) / 2, (getHeight() - side) / 2);
        canvas.scale(side / KanjiDictionary.GRID, side / KanjiDictionary.GRID);
        // The whole character shows faintly where the next strokes go.
        paint.setColor(ThemeUtils.getDialogFaintColor());
        for (int i = (int) drawn; i < strokes.size(); i++) {
            canvas.drawPath(strokes.get(i), paint);
        }
        paint.setColor(ThemeUtils.getDialogTextColor());
        for (int i = 0; i < strokes.size() && i < (int) drawn; i++) {
            canvas.drawPath(strokes.get(i), paint);
        }
        final int current = (int) drawn;
        if (current < strokes.size() && drawn > current) {
            partial.reset();
            measure.setPath(strokes.get(current), false);
            measure.getSegment(0, lengths[current] * (drawn - current), partial, true);
            canvas.drawPath(partial, paint);
        }
        canvas.restore();
    }
}
