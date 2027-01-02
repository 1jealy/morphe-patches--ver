/*
 * Copyright 2026 Morphe.
 * https://github.com/MorpheApp/morphe-patches
 *
 * Modified version: adds Japanese study tools to the lyrics. Not part of the original Morphe patches.
 *
 * See the included NOTICE file for GPLv3 Section 7 terms that apply to this code.
 */
package app.morphe.extension.music.patches.lyrics.ui;

import static app.morphe.extension.shared.StringRef.str;

import android.content.Context;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

import app.morphe.extension.music.patches.lyrics.model.Lyrics;
import app.morphe.extension.music.patches.lyrics.model.LyricsLine;
import app.morphe.extension.music.patches.lyrics.romanizers.KuromojiDictStore;
import app.morphe.extension.music.patches.lyrics.romanizers.KuromojiTokenizer;
import app.morphe.extension.music.patches.lyrics.study.Course;
import app.morphe.extension.music.patches.lyrics.study.Course.Card;
import app.morphe.extension.music.patches.lyrics.study.Course.Reply;
import app.morphe.extension.music.patches.lyrics.study.CourseItems;
import app.morphe.extension.music.patches.lyrics.study.CourseItems.Item;
import app.morphe.extension.music.patches.lyrics.study.CourseReminder;
import app.morphe.extension.music.patches.lyrics.study.JapaneseSpeaker;
import app.morphe.extension.music.patches.lyrics.study.SongVocabulary;
import app.morphe.extension.music.patches.lyrics.study.SongVocabulary.SongWord;
import app.morphe.extension.music.patches.lyrics.study.StudyData;
import app.morphe.extension.music.patches.lyrics.study.VocabularyStore.Kind;
import app.morphe.extension.music.settings.Settings;
import app.morphe.extension.shared.Logger;
import app.morphe.extension.shared.Utils;
import app.morphe.extension.shared.theme.ThemeUtils;
import app.morphe.extension.shared.ui.CustomDialog;
import app.morphe.extension.shared.ui.Dim;

/**
 * A word or kanji of the course below the line being sung. It stays one low row until it is tapped, dims
 * nothing, and can be left alone or closed for the rest of the song.
 */
final class CourseCard extends LinearLayout {

    private static final int MAX_WIDTH_DP = 420;
    private static final int MARGIN_DP = 12;
    private static final int MAX_KANJI = 3;
    private static final long DONE_MILLISECONDS = 5000;

    /** The lyrics the card is on. Lines are counted as in {@link Lyrics#lines()}. */
    interface Host {
        /** Called when {@link #askedLines()} may have changed. */
        void onAskedLinesChanged();

        boolean canPlay(int line);

        void play(int line);
    }

    /**
     * What of the course is in a song, by {@link Item#id()}.
     *
     * @param texts The first line each is in.
     * @param lines All the lines each is in.
     */
    private record SongItems(Map<String, String> texts, Map<String, List<Integer>> lines) {
        static final SongItems NONE = new SongItems(Map.of(), Map.of());

        List<Integer> linesOf(Card card) {
            return lines.getOrDefault(card.item().id(), List.of());
        }
    }

    private record Found(Course course, SongItems song, @Nullable Card card) {
    }

    private final StudyViews views;
    private final Host host;
    private final Runnable hideDone = () -> show(null);
    @Nullable
    private JapaneseSpeaker speaker;
    @Nullable
    private Course course;
    private SongItems song = SongItems.NONE;
    @Nullable
    private Card card;
    private boolean answerShown;
    private int requestId;
    /** Right after an answer, until the next card is opened or closed. */
    private boolean canUndo;

    /** The texts of the lyrics the card was made for. Null before the first ones. */
    @Nullable
    private List<String> lines;
    private String track = "";
    private String closedForTrack;
    /** While another mode of the panel needs the room. */
    private boolean blocked;
    /** While the user scrolls the lyrics, when the button to jump back is in this place. */
    private boolean browsing;
    private boolean fullscreen;

    CourseCard(Context context, Host host) {
        super(context);
        this.host = host;
        views = new StudyViews(context);
        setOrientation(VERTICAL);
        setPadding(Dim.dp16, Dim.dp8, Dim.dp8, Dim.dp8);
        // Touches between the buttons must not reach the lyrics.
        setClickable(true);
        setVisibility(GONE);
    }

