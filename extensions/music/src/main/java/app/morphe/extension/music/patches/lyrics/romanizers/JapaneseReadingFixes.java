/*
 * Copyright 2026 Morphe.
 * https://github.com/MorpheApp/morphe-patches
 *
 * Modified version: corrects Japanese readings of the dictionary. Not part of the original Morphe patches.
 *
 * See the included NOTICE file for GPLv3 Section 7 terms that apply to this code.
 */

package app.morphe.extension.music.patches.lyrics.romanizers;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

import app.morphe.extension.music.patches.lyrics.romanizers.KuromojiTokenizer.Token;

/**
 * Corrects readings the IPADIC dictionary gets wrong. It gives most words one reading and does not
 * change the sound of a number and its counter, so 一人 comes out as "ichinin" and 一本 as "ichihon".
 *
 * <p>Every rule needs a word or a neighbor it is known to hold for. A reading that is only sometimes
 * wrong and has no such sign, such as 風車, is left to the dictionary.
 */
final class JapaneseReadingFixes {

    /** Readings of whole words, whether the dictionary holds them as one token or several. */
    private static final Map<String, String> WORDS = Map.<String, String>ofEntries(
            Map.entry("日本", "ニホン"), Map.entry("日本人", "ニホンジン"), Map.entry("日本一", "ニホンイチ"),
            Map.entry("貴女", "アナタ"), Map.entry("其処", "ソコ"), Map.entry("百合", "ユリ"),
            Map.entry("蒲公英", "タンポポ"), Map.entry("一片", "ヒトヒラ"), Map.entry("一途", "イチズ"),
            Map.entry("宝物", "タカラモノ"), Map.entry("春風", "ハルカゼ"), Map.entry("木の下", "キノシタ"),
            Map.entry("入り口", "イリグチ"), Map.entry("大勢", "オオゼイ"), Map.entry("共に", "トモニ"),
            Map.entry("正しく", "タダシク"), Map.entry("お家", "オウチ"), Map.entry("この頃", "コノゴロ"),
            Map.entry("この間", "コノアイダ"), Map.entry("その間", "ソノアイダ"), Map.entry("瞬く間", "マタタクマ"),
            Map.entry("花々", "ハナバナ"), Map.entry("星々", "ホシボシ"), Map.entry("島々", "シマジマ"),
            Map.entry("隅々", "スミズミ"), Map.entry("雨音", "アマオト"), Map.entry("波音", "ナミオト"),
            Map.entry("街中", "マチナカ"), Map.entry("町中", "マチナカ"), Map.entry("神々", "カミガミ"),
            Map.entry("石仏", "セキブツ"), Map.entry("花弁", "カベン"), Map.entry("管理人", "カンリニン"),
            Map.entry("被告人", "ヒコクニン"), Map.entry("施工", "セコウ"), Map.entry("品揃え", "シナゾロエ"),
            Map.entry("特化", "トッカ"), Map.entry("お手数", "オテスウ"), Map.entry("申込み", "モウシコミ"),
            Map.entry("健診", "ケンシン"), Map.entry("焙煎", "バイセン"), Map.entry("冷麺", "レイメン"),
            Map.entry("何でも", "ナンデモ"), Map.entry("何と", "ナント"), Map.entry("出ろ", "デロ")
    );
    private static final int MAX_WORD_TOKENS = 3;

    /** Counters that start with h: the sound changes after 1, 6, 8, 10 and 3. */
    private static final Map<String, String> VOICED_H_COUNTERS =
            Map.of("本", "ホン", "匹", "ヒキ", "杯", "ハイ", "票", "ヒョウ");
    private static final Map<String, String> PLOSIVE_H_COUNTERS =
            Map.of("分", "フン", "分間", "フンカン", "泊", "ハク", "歩", "ホ", "発", "ハツ");
    private static final Set<String> K_COUNTERS =
            Set.of("回", "階", "個", "軒", "曲", "巻", "件", "ヶ月", "か月", "カ月", "ヵ月", "ケ月");
    private static final Set<String> S_T_COUNTERS =
            Set.of("歳", "才", "冊", "週", "週間", "章", "種類", "隻", "足", "着", "頭", "通", "点", "体", "丁目");
    /** Counted with ひと and ふた rather than いち and に. */
    private static final Set<String> NATIVE_COUNTERS =
            Set.of("粒", "晩", "切れ", "箱", "束", "袋", "皿", "部屋", "通り", "握り", "息", "休み", "言", "筋", "目惚れ");

