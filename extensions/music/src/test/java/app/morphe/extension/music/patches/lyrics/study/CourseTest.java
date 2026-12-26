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
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Before;
import org.junit.BeforeClass;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import app.morphe.extension.music.patches.lyrics.LyricsTestEnv;
import app.morphe.extension.music.patches.lyrics.study.Course.Card;
import app.morphe.extension.music.patches.lyrics.study.Course.Reply;
import app.morphe.extension.music.patches.lyrics.study.CourseItems.Item;
import app.morphe.extension.music.patches.lyrics.study.CourseProgress.Day;
import app.morphe.extension.music.patches.lyrics.study.CourseProgress.State;
import app.morphe.extension.music.patches.lyrics.study.VocabularyStore.Kind;
import app.morphe.extension.music.settings.Settings;

public class CourseTest {

    private static final Map<String, String> NO_SONG = Map.of();

    @Rule
    public final TemporaryFolder folder = new TemporaryFolder();

    @BeforeClass
    public static void setUpEnv() {
        LyricsTestEnv.bootstrap();
        File root = new File("").getAbsoluteFile();
        final String data = "patches/src/main/resources/lyricsstudydata";
        while (root != null && !new File(root, data).isDirectory()) {
            root = root.getParentFile();
        }
        final File directory = new File(root, data);
        StudyData.source = name -> new FileInputStream(new File(directory, name));
    }

    @Before
    public void clear() {
        Settings.LYRICS_VOCABULARY.save("");
        Settings.LYRICS_KNOWN_WORDS.save("");
        Settings.LYRICS_STUDY_LEVEL.save("0");
        Settings.LYRICS_COURSE_PROGRESS.save("");
        Settings.LYRICS_COURSE_NEW_CARDS.save("5");
    }

    private static Item word(String form, int level) {
        return new Item(Kind.WORD, form, form, "", "뜻", level, "", "");
    }

    private static Item kanji(String character, int level) {
        return new Item(Kind.KANJI, character, character, "", "뜻", level, "", "");
    }

    private static Course course(Item... items) {
        return new Course(new CourseItems(List.of(items), false));
    }

