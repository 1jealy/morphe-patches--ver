/*
 * Copyright 2026 Morphe.
 * https://github.com/MorpheApp/morphe-patches
 *
 * Modified version: adds Japanese study tools to the lyrics. Not part of the original Morphe patches.
 *
 * See the included NOTICE file for GPLv3 Section 7 terms that apply to this code.
 */

package app.morphe.extension.music.patches.lyrics.study;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;

import app.morphe.extension.music.patches.lyrics.LyricsAvailability;

/** Web searches for a song's translation or reading, and for the dictionary entry of a word. */
public final class LyricsWebSearch {

    private LyricsWebSearch() {
    }

    /** Korean pages title these posts 해석 or 발음, so a Korean user searches with those words. */
    public static String translationUrl(String title, String artist) {
        final String language = LyricsAvailability.translationLanguage();
        return searchUrl(title, artist, isKorean(language)
                ? "가사 해석" : "lyrics translation " + language);
    }

    public static String pronunciationUrl(String title, String artist) {
        return searchUrl(title, artist, isKorean(LyricsAvailability.translationLanguage())
                ? "가사 발음" : "lyrics romanized");
    }

    public static String dictionaryUrl(String word) {
        return isKorean(LyricsAvailability.translationLanguage())
                ? "https://ja.dict.naver.com/#/search?query=" + encode(word)
                : "https://jisho.org/search/" + encode(word);
    }

    static String searchUrl(String title, String artist, String wanted) {
        return "https://www.google.com/search?q=" + encode((title + " " + artist + " " + wanted).trim());
    }

    static boolean isKorean(String language) {
        return language != null && (language.equals("ko") || language.startsWith("ko-"));
    }

    private static String encode(String text) {
        try {
            // The Charset overload needs Android 13.
            return URLEncoder.encode(text, StandardCharsets.UTF_8.name()).replace("+", "%20");
        } catch (java.io.UnsupportedEncodingException ex) {
            throw new IllegalStateException(ex);
        }
    }
}
