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

import android.text.Editable;
import android.text.TextWatcher;
import android.widget.Button;
import android.widget.EditText;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;

import androidx.annotation.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import app.morphe.extension.music.patches.lyrics.study.KanjiDictionary.Kanji;
import app.morphe.extension.music.patches.lyrics.study.ReviewSchedule;
import app.morphe.extension.music.patches.lyrics.study.VocabularyStore;
import app.morphe.extension.music.patches.lyrics.study.VocabularyStore.Kind;
import app.morphe.extension.music.patches.lyrics.study.VocabularyStore.SavedWord;
import app.morphe.extension.music.settings.preference.ThemedInput;
import app.morphe.extension.shared.Utils;
import app.morphe.extension.shared.ui.CustomDialog;
import app.morphe.extension.shared.ui.Dim;
import app.morphe.extension.shared.ui.SheetBottomDialog;

/** The words and kanji saved from every song, with search, filters, batch paging, delete and export. */
final class StudyVocabularyPage extends LyricsStudyDialog.Page {

    private static final int PAGE_SIZE = 50;

    private enum Filter {
        ALL, DUE, WORD, KANJI, LEARNED
    }

    private final LyricsStudyDialog dialog;
    private Filter filter = Filter.ALL;
    private String query = "";
    private List<SavedWord> filtered = List.of();
    private int rendered;
    @Nullable
    private LinearLayout listContainer;

    StudyVocabularyPage(LyricsStudyDialog dialog) {
        this.dialog = dialog;
    }

    static void open(LyricsStudyDialog dialog, SavedWord word) {
        if (word.kind() == Kind.WORD) {
            dialog.open(StudyWordPage.of(dialog, word));
            return;
        }
        final Kanji kanji = dialog.kanji == null ? null : dialog.kanji.find(word.word());
        if (kanji != null) {
            dialog.open(new StudyKanjiPage(dialog, kanji));
        } else {
            // Fallback so a saved kanji absent from KanjiDictionary can still be inspected or deleted.
            dialog.open(StudyWordPage.of(dialog, word));
        }
    }

