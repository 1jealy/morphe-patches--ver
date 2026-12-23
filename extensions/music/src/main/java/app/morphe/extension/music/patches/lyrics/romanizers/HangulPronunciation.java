/*
 * Copyright 2026 Morphe.
 * https://github.com/MorpheApp/morphe-patches
 *
 * Modified version: adds Hangul readings of Japanese lyrics. Not part of the original Morphe patches.
 *
 * See the included NOTICE file for GPLv3 Section 7 terms that apply to this code.
 */

package app.morphe.extension.music.patches.lyrics.romanizers;

import androidx.annotation.Nullable;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import app.morphe.extension.music.settings.Settings;

/**
 * Writes the Hepburn reading of a Japanese line in Hangul, such as {@code 키미 노} for
 * {@code kimi no}.
 *
 * <p>Every reading is aligned to its words in Latin letters, so this runs last, on the text about
 * to be drawn. A run of letters that is not Japanese syllables, such as an English word, is kept.
 * Voiceless consonants are always aspirated (か is 카, が is 가), so the two rows stay apart.
 */
public final class HangulPronunciation {

    /** Sits between two pieces of one word: no syllable is read across it. */
    private static final char BOUNDARY = '\u0001';

    private static final int HANGUL_BASE = 0xAC00;
    private static final int VOWEL_COUNT = 21;
    private static final int FINAL_COUNT = 28;
    private static final int FINAL_N = 4;
    private static final int FINAL_S = 19;
    /** Written for ん when there is no syllable before it to close. */
    private static final char LONE_N = '응';

    private static final String INITIALS = "ㄱㄲㄴㄷㄸㄹㅁㅂㅃㅅㅆㅇㅈㅉㅊㅋㅌㅍㅎ";
    private static final String VOWELS = "ㅏㅐㅑㅒㅓㅔㅕㅖㅗㅘㅙㅚㅛㅜㅝㅞㅟㅠㅡㅢㅣ";

    /** Consonants before a plain vowel. The longest spelling is matched first. */
    private static final Map<String, Character> ONSETS = Map.ofEntries(
            Map.entry("", 'ㅇ'), Map.entry("k", 'ㅋ'), Map.entry("g", 'ㄱ'), Map.entry("s", 'ㅅ'),
            Map.entry("z", 'ㅈ'), Map.entry("t", 'ㅌ'), Map.entry("d", 'ㄷ'), Map.entry("n", 'ㄴ'),
            Map.entry("h", 'ㅎ'), Map.entry("b", 'ㅂ'), Map.entry("p", 'ㅍ'), Map.entry("m", 'ㅁ'),
            Map.entry("r", 'ㄹ'), Map.entry("f", 'ㅍ'), Map.entry("v", 'ㅂ'), Map.entry("j", 'ㅈ'),
            Map.entry("ts", 'ㅊ'), Map.entry("ch", 'ㅊ')
    );

    /** One text and, for each index of the text it was made from, where that index went. */
    public record Converted(String text, int[] offsets) {
    }

    private record Syllable(char hangul, int length) {
    }

    private HangulPronunciation() {
    }

    public static boolean isEnabled() {
        return Settings.LYRICS_HANGUL_READING.get();
    }

    /** The reading in Hangul, with the Latin words of the original line left as they are. */
    public static String fromRomaji(String romaji, @Nullable String originalLine) {
        return convert(romaji, originalLine).text();
    }

    /** The reading of a run of kana in Hangul. */
    public static String fromKana(String kana) {
        return convert(KuromojiRomanizer.romanizeSeparatingN(kana), null).text();
    }

    /**
     * Same as {@link #fromRomaji}, and also maps every offset of {@code romaji} into the result.
     * A consonant that closes the syllable before it maps to the end of that syllable.
     */
    public static Converted convert(String romaji, @Nullable String originalLine) {
        final int length = romaji.length();
        final int[] offsets = new int[length + 1];
        final StringBuilder out = new StringBuilder(length);
        final List<String> latinWords = latinWords(originalLine);
        int nextLatinWord = 0;

        int at = 0;
        while (at < length) {
            int end = at;
            while (end < length && isReadingLetter(romaji, end)) {
                end++;
            }
            if (end == at) {
                offsets[at] = out.length();
                if (romaji.charAt(at) != BOUNDARY) {
                    out.append(romaji.charAt(at));
                }
                at++;
                continue;
            }
            final String run = romaji.substring(at, end);
            final int latinWord = indexOfLatinWord(latinWords, nextLatinWord, run);
            if (latinWord >= 0) {
                nextLatinWord = latinWord + 1;
            }
            if (latinWord >= 0 || !appendRun(run, at, out, offsets)) {
                for (int i = 0; i < run.length(); i++) {
                    offsets[at + i] = out.length();
                    if (run.charAt(i) != BOUNDARY) {
                        out.append(run.charAt(i));
                    }
                }
            }
            at = end;
        }
        offsets[length] = out.length();
        return new Converted(out.toString(), offsets);
    }

