/*
 * Copyright 2026 Morphe.
 * https://github.com/MorpheApp/morphe-patches
 *
 * Modified version: tests of readings and web imports. Not part of the original Morphe patches.
 *
 * See the included NOTICE file for GPLv3 Section 7 terms that apply to this code.
 */

package app.morphe.extension.music.patches.lyrics.study;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.BeforeClass;
import org.junit.Test;

import java.util.List;

import app.morphe.extension.music.patches.lyrics.LyricsTestEnv;
import app.morphe.extension.music.patches.lyrics.model.TrackInfo;
import app.morphe.extension.music.patches.lyrics.study.WebLyricsMatcher.Match;

/** The lines are sentences written for this test. */
public class WebLyricsImportTest {

    private static final List<String> LINES = List.of(
            "台所でスープを温める",
            "窓の外は白い雪",
            "",
            "長靴を履いて出かけよう",
            "窓の外は白い雪",
            "隣の犬が吠えている");
    private static final List<String> SOUNDS = List.of(
            "다이도코로 데 스우푸 오 아타타메루",
            "마도 노 소토 와 시로이 유키",
            "",
            "나가구츠 오 하이테 데카케요우",
            "마도 노 소토 와 시로이 유키",
            "토나리 노 이누 가 호에테이루");

    @BeforeClass
    public static void setUp() {
        LyricsTestEnv.bootstrap();
    }

    private static Match match(String page, boolean selected) {
        return WebLyricsMatcher.match(LINES, SOUNDS, page, "ko", selected);
    }

    @Test
    public void readsLinesWrittenInThrees() {
        final Match match = match("""
                겨울 일기 번역해 봤어요
                2026. 12. 1. 10:20
                台所(だいどころ)でスープを温める
                다이도코로데 스-프오 아타타메루
                부엌에서 수프를 데워
                窓の外は白い雪
                마도노 소토와 시로이 유키
                창밖은 하얀 눈
                長靴を履いて出かけよう
                나가구쯔오 하이떼 데카케요-
                장화를 신고 나가자
                隣の犬が吠えている
                도나리노 이누가 호에떼이루
                옆집 개가 짖고 있어
                공감 12 댓글 3
                """, false);
        assertEquals(5, match.translationCount());
        assertEquals(5, match.readingCount());
        assertEquals("부엌에서 수프를 데워", match.translations().get(0));
        assertEquals("나가구쯔오 하이떼 데카케요-", match.readings().get(3));
        // Written once on the page, sung twice.
        assertEquals("창밖은 하얀 눈", match.translations().get(4));
        assertEquals("", match.translations().get(2));
        assertEquals("옆집 개가 짖고 있어", match.translations().get(5));
    }

    @Test
    public void aMisreadLineFollowsTheLayoutOfThePage() {
        // The dictionary reads this line in a way the page does not, so only its place tells.
        final List<String> sounds = new java.util.ArrayList<>(SOUNDS);
        sounds.set(3, "초우카 오 하쿠 코우슈츠");
        final Match match = WebLyricsMatcher.match(LINES, sounds, """
                台所でスープを温める
                다이도코로데 스프오 아타타메루
                부엌에서 수프를 데워
                窓の外は白い雪
                마도노 소토와 시로이 유키
                창밖은 하얀 눈
                長靴を履いて出かけよう
                나가구츠오 하이테 데카케요오
                장화를 신고 나가자
                """, "ko", false);
        assertEquals("나가구츠오 하이테 데카케요오", match.readings().get(3));
        assertEquals("장화를 신고 나가자", match.translations().get(3));
    }

    private static final String STANZAS = """
            겨울 일기 가사 해석
            台所でスープを温める
            窓の外は白い雪[1]
            다이도코로데 스프오 아타타메루
            마도노 소토와 시로이 유키
            부엌에서 수프를 데워
            창밖은 하얀 눈[2]
            長靴を履いて出かけよう
            窓の外は白い雪
            隣の犬が吠えている
            나가구쯔오 하이떼 데카케요우
            마도노 소토와 시로이 유키
            도나리노 이누가 호에떼이루
            장화를 신고 나가자
            창밖은 하얀 눈
            옆집 개가 짖고 있어
            잘 보고 갑니다
            """;

    @Test
    public void readsStanzasInOneLanguageAfterTheOther() {
        final Match match = match(STANZAS, false);
        assertEquals(5, match.translationCount());
        assertEquals(5, match.readingCount());
        assertEquals("창밖은 하얀 눈", match.translations().get(1));
        assertEquals("나가구쯔오 하이떼 데카케요우", match.readings().get(3));
        assertEquals("옆집 개가 짖고 있어", match.translations().get(5));
    }

    @Test
    public void aStanzaWithALineMissingIsLeftOut() {
        final Match match = match(STANZAS.replace("부엌에서 수프를 데워\n", ""), false);
        assertEquals("", match.translations().get(0));
        assertEquals("장화를 신고 나가자", match.translations().get(3));
    }

