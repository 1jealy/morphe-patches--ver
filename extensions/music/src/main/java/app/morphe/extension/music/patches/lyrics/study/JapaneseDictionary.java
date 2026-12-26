/*
 * Copyright 2026 Morphe.
 * https://github.com/MorpheApp/morphe-patches
 *
 * Modified version: adds Japanese study tools to the lyrics. Not part of the original Morphe patches.
 *
 * See the included NOTICE file for GPLv3 Section 7 terms that apply to this code.
 */

package app.morphe.extension.music.patches.lyrics.study;

import androidx.annotation.Nullable;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import app.morphe.extension.music.patches.lyrics.romanizers.JapaneseWordAnalyzer.WordType;
import app.morphe.extension.music.patches.lyrics.romanizers.KanaRomanizer;
import app.morphe.extension.music.patches.lyrics.romanizers.ScriptDetector;

/** Japanese words with their Korean meanings. */
public final class JapaneseDictionary {

    /**
     * @param spellings  How the word is written with kanji, the usual one first. Empty if it never is.
     * @param readings   How it is read, in kana, the usual one first.
     * @param kinds      One letter for each part of speech, see {@code build.py}.
     * @param level      JLPT level from 5, the easiest, to 1. 0 if the word is on no list.
     * @param senses     The Korean words for each meaning, the most common meaning first.
     * @param brief      The meaning in a few words.
     * @param example    A sentence with the word, empty if there is none.
     */
    public record Entry(List<String> spellings, List<String> readings, String kinds, boolean common,
                        boolean usuallyKana, boolean uncertain, int level, List<String> senses,
                        String brief, String example, String exampleMeaning) {

        /** The same for every way to write the word, so that it is known wherever it is met. */
        public String key() {
            return spellings.isEmpty() ? readings.get(0) : spellings.get(0);
        }
    }

    /** So that the first meaning alone stands for a word with many. */
    private static final int BRIEF_WORDS = 3;
    /** Some sounds have dozens of words. The ones after these are hardly ever meant. */
    private static final int MAX_ENTRIES = 10;
    private static final int REMEMBERED = 400;

    /** Words in kana that are one of several words, and which one it is unless something says otherwise. */
    private static final Map<String, String> PREFERRED = Map.ofEntries(
            Map.entry("もの", "物"), Map.entry("いる", "居る"), Map.entry("よう", "様"), Map.entry("たび", "度"),
            Map.entry("いま", "今"), Map.entry("とき", "時"), Map.entry("ところ", "所"), Map.entry("ため", "為"),
            Map.entry("ほう", "方"), Map.entry("うち", "内"), Map.entry("まま", "儘"), Map.entry("こと", "事"),
            Map.entry("ひと", "人"), Map.entry("め", "目"), Map.entry("て", "手"), Map.entry("ひ", "日"),
            Map.entry("よる", "夜"), Map.entry("あめ", "雨"), Map.entry("そら", "空"), Map.entry("はな", "花"),
            Map.entry("かぜ", "風"), Map.entry("ほし", "星"), Map.entry("つき", "月"), Map.entry("なか", "中"),
            Map.entry("とる", "取る"), Map.entry("きる", "切る"), Map.entry("かける", "掛ける"), Map.entry("つく", "付く"),
            Map.entry("なく", "泣く"), Map.entry("あう", "会う"), Map.entry("みる", "見る"), Map.entry("する", "為る"),
            Map.entry("わけ", "訳"), Map.entry("やさしい", "優しい"), Map.entry("あつい", "熱い"), Map.entry("つらい", "辛い"),
            Map.entry("はなす", "話す"), Map.entry("きく", "聞く"), Map.entry("まつ", "待つ"), Map.entry("かえる", "帰る")
    );

