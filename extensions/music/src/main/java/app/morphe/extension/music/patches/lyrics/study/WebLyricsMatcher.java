/*
 * Copyright 2026 Morphe.
 * https://github.com/MorpheApp/morphe-patches
 *
 * Modified version: imports translations and readings from web pages. Not part of the original Morphe patches.
 *
 * See the included NOTICE file for GPLv3 Section 7 terms that apply to this code.
 */

package app.morphe.extension.music.patches.lyrics.study;

import androidx.annotation.Nullable;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

import app.morphe.extension.music.patches.lyrics.model.LyricsLine;
import app.morphe.extension.music.patches.lyrics.romanizers.HangulPronunciation;
import app.morphe.extension.music.patches.lyrics.romanizers.ScriptDetector;

/**
 * Finds the translation and the reading of each lyric line in the text of a web page.
 *
 * <p>Pages write them under each original line, in blocks one after the other, or without the
 * original at all. Lines are recognized by what they say rather than by where they stand: an
 * original line by its text, and a reading by its sound.
 */
public final class WebLyricsMatcher {

    /**
     * Aligned with the lyrics. A line that was not found is empty.
     *
     * @param matchedPercent How many of the lyric lines the page has in the original language.
     * @param lineCount      How many lyric lines have text.
     */
    public record Match(List<String> translations, List<String> readings, int matchedPercent, int lineCount) {

        /**
         * Whether this can be used without asking. The same originals show that it is the same song,
         * and the other lines have to be found for most of it, or there is little to use.
         */
        public boolean fits(int minimumPercent) {
            return lineCount > 0 && matchedPercent >= minimumPercent
                    && Math.max(translationCount(), readingCount()) * 2 >= lineCount;
        }

        /** Only the kinds of lines asked for. */
        public Match only(boolean translation, boolean reading) {
            final List<String> none = Collections.nCopies(translations.size(), "");
            return new Match(translation ? translations : none, reading ? readings : none,
                    matchedPercent, lineCount);
        }

        /** The match that found more. */
        public Match better(Match other) {
            return other.translationCount() + other.readingCount() > translationCount() + readingCount()
                    ? other : this;
        }

        /** With the lines this one lacks taken from another page of the same song. */
        public Match filledFrom(Match other) {
            return new Match(fill(translations, other.translations), fill(readings, other.readings),
                    Math.max(matchedPercent, other.matchedPercent), lineCount);
        }

        /** Whether nearly every line has both, so another page could hardly add to it. */
        public boolean isComplete() {
            return Math.min(translationCount(), readingCount()) * 10 >= lineCount * 9;
        }

        private static List<String> fill(List<String> lines, List<String> other) {
            final List<String> filled = new ArrayList<>(lines);
            for (int i = 0; i < filled.size(); i++) {
                if (filled.get(i).isEmpty()) {
                    filled.set(i, other.get(i));
                }
            }
            return filled;
        }

        public int translationCount() {
            return count(translations);
        }

        public int readingCount() {
            return count(readings);
        }

        private static int count(List<String> lines) {
            int count = 0;
            for (String line : lines) {
                if (!line.isEmpty()) {
                    count++;
                }
            }
            return count;
        }
    }

    private static final int MAX_PAGE_LINES = 4000;
    /** Lines under an original line that can still belong to it. */
    private static final int MAX_FOLLOWING_LINES = 4;
    private static final double MIN_TEXT_SIMILARITY = 0.72;
    private static final double MIN_SOUND_SIMILARITY = 0.68;
    /** Lower, as a whole stanza is compared and one misread line does not decide it. */
    private static final double MIN_STANZA_SOUND_SIMILARITY = 0.55;
    /** Below this share of the lyrics, a layout was not the one the page uses. */
    private static final double MIN_COVERAGE = 0.25;

    private static final Pattern KANA_IN_BRACKETS = Pattern.compile("[(（\\[][\\p{IsHiragana}\\p{IsKatakana}ー\\s]+[)）\\]]");
    /** Footnote marks and edit links of wikis. */
    private static final Pattern WIKI_MARKS = Pattern.compile("\\[(?:\\d{1,3}|편집)]");
    private static final Pattern NOT_TEXT = Pattern.compile("[^\\p{L}\\p{N}]+");
    private static final Pattern CELLS = Pattern.compile("\\t+|\\s+[/|｜／]\\s+");

