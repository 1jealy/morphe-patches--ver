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
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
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
 * playing song come first. Kanji take turns with them, first those of the words that were learned, and
 * new cards take turns with reviews, which would leave no room for them otherwise.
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
    public static final int UNLIMITED = Integer.MAX_VALUE;
    /** How many cards that were left without an answer are not shown again on the next songs. */
    private static final int MAX_PASSED = 5;

    private static final String DECK_FILE = "morphe_study_deck.tsv";

    private static SoftReference<Course> loaded = new SoftReference<>(null);

    private final CourseItems items;
    /** The cards that were forgotten in this sitting, by the answer after which they come back. */
    private final Map<String, Integer> again = new LinkedHashMap<>();
    private int answers;
    /** After which answer each card was answered last in this sitting. */
    private final Map<String, Integer> answeredAt = new HashMap<>();
    /** The cards of the last songs that were not answered. */
    private final Set<String> passed = new LinkedHashSet<>();
    /** The card that waits for an answer. */
    @Nullable
    private String asked;
    /** The card that was shown last, answered or not. */
    @Nullable
    private Card shown;
    /** Whether the new card that was shown last was a kanji. */
    private boolean kanjiShown;
    private String song = "";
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
        all.addAll(CourseItems.builtInWords(levels, words, inDeck));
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

    /** Cards for each day, or {@link #UNLIMITED}. */
    public static int limit() {
        if ("off".equals(Settings.LYRICS_COURSE_NEW_CARDS.get())) {
            return UNLIMITED;
        }
        try {
            return Math.max(1, Integer.parseInt(Settings.LYRICS_COURSE_NEW_CARDS.get()));
        } catch (NumberFormatException ex) {
            return DEFAULT_LIMIT;
        }
    }

    /** Whether only reviews are left for today. */
    public static boolean newCardsDone() {
        return CourseProgress.day(ReviewSchedule.today()).started() >= limit();
    }

    private static int maxReviews() {
        return limit() == UNLIMITED ? UNLIMITED : Math.max(MIN_REVIEWS, limit() * REVIEWS_PER_NEW);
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
     * The first card of a song. Each song brings one, and another one than the song before if there is any.
     * Once today's cards are done, it is one that was learned already.
     *
     * @param words As for {@link #next}.
     */
    @Nullable
    public synchronized Card first(String songKey, Map<String, String> words) {
        if (!songKey.equals(song)) {
            song = songKey;
            if (asked != null) {
                passed.remove(asked);
                passed.add(asked);
                if (passed.size() > MAX_PASSED) {
                    passed.remove(passed.iterator().next());
                }
            }
        }
        Card card = choose(words, passed);
        if (card == null) {
            card = learned(words);
        }
        if (card == null && !again.isEmpty()) {
            card = card(items.find(again.keySet().iterator().next()), false, words);
        }
        if (card == null) {
            card = choose(words, Set.of());
        }
        return asked(card);
    }

    /**
     * The next card of the same song, or null if today's are done. One that was just forgotten then
     * waits for the next song, instead of being asked for over and over.
     *
     * @param words The words of the playing song by {@link Item#id()}, each with the line it is in.
     */
    @Nullable
    public synchronized Card next(Map<String, String> words) {
        return asked(choose(words, Set.of()));
    }

    /** Whether a forgotten card waits for the next song. */
    public synchronized boolean asksAgain() {
        return !again.isEmpty();
    }

    @Nullable
    private Card asked(@Nullable Card card) {
        asked = card == null ? null : card.item().id();
        if (card != null) {
            shown = card;
            if (card.fresh()) {
                kanjiShown = card.item().kind() == Kind.KANJI;
            }
        }
        return card;
    }

    /** A card that is not due yet, or a forgotten one. Those of the song and those not seen for long come first. */
    @Nullable
    private Card learned(Map<String, String> words) {
        final long today = ReviewSchedule.today();
        final Map<String, State> states = CourseProgress.all();
        Item best = null;
        final Comparator<Item> order = Comparator
                .comparing((Item item) -> answers > 0 && answeredAt.getOrDefault(item.id(), 0) == answers)
                .thenComparing(item -> !again.containsKey(item.id()))
                .thenComparing(item -> !words.containsKey(item.id()))
                .thenComparing(item -> answeredAt.getOrDefault(item.id(), 0))
                .thenComparing(item -> states.get(item.id()).last())
                .thenComparing(Item::id);
        for (Map.Entry<String, State> entry : states.entrySet()) {
            final State state = entry.getValue();
            final Item item = passed.contains(entry.getKey())
                    || !again.containsKey(entry.getKey()) && !isEarly(state, today) ? null : items.find(entry.getKey());
            if (item != null && (best == null || order.compare(item, best) < 0)) {
                best = item;
            }
        }
        return best == null ? null : card(best, false, words);
    }

    private static boolean isEarly(@Nullable State state, long today) {
        return state != null && state.memory() != null && state.due() > today;
    }

    @Nullable
    private Card choose(Map<String, String> song, Set<String> without) {
        final long today = ReviewSchedule.today();
        final Map<String, State> states = CourseProgress.all();
        again.keySet().removeIf(id -> states.get(id) == null || items.find(id) == null);
        final Day day = CourseProgress.day(today);
        final List<Item> due = due(states, today);
        // After a break the words that were started come first, so that they do not pile up.
        final boolean newOnes = day.started() < limit() && due.size() <= maxReviews();
        due.removeIf(item -> without.contains(item.id()));
        if (day.reviewed() >= maxReviews()) {
            due.clear();
        }
        final List<Item> waiting = new ArrayList<>(due);
        waiting.removeIf(item -> !isNewKanji(item));
        due.removeAll(waiting);

        final Item review = review(due, song, without);
        if (review != null && shown != null && shown.fresh()) {
            return card(review, false, song);
        }
        final Item kanji = kanjiShown ? null : newKanji(waiting, newOnes, song, without);
        if (kanji != null) {
            return card(kanji, true, song);
        }
        final Item fresh = newOnes ? fresh(song, day, without) : null;
        if (fresh != null) {
            return card(fresh, true, song);
        }
        if (review != null) {
            return card(review, false, song);
        }
        // Nothing is left to take turns with.
        return waiting.isEmpty() ? null : card(waiting.get(0), true, song);
    }

    /** One that was forgotten a few cards ago, or else one that is due. Those of the song come first. */
    @Nullable
    private Item review(List<Item> due, Map<String, String> song, Set<String> without) {
        for (Map.Entry<String, Integer> entry : again.entrySet()) {
            if (entry.getValue() <= answers && !without.contains(entry.getKey())) {
                return items.find(entry.getKey());
            }
        }
        for (Item item : due) {
            if (song.containsKey(item.id())) {
                return item;
            }
        }
        return due.isEmpty() ? null : due.get(0);
    }

    private static Card card(Item item, boolean fresh, Map<String, String> song) {
        return new Card(item, fresh || isNewKanji(item), song.getOrDefault(item.id(), ""));
    }

    /** Whether it waits since its word was learned, and was not asked for yet. */
    private static boolean isNewKanji(Item item) {
        final State state = item.kind() == Kind.KANJI ? CourseProgress.find(item.id()) : null;
        return state != null && state.memory() == null;
    }

    /**
     * A kanji whose word was learned, or is known and in the song. Those of the song come first. Not one of the
     * word shown just before, as its answer has the kanji too.
     */
    @Nullable
    private Item newKanji(List<Item> waiting, boolean newOnes, Map<String, String> song, Set<String> without) {
        final List<Item> justSeen = shown == null ? List.of() : kanjiOf(shown.item());
        Item longest = null;
        for (Item item : waiting) {
            if (!justSeen.contains(item)) {
                if (song.containsKey(item.id())) {
                    return item;
                }
                if (longest == null) {
                    longest = item;
                }
            }
        }
        if (longest != null || !newOnes) {
            return longest;
        }
        final int level = level();
        for (String id : song.keySet()) {
            final Item word = items.find(id);
            if (word != null && word.kind() == Kind.WORD && known(word)) {
                for (Item item : kanjiOf(word)) {
                    if (item.level() >= level && untouched(item) && !without.contains(item.id())
                            && !justSeen.contains(item)) {
                        return item;
                    }
                }
            }
        }
        return null;
    }

    @Nullable
    private Item fresh(Map<String, String> song, Day day, Set<String> without) {
        final Predicate<Item> free = item -> !without.contains(item.id()) && untouched(item);
        final int level = level();
        for (String id : song.keySet()) {
            final Item item = items.find(id);
            if (item != null && item.kind() == Kind.WORD && item.level() >= level && free.test(item)) {
                return item;
            }
        }
        if (day.started() == 0) {
            // What is left of the earlier levels, one a day.
            for (int earlier = CourseItems.EASIEST; earlier > level; earlier--) {
                final Item left = first(free, items.words(earlier), items.kanji(earlier));
                if (left != null) {
                    return left;
                }
            }
        }
        return words(level).share() >= LEVEL_SHARE ? first(free, items.kanji(level), items.words(level))
                : first(free, items.words(level), items.kanji(level));
    }

    @Nullable
    private static Item first(Predicate<Item> free, List<Item> first, List<Item> second) {
        return first.stream().filter(free).findFirst()
                .orElseGet(() -> second.stream().filter(free).findFirst().orElse(null));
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
        answeredAt.put(item.id(), answers);
        passed.remove(item.id());
        asked = null;
        final boolean repeated = again.remove(item.id()) != null;
        // Asked for only because today's cards were done, which says nothing new about when it is due.
        final boolean early = !repeated && isEarly(before, today);
        final State after = early && reply == Reply.KNEW ? before : after(before, reply, today);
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
        } else if (reply != Reply.ALREADY && !repeated && !early) {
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
        answeredAt.remove(last.card().item().id());
        asked = last.card().item().id();
        shown = last.card();
        kanjiShown = shown.fresh() && shown.item().kind() == Kind.KANJI;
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

    /** The kanji of a new word come soon after it. Those of harder levels wait for their own level. */
    private void startKanji(Item word, long today, Map<String, State> changed) {
        final int level = level();
        for (Item kanji : kanjiOf(word)) {
            if (kanji.level() >= level && untouched(kanji)) {
                changed.put(kanji.id(), State.waiting(today));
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
