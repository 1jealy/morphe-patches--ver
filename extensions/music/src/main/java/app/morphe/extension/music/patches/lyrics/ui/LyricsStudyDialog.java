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
import android.view.View;
import android.widget.Button;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.annotation.Nullable;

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
import app.morphe.extension.music.patches.lyrics.study.StudyData;
import app.morphe.extension.shared.Logger;
import app.morphe.extension.shared.Utils;
import app.morphe.extension.shared.ui.CustomDialog;
import app.morphe.extension.shared.ui.Dim;

/**
 * Japanese study with the lyrics of the playing song, all on one screen: the lines, the words, the
 * kanji, the reviews and the saved words. Everything opens in here and nothing leaves the app.
 */
final class LyricsStudyDialog {

    /** What the dialog needs from the lyrics panel. */
    interface Host {
        int currentLineIndex();

        @Nullable
        String translationAt(LyricsLine line, int index);

        void playLine(LyricsLine line, int index);

        void searchWeb();
    }

    enum Tab {
        LINE, WORDS, KANJI, REVIEW, VOCABULARY
    }

    /** One view of the screen. It is filled again whenever something on it changes. */
    abstract static class Page {
        private int scrollY;

        abstract void fill(LinearLayout content);

        /** Buttons that stay below the content while it scrolls. */
        void fillActions(LinearLayout actions) {
        }
    }

    final Context context;
    final Host host;
    final Lyrics lyrics;
    final String song;
    final JapaneseSpeaker speaker;
    final StudyViews views;
    /** The Japanese lines, by their number in the lyrics. */
    final List<Integer> lineNumbers = new ArrayList<>();
    /** Index into {@link #lineNumbers}. */
    int at;

    /** These are null until they are loaded, which {@link #isLoading} tells from not being there. */
    @Nullable
    SongVocabulary vocabulary;
    @Nullable
    JapaneseDictionary dictionary;
    @Nullable
    KanjiDictionary kanji;
    private boolean loading;

    private final CustomDialog dialog;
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

    static void show(Context context, Host host) {
        final LyricsManager manager = LyricsManager.getInstance();
        final Lyrics lyrics = manager.getCurrentLyrics();
        if (lyrics == null || lyrics.isEmpty()) {
            return;
        }
        if (!HangulReadings.isJapanese(lyrics)) {
            Utils.showToastShort(str("morphe_music_lyrics_study_not_japanese"));
            return;
        }
        new LyricsStudyDialog(context, host, lyrics, manager.getCurrentTrack()).open();
    }

    private LyricsStudyDialog(Context context, Host host, Lyrics lyrics, @Nullable TrackInfo track) {
        this.context = context;
        this.host = host;
        this.lyrics = lyrics;
        song = track == null ? "" : track.title() + " - " + track.artist();
        speaker = new JapaneseSpeaker(context);
        views = new StudyViews(context);

        final int current = host.currentLineIndex();
        for (int i = 0; i < lyrics.lines().size(); i++) {
            final String text = lyrics.lines().get(i).text();
            if (ScriptDetector.containsKana(text)
                    || ScriptDetector.contains(text, Character.UnicodeScript.HAN)) {
                if (i <= current) {
                    at = lineNumbers.size();
                }
                lineNumbers.add(i);
            }
        }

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

        final LinearLayout names = views.row();
        addTab(names, Tab.LINE, "morphe_music_lyrics_study_tab_line", new StudyLinePage(this));
        addTab(names, Tab.WORDS, "morphe_music_lyrics_study_tab_words", new StudyWordsPage(this));
        addTab(names, Tab.KANJI, "morphe_music_lyrics_study_tab_kanji", new StudyKanjiListPage(this));
        addTab(names, Tab.REVIEW, "morphe_music_lyrics_study_tab_review", new StudyReviewPage(this));
        addTab(names, Tab.VOCABULARY, "morphe_music_lyrics_study_tab_vocabulary", new StudyVocabularyPage(this));
        final HorizontalScrollView nameScroll = new HorizontalScrollView(context);
        nameScroll.setHorizontalScrollBarEnabled(false);
        nameScroll.setPadding(0, Dim.dp8, 0, Dim.dp8);
        nameScroll.addView(names);
        dialog.addContent(nameScroll, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        content = views.column();
        scroll = new ScrollView(context);
        scroll.addView(content);
        dialog.addContent(scroll, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1));
        actions = views.row();
        actions.setPadding(0, Dim.dp8, 0, 0);
        dialog.addContent(actions, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        dialog.getDialog().setOnDismissListener(d -> {
            closed = true;
            speaker.shutdown();
        });
    }

    private void addTab(LinearLayout names, Tab name, String label, Page root) {
        final Button button = views.pill(str(label), false, () -> open(name));
        tabs.put(name, button);
        roots.put(name, root);
        names.addView(button, views.wrapped());
    }

    private void open() {
        dialog.showFullHeight(true);
        DialogBack.handle(dialog.getDialog(), this::back);
        load();
        open(Tab.LINE);
    }

    void close() {
        dialog.dismiss();
    }

    /** The imported lines are shown in the lyrics, so this screen makes room for them. */
    void searchWeb() {
        close();
        host.searchWeb();
    }

    boolean isLoading() {
        return loading;
    }

    boolean isClosed() {
        return closed;
    }

    /** Splits the lyrics into words. Called again once the user has downloaded the word splitter. */
    void load() {
        loading = true;
        refresh();
        final List<String> texts = new ArrayList<>(lyrics.lines().size());
        for (LyricsLine line : lyrics.lines()) {
            texts.add(line.text() == null ? "" : line.text());
        }
        Utils.runOnBackgroundThread(() -> {
            JapaneseDictionary words = null;
            KanjiDictionary characters = null;
            SongVocabulary found = null;
            try {
                words = StudyData.words();
                characters = StudyData.kanji();
                final KuromojiTokenizer tokenizer = KuromojiDictStore.tokenizer();
                found = tokenizer == null ? null : new SongVocabulary(texts, lineNumbers, tokenizer, words);
            } catch (RuntimeException ex) {
                Logger.printException(() -> "Could not split the lyrics into words", ex);
            }
            final JapaneseDictionary loadedWords = words;
            final KanjiDictionary loadedKanji = characters;
            final SongVocabulary loaded = found;
            Utils.runOnMainThread(() -> {
                dictionary = loadedWords;
                kanji = loadedKanji;
                vocabulary = loaded;
                loading = false;
                refresh();
            });
        });
    }

    void open(Tab name) {
        tab = name;
        pages.clear();
        push(roots.get(name));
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
        final Page page = pages.peek();
        setTitle(str("morphe_music_lyrics_study_title"));
        back.setVisibility(pages.size() > 1 ? View.VISIBLE : View.GONE);
        for (Map.Entry<Tab, Button> entry : tabs.entrySet()) {
            CustomDialog.setButtonColors(entry.getValue(), entry.getKey() == tab);
        }
        content.removeAllViews();
        actions.removeAllViews();
        page.fill(content);
        page.fillActions(actions);
        actions.setVisibility(actions.getChildCount() == 0 ? View.GONE : View.VISIBLE);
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