    /**
     * Converts the pieces of one written word together, so an ん or a small っ closes the syllable
     * of the piece before it. That piece's own text is then empty.
     */
    public static String[] convertPieces(List<String> pieces) {
        final StringBuilder joined = new StringBuilder();
        final int[] starts = new int[pieces.size() + 1];
        for (int i = 0; i < pieces.size(); i++) {
            if (i > 0) {
                joined.append(BOUNDARY);
            }
            starts[i] = joined.length();
            joined.append(pieces.get(i));
        }
        starts[pieces.size()] = joined.length();
        final Converted converted = convert(joined.toString(), null);
        final String[] out = new String[pieces.size()];
        for (int i = 0; i < out.length; i++) {
            final int from = converted.offsets()[starts[i]];
            final int to = Math.max(from, converted.offsets()[starts[i + 1]]);
            out[i] = converted.text().substring(from, to);
        }
        return out;
    }

    /**
     * Joins the syllables of each word in a reading that was put together from timed syllables, as
     * {@code "ka t ta"} is for {@code "katta"}. Only separators are replaced, so every offset stays.
     *
     * @param wholeLine The reading of the same line with its words apart, if there is one.
     */
    public static String joinSyllables(String romaji, @Nullable String wholeLine) {
        final StringBuilder out = new StringBuilder(romaji);
        if (wholeLine != null && joinLike(out, wholeLine)) {
            return out.toString();
        }
        // Without it, a consonant on its own can still only belong to the syllable before it.
        for (int i = 1; i + 1 < romaji.length(); i++) {
            final boolean alone = Character.isWhitespace(romaji.charAt(i - 1))
                    && Character.isWhitespace(romaji.charAt(i + 1));
            final char c = romaji.charAt(i);
            if (!alone || "nkgsztdhbpfjcr".indexOf(c) < 0) {
                continue;
            }
            out.setCharAt(i - 1, BOUNDARY);
            if (c != 'n') {
                out.setCharAt(i + 1, BOUNDARY);
            }
        }
        return out.toString();
    }

    /** Keeps only the spaces that {@code wholeLine} has too. False if the two spell different readings. */
    private static boolean joinLike(StringBuilder syllables, String wholeLine) {
        final StringBuilder joined = new StringBuilder(syllables);
        int at = 0;
        for (int i = 0; i < joined.length(); i++) {
            final char c = joined.charAt(i);
            if (Character.isLetterOrDigit(c)) {
                while (at < wholeLine.length() && !Character.isLetterOrDigit(wholeLine.charAt(at))) {
                    at++;
                }
                if (at >= wholeLine.length()
                        || Character.toLowerCase(wholeLine.charAt(at)) != Character.toLowerCase(c)) {
                    return false;
                }
                at++;
            } else if (Character.isWhitespace(c) && at < wholeLine.length()
                    && Character.isLetterOrDigit(wholeLine.charAt(at))) {
                joined.setCharAt(i, BOUNDARY);
            }
        }
        syllables.setLength(0);
        syllables.append(joined);
        return true;
    }