    private static final String[] DAYS = {"", "", "フツ", "ミッ", "ヨッ", "イツ", "ムイ", "ナノ", "ヨウ", "ココノ", "トオ"};
    private static final String[] THINGS = {"", "ヒト", "フタ", "ミッ", "ヨッ", "イツ", "ムッ", "ナナ", "ヤッ", "ココノ"};
    private static final String[] DIGITS =
            {"ゼロ", "イチ", "ニ", "サン", "ヨン", "ゴ", "ロク", "ナナ", "ハチ", "キュウ"};

    private static final Set<String> THROUGHOUT = Set.of("世界", "日本", "国", "体", "身体", "家", "学校", "会場",
            "島", "日", "晩", "年", "夏", "冬", "春", "秋");
    private static final Set<String> COLORS = Set.of("桜", "虹", "空", "水", "夢", "茜", "藍", "瑠璃", "薔薇", "バラ",
            "飴", "灰", "桃", "紅", "琥珀", "ピンク", "オレンジ", "夕日", "夕焼け");
    private static final Set<String> FALLING = Set.of("雨", "雪", "雹", "霰", "霙", "みぞれ", "大雨", "小雨", "粉雪", "大雪");
    private static final Set<String> PICTURES = Set.of("絵", "図", "漫画", "マンガ", "イラスト", "似顔絵", "地図",
            "落書き", "字", "文字", "線", "円", "顔");
    private static final Set<String> PATHS = Set.of("道", "先", "空", "海", "川", "街", "坂", "坂道", "橋", "夜", "中", "上", "前");
    private static final Set<String> SHOPS = Set.of("店", "お店", "ドア", "戸", "窓", "穴", "鍵", "席");
    private static final Set<String> FOODS = Set.of("料理", "カレー", "味", "唐辛子", "キムチ", "スープ", "ラーメン", "食べ",
            "胡椒", "ソース", "鍋", "麺");
    private static final Set<String> GOODS = Set.of("魚", "野菜", "果物", "漁港", "青果", "食材", "屋台", "買い物");
    private static final Set<String> PLACES = Set.of("道", "夜道", "路地", "場所", "公園", "駅", "街", "通り", "森", "海",
            "浜辺", "校舎", "教室", "部屋", "ところ", "所");
    private static final Set<String> INSTRUMENTS = Set.of("鐘", "笛", "鈴", "琴", "虫", "弦");

    /**
     * Spellings that lyrics like and the dictionary does not know, with one it does know that is read
     * the same and just as long.
     */
    private static final String[][] SPELLINGS = {
            {"失く", "無く"}, {"嗤", "笑"}, {"識ら", "知ら"}, {"識り", "知り"}, {"識る", "知る"}, {"識れ", "知れ"},
            {"識っ", "知っ"}, {"燈っ", "灯っ"}, {"燈る", "灯る"}, {"燈り", "灯り"}, {"燈し", "灯し"}, {"燈す", "灯す"},
            {"藻掻", "もが"}, {"手離", "手放"}, {"愛しむ", "慈しむ"}, {"愛しん", "慈しん"}, {"聲", "声"}, {"戀", "恋"},
            {"櫻", "桜"}, {"淚", "涙"}, {"泪", "涙"}, {"國", "国"}, {"靈", "霊"}, {"獨", "独"},
    };

    private JapaneseReadingFixes() {
    }

    static String respell(String text) {
        String spelled = text;
        for (String[] spelling : SPELLINGS) {
            if (spelled.contains(spelling[0])) {
                spelled = spelled.replace(spelling[0], spelling[1]);
            }
        }
        return spelled;
    }

