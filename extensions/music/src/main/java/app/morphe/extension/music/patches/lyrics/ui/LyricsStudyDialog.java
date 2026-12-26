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
import android.view.GestureDetector;
import android.view.MotionEvent;
import android.view.View;
import android.widget.Button;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.annotation.Nullable;

import java.lang.ref.SoftReference;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

import app.morphe.extension.music.patches.lyrics.LyricsManager;
import app.morphe.extension.music.patches.lyrics.model.Lyrics;
import app.morphe.extension.music.patches.lyrics.model.LyricsLine;
import app.morphe.extension.music.patches.lyrics.model.TrackInfo;
import app.morphe.extension.music.patches.lyrics.romanizers.KuromojiDictStore;
import app.morphe.extension.music.patches.lyrics.romanizers.KuromojiTokenizer;
import app.morphe.extension.music.patches.lyrics.romanizers.ScriptDetector;
import app.morphe.extension.music.patches.lyrics.study.JapaneseDictionary;
import app.morphe.extension.music.patches.lyrics.study.JapaneseSpeaker;
import app.morphe.extension.music.patches.lyrics.study.KanjiDictionary;
import app.morphe.extension.music.patches.lyrics.study.SongVocabulary;
import app.morphe.extension.music.patches.lyrics.study.SongVocabulary.LineWord;
import app.morphe.extension.music.patches.lyrics.study.StudyData;
import app.morphe.extension.music.patches.lyrics.study.VocabularyStore;
import app.morphe.extension.shared.Logger;
import app.morphe.extension.shared.Utils;
import app.morphe.extension.shared.ui.CustomDialog;
import app.morphe.extension.shared.ui.Dim;

/**
 * Japanese study with the lyrics of the playing song, all on one screen: the lines, the words, the
 * kanji, the reviews and the saved words. Reviews and vocabulary also open on non-Japanese tracks.
 */
final class LyricsStudyDialog {

    private static final int NEAR_BOTTOM_DP = 240;

    /** What the dialog needs from the lyrics panel. */
    interface Host {
        int currentLineIndex();

        @Nullable
        String translationAt(LyricsLine line, int index);

        void playLine(LyricsLine line, int index);

        void searchWeb(Runnable onUpdated);
    }

    enum Tab {
        LINE, WORDS, KANJI, COURSE, REVIEW, VOCABULARY
    }

    /** One view of the screen. It is filled again whenever something on it changes. */
    abstract static class Page {
        private int scrollY;

        abstract void fill(LinearLayout content);

        /** Buttons that stay below the content while it scrolls. */
        void fillActions(LinearLayout actions) {
        }
    }

    private record CachedSong(List<String> lines, List<Integer> lineNumbers, SongVocabulary vocabulary) {
    }

    private static SoftReference<CachedSong> cachedSong = new SoftReference<>(null);
    private static SoftReference<JapaneseDictionary> cachedDictionary = new SoftReference<>(null);
    private static SoftReference<KanjiDictionary> cachedKanji = new SoftReference<>(null);

    final Context context;
    final Host host;
    final JapaneseSpeaker speaker;
    final StudyViews views;
    /** The Japanese lines, by their number in the lyrics. */
    final List<Integer> lineNumbers = new ArrayList<>();
    /** Index into {@link #lineNumbers}. */
    int at;
    @Nullable
    Lyrics lyrics;
    @Nullable
    TrackInfo track;
    String song = "";
    private String trackKey = "";

    /** These are null until they are loaded, which {@link #isLoading} tells from not being there. */
    @Nullable
    SongVocabulary vocabulary;
    @Nullable
    JapaneseDictionary dictionary;
    @Nullable
    KanjiDictionary kanji;
    private boolean loading;

    private final CustomDialog dialog;
    private final LinearLayout tabRow;
    private final ScrollView scroll;
    private final LinearLayout content;
    private final LinearLayout actions;
    private final Button back;
    private final TextView title;
    private final Map<Tab, Button> tabs = new EnumMap<>(Tab.class);
    private final Map<Tab, Page> roots = new EnumMap<>(Tab.class);
    private final Deque<Page> pages = new ArrayDeque<>();
    private Tab tab = Tab.LINE;
    private boolean closed;
    @Nullable
    private Runnable onNearBottom;

    static void show(Context context, Host host) {
        final LyricsManager manager = LyricsManager.getInstance();
        new LyricsStudyDialog(context, host, manager.getCurrentLyrics(), manager.getCurrentTrack()).open();
    }

