/*
 * Copyright 2026 Morphe.
 * https://github.com/MorpheApp/morphe-patches
 *
 * Modified version: tests of the Hangul readings and study tools. Not part of the original Morphe patches.
 *
 * See the included NOTICE file for GPLv3 Section 7 terms that apply to this code.
 */

package app.morphe.extension.music.patches.lyrics.study;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Before;
import org.junit.BeforeClass;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

import app.morphe.extension.music.patches.lyrics.LyricsTestEnv;
import app.morphe.extension.music.patches.lyrics.study.KnownWords.State;
import app.morphe.extension.music.patches.lyrics.study.ReviewSchedule.Answer;
import app.morphe.extension.music.patches.lyrics.study.ReviewSchedule.Session;
import app.morphe.extension.music.patches.lyrics.study.VocabularyStore.Kind;
import app.morphe.extension.music.patches.lyrics.study.VocabularyStore.SavedWord;
import app.morphe.extension.music.settings.Settings;

public class ReviewScheduleTest {

    private static final long TODAY = 20_000;

    @BeforeClass
    public static void setUpEnv() {
        LyricsTestEnv.bootstrap();
    }

    @Before
    public void clear() {
        Settings.LYRICS_VOCABULARY.save("");
        Settings.LYRICS_KNOWN_WORDS.save("");
        Settings.LYRICS_STUDY_LEVEL.save("0");
    }

    private static SavedWord word(String word) {
        return new SavedWord(word, "", "", "");
    }

    @Test
    public void knownWordsComeBackLaterEachTime() {
        SavedWord word = word("夢");
        long today = TODAY;
        final List<Long> waits = new ArrayList<>();
        for (int i = 0; i < 9; i++) {
            assertTrue(ReviewSchedule.isDue(word, today));
            word = ReviewSchedule.answer(word, Answer.KNEW, today);
            waits.add(word.due() - today);
            assertFalse(ReviewSchedule.isDue(word, today));
            assertEquals(i >= 4, word.learned());
            today = word.due();
        }
        assertEquals(List.of(1L, 3L, 7L, 14L, 30L, 60L, 120L, 120L, 120L), waits);
    }

    @Test
    public void forgottenWordsStartAgain() {
        final SavedWord known = ReviewSchedule.answer(ReviewSchedule.answer(word("夢"), Answer.KNEW, TODAY), Answer.KNEW, TODAY + 1);
        final SavedWord unsure = ReviewSchedule.answer(known, Answer.UNSURE, TODAY + 4);
        assertEquals(known.step(), unsure.step());
        assertEquals(TODAY + 5, unsure.due());
        final SavedWord forgotten = ReviewSchedule.answer(known, Answer.FORGOT, TODAY + 4);
        assertEquals(0, forgotten.step());
        assertEquals(1, forgotten.lapses());
        assertTrue(ReviewSchedule.isDue(forgotten, TODAY + 4));
        assertEquals(0, ReviewSchedule.daysUntilNext(known, Answer.FORGOT));
        assertEquals(1, ReviewSchedule.daysUntilNext(word("夢"), Answer.UNSURE));
        assertEquals(1, ReviewSchedule.daysUntilNext(word("夢"), Answer.KNEW));
    }

    @Test
    public void forgottenWordsAreAskedAgainInTheSameSitting() {
        VocabularyStore.addAll(List.of(word("一"), word("二"), word("三")));
        final Session session = new Session(VocabularyStore.words(), true, TODAY);
        final String first = session.current().word();
        session.answer(Answer.FORGOT);
        assertFalse(first.equals(session.current().word()));
        int answers = 1;
        while (!session.isFinished()) {
            session.answer(Answer.KNEW);
            answers++;
        }
        assertEquals(4, answers);
        assertEquals(3, session.done());
        assertEquals(1, VocabularyStore.find(Kind.WORD, first).lapses());
        // Everything was answered, so nothing is left for today.
        assertTrue(new Session(VocabularyStore.words(), true, TODAY).isFinished());
        assertEquals(3, new Session(VocabularyStore.words(), false, TODAY).size());
        assertEquals(3, new Session(VocabularyStore.words(), true, TODAY + 1).size());
    }

    @Test
    public void lastWordCanBeForgottenAndRemoved() {
        VocabularyStore.add(word("一"));
        final Session session = new Session(VocabularyStore.words(), true, TODAY);
        session.answer(Answer.FORGOT);
        assertEquals("一", session.current().word());
        VocabularyStore.remove("一");
        session.answer(Answer.KNEW);
        assertTrue(session.isFinished());
        assertTrue(VocabularyStore.words().isEmpty());
    }

