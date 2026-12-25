/*
 * Copyright (C) 2026 ForUltraplayer
 * https://github.com/ForUltraplayer/SPOTIFY_ANDROID (commit 7f4b1c118d5140fcb7bb38e90241f8a280fed5ce)
 * base/app/src/main/java/com/music/spotui/data/api/HangulReadingEngine.java, GPL-3.0
 *
 * Copyright 2026 Morphe.
 * https://github.com/MorpheApp/morphe-patches
 *
 * Changed on 2026-12-23 for a modified version of Morphe patches: uses the dictionary and page
 * reader of this app in place of the kuromoji and jsoup libraries, takes the translations along with
 * the readings, asks for fewer pages, and leaves a site alone once it refuses a request.
 *
 * See the included NOTICE file for GPLv3 Section 7 terms that apply to the Morphe parts of this code.
 */

package app.morphe.extension.music.patches.lyrics.study;

import androidx.annotation.Nullable;

import java.io.IOException;
import java.net.URI;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.text.Normalizer;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.regex.Pattern;

import app.morphe.extension.music.patches.lyrics.romanizers.HangulPronunciation;
import app.morphe.extension.music.patches.lyrics.romanizers.KanaRomanizer;
import app.morphe.extension.music.patches.lyrics.romanizers.KuromojiTokenizer;
import app.morphe.extension.music.patches.lyrics.study.WebLyricsMatcher.Match;

/**
 * Finds the page with the Korean reading and translation of a Japanese song on Haneum or Namuwiki.
 * A page only counts if it has the same original lyrics, so a wrong guess costs a request and never
 * shows the lines of another song.
 */
final class HangulReadingEngine {

    static final String HANEUM = "haneum.site";
    static final String NAMUWIKI = "namu.wiki";
    static final String NAVER_SEARCH = "m.search.naver.com";
    static final String NAVER_BLOG = "m.blog.naver.com";
    static final String DESKTOP_NAVER_BLOG = "blog.naver.com";
    static final String TISTORY_SUFFIX = ".tistory.com";
    private static final String NAVER_GROUP = "naver.com";
    private static final String TISTORY_GROUP = "tistory.com";

    private static final int MAX_PAGES = 16;
    /** Pages to look at after one that fits but lacks readings or translations of some lines. */
    private static final int MAX_PAGES_TO_FILL = 3;
    /** Pages of the list of songs of an artist, and how many songs a full one has. */
    private static final int MAX_ARTIST_PAGES = 3;
    private static final int SONGS_ON_PAGE = 12;
    /** Below this share of the lyrics a page is not worth showing to the user. */
    private static final int MIN_SUGGESTED_PERCENT = 40;
    private static final int MAX_LYRICS_CHARS = 40_000;
    private static final Pattern JAPANESE = Pattern.compile("[\\u3040-\\u30ff\\u3400-\\u9fff]");
    /** Authors write ー inside Hangul readings and translations; it alone is not Japanese text. */
    private static final Pattern JAPANESE_EXCEPT_LONG_MARK =
            Pattern.compile("[\\u3040-\\u30fb\\u30fd-\\u30ff\\u3400-\\u9fff]");
    private static final Pattern HANGUL = Pattern.compile("[가-힣]");
    private static final Pattern COVER = Pattern.compile("(?i)\\bcover(?:ed)?\\b|歌ってみた|カバー|커버(?:곡)?");
    /** Vocals sung behind a line, and kana written after a kanji. One side often leaves them out. */
    private static final Pattern BRACKETS = Pattern.compile("[(（\\[][^)）\\]]*[)）\\]]");
    /** Pages of the wiki that are no articles. */
    private static final Pattern WIKI_PAGES = Pattern.compile("(?:나무위키|틀|분류|파일|사용자|토론|휴지통|더미|템플릿):.*");
    /** Old forms of kanji some lyrics are written with, and the ones pages use. */
    private static final String OLD = "歸拂戾敎隱殘當氣會黑變淸顏淚體廣聲實覺繼續戀惡發邊點國區滿亂從專兩應眞樂處戰爭爲橫樣噓";
    private static final String NEW = "帰払戻教隠残当気会黒変清顔涙体広声実覚継続恋悪発辺点国区満乱従専両応真楽処戦争為横様嘘";

