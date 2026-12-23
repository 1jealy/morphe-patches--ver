/*
 * Copyright 2026 Morphe.
 * https://github.com/MorpheApp/morphe-patches
 *
 * Modified version: tests of readings and web imports. Not part of the original Morphe patches.
 *
 * See the included NOTICE file for GPLv3 Section 7 terms that apply to this code.
 */

package app.morphe.extension.music.patches.lyrics.romanizers;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

import app.morphe.extension.music.patches.lyrics.romanizers.KuromojiTokenizer.Token;

public class JapaneseReadingFixesTest {

    /** Each word is {@code surface/reading/part of speech/detail}. */
    private static String read(String... words) {
        final List<Token> tokens = new ArrayList<>();
        for (String word : words) {
            final String[] parts = word.split("/");
            tokens.add(new Token(parts[0], parts[2], parts.length > 3 ? parts[3] : "一般", parts[0],
                    parts[1], parts[1], true));
        }
        final StringBuilder out = new StringBuilder();
        for (Token token : JapaneseReadingFixes.apply(tokens)) {
            out.append(token.reading());
        }
        return KanaRomanizer.toHiragana(out.toString());
    }

    private static String count(String number, String counter) {
        final List<String> words = new ArrayList<>();
        for (String digit : number.split("")) {
            words.add(digit + "/" + switch (digit) {
                case "一" -> "イチ";
                case "二" -> "ニ";
                case "三" -> "サン";
                case "四" -> "ヨン";
                case "六" -> "ロク";
                case "七" -> "ナナ";
                case "八" -> "ハチ";
                case "十" -> "ジュウ";
                case "何" -> "ナン";
                default -> digit;
            } + "/名詞/数");
        }
        words.add(counter + "/名詞/接尾");
        return read(words.toArray(new String[0]));
    }

    @Test
    public void countsPeople() {
        assertEquals("ひとり", count("一", "人/ニン"));
        assertEquals("ふたり", count("二", "人/ニン"));
        assertEquals("さんにん", count("三", "人/ニン"));
        assertEquals("よにん", count("四", "人/ニン"));
        assertEquals("じゅういちにん", count("十一", "人/ニン"));
        assertEquals("いちにんまえ", count("一", "人前/ニンマエ"));
    }

    @Test
    public void changesTheSoundOfCounters() {
        assertEquals("いっぽん", count("一", "本/ホン"));
        assertEquals("さんぼん", count("三", "本/ホン"));
        assertEquals("ろっぴき", count("六", "匹/ヒキ"));
        assertEquals("さんじゅっぷん", count("三十", "分/フン"));
        assertEquals("なんぼん", count("何", "本/ホン"));
        assertEquals("さんがい", count("三", "階/カイ"));
        assertEquals("はっさい", count("八", "歳/サイ"));
        assertEquals("ろくさい", count("六", "歳/サイ"));
        assertEquals("にほん", count("二", "本/ホン"));
    }

    @Test
    public void countsDays() {
        assertEquals("いちにち", count("一", "日/ニチ"));
        assertEquals("ふつか", count("二", "日/ニチ"));
        assertEquals("とおか", count("十", "日/ニチ"));
        assertEquals("はつか", count("二十", "日/ニチ"));
        assertEquals("じゅうよっか", count("十四", "日/ニチ"));
        assertEquals("ごがつついたち", read("五月/ゴガツ/名詞/副詞可能", "一/イチ/名詞/数", "日/ニチ/名詞/接尾"));
    }

    @Test
    public void readsDigitsAsOneNumber() {
        assertEquals("とおか", count("10", "日/ニチ"));
        assertEquals("さんびゃくろくじゅうごにち", count("365", "日/ニチ"));
        // Nothing counts it.
        assertEquals("2026", read("2/2/名詞/数", "0/0/名詞/数", "2/2/名詞/数", "6/6/名詞/数"));
    }

    @Test
    public void followsTheWordsAround() {
        assertEquals("ほかの", read("他/タ/名詞", "の/ノ/助詞/連体化"));
        assertEquals("たしゃ", read("他/タ/名詞", "社/シャ/名詞"));
        assertEquals("しごとをおこなっ", read("仕事/シゴト/名詞", "を/ヲ/助詞/格助詞", "行っ/イッ/動詞/自立"));
        assertEquals("がっこうにいっ", read("学校/ガッコウ/名詞", "に/ニ/助詞/格助詞", "行っ/オコナッ/動詞/自立"));
        assertEquals("あめがふり", read("雨/アメ/名詞", "が/ガ/助詞/格助詞", "降り/オリ/動詞/自立"));
        assertEquals("ばすをおり", read("バス/バス/名詞", "を/ヲ/助詞/格助詞", "降り/オリ/動詞/自立"));
        assertEquals("いちにちじゅう", read("一/イチ/名詞/数", "日/ニチ/名詞/接尾", "中/チュウ/名詞/接尾"));
    }
}
