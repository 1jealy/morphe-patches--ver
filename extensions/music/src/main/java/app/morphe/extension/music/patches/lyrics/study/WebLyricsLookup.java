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
import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InterruptedIOException;
import java.lang.ref.WeakReference;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.function.BooleanSupplier;

import app.morphe.extension.music.patches.DataSaverPatch;
import app.morphe.extension.music.patches.lyrics.LyricsAvailability;
import app.morphe.extension.music.patches.lyrics.model.Lyrics;
import app.morphe.extension.music.patches.lyrics.model.LyricsLine;
import app.morphe.extension.music.patches.lyrics.model.TrackInfo;
import app.morphe.extension.music.patches.lyrics.romanizers.JapaneseWordAnalyzer;
import app.morphe.extension.music.patches.lyrics.romanizers.KuromojiDictStore;
import app.morphe.extension.music.patches.lyrics.romanizers.KuromojiTokenizer;
import app.morphe.extension.music.patches.lyrics.requests.LyricsRequests;
import app.morphe.extension.music.patches.lyrics.romanizers.ScriptDetector;
import app.morphe.extension.music.patches.lyrics.storage.WebLookupMisses;
import app.morphe.extension.music.patches.lyrics.study.StudyConnection.Allowance;
import app.morphe.extension.music.settings.Settings;
import app.morphe.extension.shared.Logger;
import app.morphe.extension.shared.Utils;
import app.morphe.extension.shared.requests.Requester;

/**
 * Looks for the Korean reading and translation of the playing song while the lyrics are open, and
 * keeps what it finds in {@link WebLyricsStore}. One song is looked up at a time, each page once.
 */
public final class WebLyricsLookup {

    public interface Listener {
        /** Called on the main thread. */
        void onWebLyricsFound(Lyrics lyrics, boolean translation, boolean reading);

        /** What {@link #status} says may have changed. Called on the main thread. */
        void onWebLookupChanged();
    }

    /** How the lookup of a song went that did not find its lyrics. */
    public enum Status {
        SEARCHING("morphe_music_lyrics_web_status_searching"),
        /** A page has a part of the lyrics, which the user can look at. */
        PARTIAL("morphe_music_lyrics_web_status_partial"),
        MISSING("morphe_music_lyrics_web_status_missing"),
        REFUSED("morphe_music_lyrics_web_status_refused"),
        FAILED("morphe_music_lyrics_web_status_failed"),
        LIMITED("morphe_music_lyrics_web_status_limited");

        public final String text;

        Status(String text) {
            this.text = text;
        }
    }

    /** Result of an on-demand automatic search triggered by the user. */
    public record ManualResult(@Nullable WebLyricsMatcher.Match match, String url,
                               boolean autoApplied, boolean refused, boolean failed) {
    }

    public interface ManualCallback {
        /** Called on the main thread. */
        void onResult(List<String> lines, ManualResult result);
    }

    /** Raised when more songs can be found, so that the ones that were not are looked up again. */
    private static final int SEARCH_VERSION = 2;
    private static final int TIMEOUT_MS = 6500;
    /** Songs that are skipped right away are not looked up at all. */
    private static final int START_DELAY_MS = 2000;
    /** How long a lookup waits for the song on a slow connection, and then for each page. */
    private static final long FREE_LOOKUP_MS = 90_000;
    private static final long FREE_PAGE_MS = 20_000;
    /** A lookup that is no longer needed is interrupted instead. */
    private static final BooleanSupplier NEVER = () -> false;
    private static final int MAX_PAGE_BYTES = 3_000_000;
    private static final int MAX_REDIRECTS = 3;
    private static final int MAX_REMEMBERED_MISSES = 200;
    /** Before a song is looked up again that no page has. Also kept when the app is closed. */
    private static final long MISSING_MS = 7 * 24 * 60 * 60 * 1000L;
    /** Before a song is looked up again after a site did not answer. */
    private static final long FAILED_MS = 10 * 60 * 1000L;
    /** Before a site is asked again that refused a request. */
    private static final long REFUSED_MS = 60 * 60 * 1000L;

    /** The songs of an album are often on one page, which is then only received once. */
    private static final int MAX_KEPT_CHARS = 1_500_000;

