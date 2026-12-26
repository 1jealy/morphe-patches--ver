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

    /**
     * @param step How far it is in {@link ReviewSchedule}.
     * @param due  The day of the next review, counted from 1970, or {@link #NEVER}.
     */
    record State(int step, long due) {
        boolean mastered() {
            return due == NEVER || step >= ReviewSchedule.LEARNED_STEP;
        }

        boolean isDue(long today) {
            return due != NEVER && due <= today;
        }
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

    private static void save() {
        final StringBuilder out = new StringBuilder(32 + states.size() * 16);
        out.append(day.day()).append('\t').append(day.started()).append('\t').append(day.reviewed())
                .append('\t').append(level);
        for (Map.Entry<String, State> entry : states.entrySet()) {
            out.append('\n').append(entry.getKey()).append('\t').append(entry.getValue().step())
                    .append('\t').append(entry.getValue().due());
        }
        read = out.toString();
        Settings.LYRICS_COURSE_PROGRESS.save(read);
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
                    states.put(cells[0], new State(Math.max(0, Math.min(Integer.parseInt(cells[1]),
                            ReviewSchedule.LAST_STEP)), Long.parseLong(cells[2])));
                }
            } catch (NumberFormatException ex) {
                // The other lines are still good.
            }
        }
    }
}
