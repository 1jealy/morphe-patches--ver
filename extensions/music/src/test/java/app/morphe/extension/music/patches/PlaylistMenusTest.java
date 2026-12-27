/*
 * Copyright 2026 Morphe.
 * https://github.com/MorpheApp/morphe-patches
 *
 * Modified version: tests which playlist the menu of a song is of. Not part of the original Morphe patches.
 *
 * See the included NOTICE file for GPLv3 Section 7 terms that apply to this code.
 */

package app.morphe.extension.music.patches;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import org.junit.Test;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;

public class PlaylistMenusTest {

    private static final int MENU_ITEM = 1;
    private static final int RENDERER = 66_441_108;
    private static final int COMMAND = 3;
    private static final int EDIT_ENDPOINT = 60_666_189;
    private static final String PLAYLIST = "PLabcdefghijklmnopqrstuvwxyz0123456";

    private static void varint(ByteArrayOutputStream out, long value) {
        for (; value > 0x7F; value >>>= 7) {
            out.write((int) (value & 0x7F | 0x80));
        }
        out.write((int) value);
    }

    private static byte[] field(int number, byte[]... parts) {
        final byte[] value = join(parts);
        final ByteArrayOutputStream out = new ByteArrayOutputStream();
        varint(out, (long) number << 3 | 2);
        varint(out, value.length);
        out.writeBytes(value);
        return out.toByteArray();
    }

    private static byte[] field(int number, String text) {
        return field(number, text.getBytes(StandardCharsets.UTF_8));
    }

    private static byte[] number(int field, int value) {
        final ByteArrayOutputStream out = new ByteArrayOutputStream();
        varint(out, (long) field << 3);
        varint(out, value);
        return out.toByteArray();
    }

    private static byte[] join(byte[]... parts) {
        final ByteArrayOutputStream out = new ByteArrayOutputStream();
        for (byte[] part : parts) {
            out.writeBytes(part);
        }
        return out.toByteArray();
    }

    /** @param type 2 removes the song. */
    private static byte[] edit(String playlist, String setId, int type) {
        return field(MENU_ITEM, field(RENDERER, field(COMMAND, field(EDIT_ENDPOINT,
                field(1, playlist), field(2, field(3, setId), number(6, type), field(17, "dQw4w9WgXcQ"))))));
    }

    private static byte[] other() {
        return field(MENU_ITEM, field(RENDERER, field(COMMAND, field(48_687_757, field(1, "dQw4w9WgXcQ")))));
    }

    @Test
    public void aSongInAPlaylistOfTheUserIsFound() {
        assertEquals(new PlaylistMenus.Song(PLAYLIST, "56B44F6D10557CC6"),
                PlaylistMenus.removableSongOf(join(other(), edit(PLAYLIST, "56B44F6D10557CC6", 2), other())));
    }

    @Test
    public void otherMenusAreNotOfASongThatCanBeRemoved() {
        assertNull("A song elsewhere", PlaylistMenus.removableSongOf(join(other(), other())));
        assertNull("Added to a playlist", PlaylistMenus.removableSongOf(edit(PLAYLIST, "56B44F6D10557CC6", 1)));
        assertNull("Without the place in the playlist", PlaylistMenus.removableSongOf(edit(PLAYLIST, "", 2)));
        assertNull("Two songs", PlaylistMenus.removableSongOf(
                join(edit(PLAYLIST, "56B44F6D10557CC6", 2), edit(PLAYLIST, "289F4A46DF0A30D2", 2))));
        assertNull(PlaylistMenus.removableSongOf(new byte[0]));
    }
}