    @Test
    public void readingsAreToldApartWithoutTheDictionary() {
        final Match match = WebLyricsMatcher.match(
                LINES, java.util.Collections.nCopies(LINES.size(), ""), STANZAS, "ko", false);
        assertEquals("다이도코로데 스프오 아타타메루", match.readings().get(0));
        assertEquals("부엌에서 수프를 데워", match.translations().get(0));
        assertEquals("옆집 개가 짖고 있어", match.translations().get(5));
    }

    @Test
    public void readsTranslationsAlone() {
        final Match match = match("""
                台所で スープを温める
                부엌에서 수프를 데워
                窓の外は白い雪
                창밖은 하얀 눈
                長靴を履いて、出かけよう
                장화를 신고 나가자
                """, false);
        assertEquals(4, match.translationCount());
        assertEquals(0, match.readingCount());
        assertEquals("", match.translations().get(5));
    }

    @Test
    public void readsBlocksOfEqualLength() {
        final Match match = match("""
                台所でスープを温める
                窓の外は白い雪
                長靴を履いて出かけよう
                窓の外は白い雪
                隣の犬が吠えている
                부엌에서 수프를 데워
                창밖은 하얀 눈
                장화를 신고 나가자
                창밖은 하얀 눈
                옆집 개가 짖고 있어
                """, false);
        assertEquals(5, match.translationCount());
        assertEquals("장화를 신고 나가자", match.translations().get(3));
    }

    @Test
    public void readsPagesWithoutTheOriginal() {
        final Match match = match("""
                다이도코로데 스프오 아타타메루
                부엌에서 수프를 데워
                마도노 소토와 시로이 유키
                창밖은 하얀 눈
                나가구츠오 하이테 데카케요오
                장화를 신고 나가자
                """, false);
        assertEquals("다이도코로데 스프오 아타타메루", match.readings().get(0));
        assertEquals("장화를 신고 나가자", match.translations().get(3));
    }

    @Test
    public void onePageLineCanHoldTwoLyricLines() {
        final Match match = match("""
                台所でスープを温める 窓の外は白い雪
                부엌에서 수프를 데우고 창밖은 하얀 눈
                長靴を履いて出かけよう
                장화를 신고 나가자
                """, false);
        assertEquals("부엌에서 수프를 데우고 창밖은 하얀 눈", match.translations().get(0));
        assertEquals("장화를 신고 나가자", match.translations().get(3));
    }

    @Test
    public void anotherPageGivesNothing() {
        final Match match = match("""
                오늘의 날씨와 생활 정보입니다
                내일은 전국이 대체로 맑겠습니다
                自転車の修理は駅前の店で
                자전거 수리는 역 앞 가게에서
                """, false);
        assertEquals(0, match.translationCount());
        assertEquals(0, match.readingCount());
    }

    @Test
    public void onlyAPageWithTheSameLyricsIsUsedWithoutAsking() {
        final Match same = match(STANZAS, false);
        assertEquals(100, same.matchedPercent());
        assertTrue(same.fits(100));

        // Two of the five lines are missing.
        final Match partly = match("""
                台所でスープを温める
                부엌에서 수프를 데워
                窓の外は白い雪
                창밖은 하얀 눈
                """, false);
        assertEquals(60, partly.matchedPercent());
        assertTrue(partly.fits(60));
        assertFalse(partly.fits(80));

        // All of the lyrics, but nothing to use.
        final Match originals = match(String.join("\n", LINES), false);
        assertEquals(100, originals.matchedPercent());
        assertFalse(originals.fits(80));

        // Recognized by its sound alone, which is not enough to go without asking.
        assertFalse(match("다이도코로데 스프오 아타타메루\n부엌에서 수프를 데워\n마도노 소토와 시로이 유키\n창밖은 하얀 눈\n"
                + "나가구츠오 하이테 데카케요오\n장화를 신고 나가자", false).fits(60));
    }

    @Test
    public void linesAlreadyTakenAreLeftOut() {
        final Match reading = match(STANZAS, false).only(false, true);
        assertEquals(0, reading.translationCount());
        assertEquals(5, reading.readingCount());
        assertTrue(reading.fits(80));
        assertFalse(reading.only(false, false).fits(80));
    }

    @Test
    public void onlyMarkedTextIsReadLineByLine() {
        final String text = "부엌에서 수프를 데워\n창밖은 하얀 눈\n장화를 신고 나가자\n창밖은 하얀 눈\n옆집 개가 짖고 있어";
        assertEquals(0, match(text, false).translationCount());
        assertEquals(5, match(text, true).translationCount());
        // One line short, so there is no telling which one is missing.
        assertEquals(0, match(text.substring(0, text.lastIndexOf('\n')), true).translationCount());
    }

