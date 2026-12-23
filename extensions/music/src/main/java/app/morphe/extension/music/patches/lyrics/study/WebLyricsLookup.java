/*
 * Copyright 2026 Morphe.
 * https://github.com/MorpheApp/morphe-patches
 *
 * Modified version: looks up Korean readings and translations. Not part of the original Morphe patches.
 * The limits on repeated lookups follow HangulReadings.kt and HangulReadingRetry.kt of
 * https://github.com/ForUltraplayer/SPOTIFY_ANDROID, Copyright (C) 2026 ForUltraplayer, GPL-3.0.
 *
 * See the included NOTICE file for GPLv3 Section 7 terms that apply to this code.
 */

package app.morphe.extension.music.patches.lyrics.study;

import static app.morphe.extension.shared.StringRef.str;

import androidx.annotation.Nullable;

import java.io.ByteArrayOutputStream;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.InputStream;
import java.lang.ref.WeakReference;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import app.morphe.extension.music.patches.lyrics.LyricsAvailability;
import app.morphe.extension.music.patches.lyrics.model.Lyrics;
import app.morphe.extension.music.patches.lyrics.model.LyricsLine;
import app.morphe.extension.music.patches.lyrics.model.TrackInfo;
import app.morphe.extension.music.patches.lyrics.romanizers.JapaneseWordAnalyzer;
import app.morphe.extension.music.patches.lyrics.romanizers.KuromojiDictStore;
import app.morphe.extension.music.patches.lyrics.romanizers.KuromojiTokenizer;
import app.morphe.extension.music.patches.lyrics.romanizers.ScriptDetector;
import app.morphe.extension.music.settings.Settings;
import app.morphe.extension.shared.Logger;
import app.morphe.extension.shared.Utils;

/**
 * Looks for the Korean reading and translation of the playing song while the lyrics are open, and
 * keeps what it finds in {@link WebLyricsStore}. One song is looked up at a time, each page once.
 */
public final class WebLyricsLookup {

    public interface Listener {
        /** Called on the main thread. */
        void onWebLyricsFound(Lyrics lyrics, boolean translation, boolean reading);
    }

    private static final int TIMEOUT_MS = 6500;
    private static final int MAX_PAGE_BYTES = 3_000_000;
    private static final int MAX_REDIRECTS = 3;
    private static final int MAX_REMEMBERED_MISSES = 200;
    /** Before a song is looked up again that no page has. */
    private static final long MISSING_MS = 24 * 60 * 60 * 1000L;
    /** Before a song is looked up again after a site did not answer. */
    private static final long FAILED_MS = 10 * 60 * 1000L;
    /** Before a site is asked again that refused a request. */
    private static final long REFUSED_MS = 60 * 60 * 1000L;

    private static final ExecutorService executor = Executors.newSingleThreadExecutor();
    private static final Map<String, Long> skipUntil = new LinkedHashMap<>();
    private static final Map<String, Long> refusedUntil = new LinkedHashMap<>();
    /** The closest page of songs that no page had enough of, by {@link TrackInfo#cacheKey}. */
    private static final Map<String, String> suggestions = new LinkedHashMap<>();
    private static WeakReference<Listener> listenerRef = new WeakReference<>(null);
    @Nullable
    private static Future<?> running;
    @Nullable
    private static String runningKey;

    private WebLyricsLookup() {
    }

    /** A page that has a part of the lyrics, for the user to look at. Null if there is none. */
    @Nullable
    public static String suggestedPage(TrackInfo track) {
        Utils.verifyOnMainThread();
        return suggestions.get(track.cacheKey());
    }

    public static void setListener(Listener listener) {
        listenerRef = new WeakReference<>(listener);
    }

    /** Whether pages may be used without asking, which a lookup nobody is waiting for needs. */
    private static int minimumPercent() {
        if (!Settings.LYRICS_WEB_LOOKUP.get()) {
            return -1;
        }
        try {
            return Integer.parseInt(Settings.LYRICS_WEB_AUTO_APPLY.get());
        } catch (NumberFormatException ex) {
            return -1;
        }
    }

    /** Safe to call each time the lyrics are translated or read. Does nothing if there is nothing to find. */
    public static void request(TrackInfo track, Lyrics lyrics) {
        Utils.verifyOnMainThread();
        final int minimum = minimumPercent();
        final String language = LyricsAvailability.translationLanguage();
        if (minimum < 0 || !LyricsWebSearch.isKorean(language) || track.title().isEmpty()) {
            return;
        }
        final List<String> lines = new ArrayList<>(lyrics.lines().size());
        boolean japanese = false;
        for (LyricsLine line : lyrics.lines()) {
            final String text = line.text() == null ? "" : line.text();
            lines.add(text);
            japanese |= ScriptDetector.containsKana(text);
        }
        if (!japanese) {
            return;
        }
        final boolean needsTranslation = WebLyricsStore.translations(track, lines, language) == null;
        final boolean needsReading = WebLyricsStore.readings(track, lines) == null;
        // The dictionary recognizes more pages, so a song is looked up again once it is there.
        final String key = track.cacheKey() + '\n' + lines.hashCode() + '\n' + KuromojiDictStore.isReady();
        final Long until = skipUntil.get(key);
        if (!needsTranslation && !needsReading || key.equals(runningKey)
                || until != null && until > System.currentTimeMillis() || !Utils.isNetworkConnected()) {
            return;
        }
        if (running != null) {
            running.cancel(true);
        }
        runningKey = key;
        final Set<String> refusing = refusingSites();
        running = executor.submit(() -> lookUp(
                track, lyrics, lines, language, minimum, needsTranslation, needsReading, key, refusing));
    }

