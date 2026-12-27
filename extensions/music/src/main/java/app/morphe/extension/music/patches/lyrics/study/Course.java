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

import java.io.File;
import java.io.IOException;
import java.lang.ref.SoftReference;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;

import app.morphe.extension.music.patches.lyrics.study.CourseItems.Item;
import app.morphe.extension.music.patches.lyrics.study.CourseProgress.Day;
import app.morphe.extension.music.patches.lyrics.study.CourseProgress.State;
import app.morphe.extension.music.patches.lyrics.study.VocabularyStore.Kind;
import app.morphe.extension.music.settings.Settings;
import app.morphe.extension.shared.Logger;
import app.morphe.extension.shared.Utils;

/**
 * Teaches the words and kanji of one JLPT level after the other, a few cards a day. Words of the
 * playing song come first. The kanji of a word follow the day after it.
 */
public final class Course {

    public enum Reply {
        FORGOT, KNEW,
        /** Known before the course, so it is not asked for again. */
        ALREADY
    }

    /**
     * @param fresh Whether it is asked for the first time.
     * @param line  The line of the playing song it is in, empty if it is not in it.
     */
    public record Card(Item item, boolean fresh, String line) {
    }

    public record Count(int mastered, int learning, int total) {
        public float share() {
            return total == 0 ? 1 : (float) mastered / total;
        }
    }

    /**
     * @param started  How many new cards were answered today.
     * @param reviewed How many reviews were.
     * @param waiting  How many reviews are left for today.
     */
    public record Today(int started, int limit, int reviewed, int waiting) {
    }

    private record Undo(Card card, CourseProgress.Snapshot progress, Map<String, Integer> again, int answers) {
    }

    /** Times a card is forgotten before it rests, so that a few hard ones do not take up every day. */
    static final int LAPSES_TO_REST = 5;
    /** The rest of a level is still taught after the next one begins, so a few hard words hold nobody up. */
    static final float LEVEL_SHARE = 0.9f;
    /** Reviews for each new card, which is a bit more than the schedule asks for on average. */
    private static final int REVIEWS_PER_NEW = 6;
    private static final int MIN_REVIEWS = 20;
    /** How many other cards come before one that was forgotten. */
    private static final int CARDS_BETWEEN = 4;
    private static final int DEFAULT_LIMIT = 5;

    private static final String DECK_FILE = "morphe_study_deck.tsv";

    private static SoftReference<Course> loaded = new SoftReference<>(null);

    private final CourseItems items;
    /** The cards that were forgotten in this sitting, by the answer after which they come back. */
    private final Map<String, Integer> again = new LinkedHashMap<>();
    private int answers;
    /** What the last answer changed. Null if there is nothing to take back. */
    @Nullable
    private Undo undo;

    Course(CourseItems items) {
        this.items = items;
    }

    /** Reads from storage the first time, so not for the main thread. Null if the files are missing. */
    @Nullable
    public static synchronized Course get() {
        Course course = loaded.get();
        if (course == null) {
            final JapaneseDictionary words = StudyData.words();
            final KanjiDictionary kanji = StudyData.kanji();
            if (words == null || kanji == null) {
                return null;
            }
            try {
                final File deck = deckFile();
                final List<Item> fromDeck = deck.isFile() ? CourseItems.read(deck) : List.of();
                course = new Course(together(fromDeck, StudyData.levels(), words, kanji));
                loaded = new SoftReference<>(course);
            } catch (IOException ex) {
                Logger.printException(() -> "Could not open the course", ex);
            }
        }
        return course;
    }

    /** The words of the app fill in for levels that the deck has no words of. */
    static CourseItems together(List<Item> deck, StudyLevels levels, JapaneseDictionary words, KanjiDictionary kanji) {
        final List<Item> all = new ArrayList<>(deck);
        final boolean[] inDeck = new boolean[CourseItems.EASIEST + 1];
        for (Item item : deck) {
            inDeck[item.level()] = true;
        }
        for (Item item : CourseItems.builtInWords(levels, words)) {
            if (!inDeck[item.level()]) {
                all.add(item);
            }
        }
        all.addAll(CourseItems.kanji(levels, kanji));
        return new CourseItems(all, !deck.isEmpty());
    }

    private static File deckFile() {
        return new File(Utils.getContext().getFilesDir(), DECK_FILE);
    }

    /** Takes the words of a deck instead of those of the app. What was learned is kept. */
    public static int useDeck(List<Item> deck) throws IOException {
        final List<Item> found = CourseItems.withDictionaryKeys(deck, StudyData.words());
        if (!found.isEmpty()) {
            synchronized (Course.class) {
                CourseItems.write(deckFile(), found);
                loaded = new SoftReference<>(null);
            }
        }
        return found.size();
    }

    public static synchronized void removeDeck() {
        if (deckFile().delete()) {
            loaded = new SoftReference<>(null);
        }
    }

