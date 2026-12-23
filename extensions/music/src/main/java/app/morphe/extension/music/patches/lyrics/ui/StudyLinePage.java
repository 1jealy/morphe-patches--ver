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

import android.view.Gravity;
import android.widget.Button;
import android.widget.LinearLayout;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import app.morphe.extension.music.patches.lyrics.LyricsAvailability;
import app.morphe.extension.music.patches.lyrics.derive.ProcessingProviders;
import app.morphe.extension.music.patches.lyrics.model.LyricsLine;
import app.morphe.extension.music.patches.lyrics.romanizers.JapaneseWordAnalyzer;
import app.morphe.extension.music.patches.lyrics.romanizers.JapaneseWordAnalyzer.StudyWord;
import app.morphe.extension.music.patches.lyrics.romanizers.KuromojiDictStore;
import app.morphe.extension.music.patches.lyrics.romanizers.RomanizationDictionary;
import app.morphe.extension.music.patches.lyrics.study.SongVocabulary.LineWord;
import app.morphe.extension.music.patches.lyrics.study.StudyConnection;
import app.morphe.extension.music.settings.Settings;
import app.morphe.extension.shared.Logger;
import app.morphe.extension.shared.Utils;
import app.morphe.extension.shared.translation.TextTranslator;
import app.morphe.extension.shared.ui.CustomDialog;
import app.morphe.extension.shared.ui.Dim;
import app.morphe.extension.shared.ui.SheetBottomDialog;

/** One line of the lyrics: how it is read, what it means, and each of its words. */
final class StudyLinePage extends LyricsStudyDialog.Page {

    private final LyricsStudyDialog dialog;
    /** Lines translated here, so that going back to one does not ask for it again. */
    private final Map<Integer, String> translations = new HashMap<>();
    private final Set<Integer> requested = new HashSet<>();

    StudyLinePage(LyricsStudyDialog dialog) {
        this.dialog = dialog;
    }

    @Override
    void fill(LinearLayout content) {
        final StudyViews views = dialog.views;
        final int number = dialog.lineNumbers.get(dialog.at);
        final LyricsLine line = dialog.lyrics.lines().get(number);
        final String text = line.text().trim();
        dialog.setTitle(str("morphe_music_lyrics_study_title") + "  " + (dialog.at + 1) + "/" + dialog.lineNumbers.size());

        views.addBold(content, text, 22).setTextIsSelectable(true);
        final List<LineWord> words = dialog.vocabulary == null ? List.of() : dialog.vocabulary.ofLine(number);
        if (!words.isEmpty()) {
            final List<StudyWord> split = new ArrayList<>(words.size());
            for (LineWord word : words) {
                if (!word.expression()) {
                    split.add(word.word());
                }
            }
            views.addSecondary(content, JapaneseWordAnalyzer.lineReading(split), 15);
            views.addText(content, joinHangul(split), 17);
        }
        addTranslation(content, line, number, text);

        final LinearLayout listen = views.addActions(content);
        views.addAction(listen, str("morphe_music_lyrics_study_speak"), false, () -> dialog.speaker.speak(text));
        if (dialog.lyrics.synced()) {
            views.addAction(listen, str("morphe_music_lyrics_study_play_line"), false,
                    () -> dialog.host.playLine(line, number));
        }

        if (dialog.vocabulary == null) {
            fillMissing(dialog, content);
            return;
        }
        for (LineWord word : words) {
            content.addView(SheetBottomDialog.createDivider(dialog.context));
            StudyMarks.addWord(dialog, content, word, dialog.vocabulary.find(word.key()), text, "");
        }
    }

    @Override
    void fillActions(LinearLayout actions) {
        dialog.views.addAction(actions, str("morphe_music_lyrics_study_previous"), false, () -> move(-1));
        dialog.views.addAction(actions, str("morphe_music_lyrics_web_title"), false, dialog::searchWeb);
        dialog.views.addAction(actions, str("morphe_music_lyrics_study_next"), true, () -> move(1));
    }

    private void move(int by) {
        final int target = dialog.at + by;
        if (target >= 0 && target < dialog.lineNumbers.size()) {
            dialog.at = target;
            dialog.scrollToTop();
            dialog.refresh();
        }
    }

