/*
 * Copyright 2026 Morphe.
 * https://github.com/MorpheApp/morphe-patches
 *
 * Modified version: adds Japanese study tools to the lyrics. Not part of the original Morphe patches.
 *
 * See the included NOTICE file for GPLv3 Section 7 terms that apply to this code.
 */

package app.morphe.extension.music.patches.lyrics.study;

import java.io.IOException;
import androidx.annotation.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import app.morphe.extension.music.patches.lyrics.romanizers.ScriptDetector;
import app.morphe.extension.music.patches.lyrics.study.CourseItems.Item;
import app.morphe.extension.music.patches.lyrics.study.VocabularyStore.Kind;

/**
 * Finds the words in the notes of an Anki deck. Every deck names its fields differently, so they are
 * recognized by the names that decks for Japanese commonly use.
 */
final class AnkiNotes {

    /** The best name first. */
    private static final List<String> WORD_NAMES = List.of("word", "단어", "어휘", "표제어", "vocabulary", "vocab",
            "expression", "単語", "japanese", "일본어", "표기", "한자", "kanji", "front", "앞면", "앞");
    private static final List<String> READING_NAMES = List.of("reading", "읽기", "읽는법", "요미가나", "후리가나", "히라가나",
            "furigana", "kana", "hiragana", "読み", "読み方", "よみ", "발음", "가나");
    private static final List<String> MEANING_NAMES = List.of("meaning", "뜻", "의미", "단어뜻", "한국어뜻", "한국어", "korean",
            "해석", "意味", "back", "뒷면", "뒤");
    private static final List<String> LEVEL_NAMES = List.of("jlpt", "wordjlpt", "level", "급수", "레벨", "난이도");
    private static final Pattern EXAMPLE_NAME = Pattern.compile("예문|example|sentence|例文");
    private static final Pattern EXAMPLE_EXTRA = Pattern.compile("reading|audio|pitch|sense|음성|발음|읽기");

    private static final Pattern LEVEL = Pattern.compile("(?<![A-Za-z0-9])[Nn]\\s?([1-5])(?![0-9])");
    private static final Pattern RUBY = Pattern.compile("(?is)<r[tp]\\b[^>]*>.*?</r[tp]>|<(script|style)\\b.*?</\\1>");
    private static final Pattern LINE_END = Pattern.compile("(?i)<br\\s*/?>|</?(div|p|li|ul|tr|td|section|h\\d)\\b[^>]*>");
    private static final Pattern TAG = Pattern.compile("(?s)<[^>]*>");
    private static final Pattern SOUND = Pattern.compile("\\[(sound|anki):[^]]*]");
    /** Furigana are written as 食[た]べる. */
    private static final Pattern FURIGANA = Pattern.compile("\\s?([^\\s\\[\\]]*?)\\[([^\\]]*)]");
    private static final Pattern ENTITY = Pattern.compile("&(#x?[0-9A-Fa-f]+|[a-z]+);");
    private static final int MAX_MEANING = 120;
    private static final int MAX_EXAMPLE = 160;

    private final int word;
    private final int reading;
    private final int meaning;
    private final int level;
    private final List<Integer> examples = new ArrayList<>();

    private AnkiNotes(int word, int reading, int meaning, int level) {
        this.word = word;
        this.reading = reading;
        this.meaning = meaning;
        this.level = level;
    }

    /** Null if notes with these fields are not words. */
    @Nullable
    static AnkiNotes ofFields(List<String> names) {
        final List<String> plain = new ArrayList<>();
        for (String name : names) {
            final String lower = name.toLowerCase(Locale.ROOT).replaceAll("[^\\p{L}\\p{N}]", "");
            plain.add(EXAMPLE_NAME.matcher(lower).find() ? "" : lower);
        }
        final int word = find(plain, WORD_NAMES);
        final int meaning = find(plain, MEANING_NAMES);
        if (word < 0 || meaning < 0 || word == meaning) {
            return null;
        }
        final AnkiNotes notes = new AnkiNotes(word, find(plain, READING_NAMES), meaning, find(plain, LEVEL_NAMES));
        for (int i = 0; i < names.size(); i++) {
            final String lower = names.get(i).toLowerCase(Locale.ROOT);
            if (EXAMPLE_NAME.matcher(lower).find() && !EXAMPLE_EXTRA.matcher(lower).find()) {
                notes.examples.add(i);
            }
        }
        return notes;
    }

    private static int find(List<String> fields, List<String> names) {
        for (String name : names) {
            final int at = fields.indexOf(name);
            if (at >= 0) {
                return at;
            }
        }
        return -1;
    }

