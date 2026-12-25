/*
 * Copyright 2026 Morphe.
 * https://github.com/MorpheApp/morphe-patches
 *
 * Modified version: tests of the lookup of Korean readings. Not part of the original Morphe patches.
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

import java.io.FileNotFoundException;
import java.io.IOException;
import java.net.URLDecoder;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import app.morphe.extension.music.patches.lyrics.LyricsTestEnv;
import app.morphe.extension.music.patches.lyrics.study.HangulReadingEngine.Found;
import app.morphe.extension.music.patches.lyrics.study.HangulReadingEngine.Refused;

/** The lines are sentences written for this test, and the pages are made up around them. */
public class HangulReadingEngineTest {

    private static final List<String> LINES = List.of(
            "台所でスープを温める", "窓の外は白い雪", "", "長靴を履いて出かけよう", "隣の犬が吠えている");
    private static final List<String> SOUNDS = Collections.nCopies(5, "");

    private static final String HANEUM_SONG = "<html><head><title>겨울 일기</title></head><body><nav>메뉴</nav>"
            + row("다이도코로데 스프오 아타타메루", "台所でスープを温める", "부엌에서 수프를 데워")
            + row("마도노 소토와 시로이 유키", "窓の外は白い雪", "창밖은 하얀 눈")
            + row("나가구츠오 하이테 데카케요", "長靴を履いて出かけよう", "장화를 신고 나가자")
            + row("토나리노 이누가 호에테이루", "隣の犬が吠えている", "옆집 개가 짖고 있어")
            + "</body></html>";

    private static final String NAMUWIKI_SONG = "<html><head><title>겨울 일기(아무개) - 나무위키</title></head><body>"
            + "<dl><dt>펼치기 · 접기</dt><dd style=\"display:none\"><table><tr><td>"
            + "<ruby>台所<rp>(</rp><rt>だいどころ</rt><rp>)</rp></ruby>で<b>スープを</b>温める<a href=\"#fn-1\">[1]</a><br>"
            + "다이도코로데 스프오 아타타메루<br>부엌에서 수프를 데워 &amp; 끓여<br><br>"
            + "窓の外は白い雪<br/>마도노 소토와 시로이 유키<br/>창밖은 하얀 눈<br>"
            + "長靴を履いて出かけよう<br>나가구츠오 하이테 데카케요<br>장화를 신고 나가자<br>"
            + "隣の犬が吠えている<br>토나리노 이누가 호에테이루<br>옆집 개가 짖고 있어"
            + "</td></tr></table></dd></dl><script>var a = '<p>窓の外は白い雪</p>';</script></body></html>";

    @BeforeClass
    public static void setUp() {
        LyricsTestEnv.bootstrap();
    }

    private static String row(String reading, String original, String translation) {
        return "<div class=\"py-4 border-b\"><p class=\"a\">" + reading + "</p><p>" + original + "</p><p>"
                + translation + "</p></div>";
    }

    /** Pages by their decoded address. Anything else is missing. */
    private static class Site implements HangulReadingEngine.Fetcher {
        final Map<String, String> pages = new HashMap<>();
        final Set<String> refusing = new HashSet<>();
        final List<String> asked = new ArrayList<>();

        @Override
        public String get(String url) throws IOException {
            final String address = URLDecoder.decode(url, "UTF-8");
            asked.add(address);
            assertTrue(address, HangulReadingEngine.isAllowed(url));
            if (refusing.contains(HangulReadingEngine.host(url))) {
                throw new Refused(403);
            }
            final String page = pages.get(address);
            if (page == null) {
                throw new FileNotFoundException(address);
            }
            return page;
        }

        Found resolve(String title, Set<String> known) throws IOException {
            return new HangulReadingEngine(null).resolve(title, "아무개", LINES, SOUNDS, 80, known, this);
        }
    }

    @Test
    public void findsTheSongOnHaneum() throws IOException {
        final Site site = new Site();
        site.pages.put("https://haneum.site/songs?q=겨울 일기", "<a href=\"/songs/7\">1</a><a href=\"/artists/2\">2</a>");
        site.pages.put("https://haneum.site/songs/7", HANEUM_SONG);
        final Found found = site.resolve("겨울 일기 (feat. 누구)", new HashSet<>());
        assertEquals("https://haneum.site/songs/7", found.url());
        assertEquals(100, found.match().matchedPercent());
        assertEquals("다이도코로데 스프오 아타타메루", found.match().readings().get(0));
        assertEquals("장화를 신고 나가자", found.match().translations().get(3));
        assertEquals("", found.match().translations().get(2));
        assertEquals(2, site.asked.size());
    }