    public boolean fromDeck() {
        return items.fromDeck();
    }

    public static int limit() {
        try {
            return Math.max(1, Integer.parseInt(Settings.LYRICS_COURSE_NEW_CARDS.get()));
        } catch (NumberFormatException ex) {
            return DEFAULT_LIMIT;
        }
    }

    private static int maxReviews() {
        return Math.max(MIN_REVIEWS, limit() * REVIEWS_PER_NEW);
    }

    private static boolean known(Item item) {
        if (CourseProgress.isMastered(item.id())) {
            return true;
        }
        if (item.kind() == Kind.KANJI) {
            final int level = KnownWords.knownLevel();
            return level > 0 && item.level() >= level;
        }
        return KnownWords.stateOf(item.key(), item.level()) == KnownWords.State.KNOWN;
    }

    private static boolean untouched(Item item) {
        return CourseProgress.find(item.id()) == null && !known(item);
    }

    private static Count count(List<Item> of) {
        int mastered = 0;
        int learning = 0;
        for (Item item : of) {
            if (known(item)) {
                mastered++;
            } else if (CourseProgress.find(item.id()) != null) {
                learning++;
            }
        }
        return new Count(mastered, learning, of.size());
    }

    public Count words(int level) {
        return count(items.words(level));
    }

    public Count kanji(int level) {
        return count(items.kanji(level));
    }

    /** The level that is taught now, from 5 to 1. */
    public synchronized int level() {
        final int knownLevel = KnownWords.knownLevel();
        int level = CourseProgress.level();
        while (level > CourseItems.HARDEST && (knownLevel > 0 && level >= knownLevel
                || words(level).share() >= LEVEL_SHARE && kanji(level).share() >= LEVEL_SHARE)) {
            level--;
        }
        // The level the user says they know can be taken back, unlike one that was mastered.
        if (knownLevel == 0) {
            CourseProgress.saveLevel(level);
        }
        return level;
    }

    public synchronized Today today() {
        final long today = ReviewSchedule.today();
        final Day day = CourseProgress.day(today);
        final int due = due(CourseProgress.all(), today).size();
        return new Today(day.started(), limit(), day.reviewed(),
                Math.min(due, Math.max(0, maxReviews() - day.reviewed())));
    }

    /** What {@link Today#waiting()} is about, without the dictionaries, which take a while to open. */
    static int waitingReviews() {
        final long today = ReviewSchedule.today();
        final long due = CourseProgress.all().values().stream().filter(state -> state.isDue(today)).count();
        return (int) Math.min(due, Math.max(0, maxReviews() - CourseProgress.day(today).reviewed()));
    }

    private List<Item> due(Map<String, State> states, long today) {
        final List<Item> due = new ArrayList<>();
        for (Map.Entry<String, State> entry : states.entrySet()) {
            final Item item = entry.getValue().isDue(today) ? items.find(entry.getKey()) : null;
            if (item != null && !again.containsKey(entry.getKey())) {
                due.add(item);
            }
        }
        // Those that wait the longest are the closest to being forgotten.
        due.sort(Comparator.comparingLong((Item item) -> states.get(item.id()).due()).thenComparing(Item::id));
        return due;
    }

    /**
     * The next card, or null if today's are done.
     *
     * @param song The words of the playing song by {@link Item#id()}, each with the line it is in.
     */
    @Nullable
    public synchronized Card next(Map<String, String> song) {
        final long today = ReviewSchedule.today();
        final Map<String, State> states = CourseProgress.all();
        again.keySet().removeIf(id -> states.get(id) == null || items.find(id) == null);
        for (Map.Entry<String, Integer> entry : again.entrySet()) {
            if (entry.getValue() <= answers) {
                return card(items.find(entry.getKey()), false, song);
            }
        }
        final Day day = CourseProgress.day(today);
        final List<Item> due = due(states, today);
        final boolean reviews = !due.isEmpty() && day.reviewed() < maxReviews();
        if (reviews) {
            for (Item item : due) {
                if (song.containsKey(item.id())) {
                    return card(item, false, song);
                }
            }
        }
        // After a break the words that were started come first, so that they do not pile up.
        final Item fresh = day.started() < limit() && due.size() <= maxReviews() ? fresh(song, day) : null;
        if (fresh != null && song.containsKey(fresh.id())) {
            return card(fresh, true, song);
        }
        if (reviews) {
            return card(due.get(0), false, song);
        }
        if (fresh != null) {
            return card(fresh, true, song);
        }
        return again.isEmpty() ? null : card(items.find(again.keySet().iterator().next()), false, song);
    }

    private static Card card(Item item, boolean fresh, Map<String, String> song) {
        return new Card(item, fresh, song.getOrDefault(item.id(), ""));
    }