    /** Null lyrics take the card away. The same song keeps the card it has. */
    void showFor(@Nullable Lyrics lyrics, String trackKey) {
        if (lyrics == null || lyrics.isEmpty() || !Settings.LYRICS_COURSE_CARD.get()) {
            requestId++;
            lines = null;
            show(null);
            return;
        }
        final List<String> texts = new ArrayList<>(lyrics.lines().size());
        for (LyricsLine line : lyrics.lines()) {
            texts.add(line.text() == null ? "" : line.text());
        }
        if (texts.equals(lines) && trackKey.equals(track)) {
            return;
        }
        lines = texts;
        track = trackKey;
        show(null);
        final boolean japanese = HangulReadings.isJapanese(lyrics);
        final int request = ++requestId;
        Utils.runOnBackgroundThread(() -> {
            Found result = null;
            try {
                final Course loaded = Course.get();
                if (loaded != null) {
                    final SongItems found = japanese ? songItems(texts) : SongItems.NONE;
                    result = new Found(loaded, found, loaded.first(trackKey, found.texts()));
                }
            } catch (RuntimeException ex) {
                Logger.printException(() -> "Could not choose a card", ex);
            }
            final Found shown = result;
            Utils.runOnMainThread(() -> {
                if (request == requestId && shown != null) {
                    course = shown.course();
                    song = shown.song();
                    show(shown.card());
                }
            });
        });
    }

    /** Words in the order they are sung, followed by their kanji. */
    private static SongItems songItems(List<String> texts) {
        final KuromojiTokenizer tokenizer = KuromojiDictStore.tokenizer();
        if (tokenizer == null) {
            // Without the dictionary the words of the song cannot be told apart, but the course goes on.
            return SongItems.NONE;
        }
        final List<Integer> numbers = new ArrayList<>();
        for (int i = 0; i < texts.size(); i++) {
            numbers.add(i);
        }
        final SongItems found = new SongItems(new LinkedHashMap<>(), new HashMap<>());
        final SongVocabulary vocabulary = new SongVocabulary(texts, numbers, tokenizer, StudyData.words());
        for (SongWord word : vocabulary.words()) {
            if (!word.word().grammar()) {
                add(found, CourseItems.idOf(Kind.WORD, word.word().key()), word.lines(), texts);
            }
        }
        for (SongVocabulary.SongKanji kanji : vocabulary.kanji()) {
            final Set<Integer> in = new TreeSet<>();
            for (SongWord word : kanji.words()) {
                in.addAll(word.lines());
            }
            add(found, CourseItems.idOf(Kind.KANJI, kanji.character()), List.copyOf(in), texts);
        }
        return found;
    }

    private static void add(SongItems to, String id, List<Integer> lines, List<String> texts) {
        if (!lines.isEmpty() && to.texts().putIfAbsent(id, texts.get(lines.get(0)).trim()) == null) {
            to.lines().put(id, lines);
        }
    }

    /** The lines that would give the answer away. None once it is shown, or while the card is not. */
    Set<Integer> askedLines() {
        return card == null || answerShown || getVisibility() != VISIBLE
                || !Settings.LYRICS_COURSE_HIDE_ANSWER.get() ? Set.of() : Set.copyOf(song.linesOf(card));
    }

    void setBlocked(boolean isBlocked) {
        blocked = isBlocked;
        updateVisibility();
    }

    void setBrowsing(boolean isBrowsing) {
        if (browsing != isBrowsing) {
            browsing = isBrowsing;
            updateVisibility();
        }
    }

    private void show(@Nullable Card next) {
        removeCallbacks(hideDone);
        card = next;
        answerShown = false;
        canUndo = false;
        fill();
    }

    private void updateVisibility() {
        // The cover and the lyrics share a fullscreen that is wider than high, which leaves no room.
        final boolean wide = fullscreen && getParent() instanceof FrameLayout panel
                && panel.getWidth() > panel.getHeight();
        setVisibility(getChildCount() == 0 || blocked || browsing || wide || track.equals(closedForTrack) ? GONE : VISIBLE);
        host.onAskedLinesChanged();
    }

