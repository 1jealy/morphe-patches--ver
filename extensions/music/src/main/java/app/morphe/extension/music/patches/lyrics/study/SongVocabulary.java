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
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import app.morphe.extension.music.patches.lyrics.romanizers.HangulPronunciation;
import app.morphe.extension.music.patches.lyrics.romanizers.JapaneseWordAnalyzer;
import app.morphe.extension.music.patches.lyrics.romanizers.JapaneseWordAnalyzer.StudyWord;
import app.morphe.extension.music.patches.lyrics.romanizers.JapaneseWordAnalyzer.WordType;
import app.morphe.extension.music.patches.lyrics.romanizers.KanaRomanizer;
import app.morphe.extension.music.patches.lyrics.romanizers.KuromojiTokenizer;
import app.morphe.extension.music.patches.lyrics.romanizers.ScriptDetector;
import app.morphe.extension.music.patches.lyrics.study.JapaneseDictionary.Entry;
import app.morphe.extension.music.patches.lyrics.study.VocabularyStore.SavedWord;

/** The words of a song, each looked up once however often it is sung. */
public final class SongVocabulary {

    /** More words than this are never one entry of the dictionary that a learner looks for. */
    private static final int MAX_JOINED = 4;

    /**
     * @param baseReading The reading of the base form, which is what a dictionary lists.
     * @param entry       Null if the dictionary does not have the word, and for the words with a note.
     * @param note        What a particle or an ending means, empty for a word with a meaning of its own.
     * @param expression  Whether this is a phrase whose words are listed on their own as well.
     */
    public record LineWord(StudyWord word, String baseReading, @Nullable Entry entry, String note,
                           boolean expression) {

        /** Tells the word from others in the lists of saved and known words. */
        public String key() {
            return entry == null ? word.base() : entry.key();
        }

        public int level() {
            return entry == null ? 0 : entry.level();
        }

        /** The meaning in a few words, empty if it is not known. */
        public String meaning() {
            return entry == null ? note : entry.brief();
        }

        /** Particles and endings are explained in a line, but are not vocabulary. */
        public boolean grammar() {
            return !note.isEmpty()
                    || !expression && (word.type() == WordType.PARTICLE || word.type() == WordType.AUXILIARY);
        }
    }

    /** @param lines The numbers of the lines the word is in. */
    public record SongWord(LineWord word, List<Integer> lines) {
    }

    /** @param words The words with this kanji. */
    public record SongKanji(String character, List<SongWord> words) {
    }

    private final KuromojiTokenizer tokenizer;
    @Nullable
    private final JapaneseDictionary dictionary;
    private final Map<Integer, List<LineWord>> lines = new LinkedHashMap<>();
    private final List<SongWord> words = new ArrayList<>();
    private final List<SongKanji> kanji = new ArrayList<>();

    /** @param numbers Which of the lines are in Japanese. */
    public SongVocabulary(List<String> texts, List<Integer> numbers, KuromojiTokenizer tokenizer,
                          @Nullable JapaneseDictionary dictionary) {
        this.tokenizer = tokenizer;
        this.dictionary = dictionary;
        final Map<String, List<LineWord>> sung = new LinkedHashMap<>();
        final Map<String, SongWord> byKey = new LinkedHashMap<>();
        for (int number : numbers) {
            // A chorus is only gone through once.
            final List<LineWord> found = sung.computeIfAbsent(texts.get(number).trim(), this::wordsOf);
            lines.put(number, found);
            for (LineWord word : found) {
                if (word.grammar() || word.entry() == null
                        && !ScriptDetector.contains(word.word().base(), Character.UnicodeScript.HAN)) {
                    continue;
                }
                final List<Integer> in = byKey.computeIfAbsent(word.key(),
                        key -> new SongWord(word, new ArrayList<>())).lines();
                if (in.isEmpty() || in.get(in.size() - 1) != number) {
                    in.add(number);
                }
            }
        }
        words.addAll(byKey.values());

        final Map<String, SongKanji> byCharacter = new LinkedHashMap<>();
        for (SongWord word : words) {
            for (String character : KanjiDictionary.charactersOf(word.word().word().surface())) {
                byCharacter.computeIfAbsent(character, key -> new SongKanji(key, new ArrayList<>())).words().add(word);
            }
        }
        kanji.addAll(byCharacter.values());
    }