    interface Fetcher {
        String get(String url) throws IOException;
    }

    /** The site does not want to be asked, now or at all. */
    static final class Refused extends IOException {
        Refused(int status) {
            super("HTTP " + status);
        }
    }

    record Row(String original, String reading, String translation) {
    }

    /** @param used Whether the page has enough of the lyrics. If not, it is the closest one there was. */
    record Found(Match match, String url, boolean used) {
    }

    @Nullable
    private final KuromojiTokenizer tokenizer;
    private final Map<String, String> kanaCache = new HashMap<>();

    /** @param tokenizer Null while the dictionary is not downloaded. Only equal lines match then. */
    HangulReadingEngine(@Nullable KuromojiTokenizer tokenizer) {
        this.tokenizer = tokenizer;
    }

    static boolean isJapanese(String text) {
        return JAPANESE.matcher(text).find();
    }

    static String normalize(String text) {
        final String value = Normalizer.normalize(LyricsPageText.clean(text), Normalizer.Form.NFKC)
                .toLowerCase(Locale.ROOT);
        final StringBuilder out = new StringBuilder(value.length());
        for (char c : value.toCharArray()) {
            final int old = OLD.indexOf(c);
            if (old >= 0) {
                c = NEW.charAt(old);
            }
            if (c >= 'ァ' && c <= 'ヶ') {
                c -= 0x60;
            }
            if (Character.isLetterOrDigit(c)) {
                out.append(c);
            }
        }
        return out.toString();
    }

    /** Without what stands in brackets, unless that is all of the line. */
    private static String normalizeMain(String text) {
        final String main = normalize(BRACKETS.matcher(text).replaceAll(""));
        return main.isEmpty() ? normalize(text) : main;
    }

    // Reading a page.

    /**
     * The Korean lines under each original one. Mostly these are the reading and the translation, but
     * pages also swap them, leave one out, or add a line in Latin letters.
     */
    List<Row> rows(LyricsPageText page) {
        final List<Row> rows = new ArrayList<>();
        final List<String> lines = page.lines();
        for (int i = 0; i < lines.size(); i++) {
            final String original = lines.get(i);
            if (!isJapanese(original) || HANGUL.matcher(BRACKETS.matcher(original).replaceAll("")).find()
                    || original.length() > 350 || normalize(original).length() < 2) {
                continue;
            }
            String reading = "";
            String translation = "";
            for (int j = i + 1; j < lines.size() && j <= i + 3; j++) {
                final String line = lines.get(j);
                if (!isKorean(line)) {
                    if (JAPANESE_EXCEPT_LONG_MARK.matcher(line).find()) {
                        break;
                    }
                    continue;
                }
                if (reading.isEmpty() && soundsLike(original, line)) {
                    reading = line;
                } else if (translation.isEmpty()) {
                    translation = line;
                } else {
                    break;
                }
            }
            if (!reading.isEmpty() || !translation.isEmpty()) {
                rows.add(new Row(original, reading, translation));
            }
        }
        return withReadingsInPlace(rows);
    }

    /**
     * A page that only has readings, which the dictionary reads differently, would pass them off as
     * translations. Single Korean lines can look like Japanese, so the page as a whole decides.
     */
    private static List<Row> withReadingsInPlace(List<Row> rows) {
        int translated = 0;
        int japanese = 0;
        for (Row row : rows) {
            if (!row.translation().isEmpty()) {
                translated++;
                japanese += HangulPhonetics.looksJapanese(row.translation()) ? 1 : 0;
            }
        }
        if (translated < 3 || japanese * 3 < translated * 2) {
            return rows;
        }
        final List<Row> corrected = new ArrayList<>(rows.size());
        for (Row row : rows) {
            corrected.add(row.reading().isEmpty() ? new Row(row.original(), row.translation(), "") : row);
        }
        return corrected;
    }

