/*
 * Copyright 2026 Morphe.
 * https://github.com/MorpheApp/morphe-patches
 *
 * Modified version: adds the data saver. Not part of the original Morphe patches.
 *
 * See the included NOTICE file for GPLv3 Section 7 terms that apply to this code.
 */

package app.morphe.extension.music.patches.lyrics;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicInteger;

import app.morphe.extension.music.patches.DataSaverPatch;
import app.morphe.extension.music.patches.lyrics.LyricsManager.LookupResult;
import app.morphe.extension.music.patches.lyrics.model.Lyrics;
import app.morphe.extension.music.patches.lyrics.model.TrackInfo;
import app.morphe.extension.music.patches.lyrics.requests.LyricsProvider;
import app.morphe.extension.music.patches.lyrics.requests.LyricsRequests;

/** What a lookup of lyrics asks for with and without the data saver. */
public class LyricsManagerDataSaverTest {

    /** Two artists, so that the song is also looked up by each of them. */
    private static final TrackInfo TRACK = new TrackInfo("Song", "First, Second", "Album", 200);

    private final AtomicInteger requests = new AtomicInteger();
    private final AtomicInteger atOnce = new AtomicInteger();
    private final AtomicInteger mostAtOnce = new AtomicInteger();

    private class Provider implements LyricsProvider {
        private final String name;
        private final Lyrics lyrics;

        Provider(String name, Lyrics lyrics) {
            this.name = name;
            this.lyrics = lyrics;
        }

        @Override
        public String name() {
            return name;
        }

        @Override
        public FetchResult fetch(TrackInfo track) throws InterruptedException {
            requests.incrementAndGet();
            final int now = atOnce.incrementAndGet();
            mostAtOnce.accumulateAndGet(now, Math::max);
            try {
                Thread.sleep(30);
            } finally {
                atOnce.decrementAndGet();
            }
            return FetchResult.of(lyrics);
        }
    }

    private static Lyrics timedByLine() {
        return LyricsFixtures.synced(LyricsFixtures.line(150_000, "hello world"));
    }

    private static Lyrics timedByWord() {
        return LyricsFixtures.synced(LyricsFixtures.wordTimedLine(150_000, 155_000, "hello world"));
    }

    private List<LyricsProvider> providers(Lyrics... lyrics) {
        final List<LyricsProvider> providers = new ArrayList<>();
        for (int i = 0; i < lyrics.length; i++) {
            providers.add(new Provider("P" + i, lyrics[i]));
        }
        return providers;
    }

    private LookupResult lookUp(boolean saving, Lyrics... lyrics) {
        DataSaverPatch.setActiveForTest(saving);
        requests.set(0);
        mostAtOnce.set(0);
        return LyricsManager.getInstance().fetchForTest(TRACK, providers(lyrics));
    }

    @Before
    public void setUp() {
        LyricsTestEnv.bootstrap();
        LyricsRequests.setCustomMatchMode(false);
    }

    @After
    public void tearDown() {
        DataSaverPatch.setActiveForTest(null);
    }

    @Test
    public void lyricsTimedByLineEndTheLookup() {
        final Lyrics found = timedByLine();
        LookupResult result = lookUp(false, null, found, null, null, null, null);
        assertSame(found, result.best());
        final int before = requests.get();
        assertTrue("" + before, before > 6);
        assertTrue(mostAtOnce.get() > 2);

        result = lookUp(true, null, found, null, null, null, null);
        assertSame(found, result.best());
        assertEquals(4, requests.get());
        assertTrue("" + mostAtOnce, mostAtOnce.get() <= 2);
        assertFalse(result.queueFillPending());
    }

    @Test
    public void lyricsTimedByWordAreStillPreferred() {
        final Lyrics words = timedByWord();
        final LookupResult result = lookUp(true, timedByLine(), words, null, null, null, null);
        assertSame(words, result.best());
        assertTrue("" + requests, requests.get() <= 4);
        assertFalse(result.queueFillPending());
    }

    @Test
    public void theOtherProvidersAreAskedIfTheFirstHaveNone() {
        final Lyrics found = timedByLine();
        final LookupResult result = lookUp(true, null, null, null, null, null, found);
        assertSame(found, result.best());
        assertEquals(6, requests.get());
        assertTrue(mostAtOnce.get() <= 2);
    }

    @Test
    public void allVariantsAreAskedIfThereAreNone() {
        final LookupResult before = lookUp(false, null, null, null, null, null, null);
        final int requestsBefore = requests.get();
        final LookupResult result = lookUp(true, null, null, null, null, null, null);
        assertNull(before.best());
        assertNull(result.best());
        assertEquals(requestsBefore, requests.get());
        assertTrue(mostAtOnce.get() <= 2);
        assertTrue(result.providersFailed().isEmpty());
        assertEquals(6, result.providersAttempted().size());
    }

    @Test
    public void providerWithoutAnAnswerInTimeIsNotRememberedAsMissing() {
        DataSaverPatch.setActiveForTest(false);
        final Lyrics words = timedByWord();
        final LyricsProvider slow = new LyricsProvider() {
            @Override
            public String name() {
                return "Slow";
            }

            @Override
            public FetchResult fetch(TrackInfo track) throws InterruptedException {
                Thread.sleep(20_000);
                return null;
            }
        };
        // Good lyrics end the lookup, so the provider without any has to answer before them.
        final CountDownLatch answered = new CountDownLatch(1);
        final List<LyricsProvider> providers = new ArrayList<>();
        providers.add(new Provider("P0", words) {
            @Override
            public FetchResult fetch(TrackInfo track) throws InterruptedException {
                answered.await();
                return super.fetch(track);
            }
        });
        providers.add(new Provider("P1", null) {
            @Override
            public FetchResult fetch(TrackInfo track) {
                answered.countDown();
                return FetchResult.of(null);
            }
        });
        providers.add(slow);
        final LookupResult result = LyricsManager.getInstance().fetchForTest(TRACK, providers);
        assertNotNull(result.best());
        assertTrue(result.providersFailed().contains("Slow"));
        assertFalse(result.providersFailed().contains("P1"));
    }
}