    /** Gives the words back the way they are written in the line. */
    static List<Token> restoreSpelling(List<Token> tokens, String text) {
        final List<Token> restored = new ArrayList<>(tokens.size());
        int at = 0;
        for (Token token : tokens) {
            final int end = Math.min(text.length(), at + token.surfaceForm().length());
            final String surface = text.substring(at, end);
            at = end;
            if (surface.equals(token.surfaceForm())) {
                restored.add(token);
                continue;
            }
            // The base form starts like the word itself, so the same letters are put back.
            final String base = token.basicForm();
            int same = 0;
            while (same < base.length() && same < token.surfaceForm().length()
                    && base.charAt(same) == token.surfaceForm().charAt(same)) {
                same++;
            }
            restored.add(new Token(surface, token.pos(), token.posDetail1(), surface.substring(0, same)
                    + base.substring(same), token.reading(), token.pronunciation(), token.known()));
        }
        return restored;
    }

    static List<Token> apply(List<Token> tokens) {
        final List<Token> out = joinDigits(tokens);
        replaceWords(out);
        fixNumbers(out);
        for (int i = 0; i < out.size(); i++) {
            fixInContext(out, i);
        }
        return out;
    }

    // Words.

    private static void replaceWords(List<Token> tokens) {
        for (int i = 0; i < tokens.size(); i++) {
            final StringBuilder surface = new StringBuilder();
            for (int n = 1; n <= MAX_WORD_TOKENS && i + n <= tokens.size(); n++) {
                surface.append(tokens.get(i + n - 1).surfaceForm());
            }
            for (int n = Math.min(MAX_WORD_TOKENS, tokens.size() - i); n > 0; n--) {
                final String word = surface.toString();
                final String reading = WORDS.get(word);
                if (reading != null) {
                    final Token first = tokens.get(i);
                    final Token merged = "出ろ".equals(word)
                            ? new Token(word, "動詞", "自立", "出る", reading, reading, true)
                            : new Token(word, first.pos(), n == 1 ? first.posDetail1() : "一般",
                                    n == 1 ? first.basicForm() : word, reading, reading, true);
                    tokens.subList(i, i + n).clear();
                    tokens.add(i, merged);
                    break;
                }
                surface.setLength(surface.length() - tokens.get(i + n - 1).surfaceForm().length());
            }
        }
    }

    // Numbers.

    /** The dictionary holds each digit as a token of its own, so 10 would be read "ichi zero". */
    private static List<Token> joinDigits(List<Token> tokens) {
        final List<Token> out = new ArrayList<>(tokens.size());
        int i = 0;
        while (i < tokens.size()) {
            int end = i;
            final StringBuilder digits = new StringBuilder();
            while (end < tokens.size() && isDigits(tokens.get(end).surfaceForm())) {
                digits.append(tokens.get(end++).surfaceForm());
            }
            final int value = digits.length() == 0 || digits.length() > 4 ? -1 : digitsValue(digits);
            if (value < 0 || digits.length() > 1 && Character.digit(digits.charAt(0), 10) == 0) {
                out.add(tokens.get(i++));
                continue;
            }
            // A number that nothing counts, such as a year in a title, is left as digits.
            final boolean counted = end < tokens.size() && isCounter(tokens.get(end));
            if (!counted) {
                out.addAll(tokens.subList(i, end));
            } else {
                final String reading = readNumber(value);
                out.add(new Token(digits.toString(), "名詞", "数", digits.toString(), reading, reading, true));
            }
            i = end;
        }
        return out;
    }

    private static void fixNumbers(List<Token> tokens) {
        int i = 0;
        while (i < tokens.size()) {
            int end = i;
            while (end < tokens.size() && isNumber(tokens.get(end))) {
                end++;
            }
            if (end == i) {
                i++;
                continue;
            }
            fixHundreds(tokens, i, end);
            if (end < tokens.size()) {
                fixCounter(tokens, i, end);
            }
            i = end;
        }
    }