    private static boolean isKorean(String text) {
        return text.length() <= 500 && HANGUL.matcher(text).find() && !JAPANESE_EXCEPT_LONG_MARK.matcher(text).find();
    }

    private boolean soundsLike(String japanese, String korean) {
        if (tokenizer == null) {
            return HangulPhonetics.looksJapanese(korean);
        }
        return similarity(soundKey(KanaRomanizer.romanize(kana(japanese))),
                soundKey(HangulPhonetics.toRomaji(korean))) >= .45;
    }

    private static String soundKey(String romaji) {
        return romaji.replaceAll("[^a-z]", "").replace("tsu", "su").replace("ch", "s").replace("sh", "s")
                .replace('j', 's').replace('z', 's').replace('g', 'k').replace('d', 't').replace('b', 'p')
                .replace("ou", "o").replaceAll("(.)\\1+", "$1");
    }

    /** The text in hiragana, so that a word written in kanji on one side and in kana on the other is the same. */
    private String kana(String text) {
        final String key = normalize(text);
        if (tokenizer == null) {
            return key;
        }
        return kanaCache.computeIfAbsent(key, ignored -> {
            final StringBuilder out = new StringBuilder();
            for (KuromojiTokenizer.Token token : tokenizer.tokenize(key)) {
                out.append(token.reading().isEmpty() ? token.surfaceForm() : token.reading());
            }
            return normalize(out.toString());
        });
    }

    /** The longest common pieces of both texts in order, as an index into {@code b} for each one of {@code a}. */
    static int[] mapping(String a, String b) {
        final int[] map = new int[a.length()];
        Arrays.fill(map, -1);
        if (a.length() > 12_000 || b.length() > 24_000) {
            return map;
        }
        final Deque<int[]> work = new ArrayDeque<>();
        work.add(new int[]{0, a.length(), 0, b.length()});
        // Bounds the time a page can take.
        long budget = 80_000_000;
        while (!work.isEmpty()) {
            final int[] part = work.removeFirst();
            budget -= (long) (part[1] - part[0]) * (part[3] - part[2]);
            if (budget < 0 || Thread.currentThread().isInterrupted()) {
                break;
            }
            final int width = part[3] - part[2];
            int best = 0;
            int atA = 0;
            int atB = 0;
            int[] previous = new int[width + 1];
            int[] current = new int[width + 1];
            for (int i = part[0]; i < part[1]; i++) {
                Arrays.fill(current, 0);
                for (int j = 0; j < width; j++) {
                    if (a.charAt(i) == b.charAt(part[2] + j)) {
                        current[j + 1] = previous[j] + 1;
                        if (current[j + 1] > best) {
                            best = current[j + 1];
                            atA = i - best + 1;
                            atB = part[2] + j - best + 1;
                        }
                    }
                }
                final int[] swap = previous;
                previous = current;
                current = swap;
            }
            if (best == 0) {
                continue;
            }
            for (int i = 0; i < best; i++) {
                map[atA + i] = atB + i;
            }
            if (part[0] < atA && part[2] < atB) {
                work.add(new int[]{part[0], atA, part[2], atB});
            }
            if (atA + best < part[1] && atB + best < part[3]) {
                work.add(new int[]{atA + best, part[1], atB + best, part[3]});
            }
        }
        return map;
    }

    static double similarity(String a, String b) {
        if (a.isEmpty() || b.isEmpty()) {
            return 0;
        }
        int matches = 0;
        for (int index : mapping(a, b)) {
            matches += index >= 0 ? 1 : 0;
        }
        return 2.0 * matches / (a.length() + b.length());
    }

    /** Finds each lyric line among the rows, also where the two split their lines at other places. */
    private Match align(List<String> originals, List<Row> rows, Function<String, String> keyOf) {
        final Match strict = align(originals, rows, keyOf, .94);
        // Once most lines show that it is the song, the rest may differ by a typo or another spelling.
        return strict.matchedPercent() >= 50 && strict.matchedPercent() < 100
                ? strict.better(align(originals, rows, keyOf, .74)) : strict;
    }