    private final StudyDataFile words;
    private final StudyDataFile entries;
    private final Map<String, List<Entry>> lookedUp = new LinkedHashMap<>(16, .75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, List<JapaneseDictionary.Entry>> eldest) {
            return size() > REMEMBERED;
        }
    };

    JapaneseDictionary(StudyDataFile words, StudyDataFile entries) {
        this.words = words;
        this.entries = entries;
    }

    /** Every entry that is written or read like this, those that are used the most first. */
    public synchronized List<Entry> lookUp(String word) {
        final List<Entry> known = lookedUp.get(word);
        if (known != null) {
            return known;
        }
        final List<Entry> found = new ArrayList<>();
        final byte[] numbers = word.isEmpty() ? null : words.find(word);
        if (numbers != null) {
            for (int i = 0; i + 2 < numbers.length && found.size() < MAX_ENTRIES; i += 3) {
                found.add(parse(entries.line(
                        (numbers[i] & 0xFF) << 16 | (numbers[i + 1] & 0xFF) << 8 | numbers[i + 2] & 0xFF)));
            }
        }
        lookedUp.put(word, found);
        return found;
    }

    /**
     * The entry a word of a line most likely is.
     *
     * @param reading The reading of the base form in hiragana, empty if it is not known.
     * @param type    Null if it is not known.
     */
    @Nullable
    public Entry find(String base, String reading, @Nullable WordType type) {
        List<Entry> found = lookUp(base);
        if (found.isEmpty() && !ScriptDetector.contains(base, Character.UnicodeScript.HAN)) {
            // Lyrics write common words in katakana to stress them.
            found = lookUp(KanaRomanizer.toHiragana(base));
        }
        final String preferred = PREFERRED.get(base);
        Entry best = null;
        int bestScore = Integer.MIN_VALUE;
        for (int i = 0; i < found.size(); i++) {
            final Entry entry = found.get(i);
            // They come in the order of how often they are used.
            final int score = score(entry, base, reading, type) + Math.max(0, 5 - 2 * i)
                    + (entry.key().equals(preferred) ? 30 : 0);
            if (score > bestScore) {
                best = entry;
                bestScore = score;
            }
        }
        return best;
    }

    /** The entry with a number, which {@link StudyLevels} has the numbers of. */
    synchronized Entry entry(int number) {
        return parse(entries.line(number));
    }

    /**
     * The entry a word of a list most likely is, chosen like the words of a song. Null if there is none
     * that is read like this. An empty reading fits every entry.
     */
    @Nullable
    Entry findRead(String form, String reading) {
        final String wanted = KanaRomanizer.toHiragana(reading);
        final Entry entry = find(form, wanted, null);
        return entry == null || wanted.isEmpty() || indexOfReading(entry, wanted) >= 0 ? entry : null;
    }

    private static int score(Entry entry, String base, String reading, @Nullable WordType type) {
        int score = entry.common() ? 4 : 0;
        score += entry.level() > 0 ? 2 : 0;
        score -= entry.uncertain() ? 1 : 0;
        if (ScriptDetector.contains(base, Character.UnicodeScript.HAN)) {
            final int at = reading.isEmpty() ? -1 : indexOfReading(entry, reading);
            score += at == 0 ? 12 : at > 0 ? 10 : 0;
            score += base.equals(entry.key()) ? 1 : 0;
        } else {
            // A word that is mostly written with kanji is rarely the one meant by kana.
            score += entry.usuallyKana() || entry.spellings().isEmpty() ? 4 : 0;
        }
        for (char kind : (type == null ? "" : kindsOf(type)).toCharArray()) {
            if (entry.kinds().indexOf(kind) >= 0) {
                // The first part of speech is the one the word is known for.
                return score + (entry.kinds().charAt(0) == kind ? 9 : 7);
            }
        }
        return score;
    }

    private static int indexOfReading(Entry entry, String reading) {
        for (int i = 0; i < entry.readings().size(); i++) {
            if (KanaRomanizer.toHiragana(entry.readings().get(i)).equals(reading)) {
                return i;
            }
        }
        return -1;
    }

    private static String kindsOf(WordType type) {
        return switch (type) {
            case NOUN -> "nrSsu";
            case PRONOUN -> "r";
            case VERB -> "vS";
            case ADJECTIVE -> "i";
            case NA_ADJECTIVE -> "a";
            case ADVERB -> "d";
            case PARTICLE -> "t";
            case AUXILIARY -> "x";
            case OTHER -> "pcjfe";
        };
    }

    private static Entry parse(String line) {
        final String[] fields = line.split("\t", -1);
        final String flags = fields[3];
        final List<String> senses = List.of(fields[4].split("/"));
        int level = 0;
        for (int i = 0; i < flags.length(); i++) {
            if (Character.isDigit(flags.charAt(i))) {
                level = flags.charAt(i) - '0';
            }
        }
        final String[] first = senses.get(0).split(", ");
        return new Entry(list(fields[0]), list(fields[1]), fields[2], flags.indexOf('c') >= 0,
                flags.indexOf('k') >= 0, flags.indexOf('l') >= 0, level, senses,
                fields.length > 5 ? fields[5]
                        : String.join(", ", Arrays.copyOf(first, Math.min(first.length, BRIEF_WORDS))),
                fields.length > 6 ? fields[6] : "", fields.length > 7 ? fields[7] : "");
    }

    private static List<String> list(String field) {
        return field.isEmpty() ? List.of() : List.of(field.split(","));
    }
}
