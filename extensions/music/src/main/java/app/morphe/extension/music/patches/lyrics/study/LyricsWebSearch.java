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
import java.util.List;

import app.morphe.extension.music.patches.lyrics.LyricsAvailability;

/** Web searches for a song's translation or reading, and for the dictionary entry of a word. */
public final class LyricsWebSearch {

    private LyricsWebSearch() {
    }

    /** Where to look. Namuwiki and Tistory are searched with Google, which also finds the artist. */
    public enum Source {
        NAVER, HANEUM, NAMUWIKI, TISTORY, GOOGLE
    }

    /** Best source first. The Korean sites only have Korean translations. */
    public static List<Source> sources() {
        return isKorean(LyricsAvailability.translationLanguage())
                ? List.of(Source.values()) : List.of(Source.GOOGLE);
    }

    public static String url(Source source, String title, String artist, boolean pronunciation) {
        final String language = LyricsAvailability.translationLanguage();
        // The words Korean pages title these posts with. A wiki article is only titled with the song.
        final String wanted = isKorean(language)
                ? source == Source.NAMUWIKI ? "가사" : pronunciation ? "가사 발음 해석" : "가사 해석"
                : pronunciation ? "lyrics romanized" : "lyrics translation " + language;
        return switch (source) {
            case NAVER -> naverUrl(title, artist, wanted);
            // A site of only lyrics, which is searched by the title.
            case HANEUM -> "https://haneum.site/songs?q=" + encode(title);
            case NAMUWIKI -> searchUrl("site:namu.wiki " + title, artist, wanted);
            case TISTORY -> searchUrl("site:tistory.com " + title, artist, wanted);
            case GOOGLE -> searchUrl(title, artist, wanted);
        };
    }

    /** Finds pages by what the song says, for titles that are written in several ways. */
    public static String lineUrl(Source source, String line) {
        final String wanted = isKorean(LyricsAvailability.translationLanguage()) ? "가사" : "lyrics";
        return switch (source) {
            case NAVER -> naverUrl(line, "", wanted);
            case NAMUWIKI -> searchUrl("site:namu.wiki " + line, "", "");
            case TISTORY -> searchUrl("site:tistory.com " + line, "", "");
            // The site only searches titles.
            case HANEUM, GOOGLE -> searchUrl(line, "", wanted);
        };
    }

    static String naverUrl(String title, String artist, String wanted) {
        return "https://m.search.naver.com/search.naver?query=" + encode((title + " " + artist + " " + wanted).trim());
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
