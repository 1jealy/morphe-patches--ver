/*
 * Copyright 2026 Morphe.
 * https://github.com/MorpheApp/morphe-patches
 *
 * Modified version: imports translations and readings from web pages. Not part of the original Morphe patches.
 *
 * See the included NOTICE file for GPLv3 Section 7 terms that apply to this code.
 */

package app.morphe.extension.music.patches.lyrics.study;

import androidx.annotation.Nullable;

import org.json.JSONObject;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.List;

import app.morphe.extension.music.patches.lyrics.LyricsDirectories;
import app.morphe.extension.music.patches.lyrics.model.TrackInfo;
import app.morphe.extension.shared.Logger;

/**
 * The translations and readings the user took from web pages, one small file for each song.
 * They stay on the device. Lines are kept by their text, so they also fit lyrics of the same song
 * that another provider splits differently.
 */
public final class WebLyricsStore {

    private static final String DIRECTORY = "weblyrics";
    private static final String TRANSLATIONS = "t";
    private static final String READINGS = "r";

    /** The song asked about last, as each song is asked about several times in a row. */
    @Nullable
    private static String cachedKey;
    private static JSONObject cached = new JSONObject();

    private WebLyricsStore() {
    }

    /** Keeps what an earlier page gave for lines this one does not have. */
    public static synchronized boolean save(TrackInfo track, List<String> lines, WebLyricsMatcher.Match match,
                                            String language, String url) {
        final File file = file(track);
        if (file == null) {
            return false;
        }
        try {
            final JSONObject song = new JSONObject(load(track).toString());
            put(song, TRANSLATIONS + "." + language, lines, match.translations());
            put(song, READINGS, lines, match.readings());
            song.put("url", url);
            final File temporary = new File(file.getPath() + ".tmp");
            Files.write(temporary.toPath(), song.toString().getBytes(StandardCharsets.UTF_8));
            Files.move(temporary.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING);
            cachedKey = track.cacheKey();
            cached = song;
            return true;
        } catch (Exception ex) {
            Logger.printException(() -> "Could not save the imported translation", ex);
            return false;
        }
    }

    public static synchronized boolean exists(TrackInfo track) {
        return load(track).length() > 0;
    }

    @Nullable
    public static synchronized String sourceUrl(TrackInfo track) {
        final String url = load(track).optString("url", "");
        return url.isEmpty() ? null : url;
    }

    @Nullable
    public static String sourceHost(TrackInfo track) {
        final String url = sourceUrl(track);
        if (url == null) {
            return null;
        }
        if ("clipboard".equals(url)) {
            return url;
        }
        try {
            final String host = java.net.URI.create(url).getHost();
            return host == null || host.isEmpty() ? url : host;
        } catch (IllegalArgumentException ex) {
            return url;
        }
    }

    public static synchronized void delete(TrackInfo track) {
        final File file = file(track);
        if (file != null && file.isFile() && !file.delete()) {
            Logger.printInfo(() -> "Could not delete the imported translation");
        }
        cachedKey = null;
    }

    /** One entry for each line, empty where there is none. Null if the song has none at all. */
    @Nullable
    public static synchronized List<String> translations(TrackInfo track, List<String> lines, String language) {
        return get(track, TRANSLATIONS + "." + language, lines);
    }

    @Nullable
    public static synchronized List<String> readings(TrackInfo track, List<String> lines) {
        return get(track, READINGS, lines);
    }

    /** The imported lines, and the other ones where the page had none. */
    public static List<String> overlay(@Nullable List<String> other, List<String> imported) {
        if (other == null || other.size() != imported.size()) {
            return imported;
        }
        final List<String> out = new ArrayList<>(other);
        for (int i = 0; i < imported.size(); i++) {
            if (!imported.get(i).isEmpty()) {
                out.set(i, imported.get(i));
            }
        }
        return out;
    }

    /** Whether nothing is left for a translation service to do. */
    public static boolean coversAll(List<String> lines, List<String> imported) {
        for (int i = 0; i < lines.size(); i++) {
            if (imported.get(i).isEmpty() && !WebLyricsMatcher.key(lines.get(i)).isEmpty()) {
                return false;
            }
        }
        return true;
    }

    private static void put(JSONObject song, String kind, List<String> lines, List<String> values) throws Exception {
        JSONObject entries = song.optJSONObject(kind);
        if (entries == null) {
            entries = new JSONObject();
        }
        for (int i = 0; i < lines.size(); i++) {
            if (!values.get(i).isEmpty()) {
                entries.put(WebLyricsMatcher.key(lines.get(i)), values.get(i));
            }
        }
        if (entries.length() > 0) {
            song.put(kind, entries);
        }
    }

    @Nullable
    private static List<String> get(TrackInfo track, String kind, List<String> lines) {
        final JSONObject entries = load(track).optJSONObject(kind);
        if (entries == null) {
            return null;
        }
        boolean any = false;
        final List<String> out = new ArrayList<>(lines.size());
        for (String line : lines) {
            final String value = line == null ? "" : entries.optString(WebLyricsMatcher.key(line));
            any |= !value.isEmpty();
            out.add(value);
        }
        return any ? out : null;
    }

    private static JSONObject load(TrackInfo track) {
        final String key = track.cacheKey();
        if (key.equals(cachedKey)) {
            return cached;
        }
        JSONObject song = new JSONObject();
        final File file = file(track);
        if (file != null && file.isFile()) {
            try {
                song = new JSONObject(new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8));
            } catch (Exception ex) {
                Logger.printInfo(() -> "Could not read the imported translation", ex);
            }
        }
        cachedKey = key;
        cached = song;
        return song;
    }

    @Nullable
    private static File file(TrackInfo track) {
        final File directory = LyricsDirectories.directory(DIRECTORY);
        if (directory == null) {
            return null;
        }
        try {
            final byte[] hash = MessageDigest.getInstance("SHA-256")
                    .digest(track.cacheKey().getBytes(StandardCharsets.UTF_8));
            final StringBuilder name = new StringBuilder();
            for (int i = 0; i < 16; i++) {
                name.append(Character.forDigit(hash[i] >> 4 & 0xF, 16)).append(Character.forDigit(hash[i] & 0xF, 16));
            }
            return new File(directory, name + ".json");
        } catch (Exception ex) {
            throw new IllegalStateException(ex);
        }
    }
}
