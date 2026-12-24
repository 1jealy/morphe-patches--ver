/*
 * Copyright 2026 Morphe.
 * https://github.com/MorpheApp/morphe-patches
 *
 * Modified version: tests of the Hangul readings and study tools. Not part of the original Morphe patches.
 *
 * See the included NOTICE file for GPLv3 Section 7 terms that apply to this code.
 */

package app.morphe.extension.music.patches.lyrics.study;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Before;
import org.junit.BeforeClass;
import org.junit.Test;

import app.morphe.extension.music.patches.lyrics.LyricsTestEnv;
import app.morphe.extension.music.patches.lyrics.study.VocabularyStore.SavedWord;
import app.morphe.extension.music.settings.Settings;

public class StudyToolsTest {

    @BeforeClass
    public static void setUpEnv() {
        LyricsTestEnv.bootstrap();
    }

    @Before
    public void clear() {
        Settings.LYRICS_VOCABULARY.save("");
    }

    @Test
    public void savedWordsSurviveAndNewestIsFirst() {
        assertTrue(VocabularyStore.add(new SavedWord("本", "ほん", "책", "Song")));
        assertTrue(VocabularyStore.add(new SavedWord("読む", "よむ", "읽다", "Song")));
        assertEquals("読む", VocabularyStore.words().get(0).word());
        assertEquals("책", VocabularyStore.words().get(1).meaning());
        assertTrue(VocabularyStore.contains("本"));

        VocabularyStore.remove("本");
        assertFalse(VocabularyStore.contains("本"));
        assertEquals(1, VocabularyStore.words().size());
    }

    @Test
    public void savingAWordAgainReplacesIt() {
        VocabularyStore.add(new SavedWord("本", "ほん", "", ""));
        VocabularyStore.add(new SavedWord("本", "ほん", "책", ""));
        assertEquals(1, VocabularyStore.words().size());
        assertEquals("책", VocabularyStore.words().get(0).meaning());
    }

    @Test
    public void fullListRefusesNewWords() {
        final StringBuilder json = new StringBuilder("[");
        for (int i = 0; i < VocabularyStore.MAX_WORDS; i++) {
            json.append(i == 0 ? "" : ",").append("{\"w\":\"w").append(i).append("\"}");
        }
        Settings.LYRICS_VOCABULARY.save(json.append(']').toString());
        assertFalse(VocabularyStore.add(new SavedWord("本", "ほん", "", "")));
        assertTrue(VocabularyStore.add(new SavedWord("w5", "", "", "")));
        assertEquals(VocabularyStore.MAX_WORDS, VocabularyStore.words().size());
    }

    @Test
    public void damagedListIsEmpty() {
        assertTrue(VocabularyStore.parse("{not json").isEmpty());
    }

    @Test
    public void copyIsTabSeparated() {
        assertEquals("本\tほん\t책 한 권\n", VocabularyStore.toTabSeparated(
                java.util.List.of(new SavedWord("本", "ほん", "책\t한 권", ""))));
    }

    @Test
    public void searchTermsAreEncoded() {
        assertEquals("https://www.google.com/search?q=A%26B%20C%20lyrics",
                LyricsWebSearch.searchUrl("A&B", "C", "lyrics"));
        assertTrue(LyricsWebSearch.isKorean("ko"));
        assertTrue(LyricsWebSearch.isKorean("ko-KR"));
        assertFalse(LyricsWebSearch.isKorean("kok"));
    }

    @Test
    public void fullListGraduatesLearnedWordsFirst() {
        Settings.LYRICS_KNOWN_WORDS.save("");
        final StringBuilder json = new StringBuilder("[");
        for (int i = 0; i < VocabularyStore.MAX_WORDS; i++) {
            final int step = i == VocabularyStore.MAX_WORDS - 1 ? ReviewSchedule.LEARNED_STEP : 0;
            json.append(i == 0 ? "" : ",").append("{\"w\":\"w").append(i).append("\",\"n\":").append(step)
                    .append(",\"d\":20000,\"x\":0}");
        }
        Settings.LYRICS_VOCABULARY.save(json.append(']').toString());
        assertTrue(VocabularyStore.add(new SavedWord("新", "しん", "새롭다", "Song")));
        assertEquals(VocabularyStore.MAX_WORDS, VocabularyStore.words().size());
        assertTrue(VocabularyStore.contains("新"));
        assertFalse(VocabularyStore.contains("w" + (VocabularyStore.MAX_WORDS - 1)));
        assertEquals(KnownWords.State.KNOWN, KnownWords.stateOf("w" + (VocabularyStore.MAX_WORDS - 1), 0));
    }

    @Test
    public void graduateLearnedClearsOnlyLearnedEntriesAndPromotesWords() {
        Settings.LYRICS_KNOWN_WORDS.save("");
        final SavedWord learned = new SavedWord(VocabularyStore.Kind.WORD, "夢", "夢", "ゆめ", "꿈", "S", "L",
                ReviewSchedule.LEARNED_STEP, 20000, 0);
        final SavedWord active = new SavedWord(VocabularyStore.Kind.WORD, "空", "空", "そら", "하늘", "S", "L",
                1, 20000, 0);
        final SavedWord learnedKanji = new SavedWord(VocabularyStore.Kind.KANJI, "花", "花", "カ", "꽃 화", "S", "L",
                ReviewSchedule.LEARNED_STEP, 20000, 0);
        VocabularyStore.addAll(java.util.List.of(learned, active, learnedKanji));
        assertEquals(2, VocabularyStore.graduateLearned());
        assertFalse(VocabularyStore.contains("夢"));
        assertEquals(null, VocabularyStore.find(VocabularyStore.Kind.KANJI, "花"));
        assertTrue(VocabularyStore.contains("空"));
        assertEquals(KnownWords.State.KNOWN, KnownWords.stateOf("夢", 0));
    }

    @Test
    public void detailedCopyIncludesLineAndSong() {
        final SavedWord word = new SavedWord(VocabularyStore.Kind.WORD, "夢", "夢", "ゆめ", "꿈",
                "Song A", "夢\tを見る", 0, 0, 0);
        assertEquals("夢\tゆめ\t꿈\t夢 を見る\tSong A\n",
                VocabularyStore.toDetailedTabSeparated(java.util.List.of(word)));
    }
}
