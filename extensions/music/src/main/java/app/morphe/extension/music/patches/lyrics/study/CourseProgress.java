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
import androidx.annotation.Nullable;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;

import app.morphe.extension.music.settings.Settings;

/**
 * How far each word and kanji of the course is. Kept in a setting, so a settings export includes it.
 * Calls nothing that waits for another lock.
 */
final class CourseProgress {

    /** Never asked for again, as the user knew it before the course. */
    static final long NEVER = -1;

    /** Forgotten so often that it waits until the user asks for it. */
    static final long RESTING = -2;
    /** Mastered once it is remembered for three weeks, which Anki calls a mature card. */
    static final double MASTERED_DAYS = 21;
    /** Neither easy nor hard, for cards whose answers were stored before the difficulty was. */
    private static final double UNKNOWN_DIFFICULTY = 5;

    /**
     * @param memory Null until the first answer.
     * @param last   The day of the last answer, counted from 1970.
     * @param due    The day of the next review, {@link #NEVER} or {@link #RESTING}.
     * @param lapses How often it was forgotten on a later day than it was learned.
     */
    record State(@Nullable Memory memory, long last, long due, int lapses) {

        /** A card that was not asked for yet. */
        static State waiting(long due) {
            return new State(null, 0, due, 0);
        }

        /** What was stored before the memory was, when all cards went through the same steps. */
        static State ofStep(int step, long due) {
            final int days = ReviewSchedule.days(Math.max(0, Math.min(step, ReviewSchedule.LAST_STEP)));
            return days == 0 || due == NEVER ? waiting(due)
                    : new State(new Memory(days, UNKNOWN_DIFFICULTY), due - days, due, 0);
        }

        boolean mastered() {
            return due == NEVER || due != RESTING && memory != null && memory.stability() >= MASTERED_DAYS;
        }

        boolean isDue(long today) {
            return due >= 0 && due <= today;
        }
    }

    /** Everything one answer can change. */
    record Snapshot(Map<String, State> states, Day day, int level) {
    }

    /**
     * @param started  How many new cards were answered on this day.
     * @param reviewed How many cards of earlier days were.
     */
    record Day(long day, int started, int reviewed) {
    }

    private static String read = "";
    private static Map<String, State> states = new LinkedHashMap<>();
    private static Day day = new Day(0, 0, 0);
    private static int level = CourseItems.EASIEST;

    private CourseProgress() {
    }

    @Nullable
    static synchronized State find(String id) {
        load();
        return states.get(id);
    }

    static boolean isMastered(String id) {
        final State state = find(id);
        return state != null && state.mastered();
    }

    static synchronized Map<String, State> all() {
        load();
        return new HashMap<>(states);
    }

    static synchronized Day day(long today) {
        load();
        return day.day() == today ? day : new Day(today, 0, 0);
    }

    /** Whether any card was answered so far. */
    static synchronized boolean isStarted() {
        load();
        return !states.isEmpty();
    }

    /** Also true if all the user said is that the words were known before. */
    static synchronized boolean answeredOn(long today) {
        load();
        return day.day() == today;
    }

    /** The level that was reached. It does not go down when a word is forgotten. */
    static synchronized int level() {
        load();
        return level;
    }

    static synchronized void saveLevel(int reached) {
        load();
        if (level != reached) {
            level = reached;
            save();
        }
    }

    /** Stores everything one answer changes at once. */
    static synchronized void save(Map<String, State> changed, Day newDay) {
        load();
        states.putAll(changed);
        day = newDay;
        save();
    }

    static synchronized void put(String id, State state) {
        load();
        states.put(id, state);
        save();
    }

    static synchronized Snapshot snapshot() {
        return new Snapshot(all(), day, level);
    }

    /** Takes back what changed since. */
    static synchronized void restore(Snapshot before) {
        load();
        states = new LinkedHashMap<>(before.states());
        day = before.day();
        level = before.level();
        save();
    }

    private static void save() {
        final StringBuilder out = new StringBuilder(32 + states.size() * 16);
        out.append(day.day()).append('\t').append(day.started()).append('\t').append(day.reviewed())
                .append('\t').append(level);
        for (Map.Entry<String, State> entry : states.entrySet()) {
            final State state = entry.getValue();
            final Memory memory = state.memory();
            out.append('\n').append(entry.getKey())
                    .append('\t').append(memory == null ? 0 : rounded(memory.stability()))
                    .append('\t').append(memory == null ? 0 : rounded(memory.difficulty()))
                    .append('\t').append(state.last()).append('\t').append(state.due())
                    .append('\t').append(state.lapses());
        }
        read = out.toString();
        Settings.LYRICS_COURSE_PROGRESS.save(read);
    }

    private static double rounded(double value) {
        return Math.rint(value * 1000) / 1000;
    }

    /** Also notices when an import of settings replaced the progress. */
    private static void load() {
        final String stored = Settings.LYRICS_COURSE_PROGRESS.get();
        if (stored.equals(read)) {
            return;
        }
        read = stored;
        states = new LinkedHashMap<>();
        day = new Day(0, 0, 0);
        level = CourseItems.EASIEST;
        for (String line : stored.split("\n")) {
            final String[] cells = line.split("\t");
            try {
                if (cells.length == 4) {
                    day = new Day(Long.parseLong(cells[0]), Integer.parseInt(cells[1]), Integer.parseInt(cells[2]));
                    level = Math.max(CourseItems.HARDEST,
                            Math.min(CourseItems.EASIEST, Integer.parseInt(cells[3])));
                } else if (cells.length == 3) {
                    states.put(cells[0], State.ofStep(Integer.parseInt(cells[1]), Long.parseLong(cells[2])));
                } else if (cells.length == 6) {
                    final double stability = Double.parseDouble(cells[1]);
                    final double difficulty = Double.parseDouble(cells[2]);
                    states.put(cells[0], new State(stability > 0 ? new Memory(stability, difficulty) : null,
                            Long.parseLong(cells[3]), Long.parseLong(cells[4]), Integer.parseInt(cells[5])));
                }
            } catch (NumberFormatException ex) {
                // The other lines are still good.
            }
        }
    }
}