    /** Called when the size of the panel changes. The line being sung is at the top, so the card is at the bottom. */
    void place(FrameLayout panel, View buttons, boolean isFullscreen) {
        fullscreen = isFullscreen;
        final int width = Math.min(Dim.dp(MAX_WIDTH_DP), panel.getWidth() - 2 * Dim.dp(MARGIN_DP));
        final int bottom = Dim.dp40 + Math.max(Dim.dp32, buttons.getHeight()) + Dim.dp12;
        final FrameLayout.LayoutParams params = (FrameLayout.LayoutParams) getLayoutParams();
        if (width > 0 && (params.width != width || params.bottomMargin != bottom)) {
            params.width = width;
            params.bottomMargin = bottom;
            setLayoutParams(params);
        }
        updateVisibility();
    }

    static FrameLayout.LayoutParams startParams() {
        return new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
    }

    boolean isTouched(MotionEvent event) {
        return getVisibility() == VISIBLE && event.getX() >= getLeft() && event.getX() < getRight()
                && event.getY() >= getTop() && event.getY() < getBottom();
    }

    private void fill() {
        removeAllViews();
        // The app can switch between light and dark while the panel stays.
        final GradientDrawable shape = new GradientDrawable();
        final int background = ThemeUtils.getDialogBackgroundColor();
        shape.setColor(Utils.isDarkModeEnabled() ? Utils.adjustColorBrightness(background, 1.18f) : background);
        shape.setCornerRadius(Dim.dp16);
        shape.setStroke(Dim.dp1, ThemeUtils.getDialogFaintColor());
        setBackground(shape);
        if (card != null) {
            final Item item = card.item();
            addHead(item);
            if (answerShown) {
                addAnswer(item);
            }
        }
        updateVisibility();
    }

    private void addHead(Item item) {
        final LinearLayout head = views.row();
        final LinearLayout texts = views.column();
        final List<String> about = new ArrayList<>();
        about.add("N" + item.level());
        about.add(str(item.kind() == Kind.KANJI ? "morphe_music_lyrics_course_kanji"
                : "morphe_music_lyrics_course_word"));
        about.add(str(card.fresh() ? "morphe_music_lyrics_course_new" : "morphe_music_lyrics_course_review"));
        if (!card.fresh() && Course.newCardsDone()) {
            // Otherwise it is not clear why no new ones come.
            about.add(str("morphe_music_lyrics_course_new_done", Course.limit()));
        } else if (!card.line().isEmpty()) {
            about.add(str("morphe_music_lyrics_course_in_song"));
        }
        texts.addView(oneLine(CustomDialog.createSecondaryText(getContext(), String.join(" · ", about), 12)));
        texts.addView(oneLine(CustomDialog.createBoldText(getContext(), item.form(), answerShown ? 26 : 20)));
        head.addView(texts, views.weighted());
        if (answerShown) {
            views.addEntryAction(head, str("morphe_music_lyrics_study_speak_word"), false, () -> {
                if (speaker == null) {
                    speaker = new JapaneseSpeaker(getContext());
                }
                speaker.speak(item.form());
            });
        } else {
            addUndo(head);
            views.addEntryAction(head, str("morphe_music_lyrics_course_show"), true, this::showAnswer);
            setOnClickListener(v -> showAnswer());
        }
        views.addEntryAction(head, "✕", false, this::close)
                .setContentDescription(str("morphe_music_lyrics_course_close"));
        addView(head);
    }

    private static TextView oneLine(TextView view) {
        view.setSingleLine(true);
        view.setEllipsize(TextUtils.TruncateAt.END);
        return view;
    }

    private void showAnswer() {
        if (card != null && !answerShown) {
            answerShown = true;
            canUndo = false;
            fill();
        }
    }

    /** The buttons are easy to miss while listening. */
    private void addUndo(LinearLayout row) {
        if (canUndo) {
            final Button undo = views.addEntryAction(row, "↶", false, this::undo);
            undo.setContentDescription(str("morphe_music_lyrics_study_review_undo"));
            // The arrow is drawn much smaller than letters of the same size.
            undo.setTextSize(24);
        }
    }

    private void undo() {
        final Course answered = course;
        if (answered == null) {
            return;
        }
        final SongItems inSong = song;
        final int request = ++requestId;
        show(null);
        Utils.runOnBackgroundThread(() -> {
            try {
                final Card before = answered.undo();
                // A card that was resumed on the study screen since ends the undo.
                final Card shown = before == null ? answered.next(inSong.texts()) : before;
                Utils.runOnMainThread(() -> {
                    if (request == requestId) {
                        show(shown);
                        if (before != null) {
                            // Its answer was already seen.
                            showAnswer();
                        }
                    }
                });
            } catch (RuntimeException ex) {
                Logger.printException(() -> "Could not take the answer back", ex);
            }
        });
    }