    public List<LineWord> ofLine(int number) {
        final List<LineWord> found = lines.get(number);
        return found == null ? List.of() : found;
    }

    /**
     * The word of a line that a letter belongs to. Null if it belongs to none, such as punctuation.
     *
     * @param letter Counted without spaces, as the lyrics can be shown with other spaces.
     */
    @Nullable
    public LineWord wordAt(int number, String text, int letter) {
        return wordAt(ofLine(number), text, letter);
    }

    @Nullable
    static LineWord wordAt(List<LineWord> words, String text, int letter) {
        final String letters = text.replaceAll("\\s", "");
        int end = 0;
        for (LineWord word : words) {
            // An expression is made of words that are in the line as well.
            if (word.expression()) {
                continue;
            }
            final String surface = word.word().surface().replaceAll("\\s", "");
            final int start = letters.indexOf(surface, end);
            if (start < 0 || surface.isEmpty()) {
                continue;
            }
            end = start + surface.length();
            if (letter < end) {
                return letter >= start ? word : null;
            }
        }
        return null;
    }

    /** In the order they are first sung. */
    public List<SongWord> words() {
        return words;
    }

    public List<SongKanji> kanji() {
        return kanji;
    }

    @Nullable
    public SongWord find(String key) {
        for (SongWord word : words) {
            if (word.word().key().equals(key)) {
                return word;
            }
        }
        return null;
    }

    /** A word that is looked at outside of a line. */
    public static LineWord ofEntry(Entry entry) {
        final String reading = KanaRomanizer.toHiragana(entry.readings().get(0));
        return new LineWord(new StudyWord(entry.key(), entry.key(), reading, HangulPronunciation.fromKana(reading),
                typeOf(entry), List.of(), ""), reading, entry, "", false);
    }

    /** A word of the vocabulary. It keeps its meaning even if the dictionary does not have it. */
    public static LineWord ofSaved(SavedWord saved, @Nullable JapaneseDictionary dictionary) {
        Entry entry = null;
        if (dictionary != null) {
            for (Entry found : dictionary.lookUp(saved.word())) {
                if (found.key().equals(saved.word()) && (entry == null
                        || KanaRomanizer.toHiragana(found.readings().get(0)).equals(saved.reading()))) {
                    entry = found;
                }
            }
        }
        return new LineWord(new StudyWord(saved.form(), saved.form(), saved.reading(),
                HangulPronunciation.fromKana(saved.reading()), entry == null ? WordType.OTHER : typeOf(entry),
                List.of(), ""), saved.reading(), entry, "", false);
    }

    private List<LineWord> wordsOf(String line) {
        final List<StudyWord> split = JapaneseWordAnalyzer.analyze(line, tokenizer);
        final List<String> baseReadings = new ArrayList<>(split.size());
        final int[] starts = new int[split.size()];
        int from = 0;
        for (int i = 0; i < split.size(); i++) {
            final StudyWord word = split.get(i);
            baseReadings.add(word.base().equals(word.surface()) && !word.reading().isEmpty()
                    ? word.reading() : JapaneseWordAnalyzer.readingOf(word.base(), tokenizer));
            starts[i] = Math.max(from, line.indexOf(word.surface(), from));
            from = starts[i] + word.surface().length();
        }

        final List<LineWord> found = new ArrayList<>();
        int at = 0;
        while (at < split.size()) {
            final int[] count = {1};
            final LineWord joined = joined(split, baseReadings, starts, at, count);
            if (joined != null) {
                found.add(joined);
                if (!joined.expression()) {
                    at += count[0];
                    continue;
                }
            }
            found.add(lookUp(split.get(at), baseReadings.get(at)));
            at++;
        }
        return found;
    }

