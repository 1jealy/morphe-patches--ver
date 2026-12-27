/*
 * Copyright 2026 Morphe.
 * https://github.com/MorpheApp/morphe-patches
 *
 * Modified version: adds Japanese study tools to the lyrics. Not part of the original Morphe patches.
 *
 * See the included NOTICE file for GPLv3 Section 7 terms that apply to this code.
 */

package app.morphe.extension.music.patches.lyrics.study;

/**
 * How well a card is remembered, after version 6 of FSRS, the free spaced repetition scheduler that
 * Anki also offers. Written from its published formulas and default parameters:
 * https://github.com/open-spaced-repetition/awesome-fsrs/wiki/The-Algorithm
 *
 * @param stability  The days after which the card is still remembered with a chance of 90 percent.
 * @param difficulty From 1 to 10. The harder the card, the slower its stability grows.
 */
record Memory(double stability, double difficulty) {

    private static final double[] W = {
            0.212, 1.2931, 2.3065, 8.2956, 6.4133, 0.8334, 3.0194, 0.001, 1.8722, 0.1666, 0.796,
            1.4835, 0.0614, 0.2629, 1.6483, 0.6014, 1.8729, 0.5425, 0.0912, 0.0658, 0.1542
    };
    private static final double FACTOR = Math.pow(0.9, -1 / W[20]) - 1;
    private static final double MIN_STABILITY = 0.001;
    /** Even what is known by heart is asked for once a year. */
    private static final int MAX_DAYS = 365;

    /** Two of the four grades of FSRS are enough for a card that is answered while listening. */
    private static final int AGAIN = 1;
    private static final int GOOD = 3;
    private static final int EASY = 4;

    private static int grade(boolean knew) {
        return knew ? GOOD : AGAIN;
    }

    static Memory first(boolean knew) {
        final int grade = grade(knew);
        return new Memory(W[grade - 1], clampDifficulty(firstDifficulty(grade)));
    }

    private static double firstDifficulty(int grade) {
        return W[4] - Math.exp(W[5] * (grade - 1)) + 1;
    }

    private static double clampDifficulty(double difficulty) {
        return Math.max(1, Math.min(10, difficulty));
    }

    /** The chance that it is still remembered after this many days. */
    double chance(long days) {
        return Math.pow(1 + FACTOR * Math.max(0, days) / stability, -W[20]);
    }

    /** @param days The days since the last answer. 0 on the same day. */
    Memory after(boolean knew, long days) {
        final int grade = grade(knew);
        final double next = days <= 0 ? sameDay(grade) : knew ? remembered(chance(days)) : forgotten(chance(days));
        final double change = -W[6] * (grade - GOOD) * (10 - difficulty) / 9;
        return new Memory(Math.max(MIN_STABILITY, next),
                clampDifficulty(W[7] * firstDifficulty(EASY) + (1 - W[7]) * (difficulty + change)));
    }

    private double sameDay(int grade) {
        final double growth = Math.exp(W[17] * (grade - GOOD + W[18])) * Math.pow(stability, -W[19]);
        return stability * (grade == AGAIN ? growth : Math.max(1, growth));
    }

    /** The less likely it was to be remembered, the more it proves. */
    private double remembered(double chance) {
        return stability * (1 + Math.exp(W[8]) * (11 - difficulty) * Math.pow(stability, -W[9])
                * (Math.exp((1 - chance) * W[10]) - 1));
    }

    private double forgotten(double chance) {
        return Math.min(W[11] * Math.pow(difficulty, -W[12]) * (Math.pow(stability + 1, W[13]) - 1)
                * Math.exp((1 - chance) * W[14]), stability / Math.exp(W[17] * W[18]));
    }

    /** The days until the chance is down to 90 percent. */
    int days() {
        return (int) Math.max(1, Math.min(MAX_DAYS, Math.rint(stability)));
    }
}