    private Match align(List<String> originals, List<Row> rows, Function<String, String> keyOf,
                        double minimumSimilarity) {
        final List<String> keys = new ArrayList<>();
        final Map<String, Row> lookup = new HashMap<>();
        final StringBuilder page = new StringBuilder();
        final List<int[]> ranges = new ArrayList<>();
        for (Row row : rows) {
            final String key = keyOf.apply(row.original());
            keys.add(key);
            lookup.putIfAbsent(key, row);
            ranges.add(new int[]{page.length(), page.length() + key.length()});
            page.append(key);
        }
        for (int width = 2; width <= 3; width++) {
            for (int i = 0; i + width <= keys.size(); i++) {
                lookup.putIfAbsent(String.join("", keys.subList(i, i + width)), join(rows.subList(i, i + width)));
            }
        }
        final List<String> songKeys = new ArrayList<>();
        for (String line : originals) {
            songKeys.add(isJapanese(line) ? keyOf.apply(line) : "");
        }
        final int[] map = mapping(String.join("", songKeys), page.toString());

        final List<String> translations = new ArrayList<>();
        final List<String> readings = new ArrayList<>();
        int position = 0;
        int matched = 0;
        int total = 0;
        for (int index = 0; index < originals.size(); index++) {
            final String key = songKeys.get(index);
            Row row = null;
            if (!key.isEmpty()) {
                total++;
                row = lookup.get(key);
                if (row == null) {
                    row = closest(key, keys, rows, minimumSimilarity);
                }
                if (row == null) {
                    row = covered(map, position, key.length(), ranges, rows);
                }
                matched += row != null ? 1 : 0;
            }
            position += key.length();
            translations.add(row == null ? "" : row.translation());
            readings.add(row == null ? "" : row.reading());
        }
        return new Match(translations, readings, total == 0 ? 0 : matched * 100 / total, total);
    }

    /** A line that only differs by a character or two. */
    @Nullable
    private static Row closest(String key, List<String> keys, List<Row> rows, double minimumSimilarity) {
        if (key.length() < 5) {
            return null;
        }
        double best = minimumSimilarity;
        Row candidate = null;
        boolean ambiguous = false;
        for (int j = 0; j < keys.size(); j++) {
            final double size = (double) keys.get(j).length() / key.length();
            if (size < minimumSimilarity - .04 || size > 1 / (minimumSimilarity - .04)) {
                continue;
            }
            final double score = similarity(key, keys.get(j));
            if (score > best || score == best && candidate == null) {
                best = score;
                candidate = rows.get(j);
                ambiguous = false;
            } else if (score == best && !candidate.reading().equals(rows.get(j).reading())) {
                ambiguous = true;
            }
        }
        return ambiguous ? null : candidate;
    }

    /** The rows that together hold the text of a line. */
    @Nullable
    private static Row covered(int[] map, int position, int length, List<int[]> ranges, List<Row> rows) {
        int first = Integer.MAX_VALUE;
        int last = -1;
        int count = 0;
        for (int i = position; i < position + length; i++) {
            if (map[i] >= 0) {
                count++;
                first = Math.min(first, map[i]);
                last = Math.max(last, map[i]);
            }
        }
        if (count < .94 * length || last + 1 - first > length * 1.2) {
            return null;
        }
        final List<Row> selected = new ArrayList<>();
        for (int j = 0; j < ranges.size(); j++) {
            if (ranges.get(j)[0] <= last && ranges.get(j)[1] > first) {
                selected.add(rows.get(j));
            }
        }
        return selected.isEmpty() || selected.size() > 3 ? null : join(selected);
    }

    private static Row join(List<Row> rows) {
        final List<String> readings = new ArrayList<>();
        final List<String> translations = new ArrayList<>();
        for (Row row : rows) {
            readings.add(row.reading());
            translations.add(row.translation());
        }
        return new Row("", String.join(" ", readings), String.join(" ", translations));
    }