    private final List<String> originals;
    private final String[] keys;
    private final List<String> sounds;
    private final boolean korean;
    private final boolean japanese;
    /** Whether there is a dictionary to compare readings with. */
    private final boolean hasSounds;
    private final List<String> page = new ArrayList<>();
    private final String[] translations;
    private final String[] readings;

    /**
     * @param originals The lyrics as shown.
     * @param sounds    The Hangul reading of each line from the dictionary, empty where there is none.
     * @param language  The language of the wanted translation.
     * @param selected  Whether the user marked this text on the page, so it holds nothing else.
     */
    public static Match match(List<String> originals, List<String> sounds, String pageText,
                              String language, boolean selected) {
        return new WebLyricsMatcher(originals, sounds, pageText, language).run(selected);
    }

    /** A line of the lyrics to search the web for. Null if none is long enough to find only this song. */
    @Nullable
    public static String searchLine(List<LyricsLine> lines) {
        final List<String> texts = new ArrayList<>(lines.size());
        for (LyricsLine line : lines) {
            texts.add(line.text() == null ? "" : line.text());
        }
        return HangulReadingEngine.distinctiveLine(texts);
    }

    private WebLyricsMatcher(List<String> originals, List<String> sounds, String pageText, String language) {
        this.originals = originals;
        this.sounds = sounds;
        korean = LyricsWebSearch.isKorean(language);
        japanese = originals.stream().anyMatch(ScriptDetector::containsKana);
        hasSounds = sounds.stream().anyMatch(sound -> !sound.isEmpty());
        keys = new String[originals.size()];
        for (int i = 0; i < keys.length; i++) {
            keys[i] = key(originals.get(i));
        }
        translations = new String[keys.length];
        readings = new String[keys.length];
        Arrays.fill(translations, "");
        Arrays.fill(readings, "");
        for (String line : pageText.split("\\R")) {
            for (String cell : CELLS.split(line)) {
                final String text = WIKI_MARKS.matcher(cell.replace('\u00A0', ' ')).replaceAll("").trim();
                if (!key(text).isEmpty() && page.size() < MAX_PAGE_LINES) {
                    page.add(text);
                }
            }
        }
    }

    private Match run(boolean selected) {
        final int[] anchors = anchorByText();
        final int lineCount = (int) Arrays.stream(keys).filter(key -> !key.isEmpty()).count();
        final int matchedPercent = lineCount == 0 ? 0 : countMatched(anchors) * 100 / lineCount;
        final boolean hasOriginals = covers(anchors);
        if (hasOriginals) {
            if (isInStanzas(anchors)) {
                readStanzas(anchors);
            } else {
                readBelow(anchors, true);
            }
        } else {
            final int[] spoken = hasSounds ? anchorBySound() : new int[keys.length];
            if (hasSounds && covers(spoken)) {
                for (int i = 0; i < spoken.length; i++) {
                    if (spoken[i] >= 0) {
                        readings[i] = page.get(spoken[i]);
                    }
                }
                readBelow(spoken, false);
            } else if (selected) {
                readOneToOne();
            }
        }
        repeatForSameLines();
        return new Match(List.of(translations), List.of(readings), matchedPercent, lineCount);
    }

    /** A line sung again counts, although the page may have it only once. */
    private int countMatched(int[] anchors) {
        final Set<String> found = new HashSet<>();
        for (int i = 0; i < anchors.length; i++) {
            if (anchors[i] >= 0) {
                found.add(keys[i]);
            }
        }
        int matched = 0;
        for (String key : keys) {
            matched += !key.isEmpty() && found.contains(key) ? 1 : 0;
        }
        return matched;
    }

    /** The page line that holds each lyric line, or -1. Both are gone through in order. */
    private int[] anchorByText() {
        final String[] pageKeys = new String[page.size()];
        final int[][] pageBigrams = new int[pageKeys.length][];
        for (int j = 0; j < pageKeys.length; j++) {
            pageKeys[j] = key(page.get(j));
            pageBigrams[j] = bigrams(pageKeys[j]);
        }
        final int[][] lineBigrams = new int[keys.length][];
        for (int i = 0; i < keys.length; i++) {
            lineBigrams[i] = bigrams(keys[i]);
        }
        return anchor((i, j) -> textSimilarity(keys[i], lineBigrams[i], pageKeys[j], pageBigrams[j]),
                MIN_TEXT_SIMILARITY,
                (i, j) -> pageKeys[j].length() > keys[i].length() && pageKeys[j].contains(keys[i]));
    }