    /** Opens everything there is about a word of the lyrics, on top of the line it was tapped in. */
    static void showWord(Context context, Host host, LineWord word, String line) {
        final LyricsManager manager = LyricsManager.getInstance();
        final LyricsStudyDialog study =
                new LyricsStudyDialog(context, host, manager.getCurrentLyrics(), manager.getCurrentTrack());
        study.goToLine(line);
        study.open();
        study.open(new StudyWordPage(study, word, null));
    }

    static String songName(@Nullable TrackInfo track) {
        return track == null ? "" : track.title() + " - " + track.artist();
    }

    /** The lyrics on screen can be split into more lines than these, so the line is found by its text. */
    private void goToLine(String text) {
        for (int i = 0; i < lineNumbers.size(); i++) {
            // A chorus is in the lyrics more than once, so the one being sung goes first.
            final int candidate = (at + i) % lineNumbers.size();
            if (lyrics.lines().get(lineNumbers.get(candidate)).text().contains(text)) {
                at = candidate;
                return;
            }
        }
    }

    private LyricsStudyDialog(Context context, Host host, @Nullable Lyrics lyrics, @Nullable TrackInfo track) {
        this.context = context;
        this.host = host;
        speaker = new JapaneseSpeaker(context);
        views = new StudyViews(context);

        dialog = new CustomDialog.Builder(context).build();
        final LinearLayout header = views.row();
        back = views.pill(str("morphe_music_lyrics_study_back"), false, this::back);
        header.addView(back, views.wrapped());
        title = CustomDialog.toSingleLine(CustomDialog.createBoldText(context, "", 18));
        final LinearLayout.LayoutParams titleParams = views.weighted();
        titleParams.setMarginStart(Dim.dp8);
        header.addView(title, titleParams);
        header.addView(views.pill(str("morphe_music_lyrics_web_close"), false, this::close), views.wrapped());
        dialog.addContent(header, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        tabRow = views.row();
        final HorizontalScrollView nameScroll = new HorizontalScrollView(context);
        nameScroll.setHorizontalScrollBarEnabled(false);
        nameScroll.setPadding(0, Dim.dp8, 0, Dim.dp8);
        nameScroll.addView(tabRow);
        dialog.addContent(nameScroll, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        content = views.column();
        scroll = new ScrollView(context);
        scroll.addView(content);
        scroll.setOnScrollChangeListener((v, scrollX, scrollY, oldScrollX, oldScrollY) -> {
            final Runnable callback = onNearBottom;
            if (callback == null || scroll.getChildCount() == 0) {
                return;
            }
            final int childHeight = scroll.getChildAt(0).getHeight();
            if (scrollY + scroll.getHeight() + Dim.dp(NEAR_BOTTOM_DP) >= childHeight) {
                callback.run();
            }
        });
        installLineSwipe();
        dialog.addContent(scroll, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1));
        actions = views.row();
        actions.setPadding(0, Dim.dp8, 0, 0);
        dialog.addContent(actions, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        dialog.getDialog().setOnDismissListener(d -> {
            closed = true;
            onNearBottom = null;
            speaker.shutdown();
        });

        applyTrack(lyrics, track);
    }

    private void installLineSwipe() {
        final GestureDetector detector = new GestureDetector(context, new GestureDetector.SimpleOnGestureListener() {
            @Override
            public boolean onFling(MotionEvent e1, MotionEvent e2, float velocityX, float velocityY) {
                if (e1 == null || e2 == null || !(pages.peek() instanceof StudyLinePage linePage)) {
                    return false;
                }
                final float dx = e2.getX() - e1.getX();
                final float dy = e2.getY() - e1.getY();
                if (Math.abs(dx) > Dim.dp(64) && Math.abs(dx) > Math.abs(dy) * 1.5f
                        && Math.abs(velocityX) > 300f) {
                    linePage.move(dx < 0 ? 1 : -1);
                    return true;
                }
                return false;
            }
        });
        scroll.setOnTouchListener((v, event) -> {
            detector.onTouchEvent(event);
            return false;
        });
    }

    private void applyTrack(@Nullable Lyrics nextLyrics, @Nullable TrackInfo nextTrack) {
        lyrics = nextLyrics;
        track = nextTrack;
        trackKey = nextTrack == null ? "" : nextTrack.cacheKey();
        song = songName(nextTrack);
        lineNumbers.clear();
        at = 0;
        vocabulary = null;

        if (nextLyrics != null && !nextLyrics.isEmpty() && HangulReadings.isJapanese(nextLyrics)) {
            final int current = host.currentLineIndex();
            for (int i = 0; i < nextLyrics.lines().size(); i++) {
                final String text = nextLyrics.lines().get(i).text();
                if (text != null && (ScriptDetector.containsKana(text)
                        || ScriptDetector.contains(text, Character.UnicodeScript.HAN))) {
                    if (i <= current) {
                        at = lineNumbers.size();
                    }
                    lineNumbers.add(i);
                }
            }
        }
        rebuildTabs();
    }

    private void rebuildTabs() {
        tabRow.removeAllViews();
        tabs.clear();
        roots.clear();
        if (!lineNumbers.isEmpty()) {
            addTab(Tab.LINE, "morphe_music_lyrics_study_tab_line", new StudyLinePage(this));
            addTab(Tab.WORDS, "morphe_music_lyrics_study_tab_words", new StudyWordsPage(this));
            addTab(Tab.KANJI, "morphe_music_lyrics_study_tab_kanji", new StudyKanjiListPage(this));
        }
        addTab(Tab.COURSE, "morphe_music_lyrics_study_tab_course", new StudyCoursePage(this));
        addTab(Tab.REVIEW, "morphe_music_lyrics_study_tab_review", new StudyReviewPage(this));
        addTab(Tab.VOCABULARY, "morphe_music_lyrics_study_tab_vocabulary", new StudyVocabularyPage(this));
    }

    private void addTab(Tab name, String label, Page root) {
        final Button button = views.pill(str(label), false, () -> open(name));
        tabs.put(name, button);
        roots.put(name, root);
        tabRow.addView(button, views.wrapped());
    }

    private void open() {
        dialog.showFullHeight(true);
        DialogBack.handle(dialog.getDialog(), this::back);
        final Tab start = !lineNumbers.isEmpty() ? Tab.LINE
                : VocabularyStore.words().isEmpty() ? Tab.VOCABULARY : Tab.REVIEW;
        open(start);
        load();
    }

    void close() {
        dialog.dismiss();
    }

    /** Keeps the study screen open while finding translations/readings from the web. */
    void searchWeb() {
        host.searchWeb(() -> {
            if (!closed) {
                if (roots.get(Tab.LINE) instanceof StudyLinePage linePage) {
                    linePage.clearFallbackTranslations();
                }
                refresh();
            }
        });
    }

    boolean isCurrentTrack() {
        final LyricsManager manager = LyricsManager.getInstance();
        final TrackInfo now = manager.getCurrentTrack();
        return now != null && now.cacheKey().equals(trackKey) && manager.getCurrentLyrics() == lyrics;
    }

    void switchToCurrentTrack() {
        final LyricsManager manager = LyricsManager.getInstance();
        final Lyrics currentLyrics = manager.getCurrentLyrics();
        if (currentLyrics == null || !HangulReadings.isJapanese(currentLyrics)) {
            return;
        }
        applyTrack(currentLyrics, manager.getCurrentTrack());
        load();
        open(!lineNumbers.isEmpty() ? Tab.LINE : Tab.REVIEW);
    }

    void setOnNearBottom(@Nullable Runnable callback) {
        onNearBottom = callback;
    }

    void refreshActions() {
        if (closed || pages.isEmpty()) {
            return;
        }
        actions.removeAllViews();
        pages.peek().fillActions(actions);
        actions.setVisibility(actions.getChildCount() == 0 ? View.GONE : View.VISIBLE);
    }

    boolean isLoading() {
        return loading;
    }

    boolean isClosed() {
        return closed;
    }

    /** Splits the lyrics into words (or loads dictionaries only when no Japanese lyrics are open). */
    void load() {
        final boolean hasLyrics = lyrics != null && !lineNumbers.isEmpty();
        final List<String> texts = hasLyrics ? lineTexts(lyrics) : List.of();
        final List<Integer> targetLines = List.copyOf(lineNumbers);

        final JapaneseDictionary warmDict = cachedDictionary.get();
        final KanjiDictionary warmKanji = cachedKanji.get();
        final CachedSong warmSong = cachedSong.get();
        if (warmDict != null && warmKanji != null) {
            if (!hasLyrics) {
                dictionary = warmDict;
                kanji = warmKanji;
                loading = false;
                refresh();
                return;
            }
            if (warmSong != null && warmSong.lines().equals(texts)
                    && warmSong.lineNumbers().equals(targetLines)) {
                dictionary = warmDict;
                kanji = warmKanji;
                vocabulary = warmSong.vocabulary();
                loading = false;
                refresh();
                return;
            }
        }

        loading = true;
        refresh();
        final Lyrics loadedFor = lyrics;
        Utils.runOnBackgroundThread(() -> {
            JapaneseDictionary words = null;
            KanjiDictionary characters = null;
            SongVocabulary found = null;
            try {
                words = StudyData.words();
                characters = StudyData.kanji();
                if (words != null) {
                    cachedDictionary = new SoftReference<>(words);
                }
                if (characters != null) {
                    cachedKanji = new SoftReference<>(characters);
                }
                if (hasLyrics) {
                    final CachedSong cached = cachedSong.get();
                    if (cached != null && cached.lines().equals(texts)
                            && cached.lineNumbers().equals(targetLines)) {
                        found = cached.vocabulary();
                    } else {
                        final KuromojiTokenizer tokenizer = KuromojiDictStore.tokenizer();
                        if (tokenizer != null) {
                            found = new SongVocabulary(texts, targetLines, tokenizer, words);
                            cachedSong = new SoftReference<>(new CachedSong(texts, targetLines, found));
                        }
                    }
                }
            } catch (RuntimeException ex) {
                Logger.printException(() -> "Could not split the lyrics into words", ex);
            }
            final JapaneseDictionary loadedWords = words;
            final KanjiDictionary loadedKanji = characters;
            final SongVocabulary loaded = found;
            Utils.runOnMainThread(() -> {
                if (closed || lyrics != loadedFor) {
                    return;
                }
                dictionary = loadedWords;
                kanji = loadedKanji;
                vocabulary = loaded;
                loading = false;
                refresh();
            });
        });
    }

    private static List<String> lineTexts(Lyrics lyrics) {
        final List<String> texts = new ArrayList<>(lyrics.lines().size());
        for (LyricsLine line : lyrics.lines()) {
            texts.add(line.text() == null ? "" : line.text());
        }
        return texts;
    }

    void open(Tab name) {
        final Page root = roots.get(name);
        if (root == null) {
            return;
        }
        tab = name;
        pages.clear();
        push(root);
    }

    /** Opens a page on top of the one on screen, which the back button returns to. */
    void open(Page page) {
        if (!pages.isEmpty()) {
            pages.peek().scrollY = scroll.getScrollY();
        }
        page.scrollY = 0;
        push(page);
    }

    private void push(Page page) {
        pages.push(page);
        fill();
    }

    /** Goes to the page before this one. False if this is the first one. */
    private boolean back() {
        if (pages.size() < 2) {
            return false;
        }
        pages.pop();
        fill();
        return true;
    }

    /** Shows what changed without moving what the user is reading. */
    void refresh() {
        if (closed || pages.isEmpty()) {
            return;
        }
        pages.peek().scrollY = scroll.getScrollY();
        fill();
    }

    /** For an answer that came late, when another page may be on screen. */
    void refresh(Page page) {
        if (pages.peek() == page) {
            refresh();
        }
    }

    void scrollToTop() {
        if (!pages.isEmpty()) {
            pages.peek().scrollY = 0;
        }
        scroll.scrollTo(0, 0);
    }

    void setTitle(String text) {
        title.setText(text);
    }

    private void fill() {
        if (closed) {
            return;
        }
        onNearBottom = null;
        final Page page = pages.peek();
        setTitle(str("morphe_music_lyrics_study_title"));
        back.setVisibility(pages.size() > 1 ? View.VISIBLE : View.GONE);
        for (Map.Entry<Tab, Button> entry : tabs.entrySet()) {
            CustomDialog.setButtonColors(entry.getValue(), entry.getKey() == tab);
        }
        content.removeAllViews();
        page.fill(content);
        // A page can refresh its buttons while it is filled, so they are always added from scratch.
        refreshActions();
        final int scrollY = page.scrollY;
        scroll.scrollTo(0, scrollY);
        // The new content has no height before it is laid out.
        scroll.post(() -> {
            if (pages.peek() == page) {
                scroll.scrollTo(0, scrollY);
            }
        });
    }
}
