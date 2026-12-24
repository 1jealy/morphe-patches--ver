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
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import org.junit.BeforeClass;
import org.junit.Test;

import java.io.File;
import java.io.FileInputStream;
import java.util.List;

import app.morphe.extension.music.patches.lyrics.LyricsTestEnv;
import app.morphe.extension.music.patches.lyrics.romanizers.JapaneseWordAnalyzer.StudyWord;
import app.morphe.extension.music.patches.lyrics.romanizers.JapaneseWordAnalyzer.WordType;
import app.morphe.extension.music.patches.lyrics.study.JapaneseDictionary.Entry;
import app.morphe.extension.music.patches.lyrics.study.KanjiDictionary.Kanji;
import app.morphe.extension.music.patches.lyrics.study.SongVocabulary.LineWord;

/** Reads the files that the patch puts in the app. */
public class StudyDictionaryTest {

    private static JapaneseDictionary words;
    private static KanjiDictionary kanji;

    @BeforeClass
    public static void open() {
        LyricsTestEnv.bootstrap();
        File root = new File("").getAbsoluteFile();
        final String data = "patches/src/main/resources/lyricsstudydata";
        while (root != null && !new File(root, data).isDirectory()) {
            root = root.getParentFile();
        }
        final File directory = new File(root, data);
        StudyData.source = name -> new FileInputStream(new File(directory, name));
        words = StudyData.words();
        kanji = StudyData.kanji();
    }

    @Test
    public void wordsAreFoundBySpellingAndByReading() {
        assertEquals("儚い", words.lookUp("儚い").get(0).key());
        assertEquals("儚い", words.lookUp("はかない").get(0).key());
        assertTrue(words.lookUp("そんなことばはない").isEmpty());
        assertTrue(words.lookUp("").isEmpty());
        // The ends of the list, where a search goes wrong first.
        assertTrue(words.lookUp("\u0001").isEmpty());
        assertTrue(words.lookUp("\uFFFF").isEmpty());
    }

    @Test
    public void readingAndPartOfSpeechTellWordsApart() {
        assertEquals("하늘", words.find("空", "そら", WordType.NOUN).senses().get(0).split(", ")[0]);
        assertTrue(words.find("空", "から", WordType.NOUN).senses().get(0).contains("빔"));
        assertTrue(words.find("溢れる", "あふれる", WordType.VERB).brief().contains("넘치다"));
        assertEquals("飴", words.lookUp("飴").get(0).key());
    }

    @Test
    public void commonWordsInKanaAreTheOnesSongsMean() {
        assertEquals("物", words.find("もの", "もの", WordType.NOUN).key());
        assertEquals("雨", words.find("あめ", "あめ", WordType.NOUN).key());
        assertEquals("君", words.find("キミ", "きみ", WordType.PRONOUN).key());
        assertEquals("心", words.find("ココロ", "こころ", WordType.NOUN).key());
        assertEquals("為る", words.find("する", "する", WordType.VERB).key());
        assertNull(words.find("ぬるぽんた", "ぬるぽんた", WordType.NOUN));
    }

    @Test
    public void entriesHaveLevelsAndExamples() {
        final Entry promise = words.find("約束", "やくそく", WordType.NOUN);
        assertEquals(4, promise.level());
        assertFalse(promise.example().isEmpty());
        assertFalse(promise.exampleMeaning().isEmpty());
        assertTrue(promise.common());
        assertEquals("やくそく", promise.readings().get(0));
    }

    @Test
    public void kanjiHaveKoreanNamesAndReadings() {
        final Kanji dream = kanji.find("夢");
        assertEquals("꿈 몽", dream.meaning());
        assertEquals(13, dream.strokes());
        assertEquals("ム", dream.on().get(0).kana());
        assertEquals("ゆめ", dream.kun().get(0).kana());
        assertTrue(dream.kun().get(0).words().contains("꿈"));
        assertEquals("學", kanji.find("学").oldForm());
        assertEquals("", kanji.find("空").oldForm());
        assertNull(kanji.find("あ"));
        assertTrue(kanji.strokes("あ").isEmpty());
    }

    @Test
    public void kanjiNamesAreNotRepeated() {
        assertEquals("내릴 강, 항복할 항", kanji.find("降").meaning());
        assertEquals("꿈 몽", KanjiDictionary.names("꿈 몽"));
        assertEquals("즐길 락 / 노래 악", KanjiDictionary.names("즐길 락 / 노래 악"));
    }

    private static LineWord word(String surface, boolean expression) {
        return new LineWord(new StudyWord(surface, surface, "", "", WordType.OTHER, List.of(), ""),
                "", null, "", expression);
    }

    @Test
    public void wordOfALineIsFoundByItsLetter() {
        final String line = "君と、 歩いた 君";
        final List<LineWord> split = List.of(word("君", false), word("と", false),
                word("歩いた君", true), word("歩いた", false), word("君", false));
        assertSame(split.get(0), SongVocabulary.wordAt(split, line, 0));
        assertSame(split.get(1), SongVocabulary.wordAt(split, line, 1));
        // The comma.
        assertNull(SongVocabulary.wordAt(split, line, 2));
        assertSame(split.get(3), SongVocabulary.wordAt(split, line, 3));
        assertSame(split.get(3), SongVocabulary.wordAt(split, line, 5));
        // The same word again is the second one.
        assertSame(split.get(4), SongVocabulary.wordAt(split, line, 6));
        assertNull(SongVocabulary.wordAt(split, line, 7));
    }

    @Test
    public void strokesMatchTheirCountAndStayOnTheGrid() {
        for (String character : KanjiDictionary.charactersOf("夢涙空恋学心花風月星雨雪海声歌君僕愛笑泣")) {
            final List<int[]> strokes = kanji.strokes(character);
            assertEquals(character, kanji.find(character).strokes(), strokes.size());
            for (int[] stroke : strokes) {
                assertEquals(2, stroke.length % 6);
                assertTrue(stroke.length > 2);
                for (int value : stroke) {
                    assertTrue(value >= 0 && value < KanjiDictionary.GRID);
                }
            }
        }
        // 一 is one stroke from left to right.
        final int[] one = kanji.strokes("一").get(0);
        assertTrue(one[0] < 60 && one[one.length - 2] > 190);
    }

    @Test
    public void onlyKanjiAreTakenFromAText() {
        assertEquals(List.of("夢", "見", "花"), KanjiDictionary.charactersOf("夢を見た花、夢ー々 abc"));
    }

    @Test
    public void savedWordsAreFoundAgain() {
        final var saved = new VocabularyStore.SavedWord("儚い", "はかない", "덧없다", "");
        assertNotNull(SongVocabulary.ofSaved(saved, words).entry());
        assertEquals("儚い", SongVocabulary.ofSaved(saved, words).key());
        final var name = new VocabularyStore.SavedWord("ぬるぽんた", "ぬるぽんた", "이름", "");
        assertNull(SongVocabulary.ofSaved(name, words).entry());
        assertEquals("ぬるぽんた", SongVocabulary.ofSaved(name, words).key());
    }
}
