/*
 * Copyright 2026 Morphe.
 * https://github.com/MorpheApp/morphe-patches
 *
 * Modified version: adds Japanese study tools to the lyrics. Not part of the original Morphe patches.
 *
 * See the included NOTICE file for GPLv3 Section 7 terms that apply to this code.
 */

package app.morphe.extension.music.patches.lyrics.ui;

import androidx.annotation.Nullable;

/** Finds the side of a tapped line that a popup opens on. */
final class PopupPlace {

    /** The part of the panel a popup or a line takes up, from top to bottom. */
    record Span(int top, int bottom) {
        boolean overlaps(Span other) {
            return top < other.bottom && other.top < bottom;
        }
    }

    private PopupPlace() {
    }

    /** Above the line if there is a choice, as the lines there have been sung already. */
    static int topFor(int height, Span line, @Nullable Span singing, Span free) {
        final int above = line.top() - height;
        final int below = line.bottom();
        final boolean fitsAbove = above >= free.top();
        final boolean fitsBelow = below + height <= free.bottom();
        if (fitsAbove && fitsBelow) {
            final boolean hidesSinging = singing != null
                    && singing.overlaps(new Span(above, line.top()))
                    && !singing.overlaps(new Span(below, below + height));
            return hidesSinging ? below : above;
        }
        if (fitsAbove || fitsBelow) {
            return fitsAbove ? above : below;
        }
        return Math.max(free.top(), Math.min(below, free.bottom() - height));
    }
}