    private void addTranslation(LinearLayout content, LyricsLine line, int number, String text) {
        String known = dialog.host.translationAt(line, number);
        if (known == null) {
            known = translations.get(number);
        }
        dialog.views.addSecondary(content, known != null ? known : str("morphe_music_lyrics_study_loading"), 15);
        // The page is filled again with each word that is marked, which is no reason to ask again.
        if (known != null || !requested.add(number)) {
            return;
        }
        Utils.runOnBackgroundThread(() -> {
            String answer = null;
            try {
                final List<TextTranslator.Translation> answers =
                        TextTranslator.translateTexts(List.of(text), LyricsAvailability.translationLanguage());
                answer = answers == null || answers.size() != 1 ? null : answers.get(0).text();
            } catch (Exception ex) {
                Logger.printInfo(() -> "Could not translate a line", ex);
            }
            final String translated = answer;
            Utils.runOnMainThread(() -> {
                translations.put(number, translated != null ? translated
                        : str("morphe_music_lyrics_study_no_translation"));
                dialog.refresh(this);
            });
        });
    }

    private static String joinHangul(List<StudyWord> words) {
        final StringBuilder out = new StringBuilder();
        for (StudyWord word : words) {
            if (out.length() > 0) {
                out.append(' ');
            }
            out.append(word.hangul().isEmpty() ? word.surface() : word.hangul());
        }
        return out.toString();
    }

    /** What a page shows that needs the words of the song before there are any. */
    static void fillMissing(LyricsStudyDialog dialog, LinearLayout content) {
        if (dialog.isLoading()) {
            dialog.views.addEmpty(content, str("morphe_music_lyrics_study_preparing"));
            return;
        }
        // The words of a line cannot be told apart without it.
        dialog.views.addEmpty(content, str(StudyConnection.isMetered()
                ? "morphe_music_lyrics_study_dictionary_needed_mobile" : "morphe_music_lyrics_study_dictionary_needed"));
        final Button download = CustomDialog.createAccentButton(
                dialog.context, str("morphe_music_lyrics_study_dictionary_download"), null);
        final LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, Dim.dp48);
        params.gravity = Gravity.CENTER_HORIZONTAL;
        content.addView(download, params);
        download.setOnClickListener(v -> {
            CustomDialog.setEnabled(download, false);
            KuromojiDictStore.ensure(new RomanizationDictionary.Listener() {
                @Override
                public void onDownload(String fileName, int percent) {
                    showProgress(percent);
                }

                @Override
                public void onBuilding(int percent) {
                    showProgress(percent);
                }

                @Override
                public void onReady(int entries) {
                    Utils.runOnMainThread(() -> {
                        enableLocalReadings();
                        if (!dialog.isClosed()) {
                            dialog.load();
                        }
                    });
                }

                @Override
                public void onFailed() {
                    Utils.runOnMainThread(() -> {
                        CustomDialog.setEnabled(download, true);
                        download.setText(str("morphe_music_lyrics_study_dictionary_download"));
                        Utils.showToastShort(str("morphe_music_lyrics_study_dictionary_failed"));
                    });
                }

                private void showProgress(int percent) {
                    Utils.runOnMainThread(() -> download.setText(
                            str("morphe_music_lyrics_study_dictionary_progress", Math.max(0, percent))));
                }
            });
        });
    }

    /**
     * Puts the dictionary first among the providers that read the lyrics themselves, since it
     * knows kanji readings offline. Readings that came with the lyrics still go before it.
     */
    private static void enableLocalReadings() {
        final List<String> order = new ArrayList<>();
        for (ProcessingProviders.ProviderEntry entry : ProcessingProviders.parseOrder(
                Settings.LYRICS_ROMANIZATION_PROVIDERS.get(), ProcessingProviders.ROMANIZATION_ORDER)) {
            if (!ProcessingProviders.LOCAL.equals(entry.id())) {
                order.add(entry.enabled() ? entry.id() : "-" + entry.id());
            }
        }
        final int embedded = order.indexOf(ProcessingProviders.EMBEDDED);
        order.add(embedded + 1, ProcessingProviders.LOCAL);
        Settings.LYRICS_ROMANIZATION_PROVIDERS.save(String.join(",", order));
    }
}
