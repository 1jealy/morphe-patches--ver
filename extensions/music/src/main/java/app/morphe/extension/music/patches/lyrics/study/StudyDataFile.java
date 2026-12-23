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

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.zip.DataFormatException;
import java.util.zip.Inflater;

/**
 * A data file of the study screen. It stays compressed in memory, and only the blocks that are
 * asked for are unpacked. docs/japanese-study-data/build.py writes these files.
 */
final class StudyDataFile {

    private static final String KEYED = "MJS1";
    private static final String NUMBERED = "MJE1";
    /** Going through a song asks for words all over the alphabet, so the short index stays unpacked. */
    private static final int UNPACKED_KEYED_BLOCKS = 40;
    private static final int UNPACKED_NUMBERED_BLOCKS = 40;

    private final byte[] data;
    private final int linesInBlock;
    /** Null if the records are found by their number. */
    @Nullable
    private final String[] firstKeys;
    private final int[] starts;
    private final Map<Integer, byte[]> unpacked = new LinkedHashMap<>(8, .75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<Integer, byte[]> eldest) {
            return size() > (firstKeys == null ? UNPACKED_NUMBERED_BLOCKS : UNPACKED_KEYED_BLOCKS);
        }
    };

    StudyDataFile(byte[] data) throws IOException {
        this.data = data;
        final String format = data.length < 12 ? "" : new String(data, 0, 4, StandardCharsets.US_ASCII);
        final int blocks = data.length < 12 ? 0 : integer(4);
        starts = new int[blocks + 1];
        if (KEYED.equals(format)) {
            linesInBlock = 0;
            firstKeys = new String[blocks];
            starts[0] = 12 + integer(8);
            int at = 12;
            for (int i = 0; i < blocks; i++) {
                final int length = (data[at] & 0xFF) << 8 | data[at + 1] & 0xFF;
                starts[i + 1] = starts[i] + integer(at + 2);
                firstKeys[i] = new String(data, at + 10, length, StandardCharsets.UTF_8);
                at += 10 + length;
            }
        } else if (NUMBERED.equals(format)) {
            linesInBlock = integer(8);
            firstKeys = null;
            starts[0] = 12 + 4 * blocks;
            for (int i = 0; i < blocks; i++) {
                starts[i + 1] = starts[i] + integer(12 + 4 * i);
            }
        } else {
            throw new IOException("Not a study data file");
        }
        if (starts[blocks] != data.length) {
            throw new IOException("The study data file is cut short");
        }
    }

    private int integer(int at) {
        return (data[at] & 0xFF) << 24 | (data[at + 1] & 0xFF) << 16 | (data[at + 2] & 0xFF) << 8 | data[at + 3] & 0xFF;
    }

    /** The record of a key, or null if there is none. */
    @Nullable
    byte[] find(String key) {
        if (firstKeys == null) {
            throw new IllegalStateException("Records have no keys");
        }
        final int found = Arrays.binarySearch(firstKeys, key);
        final int index = found >= 0 ? found : -found - 2;
        if (index < 0) {
            return null;
        }
        final byte[] block = block(index);
        final byte[] wanted = key.getBytes(StandardCharsets.UTF_8);
        final int[] at = {0};
        while (at[0] < block.length) {
            final int keyLength = varint(block, at);
            final int length = varint(block, at);
            final int value = at[0] + keyLength;
            if (keyLength == wanted.length && startsWith(block, at[0], wanted)) {
                return Arrays.copyOfRange(block, value, value + length);
            }
            at[0] = value + length;
        }
        return null;
    }

    /** The line with a number, counted from 0. */
    String line(int number) {
        final byte[] block = block(number / linesInBlock);
        int start = 0;
        for (int skip = number % linesInBlock; skip > 0; skip--) {
            while (block[start++] != '\n') {
                // On to the next line.
            }
        }
        int end = start;
        while (end < block.length && block[end] != '\n') {
            end++;
        }
        return new String(block, start, end - start, StandardCharsets.UTF_8);
    }

    private static boolean startsWith(byte[] block, int at, byte[] wanted) {
        for (int i = 0; i < wanted.length; i++) {
            if (block[at + i] != wanted[i]) {
                return false;
            }
        }
        return true;
    }

    private static int varint(byte[] block, int[] at) {
        int value = 0;
        for (int shift = 0; ; shift += 7) {
            final int next = block[at[0]++];
            value |= (next & 0x7F) << shift;
            if (next >= 0) {
                return value;
            }
        }
    }

    private synchronized byte[] block(int index) {
        byte[] block = unpacked.get(index);
        if (block == null) {
            block = unpack(starts[index], starts[index + 1] - starts[index]);
            unpacked.put(index, block);
        }
        return block;
    }

    private byte[] unpack(int start, int length) {
        final Inflater inflater = new Inflater();
        try {
            inflater.setInput(data, start, length);
            byte[] out = new byte[length * 4];
            int size = 0;
            while (!inflater.finished()) {
                final int count = inflater.inflate(out, size, out.length - size);
                size += count;
                if (count == 0 && !inflater.finished()) {
                    if (size < out.length) {
                        throw new IllegalStateException("The study data is damaged");
                    }
                    out = Arrays.copyOf(out, out.length * 2);
                }
            }
            return Arrays.copyOf(out, size);
        } catch (DataFormatException ex) {
            throw new IllegalStateException("The study data is damaged", ex);
        } finally {
            inflater.end();
        }
    }
}