    /** 三百 is "sanbyaku" and 三千 "sanzen", where the dictionary joins the plain readings. */
    private static void fixHundreds(List<Token> tokens, int start, int end) {
        for (int i = start + 1; i < end; i++) {
            final String unit = tokens.get(i).surfaceForm();
            final String count = tokens.get(i - 1).surfaceForm();
            if (unit.equals("百")) {
                switch (count) {
                    case "三", "何" -> read(tokens, i, "ビャク");
                    case "六" -> {
                        read(tokens, i - 1, "ロッ");
                        read(tokens, i, "ピャク");
                    }
                    case "八" -> {
                        read(tokens, i - 1, "ハッ");
                        read(tokens, i, "ピャク");
                    }
                    default -> {
                    }
                }
            } else if (unit.equals("千")) {
                switch (count) {
                    case "三", "何" -> read(tokens, i, "ゼン");
                    case "一" -> read(tokens, i - 1, "イッ");
                    case "八" -> read(tokens, i - 1, "ハッ");
                    default -> {
                    }
                }
            }
        }
    }

    private static void fixCounter(List<Token> tokens, int start, int end) {
        final Token counterToken = tokens.get(end);
        final String counter = counterToken.surfaceForm();
        final String next = surfaceAt(tokens, end + 1);
        final String lastNumber = tokens.get(end - 1).surfaceForm();
        if (lastNumber.equals("何")) {
            fixCounterOfWhat(tokens, end, counter);
            return;
        }
        final int value = valueOf(tokens, start, end);
        if (value <= 0) {
            return;
        }
        final int last = end - 1;
        final int unit = value % 10;

        if (counter.equals("人") || counter.startsWith("人") && counterToken.reading().startsWith("ニン")) {
            final boolean asPeople = !counter.startsWith("人前") && !counter.startsWith("人称")
                    && !(counter.equals("人") && next.startsWith("前"));
            final String rest = counter.equals("人") ? "" : counterToken.reading().substring(2);
            if (value <= 2 && asPeople) {
                read(tokens, last, value == 1 ? "ヒト" : "フタ");
                read(tokens, end, "リ" + rest);
            } else if (unit == 4) {
                read(tokens, last, replaceLast(tokens.get(last), "ヨン", "ヨ"));
            }
            return;
        }
        if (counter.equals("日") || counter.equals("日間") || counter.equals("日目")) {
            fixDays(tokens, start, end, value, counter.equals("日") ? "" : counter.equals("日間") ? "カン" : "メ");
            return;
        }
        if (counter.equals("つ") && value < 10) {
            read(tokens, last, THINGS[value]);
            return;
        }
        if (counter.equals("歳") && value == 20 && !next.equals("代")) {
            readTwenty(tokens, start, end, "ハ", "タ");
            read(tokens, end, "チ");
            return;
        }
        if (NATIVE_COUNTERS.contains(counter) && value <= 2) {
            read(tokens, last, value == 1 ? "ヒト" : "フタ");
            if (counter.equals("言")) {
                read(tokens, end, "コト");
            }
            return;
        }
        if (counter.equals("時") || counter.equals("時間") || counter.equals("月") || counter.startsWith("年")
                || counter.equals("円")) {
            final boolean clock = counter.equals("時") || counter.equals("月");
            if (unit == 4) {
                read(tokens, last, replaceLast(tokens.get(last), "ヨン", counter.equals("月") ? "シ" : "ヨ"));
            } else if (unit == 7 && clock) {
                read(tokens, last, replaceLast(tokens.get(last), "ナナ", "シチ"));
            } else if (unit == 9 && (clock || counter.equals("時間"))) {
                read(tokens, last, replaceLast(tokens.get(last), "キュウ", "ク"));
            }
            return;
        }
        if (counter.equals("分") && value == 10 && !next.equals("前") && !next.equals("後") && !next.equals("間")
                && !next.equals("ほど") && !next.equals("以内") && !surfaceAt(tokens, start - 1).equals("時")
                && end - start == 1 && lastNumber.equals("十")) {
            read(tokens, end, "ブン");
            return;
        }

        final String voiced = VOICED_H_COUNTERS.get(counter);
        final String plosive = PLOSIVE_H_COUNTERS.get(counter);
        final boolean h = voiced != null || plosive != null;
        if (!h && !K_COUNTERS.contains(counter) && !S_T_COUNTERS.contains(counter)) {
            return;
        }
        final String plain = h ? (voiced != null ? voiced : plosive) : counterToken.reading();
        if (closes(value, h || K_COUNTERS.contains(counter))) {
            read(tokens, last, closeNumber(tokens.get(last).reading()));
            read(tokens, end, h ? toP(plain) : plain);
        } else if (unit == 3 && h) {
            read(tokens, end, voiced != null ? toB(plain) : toP(plain));
        } else if (unit == 3 && (counter.equals("階") || counter.equals("軒"))) {
            read(tokens, end, "ガ".equals(plain.substring(0, 1)) ? plain
                    : counter.equals("階") ? "ガイ" : "ゲン");
        } else if (unit == 4 && counter.startsWith("分")) {
            read(tokens, end, toP(plain));
        }
    }

