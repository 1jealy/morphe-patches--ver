/*
 * Copyright 2026 Morphe.
 * https://github.com/MorpheApp/morphe-patches
 *
 * Modified version: imports translations and readings from web pages. Not part of the original Morphe patches.
 *
 * See the included NOTICE file for GPLv3 Section 7 terms that apply to this code.
 */

package app.morphe.extension.music.patches.lyrics.study;

import java.util.ArrayList;
import java.util.List;

/**
 * Compares Hangul spellings of Japanese by sound. People write the same word as 키미 or 기미 and
 * 쇼오넨 or 쇼넨, so consonants are compared by where they are said and held vowels cost little.
 */
final class HangulPhonetics {

    private static final int HANGUL_BASE = 0xAC00;
    private static final int HANGUL_END = 0xD7A3;

    private static final String[] INITIALS = {
            "g", "k", "n", "d", "t", "r", "m", "b", "p", "s", "ss", "", "j", "ch", "ch", "k", "t", "p", "h"};
    private static final String[] VOWELS = {
            "a", "e", "ya", "e", "o", "e", "yo", "e", "o", "wa", "e", "e", "yo", "u", "wo", "we", "wi", "yu",
            "u", "i", "i"};
    /** Consonants that Korean writers use for each other, by index of {@link #INITIALS}. */
    private static final String INITIAL_CLASSES = "kknttrmppss0cccktph";

    static final double MAX_COST = 1;
    private static final double HELD_VOWEL_COST = 0.1;
    private static final double GAP_COST = 0.8;

    private HangulPhonetics() {
    }

    static boolean isSyllable(char c) {
        return c >= HANGUL_BASE && c <= HANGUL_END;
    }

    /** Writes out a vowel held with a dash, as in 후-샤. */
    static String writeHeldVowels(String text) {
        final StringBuilder out = new StringBuilder(text.length());
        for (int i = 0; i < text.length(); i++) {
            final char c = text.charAt(i);
            final char before = out.length() == 0 ? 0 : out.charAt(out.length() - 1);
            if ((c == '-' || c == 'ー' || c == '―' || c == '~' || c == '〜') && isSyllable(before)) {
                if ((before - HANGUL_BASE) % 28 == 0) {
                    out.append(switch (vowelClass(before)) {
                        case 'a' -> '아';
                        case 'i' -> '이';
                        case 'e' -> '에';
                        case 'o' -> '오';
                        default -> '우';
                    });
                }
            } else {
                out.append(c);
            }
        }
        return out.toString();
    }

    static String syllables(String text) {
        final StringBuilder out = new StringBuilder(text.length());
        for (int i = 0; i < text.length(); i++) {
            if (isSyllable(text.charAt(i))) {
                out.append(text.charAt(i));
            }
        }
        return out.toString();
    }

    /** From 0 for two spellings of one sound to 1 for unrelated syllables. */
    static double cost(char first, char second) {
        final char a = plain(first);
        final char b = plain(second);
        if (a == b) {
            return 0;
        }
        final double vowel = vowelClass(a) == vowelClass(b) ? 0 : 0.6;
        final double initial = initialClass(a) == initialClass(b) ? 0 : 0.6;
        final double ending = finalClass(a) == finalClass(b) ? 0 : 0.2;
        return Math.min(MAX_COST, vowel + initial + ending);
    }

    /** つ is spelled 츠, 쓰 or 쯔. */
    private static char plain(char c) {
        return c == '쓰' || c == '쯔' ? '츠' : c;
    }

    /** Normalized syllable string used for repeated phonetic comparisons. */
    static String prepare(String text) {
        return syllables(writeHeldVowels(text));
    }

    /** From 0 for unrelated lines to 1 for two spellings of one line. */
    static double similarity(String a, String b) {
        return similarityPrepared(prepare(a), prepare(b));
    }