    private int[] anchorBySound() {
        final int n = sounds.size();
        final int m = page.size();
        final String[] soundPrepared = new String[n];
        for (int i = 0; i < n; i++) {
            soundPrepared[i] = HangulPhonetics.prepare(sounds.get(i));
        }
        final boolean[] originalScript = new boolean[m];
        final String[] pagePrepared = new String[m];
        final boolean[] pageLooksJp = new boolean[m];
        for (int j = 0; j < m; j++) {
            final String text = page.get(j);
            originalScript[j] = isOriginalScript(text);
            if (!originalScript[j]) {
                if (hasSounds) {
                    pagePrepared[j] = HangulPhonetics.prepare(toHangul(text));
                } else if (japanese) {
                    pageLooksJp[j] = HangulPhonetics.looksJapanese(text);
                }
            }
        }
        return anchor((i, j) -> {
            if (originalScript[j]) {
                return 0;
            }
            if (sounds.get(i).isEmpty()) {
                return !hasSounds && japanese && pageLooksJp[j] ? 1 : 0;
            }
            return HangulPhonetics.similarityPrepared(pagePrepared[j], soundPrepared[i]);
        }, MIN_SOUND_SIMILARITY, (i, j) -> false);
    }

    private interface Similarity {
        double of(int line, int pageLine);
    }

    private interface Contains {
        boolean test(int line, int pageLine);
    }

    /** The pairs with the highest total similarity that keep the order of both sides. */
    private int[] anchor(Similarity similarity, double minimum, Contains holdsMore) {
        final int n = keys.length;
        final int m = page.size();
        final float[][] best = new float[n + 1][m + 1];
        for (int i = n - 1; i >= 0; i--) {
            final boolean empty = keys[i].isEmpty();
            for (int j = m - 1; j >= 0; j--) {
                float value = Math.max(best[i + 1][j], best[i][j + 1]);
                final double score = empty ? 0 : similarity.of(i, j);
                if (score >= minimum) {
                    // A page line can hold two lyric lines.
                    final float rest = holdsMore.test(i, j) ? Math.max(best[i + 1][j], best[i + 1][j + 1])
                            : best[i + 1][j + 1];
                    value = Math.max(value, (float) score + rest);
                }
                best[i][j] = value;
            }
        }
        final int[] anchors = new int[n];
        Arrays.fill(anchors, -1);
        int i = 0;
        int j = 0;
        while (i < n && j < m) {
            final double raw = keys[i].isEmpty() ? 0 : similarity.of(i, j);
            final float score = raw >= minimum ? (float) raw : 0f;
            if (score > 0) {
                final boolean more = holdsMore.test(i, j) && best[i + 1][j] >= best[i + 1][j + 1];
                final float rest = more ? best[i + 1][j] : best[i + 1][j + 1];
                if (best[i][j] == score + rest) {
                    anchors[i++] = j;
                    if (!more) {
                        j++;
                    }
                    continue;
                }
            }
            if (best[i][j] == best[i][j + 1]) {
                j++;
            } else {
                i++;
            }
        }
        return anchors;
    }

    /**
     * Reads the lines under each original line. Where the page puts the reading is decided for the
     * page as a whole: a line the dictionary misreads sounds like no reading, and is the very line
     * worth importing.
     */
    private void readBelow(int[] anchors, boolean withReading) {
        final Set<Integer> anchored = new HashSet<>();
        for (int anchor : anchors) {
            anchored.add(anchor);
        }
        final Map<Integer, List<String>> below = new LinkedHashMap<>();
        int previous = -1;
        for (int i = 0; i < anchors.length; i++) {
            if (anchors[i] >= 0 && anchors[i] != previous) {
                previous = anchors[i];
                below.put(i, linesBelow(anchors[i], anchored));
            }
        }

        final int usualPlace = withReading ? usualPlaceOfReading(below) : -1;
        for (Map.Entry<Integer, List<String>> entry : below.entrySet()) {
            final int line = entry.getKey();
            final List<String> texts = entry.getValue();
            int place = -1;
            if (withReading) {
                place = placeOfReading(line, texts);
                if (place < 0 && texts.size() >= 2 && usualPlace >= 0 && usualPlace < texts.size()) {
                    place = usualPlace;
                }
            }
            for (int k = 0; k < texts.size(); k++) {
                if (k == place) {
                    if (readings[line].isEmpty()) {
                        readings[line] = toHangul(texts.get(k));
                    }
                } else if (translations[line].isEmpty() && isTargetLanguage(texts.get(k))) {
                    translations[line] = texts.get(k);
                }
            }
        }
    }