    /** 何本 is "nanbon", the same change as after three. */
    private static void fixCounterOfWhat(List<Token> tokens, int at, String counter) {
        if (VOICED_H_COUNTERS.containsKey(counter)) {
            read(tokens, at, toB(VOICED_H_COUNTERS.get(counter)));
        } else if (PLOSIVE_H_COUNTERS.containsKey(counter)) {
            read(tokens, at, toP(PLOSIVE_H_COUNTERS.get(counter)));
        } else if (counter.equals("階")) {
            read(tokens, at, "ガイ");
        }
        read(tokens, at - 1, "ナン");
    }

    private static void fixDays(List<Token> tokens, int start, int end, int value, String suffix) {
        final int last = end - 1;
        if (value == 1) {
            // The first of a month, unlike a single day.
            final String previous = surfaceAt(tokens, start - 1);
            if (previous.endsWith("月") && suffix.isEmpty()) {
                read(tokens, last, "ツイ");
                read(tokens, end, "タチ");
            }
        } else if (value <= 10) {
            read(tokens, last, DAYS[value]);
            read(tokens, end, "カ" + suffix);
        } else if (value == 20) {
            readTwenty(tokens, start, end, "ハ", "ツ");
            read(tokens, end, "カ" + suffix);
        } else if (value == 14 || value == 24) {
            read(tokens, last, replaceLast(tokens.get(last), "ヨン", "ヨッ"));
            read(tokens, end, "カ" + suffix);
        }
    }

    /** Twenty is two tokens in kanji and one in digits. */
    private static void readTwenty(List<Token> tokens, int start, int end, String first, String second) {
        if (end - start == 2) {
            read(tokens, start, first);
            read(tokens, start + 1, second);
        } else {
            read(tokens, start, first + second);
        }
    }

    private static boolean closes(int value, boolean afterSix) {
        final int unit = value % 10;
        return unit == 1 || unit == 8 || unit == 0 && value % 1000 != 0 || afterSix && unit == 6;
    }

    /** The last syllable of a number before a doubled consonant: いち becomes いっ. */
    private static String closeNumber(String reading) {
        for (String ending : new String[]{"イチ", "ハチ", "ロク", "ヒャク", "ビャク", "ピャク"}) {
            if (reading.endsWith(ending)) {
                return reading.substring(0, reading.length() - 1) + "ッ";
            }
        }
        return reading.endsWith("ジュウ") ? reading.substring(0, reading.length() - 1) + "ッ" : reading;
    }

    private static String toP(String reading) {
        return shift(reading, 2);
    }

    private static String toB(String reading) {
        return shift(reading, 1);
    }

    /** ハ, バ and パ follow each other in Unicode, as do the rest of their row. */
    private static String shift(String reading, int by) {
        return (char) (reading.charAt(0) + by) + reading.substring(1);
    }

    static String readNumber(int value) {
        if (value == 0) {
            return DIGITS[0];
        }
        final StringBuilder out = new StringBuilder();
        final int thousands = value / 1000;
        if (thousands > 0) {
            out.append(thousands == 1 ? "" : thousands == 8 ? "ハッ" : DIGITS[thousands])
                    .append(thousands == 3 ? "ゼン" : "セン");
        }
        final int hundreds = value / 100 % 10;
        if (hundreds > 0) {
            out.append(switch (hundreds) {
                case 1 -> "ヒャク";
                case 3 -> "サンビャク";
                case 6 -> "ロッピャク";
                case 8 -> "ハッピャク";
                default -> DIGITS[hundreds] + "ヒャク";
            });
        }
        final int tens = value / 10 % 10;
        if (tens > 0) {
            out.append(tens == 1 ? "" : DIGITS[tens]).append("ジュウ");
        }
        if (value % 10 > 0) {
            out.append(DIGITS[value % 10]);
        }
        return out.toString();
    }