    /**
     * @param deck The names of the deck and those it is in.
     * @return Null if the note has no Japanese word with a meaning. The level is 0 if nothing says it.
     */
    @Nullable
    Item toItem(String[] fields, String tags, String deck) {
        final String form = withoutFurigana(oneLine(field(fields, word)));
        final String means = shorten(oneLine(field(fields, meaning)), MAX_MEANING);
        if (form.isEmpty() || form.length() > 30 || means.isEmpty() || !isJapanese(form)) {
            return null;
        }
        String read = kana(oneLine(field(fields, reading)));
        if (read.isEmpty() && !ScriptDetector.contains(form, Character.UnicodeScript.HAN)) {
            read = form;
        }
        int found = levelIn(field(fields, level));
        found = found == 0 ? levelIn(tags) : found;
        found = found == 0 ? levelIn(deck) : found;

        String example = "";
        String exampleMeaning = "";
        for (int at : examples) {
            for (String line : lines(field(fields, at))) {
                final boolean korean = ScriptDetector.contains(line, Character.UnicodeScript.HANGUL);
                if (example.isEmpty() && !korean && isJapanese(line)) {
                    example = withoutFurigana(line);
                } else if (!example.isEmpty() && exampleMeaning.isEmpty() && korean) {
                    exampleMeaning = line;
                }
            }
        }
        if (example.length() > MAX_EXAMPLE || exampleMeaning.length() > MAX_EXAMPLE) {
            example = "";
            exampleMeaning = "";
        }
        return new Item(Kind.WORD, form, form, read, means, found, example, exampleMeaning);
    }

    private static String field(String[] fields, int at) {
        return at >= 0 && at < fields.length ? fields[at] : "";
    }

    private static boolean isJapanese(String text) {
        return ScriptDetector.containsKana(text) || ScriptDetector.contains(text, Character.UnicodeScript.HAN);
    }

    static int levelIn(String text) {
        final Matcher matcher = LEVEL.matcher(text);
        return matcher.find() ? matcher.group(1).charAt(0) - '0' : 0;
    }

    private static String withoutFurigana(String text) {
        return FURIGANA.matcher(text).replaceAll("$1").trim();
    }

    private static String kana(String text) {
        final StringBuilder out = new StringBuilder();
        final Matcher matcher = FURIGANA.matcher(text);
        int at = 0;
        while (matcher.find()) {
            out.append(text, at, matcher.start());
            final String before = matcher.group(1);
            // Kana before the kanji are not below the furigana.
            int han = 0;
            while (han < before.length() && !Character.isIdeographic(before.charAt(han))) {
                han++;
            }
            out.append(before, 0, han).append(matcher.group(2));
            at = matcher.end();
        }
        return out.append(text.substring(at)).toString().trim();
    }

    private static String oneLine(String html) {
        return String.join(" / ", lines(html));
    }

    static List<String> lines(String html) {
        String text = RUBY.matcher(html).replaceAll("");
        text = LINE_END.matcher(text.replace('\n', ' ')).replaceAll("\n");
        text = entities(SOUND.matcher(TAG.matcher(text).replaceAll("")).replaceAll(""));
        final List<String> lines = new ArrayList<>();
        for (String line : text.split("\n")) {
            // Decks fill empty fields with characters that cannot be seen.
            final String plain = line.replaceAll("[\\p{Cf}\\p{Cc}]", "").replaceAll("[\\s\\u00A0]+", " ").trim();
            if (!plain.isEmpty()) {
                lines.add(plain);
            }
        }
        return lines;
    }

    private static String entities(String text) {
        final Matcher matcher = ENTITY.matcher(text);
        final StringBuffer out = new StringBuffer();
        while (matcher.find()) {
            matcher.appendReplacement(out, Matcher.quoteReplacement(entity(matcher.group(), matcher.group(1))));
        }
        return matcher.appendTail(out).toString();
    }

    private static String entity(String whole, String name) {
        try {
            if (name.startsWith("#")) {
                final boolean hex = name.length() > 1 && name.charAt(1) == 'x';
                return new String(Character.toChars(Integer.parseInt(name.substring(hex ? 2 : 1), hex ? 16 : 10)));
            }
        } catch (IllegalArgumentException ex) {
            return "";
        }
        return switch (name) {
            case "amp" -> "&";
            case "lt" -> "<";
            case "gt" -> ">";
            case "quot" -> "\"";
            case "nbsp" -> " ";
            default -> whole;
        };
    }

    private static String shorten(String text, int length) {
        return text.length() <= length ? text : text.substring(0, length - 1).trim() + "…";
    }
}