    private List<String> linesBelow(int anchor, Set<Integer> anchored) {
        final List<String> texts = new ArrayList<>();
        for (int j = anchor + 1; j < page.size() && j <= anchor + MAX_FOLLOWING_LINES; j++) {
            if (anchored.contains(j) || isOriginalScript(page.get(j))) {
                break;
            }
            texts.add(page.get(j));
        }
        return texts;
    }

    private int placeOfReading(int line, List<String> texts) {
        for (int k = 0; k < texts.size(); k++) {
            if (soundSimilarity(line, texts.get(k)) >= MIN_SOUND_SIMILARITY) {
                return k;
            }
        }
        return -1;
    }

    /** The place most lines have their reading in, or -1 if the page has none under most lines. */
    private int usualPlaceOfReading(Map<Integer, List<String>> below) {
        final int[] votes = new int[MAX_FOLLOWING_LINES];
        int voters = 0;
        for (Map.Entry<Integer, List<String>> entry : below.entrySet()) {
            if (entry.getValue().size() < 2) {
                continue;
            }
            voters++;
            final int place = placeOfReading(entry.getKey(), entry.getValue());
            if (place >= 0) {
                votes[place]++;
            }
        }
        for (int place = 0; place < votes.length; place++) {
            if (votes[place] * 2 > voters) {
                return place;
            }
        }
        return -1;
    }

    /** Whether most original lines follow each other, with the other languages after several of them. */
    private static boolean isInStanzas(int[] anchors) {
        int adjacent = 0;
        int pairs = 0;
        int previous = -1;
        for (int anchor : anchors) {
            if (anchor < 0 || anchor == previous) {
                continue;
            }
            if (previous >= 0) {
                pairs++;
                adjacent += anchor == previous + 1 ? 1 : 0;
            }
            previous = anchor;
        }
        return adjacent * 2 > pairs;
    }

    /**
     * Stanzas, or the whole song, in one language after the other. Within one, only an equal count
     * tells the lines apart, so a stanza with a line more or less is left out rather than shifted.
     */
    private void readStanzas(int[] anchors) {
        final int[] lineAt = new int[page.size()];
        Arrays.fill(lineAt, -1);
        for (int i = anchors.length - 1; i >= 0; i--) {
            if (anchors[i] >= 0) {
                lineAt[anchors[i]] = i;
            }
        }
        int at = 0;
        while (at < lineAt.length) {
            if (lineAt[at] < 0) {
                at++;
                continue;
            }
            int end = at + 1;
            int last = at;
            while (end < lineAt.length && (lineAt[end] >= 0 || isOriginalScript(page.get(end)))) {
                last = lineAt[end] >= 0 ? end : last;
                end++;
            }
            int next = end;
            while (next < lineAt.length && lineAt[next] < 0 && !isOriginalScript(page.get(next))) {
                next++;
            }
            final int size = last - at + 1;
            final int following = next - end;
            // The rest of the page comes after the last stanza.
            final boolean exact = following == size || following == size * 2;
            if (exact || following > size && next == lineAt.length) {
                final boolean firstIsReading = readStanza(lineAt, at, end, size);
                if (following >= size * 2 && (exact || firstIsReading)) {
                    readStanza(lineAt, at, end + size, size);
                }
            }
            at = Math.max(next, end);
        }
    }

    /** @return Whether the lines were the reading. */
    private boolean readStanza(int[] lineAt, int originals, int from, int size) {
        double similarity = 0;
        int compared = 0;
        int translated = 0;
        for (int k = 0; k < size; k++) {
            final int line = lineAt[originals + k];
            if (line >= 0 && (!hasSounds || !sounds.get(line).isEmpty())) {
                similarity += soundSimilarity(line, page.get(from + k));
                compared++;
            }
            translated += isTargetLanguage(page.get(from + k)) ? 1 : 0;
        }
        final boolean reading = compared > 0 && similarity / compared >= MIN_STANZA_SOUND_SIMILARITY;
        if (!reading && translated * 2 < size) {
            return false;
        }
        for (int k = 0; k < size; k++) {
            final int line = lineAt[originals + k];
            if (line < 0) {
                continue;
            }
            final String text = page.get(from + k);
            if (reading) {
                if (readings[line].isEmpty()) {
                    readings[line] = toHangul(text);
                }
            } else if (translations[line].isEmpty() && isTargetLanguage(text)) {
                translations[line] = text;
            }
        }
        return reading;
    }