    private static boolean isNumber(Token token) {
        return "数".equals(token.posDetail1())
                && ("何".equals(token.surfaceForm()) || isDigits(token.surfaceForm())
                || kanjiDigit(token.surfaceForm()) > 0);
    }

    private static boolean isCounter(Token token) {
        return "接尾".equals(token.posDetail1()) || "つ".equals(token.surfaceForm())
                || NATIVE_COUNTERS.contains(token.surfaceForm()) || "月".equals(token.surfaceForm());
    }

    private static boolean isDigits(String text) {
        for (int i = 0; i < text.length(); i++) {
            if (Character.digit(text.charAt(i), 10) < 0) {
                return false;
            }
        }
        return !text.isEmpty();
    }

    private static int digitsValue(CharSequence digits) {
        int value = 0;
        for (int i = 0; i < digits.length(); i++) {
            value = value * 10 + Character.digit(digits.charAt(i), 10);
        }
        return value;
    }

    private static int kanjiDigit(String text) {
        return switch (text) {
            case "一" -> 1;
            case "二" -> 2;
            case "三" -> 3;
            case "四" -> 4;
            case "五" -> 5;
            case "六" -> 6;
            case "七" -> 7;
            case "八" -> 8;
            case "九" -> 9;
            case "十" -> 10;
            case "百" -> 100;
            case "千" -> 1000;
            default -> 0;
        };
    }

    /** The number the tokens spell, or 0 if they are digits in a row, as in 二〇二〇. */
    private static int valueOf(List<Token> tokens, int start, int end) {
        if (end - start == 1 && isDigits(tokens.get(start).surfaceForm())) {
            final String digits = tokens.get(start).surfaceForm();
            return digits.length() > 4 ? 0 : digitsValue(digits);
        }
        int total = 0;
        int pending = 0;
        for (int i = start; i < end; i++) {
            final int digit = kanjiDigit(tokens.get(i).surfaceForm());
            if (digit == 0 || digit < 10 && pending > 0) {
                return 0;
            }
            if (digit < 10) {
                pending = digit;
            } else {
                total += Math.max(1, pending) * digit;
                pending = 0;
            }
        }
        return total + pending;
    }

    private static String replaceLast(Token token, String from, String to) {
        final String reading = token.reading();
        return reading.endsWith(from) ? reading.substring(0, reading.length() - from.length()) + to : reading;
    }

    // Words whose reading depends on the words around them.