    /** Compares the text as written first, and by its sound only if that is not enough. */
    Match match(List<String> originals, List<String> sounds, LyricsPageText page) {
        final List<Row> rows = rows(page);
        Match best = align(originals, rows, HangulReadingEngine::normalize);
        if (!rows.isEmpty() && best.matchedPercent() < 100) {
            best = best.better(align(originals, rows, HangulReadingEngine::normalizeMain));
        }
        if (tokenizer != null && !rows.isEmpty() && best.matchedPercent() < 100) {
            best = best.better(align(originals, rows, line -> kana(normalizeMain(line))));
        }
        // Pages that are not written in rows of three.
        return best.better(WebLyricsMatcher.match(
                originals, sounds, String.join("\n", page.lines()), "ko", false));
    }

    // Finding the page.

    /** Names the song can have on a page, without what music services add to them. */
    static List<String> titles(String title, String artist) {
        String text = Normalizer.normalize(title, Normalizer.Form.NFKC).replace('【', '[').replace('】', ']');
        text = text.replaceAll("(?i)[\\[(][^\\])]*(?:cover|歌ってみた|カバー|커버)[^\\])]*[\\])]", " ")
                .replaceAll("(?i)\\s*[\\[(]\\s*(?:feat\\.?|ft\\.?)\\s+[^\\])]*[\\])]", "")
                .replaceAll("(?i)\\s*[-–—]\\s*(?:feat\\.?|ft\\.?)\\s+.*$", "")
                .replaceAll("(?i)^\\s*(?:cover(?:ed)?\\s+(?:of\\s+)?|カバー[:：\\s]+|커버[:：\\s]+)", "")
                .replaceAll("(?i)\\s*(?:[/|—–-]\\s*)?(?:covered\\s+by|cover\\s+by)\\b.*$", "")
                .replaceAll("(?i)\\s*[-(]\\s*(?:remaster|live|radio|instrumental|edit|acoustic|official|music video|mv).*", "")
                .replaceAll("(?i)\\s*(?:[/|—–-]\\s*)?(?:cover(?:\\s+ver(?:sion)?\\.?)?|歌ってみた|カバー|커버(?:곡)?)\\s*$", "");
        // A slash is often a part of the title itself, so it only splits off the name of the artist.
        final Set<String> artists = new HashSet<>();
        artists.add(normalize(artist));
        for (String name : artist.split("[,/&、]")) {
            if (normalize(name).length() >= 2) {
                artists.add(normalize(name));
            }
        }
        artists.remove("");
        final List<String> pieces = new ArrayList<>();
        for (String part : text.split("\\s+[-–—|]\\s*")) {
            final List<String> split = Arrays.asList(part.split("\\s*[/／]\\s*"));
            if (split.stream().anyMatch(piece -> artists.contains(normalize(piece)))) {
                pieces.addAll(split);
            } else {
                pieces.add(part.replaceAll("^[\\s/|-]+|[\\s/|-]+$", ""));
            }
        }
        final Set<String> candidates = new LinkedHashSet<>();
        for (boolean japaneseFirst : new boolean[]{true, false}) {
            for (String part : pieces) {
                final String value = part.trim();
                final String key = normalize(value);
                if (!key.isEmpty() && !COVER.matcher(value).matches() && !normalize(artist).contains(key)
                        && (!japaneseFirst || isJapanese(value))) {
                    candidates.add(value);
                }
            }
        }
        candidates.add(text.trim());
        candidates.add(title.trim());
        final Set<String> names = new LinkedHashSet<>();
        for (String name : candidates) {
            names.add(name);
            names.add(name.replaceFirst("\\s*(?:\\([^()]*\\)|\\[[^\\[\\]]*])\\s*$", ""));
        }
        names.remove("");
        return new ArrayList<>(names).subList(0, Math.min(4, names.size()));
    }

    static boolean isAllowed(String url) {
        try {
            final URI uri = URI.create(url);
            final String host = uri.getHost();
            if (!"https".equals(uri.getScheme()) || uri.getUserInfo() != null || uri.getPort() != -1
                    || host == null) {
                return false;
            }
            return NAMUWIKI.equals(host) || HANEUM.equals(host)
                    || NAVER_SEARCH.equals(host) || NAVER_BLOG.equals(host) || DESKTOP_NAVER_BLOG.equals(host)
                    || (host.endsWith(TISTORY_SUFFIX) && host.length() > TISTORY_SUFFIX.length());
        } catch (IllegalArgumentException ex) {
            return false;
        }
    }