    private static Set<String> refusingSites() {
        final long now = System.currentTimeMillis();
        refusedUntil.values().removeIf(until -> until <= now);
        return new HashSet<>(refusedUntil.keySet());
    }

    private static void lookUp(TrackInfo track, Lyrics lyrics, List<String> lines, String language, int minimum,
                               boolean needsTranslation, boolean needsReading, String key, Set<String> refusing) {
        long skipFor = MISSING_MS;
        boolean saved = false;
        WebLyricsMatcher.Match match = null;
        String suggestion = null;
        final int refusingBefore = refusing.size();
        try {
            final KuromojiTokenizer tokenizer = KuromojiDictStore.tokenizer();
            final List<String> sounds = new ArrayList<>(lines.size());
            for (String line : lines) {
                sounds.add(tokenizer == null ? "" : JapaneseWordAnalyzer.lineHangul(line, tokenizer));
            }
            final HangulReadingEngine.Found found = new HangulReadingEngine(tokenizer).resolve(
                    track.title(), track.artist(), lines, sounds, minimum, refusing, WebLyricsLookup::fetch);
            if (found != null && !found.used()) {
                suggestion = found.url();
            } else if (found != null) {
                match = found.match().only(needsTranslation, needsReading);
                saved = WebLyricsStore.save(track, lines, match, language, found.url());
            }
        } catch (IOException ex) {
            skipFor = FAILED_MS;
            // Without the title or the lyrics, which a log that is shared should not hold.
            Logger.printDebug(() -> "Web lyrics lookup failed: " + ex.getClass().getSimpleName());
        } catch (RuntimeException ex) {
            Logger.printInfo(() -> "Web lyrics lookup failure", ex);
        }
        final boolean cancelled = Thread.currentThread().isInterrupted();
        final long skip = skipFor;
        final WebLyricsMatcher.Match used = saved ? match : null;
        final String suggested = suggestion;
        final boolean newlyRefused = refusing.size() > refusingBefore;
        Utils.runOnMainThread(() -> {
            final long now = System.currentTimeMillis();
            for (String site : refusing) {
                refusedUntil.putIfAbsent(site, now + REFUSED_MS);
            }
            if (key.equals(runningKey)) {
                runningKey = null;
                running = null;
            }
            if (used != null) {
                final Listener listener = listenerRef.get();
                if (listener != null) {
                    listener.onWebLyricsFound(lyrics, used.translationCount() > 0, used.readingCount() > 0);
                }
            } else if (!cancelled) {
                if (suggested != null) {
                    suggestions.put(track.cacheKey(), suggested);
                    if (suggestions.size() > MAX_REMEMBERED_MISSES) {
                        suggestions.remove(suggestions.keySet().iterator().next());
                    }
                    Utils.showToastShort(str("morphe_music_lyrics_web_suggested"));
                } else if (newlyRefused) {
                    // The page may well be there, and opens in the search of the app.
                    Utils.showToastLong(str("morphe_music_lyrics_web_refused"));
                }
                skipUntil.put(key, now + skip);
                if (skipUntil.size() > MAX_REMEMBERED_MISSES) {
                    skipUntil.remove(skipUntil.keySet().iterator().next());
                }
            }
        });
    }

    private static String fetch(String address) throws IOException {
        String url = address;
        for (int redirect = 0; redirect <= MAX_REDIRECTS; redirect++) {
            if (Thread.currentThread().isInterrupted() || !HangulReadingEngine.isAllowed(url)) {
                throw new IOException("Not requested");
            }
            final HttpURLConnection connection = (HttpURLConnection) new URL(url).openConnection();
            try {
                connection.setInstanceFollowRedirects(false);
                connection.setConnectTimeout(TIMEOUT_MS);
                connection.setReadTimeout(TIMEOUT_MS);
                // Says what it is, so that a site can turn it away.
                connection.setRequestProperty("User-Agent", "KoreanLyricsStudy/1.0 (personal lyric reader)");
                connection.setRequestProperty("Accept", "text/html");
                final int status = connection.getResponseCode();
                if (status >= 300 && status < 400) {
                    final String location = connection.getHeaderField("Location");
                    if (location == null) {
                        throw new IOException("Redirect without an address");
                    }
                    url = new URL(new URL(url), location).toString();
                    continue;
                }
                if (status == 404 || status == 410) {
                    throw new FileNotFoundException("HTTP " + status);
                }
                if (status == 401 || status == 403 || status == 429 || status == 503) {
                    throw new HangulReadingEngine.Refused(status);
                }
                if (status != 200) {
                    throw new IOException("HTTP " + status);
                }
                return read(connection);
            } finally {
                connection.disconnect();
            }
        }
        throw new IOException("Too many redirects");
    }

    private static String read(HttpURLConnection connection) throws IOException {
        final String type = connection.getContentType();
        if (type == null || !type.startsWith("text/html")) {
            throw new IOException("Not a page");
        }
        try (InputStream in = connection.getInputStream()) {
            final ByteArrayOutputStream out = new ByteArrayOutputStream();
            final byte[] buffer = new byte[8192];
            int count;
            while ((count = in.read(buffer)) != -1) {
                if (out.size() + count > MAX_PAGE_BYTES || Thread.currentThread().isInterrupted()) {
                    throw new IOException("Page not read");
                }
                out.write(buffer, 0, count);
            }
            return new String(out.toByteArray(), StandardCharsets.UTF_8);
        }
    }
}