    private static void fixInContext(List<Token> tokens, int i) {
        final Token token = tokens.get(i);
        final String surface = token.surfaceForm();
        final String next = surfaceAt(tokens, i + 1);
        final String previous = surfaceAt(tokens, i - 1);
        switch (surface) {
            case "身体" -> {
                if (!isNoun(tokens, i + 1) && !isNoun(tokens, i - 1)) {
                    read(tokens, i, "カラダ");
                }
            }
            case "他" -> {
                if (!isNoun(tokens, i + 1) && !previous.equals("その")) {
                    read(tokens, i, "ホカ");
                }
            }
            case "皆" -> {
                if (next.equals("さん") || next.equals("様") || next.equals("さま")) {
                    read(tokens, i, "ミナ");
                } else if (!isNoun(tokens, i + 1)) {
                    read(tokens, i, "ミンナ");
                }
            }
            case "瞬い", "瞬く", "瞬き", "瞬か", "瞬け" -> {
                if ("瞬く".equals(token.basicForm())) {
                    read(tokens, i, token.reading().replace("マバタ", "マタタ"));
                }
            }
            case "獣" -> {
                if (!isNoun(tokens, i + 1)) {
                    read(tokens, i, "ケモノ");
                }
            }
            case "傍" -> {
                if (!isNoun(tokens, i + 1) && !isNoun(tokens, i - 1)) {
                    read(tokens, i, "ソバ");
                }
            }
            case "何" -> {
                if (next.startsWith("だ") || next.startsWith("で") || next.equals("の") || next.equals("な")
                        || next.equals("て") || next.equals("と")) {
                    read(tokens, i, "ナン");
                }
            }
            case "今" -> {
                if ("コン".equals(token.reading()) && !isNoun(tokens, i + 1)) {
                    read(tokens, i, "イマ");
                }
            }
            case "間" -> {
                if ("マ".equals(token.reading()) && describesNoun(tokens, i - 1)) {
                    read(tokens, i, "アイダ");
                }
            }
            case "後" -> {
                if ("ノチ".equals(token.reading()) && describesNoun(tokens, i - 1)) {
                    read(tokens, i, "アト");
                }
            }
            case "方" -> fixPersonOrDirection(tokens, i, previous, next);
            case "中" -> {
                if ("チュウ".equals(token.reading()) && THROUGHOUT.contains(previous)
                        && (!previous.equals("日") || i > 1 && isNumber(tokens.get(i - 2)))) {
                    read(tokens, i, "ジュウ");
                }
            }
            case "色" -> {
                if (COLORS.contains(previous)) {
                    read(tokens, i, "イロ");
                }
            }
            case "音" -> {
                if (previous.equals("の") && INSTRUMENTS.contains(surfaceAt(tokens, i - 2))) {
                    read(tokens, i, "ネ");
                }
            }
            case "会社" -> {
                if (isNoun(tokens, i - 1) && !"代名詞".equals(tokens.get(i - 1).posDetail1())) {
                    read(tokens, i, "ガイシャ");
                }
            }
            case "側" -> {
                final String after = surfaceAt(tokens, i + 2);
                if (next.equals("に") && (after.startsWith("い") || after.startsWith("居") || after.startsWith("寄"))) {
                    read(tokens, i, "ソバ");
                }
            }
            case "夜" -> {
                if ((next.equals("が") || next.equals("も") || next.equals("は"))
                        && surfaceAt(tokens, i + 2).startsWith("明け")) {
                    read(tokens, i, "ヨ");
                }
            }
            case "表" -> {
                if ((next.equals("に") || next.equals("へ")) && surfaceAt(tokens, i + 2).startsWith("出")) {
                    read(tokens, i, "オモテ");
                }
            }
            case "人気" -> {
                if ((next.equals("の") || next.equals("が")) && isWithout(surfaceAt(tokens, i + 2))
                        && PLACES.contains(surfaceAt(tokens, i + 3))) {
                    read(tokens, i, "ヒトケ");
                }
            }
            case "市場" -> {
                if (hasAny(tokens, GOODS)) {
                    read(tokens, i, "イチバ");
                }
            }
            case "彷徨" -> {
                if (isVerbEnding(next)) {
                    read(tokens, i, "サマヨ");
                }
            }
            case "微笑" -> {
                if (isVerbEnding(next)) {
                    read(tokens, i, "ワラ");
                }
            }
            case "愛" -> {
                if (next.startsWith("おし")) {
                    read(tokens, i, "イト");
                }
            }
            case "々" -> {
                final String repeated = i > 0 ? tokens.get(i - 1).reading() : "";
                if (!repeated.isEmpty() && "々".equals(token.reading())) {
                    read(tokens, i, repeated);
                }
            }
            default -> fixVerb(tokens, i);
        }
    }

    /** 方 is a person (かた) or a direction or side (ほう). */
    private static void fixPersonOrDirection(List<Token> tokens, int i, String previous, String next) {
        if (!"ホウ".equals(tokens.get(i).reading()) || !describesNoun(tokens, i - 1)) {
            return;
        }
        // "The way of" and "it is better to" are sides.
        if (next.equals("が") || previous.equals("の") && (next.equals("へ") || next.equals("に"))) {
            return;
        }
        read(tokens, i, "カタ");
    }