    @Nullable
    private Item fresh(Map<String, String> song, Day day) {
        final int level = level();
        for (String id : song.keySet()) {
            final Item item = items.find(id);
            if (item != null && item.kind() == Kind.WORD && item.level() >= level && untouched(item)) {
                return item;
            }
        }
        if (day.started() == 0) {
            // What is left of the earlier levels, one a day.
            for (int earlier = CourseItems.EASIEST; earlier > level; earlier--) {
                final Item left = firstUntouched(items.words(earlier), items.kanji(earlier));
                if (left != null) {
                    return left;
                }
            }
        }
        return words(level).share() >= LEVEL_SHARE ? firstUntouched(items.kanji(level), items.words(level))
                : firstUntouched(items.words(level), items.kanji(level));
    }

    @Nullable
    private static Item firstUntouched(List<Item> first, List<Item> second) {
        final Predicate<Item> untouched = Course::untouched;
        return first.stream().filter(untouched).findFirst()
                .orElseGet(() -> second.stream().filter(untouched).findFirst().orElse(null));
    }

    /** @return Whether the card rests from now on, as it was forgotten too often. */
    public synchronized boolean answer(Card card, Reply reply) {
        undo = new Undo(card, CourseProgress.snapshot(), new LinkedHashMap<>(again), answers);
        final long today = ReviewSchedule.today();
        final Item item = card.item();
        final State before = CourseProgress.find(item.id());
        final Map<String, State> changed = new HashMap<>();
        Day day = CourseProgress.day(today);
        answers++;
        final boolean repeated = again.remove(item.id()) != null;
        final State after = after(before, reply, today);
        final boolean rests = after.due() == CourseProgress.RESTING;
        changed.put(item.id(), after);
        if (reply == Reply.FORGOT && !rests) {
            again.put(item.id(), answers + CARDS_BETWEEN);
        }
        if (reply != Reply.ALREADY && before == null) {
            day = new Day(today, day.started() + 1, day.reviewed());
            if (item.kind() == Kind.WORD) {
                startKanji(item, today, changed);
            }
        } else if (reply != Reply.ALREADY && !repeated) {
            day = new Day(today, day.started(), day.reviewed() + 1);
        }
        CourseProgress.save(changed, day);
        return rests;
    }

    /** Takes the last answer back and returns its card, or null if there is none. */
    @Nullable
    public synchronized Card undo() {
        final Undo last = undo;
        if (last == null) {
            return null;
        }
        undo = null;
        CourseProgress.restore(last.progress());
        again.clear();
        again.putAll(last.again());
        answers = last.answers();
        return last.card();
    }

    /** The cards that were forgotten too often. */
    public List<Item> resting() {
        final List<Item> resting = new ArrayList<>();
        for (Map.Entry<String, State> entry : CourseProgress.all().entrySet()) {
            final Item item = entry.getValue().due() == CourseProgress.RESTING ? items.find(entry.getKey()) : null;
            if (item != null) {
                resting.add(item);
            }
        }
        resting.sort(Comparator.comparing(Item::level).reversed().thenComparing(Item::id));
        return resting;
    }

    /** Asks for a resting card again from today on, as if it was a new one. */
    public synchronized void resume(Item item) {
        undo = null;
        CourseProgress.put(item.id(), State.waiting(ReviewSchedule.today()));
    }

    private static State after(@Nullable State before, Reply reply, long today) {
        return switch (reply) {
            case ALREADY -> State.waiting(CourseProgress.NEVER);
            case FORGOT, KNEW -> {
                final boolean knew = reply == Reply.KNEW;
                final Memory memory = before == null ? null : before.memory();
                // The clock of the phone can have been set back since.
                final long days = memory == null ? 0 : Math.max(0, today - before.last());
                final Memory now = memory == null ? Memory.first(knew) : memory.after(knew, days);
                final int lapses = (before == null ? 0 : before.lapses()) + (!knew && days > 0 ? 1 : 0);
                yield new State(now, today, knew ? today + now.days()
                        : lapses >= LAPSES_TO_REST ? CourseProgress.RESTING : today, lapses);
            }
        };
    }

    /** The kanji of a new word come the next day. Those of harder levels wait for their own level. */
    private void startKanji(Item word, long today, Map<String, State> changed) {
        final int level = level();
        for (Item kanji : kanjiOf(word)) {
            if (kanji.level() >= level && untouched(kanji)) {
                changed.put(kanji.id(), State.waiting(today + 1));
            }
        }
    }

    /** The kanji a word is written with, as far as they are on a list. */
    public List<Item> kanjiOf(Item word) {
        final List<Item> found = new ArrayList<>();
        for (String character : KanjiDictionary.charactersOf(word.form())) {
            final Item kanji = items.find(CourseItems.idOf(Kind.KANJI, character));
            if (kanji != null) {
                found.add(kanji);
            }
        }
        return found;
    }
}
