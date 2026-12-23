/*
 * Copyright 2026 Morphe.
 * https://github.com/MorpheApp/morphe-patches
 *
 * Modified version: adds Japanese study tools to the lyrics. Not part of the original Morphe patches.
 *
 * See the included NOTICE file for GPLv3 Section 7 terms that apply to this code.
 */

package app.morphe.extension.music.patches.lyrics.romanizers;

import java.util.ArrayList;
import java.util.List;

import app.morphe.extension.music.patches.lyrics.romanizers.KuromojiTokenizer.Token;

/** Splits a Japanese line into the words a learner looks up, each with its reading and base form. */
public final class JapaneseWordAnalyzer {

    public enum WordType {
        NOUN, PRONOUN, VERB, ADJECTIVE, NA_ADJECTIVE, ADVERB, PARTICLE, AUXILIARY, OTHER
    }

    /**
     * @param surface The word as written in the line, with its endings.
     * @param base    The form a dictionary lists it under.
     * @param reading The reading of {@code surface} in hiragana, empty if it is not known.
     * @param hangul  How {@code surface} is said, in Hangul.
     * @param endings What follows the stem of a verb or an adjective, each in its base form.
     * @param compound The verb and the verb after it as one word, such as 歩き出す. Empty if there is none.
     */
    public record StudyWord(String surface, String base, String reading, String hangul, WordType type,
                            List<String> endings, String compound) {
    }

    private JapaneseWordAnalyzer() {
    }

    public static List<StudyWord> analyze(String line, KuromojiTokenizer tokenizer) {
        final List<StudyWord> words = new ArrayList<>();
        final List<Token> tokens = tokenizer.tokenize(line);
        int at = 0;
        while (at < tokens.size()) {
            final Token head = tokens.get(at);
            int end = at + 1;
            if ("数".equals(head.posDetail1())) {
                // A number and its counter are one word: 一人, 三本.
                while (end < tokens.size() && "数".equals(tokens.get(end).posDetail1())) {
                    end++;
                }
                if (end < tokens.size() && "接尾".equals(tokens.get(end).posDetail1())) {
                    end++;
                }
                words.add(toWord(tokens.subList(at, end)));
                at = end;
                continue;
            }
            if (!isJapaneseWord(head)) {
                at = end;
                continue;
            }
            while (end < tokens.size() && isEnding(head, tokens.get(end), tokens.get(end - 1))) {
                end++;
            }
            words.add(toWord(tokens.subList(at, end)));
            at = end;
        }
        return words;
    }

    /** The whole line in hiragana, with a space between words. */
    public static String lineReading(List<StudyWord> words) {
        final StringBuilder out = new StringBuilder();
        for (StudyWord word : words) {
            if (out.length() > 0) {
                out.append(' ');
            }
            out.append(word.reading().isEmpty() ? word.surface() : word.reading());
        }
        return out.toString();
    }

    /** How a whole line is said, in Hangul. */
    public static String lineHangul(String line, KuromojiTokenizer tokenizer) {
        return HangulPronunciation.fromRomaji(KuromojiRomanizer.romanizeLine(line, tokenizer), line);
    }

    /** The reading of a word on its own, such as the base form of a verb. */
    public static String readingOf(String word, KuromojiTokenizer tokenizer) {
        return hiragana(tokenizer.tokenize(word));
    }

    private static boolean isJapaneseWord(Token token) {
        if ("記号".equals(token.pos())) {
            return false;
        }
        final String surface = token.surfaceForm();
        return ScriptDetector.containsKana(surface)
                || ScriptDetector.contains(surface, Character.UnicodeScript.HAN);
    }