    /** Appends one run of letters, or changes nothing and returns false if it is not Japanese. */
    private static boolean appendRun(String run, int runStart, StringBuilder out, int[] offsets) {
        final int outStart = out.length();
        final String letters = plainLetters(run);
        // The offset of each syllable is only needed once the whole run is known to be readable.
        final int[] local = new int[run.length()];
        final boolean longVowels = Settings.LYRICS_HANGUL_LONG_VOWELS.get();
        // An apostrophe also marks a vowel that is said on its own, as at the end of 思う.
        boolean ownVowel = false;
        int at = 0;
        while (at < run.length()) {
            final char c = letters.charAt(at);
            if (c == BOUNDARY || isApostrophe(c) || c == '-') {
                ownVowel = isApostrophe(c);
                local[at++] = out.length();
                continue;
            }
            if (!longVowels && isVowel(c) && !ownVowel) {
                // A capital is a vowel held with ー.
                final boolean heldByMark = Character.isUpperCase(run.charAt(at));
                if (out.length() > outStart && holds(out.charAt(out.length() - 1), c, heldByMark)) {
                    local[at++] = out.length();
                    if (heldByMark && c == 'e') {
                        // ゲーム is written 게이무.
                        local[at - 1] = out.length();
                        out.append('이');
                    }
                    continue;
                }
            }
            ownVowel = false;
            final int closing = closingConsonant(letters, at);
            if (closing > 0) {
                if (!closeLastSyllable(out, outStart, closing) && closing == FINAL_N) {
                    local[at++] = out.length();
                    out.append(LONE_N);
                    continue;
                }
                local[at++] = out.length();
                continue;
            }
            final Syllable syllable = syllableAt(letters, at);
            if (syllable == null) {
                out.setLength(outStart);
                return false;
            }
            for (int i = 0; i < syllable.length(); i++) {
                local[at + i] = out.length();
            }
            out.append(syllable.hangul());
            at += syllable.length();
            // A macron is a held vowel, which is written out as in "ou".
            if (longVowels && isLongVowel(run.charAt(at - 1))) {
                out.append(compose('ㅇ', plainVowel(letters.charAt(at - 1))));
            }
        }
        System.arraycopy(local, 0, offsets, runStart, local.length);
        return true;
    }

    /** Whether a vowel only holds the one before it: う after お and う, or anything held with ー. */
    private static boolean holds(char syllable, char vowel, boolean heldByMark) {
        final int index = syllable - HANGUL_BASE;
        if (index < 0 || index % FINAL_COUNT != 0) {
            return false;
        }
        if (heldByMark) {
            return true;
        }
        return switch (VOWELS.charAt(index / FINAL_COUNT % VOWEL_COUNT)) {
            case 'ㅗ', 'ㅛ' -> vowel == 'u' || vowel == 'o';
            case 'ㅜ', 'ㅠ', 'ㅡ' -> vowel == 'u';
            case 'ㅔ', 'ㅖ' -> vowel == 'e';
            default -> false;
        };
    }

    /** The final consonant this letter is, or 0 if it opens a syllable of its own. */
    private static int closingConsonant(String letters, int at) {
        final char c = letters.charAt(at);
        final char next = at + 1 < letters.length() ? letters.charAt(at + 1) : 0;
        if (c == 'n') {
            final boolean glide = next == 'y' && at + 2 < letters.length()
                    && isVowel(letters.charAt(at + 2));
            return isVowel(next) || glide ? 0 : FINAL_N;
        }
        if (c == 'm') {
            return next == 'm' || next == 'b' || next == 'p' ? FINAL_N : 0;
        }
        if ("kgsztdhbpfjcr".indexOf(c) < 0) {
            return 0;
        }
        // A piece can hold only the doubled consonant, with the syllable it doubles in the next one.
        if (next == BOUNDARY && at + 2 < letters.length()) {
            return FINAL_S;
        }
        return next == c || c == 't' && next == 'c' ? FINAL_S : 0;
    }

    private static boolean closeLastSyllable(StringBuilder out, int outStart, int closing) {
        if (out.length() <= outStart) {
            return false;
        }
        final int last = out.length() - 1;
        final int syllable = out.charAt(last) - HANGUL_BASE;
        if (syllable < 0 || syllable % FINAL_COUNT != 0) {
            return false;
        }
        out.setCharAt(last, (char) (out.charAt(last) + closing));
        return true;
    }

    @Nullable
    private static Syllable syllableAt(String letters, int at) {
        int vowelAt = at;
        while (vowelAt < letters.length() && vowelAt - at < 3 && !isVowel(letters.charAt(vowelAt))) {
            vowelAt++;
        }
        if (vowelAt >= letters.length() || !isVowel(letters.charAt(vowelAt))) {
            return null;
        }
        final String onset = letters.substring(at, vowelAt);
        final char vowel = letters.charAt(vowelAt);
        final char hangul = compose(onset, vowel);
        return hangul == 0 ? null : new Syllable(hangul, vowelAt - at + 1);
    }