    private static final String CARDS = "<div class=\"card\" onclick=\"location.href='/songs/Winter_A'\"><h2>1</h2></div>"
            + "<div class=\"card\" onclick=\"location.href='/songs/Winter_B'\"><h2>2</h2></div>";

    @Test
    public void songsThatOpenWithAScriptAreFound() throws IOException {
        final Site site = new Site();
        site.pages.put("https://haneum.site/songs?q=겨울 일기", CARDS);
        site.pages.put("https://haneum.site/songs/Winter_A", HANEUM_SONG);
        assertEquals("https://haneum.site/songs/Winter_A", site.resolve("겨울 일기", new HashSet<>()).url());
    }

    @Test
    public void romanizedTitleIsFoundInTheSongsOfTheArtist() throws IOException {
        final Site site = new Site();
        final StringBuilder first = new StringBuilder();
        for (int i = 0; i < 12; i++) {
            first.append(card("Other_" + i, "다른 노래", "ほかのうた"));
        }
        final String list = "https://haneum.site/songs?q=Someone&type=songs&sort=popular&page=";
        site.pages.put(list + 1, first.toString());
        site.pages.put(list + 2, card("Another", "여름", "なつのうた") + card("Winter", "겨울 일기", "ふゆのにっき"));
        site.pages.put("https://haneum.site/songs/Winter", HANEUM_SONG);
        final Found found = new HangulReadingEngine(null).resolve(
                "Fuyu no Nikki", "Someone", LINES, SOUNDS, 80, new HashSet<>(), site);
        assertEquals("https://haneum.site/songs/Winter", found.url());
        // The search by title, two pages of the list and the song.
        assertEquals(site.asked.toString(), 4, site.asked.size());
    }

    private static String card(String link, String korean, String original) {
        return "<div class=\"p-6\" onclick=\"location.href='/songs/" + link + "'\"><span>" + korean
                + "</span><h2>" + original + "</h2><a href=\"/songs?q=x\">가수</a></div>";
    }

    @Test
    public void linesAPageLacksComeFromAnotherOne() throws IOException {
        final Site site = new Site();
        site.pages.put("https://haneum.site/songs?q=겨울 일기", CARDS);
        // Only translations, and one line short.
        site.pages.put("https://haneum.site/songs/Winter_A", "<p>台所でスープを温める<br>부엌에서 수프를 끓여<br>"
                + "窓の外は白い雪<br>창밖엔 흰 눈<br>長靴を履いて出かけよう<br>장화를 신고 나서자<br>隣の犬が吠えている</p>");
        site.pages.put("https://haneum.site/songs/Winter_B", HANEUM_SONG);
        final Found found = new HangulReadingEngine(null).resolve(
                "겨울 일기", "아무개", LINES, SOUNDS, 70, new HashSet<>(), site);
        assertEquals("https://haneum.site/songs/Winter_A", found.url());
        assertEquals("부엌에서 수프를 끓여", found.match().translations().get(0));
        assertEquals("옆집 개가 짖고 있어", found.match().translations().get(4));
        assertEquals(4, found.match().readingCount());
        assertEquals(3, site.asked.size());
    }

    @Test
    public void aPageThatIsAllThereIsStillUsesNoMoreThanAFewRequests() throws IOException {
        final Site site = new Site();
        site.pages.put("https://haneum.site/songs?q=겨울 일기", CARDS);
        site.pages.put("https://haneum.site/songs/Winter_A", "<p>台所でスープを温める<br>부엌에서 수프를 끓여<br>"
                + "窓の外は白い雪<br>창밖엔 흰 눈<br>長靴を履いて出かけよう<br>장화를 신고 나서자<br>"
                + "隣の犬が吠えている<br>옆집 개가 짖어</p>");
        final Found found = site.resolve("겨울 일기", new HashSet<>());
        assertEquals(4, found.match().translationCount());
        assertEquals(0, found.match().readingCount());
        assertTrue(site.asked.size() <= 5);
    }

