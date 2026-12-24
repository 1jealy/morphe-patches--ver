/*
 * Copyright 2026 Morphe.
 * https://github.com/MorpheApp/morphe-patches
 *
 * Modified version: tests of the Hangul readings and study tools. Not part of the original Morphe patches.
 *
 * See the included NOTICE file for GPLv3 Section 7 terms that apply to this code.
 */

package app.morphe.extension.music.patches.lyrics.ui;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

import app.morphe.extension.music.patches.lyrics.ui.PopupPlace.Span;

public class PopupPlaceTest {

    private static final Span FREE = new Span(50, 2000);

    @Test
    public void opensAboveTheLineWhereTheLinesHaveBeenSung() {
        assertEquals(600, PopupPlace.topFor(400, new Span(1000, 1200), null, FREE));
        // The line being sung is the one that was tapped, or is further away.
        assertEquals(600, PopupPlace.topFor(400, new Span(1000, 1200), new Span(1000, 1200), FREE));
        assertEquals(600, PopupPlace.topFor(400, new Span(1000, 1200), new Span(300, 500), FREE));
    }

    @Test
    public void opensBelowIfItWouldHideTheLineBeingSung() {
        assertEquals(1200, PopupPlace.topFor(400, new Span(1000, 1200), new Span(700, 900), FREE));
    }

    @Test
    public void opensOnTheSideWithRoom() {
        assertEquals(300, PopupPlace.topFor(400, new Span(100, 300), null, FREE));
        assertEquals(1300, PopupPlace.topFor(400, new Span(1700, 1900), new Span(1400, 1600), FREE));
    }

    @Test
    public void staysOnScreenNextToALineThatFillsIt() {
        assertEquals(1600, PopupPlace.topFor(400, new Span(100, 1950), null, FREE));
        assertEquals(50, PopupPlace.topFor(2500, new Span(100, 1950), null, FREE));
    }

    @Test
    public void lettersAreCountedWithoutSpaces() {
        assertEquals(0, LyricsTextUtils.lettersBefore("君と 歩いた", 0));
        assertEquals(2, LyricsTextUtils.lettersBefore("君と 歩いた", 3));
        assertEquals(3, LyricsTextUtils.lettersBefore("君と 歩いた", 4));
        assertEquals(5, LyricsTextUtils.lettersBefore("君と 歩いた", 99));
    }
}
