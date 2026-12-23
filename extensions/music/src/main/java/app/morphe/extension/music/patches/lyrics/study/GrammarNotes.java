/*
 * Copyright 2026 Morphe.
 * https://github.com/MorpheApp/morphe-patches
 *
 * Modified version: adds Japanese study tools to the lyrics. Not part of the original Morphe patches.
 *
 * See the included NOTICE file for GPLv3 Section 7 terms that apply to this code.
 */

package app.morphe.extension.music.patches.lyrics.study;

import java.util.HashMap;
import java.util.Map;

import app.morphe.extension.music.patches.lyrics.romanizers.JapaneseWordAnalyzer.WordType;

/**
 * What particles and endings mean, in Korean. A dictionary lists dozens of meanings for each of them,
 * so these are written for the use that is met first.
 */
public final class GrammarNotes {

    private static final Map<String, String> PARTICLES = notes(
            "は", "~은/는", "が", "~이/가; ~지만", "を", "~을/를", "に", "~에, ~에게; ~하러", "へ", "~로, ~에게",
            "で", "~에서; ~로(수단)", "と", "~와/과; ~라고; ~하면", "も", "~도", "の", "~의; ~의 것", "から", "~부터; ~니까",
            "まで", "~까지", "より", "~보다", "ね", "~네, ~지?", "よ", "~야, ~해(알려 줌)", "な", "~구나; ~하지 마",
            "なあ", "~구나", "さ", "~야, ~말이야", "か", "~까?; ~인지", "かな", "~일까", "かしら", "~일까", "ぞ", "~다!(다짐)",
            "ぜ", "~자고!, ~다고!", "わ", "~네, ~어", "けど", "~지만", "けれど", "~지만", "けれども", "~지만", "のに", "~는데도",
            "ので", "~이므로, ~니까", "し", "~하고, ~하니까", "ば", "~하면", "て", "~하고, ~해서", "ても", "~해도", "でも", "~라도",
            "だけ", "~만, ~뿐", "しか", "~밖에", "ばかり", "~만, ~뿐; 막 ~한", "くらい", "~정도", "ぐらい", "~정도", "ほど", "~만큼, ~정도",
            "など", "~등, ~따위", "なんて", "~라니, ~같은 것", "なんか", "~같은 것", "なら", "~라면", "って", "~라고, ~란",
            "たり", "~하거나", "だり", "~하거나", "ながら", "~하면서", "つつ", "~하면서", "こそ", "~야말로", "さえ", "~조차, ~만", "すら", "~조차",
            "だって", "~라도, ~도", "とか", "~라든가", "や", "~나, ~와", "やら", "~인지, ~며", "なり", "~든지; ~하자마자",
            "ん", "~것, ~거(の의 준말)", "きり", "~뿐, ~한 채", "かも", "~일지도", "として", "~로서", "という", "~라는", "といった", "~같은, ~라는",
            "について", "~에 대해", "によって", "~에 따라, ~에 의해", "にとって", "~에게 있어", "に対して", "~에 대해", "ずつ", "~씩",
            "もん", "~인걸", "もの", "~인걸", "ちゃ", "~해서는, ~하면", "じゃ", "~해서는; ~로는", "っけ", "~였지?", "べ", "~하자, ~지");

    private static final Map<String, String> ENDINGS = notes(
            "た", "~았/었다", "だ", "~이다", "です", "~입니다", "ます", "~합니다", "ない", "~하지 않다", "ぬ", "~하지 않다", "ん", "~하지 않다",
            "う", "~하자, ~하겠지", "よう", "~하자, ~하겠지", "たい", "~하고 싶다", "らしい", "~인 것 같다, ~답다", "まい", "~하지 않겠다",
            "べし", "~해야 한다", "ごとし", "~와 같다", "みたい", "~인 것 같다", "れる", "~되다, ~할 수 있다", "られる", "~되다, ~할 수 있다",
            "せる", "~하게 하다", "させる", "~하게 하다", "て", "~하고, ~해서", "で", "~하고, ~해서", "ば", "~하면", "ちゃ", "~하면, ~해서는",
            "じゃ", "~하면, ~해서는", "いる", "~하고 있다", "てる", "~하고 있다", "でる", "~하고 있다", "ある", "~되어 있다", "しまう", "~해 버리다",
            "ちゃう", "~해 버리다", "じゃう", "~해 버리다", "ちまう", "~해 버리다", "おく", "~해 두다", "とく", "~해 두다", "みる", "~해 보다",
            "くれる", "~해 주다(나에게)", "もらう", "~해 받다", "あげる", "~해 주다(남에게)", "いく", "~해 가다", "ゆく", "~해 가다",
            "く", "~해 가다", "てく", "~해 가다", "くる", "~해 오다", "そう", "~할 것 같다", "げ", "~한 듯", "さ", "~함(명사로)", "がる", "~해하다",
            "すぎる", "너무 ~하다", "過ぎる", "너무 ~하다", "出す", "~하기 시작하다", "だす", "~하기 시작하다", "始める", "~하기 시작하다",
            "はじめる", "~하기 시작하다", "続ける", "계속 ~하다", "つづける", "계속 ~하다", "合う", "서로 ~하다", "切る", "다 ~하다",
            "きる", "다 ~하다", "かける", "~하다 말다, ~하기 시작하다", "ほしい", "~해 주면 좋겠다", "欲しい", "~해 주면 좋겠다",
            "やすい", "~하기 쉽다", "にくい", "~하기 어렵다", "づらい", "~하기 힘들다", "がたい", "~하기 어렵다",
            "いい", "~해도 좋다", "よい", "~해도 좋다",
            "なさる", "~하시다", "くださる", "~해 주시다", "下さる", "~해 주시다", "いただく", "~해 받다(공손)", "やがる", "~해 대다(거친 말)");

    private static final Map<String, String> OTHERS = notes(
            "よう", "~처럼, ~같은; ~하도록", "お", "공손하게 붙이는 말", "ご", "공손하게 붙이는 말", "御", "공손하게 붙이는 말",
            "ん", "~것, ~거(の의 준말)", "の", "~것", "さん", "~씨", "ちゃん", "~짱(친근한 호칭)", "くん", "~군", "たち", "~들", "達", "~들", "ら", "~들");

    private GrammarNotes() {
    }

    /** Empty for a word that has a meaning of its own. */
    static String of(String surface, String base, WordType type) {
        return switch (type) {
            case PARTICLE -> first(PARTICLES, surface, base);
            // な before a noun and に after a stem are forms of だ.
            case AUXILIARY -> "な".equals(surface) ? "~한(꾸미는 말)" : first(ENDINGS, base, surface);
            case NOUN, OTHER -> OTHERS.getOrDefault(base, "");
            default -> "";
        };
    }

    /** What an ending adds to the verb before it, empty if there is nothing to say about it. */
    public static String ofEnding(String base) {
        return ENDINGS.getOrDefault(base, "");
    }

    private static String first(Map<String, String> notes, String key, String other) {
        final String note = notes.get(key);
        return note != null ? note : notes.getOrDefault(other, "");
    }

    private static Map<String, String> notes(String... pairs) {
        final Map<String, String> notes = new HashMap<>();
        for (int i = 0; i < pairs.length; i += 2) {
            notes.put(pairs[i], pairs[i + 1]);
        }
        return notes;
    }
}
