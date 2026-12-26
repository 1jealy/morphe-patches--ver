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
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteException;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

import app.morphe.extension.music.patches.lyrics.study.CourseItems.Item;

/**
 * Reads the words of an Anki deck file (.apkg) that the user picked. Only its database is unpacked, as
 * the sounds and pictures of a deck can be more than a gigabyte. Nothing of it leaves the phone.
 */
public final class AnkiDeck {

    public enum Problem {
        /** Not a deck, or a damaged one. */
        UNREADABLE,
        /** Packed in a way that Android cannot read. Anki can export the deck for older versions. */
        NEW_FORMAT,
        NO_WORDS,
        NO_SPACE
    }

    public static final class DeckException extends IOException {
        public final Problem problem;

        DeckException(Problem problem, Throwable cause) {
            super(problem.name(), cause);
            this.problem = problem;
        }
    }

    private static final String TEMPORARY_FILE = "morphe_study_deck.db";
    /** Kept free for the rest of the phone. */
    private static final long SPARE_BYTES = 50L * 1024 * 1024;
    /** The sorting that only Anki has. Tables that use it cannot be read without it. */
    private static final byte[] ANKI_SORTING = "COLLATE unicase".getBytes(StandardCharsets.US_ASCII);
    private static final byte[] PLAIN_SORTING = "COLLATE nocase ".getBytes(StandardCharsets.US_ASCII);
    private static final char FIELD_SEPARATOR = '\u001f';

    private AnkiDeck() {
    }

    /** @param directory For the unpacked database, which is deleted again. */
    public static List<Item> read(InputStream deck, File directory) throws DeckException {
        final File database = new File(directory, TEMPORARY_FILE);
        try {
            unpack(deck, database);
            final List<Item> items = readDatabase(database);
            if (items.isEmpty()) {
                throw new DeckException(Problem.NO_WORDS, null);
            }
            return items;
        } catch (DeckException ex) {
            throw ex;
        } catch (IOException | SQLiteException | JSONException | IllegalStateException ex) {
            throw new DeckException(directory.getUsableSpace() < SPARE_BYTES ? Problem.NO_SPACE
                    : Problem.UNREADABLE, ex);
        } finally {
            SQLiteDatabase.deleteDatabase(database);
        }
    }

    static void unpack(InputStream deck, File to) throws IOException {
        boolean found = false;
        try (ZipInputStream zip = new ZipInputStream(deck)) {
            ZipEntry entry;
            while ((entry = zip.getNextEntry()) != null) {
                switch (entry.getName()) {
                    case "collection.anki21b" -> throw new DeckException(Problem.NEW_FORMAT, null);
                    case "collection.anki21" -> {
                        copyDatabase(zip, to);
                        return;
                    }
                    case "collection.anki2" -> {
                        // Only tells to update Anki if the deck has one of the other two as well.
                        copyDatabase(zip, to);
                        found = true;
                    }
                    default -> {
                        if (found) {
                            // The sounds and pictures come after the database.
                            return;
                        }
                    }
                }
            }
        }
        if (!found) {
            throw new DeckException(Problem.UNREADABLE, null);
        }
    }

    /** Copies the database in a form that Android can open. */
    static void copyDatabase(InputStream in, File to) throws IOException {
        final int overlap = ANKI_SORTING.length - 1;
        final byte[] buffer = new byte[256 * 1024];
        int held = 0;
        boolean first = true;
        long untilCheck = 0;
        try (OutputStream out = new FileOutputStream(to)) {
            int count;
            while ((count = in.read(buffer, held, buffer.length - held)) != -1) {
                untilCheck -= count;
                if (untilCheck <= 0) {
                    untilCheck = SPARE_BYTES / 4;
                    if (to.getParentFile().getUsableSpace() < SPARE_BYTES) {
                        throw new DeckException(Problem.NO_SPACE, null);
                    }
                }
                final int size = held + count;
                if (size < 100 && first) {
                    held = size;
                    continue;
                }
                if (first) {
                    first = false;
                    // Without a second file for changes, which a deck does not come with.
                    buffer[18] = 1;
                    buffer[19] = 1;
                }
                replaceSorting(buffer, size);
                // The name can go on in the next part.
                held = Math.min(overlap, size);
                out.write(buffer, 0, size - held);
                System.arraycopy(buffer, size - held, buffer, 0, held);
            }
            out.write(buffer, 0, held);
        }
    }