    /** Whether a token only inflects the verb or adjective before it, as た and ない do. */
    private static boolean isEnding(Token head, Token token, Token previous) {
        if (!"動詞".equals(head.pos()) && !"形容詞".equals(head.pos())) {
            return false;
        }
        final String detail = token.posDetail1();
        if ("助動詞".equals(token.pos())) {
            return !"です".equals(token.basicForm());
        }
        if ("形容詞".equals(token.pos())) {
            // 笑ってほしい and 泣きやすい.
            return "非自立".equals(detail) && (!"助詞".equals(previous.pos())
                    || "て".equals(previous.surfaceForm()) || "で".equals(previous.surfaceForm()));
        }
        if ("動詞".equals(token.pos())) {
            return "接尾".equals(detail) || "非自立".equals(detail);
        }
        if ("名詞".equals(token.pos()) && "接尾".equals(detail)) {
            // 泣きそう, 悲しげ and 切なさ. The other suffixes of the dictionary are words of their own.
            return switch (token.surfaceForm()) {
                case "そう", "げ" -> true;
                case "さ" -> "形容詞".equals(head.pos());
                default -> false;
            };
        }
        // Only the endings that are written as a part of the verb. から and けど join clauses.
        return "助詞".equals(token.pos()) && "接続助詞".equals(detail)
                && switch (token.surfaceForm()) {
            case "て", "で", "ちゃ", "じゃ", "ば" -> !"助詞".equals(previous.pos());
            default -> false;
        };
    }

    private static StudyWord toWord(List<Token> tokens) {
        final Token head = tokens.get(0);
        final StringBuilder surface = new StringBuilder();
        for (Token token : tokens) {
            surface.append(token.surfaceForm());
        }
        final String reading = hiragana(tokens);
        final WordType type = typeOf(head);
        final String said = type == WordType.PARTICLE ? spokenParticle(surface.toString(), reading) : reading;
        final boolean counted = "数".equals(head.posDetail1());
        final List<String> endings = new ArrayList<>();
        String compound = "";
        if (type == WordType.VERB || type == WordType.ADJECTIVE) {
            for (Token token : tokens.subList(1, tokens.size())) {
                endings.add(token.basicForm().isEmpty() ? token.surfaceForm() : token.basicForm());
            }
            if (!endings.isEmpty() && type == WordType.VERB && "動詞".equals(tokens.get(1).pos())
                    && "非自立".equals(tokens.get(1).posDetail1())) {
                compound = head.surfaceForm() + endings.get(0);
            }
        }
        return new StudyWord(surface.toString(), counted ? surface.toString() : head.basicForm(), reading,
                said.isEmpty() ? "" : hangul(said, tokens.get(tokens.size() - 1)), type, endings, compound);
    }

    private static String hangul(String kana, Token last) {
        return KuromojiRomanizer.endsWithSpokenU(last)
                ? HangulPronunciation.fromKana(kana.substring(0, kana.length() - 1)) + "우"
                : HangulPronunciation.fromKana(kana);
    }

    private static String hiragana(List<Token> tokens) {
        final StringBuilder out = new StringBuilder();
        for (Token token : tokens) {
            String reading = token.reading();
            if (reading.isEmpty()) {
                if (ScriptDetector.contains(token.surfaceForm(), Character.UnicodeScript.HAN)) {
                    return "";
                }
                reading = token.surfaceForm();
            }
            out.append(KanaRomanizer.toHiragana(reading));
        }
        return out.toString();
    }

    /** は, へ and を are said differently as particles than they are written. */
    private static String spokenParticle(String surface, String reading) {
        return switch (surface) {
            case "は" -> "わ";
            case "へ" -> "え";
            case "を" -> "お";
            case "には" -> "にわ";
            case "とは" -> "とわ";
            case "では" -> "でわ";
            default -> reading;
        };
    }

    private static WordType typeOf(Token token) {
        return switch (token.pos()) {
            case "名詞" -> switch (token.posDetail1()) {
                case "代名詞" -> WordType.PRONOUN;
                case "形容動詞語幹" -> WordType.NA_ADJECTIVE;
                default -> WordType.NOUN;
            };
            case "動詞" -> WordType.VERB;
            case "形容詞" -> WordType.ADJECTIVE;
            case "副詞" -> WordType.ADVERB;
            case "助詞" -> WordType.PARTICLE;
            case "助動詞" -> WordType.AUXILIARY;
            default -> WordType.OTHER;
        };
    }
}
