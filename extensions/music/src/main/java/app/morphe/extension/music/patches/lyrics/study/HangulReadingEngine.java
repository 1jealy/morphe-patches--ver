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
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.regex.Pattern;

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

    private static final int MAX_PAGES = 12;
    private static final int MAX_LYRICS_CHARS = 40_000;
    private static final Pattern JAPANESE = Pattern.compile("[\\u3040-\\u30ff\\u3400-\\u9fff]");
    /** Authors write ー inside Hangul readings and translations; it alone is not Japanese text. */
    private static final Pattern JAPANESE_EXCEPT_LONG_MARK =
            Pattern.compile("[\\u3040-\\u30fb\\u30fd-\\u30ff\\u3400-\\u9fff]");
    private static final Pattern HANGUL = Pattern.compile("[가-힣]");
    private static final Pattern COVER = Pattern.compile("(?i)\\bcover(?:ed)?\\b|歌ってみた|カバー|커버(?:곡)?");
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

    record Found(Match match, String url) {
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

    // Reading a page.

    /** Original, reading and translation, one under the other. */
    List<Row> rows(LyricsPageText page) {
        final List<Row> rows = new ArrayList<>();
        final List<String> lines = page.lines();
        for (int i = 0; i + 2 < lines.size(); i++) {
            final String original = lines.get(i);
            final String reading = lines.get(i + 1);
            final String translation = lines.get(i + 2);
            if (!isJapanese(original) || HANGUL.matcher(original).find() || original.length() > 350
                    || !isKorean(reading) || !isKorean(translation) || normalize(original).length() < 2) {
                continue;
            }
            if (soundsLike(original, reading)) {
                rows.add(new Row(original, reading, translation));
            }
        }
        return rows;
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
                    row = closest(key, keys, rows);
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
    private static Row closest(String key, List<String> keys, List<Row> rows) {
        if (key.length() < 6) {
            return null;
        }
        double best = .94;
        Row candidate = null;
        boolean ambiguous = false;
        for (int j = 0; j < keys.size(); j++) {
            final double size = (double) keys.get(j).length() / key.length();
            if (size < .9 || size > 1.1) {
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
        if (tokenizer != null && !rows.isEmpty() && best.matchedPercent() < 100) {
            best = best.better(align(originals, rows, this::kana));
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
            return "https".equals(uri.getScheme()) && uri.getUserInfo() == null && uri.getPort() == -1
                    && (NAMUWIKI.equals(uri.getHost()) || HANEUM.equals(uri.getHost()));
        } catch (IllegalArgumentException ex) {
            return false;
        }
    }

    static String host(String url) {
        return url.startsWith("https://" + HANEUM + "/") ? HANEUM : NAMUWIKI;
    }

    /**
     * @param sounds         The Hangul reading of each line from the dictionary, empty where there is none.
     * @param minimumPercent How much of the lyrics the page has to have.
     * @param refusing       Sites that are not to be asked. A site that refuses a request is added.
     * @return Null if no page has these lyrics.
     */
    @Nullable
    Found resolve(String title, String artist, List<String> originals, List<String> sounds, int minimumPercent,
                  Set<String> refusing, Fetcher fetcher) throws IOException {
        if (title.length() > 300 || artist.length() > 500
                || String.join("\n", originals).length() > MAX_LYRICS_CHARS) {
            return null;
        }
        final List<String> titles = titles(title, artist);
        final Deque<String> pages = new ArrayDeque<>();
        final Deque<String> searches = new ArrayDeque<>();
        // Haneum is made for lyrics, so one search usually is enough.
        for (String name : titles.subList(0, Math.min(2, titles.size()))) {
            searches.add("https://" + HANEUM + "/songs?q=" + encode(name));
        }
        final Deque<String> articles = new ArrayDeque<>();
        for (String name : titles.subList(0, Math.min(2, titles.size()))) {
            // A bracketed or feat. variant is never the name of an article.
            if (!name.matches("(?is).*(?:[\\[\\]()（）]|\\bfeat\\b|\\bft\\.).*")) {
                final String singer = artist.split("[,/&、]")[0].trim();
                if (!singer.isEmpty()) {
                    articles.add("https://" + NAMUWIKI + "/w/" + encode(name + "(" + singer + ")"));
                }
                articles.add("https://" + NAMUWIKI + "/w/" + encode(name));
            }
        }

        final Set<String> names = new HashSet<>();
        for (String name : titles) {
            names.add(normalize(name));
        }
        final Set<String> visited = new HashSet<>();
        IOException failure = null;
        while (visited.size() < MAX_PAGES && !Thread.currentThread().isInterrupted()) {
            final boolean searching = pages.isEmpty() && !searches.isEmpty();
            final String url = !pages.isEmpty() ? pages.poll() : searching ? searches.poll() : articles.poll();
            if (url == null) {
                break;
            }
            if (refusing.contains(host(url)) || !visited.add(url)) {
                continue;
            }
            final LyricsPageText page;
            try {
                page = LyricsPageText.parse(fetcher.get(url));
            } catch (Refused ex) {
                refusing.add(host(url));
                failure = ex;
                continue;
            } catch (IOException ex) {
                // A missing article is an answer like any other.
                failure = ex instanceof java.io.FileNotFoundException ? failure : ex;
                continue;
            }
            if (searching) {
                page.links().stream().filter(link -> link.startsWith("/songs/")).limit(3)
                        .forEach(link -> pages.add("https://" + HANEUM + link));
                continue;
            }
            final Match match = match(originals, sounds, page);
            if (match.fits(minimumPercent)) {
                return new Found(match, url);
            }
            // A page that lists several songs of the same name.
            if (host(url).equals(NAMUWIKI)) {
                for (String link : page.links()) {
                    if (link.startsWith("/w/") && names.contains(normalize(articleName(link)))
                            && (link.contains("(") || link.contains("%28")) && articles.size() < 6) {
                        articles.addFirst("https://" + NAMUWIKI + link);
                    }
                }
            }
        }
        if (failure != null) {
            throw failure;
        }
        return null;
    }

    /** The name of a linked article without the part in brackets that tells it from others. */
    private static String articleName(String link) {
        try {
            return URLDecoder.decode(link.substring(3), "UTF-8").split("\\(", 2)[0];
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
