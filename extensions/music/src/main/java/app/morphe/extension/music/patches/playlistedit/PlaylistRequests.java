/*
 * Copyright 2026 Morphe.
 * https://github.com/MorpheApp/morphe-patches
 *
 * Modified version: adds a screen to edit several songs of a playlist. Not part of the original Morphe patches.
 *
 * See the included NOTICE file for GPLv3 Section 7 terms that apply to this code.
 */

package app.morphe.extension.music.patches.playlistedit;

import android.os.Build;

import androidx.annotation.Nullable;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.net.HttpURLConnection;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.IntConsumer;

import app.morphe.extension.music.patches.playlistedit.PlaylistSongs.Page;
import app.morphe.extension.music.patches.playlistedit.PlaylistSongs.Song;
import app.morphe.extension.shared.Logger;
import app.morphe.extension.shared.requests.Requester;
import app.morphe.extension.shared.spoof.ClientType;

/** Reads and changes a playlist of the user, signed in the same way as the app. */
final class PlaylistRequests {

    private static final String API_URL = "https://youtubei.googleapis.com/youtubei/v1/";
    private static final ClientType CLIENT = ClientType.ANDROID_MUSIC_NO_SDK;
    private static final int TIMEOUT_MILLISECONDS = 15_000;
    /** A page has 20 songs at first and then up to 100. The largest playlists have 5000. */
    private static final int MAX_PAGES = 300;
    private static final int ACTIONS_PER_REQUEST = 50;

    private static final String AUTHORIZATION = "Authorization";
    private static final String[] IDENTITY_HEADERS = {AUTHORIZATION, "X-Goog-PageId", "X-Goog-Visitor-Id"};

    /** Only what is shown. All of a page of 20 songs is more than 2 MB. */
    private static final String SHELF_FIELDS = "(contents.musicTwoColumnItemRenderer(title.runs.text,subtitle.runs.text,"
            + "navigationEndpoint.watchEndpoint.videoId,playlistItemData),continuations.nextContinuationData.continuation)";
    private static final String BROWSE = "browse?prettyPrint=false&fields="
            + "contents.singleColumnBrowseResultsRenderer.tabs.tabRenderer.content.sectionListRenderer"
            + ".contents.musicPlaylistShelfRenderer" + SHELF_FIELDS
            + ",continuationContents.musicPlaylistShelfContinuation" + SHELF_FIELDS;
    private static final String EDIT = "browse/edit_playlist?prettyPrint=false&fields=status";

    private static volatile Map<String, String> identity = Map.of();

    private PlaylistRequests() {
    }

    /** Keeps what the app signs its own requests with. It is only sent back to the same service. */
    static void rememberIdentity(@Nullable String url, @Nullable Map<String, String> headers) {
        if (url == null || headers == null || !url.contains("youtubei/v1/")) {
            return;
        }
        final String authorization = headers.get(AUTHORIZATION);
        if (authorization == null || authorization.isEmpty()
                || authorization.equals(identity.get(AUTHORIZATION))
                && Objects.equals(headers.get(IDENTITY_HEADERS[1]), identity.get(IDENTITY_HEADERS[1]))) {
            return;
        }
        final Map<String, String> found = new HashMap<>();
        for (String name : IDENTITY_HEADERS) {
            final String value = headers.get(name);
            if (value != null && !value.isEmpty()) {
                found.put(name, value);
            }
        }
        identity = found;
    }

    static boolean isSignedIn() {
        return !identity.isEmpty();
    }

    /** @param onProgress Called with the number of songs so far. */
    static List<Song> load(String playlistId, IntConsumer onProgress) throws IOException, JSONException {
        final List<Song> songs = new ArrayList<>();
        final Set<String> read = new HashSet<>();
        Page page = PlaylistSongs.parsePage(send(BROWSE, new JSONObject().put("browseId", "VL" + playlistId)));
        for (int count = 1; ; count++) {
            songs.addAll(page.songs());
            onProgress.accept(songs.size());
            final String next = page.continuation();
            if (next == null) {
                return songs;
            }
            // Without the rest of the songs, moving to the end would go to the wrong place.
            if (count >= MAX_PAGES || !read.add(next)) {
                throw new IOException("The playlist does not end");
            }
            // The token is already encoded for an address.
            page = PlaylistSongs.parsePage(send(
                    BROWSE + "&ctoken=" + next + "&continuation=" + next, new JSONObject()));
        }
    }

    /** If this fails, a part of the changes can have been made. */
    static void edit(String playlistId, List<JSONObject> actions) throws IOException, JSONException {
        for (int from = 0; from < actions.size(); from += ACTIONS_PER_REQUEST) {
            final List<JSONObject> part = actions.subList(from, Math.min(actions.size(), from + ACTIONS_PER_REQUEST));
            final JSONObject body = new JSONObject();
            body.put("playlistId", playlistId);
            body.put("actions", new JSONArray(part));
            final String status = send(EDIT, body).optString("status");
            if (!"STATUS_SUCCEEDED".equals(status)) {
                throw new IOException("The playlist was not changed: " + status);
            }
        }
    }

    private static JSONObject send(String path, JSONObject body) throws IOException, JSONException {
        body.put("context", new JSONObject().put("client", client()));
        final HttpURLConnection connection = Requester.openConnection(API_URL + path);
        try {
            connection.setRequestMethod("POST");
            connection.setConnectTimeout(TIMEOUT_MILLISECONDS);
            connection.setReadTimeout(TIMEOUT_MILLISECONDS);
            connection.setUseCaches(false);
            connection.setDoOutput(true);
            connection.setRequestProperty("Content-Type", "application/json");
            connection.setRequestProperty("User-Agent", CLIENT.userAgent);
            connection.setRequestProperty("X-YouTube-Client-Name", String.valueOf(CLIENT.id));
            connection.setRequestProperty("X-YouTube-Client-Version", CLIENT.clientVersion);
            for (Map.Entry<String, String> header : identity.entrySet()) {
                connection.setRequestProperty(header.getKey(), header.getValue());
            }
            Requester.writeBody(connection, body.toString().getBytes(StandardCharsets.UTF_8));
            final int code = connection.getResponseCode();
            if (code != Requester.HTTP_STATUS_CODE_SUCCESS) {
                Logger.printInfo(() -> "Playlist request failed: " + code);
                throw new IOException("HTTP " + code);
            }
            return Requester.parseJSONObject(connection);
        } finally {
            connection.disconnect();
        }
    }

    private static JSONObject client() throws JSONException {
        final Locale locale = Requester.getAppLocale();
        final JSONObject client = new JSONObject();
        client.put("clientName", CLIENT.clientName);
        client.put("clientVersion", CLIENT.clientVersion);
        client.put("deviceMake", CLIENT.deviceMake);
        client.put("deviceModel", CLIENT.deviceModel);
        client.put("osName", CLIENT.osName);
        client.put("osVersion", CLIENT.osVersion);
        client.put("androidSdkVersion", Build.VERSION.SDK_INT);
        client.put("hl", locale.toLanguageTag());
        client.put("gl", locale.getCountry());
        return client;
    }
}
