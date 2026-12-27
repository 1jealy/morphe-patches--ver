/*
 * Copyright 2026 Morphe.
 * https://github.com/MorpheApp/morphe-patches
 *
 * Modified version: adds Japanese study tools to the lyrics. Not part of the original Morphe patches.
 *
 * See the included NOTICE file for GPLv3 Section 7 terms that apply to this code.
 */

package app.morphe.extension.music.patches.lyrics.study;

import androidx.annotation.Nullable;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import app.morphe.extension.music.patches.lyrics.study.JapaneseDictionary.Entry;
import app.morphe.extension.music.patches.lyrics.study.KanjiDictionary.Kanji;
import app.morphe.extension.music.patches.lyrics.study.VocabularyStore.Kind;

/** What there is to learn for each JLPT level, in the order it is taught: words first, then kanji. */
public final class CourseItems {

    public static final int EASIEST = 5;
    public static final int HARDEST = 1;

    /**
     * @param key            The key of the word in the dictionary if it is there, so that a word of a
     *                       deck is found in a song. For a kanji the character.
     * @param form           How the word is written.
     * @param level          From 5 to 1.
     * @param example        A sentence with the word, empty if there is none.
     */
    public record Item(Kind kind, String key, String form, String reading, String meaning, int level,
                       String example, String exampleMeaning) {

        /** Tells it from every other item in {@link CourseProgress}. */
        public String id() {
            return idOf(kind, key);
        }
    }

    private final Map<String, Item> byId = new HashMap<>();
    private final Map<Integer, List<Item>> words = new HashMap<>();
    private final Map<Integer, List<Item>> kanji = new HashMap<>();
    /** Whether the words are from a deck of the user. */
    private final boolean fromDeck;

    CourseItems(List<Item> items, boolean fromDeck) {
        this.fromDeck = fromDeck;
        for (int level = EASIEST; level >= HARDEST; level--) {
            words.put(level, new ArrayList<>());
            kanji.put(level, new ArrayList<>());
        }
        for (Item item : items) {
            if (byId.putIfAbsent(item.id(), item) == null) {
                (item.kind() == Kind.KANJI ? kanji : words).get(item.level()).add(item);
            }
        }
    }

    public static String idOf(Kind kind, String key) {
        return (kind == Kind.KANJI ? "k" : "w") + key;
    }

    public boolean fromDeck() {
        return fromDeck;
    }

    @Nullable
    public Item find(String id) {
        return byId.get(id);
    }

    public List<Item> words(int level) {
        return words.get(level);
    }

    public List<Item> kanji(int level) {
        return kanji.get(level);
    }

    /** The words of the app. */
    static List<Item> builtInWords(StudyLevels levels, JapaneseDictionary dictionary, boolean[] skippedLevels) {
        final List<long[]> places = new ArrayList<>();
        for (int level = EASIEST; level >= HARDEST; level--) {
            if (!skippedLevels[level]) {
                for (int number : levels.words(level)) {
                    places.add(new long[]{number, places.size(), level});
                }
            }
        }
        final Item[] items = new Item[places.size()];
        // Neighbours are in the same compressed block, so they are read in the order of the dictionary.
        places.sort(Comparator.comparingLong(place -> place[0]));
        for (long[] place : places) {
            final Entry entry = dictionary.entry((int) place[0]);
            final String reading = entry.readings().get(0);
            items[(int) place[1]] = new Item(Kind.WORD, entry.key(),
                    entry.usuallyKana() || entry.spellings().isEmpty() ? reading : entry.spellings().get(0),
                    reading, entry.brief(), (int) place[2], entry.example(), entry.exampleMeaning());
        }
        return Arrays.asList(items);
    }

    /** Kanji are always those of the app, as decks mostly leave them out. */
    static List<Item> kanji(StudyLevels levels, KanjiDictionary dictionary) {
        final List<Item> items = new ArrayList<>();
        for (int level = EASIEST; level >= HARDEST; level--) {
            for (String character : KanjiDictionary.charactersOf(levels.kanji(level))) {
                final Kanji found = dictionary.find(character);
                if (found != null) {
                    items.add(new Item(Kind.KANJI, character, character, readings(found), found.meaning(),
                            level, exampleWords(found), ""));
                }
            }
        }
        return items;
    }

    private static String exampleWords(Kanji kanji) {
        final List<String> shown = new ArrayList<>();
        for (List<KanjiDictionary.Reading> readings : List.of(kanji.on(), kanji.kun())) {
            if (!readings.isEmpty() && !readings.get(0).words().isEmpty()) {
                shown.add(readings.get(0).words());
            }
        }
        return String.join(" / ", shown);
    }

    private static String readings(Kanji kanji) {
        final List<String> shown = new ArrayList<>();
        // The first ones are the most common. A card with all of them is too much to remember.
        for (List<KanjiDictionary.Reading> readings : List.of(kanji.on(), kanji.kun())) {
            for (int i = 0; i < Math.min(2, readings.size()); i++) {
                shown.add(readings.get(i).kana());
            }
        }
        return String.join(" · ", shown);
    }

    /**
     * Finds the key a word has in songs. Two words of a deck can be one word of the dictionary, in
     * which case the second one gets a key of its own.
     */
    static List<Item> withDictionaryKeys(List<Item> deck, @Nullable JapaneseDictionary dictionary) {
        final List<Item> items = new ArrayList<>(deck.size());
        final Set<String> used = new LinkedHashSet<>();
        for (Item item : deck) {
            final Entry entry = dictionary == null ? null : dictionary.findRead(item.form(), item.reading());
            String key = entry == null ? item.form() : entry.key();
            if (!used.add(key)) {
                key = item.form() + "/" + item.reading();
                if (!used.add(key)) {
                    continue;
                }
            }
            final int level = item.level() != 0 ? item.level() : entry == null ? 0 : entry.level();
            if (level != 0) {
                items.add(new Item(item.kind(), key, item.form(),
                        item.reading().isEmpty() && entry != null ? entry.readings().get(0) : item.reading(),
                        item.meaning(), level, item.example(), item.exampleMeaning()));
            }
        }
        return items;
    }

    /** One word in each line. Replaces the file only once all of it is written. */
    static void write(File file, List<Item> items) throws IOException {
        final File part = new File(file.getPath() + ".part");
        try (BufferedWriter out = new BufferedWriter(new OutputStreamWriter(
                new FileOutputStream(part), StandardCharsets.UTF_8))) {
            for (Item item : items) {
                out.write(String.join("\t", Integer.toString(item.level()), cell(item.key()), cell(item.form()),
                        cell(item.reading()), cell(item.meaning()), cell(item.example()),
                        cell(item.exampleMeaning())));
                out.write('\n');
            }
        }
        if (!part.renameTo(file)) {
            part.delete();
            throw new IOException("Could not store the words of the deck");
        }
    }

    static List<Item> read(File file) throws IOException {
        final List<Item> items = new ArrayList<>();
        try (BufferedReader in = new BufferedReader(new InputStreamReader(
                new FileInputStream(file), StandardCharsets.UTF_8))) {
            String line;
            while ((line = in.readLine()) != null) {
                final String[] cells = line.split("\t", -1);
                if (cells.length == 7 && cells[0].length() == 1 && cells[0].charAt(0) >= '1'
                        && cells[0].charAt(0) <= '5') {
                    items.add(new Item(Kind.WORD, cells[1], cells[2], cells[3], cells[4],
                            cells[0].charAt(0) - '0', cells[5], cells[6]));
                }
            }
        }
        return items;
    }

    private static String cell(String text) {
        return text.replaceAll("\\s+", " ").trim();
    }
}