    private void readOneToOne() {
        final List<Integer> lines = new ArrayList<>();
        for (int i = 0; i < keys.length; i++) {
            if (!keys[i].isEmpty()) {
                lines.add(i);
            }
        }
        if (page.size() == lines.size()) {
            for (int k = 0; k < lines.size(); k++) {
                if (isTargetLanguage(page.get(k))) {
                    translations[lines.get(k)] = page.get(k);
                }
            }
        }
    }

    /** A page often writes a chorus out once. */
    private void repeatForSameLines() {
        final Map<String, String> translationOf = new HashMap<>();
        final Map<String, String> readingOf = new HashMap<>();
        for (int i = 0; i < keys.length; i++) {
            if (!translations[i].isEmpty()) {
                translationOf.putIfAbsent(keys[i], translations[i]);
            }
            if (!readings[i].isEmpty()) {
                readingOf.putIfAbsent(keys[i], readings[i]);
            }
        }
        for (int i = 0; i < keys.length; i++) {
            if (translations[i].isEmpty()) {
                translations[i] = translationOf.getOrDefault(keys[i], "");
            }
            if (readings[i].isEmpty()) {
                readings[i] = readingOf.getOrDefault(keys[i], "");
            }
        }
    }

    private boolean covers(int[] anchors) {
        int found = 0;
        int lines = 0;
        for (int i = 0; i < anchors.length; i++) {
            found += anchors[i] >= 0 ? 1 : 0;
            lines += keys[i].isEmpty() ? 0 : 1;
        }
        return lines > 0 && found >= Math.max(1, lines * MIN_COVERAGE);
    }

    private double soundSimilarity(int line, String text) {
        final String sound = sounds.get(line);
        if (isOriginalScript(text)) {
            return 0;
        }
        if (sound.isEmpty()) {
            return !hasSounds && japanese && HangulPhonetics.looksJapanese(text) ? 1 : 0;
        }
        return HangulPhonetics.similarity(toHangul(text), sound);
    }

    /** Readings are also written in Latin letters. */
    private static String toHangul(String text) {
        return ScriptDetector.contains(text, Character.UnicodeScript.HANGUL)
                ? text : HangulPronunciation.fromRomaji(text, null);
    }

    private static boolean isOriginalScript(String text) {
        return ScriptDetector.containsKana(text);
    }

    private boolean isTargetLanguage(String text) {
        return !korean || ScriptDetector.contains(text, Character.UnicodeScript.HANGUL);
    }

    static double textSimilarity(String a, String b) {
        return textSimilarity(a, bigrams(a), b, bigrams(b));
    }

    private static int[] bigrams(String text) {
        if (text.length() < 2) {
            return new int[0];
        }
        final int[] pairs = new int[text.length() - 1];
        for (int i = 0; i < pairs.length; i++) {
            pairs[i] = (text.charAt(i) << 16) | text.charAt(i + 1);
        }
        Arrays.sort(pairs);
        return pairs;
    }

    private static double textSimilarity(String a, int[] bigramsA, String b, int[] bigramsB) {
        if (a.isEmpty() || b.isEmpty()) {
            return 0;
        }
        if (a.equals(b)) {
            return 1;
        }
        final int shorter = Math.min(a.length(), b.length());
        if (shorter >= 4 && (a.contains(b) || b.contains(a))) {
            return 0.9;
        }
        if (shorter < 2 || shorter * 2 < Math.max(a.length(), b.length())) {
            return 0;
        }
        int shared = 0;
        int p = 0;
        int q = 0;
        while (p < bigramsA.length && q < bigramsB.length) {
            if (bigramsA[p] == bigramsB[q]) {
                shared++;
                p++;
                q++;
            } else if (bigramsA[p] < bigramsB[q]) {
                p++;
            } else {
                q++;
            }
        }
        return 2.0 * shared / (bigramsA.length + bigramsB.length);
    }

    /** What two copies of a line have in common: no spacing, punctuation, width or furigana. */
    public static String key(String text) {
        final String plain = Normalizer.normalize(KANA_IN_BRACKETS.matcher(text).replaceAll(""), Normalizer.Form.NFKC);
        return NOT_TEXT.matcher(plain).replaceAll("").toLowerCase(Locale.ROOT);
    }
}