    private static void fixVerb(List<Token> tokens, int i) {
        final Token token = tokens.get(i);
        final String surface = token.surfaceForm();
        if (surface.equals("行っ") || surface.equals("行って") || surface.equals("行った")) {
            final int particle = lastParticle(tokens, i, "を", "に", "へ");
            final String object = surfaceAt(tokens, particle - 1);
            final String ending = KanaRomanizer.toKatakana(surface.substring(2));
            if (particle < 0) {
                return;
            }
            if (surfaceAt(tokens, particle).equals("を") && !PATHS.contains(object)) {
                reread(tokens, i, "オコナッ" + ending, "行う");
            } else if (particle == i - 1 && !object.endsWith("的") && isNoun(tokens, particle - 1)) {
                reread(tokens, i, "イッ" + ending, "行く");
            }
        } else if (surface.startsWith("描") && token.reading().startsWith("エガ")) {
            final int particle = lastParticle(tokens, i, "を", "が", "の");
            if (particle > 0 && PICTURES.contains(surfaceAt(tokens, particle - 1))) {
                read(tokens, i, "カ" + token.reading().substring(2));
            }
        } else if (surface.equals("降り") && "オリ".equals(token.reading())) {
            for (int j = Math.max(0, i - 4); j < i; j++) {
                if (FALLING.contains(tokens.get(j).surfaceForm())) {
                    reread(tokens, i, "フリ", "降る");
                }
            }
        } else if (surface.startsWith("開") && token.reading().startsWith("ヒラ") && surface.length() > 1
                && "いくき".indexOf(surface.charAt(1)) >= 0) {
            final int particle = lastParticle(tokens, i, "が", "も", "は");
            if (particle > 0 && particle == i - 1 && SHOPS.contains(surfaceAt(tokens, particle - 1))) {
                read(tokens, i, "ア" + token.reading().substring(2));
            }
        } else if (surface.startsWith("辛") && token.reading().startsWith("ツラ") && hasAny(tokens, FOODS)) {
            read(tokens, i, "カラ" + token.reading().substring(2));
        }
    }

    /** The closest of these particles within the few words before a verb. */
    private static int lastParticle(List<Token> tokens, int before, String... particles) {
        for (int i = before - 1; i >= Math.max(0, before - 5); i--) {
            if ("記号".equals(tokens.get(i).pos())) {
                return -1;
            }
            for (String particle : particles) {
                if (particle.equals(tokens.get(i).surfaceForm()) && "助詞".equals(tokens.get(i).pos())) {
                    return i;
                }
            }
        }
        return -1;
    }

    /** Whether the token can stand right before a noun and describe it: の, a verb or an adjective. */
    private static boolean describesNoun(List<Token> tokens, int i) {
        if (i < 0) {
            return false;
        }
        final Token token = tokens.get(i);
        return "の".equals(token.surfaceForm()) || switch (token.pos()) {
            case "動詞", "形容詞", "助動詞" -> true;
            default -> false;
        };
    }

    private static boolean isNoun(List<Token> tokens, int i) {
        return i >= 0 && i < tokens.size() && "名詞".equals(tokens.get(i).pos());
    }

    private static boolean isWithout(String surface) {
        return surface.equals("ない") || surface.equals("無い");
    }

    private static boolean isVerbEnding(String surface) {
        return !surface.isEmpty() && "うっいわえお".indexOf(surface.charAt(0)) >= 0;
    }

    private static boolean hasAny(List<Token> tokens, Set<String> words) {
        for (Token token : tokens) {
            if (words.contains(token.surfaceForm())) {
                return true;
            }
        }
        return false;
    }

    private static String surfaceAt(List<Token> tokens, int i) {
        return i >= 0 && i < tokens.size() ? tokens.get(i).surfaceForm() : "";
    }

    private static void read(List<Token> tokens, int i, String reading) {
        reread(tokens, i, reading, tokens.get(i).basicForm());
    }

    private static void reread(List<Token> tokens, int i, String reading, String basicForm) {
        final Token token = tokens.get(i);
        if (!reading.equals(token.reading())) {
            tokens.set(i, new Token(token.surfaceForm(), token.pos(), token.posDetail1(), basicForm,
                    reading, reading, true));
        }
    }
}
