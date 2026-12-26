/*
 * Copyright 2026 Morphe.
 * https://github.com/MorpheApp/morphe-patches
 *
 * Modified version: adds Japanese study tools to the lyrics. Not part of the original Morphe patches.
 *
 * See the included NOTICE file for GPLv3 Section 7 terms that apply to this code.
 */

package app.morphe.extension.music.patches.lyrics.study;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.TimeZone;

import app.morphe.extension.music.patches.lyrics.study.VocabularyStore.SavedWord;

/** Asks for a word again shortly before it would be forgotten: each time later, as long as it is known. */
public final class ReviewSchedule {

    public enum Answer {
        FORGOT, UNSURE, KNEW
    }

    /** The days until the next review for each step. */
    private static final int[] DAYS = {0, 1, 3, 7, 14, 30, 60, 120};
    static final int LAST_STEP = DAYS.length - 1;
    /** A word that is remembered for a month is known. */
    static final int LEARNED_STEP = 5;
    /** More than this in one go is tiring rather than useful. */
    private static final int MAX_IN_SESSION = 30;
    /** How many other words come before one that was forgotten. */
    private static final int WORDS_BETWEEN = 4;

    private ReviewSchedule() {
    }

    /** The day it is where the user is, counted from 1970. */
    public static long today() {
        final long now = System.currentTimeMillis();
        return Math.floorDiv(now + TimeZone.getDefault().getOffset(now), 24 * 60 * 60 * 1000L);
    }

    public static boolean isDue(SavedWord word, long today) {
        return word.due() <= today;
    }

    /** 0 if the word comes up again in the same sitting. */
    public static long daysUntilNext(SavedWord word, Answer answer) {
        return answer(word, answer, 0).due();
    }

    static int days(int step) {
        return DAYS[step];
    }

    static SavedWord answer(SavedWord word, Answer answer, long today) {
        return switch (answer) {
            case FORGOT -> word.reviewed(0, today, word.lapses() + 1);
            case UNSURE -> {
                final int step = Math.max(1, word.step());
                yield word.reviewed(step, today + Math.max(1, DAYS[step] / 2), word.lapses());
            }
            case KNEW -> {
                final int step = Math.min(word.step() + 1, LAST_STEP);
                yield word.reviewed(step, today + DAYS[step], word.lapses());
            }
        };
    }

    /** The words of one sitting. Each answer is saved at once, so it can be left at any time. */
    public static final class Session {

        private record History(SavedWord before, List<SavedWord> queueSnapshot, int doneBefore) {
        }

        private final List<SavedWord> queue;
        private final java.util.Deque<History> history = new java.util.ArrayDeque<>();
        private final long today;
        private final int size;
        private int done;

        /** @param dueOnly False to also go through words whose day has not come. */
        public Session(List<SavedWord> words, boolean dueOnly, long today) {
            this.today = today;
            queue = new ArrayList<>(words);
            if (dueOnly) {
                queue.removeIf(word -> !isDue(word, today));
            }
            // Words that wait the longest are the closest to be forgotten. New ones come last.
            queue.sort(Comparator.comparingLong(word -> word.due() == 0 ? Long.MAX_VALUE : word.due()));
            if (queue.size() > MAX_IN_SESSION) {
                queue.subList(MAX_IN_SESSION, queue.size()).clear();
            }
            size = queue.size();
        }

        public boolean isFinished() {
            return queue.isEmpty();
        }

        public SavedWord current() {
            return queue.get(0);
        }

        public int done() {
            return done;
        }

        public int size() {
            return size;
        }

        public boolean canUndo() {
            return !history.isEmpty();
        }

        public void answer(Answer answer) {
            final SavedWord word = queue.get(0);
            history.push(new History(word, List.copyOf(queue), done));
            queue.remove(0);
            final SavedWord next = ReviewSchedule.answer(word, answer, today);
            VocabularyStore.update(next);
            if (answer == Answer.FORGOT) {
                queue.add(Math.min(WORDS_BETWEEN, queue.size()), next);
            } else {
                done++;
            }
        }

        /** Reverts the previous answer, restoring both the review queue and the stored word state. */
        public boolean undo() {
            if (history.isEmpty()) {
                return false;
            }
            final History last = history.pop();
            VocabularyStore.update(last.before());
            queue.clear();
            queue.addAll(last.queueSnapshot());
            done = last.doneBefore();
            return true;
        }

        /** Leaves a word out that was removed from the vocabulary or marked as known. */
        public void dropCurrent() {
            queue.remove(0);
            done++;
        }
    }
}