    private static final ExecutorService executor = Executors.newSingleThreadExecutor();
    private static final Map<String, Long> skipUntil = new LinkedHashMap<>();
    private static final Map<String, Long> refusedUntil = new LinkedHashMap<>();
    /** The closest page of songs that no page had enough of, by {@link TrackInfo#cacheKey}. */
    private static final Map<String, String> suggestions = new LinkedHashMap<>();
    /** By {@link TrackInfo#cacheKey}. */
    private static final Map<String, Status> statuses = new LinkedHashMap<>();
    /** Songs that were not looked up to the end because of {@link StudyConnection}, until there is Wi-Fi. */
    private static final Set<String> stoppedOnMobile = new HashSet<>();
    /** Pages by their address. Only used on the thread of the lookup. */
    private static final Map<String, String> keptPages = new LinkedHashMap<>(16, .75f, true);
    private static WeakReference<Listener> listenerRef = new WeakReference<>(null);
    @Nullable
    private static Future<?> running;
    @Nullable
    private static String runningKey;

    private WebLyricsLookup() {
    }

    /** Null if the song was not looked up, or was found. */
    @Nullable
    public static Status status(TrackInfo track) {
        Utils.verifyOnMainThread();
        return statuses.get(track.cacheKey());
    }

    private static void setStatus(TrackInfo track, @Nullable Status status) {
        if (status == null) {
            statuses.remove(track.cacheKey());
        } else {
            statuses.put(track.cacheKey(), status);
            if (statuses.size() > MAX_REMEMBERED_MISSES) {
                statuses.remove(statuses.keySet().iterator().next());
            }
        }
        final Listener listener = listenerRef.get();
        if (listener != null) {
            listener.onWebLookupChanged();
        }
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

    /**
     * Searches immediately for the given title and artist without delays or miss caches.
     * Auto-applies when the song has no saved web lyrics yet and the match meets the threshold.
     */
    public static Future<?> findNow(TrackInfo track, Lyrics lyrics, String searchTitle, String searchArtist,
                                    ManualCallback callback) {
        Utils.verifyOnMainThread();
        final List<String> lines = new ArrayList<>(lyrics.lines().size());
        for (LyricsLine line : lyrics.lines()) {
            lines.add(line.text() == null ? "" : line.text());
        }
        final String language = LyricsAvailability.translationLanguage();
        final int configured = minimumPercent();
        final int threshold = configured >= 0 ? configured : 80;
        final boolean canAutoApply = !WebLyricsStore.exists(track);
        final Set<String> refusing = refusingSites();
        final boolean metered = StudyConnection.isMetered();
        if (running != null) {
            // It can be waiting for the song, and the user would wait for it.
            running.cancel(true);
            running = null;
            runningKey = null;
        }
        return executor.submit(() -> {
            final int refusingBefore = refusing.size();
            // User-triggered searches use the Wi-Fi song budget while still counting received bytes.
            final Allowance allowance = new Allowance(false, 0);
            WebLyricsMatcher.Match match = null;
            String url = "";
            boolean autoApplied = false;
            boolean failed = false;
            try {
                final KuromojiTokenizer tokenizer = KuromojiDictStore.tokenizer();
                final List<String> sounds = new ArrayList<>(lines.size());
                for (String line : lines) {
                    sounds.add(tokenizer == null ? "" : JapaneseWordAnalyzer.lineHangul(line, tokenizer));
                }
                final HangulReadingEngine.Found found = new HangulReadingEngine(tokenizer).resolve(
                        searchTitle, searchArtist, lines, sounds, threshold, refusing,
                        address -> fetch(address, allowance));
                if (found != null) {
                    match = found.match();
                    url = found.url();
                    if (found.used() && canAutoApply) {
                        autoApplied = WebLyricsStore.save(track, lines, match, language, url);
                    }
                }
            } catch (IOException ex) {
                failed = true;
                Logger.printDebug(() -> "Manual web lyrics lookup failed: " + ex.getClass().getSimpleName());
            } catch (RuntimeException ex) {
                failed = true;
                Logger.printInfo(() -> "Manual web lyrics lookup failure", ex);
            }
            if (metered) {
                // Record under mobile total while having used the higher user-triggered allowance.
                final Allowance mobileRecord = new Allowance(true, 0);
                mobileRecord.received((int) Math.min(Integer.MAX_VALUE, allowance.received()));
                StudyConnection.save(mobileRecord);
            } else {
                StudyConnection.save(allowance);
            }
            if (Thread.currentThread().isInterrupted()) {
                return;
            }
            final ManualResult result = new ManualResult(
                    match, url, autoApplied, refusing.size() > refusingBefore, failed);
            Utils.runOnMainThread(() -> {
                final long now = System.currentTimeMillis();
                for (String site : refusing) {
                    refusedUntil.putIfAbsent(site, now + REFUSED_MS);
                }
                callback.onResult(lines, result);
            });
        });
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
        final String key = track.cacheKey() + '\n' + lines.hashCode() + '\n' + KuromojiDictStore.isReady()
                + '\n' + SEARCH_VERSION;
        final Long until = skipUntil.get(key);
        if ((needsTranslation || needsReading) && !statuses.containsKey(track.cacheKey())
                && WebLookupMisses.contains(key)) {
            setStatus(track, Status.MISSING);
        }
        if (!needsTranslation && !needsReading || key.equals(runningKey)
                || until != null && until > System.currentTimeMillis() || WebLookupMisses.contains(key)
                || !Utils.isNetworkConnected()) {
            return;
        }
        if (StudyConnection.isMetered() && (!Settings.LYRICS_WEB_LOOKUP_MOBILE.get() || stoppedOnMobile.contains(key))) {
            setStatus(track, Status.LIMITED);
            return;
        }
        if (running != null) {
            running.cancel(true);
        }
        runningKey = key;
        final Set<String> refusing = refusingSites();
        running = executor.submit(() -> lookUp(
                track, lyrics, lines, language, minimum, needsTranslation, needsReading, key, refusing));
        setStatus(track, Status.SEARCHING);
    }

    private static Set<String> refusingSites() {
        final long now = System.currentTimeMillis();
        refusedUntil.values().removeIf(until -> until <= now);
        return new HashSet<>(refusedUntil.keySet());
    }

    private static void lookUp(TrackInfo track, Lyrics lyrics, List<String> lines, String language, int minimum,
                               boolean needsTranslation, boolean needsReading, String key, Set<String> refusing) {
        long skipFor = MISSING_MS;
        boolean refused = false;
        boolean saved = false;
        WebLyricsMatcher.Match match = null;
        String suggestion = null;
        final int refusingBefore = refusing.size();
        final Allowance allowance = StudyConnection.allowance();
        try {
            Thread.sleep(START_DELAY_MS);
            if (!DataSaverPatch.awaitFreeConnection("the web lookup", FREE_LOOKUP_MS, NEVER)) {
                throw new InterruptedIOException("No time for the lookup");
            }
            final KuromojiTokenizer tokenizer = KuromojiDictStore.tokenizer();
            final List<String> sounds = new ArrayList<>(lines.size());
            for (String line : lines) {
                sounds.add(tokenizer == null ? "" : JapaneseWordAnalyzer.lineHangul(line, tokenizer));
            }
            final HangulReadingEngine.Found found = new HangulReadingEngine(tokenizer).resolve(
                    track.title(), track.artist(), lines, sounds, minimum, refusing,
                    address -> {
                        if (!keptPages.containsKey(address)
                                && !DataSaverPatch.awaitFreeConnection("a page", FREE_PAGE_MS, NEVER)) {
                            throw new InterruptedIOException("No time for the page");
                        }
                        return fetch(address, allowance);
                    });
            if (found != null && !found.used()) {
                suggestion = found.url();
            } else if (found != null) {
                match = found.match().only(needsTranslation, needsReading);
                saved = WebLyricsStore.save(track, lines, match, language, found.url());
            }
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
        } catch (IOException ex) {
            skipFor = FAILED_MS;
            refused = ex instanceof HangulReadingEngine.Refused;
            // Without the title or the lyrics, which a log that is shared should not hold.
            Logger.printDebug(() -> "Web lyrics lookup failed: " + ex.getClass().getSimpleName());
        } catch (RuntimeException ex) {
            Logger.printInfo(() -> "Web lyrics lookup failure", ex);
        }
        StudyConnection.save(allowance);
        final boolean stopped = allowance.wasLimited();
        final boolean cancelled = Thread.currentThread().isInterrupted();
        // With Wi-Fi the limit is only reached by pages that will be as large the next time.
        final long skip = stopped ? MISSING_MS : skipFor;
        final WebLyricsMatcher.Match used = saved ? match : null;
        final String suggested = suggestion;
        final boolean newlyRefused = refusing.size() > refusingBefore;
        final Status status = saved ? null
                : suggestion != null ? Status.PARTIAL
                : stopped && allowance.mobile ? Status.LIMITED
                : refused ? Status.REFUSED
                : skipFor == FAILED_MS ? Status.FAILED : Status.MISSING;
        Utils.runOnMainThread(() -> {
            final long now = System.currentTimeMillis();
            for (String site : refusing) {
                refusedUntil.putIfAbsent(site, now + REFUSED_MS);
            }
            if (key.equals(runningKey)) {
                runningKey = null;
                running = null;
            }
            if (!cancelled) {
                setStatus(track, status);
            } else if (runningKey == null || !runningKey.startsWith(track.cacheKey() + '\n')) {
                setStatus(track, null);
            }
            if (used != null) {
                // Pages often have only one of the two. Asking again would not find the other.
                WebLookupMisses.put(key, MISSING_MS);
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
                if (stopped && allowance.mobile) {
                    // Not a miss: the rest of the pages can be looked at with Wi-Fi.
                    stoppedOnMobile.add(key);
                    return;
                }
                if (skip == MISSING_MS) {
                    WebLookupMisses.put(key, skip);
                }
                skipUntil.put(key, now + skip);
                if (skipUntil.size() > MAX_REMEMBERED_MISSES) {
                    skipUntil.remove(skipUntil.keySet().iterator().next());
                }
            }
        });
    }

    private static String fetch(String address, Allowance allowance) throws IOException {
        final String kept = keptPages.get(address);
        if (kept != null) {
            return kept;
        }
        final String page = receive(address, allowance);
        keptPages.put(address, page);
        int chars = 0;
        for (String each : keptPages.values()) {
            chars += each.length();
        }
        final Iterator<String> oldest = keptPages.values().iterator();
        while (chars > MAX_KEPT_CHARS && oldest.hasNext()) {
            chars -= oldest.next().length();
            oldest.remove();
        }
        return page;
    }

    private static String receive(String address, Allowance allowance) throws IOException {
        String url = address;
        for (int redirect = 0; redirect <= MAX_REDIRECTS; redirect++) {
            if (Thread.currentThread().isInterrupted() || allowance.isUsedUp() || !HangulReadingEngine.isAllowed(url)) {
                throw new IOException("Not requested");
            }
            final HttpURLConnection connection = Requester.openConnection(url);
            try {
                connection.setInstanceFollowRedirects(false);
                connection.setConnectTimeout(TIMEOUT_MS);
                connection.setReadTimeout(TIMEOUT_MS);
                // Says what it is, so that a site can turn it away.
                connection.setRequestProperty("User-Agent", "KoreanLyricsStudy/1.0 (personal lyric reader)");
                connection.setRequestProperty("Accept", "text/html");
                // Asked for here rather than by Android, which would hide how much was received.
                connection.setRequestProperty("Accept-Encoding", "gzip");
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
                return read(connection, allowance);
            } finally {
                connection.disconnect();
            }
        }
        throw new IOException("Too many redirects");
    }

    static String read(HttpURLConnection connection, Allowance allowance) throws IOException {
        final String type = connection.getContentType();
        if (type == null || !type.startsWith("text/html")) {
            throw new IOException("Not a page");
        }
        if (!allowance.fits(connection.getContentLength())) {
            throw new IOException("Page too large");
        }
        final InputStream received = new FilterInputStream(connection.getInputStream()) {
            @Override
            public int read() throws IOException {
                final int next = super.read();
                count(next < 0 ? 0 : 1);
                return next;
            }

            @Override
            public int read(byte[] buffer, int offset, int length) throws IOException {
                final int count = super.read(buffer, offset, length);
                count(Math.max(0, count));
                return count;
            }

            private void count(int bytes) throws IOException {
                allowance.received(bytes);
                if (allowance.isUsedUp()) {
                    throw new IOException("Too much data");
                }
            }
        };
        try (InputStream in = "gzip".equalsIgnoreCase(connection.getContentEncoding())
                ? LyricsRequests.unzipIfNeeded(received) : received) {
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