    private static void replaceSorting(byte[] buffer, int size) {
        for (int i = 0; i <= size - ANKI_SORTING.length; i++) {
            if (buffer[i] == 'C') {
                int same = 1;
                while (same < ANKI_SORTING.length && buffer[i + same] == ANKI_SORTING[same]) {
                    same++;
                }
                if (same == ANKI_SORTING.length) {
                    System.arraycopy(PLAIN_SORTING, 0, buffer, i, same);
                }
            }
        }
    }

    private record Place(long deck, long position) {
    }

    private record Placed(Item item, long position) {
    }

    static List<Item> readDatabase(File file) throws JSONException {
        try (SQLiteDatabase database = SQLiteDatabase.openDatabase(file.getPath(), null,
                SQLiteDatabase.OPEN_READONLY | SQLiteDatabase.NO_LOCALIZED_COLLATORS)) {
            final Map<Long, AnkiNotes> kinds = new HashMap<>();
            for (Map.Entry<Long, List<String>> fields : fieldNames(database).entrySet()) {
                final AnkiNotes notes = AnkiNotes.ofFields(fields.getValue());
                if (notes != null) {
                    kinds.put(fields.getKey(), notes);
                }
            }
            final Map<Long, String> decks = deckNames(database);
            final Map<Long, Place> places = new HashMap<>();
            try (Cursor cursor = database.rawQuery("SELECT nid, did, due FROM cards WHERE ord = 0", null)) {
                while (cursor.moveToNext()) {
                    places.put(cursor.getLong(0), new Place(cursor.getLong(1), cursor.getLong(2)));
                }
            }
            final List<Placed> found = new ArrayList<>();
            for (Map.Entry<Long, AnkiNotes> kind : kinds.entrySet()) {
                try (Cursor cursor = database.rawQuery("SELECT id, tags, flds FROM notes WHERE mid = ?",
                        new String[]{kind.getKey().toString()})) {
                    while (cursor.moveToNext()) {
                        final Place place = places.get(cursor.getLong(0));
                        final String deck = place == null ? "" : decks.getOrDefault(place.deck(), "");
                        final Item item = kind.getValue().toItem(
                                cursor.getString(2).split(String.valueOf(FIELD_SEPARATOR), -1),
                                cursor.getString(1), deck);
                        if (item != null) {
                            found.add(new Placed(item, place == null ? Long.MAX_VALUE : place.position()));
                        }
                    }
                }
            }
            // In the order the deck teaches them.
            found.sort(Comparator.comparingLong(Placed::position));
            final List<Item> items = new ArrayList<>(found.size());
            for (Placed placed : found) {
                items.add(placed.item());
            }
            return items;
        }
    }

    /** The names of the fields of each kind of note. Older decks have them as JSON. */
    private static Map<Long, List<String>> fieldNames(SQLiteDatabase database) throws JSONException {
        final Map<Long, List<String>> names = new HashMap<>();
        final String json = collectionJson(database, "models");
        if (!json.isEmpty()) {
            final JSONObject models = new JSONObject(json);
            for (Iterator<String> ids = models.keys(); ids.hasNext(); ) {
                final String id = ids.next();
                final JSONArray fields = models.getJSONObject(id).getJSONArray("flds");
                final List<String> found = new ArrayList<>();
                for (int i = 0; i < fields.length(); i++) {
                    found.add(fields.getJSONObject(i).getString("name"));
                }
                names.put(Long.parseLong(id), found);
            }
            return names;
        }
        try (Cursor cursor = database.rawQuery("SELECT ntid, name FROM fields ORDER BY ntid, ord", null)) {
            while (cursor.moveToNext()) {
                names.computeIfAbsent(cursor.getLong(0), id -> new ArrayList<>()).add(cursor.getString(1));
            }
        }
        return names;
    }

    private static Map<Long, String> deckNames(SQLiteDatabase database) throws JSONException {
        final Map<Long, String> names = new HashMap<>();
        final String json = collectionJson(database, "decks");
        if (!json.isEmpty()) {
            final JSONObject decks = new JSONObject(json);
            for (Iterator<String> ids = decks.keys(); ids.hasNext(); ) {
                final String id = ids.next();
                names.put(Long.parseLong(id), decks.getJSONObject(id).optString("name"));
            }
            return names;
        }
        try (Cursor cursor = database.rawQuery("SELECT id, name FROM decks", null)) {
            while (cursor.moveToNext()) {
                names.put(cursor.getLong(0), cursor.getString(1));
            }
        }
        return names;
    }

    private static String collectionJson(SQLiteDatabase database, String column) {
        try (Cursor cursor = database.rawQuery("SELECT " + column + " FROM col", null)) {
            final String json = cursor.moveToFirst() ? cursor.getString(0) : "";
            return json != null && json.length() > 2 ? json : "";
        }
    }
}