    /** The syllable for a Hepburn consonant and vowel, or 0 if there is none. */
    private static char compose(String onset, char vowel) {
        if (onset.equals("w")) {
            return compose('ㅇ', roundedVowel(vowel));
        }
        if (onset.equals("kw") || onset.equals("gw")) {
            return compose(onset.charAt(0) == 'k' ? 'ㅋ' : 'ㄱ', roundedVowel(vowel));
        }
        if (onset.equals("sh")) {
            return compose('ㅅ', glidedVowel(vowel));
        }
        if (onset.endsWith("y")) {
            final Character base = ONSETS.get(onset.substring(0, onset.length() - 1));
            if (base == null) {
                return 0;
            }
            return compose(base, base == 'ㅈ' ? plainVowel(vowel) : glidedVowel(vowel));
        }
        final Character base = ONSETS.get(onset);
        if (base == null) {
            return 0;
        }
        if (vowel == 'u') {
            switch (onset) {
                case "s", "z", "ts" -> {
                    return compose(base, 'ㅡ');
                }
                case "f" -> {
                    return compose('ㅎ', 'ㅜ');
                }
                default -> {
                }
            }
        }
        return compose(base, plainVowel(vowel));
    }

    private static char compose(char initial, char vowel) {
        return (char) (HANGUL_BASE
                + (INITIALS.indexOf(initial) * VOWEL_COUNT + VOWELS.indexOf(vowel)) * FINAL_COUNT);
    }

    private static char plainVowel(char vowel) {
        return switch (vowel) {
            case 'a' -> 'ㅏ';
            case 'i' -> 'ㅣ';
            case 'u' -> 'ㅜ';
            case 'e' -> 'ㅔ';
            default -> 'ㅗ';
        };
    }

    private static char glidedVowel(char vowel) {
        return switch (vowel) {
            case 'a' -> 'ㅑ';
            case 'i' -> 'ㅣ';
            case 'u' -> 'ㅠ';
            case 'e' -> 'ㅖ';
            default -> 'ㅛ';
        };
    }

    private static char roundedVowel(char vowel) {
        return switch (vowel) {
            case 'a' -> 'ㅘ';
            case 'i' -> 'ㅟ';
            case 'u' -> 'ㅜ';
            case 'e' -> 'ㅞ';
            // The particle を, which is said as a plain vowel.
            default -> 'ㅗ';
        };
    }

    /** Lower case without accents, one character for each character of the text. */
    private static String plainLetters(String text) {
        final StringBuilder out = new StringBuilder(text.length());
        for (int i = 0; i < text.length(); i++) {
            final char c = text.charAt(i);
            out.append(c < 0x80 ? Character.toLowerCase(c)
                    : isApostrophe(c) ? '\''
                    : Character.toLowerCase(
                            Normalizer.normalize(String.valueOf(c), Normalizer.Form.NFD).charAt(0)));
        }
        return out.toString();
    }

    private static boolean isLongVowel(char c) {
        return "āīūēōâîûêôĀĪŪĒŌÂÎÛÊÔ".indexOf(c) >= 0;
    }

    private static boolean isVowel(char c) {
        return c == 'a' || c == 'i' || c == 'u' || c == 'e' || c == 'o';
    }

    private static boolean isApostrophe(char c) {
        return c == '\'' || c == '\u2019';
    }

    /** Letters, and the marks that only belong to a reading when they stand between letters. */
    private static boolean isReadingLetter(String text, int at) {
        final char c = text.charAt(at);
        if (Character.isLetter(c)) {
            return Character.UnicodeScript.of(c) == Character.UnicodeScript.LATIN;
        }
        if (c != BOUNDARY && c != '-' && !isApostrophe(c)) {
            return false;
        }
        return at > 0 && at + 1 < text.length()
                && joinsLetters(text.charAt(at - 1)) && joinsLetters(text.charAt(at + 1));
    }

    private static boolean joinsLetters(char c) {
        return Character.isLetter(c) || c == BOUNDARY || isApostrophe(c);
    }

    /** The words the original line already writes in Latin letters, in order. */
    private static List<String> latinWords(@Nullable String originalLine) {
        final List<String> words = new ArrayList<>();
        if (originalLine == null) {
            return words;
        }
        int at = 0;
        while (at < originalLine.length()) {
            int end = at;
            while (end < originalLine.length() && isReadingLetter(originalLine, end)) {
                end++;
            }
            if (end > at) {
                words.add(originalLine.substring(at, end));
            }
            at = Math.max(end, at + 1);
        }
        return words;
    }

    private static int indexOfLatinWord(List<String> words, int from, String run) {
        for (int i = from; i < words.size(); i++) {
            if (words.get(i).equalsIgnoreCase(run)) {
                return i;
            }
        }
        return -1;
    }
}