    static String host(String url) {
        try {
            final String host = URI.create(url).getHost();
            if (host == null) {
                return NAMUWIKI;
            }
            if (HANEUM.equals(host)) {
                return HANEUM;
            }
            if (host.equals(NAVER_SEARCH) || host.equals(NAVER_BLOG) || host.equals(DESKTOP_NAVER_BLOG)) {
                return NAVER_GROUP;
            }
            if (host.endsWith(TISTORY_SUFFIX)) {
                return TISTORY_GROUP;
            }
            return NAMUWIKI;
        } catch (IllegalArgumentException ex) {
            return NAMUWIKI;
        }
    }

    /**
     * @param sounds         The Hangul reading of each line from the dictionary, empty where there is none.
     * @param minimumPercent How much of the lyrics the page has to have.
     * @param refusing       Sites that are not to be asked. A site that refuses a request is added.
     * @return Null if no page has even a part of these lyrics.
     */
    @Nullable
    Found resolve(String title, String artist, List<String> originals, List<String> sounds, int minimumPercent,
                  Set<String> refusing, Fetcher fetcher) throws IOException {
        if (title.length() > 300 || artist.length() > 500
                || String.join("\n", originals).length() > MAX_LYRICS_CHARS) {
            return null;
        }
        final List<String> titles = titles(title, artist);
        final List<String> firstTitles = titles.subList(0, Math.min(2, titles.size()));
        final String singer = artist.split("[,/&、]")[0].trim();
        final Set<String> names = new HashSet<>();
        for (String name : titles) {
            names.add(normalize(name));
        }

        // Pages to read come before the next step to find more of them. The cheapest step is first.
        final Deque<String> pages = new ArrayDeque<>();
        final Deque<Step> steps = new ArrayDeque<>();
        final Set<String> searched = new LinkedHashSet<>(firstTitles);
        final String spelled = spellInHangul(titles.get(0));
        if (!spelled.isEmpty()) {
            searched.add(spelled);
        }
        for (String name : searched) {
            steps.add(new Step("https://" + HANEUM + "/songs?q=" + encode(name), Kind.HANEUM_SEARCH));
        }
        final boolean romanized = !isJapanese(title) && !HANGUL.matcher(title).find() && !singer.isEmpty();
        if (romanized) {
            steps.add(new Step(songsOf(singer, 1), Kind.HANEUM_ARTIST));
        }
        int artistPage = 1;
        for (String name : firstTitles) {
            // A bracketed or feat. variant is never the name of an article.
            if (!name.matches("(?is).*(?:[\\[\\]()（）]|\\bfeat\\b|\\bft\\.).*")) {
                if (!singer.isEmpty()) {
                    steps.add(new Step(article(name + "(" + singer + ")"), Kind.PAGE));
                }
                steps.add(new Step(article(name), Kind.PAGE));
            }
        }
        steps.add(new Step(search(titles.get(0), "title"), Kind.WIKI_SEARCH));
        // Music services romanize Japanese titles. The article of the artist links the songs by their names.
        if (romanized) {
            steps.add(new Step(article(singer), Kind.ARTIST));
        }
        // The lyrics themselves find an article whatever it is called, such as the one of an album.
        final String line = distinctiveLine(originals);
        if (line != null) {
            steps.add(new Step(search(line, "content"), Kind.WIKI_SEARCH));
        }
        // Last resort: discover Tistory and mobile Naver blog lyric posts via Naver mobile search.
        steps.add(new Step("https://" + NAVER_SEARCH + "/search.naver?query="
                + encode((titles.get(0) + " " + singer + " 가사 발음 해석").trim()), Kind.NAVER_RESULTS));
        if (line != null) {
            steps.add(new Step("https://" + NAVER_SEARCH + "/search.naver?query="
                    + encode(line + " 가사 해석"), Kind.NAVER_RESULTS));
        }

        final Set<String> visited = new HashSet<>();
        IOException failure = null;
        Found closest = null;
        // The first page that fits, with the lines it lacks from later ones.
        Found used = null;
        int maximum = MAX_PAGES;
        while (visited.size() < maximum && !Thread.currentThread().isInterrupted()) {
            final Step step = !pages.isEmpty() ? new Step(pages.poll(), Kind.PAGE) : steps.poll();
            if (step == null) {
                break;
            }
            final String url = step.url();
            if (refusing.contains(host(url)) || !visited.add(url)) {
                continue;
            }
            final String html;
            final LyricsPageText page;
            try {
                html = fetcher.get(url);
                page = LyricsPageText.parse(html);
            } catch (Refused ex) {
                refusing.add(host(url));
                failure = ex;
                continue;
            } catch (IOException ex) {
                // A missing article is an answer like any other.
                failure = ex instanceof java.io.FileNotFoundException ? failure : ex;
                continue;
            }
            switch (step.kind()) {
                case HANEUM_SEARCH -> page.links().stream().filter(link -> link.startsWith("/songs/")).limit(4)
                        .forEach(link -> pages.add("https://" + HANEUM + link));
                case HANEUM_ARTIST -> {
                    final Map<String, List<String>> cards = LyricsPageText.songCards(html);
                    pages.addAll(songsSoundingLike(titles.get(0), cards));
                    if (cards.size() >= SONGS_ON_PAGE && artistPage < MAX_ARTIST_PAGES) {
                        steps.addFirst(new Step(songsOf(singer, ++artistPage), Kind.HANEUM_ARTIST));
                    }
                }
                case WIKI_SEARCH -> pages.addAll(articlesFound(page.links(), names));
                case ARTIST -> pages.addAll(articlesSoundingLike(titles.get(0), page.links()));
                case NAVER_RESULTS -> page.links().stream()
                        .filter(link -> link.startsWith("https://")
                                && !link.startsWith("https://" + NAVER_SEARCH + "/")
                                && isAllowed(link))
                        .limit(4)
                        .forEach(pages::add);
                case PAGE -> {
                    final Match match = match(originals, sounds, page);
                    if (match.fits(minimumPercent)) {
                        if (used == null) {
                            maximum = Math.min(MAX_PAGES, visited.size() + MAX_PAGES_TO_FILL);
                        }
                        used = used == null ? new Found(match, url, true)
                                : new Found(used.match().filledFrom(match), used.url(), true);
                        if (used.match().isComplete()) {
                            return used;
                        }
                        continue;
                    }
                    if (match.matchedPercent() >= MIN_SUGGESTED_PERCENT
                            && match.translationCount() + match.readingCount() > 0
                            && (closest == null || match.matchedPercent() > closest.match().matchedPercent())) {
                        closest = new Found(match, url, false);
                    }
                    // A page that lists several songs of the same name.
                    if (host(url).equals(NAMUWIKI)) {
                        page.links().stream().filter(link -> link.startsWith("/w/")
                                        && (link.contains("(") || link.contains("%28"))
                                        && names.contains(normalize(articleName(link))))
                                .limit(5).forEach(link -> pages.add(linked(link)));
                    }
                }
            }
        }
        if (used != null) {
            return used;
        }
        if (closest == null && failure != null) {
            throw failure;
        }
        return closest;
    }

