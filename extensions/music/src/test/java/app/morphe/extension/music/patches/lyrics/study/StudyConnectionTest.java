/*
 * Copyright 2026 Morphe.
 * https://github.com/MorpheApp/morphe-patches
 *
 * Modified version: tests of the Hangul readings and study tools. Not part of the original Morphe patches.
 *
 * See the included NOTICE file for GPLv3 Section 7 terms that apply to this code.
 */

package app.morphe.extension.music.patches.lyrics.study;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.Random;
import java.util.zip.GZIPOutputStream;

import app.morphe.extension.music.patches.lyrics.study.StudyConnection.Allowance;

public class StudyConnectionTest {

    private static HttpURLConnection page(byte[] body, boolean compressed, boolean saysLength) throws IOException {
        return new HttpURLConnection(new URL("https://example.org/")) {
            @Override
            public void disconnect() {
            }

            @Override
            public boolean usingProxy() {
                return false;
            }

            @Override
            public void connect() {
            }

            @Override
            public String getContentType() {
                return "text/html; charset=utf-8";
            }

            @Override
            public String getContentEncoding() {
                return compressed ? "gzip" : null;
            }

            @Override
            public int getContentLength() {
                return saysLength ? body.length : -1;
            }

            @Override
            public InputStream getInputStream() {
                return new ByteArrayInputStream(body);
            }
        };
    }

    private static byte[] gzip(String text) throws IOException {
        final ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (GZIPOutputStream gzip = new GZIPOutputStream(out)) {
            gzip.write(text.getBytes(StandardCharsets.UTF_8));
        }
        return out.toByteArray();
    }

    @Test
    public void onlyWhatIsReceivedCounts() throws IOException {
        final String text = "<p>가사</p>".repeat(20_000);
        final byte[] body = gzip(text);
        final Allowance allowance = new Allowance(true, 0);
        assertEquals(text, WebLyricsLookup.read(page(body, true, true), allowance));
        assertTrue(allowance.received() <= body.length);
        assertTrue(allowance.received() > body.length - 64);
        assertFalse(allowance.wasLimited());
    }

    /** Cronet unzips a page but keeps the header that says it is zipped. */
    @Test
    public void unzippedPageWithZippedHeaderIsRead() throws IOException {
        for (String text : new String[]{"<p>가사</p>", "a", ""}) {
            final byte[] body = text.getBytes(StandardCharsets.UTF_8);
            assertEquals(text, WebLyricsLookup.read(page(body, true, true), new Allowance(true, 0)));
        }
    }

    @Test
    public void largePagesAreNotReceivedOnMobileData() throws IOException {
        final byte[] body = new byte[600_000];
        final Allowance mobile = new Allowance(true, 0);
        assertThrows(IOException.class, () -> WebLyricsLookup.read(page(body, false, true), mobile));
        assertEquals(0, mobile.received());
        assertTrue(mobile.wasLimited());
        // There may still be a smaller page.
        assertFalse(mobile.isUsedUp());

        final Allowance wifi = new Allowance(false, 0);
        assertEquals(600_000, WebLyricsLookup.read(page(body, false, true), wifi).length());
        assertFalse(wifi.wasLimited());
    }

    @Test
    public void pagesOfUnknownSizeStopAtTheLimit() throws IOException {
        final byte[] body = new byte[2_000_000];
        new Random(1).nextBytes(body);
        final Allowance allowance = new Allowance(true, 0);
        assertThrows(IOException.class, () -> WebLyricsLookup.read(page(body, false, false), allowance));
        assertTrue(allowance.isUsedUp());
        assertTrue(allowance.received() < StudyConnection.MOBILE_SONG_BYTES + 10_000);
    }

    @Test
    public void theDayHasALimitOnMobileData() {
        assertTrue(new Allowance(true, 0, true).fits(StudyConnection.SLOW_SONG_BYTES));
        assertFalse(new Allowance(true, 0, true).fits(StudyConnection.SLOW_SONG_BYTES + 1));
        assertFalse(new Allowance(false, 0, true).fits(StudyConnection.SLOW_SONG_BYTES + 1));
        assertTrue(new Allowance(true, StudyConnection.MOBILE_DAY_BYTES, true).isUsedUp());
        assertFalse(new Allowance(true, StudyConnection.MOBILE_DAY_BYTES - 1).isUsedUp());
        assertTrue(new Allowance(true, StudyConnection.MOBILE_DAY_BYTES).isUsedUp());
        assertTrue(new Allowance(true, StudyConnection.MOBILE_DAY_BYTES + 5).isUsedUp());
        assertFalse(new Allowance(false, StudyConnection.MOBILE_DAY_BYTES + 5).isUsedUp());
    }
}
