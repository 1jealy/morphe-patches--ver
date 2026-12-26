/*
 * Copyright 2026 Morphe.
 * https://github.com/MorpheApp/morphe-patches
 *
 * Modified version: adds a screen to edit several songs of a playlist. Not part of the original Morphe patches.
 *
 * See the included NOTICE file for GPLv3 Section 7 terms that apply to this code.
 */

package app.morphe.extension.music.patches.playlistedit;

import androidx.annotation.Nullable;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/** The songs of a playlist, and the changes to them that the server is asked for. */
final class PlaylistSongs {

    /**
     * @param setId    Tells the song apart from the same song elsewhere in the playlist.
     * @param videoId  Empty if the song cannot be played any more.
     * @param subtitle Artist and length.
     */
    record Song(String setId, String videoId, String title, String artist, String subtitle) {
    }

    record Page(List<Song> songs, @Nullable String continuation) {
    }

    private PlaylistSongs() {
    }

    static Page parsePage(JSONObject response) {
        final List<Song> songs = new ArrayList<>();
        String continuation = null;
        for (JSONObject shelf : shelves(response)) {
            final JSONArray contents = shelf.optJSONArray("contents");
            for (int i = 0; contents != null && i < contents.length(); i++) {
                final JSONObject item = object(contents.optJSONObject(i), "musicTwoColumnItemRenderer");
                final String setId = text(object(item, "playlistItemData"), "playlistSetVideoId");
                // Suggestions below the playlist are not in it.
                if (setId.isEmpty()) {
                    continue;
                }
                final JSONObject watch = object(object(item, "navigationEndpoint"), "watchEndpoint");
                final String subtitle = runs(object(item, "subtitle"));
                final int artistEnd = subtitle.indexOf(" • ");
                songs.add(new Song(setId, text(watch, "videoId"), runs(object(item, "title")),
                        artistEnd < 0 ? subtitle : subtitle.substring(0, artistEnd), subtitle));
            }
            final JSONArray continuations = shelf.optJSONArray("continuations");
            if (continuations != null) {
                final String next = text(object(continuations.optJSONObject(0), "nextContinuationData"), "continuation");
                if (!next.isEmpty()) {
                    continuation = next;
                }
            }
        }
        return new Page(songs, continuation);
    }

    private static List<JSONObject> shelves(JSONObject response) {
        final List<JSONObject> shelves = new ArrayList<>();
        final JSONObject next = object(object(response, "continuationContents"), "musicPlaylistShelfContinuation");
        if (next != null) {
            shelves.add(next);
        }
        final JSONObject browse = object(object(response, "contents"), "singleColumnBrowseResultsRenderer");
        final JSONArray tabs = browse == null ? null : browse.optJSONArray("tabs");
        for (int i = 0; tabs != null && i < tabs.length(); i++) {
            final JSONObject content = object(object(tabs.optJSONObject(i), "tabRenderer"), "content");
            final JSONObject list = object(content, "sectionListRenderer");
            final JSONArray sections = list == null ? null : list.optJSONArray("contents");
            for (int k = 0; sections != null && k < sections.length(); k++) {
                final JSONObject shelf = object(sections.optJSONObject(k), "musicPlaylistShelfRenderer");
                if (shelf != null) {
                    shelves.add(shelf);
                }
            }
        }
        return shelves;
    }

    @Nullable
    private static JSONObject object(@Nullable JSONObject in, String name) {
        return in == null ? null : in.optJSONObject(name);
    }

    private static String text(@Nullable JSONObject in, String name) {
        return in == null ? "" : in.optString(name, "");
    }

    private static String runs(@Nullable JSONObject formatted) {
        final JSONArray runs = formatted == null ? null : formatted.optJSONArray("runs");
        final StringBuilder text = new StringBuilder();
        for (int i = 0; runs != null && i < runs.length(); i++) {
            text.append(text(runs.optJSONObject(i), "text"));
        }
        return text.toString();
    }

    /** @return The set IDs of the songs that are in the playlist before, by the song itself or by title and artist. */
    static Set<String> repeated(List<Song> songs) {
        final Set<String> seen = new HashSet<>();
        final Set<String> repeated = new HashSet<>();
        for (Song song : songs) {
            final boolean sameVideo = !song.videoId().isEmpty() && !seen.add("v" + song.videoId());
            final boolean sameName = !song.title().isEmpty() && !song.artist().isEmpty()
                    && !seen.add("n" + (song.title() + "\n" + song.artist()).toLowerCase(Locale.ROOT));
            if (sameVideo || sameName) {
                repeated.add(song.setId());
            }
        }
        return repeated;
    }

    static List<Song> matching(List<Song> songs, String query) {
        final String wanted = query.trim().toLowerCase(Locale.ROOT);
        if (wanted.isEmpty()) {
            return songs;
        }
        final List<Song> matching = new ArrayList<>();
        for (Song song : songs) {
            if ((song.title() + "\n" + song.artist()).toLowerCase(Locale.ROOT).contains(wanted)) {
                matching.add(song);
            }
        }
        return matching;
    }

    static List<Song> without(List<Song> songs, Set<String> setIds) {
        final List<Song> left = new ArrayList<>();
        for (Song song : songs) {
            if (!setIds.contains(song.setId())) {
                left.add(song);
            }
        }
        return left;
    }

    static List<JSONObject> removals(List<Song> songs, Set<String> setIds) throws JSONException {
        final List<JSONObject> actions = new ArrayList<>();
        for (Song song : songs) {
            if (setIds.contains(song.setId())) {
                final JSONObject action = new JSONObject();
                action.put("action", "ACTION_REMOVE_VIDEO");
                action.put("setVideoId", song.setId());
                if (!song.videoId().isEmpty()) {
                    action.put("removedVideoId", song.videoId());
                }
                actions.add(action);
            }
        }
        return actions;
    }

    /**
     * The selected songs keep their order.
     *
     * @param before The songs go right before this one, or to the end if it is null.
     */
    static List<Song> moved(List<Song> songs, Set<String> setIds, @Nullable Song before) {
        final List<Song> result = without(songs, setIds);
        final List<Song> moving = selected(songs, setIds);
        final int at = before == null ? -1 : result.indexOf(before);
        result.addAll(at < 0 ? result.size() : at, moving);
        return result;
    }

    /** The changes that lead to {@link #moved}. A song can only be moved before another one. */
    static List<JSONObject> moves(List<Song> songs, Set<String> setIds, @Nullable Song before) throws JSONException {
        final List<JSONObject> actions = new ArrayList<>();
        final List<Song> moving = selected(songs, setIds);
        final List<Song> staying = without(songs, setIds);
        if (moving.isEmpty() || staying.isEmpty()) {
            return actions;
        }
        final boolean toEnd = before == null || !staying.contains(before);
        final Song next = toEnd ? staying.get(staying.size() - 1) : before;
        for (Song song : moving) {
            actions.add(move(song, next));
        }
        if (toEnd) {
            actions.add(move(next, moving.get(0)));
        }
        return actions;
    }

    private static JSONObject move(Song song, Song before) throws JSONException {
        final JSONObject action = new JSONObject();
        action.put("action", "ACTION_MOVE_VIDEO_BEFORE");
        action.put("setVideoId", song.setId());
        action.put("movedSetVideoIdSuccessor", before.setId());
        return action;
    }

    private static List<Song> selected(List<Song> songs, Set<String> setIds) {
        final List<Song> selected = new ArrayList<>();
        for (Song song : songs) {
            if (setIds.contains(song.setId())) {
                selected.add(song);
            }
        }
        return selected;
    }
}
