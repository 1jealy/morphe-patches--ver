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
import java.util.LinkedHashMap;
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
        CourseProgress.save(Map.of(id, State.ofStep(step, due)), CourseProgress.day(ReviewSchedule.today()));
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
    public void withoutALimitNewCardsGoOn() {
        Settings.LYRICS_COURSE_NEW_CARDS.save("off");
        final Course course = ofWords(60, 5);
        for (int i = 0; i < 50; i++) {
            final Card card = course.next(NO_SONG);
            assertTrue(card.fresh());
            course.answer(card, Reply.KNEW);
        }
        assertEquals(50, course.today().started());
        final long today = ReviewSchedule.today();
        for (int i = 0; i < 40; i++) {
            store("ww" + i, 1, today);
        }
        assertEquals("All reviews too", 40, course.today().waiting());
        assertFalse("Reviews come first", course.next(NO_SONG).fresh());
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
    public void aForgottenCardWaitsForTheNextSongIfNothingElseIsLeft() {
        final Course course = ofWords(1, 5);
        course.answer(course.first("song 1", NO_SONG), Reply.FORGOT);
        assertNull("Not over and over", course.next(NO_SONG));
        assertTrue(course.asksAgain());
        final Card again = course.first("song 2", NO_SONG);
        assertEquals("w0", again.item().form());
        course.answer(again, Reply.KNEW);
        assertNull(course.next(NO_SONG));
        assertFalse(course.asksAgain());
    }

    @Test
    public void aNewSongBringsAnotherCardIfTheLastOneWasNotAnswered() {
        final Course course = ofWords(20, 5);
        assertEquals("w0", course.first("song 1", NO_SONG).item().form());
        assertEquals("The same song keeps it", "w0", course.first("song 1", NO_SONG).item().form());
        assertEquals("w1", course.first("song 2", NO_SONG).item().form());
        assertEquals("w2", course.first("song 3", NO_SONG).item().form());
        assertEquals("w3", course.first("song 4", Map.of("ww3", "line", "ww0", "line")).item().form());
        assertEquals("w4", course.first("song 5", NO_SONG).item().form());
        assertEquals("w5", course.first("song 6", NO_SONG).item().form());
        assertEquals("They come back later", "w0", course.first("song 7", NO_SONG).item().form());
        assertEquals("The only card there is", "w0", ofOne("song 1", "song 2").item().form());
    }

    private static Card ofOne(String... songs) {
        final Course course = ofWords(1, 5);
        Card card = null;
        for (String song : songs) {
            card = course.first(song, NO_SONG);
        }
        return card;
    }

    @Test
    public void everySongBringsACardOnceTodaysAreDone() {
        final Course course = ofWords(20, 5);
        for (int i = 0; i < 5; i++) {
            course.answer(course.next(NO_SONG), i == 4 ? Reply.FORGOT : Reply.KNEW);
        }
        assertNull(course.next(NO_SONG));
        final String before = Settings.LYRICS_COURSE_PROGRESS.get();

        final Card inSong = course.first("song 1", Map.of("ww2", "the line"));
        assertEquals("One of the song", "w2", inSong.item().form());
        assertEquals("the line", inSong.line());
        assertFalse(inSong.fresh());
        course.answer(inSong, Reply.KNEW);
        assertEquals("Knowing it early changes nothing", before, Settings.LYRICS_COURSE_PROGRESS.get());
        assertNull(course.next(NO_SONG));

        final Card forgotten = course.first("song 2", NO_SONG);
        assertEquals("w4", forgotten.item().form());
        course.answer(forgotten, Reply.KNEW);
        final Set<String> shown = new HashSet<>();
        for (int i = 3; i < 6; i++) {
            final Card card = course.first("song " + i, NO_SONG);
            shown.add(card.item().form());
            course.answer(card, i == 5 ? Reply.FORGOT : Reply.KNEW);
        }
        assertEquals("Those not seen for the longest", Set.of("w0", "w1", "w3"), shown);
        assertNull(course.next(NO_SONG));
        assertEquals("No new cards beyond the limit", 5, course.today().started());
        assertEquals(0, course.today().reviewed());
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
    public void kanjiTakeTurnsWithWords() {
        final Course course = course(word("食べる", 5), word("飲む", 5), word("行く", 5),
                kanji("食", 5), kanji("飲", 5), kanji("行", 5));
        final StringBuilder order = new StringBuilder();
        for (Card card = course.next(NO_SONG); card != null; card = course.next(NO_SONG)) {
            assertTrue(card.item().form(), card.fresh());
            order.append(card.item().form()).append(' ');
            course.answer(card, Reply.KNEW);
        }
        assertEquals("Not right after the word they are in", "食べる 飲む 食 行く 飲 行 ", order.toString());
        assertEquals("The limit is for words", 3, course.today().started());
    }

    @Test
    public void kanjiComeWithoutALimitToo() {
        Settings.LYRICS_COURSE_NEW_CARDS.save("off");
        final List<Item> items = new ArrayList<>(List.of(word("食べる", 5), kanji("食", 5)));
        final Map<String, String> song = new LinkedHashMap<>(Map.of("w食べる", ""));
        for (int i = 0; i < 30; i++) {
            items.add(word("w" + i, 5));
            song.put("ww" + i, "line");
        }
        final Course course = new Course(new CourseItems(items, false));
        course.answer(course.next(song), Reply.KNEW);
        course.answer(course.next(song), Reply.KNEW);
        // The kanji is not in this song, but its new words do not keep it away.
        assertEquals("食", course.next(song).item().form());
    }

    @Test
    public void kanjiOfAHarderLevelWait() {
        final Course course = course(word("難食", 5), kanji("食", 5), kanji("難", 3));
        course.answer(course.next(NO_SONG), Reply.KNEW);
        assertEquals(State.waiting(ReviewSchedule.today()), CourseProgress.find("k食"));
        assertNull(CourseProgress.find("k難"));
    }

    @Test
    public void kanjiOfAKnownWordInTheSongAreTaught() {
        final Course course = course(word("食べる", 5), word("a", 5), word("b", 5), kanji("食", 5));
        final Map<String, String> song = Map.of("w食べる", "line");
        course.answer(course.next(song), Reply.ALREADY);
        final Card other = course.next(song);
        assertEquals("a", other.item().form());
        course.answer(other, Reply.KNEW);
        final Card card = course.next(song);
        assertEquals("食", card.item().form());
        assertTrue(card.fresh());
        course.answer(card, Reply.KNEW);
        assertEquals("b", course.next(song).item().form());
    }

    @Test
    public void aKanjiThatWasIgnoredGivesWayToAWord() {
        final Course course = course(word("食べる", 5), word("飲む", 5), word("行く", 5), kanji("食", 5), kanji("飲", 5));
        course.answer(course.first("1", NO_SONG), Reply.KNEW);
        course.answer(course.next(NO_SONG), Reply.KNEW);
        assertEquals("食", course.next(NO_SONG).item().form());
        assertEquals(Kind.WORD, course.first("2", NO_SONG).item().kind());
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
            late.put("ww" + i, State.ofStep(2, today - 40));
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
    public void newCardsTakeTurnsWithReviews() {
        final Course course = ofWords(60, 5);
        final long today = ReviewSchedule.today();
        for (int i = 0; i < 20; i++) {
            store("ww" + i, 1, today);
        }
        assertFalse(Course.newCardsDone());
        for (int i = 0; i < 10; i++) {
            final Card card = course.next(NO_SONG);
            assertEquals("Card " + i, i % 2 == 0, card.fresh());
            course.answer(card, Reply.KNEW);
        }
        assertTrue(Course.newCardsDone());
        assertFalse("The limit stays", course.next(NO_SONG).fresh());
    }

    @Test
    public void forgottenCardsLeaveRoomForNewOnes() {
        final Course course = ofWords(60, 5);
        int fresh = 0;
        for (int i = 0; i < 12; i++) {
            final Card card = course.next(NO_SONG);
            fresh += card.fresh() ? 1 : 0;
            course.answer(card, Reply.FORGOT);
        }
        assertEquals(5, fresh);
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
        assertEquals(State.ofStep(3, 20_500), CourseProgress.find("w食べる"));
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
        CourseProgress.save(Map.of("w1", State.ofStep(1, today)), new Day(today - 1, 1, 0));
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

    /** The answers and days of a card, with what the reference implementation (py-fsrs 6) says of them. */
    @Test
    public void theMemoryIsThatOfTheReference() {
        checkMemory("G0 G2 G11 G46", "2.3065/2.1181/2 10.9643/2.1112/11 46.2802/2.1043/46 162.8622/2.0975/163");
        checkMemory("A0 G0 G1 A3 G0 G2", "0.2120/6.4133/1 0.2467/6.4021/1 2.0215/6.3909/2 0.5527/8.7990/1 "
                + "0.6039/8.7854/1 2.2351/8.7718/2");
        checkMemory("G0 G30 A5 A1 G0 G4 G9", "2.3065/2.1181/2 37.4206/2.1112/37 2.3526/7.3922/2 0.5355/9.1281/1 "
                + "0.5863/9.1142/1 2.4693/9.1003/2 7.2178/9.0864/7");
        checkMemory("G0 A2 A1 A1 A1", "2.3065/2.1181/2 0.6076/7.3945/1 0.2188/9.1288/1 0.1012/9.6989/1 "
                + "0.0548/9.8863/1");
    }

    private static void checkMemory(String answers, String expected) {
        final String[] states = expected.split(" ");
        Memory memory = null;
        int at = 0;
        for (String answer : answers.split(" ")) {
            final boolean knew = answer.charAt(0) == 'G';
            memory = memory == null ? Memory.first(knew)
                    : memory.after(knew, Integer.parseInt(answer.substring(1)));
            final String[] state = states[at++].split("/");
            assertEquals(answers, Double.parseDouble(state[0]), memory.stability(), 0.0001);
            assertEquals(answers, Double.parseDouble(state[1]), memory.difficulty(), 0.0001);
            assertEquals(answers, Integer.parseInt(state[2]), memory.days());
        }
    }

    @Test
    public void aCardThatIsForgottenAfterAMonthDoesNotStartOver() {
        final Course course = ofWords(1, 5);
        final long today = ReviewSchedule.today();
        CourseProgress.put("ww0", new State(new Memory(46, 2.1), today - 46, today, 0));
        course.answer(course.next(NO_SONG), Reply.FORGOT);
        course.answer(course.first("next song", NO_SONG), Reply.KNEW);
        final State after = CourseProgress.find("ww0");
        assertTrue(after.due() >= today + 2 && after.due() < today + 10);
        assertEquals(1, after.lapses());
    }

    @Test
    public void progressOfTheOldStepsIsKept() {
        final long today = ReviewSchedule.today();
        Settings.LYRICS_COURSE_PROGRESS.save(today + "\t1\t2\t4\nwa\t5\t" + (today + 9) + "\nwb\t2\t" + today
                + "\nwc\t7\t-1\nkd\t0\t" + today);
        assertTrue(CourseProgress.isMastered("wa"));
        assertTrue(CourseProgress.isMastered("wc"));
        assertFalse(CourseProgress.isMastered("wb"));
        assertEquals(today - 3, CourseProgress.find("wb").last());
        assertNull(CourseProgress.find("kd").memory());
        assertTrue(CourseProgress.find("kd").isDue(today));
        final Map<String, State> read = CourseProgress.all();
        CourseProgress.saveLevel(3);
        final String stored = Settings.LYRICS_COURSE_PROGRESS.get();
        Settings.LYRICS_COURSE_PROGRESS.save("");
        assertTrue(CourseProgress.all().isEmpty());
        Settings.LYRICS_COURSE_PROGRESS.save(stored);
        assertEquals(read, CourseProgress.all());
        assertEquals(new Day(today, 1, 2), CourseProgress.day(today));
    }

    @Test
    public void anAnswerCanBeTakenBack() {
        final Course course = course(word("食べる", 5), kanji("食", 5), word("b", 5));
        assertNull(course.undo());
        final String before = Settings.LYRICS_COURSE_PROGRESS.get();
        final Card card = course.next(NO_SONG);
        course.answer(card, Reply.FORGOT);
        assertNotNull(CourseProgress.find("k食"));
        assertEquals(card, course.undo());
        assertNull(CourseProgress.find("w食べる"));
        assertNull("Its kanji go too", CourseProgress.find("k食"));
        assertEquals(0, course.today().started());
        assertFalse("The day has no card again", CourseProgress.answeredOn(ReviewSchedule.today()));
        assertEquals(card, course.next(NO_SONG));
        assertNull("Only once", course.undo());
        assertTrue(before.isEmpty());

        course.answer(card, Reply.KNEW);
        course.answer(course.next(NO_SONG), Reply.FORGOT);
        course.undo();
        assertNotNull("The answer before stays", CourseProgress.find("w食べる"));
        assertEquals(1, course.today().started());
        assertTrue(course.next(NO_SONG).fresh());
    }

    @Test
    public void aCardThatIsForgottenTooOftenRests() {
        final Course course = ofWords(1, 5);
        final long today = ReviewSchedule.today();
        final State often = new State(new Memory(1, 9), today - 1, today, Course.LAPSES_TO_REST - 1);
        CourseProgress.put("ww0", often);
        final Card card = course.next(NO_SONG);
        assertTrue(course.answer(card, Reply.FORGOT));
        assertNull(course.next(NO_SONG));
        assertEquals(0, course.today().waiting());
        assertEquals("w0", course.resting().get(0).form());
        assertEquals(1, course.words(5).learning());
        course.undo();
        assertEquals(often, CourseProgress.find("ww0"));
        assertFalse(course.answer(card, Reply.KNEW));
        CourseProgress.put("ww0", often);
        course.answer(card, Reply.FORGOT);
        course.resume(card.item());
        assertTrue(course.resting().isEmpty());
        assertEquals("w0", course.next(NO_SONG).item().form());
        course.answer(card, Reply.FORGOT);
        assertEquals(0, CourseProgress.find("ww0").lapses());
    }
}