    @Test
    public void findsTheSongInAFoldedNamuwikiTable() throws IOException {
        final Site site = new Site();
        site.pages.put("https://namu.wiki/w/겨울 일기(아무개)", NAMUWIKI_SONG);
        final Found found = site.resolve("겨울 일기", new HashSet<>());
        assertEquals("부엌에서 수프를 데워 & 끓여", found.match().translations().get(0));
        assertEquals("토나리노 이누가 호에테이루", found.match().readings().get(4));
    }

    @Test
    public void followsTheListOfSongsWithTheSameName() throws IOException {
        final Site site = new Site();
        site.pages.put("https://namu.wiki/w/겨울 일기", "<p>동명의 곡</p><a href=\"/w/%EA%B2%A8%EC%9A%B8%20%EC%9D%BC%EA%B8%B0(%EB%B0%B4%EB%93%9C)#s-1\">x</a>"
                + "<a href=\"/w/%EB%B4%84\">봄</a>");
        site.pages.put("https://namu.wiki/w/겨울 일기(밴드)", NAMUWIKI_SONG);
        assertEquals(4, site.resolve("겨울 일기", new HashSet<>()).match().readingCount());
        assertFalse(site.asked.contains("https://namu.wiki/w/봄"));
    }

    @Test
    public void anotherSongOfTheSameNameIsNotUsed() throws IOException {
        final Site site = new Site();
        site.pages.put("https://haneum.site/songs?q=겨울 일기", "<a href=\"/songs/8\">1</a>");
        site.pages.put("https://haneum.site/songs/8", row("지텐샤오 나오스", "自転車を直す", "자전거를 고쳐")
                + row("에키마에노 미세데", "駅前の店で", "역 앞 가게에서") + row("마도노 소토와 시로이 유키", "窓の外は白い雪", "창밖은 하얀 눈"));
        assertNull(site.resolve("겨울 일기", new HashSet<>()));
    }

    @Test
    public void aSiteThatRefusesIsNotAskedAgain() throws IOException {
        final Site site = new Site();
        site.refusing.add(HangulReadingEngine.NAMUWIKI);
        final Set<String> known = new HashSet<>();
        try {
            site.resolve("겨울 일기", known);
            throw new AssertionError("The refusal has to be reported");
        } catch (Refused expected) {
            assertEquals(Set.of(HangulReadingEngine.NAMUWIKI), known);
        }
        assertEquals(1, site.asked.stream().filter(url -> url.contains("namu.wiki")).count());

        site.asked.clear();
        assertNull(site.resolve("겨울 일기", known));
        assertEquals(0, site.asked.stream().filter(url -> url.contains("namu.wiki")).count());
    }

    private static WebLyricsMatcher.Match read(String... pageLines) {
        return new HangulReadingEngine(null).match(LINES, SOUNDS,
                LyricsPageText.parse("<p>" + String.join("<br>", pageLines) + "</p>"));
    }

    @Test
    public void anArticleUnderAnotherNameIsFoundBySearching() throws IOException {
        final Site site = new Site();
        site.pages.put("https://namu.wiki/Search?q=Winter Diary&namespace=문서&target=title",
                "<a href=\"/w/나무위키:대문\">대문</a><a href=\"/w/겨울 일기\">겨울 일기</a>");
        site.pages.put("https://namu.wiki/w/겨울 일기", NAMUWIKI_SONG);
        final Found found = site.resolve("Winter Diary", new HashSet<>());
        assertEquals("https://namu.wiki/w/겨울 일기", URLDecoder.decode(found.url(), "UTF-8"));
        assertTrue(found.used());
        assertFalse(site.asked.contains("https://namu.wiki/w/나무위키:대문"));
    }

    @Test
    public void lyricsInTheArticleOfAnAlbumAreFoundByALine() throws IOException {
        final Site site = new Site();
        site.pages.put("https://namu.wiki/Search?q=長靴を履いて出かけよう&namespace=문서&target=content",
                "<a href=\"/w/사계절(음반)\">사계절</a>");
        site.pages.put("https://namu.wiki/w/사계절(음반)", NAMUWIKI_SONG);
        assertEquals(100, site.resolve("Track 3", new HashSet<>()).match().matchedPercent());
    }