    private void close() {
        closedForTrack = track;
        updateVisibility();
    }

    private void addAnswer(Item item) {
        setOnClickListener(null);
        setClickable(true);
        final boolean kanji = item.kind() == Kind.KANJI;
        if (!item.reading().isEmpty()) {
            views.addText(this, kanji ? item.reading() : StudyMarks.withHangul(item.reading()), 15);
        }
        limited(views.addBold(this, item.meaning(), 18), 3);
        if (!card.line().isEmpty()) {
            addSongLine();
        } else if (!item.example().isEmpty()) {
            limited(views.addSecondary(this, item.example(), 14), 2);
            if (!item.exampleMeaning().isEmpty()) {
                limited(views.addSecondary(this, item.exampleMeaning(), 13), 2);
            }
        }
        if (!kanji && course != null) {
            final List<Item> parts = course.kanjiOf(item);
            for (Item part : parts.subList(0, Math.min(MAX_KANJI, parts.size()))) {
                limited(views.addText(this, part.form() + "  " + part.meaning() + "  " + part.reading(), 14), 1);
            }
        }
        final LinearLayout actions = views.addActions(this);
        actions.setPaddingRelative(0, Dim.dp12, Dim.dp8, Dim.dp4);
        views.addAction(actions, str("morphe_music_lyrics_course_forgot"), false, () -> answer(Reply.FORGOT));
        views.addAction(actions, str("morphe_music_lyrics_course_knew"), true, () -> answer(Reply.KNEW));
        if (card.fresh()) {
            views.addAction(actions, str("morphe_music_lyrics_course_already"), false, () -> answer(Reply.ALREADY));
        }
    }

    /** The line of the song, which can be heard right away. */
    private void addSongLine() {
        final LinearLayout row = views.row();
        final TextView text = CustomDialog.createSecondaryText(getContext(), card.line(), 14);
        limited(text, 2);
        row.addView(text, views.weighted());
        final List<Integer> in = song.linesOf(card);
        if (!in.isEmpty() && host.canPlay(in.get(0))) {
            views.addEntryAction(row, str("morphe_music_lyrics_course_play"), false, () -> host.play(in.get(0)));
        }
        addView(row);
    }

    private static void limited(TextView view, int maxLines) {
        view.setMaxLines(maxLines);
        view.setEllipsize(TextUtils.TruncateAt.END);
    }

    private void answer(Reply reply) {
        final Course answered = course;
        final Card asked = card;
        if (answered == null || asked == null) {
            return;
        }
        final SongItems inSong = song;
        final int request = ++requestId;
        show(null);
        Utils.runOnBackgroundThread(() -> {
            try {
                final int before = answered.level();
                final boolean rests = answered.answer(asked, reply);
                CourseReminder.dismiss();
                final int level = answered.level();
                final Card next = answered.next(inSong.texts());
                final Course.Count words = answered.words(level);
                final boolean asksAgain = answered.asksAgain();
                Utils.runOnMainThread(() -> {
                    if (level < before) {
                        Utils.showToastLong(str("morphe_music_lyrics_course_level_done", before, level));
                    }
                    if (rests) {
                        Utils.showToastLong(str("morphe_music_lyrics_course_rests", asked.item().form()));
                    }
                    if (request != requestId) {
                        return;
                    }
                    show(next);
                    canUndo = true;
                    fill();
                    if (next == null) {
                        showDone(asksAgain ? str("morphe_music_lyrics_course_next_song")
                                : str("morphe_music_lyrics_course_done",
                                level, words.mastered(), words.learning(), words.total()));
                    }
                });
            } catch (RuntimeException ex) {
                Logger.printException(() -> "Could not store the answer", ex);
            }
        });
    }

    private void showDone(String text) {
        final LinearLayout row = views.row();
        final TextView done = CustomDialog.createSecondaryText(getContext(), text, 15);
        done.setPadding(0, Dim.dp8, Dim.dp8, Dim.dp8);
        row.addView(done, views.weighted());
        addUndo(row);
        addView(row);
        setOnClickListener(v -> show(null));
        updateVisibility();
        postDelayed(hideDone, DONE_MILLISECONDS);
    }

    @Override
    protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        if (speaker != null) {
            speaker.shutdown();
            speaker = null;
        }
    }
}