    @Override
    void fill(LinearLayout content) {
        final List<SavedWord> all = VocabularyStore.words();
        if (all.isEmpty()) {
            dialog.views.addEmpty(content, str("morphe_music_lyrics_vocabulary_empty"));
            return;
        }

        final EditText search = ThemedInput.create(dialog.context);
        search.setHint(str("morphe_music_lyrics_vocabulary_search_hint"));
        search.setText(query);
        search.setSelection(query.length());
        content.addView(search, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        final LinearLayout filterRow = dialog.views.row();
        final List<Button> filterButtons = new ArrayList<>();
        final Filter[] values = Filter.values();
        for (Filter value : values) {
            final Button button = dialog.views.pill(filterLabel(value), value == filter, () -> {
                filter = value;
                for (int i = 0; i < values.length; i++) {
                    CustomDialog.setButtonColors(filterButtons.get(i), values[i] == filter);
                }
                rebuildList();
                dialog.refreshActions();
            });
            filterButtons.add(button);
            filterRow.addView(button, dialog.views.wrapped());
        }
        final HorizontalScrollView filterScroll = new HorizontalScrollView(dialog.context);
        filterScroll.setHorizontalScrollBarEnabled(false);
        filterScroll.setPadding(0, Dim.dp8, 0, Dim.dp4);
        filterScroll.addView(filterRow);
        content.addView(filterScroll, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        listContainer = dialog.views.column();
        content.addView(listContainer);
        rebuildList();
        dialog.setOnNearBottom(this::appendNextBatch);

        search.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
            }

            @Override
            public void afterTextChanged(Editable s) {
                query = s == null ? "" : s.toString().trim();
                rebuildList();
                dialog.refreshActions();
            }
        });
    }

    private void rebuildList() {
        if (listContainer == null) {
            return;
        }
        listContainer.removeAllViews();
        final List<SavedWord> all = VocabularyStore.words();
        filtered = filterWords(all, filter, query, ReviewSchedule.today());
        rendered = 0;
        if (filtered.isEmpty()) {
            dialog.views.addEmpty(listContainer, str("morphe_music_lyrics_vocabulary_empty"));
            return;
        }
        appendNextBatch();
    }

    private void appendNextBatch() {
        if (listContainer == null || rendered >= filtered.size()) {
            return;
        }
        final long today = ReviewSchedule.today();
        final int end = Math.min(filtered.size(), rendered + PAGE_SIZE);
        for (int i = rendered; i < end; i++) {
            final SavedWord word = filtered.get(i);
            final android.view.View divider = SheetBottomDialog.createDivider(dialog.context);
            listContainer.addView(divider);
            final String next = word.learned() ? str("morphe_music_lyrics_study_learned")
                    : ReviewSchedule.isDue(word, today) ? str("morphe_music_lyrics_study_review_today")
                    : str("morphe_music_lyrics_study_review_days", word.due() - today);
            final LinearLayout row = dialog.views.addEntry(listContainer, word.form() + "  " + word.reading(),
                    word.meaning().isEmpty() ? next : word.meaning() + " · " + next, () -> open(dialog, word));
            dialog.views.addEntryAction(row, "✕", false, () -> {
                VocabularyStore.remove(word.kind(), word.word());
                filtered.remove(word);
                if (rendered > 0) {
                    rendered--;
                }
                listContainer.removeView(divider);
                listContainer.removeView(row);
                if (VocabularyStore.words().isEmpty()) {
                    dialog.refresh();
                } else {
                    if (filtered.isEmpty()) {
                        dialog.views.addEmpty(listContainer, str("morphe_music_lyrics_vocabulary_empty"));
                    }
                    dialog.refreshActions();
                }
            });
        }
        rendered = end;
    }

    @Override
    void fillActions(LinearLayout actions) {
        final List<SavedWord> all = VocabularyStore.words();
        if (all.isEmpty()) {
            return;
        }
        final List<SavedWord> target = filter == Filter.ALL && query.isEmpty() ? all : filtered;
        if (!target.isEmpty()) {
            dialog.views.addAction(actions, str("morphe_music_lyrics_vocabulary_copy"), false, () -> {
                Utils.setClipboard(VocabularyStore.toTabSeparated(target));
                Utils.showToastShort(str("morphe_music_lyrics_copied"));
            });
            dialog.views.addAction(actions, str("morphe_music_lyrics_vocabulary_copy_detailed"), false, () -> {
                Utils.setClipboard(VocabularyStore.toDetailedTabSeparated(target));
                Utils.showToastShort(str("morphe_music_lyrics_copied"));
            });
        }
        if (all.stream().anyMatch(SavedWord::learned)) {
            dialog.views.addAction(actions, str("morphe_music_lyrics_vocabulary_graduate"), false, () -> {
                final int count = VocabularyStore.graduateLearned();
                Utils.showToastShort(str("morphe_music_lyrics_vocabulary_graduated", count));
                dialog.refresh();
            });
        }
    }

    private static List<SavedWord> filterWords(List<SavedWord> all, Filter activeFilter, String rawQuery, long today) {
        final String needle = rawQuery.toLowerCase(Locale.ROOT);
        final List<SavedWord> out = new ArrayList<>();
        for (SavedWord word : all) {
            final boolean matchesFilter = switch (activeFilter) {
                case ALL -> true;
                case DUE -> !word.learned() && ReviewSchedule.isDue(word, today);
                case WORD -> word.kind() == Kind.WORD;
                case KANJI -> word.kind() == Kind.KANJI;
                case LEARNED -> word.learned();
            };
            if (!matchesFilter) {
                continue;
            }
            if (!needle.isEmpty() && !containsIgnoreCase(word.form(), needle)
                    && !containsIgnoreCase(word.word(), needle)
                    && !containsIgnoreCase(word.reading(), needle)
                    && !containsIgnoreCase(word.meaning(), needle)
                    && !containsIgnoreCase(word.song(), needle)) {
                continue;
            }
            out.add(word);
        }
        return out;
    }

    private static boolean containsIgnoreCase(String value, String lowerNeedle) {
        return value != null && value.toLowerCase(Locale.ROOT).contains(lowerNeedle);
    }

    private static String filterLabel(Filter filter) {
        return switch (filter) {
            case ALL -> str("morphe_music_lyrics_vocabulary_filter_all");
            case DUE -> str("morphe_music_lyrics_vocabulary_filter_due");
            case WORD -> str("morphe_music_lyrics_vocabulary_filter_word");
            case KANJI -> str("morphe_music_lyrics_vocabulary_filter_kanji");
            case LEARNED -> str("morphe_music_lyrics_vocabulary_filter_learned");
        };
    }
}