    private static Course ofWords(int count, int level) {
        final List<Item> items = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            items.add(word("w" + i, level));
        }
        return new Course(new CourseItems(items, false));
    }

    private static void store(String id, int step, long due) {
        CourseProgress.save(Map.of(id, new State(step, due)), CourseProgress.day(ReviewSchedule.today()));
    }

    @Test
    public void aDayEndsAfterItsNewCards() {
        final Course course = ofWords(20, 5);
        for (int i = 0; i < 5; i++) {
            final Card card = course.next(NO_SONG);
            assertTrue(card.fresh());
            assertEquals("w" + i, card.item().form());
            course.answer(card, Reply.KNEW);
        }
        assertNull(course.next(NO_SONG));
        assertEquals(5, course.today().started());
        assertEquals(0, course.today().waiting());
    }

    @Test
    public void wordsOfTheSongComeFirstWithTheirLine() {
        final Course course = ofWords(20, 5);
        final Card card = course.next(Map.of("ww7", "the line"));
        assertEquals("w7", card.item().form());
        assertEquals("the line", card.line());
        course.answer(card, Reply.KNEW);
        assertEquals("w0", course.next(Map.of("ww7", "the line")).item().form());
    }

    @Test
    public void harderWordsOfTheSongWaitForTheirLevel() {
        final Course course = course(word("easy", 5), word("hard", 3));
        assertEquals("easy", course.next(Map.of("whard", "line")).item().form());
    }

    @Test
    public void aForgottenCardComesBackAfterAFewOthers() {
        final Course course = ofWords(20, 5);
        course.answer(course.next(NO_SONG), Reply.FORGOT);
        for (int i = 1; i <= 4; i++) {
            final Card card = course.next(NO_SONG);
            assertEquals("w" + i, card.item().form());
            course.answer(card, Reply.KNEW);
        }
        final Card again = course.next(NO_SONG);
        assertEquals("w0", again.item().form());
        assertFalse(again.fresh());
        course.answer(again, Reply.KNEW);
        assertNull(course.next(NO_SONG));
        assertEquals("Only counted once", 0, course.today().reviewed());
    }

    @Test
    public void aForgottenCardComesBackSoonerIfNothingElseIsLeft() {
        final Course course = ofWords(1, 5);
        course.answer(course.next(NO_SONG), Reply.FORGOT);
        assertEquals("w0", course.next(NO_SONG).item().form());
    }

    @Test
    public void wordsKnownBeforeAreNotAskedForAgainAndDoNotCount() {
        final Course course = ofWords(20, 5);
        for (int i = 0; i < 8; i++) {
            course.answer(course.next(NO_SONG), Reply.ALREADY);
        }
        assertEquals(0, course.today().started());
        assertEquals(8, course.words(5).mastered());
        assertFalse(CourseProgress.find("ww0").isDue(Long.MAX_VALUE));
        assertEquals("w8", course.next(NO_SONG).item().form());
    }

    @Test
    public void kanjiFollowTheDayAfterTheirWord() {
        final Course course = course(word("食べる", 5), kanji("食", 5), kanji("難", 3), word("難食", 5));
        course.answer(course.next(NO_SONG), Reply.KNEW);
        final long today = ReviewSchedule.today();
        assertEquals(new State(0, today + 1), CourseProgress.find("k食"));
        course.answer(course.next(NO_SONG), Reply.KNEW);
        assertNull("Kanji of a harder level wait", CourseProgress.find("k難"));
        assertNull(course.next(NO_SONG));
        store("k食", 0, today);
        assertEquals("食", course.next(NO_SONG).item().form());
    }

    @Test
    public void theNextLevelBeginsAtNinetyPercentAndTheRestIsStillTaught() {
        final List<Item> items = new ArrayList<>();
        for (int i = 0; i < 10; i++) {
            items.add(word("a" + i, 5));
        }
        items.add(word("b", 4));
        items.add(word("c", 4));
        final Course course = new Course(new CourseItems(items, false));
        for (int i = 0; i < 8; i++) {
            store("wa" + i, ReviewSchedule.LEARNED_STEP, Long.MAX_VALUE);
        }
        assertEquals(5, course.level());
        store("wa8", ReviewSchedule.LEARNED_STEP, Long.MAX_VALUE);
        assertEquals(4, course.level());
        final Card left = course.next(NO_SONG);
        assertEquals("a9", left.item().form());
        course.answer(left, Reply.KNEW);
        assertEquals("b", course.next(NO_SONG).item().form());
        // Forgetting words does not take the level away.
        store("wa1", 0, Long.MAX_VALUE);
        store("wa2", 0, Long.MAX_VALUE);
        assertEquals(4, course.level());
    }

    @Test
    public void kanjiHoldTheLevelToo() {
        final Course course = course(word("a", 5), kanji("一", 5), word("b", 4));
        store("wa", ReviewSchedule.LEARNED_STEP, Long.MAX_VALUE);
        assertEquals(5, course.level());
        assertEquals("一", course.next(NO_SONG).item().form());
    }

    @Test
    public void theLevelTheUserKnowsIsSkippedAndCanBeTakenBack() {
        final Course course = course(word("a", 5), word("b", 4), word("c", 3));
        Settings.LYRICS_STUDY_LEVEL.save("4");
        assertEquals(3, course.level());
        assertEquals("c", course.next(NO_SONG).item().form());
        Settings.LYRICS_STUDY_LEVEL.save("0");
        assertEquals(5, course.level());
    }

    @Test
    public void aLongBreakIsCaughtUpInParts() {
        final Course course = ofWords(200, 5);
        final long today = ReviewSchedule.today();
        final Map<String, State> late = new HashMap<>();
        for (int i = 0; i < 100; i++) {
            late.put("ww" + i, new State(2, today - 40));
        }
        CourseProgress.save(late, new Day(today - 40, 5, 9));
        assertEquals(30, course.today().waiting());
        int cards = 0;
        for (Card card = course.next(NO_SONG); card != null; card = course.next(NO_SONG)) {
            assertFalse("New words wait", card.fresh());
            course.answer(card, Reply.KNEW);
            assertTrue(++cards <= 30);
        }
        assertEquals(30, cards);
        assertEquals(0, course.today().waiting());
    }

    @Test
    public void progressIsReadBackAndDamagedLinesAreLeftOut() {
        store("w食べる", 3, 20_500);
        CourseProgress.saveLevel(4);
        final String stored = Settings.LYRICS_COURSE_PROGRESS.get();
        Settings.LYRICS_COURSE_PROGRESS.save("");
        assertNull(CourseProgress.find("w食べる"));
        assertEquals(5, CourseProgress.level());
        Settings.LYRICS_COURSE_PROGRESS.save(stored + "\nwx\tnot\ta number\nbroken\n");
        assertEquals(new State(3, 20_500), CourseProgress.find("w食べる"));
        assertNull(CourseProgress.find("wx"));
        assertEquals(4, CourseProgress.level());
    }

    @Test
    public void masteredWordsCountAsKnownInSongs() {
        store("w雨", ReviewSchedule.LEARNED_STEP, Long.MAX_VALUE);
        assertEquals(KnownWords.State.KNOWN, KnownWords.stateOf("雨", 5));
        assertEquals(KnownWords.State.UNKNOWN, KnownWords.stateOf("雪", 5));
    }

    @Test
    public void everyLevelHasWordsAndKanjiOfTheApp() throws IOException {
        final CourseItems items = Course.together(List.of(), StudyData.levels(), StudyData.words(), StudyData.kanji());
        assertFalse(items.fromDeck());
        for (int level = 5; level > 0; level--) {
            assertTrue(items.words(level).size() > 500);
            assertTrue(items.kanji(level).size() >= 80);
        }
        final Set<String> first = new HashSet<>();
        for (Item item : items.words(5).subList(0, 60)) {
            first.add(item.form());
            assertFalse(item.meaning().isEmpty());
            assertFalse(item.reading().isEmpty());
        }
        assertTrue(first.containsAll(List.of("する", "人", "今", "これ")));
        // It sounds like する, which is all it has to do with N5.
        assertNull(items.find("w掏る"));
        final Item eat = items.find("k食");
        assertEquals(5, eat.level());
        assertTrue(eat.meaning().contains("식"));
        // The same key as in a song.
        assertNotNull(items.find("w" + StudyData.words().findRead("食べる", "たべる").key()));
    }

    @Test
    public void wordsOfADeckReplaceThoseOfTheirLevelOnly() throws IOException {
        final List<Item> deck = CourseItems.withDictionaryKeys(List.of(
                new Item(Kind.WORD, "する", "する", "する", "하다", 5, "", ""),
                new Item(Kind.WORD, "開く", "開く", "あく", "열리다", 5, "", ""),
                new Item(Kind.WORD, "開く", "開く", "ひらく", "열다", 5, "", ""),
                new Item(Kind.WORD, "雨", "雨", "あめ", "비", 0, "", ""),
                new Item(Kind.WORD, "ぬるぽんた", "ぬるぽんた", "", "없는 말", 0, "", "")), StudyData.words());
        assertEquals("The word without any level is left out", 4, deck.size());
        assertEquals("為る", deck.get(0).key());
        assertEquals("する", deck.get(0).form());
        assertFalse(deck.get(1).key().equals(deck.get(2).key()));
        assertEquals(5, deck.get(3).level());
        final CourseItems items = Course.together(deck, StudyData.levels(), StudyData.words(), StudyData.kanji());
        assertTrue(items.fromDeck());
        assertEquals(4, items.words(5).size());
        assertTrue(items.words(4).size() > 500);
        assertEquals(80, items.kanji(5).size());
    }

    @Test
    public void theWordsOfADeckAreStoredAndReadBack() throws IOException {
        final File file = new File(folder.getRoot(), "deck.tsv");
        final Item item = new Item(Kind.WORD, "雨", "雨", "あめ", "비", 5, "雨が降る。", "비가 온다.");
        CourseItems.write(file, List.of(item, new Item(Kind.WORD, "a", "a\tb\n", "", "c", 1, "", "")));
        final List<Item> read = CourseItems.read(file);
        assertEquals(item, read.get(0));
        assertEquals("a b", read.get(1).form());
        assertEquals(2, read.size());
        assertEquals(1, folder.getRoot().list().length);
    }

    private static Calendar at(int hour, int minute) {
        final Calendar calendar = Calendar.getInstance();
        calendar.set(2026, Calendar.MARCH, 31, hour, minute, 0);
        calendar.set(Calendar.MILLISECOND, 0);
        return calendar;
    }

    @Test
    public void theReminderComesOnlyOnADayWithoutACard() {
        Settings.LYRICS_ENABLED.save(true);
        Settings.LYRICS_COURSE_CARD.save(true);
        Settings.LYRICS_COURSE_REMINDER.save("20");
        assertFalse("Never began", CourseReminder.shouldRemind(at(20, 5)));

        final long today = ReviewSchedule.today();
        CourseProgress.save(Map.of("w1", new State(1, today)), new Day(today - 1, 1, 0));
        assertTrue(CourseReminder.shouldRemind(at(20, 5)));
        assertEquals(1, Course.waitingReviews());
        assertFalse("The alarm came after midnight", CourseReminder.shouldRemind(at(0, 10)));
        Settings.LYRICS_COURSE_REMINDER.save("off");
        assertFalse(CourseReminder.shouldRemind(at(20, 5)));
        Settings.LYRICS_COURSE_REMINDER.save("20");
        Settings.LYRICS_COURSE_CARD.save(false);
        assertFalse(CourseReminder.shouldRemind(at(20, 5)));
        Settings.LYRICS_COURSE_CARD.save(true);

        final Course course = ofWords(3, 5);
        course.answer(course.next(NO_SONG), Reply.ALREADY);
        assertFalse("A card was answered", CourseReminder.shouldRemind(at(20, 5)));
    }

    @Test
    public void theNextReminderIsTodayOrTomorrow() {
        assertEquals(at(20, 0).getTimeInMillis(), CourseReminder.nextTime(at(19, 59), 20));
        final Calendar tomorrow = at(20, 0);
        tomorrow.add(Calendar.DAY_OF_MONTH, 1);
        assertEquals(tomorrow.getTimeInMillis(), CourseReminder.nextTime(at(20, 0), 20));
    }
}