    /**
     * Same score as {@link #similarity(String, String)} for strings already passed through
     * {@link #prepare(String)}, using two rolling rows instead of a full matrix.
     */
    static double similarityPrepared(String first, String second) {
        if (first.isEmpty() || second.isEmpty()) {
            return 0;
        }
        final int n = first.length();
        final int m = second.length();
        double[] prev = new double[m + 1];
        double[] curr = new double[m + 1];
        for (int j = 1; j <= m; j++) {
            prev[j] = prev[j - 1] + gapCost(second, j - 1);
        }
        for (int i = 1; i <= n; i++) {
            final double firstGap = gapCost(first, i - 1);
            final char firstChar = first.charAt(i - 1);
            curr[0] = prev[0] + firstGap;
            for (int j = 1; j <= m; j++) {
                final double replace = prev[j - 1] + cost(firstChar, second.charAt(j - 1));
                final double delete = prev[j] + firstGap;
                final double insert = curr[j - 1] + gapCost(second, j - 1);
                curr[j] = Math.min(replace, Math.min(delete, insert));
            }
            final double[] swap = prev;
            prev = curr;
            curr = swap;
        }
        return 1 - prev[m] / Math.max(n, m);
    }

    /** Edit costs of every pair of prefixes. */
    static double[][] align(String a, String b) {
        final double[][] costs = new double[a.length() + 1][b.length() + 1];
        for (int i = 1; i <= a.length(); i++) {
            costs[i][0] = costs[i - 1][0] + gapCost(a, i - 1);
        }
        for (int j = 1; j <= b.length(); j++) {
            costs[0][j] = costs[0][j - 1] + gapCost(b, j - 1);
        }
        for (int i = 1; i <= a.length(); i++) {
            for (int j = 1; j <= b.length(); j++) {
                costs[i][j] = Math.min(costs[i - 1][j - 1] + cost(a.charAt(i - 1), b.charAt(j - 1)),
                        Math.min(costs[i - 1][j] + gapCost(a, i - 1), costs[i][j - 1] + gapCost(b, j - 1)));
            }
        }
        return costs;
    }

    /** For each offset of {@code b}, the offset of {@code a} it is lined up with. */
    static int[] offsetsInFirst(String a, String b, double[][] costs) {
        final int[] offsets = new int[b.length() + 1];
        int i = a.length();
        int j = b.length();
        offsets[j] = i;
        while (i > 0 || j > 0) {
            if (i > 0 && j > 0 && same(costs[i][j], costs[i - 1][j - 1] + cost(a.charAt(i - 1), b.charAt(j - 1)))) {
                i--;
                j--;
                offsets[j] = i;
            } else if (i > 0 && same(costs[i][j], costs[i - 1][j] + gapCost(a, i - 1))) {
                i--;
            } else {
                j--;
                offsets[j] = i;
            }
        }
        offsets[0] = 0;
        return offsets;
    }

    private static boolean same(double a, double b) {
        return Math.abs(a - b) < 1e-9;
    }

    /** A vowel that only holds the one before it is often left out. */
    private static double gapCost(String text, int at) {
        final char c = text.charAt(at);
        if (at == 0 || initial(c) != 11 || (c - HANGUL_BASE) % 28 != 0) {
            return GAP_COST;
        }
        final char before = vowelClass(text.charAt(at - 1));
        final char vowel = vowelClass(c);
        return before == vowel || before == 'o' && vowel == 'u' || before == 'e' && vowel == 'i'
                ? HELD_VOWEL_COST : GAP_COST;
    }

    private static int initial(char c) {
        return (c - HANGUL_BASE) / 588;
    }

    private static char initialClass(char c) {
        return INITIAL_CLASSES.charAt(initial(c));
    }

    private static char vowelClass(char c) {
        final String vowel = VOWELS[(c - HANGUL_BASE) % 588 / 28];
        return vowel.charAt(vowel.length() - 1);
    }

