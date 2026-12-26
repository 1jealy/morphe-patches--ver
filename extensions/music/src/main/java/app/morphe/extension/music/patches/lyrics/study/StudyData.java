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

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.lang.ref.SoftReference;

import app.morphe.extension.shared.Logger;
import app.morphe.extension.shared.Utils;

/** Opens the dictionaries that the patch puts in the app. They work offline and use no mobile data. */
public final class StudyData {

    /** Where the patch puts the files. */
    private static final String ASSETS = "morphe/japanese/";

    interface Source {
        InputStream open(String name) throws IOException;
    }

    static volatile Source source = name -> Utils.getContext().getAssets().open(ASSETS + name);

    /** Given up again when the app runs low on memory. */
    private static SoftReference<JapaneseDictionary> words = new SoftReference<>(null);
    private static SoftReference<KanjiDictionary> kanji = new SoftReference<>(null);

    private StudyData() {
    }

    /** Reads from storage the first time. Null if the files are missing. */
    @Nullable
    public static synchronized JapaneseDictionary words() {
        JapaneseDictionary dictionary = words.get();
        if (dictionary == null) {
            try {
                dictionary = new JapaneseDictionary(read("words.bin"), read("entries.bin"));
                words = new SoftReference<>(dictionary);
            } catch (IOException ex) {
                Logger.printException(() -> "Could not open the word dictionary", ex);
            }
        }
        return dictionary;
    }

    @Nullable
    public static synchronized KanjiDictionary kanji() {
        KanjiDictionary dictionary = kanji.get();
        if (dictionary == null) {
            try {
                dictionary = new KanjiDictionary(read("kanji.bin"), read("strokes.bin"));
                kanji = new SoftReference<>(dictionary);
            } catch (IOException ex) {
                Logger.printException(() -> "Could not open the kanji dictionary", ex);
            }
        }
        return dictionary;
    }

    /** Only needed once to put the course together, so it is not kept. */
    static StudyLevels levels() throws IOException {
        return new StudyLevels(readBytes("levels.bin"));
    }

    private static StudyDataFile read(String name) throws IOException {
        return new StudyDataFile(readBytes(name));
    }

    private static byte[] readBytes(String name) throws IOException {
        try (InputStream in = source.open(name)) {
            final ByteArrayOutputStream out = new ByteArrayOutputStream(Math.max(in.available(), 8192));
            final byte[] buffer = new byte[16 * 1024];
            int count;
            while ((count = in.read(buffer)) != -1) {
                out.write(buffer, 0, count);
            }
            return out.toByteArray();
        }
    }
}
