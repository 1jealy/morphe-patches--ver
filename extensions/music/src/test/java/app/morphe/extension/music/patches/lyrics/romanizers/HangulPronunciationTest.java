/*
 * Copyright 2026 Morphe.
 * https://github.com/MorpheApp/morphe-patches
 *
 * Modified version: tests of the Hangul readings and study tools. Not part of the original Morphe patches.
 *
 * See the included NOTICE file for GPLv3 Section 7 terms that apply to this code.
 */

package app.morphe.extension.music.patches.lyrics.romanizers;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;

import org.junit.AfterClass;
import org.junit.BeforeClass;
import org.junit.Test;

import java.util.List;

import app.morphe.extension.music.patches.lyrics.LyricsTestEnv;
import app.morphe.extension.music.settings.Settings;

public class HangulPronunciationTest {

    @BeforeClass
    public static void setUp() {
        LyricsTestEnv.bootstrap();
        Settings.LYRICS_HANGUL_LONG_VOWELS.save(true);
    }

    @AfterClass
    public static void tearDown() {
        Settings.LYRICS_HANGUL_LONG_VOWELS.save(false);
    }

    private static String kana(String kana) {
        return HangulPronunciation.fromKana(kana);
    }

    @Test
    public void readsPlainRows() {
        assertEquals("카키쿠케코", kana("かきくけこ"));
        assertEquals("가기구게고", kana("がぎぐげご"));
        assertEquals("사시스세소", kana("さしすせそ"));
        assertEquals("자지즈제조", kana("ざじずぜぞ"));
        assertEquals("타치츠테토", kana("たちつてと"));
        assertEquals("하히후헤호", kana("はひふへほ"));
        assertEquals("라리루레로", kana("らりるれろ"));
        assertEquals("야유요와오", kana("やゆよわを"));
    }

    @Test
    public void readsGlides() {
        assertEquals("쿄자", kana("きょじゃ"));
        assertEquals("샤슈쇼차추초", kana("しゃしゅしょちゃちゅちょ"));
        assertEquals("뉴료표", kana("にゅりょぴょ"));
    }

    @Test
    public void readsLoanwords() {
        assertEquals("파피페포", kana("ファフィフェフォ"));
        assertEquals("티디체셰제", kana("ティディチェシェジェ"));
        assertEquals("코오히이", kana("コーヒー"));
    }

    @Test
    public void nClosesTheSyllableBeforeIt() {
        assertEquals("신분", kana("しんぶん"));
        assertEquals("콘나", kana("こんな"));
        assertEquals("응", kana("ん"));
    }

    @Test
    public void nBeforeVowelIsNotTheNaRow() {
        assertEquals("킨엔", kana("きんえん"));
        assertEquals("키넨", kana("きねん"));
        assertEquals("혼야", kana("ほんや"));
    }

    @Test
    public void smallTsuClosesTheSyllableBeforeIt() {
        assertEquals("킷테", kana("きって"));
        assertEquals("맛차", kana("まっちゃ"));
        assertEquals("잣시", kana("ざっし"));
        assertEquals("갓코우", kana("がっこう"));
    }

    @Test
    public void leavesLongVowelsOut() {
        Settings.LYRICS_HANGUL_LONG_VOWELS.save(false);
        try {
            assertEquals("토쿄", kana("とうきょう"));
            assertEquals("갓코", kana("がっこう"));
            assertEquals("코히", kana("コーヒー"));
            assertEquals("게이무", kana("ゲーム"));
            assertEquals("센세이", kana("せんせい"));
            assertEquals("이이", kana("いい"));
            assertEquals("아오이", kana("あおい"));
            assertEquals("토쿄", HangulPronunciation.fromRomaji("Tōkyō", null));
            // The う of a verb is said, whether the word is read whole or in pieces.
            assertEquals("오모우", HangulPronunciation.fromRomaji("omo'u", null));
            assertArrayEquals(new String[]{"오모", "우"}, HangulPronunciation.convertPieces(List.of("omo", "'u")));
            assertArrayEquals(new String[]{"코", "", "엔"}, HangulPronunciation.convertPieces(List.of("ko", "u", "en")));
        } finally {
            Settings.LYRICS_HANGUL_LONG_VOWELS.save(true);
        }
    }

    @Test
    public void keepsLatinWordsOfTheLine() {
        assertEquals("Hello 토모다치", HangulPronunciation.fromRomaji("Hello tomodachi", "Hello 友達"));
        // "no" and "to" also spell Japanese syllables.
        assertEquals("no 와타시", HangulPronunciation.fromRomaji("no watashi", "no 私"));
        assertEquals("street", HangulPronunciation.fromRomaji("street", null));
    }

    @Test
    public void readsMacronsAndCapitals() {
        assertEquals("토오쿄오", HangulPronunciation.fromRomaji("Tōkyō", null));
    }

    @Test
    public void keepsPunctuationAndSpaces() {
        assertEquals("하이, 소우!", HangulPronunciation.fromRomaji("hai, sou!", null));
    }

    @Test
    public void offsetsFollowTheSyllables() {
        HangulPronunciation.Converted converted = HangulPronunciation.convert("kin no", null);
        assertEquals("킨 노", converted.text());
        // k i n _ n o end: the n has no text of its own and maps to the end of 킨.
        assertArrayEquals(new int[]{0, 0, 1, 1, 2, 2, 3}, converted.offsets());
    }

    @Test
    public void timedSyllablesAreJoinedIntoWords() {
        assertEquals("혼 오 캇타", HangulPronunciation.fromRomaji(
                HangulPronunciation.joinSyllables("hon o ka t ta", "hon o katta"), null));
        // The two disagree, so only the lone consonants are joined.
        assertEquals("호 오 캇타", HangulPronunciation.fromRomaji(
                HangulPronunciation.joinSyllables("ho o ka t ta", "something else"), null));
        assertEquals("혼 오", HangulPronunciation.fromRomaji(
                HangulPronunciation.joinSyllables("ho n o", null), null));
    }

    @Test
    public void piecesOfOneWordShareASyllable() {
        assertArrayEquals(new String[]{"신", "", "부"},
                HangulPronunciation.convertPieces(List.of("shi", "n", "bu")));
        assertArrayEquals(new String[]{"킷", "", "테"},
                HangulPronunciation.convertPieces(List.of("ki", "t", "te")));
        // 本 and を are two pieces, so the n is never read together with the vowel after it.
        assertArrayEquals(new String[]{"혼", "오"},
                HangulPronunciation.convertPieces(List.of("hon", "o")));
    }
}