    private enum Kind {
        PAGE, HANEUM_SEARCH, HANEUM_ARTIST, WIKI_SEARCH, ARTIST, NAVER_RESULTS
    }

    private record Step(String url, Kind kind) {
    }

    private static String songsOf(String artist, int page) {
        return "https://" + HANEUM + "/songs?q=" + encode(artist) + "&type=songs&sort=popular&page=" + page;
    }

    private static String article(String name) {
        return "https://" + NAMUWIKI + "/w/" + encode(name);
    }

    /** The address of a link, which pages write both encoded and as it is. */
    private static String linked(String link) {
        final StringBuilder out = new StringBuilder("https://" + NAMUWIKI + "/w");
        for (String part : fullArticleName(link).split("/")) {
            out.append('/').append(encode(part));
        }
        return out.toString();
    }

    private static String search(String text, String target) {
        return "https://" + NAMUWIKI + "/Search?q=" + encode(text) + "&namespace=" + encode("문서") + "&target=" + target;
    }

    /** Articles named like the song first, as the results also hold everything that mentions it. */
    private static List<String> articlesFound(List<String> links, Set<String> names) {
        final List<String> named = new ArrayList<>();
        final List<String> others = new ArrayList<>();
        for (String link : links) {
            if (link.startsWith("/w/") && !WIKI_PAGES.matcher(fullArticleName(link)).matches()) {
                (names.contains(normalize(articleName(link))) ? named : others).add(linked(link));
            }
        }
        named.addAll(others);
        return named.subList(0, Math.min(4, named.size()));
    }