    private LineWord lookUp(StudyWord word, String baseReading) {
        final String note = GrammarNotes.of(word.surface(), word.base(), word.type());
        if (dictionary == null || !note.isEmpty()) {
            return new LineWord(word, baseReading, null, note, false);
        }
        if (!word.compound().isEmpty()) {
            final String reading = JapaneseWordAnalyzer.readingOf(word.compound(), tokenizer);
            final Entry entry = joinedEntry(word.compound(), reading);
            if (entry != null) {
                return new LineWord(new StudyWord(word.surface(), word.compound(), word.reading(), word.hangul(),
                        word.type(), word.endings().subList(1, word.endings().size()), ""), reading, entry, "", false);
            }
        }
        return new LineWord(word, baseReading, dictionary.find(word.base(), baseReading, word.type()), "", false);
    }

    /** The longest entry of the dictionary that starts here and that the tokenizer split up. */
    @Nullable
    private LineWord joined(List<StudyWord> split, List<String> baseReadings, int[] starts, int at, int[] count) {
        if (dictionary == null) {
            return null;
        }
        for (int size = Math.min(MAX_JOINED, split.size() - at); size > 1; size--) {
            final StringBuilder surface = new StringBuilder();
            final StringBuilder reading = new StringBuilder();
            final StringBuilder hangul = new StringBuilder();
            String baseStart = "";
            String readingStart = "";
            boolean together = true;
            boolean particle = false;
            for (int i = at; i < at + size; i++) {
                final StudyWord word = split.get(i);
                together &= i == at || starts[i] == starts[i - 1] + split.get(i - 1).surface().length();
                together &= !word.reading().isEmpty();
                particle |= word.type() == WordType.PARTICLE;
                baseStart = surface.toString();
                readingStart = reading.toString();
                surface.append(word.surface());
                reading.append(word.reading());
                hangul.append(word.hangul());
            }
            if (!together) {
                continue;
            }
            final int last = at + size - 1;
            Entry entry = joinedEntry(baseStart + split.get(last).base(), readingStart + baseReadings.get(last));
            String base = baseStart + split.get(last).base();
            String baseReading = readingStart + baseReadings.get(last);
            if (entry == null) {
                base = surface.toString();
                baseReading = reading.toString();
                entry = joinedEntry(base, baseReading);
            }
            if (entry != null) {
                count[0] = size;
                final StudyWord end = split.get(last);
                return new LineWord(new StudyWord(surface.toString(), base, reading.toString(), hangul.toString(),
                        typeOf(entry), base.contentEquals(surface) ? List.of() : end.endings(), ""), baseReading, entry, "", particle);
            }
        }
        return null;
    }

    /** The readings have to agree as well, since any two words can look like a third one together. */
    @Nullable
    private Entry joinedEntry(String word, String reading) {
        final boolean kanji = ScriptDetector.contains(word, Character.UnicodeScript.HAN);
        if (!kanji && word.length() < 3) {
            return null;
        }
        for (Entry entry : dictionary.lookUp(word)) {
            // Kana that happen to spell a word with kanji are left as they are.
            if (!kanji && (!entry.common() || !entry.usuallyKana() && !entry.spellings().isEmpty())) {
                continue;
            }
            for (String known : entry.readings()) {
                if (KanaRomanizer.toHiragana(known).equals(reading)) {
                    return entry;
                }
            }
        }
        return null;
    }

    private static WordType typeOf(Entry entry) {
        return entry.kinds().isEmpty() ? WordType.OTHER : switch (entry.kinds().charAt(0)) {
            case 'n', 'S', 's', 'u' -> WordType.NOUN;
            case 'r' -> WordType.PRONOUN;
            case 'v' -> WordType.VERB;
            case 'i' -> WordType.ADJECTIVE;
            case 'a' -> WordType.NA_ADJECTIVE;
            case 'd' -> WordType.ADVERB;
            default -> WordType.OTHER;
        };
    }
}