    @Test
    public void savedWordsKeepEverything() {
        final SavedWord kanji = new SavedWord(Kind.KANJI, "夢", "夢", "ム, ゆめ", "꿈 몽", "Song", "夢を見る", 3, TODAY, 2);
        final SavedWord word = new SavedWord(Kind.WORD, "儚い", "はかない", "はかない", "덧없다", "Song", "", 0, 0, 0);
        VocabularyStore.addAll(List.of(kanji, word));
        assertEquals(List.of(word, kanji), VocabularyStore.parse(Settings.LYRICS_VOCABULARY.get()));
        // A kanji and a word that look the same are two entries.
        assertFalse(VocabularyStore.contains("夢"));
        VocabularyStore.add(word("夢"));
        VocabularyStore.remove(Kind.WORD, "夢");
        assertEquals(kanji, VocabularyStore.find(Kind.KANJI, "夢"));
    }

    @Test
    public void wordsOfAnEarlierVersionAreRead() {
        final SavedWord word = VocabularyStore.parse("[{\"w\":\"本\",\"r\":\"ほん\",\"m\":\"책\",\"s\":\"Song\"}]").get(0);
        assertEquals(new SavedWord("本", "ほん", "책", "Song"), word);
        assertTrue(ReviewSchedule.isDue(word, TODAY));
    }

    @Test
    public void wordsAreKnownByMarkByLevelOrByReview() {
        assertEquals(State.UNKNOWN, KnownWords.stateOf("夢", 4));
        KnownWords.add("夢");
        assertEquals(State.KNOWN, KnownWords.stateOf("夢", 4));
        KnownWords.remove("夢");
        assertEquals(State.UNKNOWN, KnownWords.stateOf("夢", 4));

        Settings.LYRICS_STUDY_LEVEL.save("4");
        assertEquals(State.KNOWN, KnownWords.stateOf("夢", 4));
        assertEquals(State.KNOWN, KnownWords.stateOf("水", 5));
        assertEquals(State.UNKNOWN, KnownWords.stateOf("儚い", 1));
        assertEquals(State.UNKNOWN, KnownWords.stateOf("何か", 0));

        // A word the user saves is one to learn, whatever its level is.
        VocabularyStore.add(word("夢"));
        assertEquals(State.LEARNING, KnownWords.stateOf("夢", 4));
        VocabularyStore.add(new SavedWord(Kind.WORD, "夢", "夢", "", "", "", "", ReviewSchedule.LEARNED_STEP, TODAY, 0));
        assertEquals(State.KNOWN, KnownWords.stateOf("夢", 0));
        // Marking it as known ends its reviews.
        KnownWords.add("夢");
        assertFalse(VocabularyStore.contains("夢"));
    }

    @Test
    public void knownWordsHaveALimit() {
        final StringBuilder many = new StringBuilder();
        for (int i = 0; i < KnownWords.MAX_WORDS; i++) {
            many.append(i == 0 ? "" : "\t").append('w').append(i);
        }
        Settings.LYRICS_KNOWN_WORDS.save(many.toString());
        KnownWords.add("夢");
        assertEquals(State.KNOWN, KnownWords.stateOf("夢", 0));
        assertEquals(State.UNKNOWN, KnownWords.stateOf("w0", 0));
        assertEquals(State.KNOWN, KnownWords.stateOf("w1", 0));
    }

    @Test
    public void sessionUndoRestoresQueueAndStoredWord() {
        VocabularyStore.addAll(List.of(word("一"), word("二")));
        final Session session = new Session(VocabularyStore.words(), true, TODAY);
        assertFalse(session.canUndo());
        assertFalse(session.undo());

        final SavedWord first = session.current();
        session.answer(Answer.FORGOT);
        assertTrue(session.canUndo());
        assertEquals(1, VocabularyStore.find(Kind.WORD, first.word()).lapses());
        assertFalse(first.word().equals(session.current().word()));

        assertTrue(session.undo());
        assertEquals(first.word(), session.current().word());
        assertEquals(0, VocabularyStore.find(Kind.WORD, first.word()).lapses());
        assertEquals(0, session.done());

        session.answer(Answer.KNEW);
        session.answer(Answer.KNEW);
        assertTrue(session.isFinished());
        assertEquals(2, session.done());

        // Undo from the finished screen restores the last card cleanly.
        assertTrue(session.undo());
        assertFalse(session.isFinished());
        assertEquals(1, session.done());
        assertEquals(0, VocabularyStore.find(Kind.WORD, session.current().word()).step());
    }
}
