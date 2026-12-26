/*
 * Copyright 2026 Morphe.
 * https://github.com/MorpheApp/morphe-patches
 *
 * Modified version: adds a screen to edit several songs of a playlist. Not part of the original Morphe patches.
 *
 * See the included NOTICE file for GPLv3 Section 7 terms that apply to this code.
 */

package app.morphe.extension.music.patches.playlistedit;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.json.JSONException;
import org.json.JSONObject;
import org.junit.Test;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;

import app.morphe.extension.music.patches.playlistedit.PlaylistSongs.Page;
import app.morphe.extension.music.patches.playlistedit.PlaylistSongs.Song;

public class PlaylistSongsTest {

    private static Song song(String id) {
        return new Song(id, "video" + id, "Title " + id, "Artist " + id, "Artist " + id + " • 3:00");
    }

    private static List<Song> songs(String ids) {
        final List<Song> songs = new ArrayList<>();
        for (String id : ids.split("")) {
            songs.add(song(id));
        }
        return songs;
    }

    private static String ids(List<Song> songs) {
        final StringBuilder ids = new StringBuilder();
        for (Song song : songs) {
            ids.append(song.setId());
        }
        return ids.toString();
    }

    /** Does what the server does with the actions. */
    private static String apply(List<Song> songs, List<JSONObject> actions) throws JSONException {
        final StringBuilder order = new StringBuilder(ids(songs));
        for (JSONObject action : actions) {
            final String id = action.getString("setVideoId");
            order.deleteCharAt(order.indexOf(id));
            if (action.getString("action").equals("ACTION_MOVE_VIDEO_BEFORE")) {
                order.insert(order.indexOf(action.getString("movedSetVideoIdSuccessor")), id);
            }
        }
        return order.toString();
    }

    @Test
    public void readsThePagesOfAPlaylist() throws JSONException {
        final String item = "{\"musicTwoColumnItemRenderer\":{\"title\":{\"runs\":[{\"text\":\"Song\"}]},"
                + "\"subtitle\":{\"runs\":[{\"text\":\"A\"},{\"text\":\", \"},{\"text\":\"B\"},{\"text\":\" • \"},{\"text\":\"2:58\"}]},"
                + "\"navigationEndpoint\":{\"watchEndpoint\":{\"videoId\":\"abc\"}},"
                + "\"playlistItemData\":{\"playlistSetVideoId\":\"S1\"}}}";
        final String unplayable = "{\"musicTwoColumnItemRenderer\":{\"title\":{\"runs\":[{\"text\":\"Gone\"}]},"
                + "\"playlistItemData\":{\"playlistSetVideoId\":\"S2\"}}}";
        final String suggestion = "{\"musicTwoColumnItemRenderer\":{\"title\":{\"runs\":[{\"text\":\"Other\"}]}}}";
        final String shelf = "{\"contents\":[" + item + "," + unplayable + "," + suggestion + ",{}]";
        final Page first = PlaylistSongs.parsePage(new JSONObject("{\"contents\":{\"singleColumnBrowseResultsRenderer\":"
                + "{\"tabs\":[{\"tabRenderer\":{\"content\":{\"sectionListRenderer\":{\"contents\":[{},{\"musicPlaylistShelfRenderer\":"
                + shelf + ",\"continuations\":[{\"nextContinuationData\":{\"continuation\":\"next%3D\"}}]}}]}}}}]}}}"));
        assertEquals(List.of(new Song("S1", "abc", "Song", "A, B", "A, B • 2:58"),
                new Song("S2", "", "Gone", "", "")), first.songs());
        assertEquals("next%3D", first.continuation());

        final Page last = PlaylistSongs.parsePage(new JSONObject(
                "{\"continuationContents\":{\"musicPlaylistShelfContinuation\":" + shelf + "}}}"));
        assertEquals(2, last.songs().size());
        assertNull(last.continuation());
        assertTrue(PlaylistSongs.parsePage(new JSONObject("{}")).songs().isEmpty());
    }

    @Test
    public void movesLeadToTheShownOrder() throws JSONException {
        final List<Song> songs = songs("ABCDEFGH");
        final Set<String> some = Set.of("B", "E", "F");
        assertEquals("BEFACDGH", ids(PlaylistSongs.moved(songs, some, songs.get(0))));
        assertEquals("ACDGHBEF", ids(PlaylistSongs.moved(songs, some, null)));
        final Random random = new Random(7);
        for (int run = 0; run < 500; run++) {
            final Set<String> selected = new HashSet<>();
            for (Song song : songs) {
                if (random.nextInt(3) == 0) {
                    selected.add(song.setId());
                }
            }
            final List<Song> staying = PlaylistSongs.without(songs, selected);
            final int at = random.nextInt(staying.size() + 1);
            final Song before = at == staying.size() ? null : staying.get(at);
            assertEquals(ids(PlaylistSongs.moved(songs, selected, before)),
                    apply(songs, PlaylistSongs.moves(songs, selected, before)));
        }
        assertTrue(PlaylistSongs.moves(songs("AB"), Set.of("A", "B"), null).isEmpty());
    }

    @Test
    public void removesOnlyTheSelectedSongs() throws JSONException {
        final List<Song> songs = songs("ABCD");
        final Set<String> some = Set.of("A", "C");
        assertEquals("BD", ids(PlaylistSongs.without(songs, some)));
        assertEquals("BD", apply(songs, PlaylistSongs.removals(songs, some)));
    }

    @Test
    public void theFirstOfRepeatedSongsStays() {
        final List<Song> songs = List.of(song("A"), song("B"),
                new Song("C", "videoA", "Another title", "Someone", ""),
                new Song("D", "other", "title b", "ARTIST B", ""),
                new Song("E", "", "Gone", "", ""), new Song("F", "", "Gone", "", ""),
                new Song("G", "cover", "Title A", "Another artist", ""));
        assertEquals(Set.of("C", "D"), PlaylistSongs.repeated(songs));
    }

    @Test
    public void searchLooksAtTitleAndArtist() {
        final List<Song> songs = songs("AB");
        assertEquals(songs, PlaylistSongs.matching(songs, " "));
        assertEquals("B", ids(PlaylistSongs.matching(songs, "artist b")));
        assertEquals("A", ids(PlaylistSongs.matching(songs, "TITLE A")));
    }
}