    @Test
    public void aRomanizedTitleIsFoundOnThePageOfTheArtist() throws IOException {
        final Site site = new Site();
        site.pages.put("https://namu.wiki/w/아무개", "<a href=\"/w/なつのうみ\">1</a><a href=\"/w/ふゆのにっき\">2</a>");
        site.pages.put("https://namu.wiki/w/ふゆのにっき", NAMUWIKI_SONG);
        assertEquals(100, site.resolve("Fuyu no Nikki", new HashSet<>()).match().matchedPercent());
        assertFalse(site.asked.contains("https://namu.wiki/w/なつのうみ"));
    }

    @Test
    public void pagesInOtherLayoutsAreRead() {
        // Only readings.
        final WebLyricsMatcher.Match readings = read("台所でスープを温める", "다이도코로데 스프오 아타타메루",
                "窓の外は白い雪", "마도노 소토와 시로이 유키", "長靴を履いて出かけよう", "나가구츠오 하이테 데카케요",
                "隣の犬が吠えている", "토나리노 이누가 호에테이루");
        assertEquals(4, readings.readingCount());
        assertEquals(0, readings.translationCount());

        // The translation first, and a line in Latin letters in between.
        final WebLyricsMatcher.Match swapped = read(
                "台所でスープを温める", "daidokoro de suupu o atatameru", "부엌에서 수프를 데워", "다이도코로데 스프오 아타타메루",
                "窓の外は白い雪", "mado no soto wa shiroi yuki", "창밖은 하얀 눈", "마도노 소토와 시로이 유키",
                "長靴を履いて出かけよう", "nagagutsu o haite dekakeyou", "장화를 신고 나가자", "나가구츠오 하이테 데카케요",
                "隣の犬が吠えている", "tonari no inu ga hoeteiru", "옆집 개가 짖고 있어", "토나리노 이누가 호에테이루");
        assertEquals("부엌에서 수프를 데워", swapped.translations().get(0));
        assertEquals("토나리노 이누가 호에테이루", swapped.readings().get(4));
    }

    @Test
    public void smallDifferencesDoNotCountOnceTheSongIsClear() {
        // A background vocal, kana after a kanji, and one other character.
        final WebLyricsMatcher.Match match = read(
                "台所でスープを温める (らら)", "다이도코로데 스프오 아타타메루", "부엌에서 수프를 데워",
                "窓(まど)の外は白い雪", "마도노 소토와 시로이 유키", "창밖은 하얀 눈",
                "長靴を穿いて出かけよう", "나가구츠오 하이테 데카케요", "장화를 신고 나가자",
                "隣の犬が吠えている", "토나리노 이누가 호에테이루", "옆집 개가 짖고 있어");
        assertEquals(100, match.matchedPercent());
        assertEquals("장화를 신고 나가자", match.translations().get(3));
    }

    @Test
    public void aPageWithAPartOfTheLyricsIsOnlySuggested() throws IOException {
        final Site site = new Site();
        site.pages.put("https://haneum.site/songs?q=겨울 일기", "<a href=\"/songs/9\">1</a>");
        site.pages.put("https://haneum.site/songs/9",
                row("다이도코로데 스프오 아타타메루", "台所でスープを温める", "부엌에서 수프를 데워")
                        + row("마도노 소토와 시로이 유키", "窓の外は白い雪", "창밖은 하얀 눈"));
        final Found found = site.resolve("겨울 일기", new HashSet<>());
        assertFalse(found.used());
        assertEquals("https://haneum.site/songs/9", found.url());
        assertEquals(50, found.match().matchedPercent());
    }

    @Test
    public void aLookupEndsAfterAFewPages() throws IOException {
        final Site site = new Site() {
            @Override
            public String get(String url) throws IOException {
                asked.add(url);
                final StringBuilder page = new StringBuilder();
                for (int i = 0; i < 30; i++) {
                    page.append("<a href=\"/w/겨울 일기(").append(asked.size()).append('-').append(i).append(")\">x</a>")
                            .append("<a href=\"/songs/").append(asked.size()).append(i).append("\">y</a>");
                }
                return page.toString();
            }
        };
        assertNull(site.resolve("겨울 일기", new HashSet<>()));
        assertTrue(site.asked.size() <= 16);
    }

    @Test
    public void onlyTheTwoSitesAreAsked() {
        assertTrue(HangulReadingEngine.isAllowed("https://haneum.site/songs/1"));
        assertFalse(HangulReadingEngine.isAllowed("http://namu.wiki/w/a"));
        assertFalse(HangulReadingEngine.isAllowed("https://namu.wiki.example.com/w/a"));
        assertFalse(HangulReadingEngine.isAllowed("https://user@namu.wiki/w/a"));
    }