    /** The two articles whose names sound most like a romanized title. */
    private List<String> articlesSoundingLike(String title, List<String> links) {
        final String wanted = titleSound(title);
        final Map<String, Double> scores = new LinkedHashMap<>();
        for (String link : links) {
            final String sound = link.startsWith("/w/") ? titleSound(articleName(link)) : "";
            final double score = similarity(wanted, sound);
            if (score >= .75) {
                scores.put(linked(link), score);
            }
        }
        return bestTwo(scores);
    }

    /** The two songs of an artist whose names sound most like a romanized title. */
    private List<String> songsSoundingLike(String title, Map<String, List<String>> cards) {
        final String wanted = titleSound(title);
        final Map<String, Double> scores = new LinkedHashMap<>();
        cards.forEach((link, names) -> {
            for (String name : names) {
                final double score = similarity(wanted, titleSound(name));
                if (score >= .75) {
                    scores.merge("https://" + HANEUM + link, score, Math::max);
                }
            }
        });
        return bestTwo(scores);
    }

    private static List<String> bestTwo(Map<String, Double> scores) {
        final List<String> found = new ArrayList<>(scores.keySet());
        found.sort((a, b) -> Double.compare(scores.get(b), scores.get(a)));
        return found.subList(0, Math.min(2, found.size()));
    }

    /** One spelling for a title in Latin letters, kana, kanji or Hangul. */
    private String titleSound(String title) {
        final StringBuilder out = new StringBuilder();
        for (String part : title.split("(?<=[가-힣])(?![가-힣])|(?<![가-힣])(?=[가-힣])")) {
            out.append(HANGUL.matcher(part).find() ? HangulPhonetics.toRomaji(part)
                    : isJapanese(part) ? KanaRomanizer.romanize(kana(part)) : part.toLowerCase(Locale.ROOT));
        }
        return soundKey(Normalizer.normalize(out, Normalizer.Form.NFD).replace('l', 'r').replace('v', 'b'));
    }

    /** Korean pages list titles in kana by their sound. Empty for a title with anything else in it. */
    private static String spellInHangul(String title) {
        final String key = normalize(title);
        return !key.isEmpty() && key.codePoints().allMatch(c -> c >= 0x3041 && c <= 0x3096 || c == 'ー')
                ? HangulPronunciation.fromKana(key) : "";
    }

    /** A line long enough to belong to only this song. Null if there is none. */
    @Nullable
    static String distinctiveLine(List<String> originals) {
        String best = null;
        for (String line : originals) {
            final int length = normalize(line).length();
            if (isJapanese(line) && length >= 10 && length <= 40
                    && (best == null || length > normalize(best).length())) {
                best = line.trim();
            }
        }
        return best;
    }

    /** The name of a linked article without the part in brackets that tells it from others. */
    private static String articleName(String link) {
        return fullArticleName(link).split("\\(", 2)[0];
    }

    private static String fullArticleName(String link) {
        try {
            return URLDecoder.decode(link.substring(3).split("\\?", 2)[0], "UTF-8");
        } catch (java.io.UnsupportedEncodingException | IllegalArgumentException ex) {
            return "";
        }
    }

    private static String encode(String text) {
        try {
            return URLEncoder.encode(text, "UTF-8").replace("+", "%20");
        } catch (java.io.UnsupportedEncodingException ex) {
            throw new IllegalStateException(ex);
        }
    }
}
