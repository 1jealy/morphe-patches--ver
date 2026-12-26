/*
 * Copyright 2026 Morphe.
 * https://github.com/MorpheApp/morphe-patches
 *
 * Modified version: adds Japanese study tools to the lyrics. Not part of the original Morphe patches.
 *
 * See the included NOTICE file for GPLv3 Section 7 terms that apply to this code.
 */

package app.morphe.extension.music.patches.lyrics.study;

import java.io.IOException;
import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import app.morphe.extension.music.patches.lyrics.study.AnkiDeck.DeckException;
import app.morphe.extension.music.patches.lyrics.study.AnkiDeck.Problem;
import app.morphe.extension.music.patches.lyrics.study.CourseItems.Item;

public class AnkiDeckTest {

    @Rule
    public final TemporaryFolder folder = new TemporaryFolder();

    private static Item item(List<String> names, String tags, String deck, String... fields) {
        return AnkiNotes.ofFields(names).toItem(fields, tags, deck);
    }

    @Test
    public void fieldsAreFoundByTheirNames() {
        final Item item = item(List.of("EntryID", "Word", "Reading", "Meaning", "Examples", "JLPT", "Example1Reading"),
                "", "", "x1", "雨", "あめ", "비 / 비 오는 날",
                "<section><div>비</div><div lang=\"ja\"><ruby><rb>雨</rb><rt>あめ</rt></ruby>が降る。</div>"
                        + "<audio src=\"a.mp3\"></audio><div>비가 온다.</div></section>"
                        + "<section><div>風だ。</div><div>바람이다.</div></section>", "N5", "あめがふる");
        assertEquals("雨", item.form());
        assertEquals("あめ", item.reading());
        assertEquals("비 / 비 오는 날", item.meaning());
        assertEquals(5, item.level());
        assertEquals("雨が降る。", item.example());
        assertEquals("비가 온다.", item.exampleMeaning());
    }

    @Test
    public void koreanNamesFuriganaAndLevelsOfDecksAreUnderstood() {
        final List<String> names = List.of("단어", "후리가나", "뜻", "예문", "예문 해석");
        final Item item = item(names, "jlpt", "내 덱\u001f어휘\u001fN3", "<b>食べる</b>", "食[た]べる",
                "먹다&nbsp;&amp; 마시다[sound:a.mp3]", "ご飯[はん]を食[た]べる", "밥을 먹는다");
        assertEquals("食べる", item.form());
        assertEquals("たべる", item.reading());
        assertEquals("먹다 & 마시다", item.meaning());
        assertEquals("ご飯を食べる", item.example());
        assertEquals("밥을 먹는다", item.exampleMeaning());
        assertEquals(3, item.level());
        assertEquals("The tag is closer to the word than the deck", 2,
                item(names, " JLPT_N2 jlpt::N2 ", "N3", "雪", "", "눈", "", "").level());
        assertEquals(0, item(names, "", "N10 unit1", "雪", "", "눈", "", "").level());
    }

    @Test
    public void notesThatAreNoWordsAreLeftOut() {
        assertNull(AnkiNotes.ofFields(List.of("Title", "TableHTML")));
        assertNull(AnkiNotes.ofFields(List.of("PromptJP", "AnswerJP", "JLPT")));
        final List<String> names = List.of("Word", "Meaning");
        assertNull(item(names, "", "", "hello", "안녕"));
        assertNull(item(names, "", "", "雨", "\u2063"));
        assertNull(item(names, "", "", "雨"));
        assertNull(item(names, "", "", "\u2063", "비"));
    }

    private static byte[] zip(String... namesAndTexts) throws IOException {
        final ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(out)) {
            for (int i = 0; i < namesAndTexts.length; i += 2) {
                zip.putNextEntry(new ZipEntry(namesAndTexts[i]));
                zip.write(namesAndTexts[i + 1].getBytes(StandardCharsets.UTF_8));
            }
        }
        return out.toByteArray();
    }

    private String unpacked(byte[] deck) throws IOException {
        final File to = new File(folder.getRoot(), "db");
        AnkiDeck.unpack(new ByteArrayInputStream(deck), to);
        return new String(Files.readAllBytes(to.toPath()), StandardCharsets.UTF_8);
    }

    @Test
    public void theNewestDatabaseIsTakenAndMediaIsNotRead() throws IOException {
        assertEquals("new", unpacked(zip("collection.anki2", "old", "collection.anki21", "new", "0", "sound")));
        assertEquals("old", unpacked(zip("collection.anki2", "old", "media", "{}")));
        assertEquals("old", unpacked(zip("collection.anki2", "old")));
        assertEquals(Problem.NEW_FORMAT, assertThrows(DeckException.class, () -> unpacked(
                zip("meta", "", "collection.anki2", "old", "collection.anki21b", "zstd"))).problem);
        assertEquals(Problem.UNREADABLE, assertThrows(DeckException.class,
                () -> unpacked(zip("word/document.xml", "text"))).problem);
        assertEquals(Problem.UNREADABLE, assertThrows(DeckException.class,
                () -> unpacked("not a zip".getBytes(StandardCharsets.UTF_8))).problem);
    }

    @Test
    public void theSortingOfAnkiIsReplacedWhereverItIs() throws IOException {
        final byte[] data = new byte[600_000];
        Arrays.fill(data, (byte) 'x');
        final byte[] sorting = "COLLATE unicase".getBytes(StandardCharsets.US_ASCII);
        final byte[] plain = "COLLATE nocase ".getBytes(StandardCharsets.US_ASCII);
        final byte[] wanted = data.clone();
        // Also across the parts it is read in, and at the end.
        for (int at : new int[]{200, 256 * 1024 - 7, 300_001, data.length - 15}) {
            System.arraycopy(sorting, 0, data, at, 15);
            System.arraycopy(plain, 0, wanted, at, 15);
        }
        wanted[18] = 1;
        wanted[19] = 1;
        for (int step : new int[]{Integer.MAX_VALUE, 1000, 50}) {
            final InputStream in = new ByteArrayInputStream(data) {
                @Override
                public synchronized int read(byte[] to, int at, int length) {
                    return super.read(to, at, Math.min(length, step));
                }
            };
            final File to = new File(folder.getRoot(), "copy");
            AnkiDeck.copyDatabase(in, to);
            assertArrayEquals(wanted, Files.readAllBytes(to.toPath()));
        }
    }
}