    @Test
    public void titlesLoseWhatMusicServicesAdd() {
        assertEquals("겨울 일기", HangulReadingEngine.titles("겨울 일기 (feat. 누구)", "아무개").get(0));
        assertEquals("冬の日記", HangulReadingEngine.titles("Winter Diary - 冬の日記", "아무개").get(0));
        assertEquals("冬の日記", HangulReadingEngine.titles("冬の日記 / 아무개", "아무개").get(0));
        assertEquals("D/N/A", HangulReadingEngine.titles("D/N/A", "아무개").get(0));
        assertEquals("冬の日記", HangulReadingEngine.titles("冬の日記 covered by 누구", "누구").get(0));
    }

    @Test
    public void linesSplitAtOtherPlacesStillMatch() {
        final List<String> lines = List.of("台所でスープを温める 窓の外は白い雪", "長靴を履いて", "出かけよう", "隣の犬が吠えている");
        final WebLyricsMatcher.Match match = new HangulReadingEngine(null).match(
                lines, Collections.nCopies(4, ""), LyricsPageText.parse(HANEUM_SONG));
        assertEquals("부엌에서 수프를 데워 창밖은 하얀 눈", match.translations().get(0));
        assertEquals(100, match.matchedPercent());
    }

    @Test
    public void pagesAreReadWithoutScriptsAndFootnotes() {
        final LyricsPageText page = LyricsPageText.parse(NAMUWIKI_SONG);
        assertEquals("겨울 일기(아무개) - 나무위키", page.title());
        assertTrue(page.lines().contains("台所でスープを温める"));
        assertEquals(1, Collections.frequency(page.lines(), "窓の外は白い雪"));
        // Broken markup must not end in an error.
        assertEquals(List.of("a", "b"), LyricsPageText.parse("<div><p>a</div></p><p>b<br><ruby>").lines());
    }

    @Test
    public void fallsBackToTistoryAndNaverBlogFromNaverSearch() throws IOException {
        final Site site = new Site();
        site.pages.put("https://m.search.naver.com/search.naver?query=겨울 일기 아무개 가사 발음 해석",
                "<a href=\"https://blog.naver.com/user123/999\">nav</a>"
                        + "<a href=\"https://sample.tistory.com/tag/jpop\">skip</a>"
                        + "<a href=\"https://sample.tistory.com/42\">ts</a>");
        site.pages.put("https://m.blog.naver.com/user123/999", "<html><body>아무 관련 없는 글</body></html>");
        site.pages.put("https://sample.tistory.com/42", HANEUM_SONG);
        final Found found = site.resolve("겨울 일기", new HashSet<>());
        assertEquals("https://sample.tistory.com/42", found.url());
        assertEquals(100, found.match().matchedPercent());
        assertTrue(found.used());
    }

    @Test
    public void normalizesExternalBlogPostLinks() {
        assertEquals("https://m.blog.naver.com/my_blog/12345",
                LyricsPageText.externalPostLink("https://blog.naver.com/my_blog/12345?from=naver"));
        assertEquals("https://m.blog.naver.com/my_blog/67890",
                LyricsPageText.externalPostLink("https://blog.naver.com/PostView.naver?blogId=my_blog&logNo=67890"));
        assertEquals("https://music.tistory.com/123",
                LyricsPageText.externalPostLink("http://music.tistory.com/m/123"));
        assertEquals("", LyricsPageText.externalPostLink("https://music.tistory.com/category/jpop"));
        assertEquals("", LyricsPageText.externalPostLink("https://evil.example.com/123"));
    }

    @Test
    public void allowsOnlySupportedLyricAndBlogHosts() {
        assertTrue(HangulReadingEngine.isAllowed("https://m.search.naver.com/search.naver?query=a"));
        assertTrue(HangulReadingEngine.isAllowed("https://m.blog.naver.com/user/1"));
        assertTrue(HangulReadingEngine.isAllowed("https://abc.tistory.com/42"));
        assertFalse(HangulReadingEngine.isAllowed("https://tistory.com/42"));
        assertFalse(HangulReadingEngine.isAllowed("https://evil.tistory.com.attacker.com/42"));
    }
}