    /**
     * Whether Hangul text can be Japanese written by its sound. Japanese has no ㅓ or ㅡ apart from
     * す, つ and ず, and closes syllables only with ん and っ, while a Korean sentence can hardly do
     * without them.
     */
    static boolean looksJapanese(String text) {
        final String syllables = syllables(text);
        int foreign = 0;
        for (int i = 0; i < syllables.length(); i++) {
            foreign += isJapaneseSyllable(syllables.charAt(i)) ? 0 : 1;
        }
        return syllables.length() >= 3 && foreign * 12 <= syllables.length();
    }

    private static boolean isJapaneseSyllable(char c) {
        final int ending = (c - HANGUL_BASE) % 28;
        // ㄱ, ㄴ, ㅁ, ㅂ, ㅅ and ㅇ, which people write ん and っ with.
        if (ending != 0 && ending != 1 && ending != 4 && ending != 16 && ending != 17 && ending != 19
                && ending != 21) {
            return false;
        }
        return switch ((c - HANGUL_BASE) % 588 / 28) {
            // ㅐ, ㅒ, ㅓ, ㅕ, ㅙ, ㅚ, ㅝ and ㅢ.
            case 1, 3, 4, 6, 10, 11, 14, 19 -> false;
            case 18 -> initialClass(c) == 's' || initialClass(c) == 'c' || initialClass(c) == 't';
            default -> true;
        };
    }

    /** None, a nasal, or a stop that doubles the next consonant. */
    private static int finalClass(char c) {
        final int ending = (c - HANGUL_BASE) % 28;
        return ending == 0 ? 0 : ending == 4 || ending == 16 || ending == 21 ? 1 : 2;
    }

    /** The reading in Hepburn, which every reading is aligned to the lyrics in. */
    static String toRomaji(String hangul) {
        final StringBuilder out = new StringBuilder(hangul.length() * 2);
        final List<String> syllables = new ArrayList<>();
        for (int i = 0; i < hangul.length(); i++) {
            final char c = hangul.charAt(i);
            syllables.add(isSyllable(c) ? openSyllable(c) : String.valueOf(c));
        }
        for (int i = 0; i < hangul.length(); i++) {
            out.append(syllables.get(i));
            final char c = hangul.charAt(i);
            if (!isSyllable(c)) {
                continue;
            }
            final char next = i + 1 < syllables.size() ? syllables.get(i + 1).charAt(0) : ' ';
            final int ending = finalClass(c);
            if (ending == 1) {
                out.append("aiueoy".indexOf(next) >= 0 ? "n'" : "n");
            } else if (ending == 2 && "kgsztdhbpfjcr".indexOf(next) >= 0) {
                out.append(next == 'c' ? 't' : next);
            }
        }
        return out.toString();
    }

    private static String openSyllable(char c) {
        // Written alone for ん.
        if (c == '응') {
            return "n";
        }
        final int initialIndex = initial(c);
        final String vowel = VOWELS[(c - HANGUL_BASE) % 588 / 28];
        final boolean flat = (c - HANGUL_BASE) % 588 / 28 == 18;
        final String initial = INITIALS[initialIndex];
        final String plain = vowel.substring(vowel.length() - 1);
        final boolean glide = vowel.startsWith("y");
        return switch (initial) {
            // 쓰 is the standard spelling of つ, and 스 of す.
            case "ss" -> flat || vowel.equals("u") ? "tsu" : hiss(vowel, glide, plain);
            case "s" -> hiss(vowel, glide, plain);
            case "ch" -> flat ? "tsu" : "ch" + plain;
            case "j" -> flat ? "zu" : plain.equals("i") || plain.equals("u") || glide ? "j" + plain : "z" + plain;
            case "h" -> plain.equals("u") && !glide ? "fu" : "h" + vowel;
            case "t" -> plain.equals("u") ? "tsu" : plain.equals("i") ? "chi" : "t" + plain;
            case "d" -> plain.equals("u") ? "zu" : "d" + plain;
            case "" -> vowel.equals("wo") ? "o" : vowel;
            default -> initial + vowel;
        };
    }

    private static String hiss(String vowel, boolean glide, String plain) {
        return plain.equals("i") ? "shi" : glide ? "sh" + plain : "s" + vowel;
    }
}
