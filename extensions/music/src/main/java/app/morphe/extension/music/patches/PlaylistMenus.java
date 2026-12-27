/*
 * Copyright 2026 Morphe.
 * https://github.com/MorpheApp/morphe-patches
 *
 * Modified version: adds a screen to edit several songs of a playlist. Not part of the original Morphe patches.
 *
 * See the included NOTICE file for GPLv3 Section 7 terms that apply to this code.
 */

package app.morphe.extension.music.patches;

import androidx.annotation.Nullable;

/** Tells other packages which playlist a menu is of. */
public final class PlaylistMenus {

    private PlaylistMenus() {
    }

    /** @return The ID of the playlist, or null if the menu is of something else, such as a song. */
    @Nullable
    public static String playlistOf(Object menu) {
        final byte[] bytes = PlaylistTagsPatch.serialize(menu);
        return bytes == null ? null : PlaylistTagsProto.findMenuPlaylistId(
                bytes, PlaylistTagsStore.getKnownPlaylists().keySet());
    }

    /**
     * @param setId Tells the song apart from the same song elsewhere in the playlist.
     */
    public record Song(String playlist, String setId) {
    }

    /** @return The song a menu can remove from a playlist, which only songs in a playlist of the user have, or null. */
    @Nullable
    public static Song removableSongOf(Object menu) {
        final byte[] bytes = PlaylistTagsPatch.serialize(menu);
        return bytes == null ? null : removableSongOf(bytes);
    }

    @Nullable
    static Song removableSongOf(byte[] menu) {
        Song found = null;
        for (ProtoMessage item : new ProtoMessage(menu).repeatedMessageField(1)) {
            final Song song = PlaylistTagsProto.removedSong(item);
            if (song != null) {
                if (found != null && !found.equals(song)) {
                    return null;
                }
                found = song;
            }
        }
        return found;
    }
}