    @Test
    public void anotherSpellingKeepsTheDictionaryReading() {
        // か written 가, held vowels left out and small っ doubled.
        assertEquals("gakkou de kare ni atta", WebReadingMerger.merge("각꼬데 가레니 앗따", "gakkou de kare ni atta"));
        assertEquals("nagagutsu o haite", WebReadingMerger.merge("나가구쯔오 하이떼", "nagagutsu o haite"));
    }

    @Test
    public void anotherWordReplacesTheDictionaryReading() {
        assertEquals("furusato no machi", WebReadingMerger.merge("후루사토노 마치", "kokyou no machi"));
        assertEquals("furusato no fuusha ga mawaru", WebReadingMerger.merge(
                "후루사토 노 후-샤가 마와루", "kokyou no kazaguruma ga mawaru"));
        assertEquals("ano hito to", WebReadingMerger.merge("아노 히토토", "ano jin to"));
    }

    @Test
    public void unrelatedReadingIsIgnored() {
        assertEquals("mado no soto", WebReadingMerger.merge("토나리노 이누가 호에테이루", "mado no soto"));
    }

    @Test
    public void readingWithoutDictionaryIsSpelledOut() {
        assertEquals("kin'en chuu", WebReadingMerger.merge("킨엔 추우", ""));
        assertEquals("kitte to zasshi", WebReadingMerger.merge("킷테 토 잣시", ""));
        assertEquals("tsukue", WebReadingMerger.merge("쓰쿠에", ""));
    }

    @Test
    public void savedLinesComeBackByText() {
        final TrackInfo track = new TrackInfo("Winter Diary", "Nobody", "", 0);
        WebLyricsStore.delete(track);
        assertNull(WebLyricsStore.translations(track, LINES, "ko"));
        final Match match = match("窓の外は白い雪\n창밖은 하얀 눈\n隣の犬が吠えている\n옆집 개가 짖고 있어", false);
        assertTrue(WebLyricsStore.save(track, LINES, match, "ko", "https://haneum.site/songs/1"));
        assertEquals("haneum.site", WebLyricsStore.sourceHost(track));

        // Another provider's version of the lyrics, with other lines and spacing.
        final List<String> other = List.of("隣の犬が、吠えている", "知らない行", "窓の外は 白い雪");
        final List<String> loaded = WebLyricsStore.translations(track, other, "ko");
        assertEquals(List.of("옆집 개가 짖고 있어", "", "창밖은 하얀 눈"), loaded);
        assertFalse(WebLyricsStore.coversAll(other, loaded));
        assertEquals(List.of("옆집 개가 짖고 있어", "b", "창밖은 하얀 눈"),
                WebLyricsStore.overlay(List.of("a", "b", "c"), loaded));
        assertNull(WebLyricsStore.translations(track, other, "en"));
        assertNull(WebLyricsStore.readings(track, other));

        WebLyricsStore.delete(track);
        assertFalse(WebLyricsStore.exists(track));
        assertNull(WebLyricsStore.sourceHost(track));
    }

    @Test
    public void clipboardSourceHostIsPreserved() {
        final TrackInfo track = new TrackInfo("Clipboard Song", "Nobody", "", 0);
        WebLyricsStore.delete(track);
        final Match match = match("窓の外は白い雪\n창밖은 하얀 눈", false);
        assertTrue(WebLyricsStore.save(track, LINES, match, "ko", "clipboard"));
        assertEquals("clipboard", WebLyricsStore.sourceHost(track));
        WebLyricsStore.delete(track);
    }

    @Test
    public void rollingPhoneticSimilarityMatchesMatrixAlignment() {
        final String a = HangulPhonetics.prepare("나가구츠오 하이테 데카케요오");
        final String b = HangulPhonetics.prepare("나가구쯔오 하이떼 데카케요");
        final double[][] costs = HangulPhonetics.align(a, b);
        final double expected = 1 - costs[a.length()][b.length()] / Math.max(a.length(), b.length());
        assertEquals(expected, HangulPhonetics.similarityPrepared(a, b), 1e-9);
        assertEquals(expected, HangulPhonetics.similarity("나가구츠오 하이테 데카케요오", "나가구쯔오 하이떼 데카케요"), 1e-9);
        assertEquals(0.0, HangulPhonetics.similarityPrepared("", b), 1e-9);
    }

    @Test
    public void sortedBigramTextSimilarityMatchesExpectedScores() {
        assertEquals(1.0, WebLyricsMatcher.textSimilarity("abcde", "abcde"), 1e-9);
        assertEquals(0.9, WebLyricsMatcher.textSimilarity("abcdef", "bcde"), 1e-9);
        assertEquals(0.0, WebLyricsMatcher.textSimilarity("ab", "abcdef"), 1e-9);
        assertEquals(2.0 / 3.0, WebLyricsMatcher.textSimilarity("abcd", "bcde"), 1e-9);
        assertEquals(1.0, WebLyricsMatcher.textSimilarity("a", "a"), 1e-9);
        assertEquals(0.0, WebLyricsMatcher.textSimilarity("a", "b"), 1e-9);
    }
}
